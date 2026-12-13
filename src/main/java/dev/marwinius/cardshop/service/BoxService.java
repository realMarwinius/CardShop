package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.gui.ReelMenu;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService.Pull;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import dev.marwinius.cardshop.util.Weighted;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Opening boxes. The cards are rolled and saved before the reel starts spinning, so closing the menu,
 * leaving or a crash can never lose or re-roll them.
 */
public final class BoxService {

    public static final int MAX_OPEN = 10;

    private final CardShopPlugin plugin;

    public BoxService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- Rolling ----

    /** The rarity weights of a box with this much luck (RARE and better get more likely). */
    public static Map<Rarity, Integer> weights(Boxes.Box box, double luck) {
        Map<Rarity, Integer> result = new EnumMap<>(Rarity.class);
        box.weights().forEach((rarity, weight) -> result.put(rarity,
                (int) Math.round(weight * 100 * (rarity.atLeast(Rarity.RARE) ? 1 + luck : 1))));
        return result;
    }

    /** Rolls one card of a box. The free box can't drop the secret card. */
    public static Pull roll(Boxes.Box box, double luck, CardRegistry cards, Settings settings,
                            RandomGenerator random) {
        Map<Condition, Integer> conditions = new LinkedHashMap<>();
        for (Condition condition : settings.conditions().values()) {
            conditions.put(condition, condition.weight());
        }
        Gameplay game = settings.gameplay();
        CardDefinition def = cards.get(game.secretCard());
        if (box.free() || def == null || game.secretOneIn() <= 0 || random.nextInt(game.secretOneIn()) != 0) {
            Rarity rarity = Weighted.pick(weights(box, luck), random);
            List<CardDefinition> pool = new ArrayList<>();
            for (String set : box.sets()) {
                pool.addAll(cards.inSet(set, rarity));
            }
            def = pool.get(random.nextInt(pool.size()));
        }
        return new Pull(def, Weighted.pick(conditions, random), random.nextDouble() < settings.foilChance());
    }

    /** Saves a card for a player: in storage, or waiting to be handed into the inventory. */
    static Revealed save(Connection c, UUID player, Pull pull, boolean toStorage, String source, Settings settings)
            throws SQLException {
        long now = System.currentTimeMillis();
        CardRecord record = new CardRecord(UUID.randomUUID(), pull.def().id(), pull.condition().id(), player,
                toStorage ? CardRecord.STORED : CardRecord.ACTIVE, now, 0, pull.foil());
        Storage.insertCard(c, record, source);
        Storage.addToCollection(c, player, pull.def().id(), now);
        return new Revealed(record, pull.def(), pull.condition(),
                BuylistService.price(pull.def(), pull.condition(), 0, pull.foil(), settings));
    }

    // ---- Opening ----

    /** What one open produced. */
    private record Opened(List<Revealed> cards, boolean toStorage, Progress.Result progress) {
    }

    public void open(Player player, Boxes.Box box, int amount) {
        UUID id = player.getUniqueId();
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        Boxes boxes = plugin.boxes();
        Gameplay game = settings.gameplay();
        int count = box.free() ? 1 : Math.max(1, Math.min(MAX_OPEN, amount));
        if (!boxes.available(box)) {
            Msg.error(player, "That box is not on sale this week.");
            return;
        }

        plugin.actions().run(player, c -> {
            if (game.level(Storage.getXp(c, id)) < box.level()) {
                throw new Refused(box.name() + " unlocks at level " + box.level() + ".");
            }
            long now = System.currentTimeMillis();
            if (box.free()) {
                long next = Storage.getStat(c, id, "free_next");
                if (next > now) {
                    throw new Refused("Your next free box is ready in " + duration(next - now) + ".");
                }
                double minutes = box.cooldownMinutes()
                        - boxes.amount(Boxes.TIMER, (int) Storage.getStat(c, id, "up_" + Boxes.TIMER));
                Storage.setStat(c, id, "free_next", now + (long) (Math.max(1, minutes) * 60_000));
            } else if (box.key()) {
                long keys = Storage.getStat(c, id, "keys");
                if (keys < count) {
                    throw new Refused("You need " + count + " key(s). Keys come from quests.");
                }
                Storage.setStat(c, id, "keys", keys - count);
            } else if (!Storage.trySpend(c, id, box.price() * count)) {
                throw new Refused("You need " + Msg.coins(box.price() * count) + " coins for that.");
            }

            double luck = boxes.luck((int) Storage.getStat(c, id, "prestige"),
                    (int) Storage.getStat(c, id, "up_" + Boxes.LUCK));
            boolean toStorage = Storage.getStat(c, id, "to_inv") == 0;
            List<Revealed> revealed = new ArrayList<>();
            StringBuilder summary = new StringBuilder();
            for (int i = 0; i < count * box.cards(); i++) {
                Pull pull = roll(box, luck, cards, settings, ThreadLocalRandom.current());
                revealed.add(save(c, id, pull, toStorage, "box:" + box.id(), settings));
                summary.append(' ').append(pull.def().id()).append('/').append(pull.condition().id());
            }
            Storage.audit(c, id, "BOX_OPEN", count + "x " + box.id() + " ->" + summary);

            Progress.Result progress = new Progress.Result();
            Progress.addXp(c, id, box.price() * count / game.coinsPerXp(), game, progress);
            Progress.quest(c, id, Gameplay.QUEST_BOXES, count, game, progress);
            Progress.setRewards(c, id, cards, game, progress);
            return new Opened(revealed, toStorage, progress);
        }, (online, opened) -> {
            if (online == null) {
                return; // inventory cards are handed out on the next join
            }
            Runnable done = () -> finish(id, opened.cards(), opened.toStorage(), opened.progress());
            ReelMenu.forBox(plugin, box, count, opened.cards(), opened.toStorage(), done).start(online);
        });
    }

    /** After the reel: hand out inventory cards, tell the rewards and announce big pulls. */
    void finish(UUID playerId, List<Revealed> cards, boolean toStorage, Progress.Result progress) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null) {
            return;
        }
        if (!toStorage) {
            plugin.delivery().claim(player, true);
        }
        for (Revealed card : cards) {
            announce(player, card);
        }
        Progress.announce(plugin, player, progress);
    }

    private void announce(Player player, Revealed card) {
        if (plugin.settings().broadcastLegendary() && card.def().rarity().atLeast(Rarity.LEGENDARY)) {
            plugin.getServer().broadcast(Component.text(player.getName() + " pulled ", NamedTextColor.GRAY)
                    .append(Component.text(card.def().rarity().displayName() + " " + card.def().name() + "!",
                            card.def().rarity().color())));
        }
    }

    public static String duration(long millis) {
        long seconds = Math.max(1, (millis + 999) / 1000);
        return seconds < 60 ? seconds + "s" : seconds / 60 + "m " + seconds % 60 + "s";
    }
}

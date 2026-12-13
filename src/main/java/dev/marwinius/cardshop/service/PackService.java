package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.item.ItemFactory;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import dev.marwinius.cardshop.util.Weighted;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.random.RandomGenerator;

/** Buying packs, opening packs and rolling cards. */
public final class PackService {

    public static final int MAX_BUY = 36;
    public static final int MAX_SIMULATE = 100_000;

    /** A rolled card before it is saved. */
    public record Pull(CardDefinition def, Condition condition, boolean foil) {

        public Pull(CardDefinition def, Condition condition) {
            this(def, condition, false);
        }
    }

    /** A saved card, ready to be revealed and handed out. */
    public record Revealed(CardRecord record, CardDefinition def, Condition condition, long buylistPrice) {
    }

    private final CardShopPlugin plugin;
    /** Players with a database request in flight (main thread only). Stops double-clicks. */
    private final Set<UUID> busy = new HashSet<>();

    public PackService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** True while a buy or pack open of this player is still being saved. */
    public boolean isBusy(UUID playerId) {
        return busy.contains(playerId);
    }

    // ---- Rolling ----

    /** Rolls the cards for one pack. Avoids the same card twice in one pack when possible. */
    public static List<Pull> roll(PackDefinition pack, CardRegistry cards, Settings settings, RandomGenerator random) {
        Map<Condition, Integer> conditionWeights = new LinkedHashMap<>();
        for (Condition condition : settings.conditions().values()) {
            conditionWeights.put(condition, condition.weight());
        }
        List<Pull> pulls = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Map<Rarity, Integer> slot : pack.slots()) {
            Rarity rarity = Weighted.pick(slot, random);
            List<CardDefinition> candidates = cards.inSet(pack.set(), rarity);
            if (candidates.isEmpty()) {
                throw new IllegalStateException("Set " + pack.set() + " has no " + rarity + " cards");
            }
            List<CardDefinition> fresh = new ArrayList<>();
            for (CardDefinition def : candidates) {
                if (!used.contains(def.id())) {
                    fresh.add(def);
                }
            }
            List<CardDefinition> pool = fresh.isEmpty() ? candidates : fresh;
            CardDefinition def = pool.get(random.nextInt(pool.size()));
            used.add(def.id());
            pulls.add(new Pull(def, Weighted.pick(conditionWeights, random),
                    random.nextDouble() < settings.foilChance()));
        }
        // The super rare card replaces the last (best) slot.
        var game = settings.gameplay();
        CardDefinition secret = cards.get(game.secretCard());
        if (secret != null && game.secretOneIn() > 0 && random.nextInt(game.secretOneIn()) == 0) {
            pulls.set(pulls.size() - 1, new Pull(secret, pulls.getLast().condition()));
        }
        return pulls;
    }

    // ---- Buying ----

    public void buy(Player player, PackDefinition pack, int amount) {
        UUID playerId = player.getUniqueId();
        if (busy.contains(playerId)) {
            Msg.error(player, "Please wait, your last action is still being processed.");
            return;
        }
        if (amount < 1 || amount > MAX_BUY) {
            Msg.error(player, "You can buy 1 to " + MAX_BUY + " packs at once.");
            return;
        }
        long total;
        try {
            total = Math.multiplyExact(pack.price(), amount);
        } catch (ArithmeticException e) {
            Msg.error(player, "That's too many coins.");
            return;
        }
        List<UUID> packIds = new ArrayList<>();
        for (int i = 0; i < amount; i++) {
            packIds.add(UUID.randomUUID());
        }
        busy.add(playerId);
        var game = plugin.settings().gameplay();
        plugin.database().transaction(c -> {
            if (game.level(Storage.getXp(c, playerId)) < pack.level()) {
                return BuyResult.LOCKED;
            }
            long balance = Storage.getCoins(c, playerId);
            if (balance < 0) {
                return BuyResult.NO_ACCOUNT;
            }
            if (!Storage.trySpend(c, playerId, total)) {
                return BuyResult.NOT_ENOUGH;
            }
            long now = System.currentTimeMillis();
            for (UUID id : packIds) {
                Storage.insertPack(c, id, pack.id(), playerId, now);
            }
            Storage.audit(c, playerId, "PACK_BUY", amount + "x " + pack.id() + " for " + total);
            return BuyResult.OK;
        }).whenComplete((result, error) -> plugin.sync(() -> {
            busy.remove(playerId);
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Pack purchase failed for " + playerId, error);
                if (online != null) {
                    Msg.error(online, "Something went wrong. No coins were taken.");
                }
                return;
            }
            if (result != BuyResult.OK) {
                if (online != null) {
                    Msg.error(online, switch (result) {
                        case NO_ACCOUNT -> "Your account isn't ready yet. Rejoin and try again.";
                        case LOCKED -> pack.name() + " unlocks at level " + pack.level() + ".";
                        default -> "You need " + Msg.coins(total) + " coins for that.";
                    });
                }
                return;
            }
            // The packs are saved in the database; if the player left, they get them on their next join.
            List<ItemStack> stacks = new ArrayList<>();
            for (UUID id : packIds) {
                stacks.add(plugin.items().createPack(id, pack));
            }
            plugin.delivery().deliver(online, playerId, stacks);
            if (online != null) {
                online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                Msg.ok(online, "Bought " + amount + "x " + pack.name() + " for " + Msg.coins(total)
                        + " coins. Right-click a pack to open it!");
            }
        }));
    }

    private enum BuyResult { OK, NOT_ENOUGH, NO_ACCOUNT, LOCKED }

    // ---- Opening ----

    /** Opens the pack in the player's main hand. */
    public void open(Player player) {
        UUID playerId = player.getUniqueId();
        if (plugin.openings().isOpening(playerId)) {
            Msg.error(player, "You're already opening a pack.");
            return;
        }
        if (busy.contains(playerId)) {
            Msg.error(player, "Please wait, your last action is still being processed.");
            return;
        }
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        UUID packUuid = plugin.items().packUuid(hand);
        if (packUuid == null) {
            return;
        }
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        PackDefinition pack = settings.pack(plugin.items().packId(hand));
        if (pack == null) {
            Msg.error(player, "This pack type no longer exists. Ask an admin.");
            return;
        }

        // Take the pack out of the hand first, so it can't be used twice.
        ItemStack single = hand.clone();
        single.setAmount(1);
        if (hand.getAmount() > 1) {
            hand.setAmount(hand.getAmount() - 1);
            inv.setItemInMainHand(hand);
        } else {
            inv.setItemInMainHand(null);
        }

        List<Pull> pulls = roll(pack, cards, settings, ThreadLocalRandom.current());
        double rate = settings.buylistRate();
        busy.add(playerId);

        Progress.Result progress = new Progress.Result();
        var game = settings.gameplay();

        plugin.database().transaction(c -> {
            long now = System.currentTimeMillis();
            if (!Storage.markPackOpened(c, packUuid, now)) {
                String status = Storage.packStatus(c, packUuid);
                Storage.audit(c, playerId, "PACK_OPEN_REJECTED",
                        packUuid + " status=" + (status == null ? "unknown" : status));
                return null;
            }
            boolean toStorage = Storage.getStat(c, playerId, "to_inv") == 0;
            List<Revealed> revealed = new ArrayList<>();
            StringBuilder summary = new StringBuilder();
            for (Pull pull : pulls) {
                CardRecord record = new CardRecord(UUID.randomUUID(), pull.def().id(), pull.condition().id(),
                        playerId, toStorage ? CardRecord.STORED : CardRecord.ACTIVE, now, 0, pull.foil());
                Storage.insertCard(c, record, "pack:" + packUuid);
                Storage.addToCollection(c, playerId, pull.def().id(), now);
                revealed.add(new Revealed(record, pull.def(), pull.condition(),
                        BuylistService.price(pull.def(), pull.condition(), 0, pull.foil(), settings)));
                summary.append(pull.foil() ? "foil:" : "").append(pull.def().id()).append('/').append(pull.condition().id()).append(' ');
            }
            Storage.audit(c, playerId, "PACK_OPEN", packUuid + " -> " + summary.toString().trim());
            Progress.addXp(c, playerId, pack.price() / game.coinsPerXp(), game, progress);
            Progress.quest(c, playerId, dev.marwinius.cardshop.config.Gameplay.QUEST_OPEN, 1, game, progress);
            Progress.setRewards(c, playerId, cards, game, progress);
            return revealed;
        }).whenComplete((revealed, error) -> plugin.sync(() -> {
            busy.remove(playerId);
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Opening pack " + packUuid + " failed", error);
                plugin.delivery().deliver(online, playerId, List.of(single));
                if (online != null) {
                    Msg.error(online, "Something went wrong. Your pack was given back.");
                }
                return;
            }
            if (revealed == null) {
                plugin.getLogger().warning(playerId + " tried to open pack " + packUuid
                        + " which was already opened (copied item).");
                if (online != null) {
                    Msg.error(online, "This pack was already opened. It was a copy and has been removed.");
                }
                return;
            }
            // Rewards are told after the reveal, so they don't spoil it.
            plugin.openings().start(online, playerId, pack, revealed,
                    () -> Progress.announce(plugin, plugin.getServer().getPlayer(playerId), progress));
        }));
    }

    // ---- Admin / test tools ----

    /** Gives free packs (admin). */
    public void givePacks(Player target, PackDefinition pack, int amount, Runnable onDone, Runnable onFail) {
        UUID targetId = target.getUniqueId();
        List<UUID> packIds = new ArrayList<>();
        for (int i = 0; i < amount; i++) {
            packIds.add(UUID.randomUUID());
        }
        plugin.database().transaction(c -> {
            long now = System.currentTimeMillis();
            for (UUID id : packIds) {
                Storage.insertPack(c, id, pack.id(), targetId, now);
            }
            Storage.audit(c, targetId, "PACK_ADMIN_GIVE", amount + "x " + pack.id());
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Giving packs failed", error);
                onFail.run();
                return;
            }
            List<ItemStack> stacks = new ArrayList<>();
            for (UUID id : packIds) {
                stacks.add(plugin.items().createPack(id, pack));
            }
            plugin.delivery().deliver(null, targetId, stacks);
            onDone.run();
        }));
    }

    /** Creates one specific card (admin). */
    public void giveCard(Player target, CardDefinition def, Condition condition, Runnable onDone, Runnable onFail) {
        UUID targetId = target.getUniqueId();
        long now = System.currentTimeMillis();
        CardRecord record = new CardRecord(UUID.randomUUID(), def.id(), condition.id(), targetId,
                CardRecord.ACTIVE, now, 0);
        plugin.database().transaction(c -> {
            Storage.insertCard(c, record, "admin");
            Storage.addToCollection(c, targetId, def.id(), now);
            Storage.audit(c, targetId, "CARD_ADMIN_GIVE", record.uuid() + " " + def.id() + "/" + condition.id());
            return null;
        }).whenComplete((ignored, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Giving card failed", error);
                onFail.run();
                return;
            }
            ItemStack item = plugin.items().createCard(record, def, condition);
            plugin.delivery().deliver(null, targetId, List.of(item));
            onDone.run();
        }));
    }

    /** Result of opening many packs virtually, for balancing. */
    public record Simulation(PackDefinition pack, int packs, Map<Rarity, Long> rarities,
                             Map<String, Long> conditions, Map<String, Long> cardCounts,
                             long totalValue, long totalBuylist) {
    }

    /** Opens packs virtually (nothing is saved). Runs off the main thread. */
    public CompletableFuture<Simulation> simulate(PackDefinition pack, int packs) {
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        return CompletableFuture.supplyAsync(() -> {
            RandomGenerator random = ThreadLocalRandom.current();
            Map<Rarity, Long> rarities = new EnumMap<>(Rarity.class);
            Map<String, Long> conditions = new LinkedHashMap<>();
            Map<String, Long> cardCounts = new LinkedHashMap<>();
            long totalValue = 0;
            long totalBuylist = 0;
            for (int i = 0; i < packs; i++) {
                for (Pull pull : roll(pack, cards, settings, random)) {
                    rarities.merge(pull.def().rarity(), 1L, Long::sum);
                    conditions.merge(pull.condition().id(), 1L, Long::sum);
                    cardCounts.merge(pull.def().id(), 1L, Long::sum);
                    totalValue += ItemFactory.cardValue(pull.def(), pull.condition(), pull.foil(),
                            settings.foilMultiplier());
                    totalBuylist += BuylistService.price(pull.def(), pull.condition(), 0, pull.foil(), settings);
                }
            }
            return new Simulation(pack, packs, rarities, conditions, cardCounts, totalValue, totalBuylist);
        });
    }
}

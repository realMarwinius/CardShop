package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.gui.ReelMenu;
import dev.marwinius.cardshop.service.PackService.Pull;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Box battles: both sides open the same boxes, the higher total value takes every card.
 * Waiting battles only exist in memory and cost nothing until someone joins; then both pay, the cards are
 * rolled and the winner gets them in one transaction. Luck doesn't count in battles, so they are fair.
 */
public final class BattleService {

    public static final int MAX_ROUNDS = 5;

    /** A battle waiting for an opponent. */
    public record Challenge(UUID host, String hostName, Boxes.Box box, int rounds) {
    }

    /** A finished battle. Lists hold one card per round. */
    private record Battle(List<Revealed> mine, List<Revealed> theirs, int winner, Progress.Result hostProgress,
                          Progress.Result guestProgress) {
    }

    private final CardShopPlugin plugin;
    private final Map<UUID, Challenge> waiting = new LinkedHashMap<>();

    public BattleService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public List<Challenge> waiting() {
        return List.copyOf(waiting.values());
    }

    public void cancel(UUID host) {
        waiting.remove(host);
    }

    public void create(Player player, Boxes.Box box, int rounds) {
        boolean alreadyInvited = waiting.put(player.getUniqueId(),
                new Challenge(player.getUniqueId(), player.getName(), box, rounds)) != null;
        Msg.ok(player, "Your battle is waiting. You pay when someone joins.");
        if (alreadyInvited) {
            return; // changed the battle: don't message everyone again
        }
        Component invite = Component.text(player.getName() + " wants a " + rounds + "x " + box.name()
                        + " battle for " + Msg.coins(box.price() * rounds) + " coins. ", NamedTextColor.GOLD)
                .append(Component.text("[JOIN]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.runCommand("/battle")));
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (!other.equals(player)) {
                other.sendMessage(invite);
            }
        }
    }

    public void join(Player guest, UUID hostId) {
        Challenge challenge = waiting.get(hostId);
        Player host = plugin.getServer().getPlayer(hostId);
        if (challenge == null || host == null) {
            waiting.remove(hostId);
            Msg.error(guest, "That battle is gone.");
            return;
        }
        if (hostId.equals(guest.getUniqueId())) {
            cancel(hostId);
            Msg.info(guest, "Battle cancelled.");
            plugin.menus().battles(guest);
            return;
        }
        if (plugin.openings().isOpening(hostId)) {
            Msg.error(guest, challenge.hostName() + " is opening a pack. Try again in a moment.");
            return;
        }
        waiting.remove(hostId);
        play(guest, challenge.box(), challenge.rounds(), hostId, challenge.hostName(), () -> {
            // e.g. not enough coins: the battle stays open for others
            if (plugin.getServer().getPlayer(hostId) != null) {
                waiting.putIfAbsent(hostId, challenge);
            }
        });
    }

    public void bot(Player player, Boxes.Box box, int rounds) {
        play(player, box, rounds, null, "Card Bot", () -> {
        });
    }

    /**
     * @param player     whoever clicked (the guest, or the only player against the bot)
     * @param opponentId the waiting host, or null for the bot
     * @param failed     runs if the battle didn't happen
     */
    private void play(Player player, Boxes.Box box, int rounds, UUID opponentId, String opponentName,
                      Runnable failed) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        Gameplay game = settings.gameplay();
        int count = Math.max(1, Math.min(MAX_ROUNDS, rounds));
        if (!box.paid() || !plugin.boxes().available(box)) {
            Msg.error(player, "That box can't be used in battles.");
            failed.run();
            return;
        }
        long cost = box.price() * count;

        plugin.actions().run(player, c -> {
            charge(c, id, name, box, cost, game);
            if (opponentId != null) {
                charge(c, opponentId, opponentName, box, cost, game);
            }
            List<Pull> mine = new ArrayList<>();
            List<Pull> theirs = new ArrayList<>();
            long myTotal = 0;
            long theirTotal = 0;
            for (int i = 0; i < count; i++) {
                Pull a = BoxService.roll(box, 0, cards, settings, ThreadLocalRandom.current());
                Pull b = BoxService.roll(box, 0, cards, settings, ThreadLocalRandom.current());
                mine.add(a);
                theirs.add(b);
                myTotal += dev.marwinius.cardshop.item.ItemFactory.cardValue(a.def(), a.condition(), a.foil(),
                        settings.foilMultiplier());
                theirTotal += dev.marwinius.cardshop.item.ItemFactory.cardValue(b.def(), b.condition(), b.foil(),
                        settings.foilMultiplier());
            }
            // 1 = the clicking player wins, -1 = the opponent wins, 0 = draw (everyone keeps their own)
            int winner = Long.compare(myTotal, theirTotal);
            UUID mineTo = winner < 0 ? opponentId : id;
            UUID theirsTo = winner > 0 ? id : opponentId;
            List<Revealed> myCards = keep(c, mine, mineTo, settings);
            List<Revealed> theirCards = keep(c, theirs, theirsTo, settings);
            Storage.audit(c, id, "BATTLE", count + "x " + box.id() + " vs "
                    + (opponentId == null ? "bot" : opponentId) + " " + myTotal + ":" + theirTotal);
            Progress.Result myProgress = reward(c, id, cost, cards, game);
            Progress.Result theirProgress = opponentId == null ? null : reward(c, opponentId, cost, cards, game);
            return new Battle(myCards, theirCards, winner, theirProgress, myProgress);
        }, (online, battle) -> {
            if (online != null) {
                show(online, box, battle.mine(), battle.theirs(), opponentName, battle.winner(),
                        battle.guestProgress());
            }
            Player host = opponentId == null ? null : plugin.getServer().getPlayer(opponentId);
            if (host != null) {
                show(host, box, battle.theirs(), battle.mine(), name, -battle.winner(), battle.hostProgress());
            }
        }, failed);
    }

    private void show(Player player, Boxes.Box box, List<Revealed> mine, List<Revealed> theirs, String opponent,
                      int result, Progress.Result progress) {
        UUID id = player.getUniqueId();
        ReelMenu.forBattle(plugin, box, mine, theirs, opponent, result, () -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online != null) {
                Msg.info(online, result > 0 ? "You won the battle! All cards are in your /storage."
                        : result < 0 ? "You lost the battle against " + opponent + "."
                        : "Draw: you keep your own cards, they are in your /storage.");
                Progress.announce(plugin, online, progress);
            }
        }).start(player);
    }

    private static void charge(Connection c, UUID player, String name, Boxes.Box box, long cost, Gameplay game)
            throws SQLException {
        if (game.level(Storage.getXp(c, player)) < box.level()) {
            throw new Refused(name + " needs level " + box.level() + " for this box.");
        }
        if (!Storage.trySpend(c, player, cost)) {
            throw new Refused(name + " doesn't have " + Msg.coins(cost) + " coins.");
        }
    }

    /** Saves the cards into the owner's storage. Cards going to the bot are not saved. */
    private static List<Revealed> keep(Connection c, List<Pull> pulls, UUID owner, Settings settings)
            throws SQLException {
        List<Revealed> result = new ArrayList<>();
        for (Pull pull : pulls) {
            if (owner == null) {
                result.add(new Revealed(null, pull.def(), pull.condition(),
                        BuylistService.price(pull.def(), pull.condition(), 0, pull.foil(), settings)));
            } else {
                result.add(BoxService.save(c, owner, pull, true, "battle", settings));
            }
        }
        return result;
    }

    private static Progress.Result reward(Connection c, UUID player, long cost, CardRegistry cards, Gameplay game)
            throws SQLException {
        Progress.Result progress = new Progress.Result();
        Progress.addXp(c, player, cost / game.coinsPerXp(), game, progress);
        Progress.quest(c, player, Gameplay.QUEST_BATTLE, 1, game, progress);
        Progress.setRewards(c, player, cards, game, progress);
        return progress;
    }
}

package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.util.Msg;
import dev.marwinius.cardshop.util.Weighted;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/** Pay a fee, get a grade that changes the card's value. Each card can be graded once. */
public final class GradingService {

    private final CardShopPlugin plugin;

    public GradingService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    private record Outcome(String problem, CardRecord record, long fee, long before, long after,
                           Progress.Result progress) {
        static Outcome failed(String problem) {
            return new Outcome(problem, null, 0, 0, 0, null);
        }
    }

    public long fee(long value) {
        Gameplay game = plugin.settings().gameplay();
        return Math.max(game.minGradeFee(), Math.round(value * game.gradeFee()));
    }

    /** Grades the card in the player's main hand. */
    public void gradeHand(Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        UUID cardId = plugin.items().cardUuid(hand);
        if (cardId == null) {
            Msg.error(player, "Hold a card in your main hand.");
            return;
        }
        ItemStack card = hand.clone();
        card.setAmount(1);
        inv.setItemInMainHand(null);

        UUID playerId = player.getUniqueId();
        Settings settings = plugin.settings();
        Gameplay game = settings.gameplay();
        CardRegistry cards = plugin.cards();
        Map<Integer, Integer> weights = new LinkedHashMap<>();
        game.grades().values().forEach(g -> weights.put(g.grade(), g.weight()));
        int grade = Weighted.pick(weights, ThreadLocalRandom.current());

        plugin.database().transaction(c -> {
            CardRecord record = Storage.getCard(c, cardId);
            if (record == null || !record.isActive()) {
                return Outcome.failed("COPY");
            }
            CardDefinition def = cards.get(record.cardId());
            Condition condition = settings.condition(record.conditionId());
            if (def == null || condition == null) {
                return Outcome.failed("That card no longer exists in the config.");
            }
            if (record.grade() != 0) {
                return Outcome.failed("This card is already graded.");
            }
            long before = plugin.buylist().value(def, condition, 0, settings);
            long fee = fee(before);
            if (!Storage.trySpend(c, playerId, fee)) {
                return Outcome.failed("Grading this card costs " + Msg.coins(fee) + " coins.");
            }
            if (!Storage.setGrade(c, cardId, grade)) {
                throw new java.sql.SQLException("Could not grade " + cardId);
            }
            // Until it is handed back it counts as waiting, so a crash mid-animation can't lose it.
            Storage.setDelivered(c, "cards", List.of(cardId), false);
            Storage.audit(c, playerId, "GRADE", cardId + " -> " + grade + " fee " + fee);
            Progress.Result progress = new Progress.Result();
            Progress.quest(c, playerId, Gameplay.QUEST_GRADE, 1, game, progress);
            CardRecord graded = new CardRecord(record.uuid(), record.cardId(), record.conditionId(), playerId,
                    CardRecord.ACTIVE, record.createdAt(), grade, record.foil());
            return new Outcome(null, graded, fee, before,
                    plugin.buylist().value(def, condition, grade, settings), progress);
        }).whenComplete((outcome, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Grading failed for " + playerId, error);
                plugin.delivery().deliver(online, playerId, List.of(card));
                if (online != null) {
                    Msg.error(online, "Something went wrong. Your card was given back.");
                }
                return;
            }
            if (outcome.problem() != null) {
                boolean copy = outcome.problem().equals("COPY");
                if (!copy) {
                    plugin.delivery().deliver(online, playerId, List.of(card));
                }
                if (online != null) {
                    Msg.error(online, copy ? "That card is a copy or already gone. It has been removed."
                            : outcome.problem());
                }
                return;
            }
            CardRecord record = outcome.record();
            CardDefinition def = cards.get(record.cardId());
            ItemStack result = plugin.items().createCard(record, def, settings.condition(record.conditionId()));
            if (online == null) {
                plugin.delivery().deliver(null, playerId, List.of(result));
                return;
            }
            Effects.grading(plugin, online, result, record.grade(), () -> {
                Player now = plugin.getServer().getPlayer(playerId);
                plugin.delivery().deliver(now, playerId, List.of(result));
                if (now != null) {
                    Msg.ok(now, def.name() + " graded " + record.grade() + "/10: value "
                            + Msg.coins(outcome.before()) + " -> " + Msg.coins(outcome.after())
                            + " coins (fee " + Msg.coins(outcome.fee()) + ").");
                    Progress.announce(plugin, now, outcome.progress());
                }
            });
        }));
    }
}

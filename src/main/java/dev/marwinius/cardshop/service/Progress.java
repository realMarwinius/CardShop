package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * XP, levels, daily quests and set rewards. The database methods run inside the caller's transaction and
 * collect what happened; {@link #announce} then tells the player on the main thread.
 */
public final class Progress {

    /** What a transaction earned the player. */
    public static final class Result {
        public Result() {
        }

        final List<String> messages = new ArrayList<>();
        int newLevel;
    }

    private Progress() {
    }

    public static String today() {
        return LocalDate.now().toString();
    }

    /** Adds XP and pays the level-up coins. */
    public static void addXp(Connection c, UUID player, long amount, Gameplay game, Result out) throws SQLException {
        long before = Storage.getXp(c, player);
        long after = before + Math.max(0, amount);
        Storage.setXp(c, player, after);
        for (int level = game.level(before) + 1; level <= game.level(after); level++) {
            long coins = game.levelUpCoins() * level;
            Storage.addCoins(c, player, coins);
            Storage.audit(c, player, "LEVEL_UP", level + " +" + coins);
            out.messages.add("Level " + level + " reached: +" + Msg.coins(coins) + " coins, "
                    + game.shelves(level) + " shop shelves.");
            out.newLevel = level;
        }
    }

    /** Counts towards a daily quest and pays it the moment it's done. */
    public static void quest(Connection c, UUID player, String questId, int amount, Gameplay game, Result out)
            throws SQLException {
        String day = today();
        for (Gameplay.Quest quest : game.quests()) {
            if (!quest.id().equals(questId)) {
                continue;
            }
            int before = Storage.questCount(c, player, day, questId);
            if (before >= quest.goal()) {
                return;
            }
            int after = Math.min(quest.goal(), before + amount);
            Storage.setQuestCount(c, player, day, questId, after);
            if (after >= quest.goal()) {
                Storage.addCoins(c, player, quest.coins());
                Storage.audit(c, player, "QUEST_DONE", questId + " +" + quest.coins());
                if (quest.keys() > 0) {
                    Storage.setStat(c, player, "keys", Storage.getStat(c, player, "keys") + quest.keys());
                }
                out.messages.add("Quest done: " + quest.name() + " (+" + Msg.coins(quest.coins()) + " coins, +"
                        + quest.xp() + " XP" + (quest.keys() > 0 ? ", +" + quest.keys() + " key" : "") + ")");
                addXp(c, player, quest.xp(), game, out);
            }
        }
    }

    /** Pays the reward for every set that is now complete (once per player). */
    public static void setRewards(Connection c, UUID player, CardRegistry cards, Gameplay game, Result out)
            throws SQLException {
        Set<String> owned = Storage.getCollection(c, player);
        for (var entry : game.setRewards().entrySet()) {
            List<CardDefinition> set = cards.inSet(entry.getKey());
            if (set.isEmpty() || !set.stream().allMatch(def -> owned.contains(def.id()))) {
                continue;
            }
            if (Storage.claimSetReward(c, player, entry.getKey())) {
                Storage.addCoins(c, player, entry.getValue());
                Storage.audit(c, player, "SET_COMPLETE", entry.getKey() + " +" + entry.getValue());
                out.messages.add("You completed the " + entry.getKey() + " set! +"
                        + Msg.coins(entry.getValue()) + " coins");
            }
        }
    }

    /** Main thread: chat messages plus a title and sound for a level-up. */
    public static void announce(CardShopPlugin plugin, Player player, Result result) {
        if (player == null || !player.isOnline() || result == null) {
            return;
        }
        for (String message : result.messages) {
            Msg.ok(player, message);
        }
        if (result.newLevel > 0) {
            levelUpEffect(plugin, player, result.newLevel);
        } else if (!result.messages.isEmpty()) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
        }
    }

    public static void levelUpEffect(CardShopPlugin plugin, Player player, int level) {
        player.showTitle(Title.title(Component.text("LEVEL " + level, NamedTextColor.GOLD),
                Component.text("Your shop is growing", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(2000), Duration.ofMillis(400))));
        Effects.levelUp(plugin, player);
    }
}

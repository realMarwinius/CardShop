package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Database;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/** Runs a player's click as one transaction and ignores double-clicks while it is being saved. */
public final class Actions {

    private final CardShopPlugin plugin;
    /** Main thread only. */
    private final Set<UUID> busy = new HashSet<>();

    public Actions(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param then runs on the main thread after the change is saved. The player is null if they left.
     */
    public <T> void run(Player player, Database.SqlWork<T> work, BiConsumer<Player, T> then) {
        run(player, work, then, () -> {
        });
    }

    /** @param failed runs if nothing was changed (refused, error, or still busy with the last click) */
    public <T> void run(Player player, Database.SqlWork<T> work, BiConsumer<Player, T> then, Runnable failed) {
        UUID id = player.getUniqueId();
        if (!busy.add(id)) {
            failed.run();
            return;
        }
        plugin.database().transaction(work).whenComplete((result, error) -> plugin.sync(() -> {
            busy.remove(id);
            Player online = plugin.getServer().getPlayer(id);
            if (error != null) {
                Throwable cause = error;
                while (cause.getCause() != null && !(cause instanceof Refused)) {
                    cause = cause.getCause();
                }
                if (!(cause instanceof Refused)) {
                    plugin.getLogger().log(Level.SEVERE, "A CardShop action failed for " + id, error);
                }
                if (online != null) {
                    Msg.error(online, cause instanceof Refused ? cause.getMessage()
                            : "Something went wrong. Nothing was changed.");
                }
                failed.run();
                return;
            }
            then.accept(online, result);
        }));
    }
}

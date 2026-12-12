package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/** Coins. Stored in the database, never in memory, so they survive crashes. */
public final class EconomyService {

    private final CardShopPlugin plugin;

    public EconomyService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public void ensureAccount(Player player) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        long start = plugin.settings().startingCoins();
        plugin.database().submit(c -> {
            Storage.ensurePlayer(c, id, name, start);
            return null;
        }).exceptionally(err -> {
            plugin.getLogger().log(Level.SEVERE, "Could not create account for " + name, err);
            return null;
        });
    }

    /** Balance, or -1 if the player has no account. */
    public CompletableFuture<Long> balance(UUID player) {
        return plugin.database().submit(c -> Storage.getCoins(c, player));
    }

    /** Returns the new balance, or -1 if the player has no account. */
    public CompletableFuture<Long> add(UUID player, long amount, String reason) {
        return plugin.database().transaction(c -> {
            if (!Storage.addCoins(c, player, amount)) {
                return -1L;
            }
            Storage.audit(c, player, "COINS_ADD", amount + " (" + reason + ")");
            return Storage.getCoins(c, player);
        });
    }

    /** Returns true if the player had an account. */
    public CompletableFuture<Boolean> set(UUID player, long amount, String reason) {
        return plugin.database().transaction(c -> {
            boolean ok = Storage.setCoins(c, player, amount);
            if (ok) {
                Storage.audit(c, player, "COINS_SET", amount + " (" + reason + ")");
            }
            return ok;
        });
    }
}

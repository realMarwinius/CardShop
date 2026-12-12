package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.db.Storage.PackRow;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Hands cards and packs to players. Nothing is ever dropped on the ground or lost:
 * every card/pack row has a "delivered" flag in the database. If the player is offline, dead
 * or has a full inventory, the item stays "waiting" and is given on join, respawn or /claim.
 * Giving the same item twice is harmless: both copies share one UUID and the database
 * only accepts it once.
 */
public final class DeliveryService {

    private static final int CLAIM_LIMIT = 100;

    private final CardShopPlugin plugin;
    /** Players with a claim in progress (main thread only). */
    private final Set<UUID> claiming = new HashSet<>();

    public DeliveryService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Gives items to the player (main thread). Pass the Player when you have it (e.g. during the
     * quit event), otherwise null to look them up.
     */
    public void deliver(Player player, UUID playerId, List<ItemStack> stacks) {
        if (stacks.isEmpty()) {
            return;
        }
        if (player == null) {
            player = plugin.getServer().getPlayer(playerId);
        }
        boolean canReceive = player != null && player.isOnline() && !player.isDead();
        List<UUID> givenCards = new ArrayList<>();
        List<UUID> givenPacks = new ArrayList<>();
        List<UUID> waitingCards = new ArrayList<>();
        List<UUID> waitingPacks = new ArrayList<>();
        int waiting = 0;
        for (ItemStack stack : stacks) {
            UUID card = plugin.items().cardUuid(stack);
            UUID pack = plugin.items().packUuid(stack);
            boolean fitted = false;
            if (canReceive) {
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack.clone());
                fitted = leftover.isEmpty();
                if (!fitted && card == null && pack == null) {
                    // Not a tracked item: can't be stored for later, so drop it at the player's feet.
                    for (ItemStack rest : leftover.values()) {
                        player.getWorld().dropItem(player.getLocation(), rest);
                    }
                    fitted = true;
                }
            }
            if (card != null) {
                (fitted ? givenCards : waitingCards).add(card);
            } else if (pack != null) {
                (fitted ? givenPacks : waitingPacks).add(pack);
            } else if (!fitted) {
                plugin.getLogger().warning("Could not give an untracked item to " + playerId + ": " + stack);
            }
            if (!fitted && (card != null || pack != null)) {
                waiting++;
            }
        }
        plugin.database().submit(c -> {
            Storage.setDelivered(c, "cards", givenCards, true);
            Storage.setDelivered(c, "packs", givenPacks, true);
            Storage.setDelivered(c, "cards", waitingCards, false);
            Storage.setDelivered(c, "packs", waitingPacks, false);
            return null;
        }).exceptionally(err -> {
            plugin.getLogger().log(Level.SEVERE, "Could not save delivery state for " + playerId, err);
            return null;
        });
        if (waiting > 0 && canReceive) {
            Msg.error(player, "Your inventory is full: " + waiting + " item(s) are waiting for you. "
                    + "Make space and type /claim.");
        }
    }

    /** Gives the player everything that is still waiting for them. */
    public void claim(Player player, boolean quietIfNothing) {
        UUID playerId = player.getUniqueId();
        // Cards from a pack being opened (or packs being bought) are handed out when that finishes.
        if (plugin.openings().isOpening(playerId) || plugin.packs().isBusy(playerId)) {
            if (!quietIfNothing) {
                Msg.error(player, "You're opening or buying a pack right now. Try /claim again in a moment.");
            }
            return;
        }
        if (!claiming.add(playerId)) {
            return;
        }
        plugin.database().submit(c -> new Waiting(
                Storage.undeliveredCards(c, playerId, CLAIM_LIMIT),
                Storage.undeliveredPacks(c, playerId, CLAIM_LIMIT)
        )).whenComplete((waiting, error) -> plugin.sync(() -> {
            claiming.remove(playerId);
            Player online = plugin.getServer().getPlayer(playerId);
            if (online == null) {
                return;
            }
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Claim failed for " + playerId, error);
                Msg.error(online, "Could not load your waiting items.");
                return;
            }
            List<ItemStack> stacks = new ArrayList<>();
            int broken = 0;
            for (CardRecord record : waiting.cards()) {
                CardDefinition def = plugin.cards().get(record.cardId());
                Condition condition = plugin.settings().condition(record.conditionId());
                if (def == null || condition == null) {
                    broken++;
                    continue;
                }
                stacks.add(plugin.items().createCard(record, def, condition));
            }
            for (PackRow row : waiting.packs()) {
                PackDefinition pack = plugin.settings().pack(row.packId());
                if (pack == null) {
                    broken++;
                    continue;
                }
                stacks.add(plugin.items().createPack(row.uuid(), pack));
            }
            if (broken > 0) {
                Msg.error(online, broken + " waiting item(s) no longer exist in the config. Ask an admin.");
            }
            if (stacks.isEmpty()) {
                if (!quietIfNothing) {
                    Msg.info(online, "Nothing is waiting for you.");
                }
                return;
            }
            deliver(online, playerId, stacks);
            Msg.ok(online, "Handing out " + stacks.size() + " waiting item(s).");
        }));
    }

    private record Waiting(List<CardRecord> cards, List<PackRow> packs) {
    }
}

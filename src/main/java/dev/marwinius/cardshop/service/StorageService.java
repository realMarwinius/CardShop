package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The card storage: cards that are only in the database, not in an inventory. */
public final class StorageService {

    private final CardShopPlugin plugin;

    public StorageService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** Switches where new cards go. */
    public void toggle(Player player, Runnable then) {
        UUID id = player.getUniqueId();
        plugin.actions().run(player, c -> {
            long toInventory = Storage.getStat(c, id, "to_inv") == 0 ? 1 : 0;
            Storage.setStat(c, id, "to_inv", toInventory);
            return toInventory == 1;
        }, (online, inventory) -> {
            if (online != null) {
                Msg.ok(online, "New cards now go to your " + (inventory ? "inventory." : "storage."));
                then.run();
            }
        });
    }

    /** Takes one card out into the inventory. */
    public void withdraw(Player player, UUID card, Runnable then) {
        UUID id = player.getUniqueId();
        plugin.actions().run(player, c -> {
            if (!Storage.changeStatus(c, card, id, CardRecord.STORED, CardRecord.ACTIVE)) {
                throw new Refused("That card is no longer in your storage.");
            }
            return true;
        }, (online, ok) -> {
            if (online != null) {
                plugin.delivery().claim(online, true);
                then.run();
            }
        });
    }

    /** Sells one stored card, or (card = null) every stored card up to the given rarity. */
    public void sell(Player player, UUID card, Rarity upTo, Runnable then) {
        UUID id = player.getUniqueId();
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        plugin.actions().run(player, c -> {
            long total = 0;
            int sold = 0;
            long now = System.currentTimeMillis();
            for (CardRecord record : Storage.storedCards(c, id)) {
                CardDefinition def = cards.get(record.cardId());
                Condition condition = settings.condition(record.conditionId());
                if (def == null || condition == null
                        || (card != null ? !record.uuid().equals(card) : def.rarity().ordinal() > upTo.ordinal())) {
                    continue;
                }
                long price = BuylistService.price(def, condition, record.grade(), record.foil(), settings);
                if (Storage.sellStored(c, record.uuid(), id, price, now)) {
                    total += price;
                    sold++;
                }
            }
            if (sold == 0) {
                throw new Refused("Nothing to sell.");
            }
            Storage.addCoins(c, id, total);
            Storage.audit(c, id, "SELL_STORED", sold + " cards for " + total);
            return new long[]{sold, total};
        }, (online, result) -> {
            if (online != null) {
                Msg.ok(online, "Sold " + result[0] + " card" + (result[0] == 1 ? "" : "s") + " for "
                        + Msg.coins(result[1]) + " coins.");
                online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
                then.run();
            }
        });
    }

    /** Moves every card from the inventory into storage. */
    public void storeAll(Player player, Runnable then) {
        UUID id = player.getUniqueId();
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        List<ItemStack> removed = new ArrayList<>();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (plugin.items().isCard(item)) {
                removed.add(item.clone());
                inv.setItem(slot, null);
            }
        }
        if (removed.isEmpty()) {
            Msg.error(player, "You have no cards in your inventory.");
            return;
        }
        plugin.database().transaction(c -> {
            int stored = 0;
            for (ItemStack item : removed) {
                // Only real cards change; copies are simply gone.
                if (Storage.changeStatus(c, plugin.items().cardUuid(item), id, null, CardRecord.STORED)) {
                    stored++;
                }
            }
            Storage.audit(c, id, "STORE", stored + " cards");
            return stored;
        }).whenComplete((stored, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(id);
            if (error != null) {
                plugin.getLogger().severe("Storing cards failed for " + id + ": " + error);
                plugin.delivery().deliver(online, id, removed);
                return;
            }
            if (online != null) {
                Msg.ok(online, "Stored " + stored + " card(s).");
                then.run();
            }
        }));
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Your stored cards: take out, sell, or put your inventory cards in. */
public final class StorageMenu extends CardPageMenu {

    private static final int STORE_SLOT = 47;
    private static final int TARGET_SLOT = 48;
    private static final int SELL_SLOT = 51;

    public StorageMenu(CardShopPlugin plugin, List<CardRecord> stored, boolean toInventory, int page) {
        super(plugin, "Card Storage", stored, page, "Left: take out - Shift-right: sell");
        set(STORE_SLOT, icon(Material.HOPPER, "Store inventory cards", NamedTextColor.GREEN,
                lore(null, null, "store them all")));
        set(TARGET_SLOT, icon(toInventory ? Material.PLAYER_HEAD : Material.CHEST,
                "New cards go to: " + (toInventory ? "Inventory" : "Storage"), NamedTextColor.AQUA,
                lore(null, List.of("Cards stored: " + count()), "switch")));
        set(SELL_SLOT, icon(Material.EMERALD, "Sell Common and Uncommon", NamedTextColor.GOLD,
                lore(List.of("Sells them to the buylist."), List.of("Shift-click to confirm"), null)));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (navigate(player, slot)) {
            return;
        }
        Runnable again = () -> show(player, page);
        if (slot == STORE_SLOT) {
            plugin.cardStorage().storeAll(player, again);
        } else if (slot == TARGET_SLOT) {
            plugin.cardStorage().toggle(player, again);
        } else if (slot == SELL_SLOT && click.isShiftClick()) {
            plugin.cardStorage().sell(player, null, Rarity.UNCOMMON, again);
        } else if (at(slot) != null) {
            if (click == ClickType.LEFT) {
                plugin.cardStorage().withdraw(player, at(slot).uuid(), again);
            } else if (click == ClickType.SHIFT_RIGHT) {
                plugin.cardStorage().sell(player, at(slot).uuid(), Rarity.COMMON, again);
            } else {
                Msg.info(player, "Left-click takes the card out, shift-right-click sells it.");
            }
        }
    }

    @Override
    protected void show(Player player, int otherPage) {
        plugin.menus().storage(player, otherPage);
    }
}

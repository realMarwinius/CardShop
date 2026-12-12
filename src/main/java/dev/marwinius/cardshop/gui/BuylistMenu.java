package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * Read-only price list. While it is open, clicking a card in your own inventory sells it.
 * The top items are display copies without a UUID, so they can never be sold or taken.
 */
public final class BuylistMenu implements InventoryHolder {

    public static final int SIZE = 54;
    public static final int SELL_ALL_SLOT = 49;
    public static final int MAX_CARDS = 45;

    private final Inventory inventory;

    public BuylistMenu(CardShopPlugin plugin) {
        this.inventory = plugin.getServer().createInventory(this, SIZE,
                Component.text("Buylist - click your cards to sell"));
        int slot = 0;
        for (CardDefinition def : plugin.cards().all()) {
            if (slot >= MAX_CARDS) {
                break;
            }
            inventory.setItem(slot++, plugin.items().displayCard(def, plugin.items().priceLines(
                    plugin.settings().conditions().values(), condition -> plugin.buylist().price(def, condition))));
        }
        inventory.setItem(45, button(Material.BOOK, "How it works", NamedTextColor.YELLOW, List.of(
                Msg.plain("Left-click a card in YOUR inventory", NamedTextColor.GRAY),
                Msg.plain("to sell it instantly.", NamedTextColor.GRAY),
                Msg.plain("Epic or better: shift-click.", NamedTextColor.GRAY),
                Msg.plain("Better condition = more coins.", NamedTextColor.GRAY),
                Msg.plain("Rate: " + Math.round(plugin.settings().buylistRate() * 100) + "% of card value",
                        NamedTextColor.DARK_GRAY))));
        inventory.setItem(SELL_ALL_SLOT, button(Material.EMERALD, "Sell ALL cards", NamedTextColor.GREEN, List.of(
                Msg.plain("Sells every card in your inventory", NamedTextColor.GRAY),
                Msg.plain("(not armor or off-hand).", NamedTextColor.GRAY))));
    }

    private static ItemStack button(Material material, String name, NamedTextColor color, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Msg.plain(name, color));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}

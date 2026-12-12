package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Price list. While it is open, clicking a card in your own inventory sells it.
 * The shown cards are display copies without a UUID, so they can never be sold or taken.
 */
public final class BuylistMenu extends SetMenu {

    private static final int SELL_ALL_SLOT = 53;

    public BuylistMenu(CardShopPlugin plugin, String wanted) {
        super(plugin, "Buylist", wanted);
        int slot = 0;
        for (CardDefinition def : plugin.cards().inSet(set)) {
            if (slot >= 45) {
                break;
            }
            set(slot++, plugin.items().displayCard(def, plugin.items().priceLines(
                    plugin.settings().conditions().values(), condition -> plugin.buylist().price(def, condition))));
        }
        set(51, icon(Material.BOOK, "How it works", NamedTextColor.YELLOW, lore(List.of(
                        "Click a card in YOUR inventory", "to sell it instantly.", "Epic or better: shift-click.",
                        "Graded cards pay by their grade."),
                List.of("Rate: " + Math.round(plugin.settings().buylistRate() * 100) + "% of card value"), null)));
        set(SELL_ALL_SLOT, icon(Material.EMERALD, "Sell ALL cards", NamedTextColor.GREEN, lore(
                List.of("Every card in your inventory", "(not armor or off-hand)."), null, "sell everything")));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (navigate(player, slot)) {
            return;
        }
        if (slot == SELL_ALL_SLOT && click == ClickType.LEFT) {
            plugin.buylist().sellAll(player);
        }
    }

    @Override
    public void clickOwn(Player player, int slot, ItemStack item, ClickType click) {
        // Only plain left/shift-left clicks sell, so a misclick (drop key, number key...) never sells.
        if (!plugin.items().isCard(item) || (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT)) {
            return;
        }
        if (click == ClickType.LEFT && plugin.buylist().needsShiftClick(item)) {
            Msg.error(player, "This card is Epic or better. Shift-click to sell it.");
            return;
        }
        ItemStack card = item.clone();
        player.getInventory().setItem(slot, null);
        plugin.buylist().sell(player, List.of(card));
    }

    @Override
    protected void open(Player player, String otherSet) {
        plugin.menus().buylist(player, otherSet);
    }
}

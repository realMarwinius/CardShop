package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Handles clicks in the buylist and collection menus. Nothing can be taken out of them. */
public final class MenuListener implements Listener {

    private final CardShopPlugin plugin;

    public MenuListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder(false);
        if (!(holder instanceof BuylistMenu) && !(holder instanceof CollectionMenu)) {
            return;
        }
        // Menus are read-only: cancel every click, then act on the ones we care about.
        event.setCancelled(true);
        if (!(holder instanceof BuylistMenu) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory clicked = event.getClickedInventory();
        if (clicked == null) {
            return;
        }
        if (clicked.equals(event.getView().getTopInventory())) {
            if (event.getSlot() == BuylistMenu.SELL_ALL_SLOT) {
                plugin.buylist().sellAll(player);
            }
            return;
        }
        // Click in the player's own inventory: sell that card.
        // Only plain left/shift-left clicks sell, so a misclick (drop key, number key...) never sells.
        ItemStack item = event.getCurrentItem();
        if (!plugin.items().isCard(item)) {
            return;
        }
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT) {
            return;
        }
        if (click == ClickType.LEFT && plugin.buylist().needsShiftClick(item)) {
            Msg.error(player, "This card is Epic or better. Shift-click to sell it.");
            return;
        }
        ItemStack card = item.clone();
        clicked.setItem(event.getSlot(), null);
        plugin.buylist().sell(player, List.of(card));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder holder = event.getView().getTopInventory().getHolder(false);
        if (holder instanceof BuylistMenu || holder instanceof CollectionMenu) {
            event.setCancelled(true);
        }
    }
}

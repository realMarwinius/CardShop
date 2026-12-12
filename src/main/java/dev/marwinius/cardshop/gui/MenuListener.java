package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

/** Passes clicks to the open CardShop menu. Nothing can be taken out of or put into a menu. */
public final class MenuListener implements Listener {

    private final CardShopPlugin plugin;

    public MenuListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Menu menu)) {
            return;
        }
        event.setCancelled(true);
        Inventory clicked = event.getClickedInventory();
        if (clicked == null || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (clicked.equals(event.getView().getTopInventory())) {
            // Acting on the next tick: closing or swapping inventories inside a click event is unsafe.
            int slot = event.getSlot();
            var click = event.getClick();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (player.getOpenInventory().getTopInventory().getHolder(false) == menu) {
                    menu.click(player, slot, click);
                }
            });
        } else if (event.getCurrentItem() != null) {
            menu.clickOwn(player, event.getSlot(), event.getCurrentItem().clone(), event.getClick());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) {
            event.setCancelled(true);
        }
    }
}

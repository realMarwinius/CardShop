package dev.marwinius.cardshop.listener;

import dev.marwinius.cardshop.CardShopPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;

import java.util.EnumSet;
import java.util.Set;

/**
 * Cards are paper and packs are books. This stops them being crafted, enchanted,
 * traded to villagers or smelted, which would destroy or change them.
 */
public final class ProtectionListener implements Listener {

    private static final Set<InventoryType> BLOCKED = EnumSet.of(
            InventoryType.WORKBENCH, InventoryType.ANVIL, InventoryType.ENCHANTING, InventoryType.GRINDSTONE,
            InventoryType.CARTOGRAPHY, InventoryType.LOOM, InventoryType.SMITHING, InventoryType.STONECUTTER,
            InventoryType.MERCHANT, InventoryType.BEACON, InventoryType.BREWING, InventoryType.FURNACE,
            InventoryType.BLAST_FURNACE, InventoryType.SMOKER, InventoryType.CRAFTER, InventoryType.LECTERN);

    private final CardShopPlugin plugin;

    public ProtectionListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** No crafting with cards or packs (2x2 and 3x3 grid). */
    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (plugin.items().isShopItem(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    /** No putting cards or packs into crafting stations, furnaces, villager trades etc. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!BLOCKED.contains(event.getView().getTopInventory().getType())) {
            return;
        }
        boolean involved = plugin.items().isShopItem(event.getCurrentItem())
                || plugin.items().isShopItem(event.getCursor());
        if (!involved && event.getHotbarButton() >= 0) {
            involved = plugin.items().isShopItem(event.getWhoClicked().getInventory().getItem(event.getHotbarButton()));
        }
        if (!involved && event.getClick() == ClickType.SWAP_OFFHAND) {
            involved = plugin.items().isShopItem(event.getWhoClicked().getInventory().getItemInOffHand());
        }
        if (involved) {
            event.setCancelled(true);
        }
    }

    /** Hoppers and droppers can't feed cards/packs into a crafter, furnace etc. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMove(InventoryMoveItemEvent event) {
        if (BLOCKED.contains(event.getDestination().getType()) && plugin.items().isShopItem(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (BLOCKED.contains(event.getView().getTopInventory().getType())
                && plugin.items().isShopItem(event.getOldCursor())) {
            event.setCancelled(true);
        }
    }
}

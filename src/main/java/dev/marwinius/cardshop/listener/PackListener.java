package dev.marwinius.cardshop.listener;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Right-click a pack to open it. */
public final class PackListener implements Listener {

    private final CardShopPlugin plugin;

    public PackListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (plugin.openings().isOpeningOrJustFinished(event.getPlayer().getUniqueId())) {
            return; // clicks during (or right after) an opening belong to the opening
        }
        ItemStack item = event.getItem();
        if (!plugin.items().isPack(item)) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
        if (event.getHand() != EquipmentSlot.HAND) {
            Msg.error(event.getPlayer(), "Hold the pack in your main hand to open it.");
            return;
        }
        plugin.packs().open(event.getPlayer());
    }
}

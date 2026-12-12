package dev.marwinius.cardshop.listener;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Open a pack by right-clicking OR hitting (left-click) with it in the main hand.
 * A hit is detected from the arm swing, because a left-click on air doesn't always reach the server as a click.
 */
public final class PackListener implements Listener {

    private static final long DEDUPE_MS = 250;

    private final CardShopPlugin plugin;
    /** One click can fire several events (swing + interact); only the first one counts. */
    private final Map<UUID, Long> lastAttempt = new HashMap<>();

    public PackListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action == Action.PHYSICAL) {
            return;
        }
        Player player = event.getPlayer();
        if (plugin.openings().isOpeningOrJustFinished(player.getUniqueId())) {
            return; // clicks during (or right after) an opening belong to the opening
        }
        ItemStack item = event.getItem();
        if (!plugin.items().isPack(item)) {
            return;
        }
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
        if (event.getHand() != EquipmentSlot.HAND) {
            Msg.error(player, "Hold the pack in your main hand to open it.");
            return;
        }
        tryOpen(player);
    }

    /** A hit (left-click), including on air. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        Player player = event.getPlayer();
        if (plugin.openings().isOpeningOrJustFinished(player.getUniqueId())) {
            return;
        }
        if (plugin.items().isPack(player.getInventory().getItemInMainHand())) {
            tryOpen(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastAttempt.remove(event.getPlayer().getUniqueId());
    }

    private void tryOpen(Player player) {
        long now = System.currentTimeMillis();
        Long last = lastAttempt.put(player.getUniqueId(), now);
        if (last != null && now - last < DEDUPE_MS) {
            return;
        }
        plugin.packs().open(player);
    }
}

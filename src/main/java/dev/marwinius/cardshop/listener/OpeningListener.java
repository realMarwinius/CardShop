package dev.marwinius.cardshop.listener;

import dev.marwinius.cardshop.CardShopPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * While a player opens a pack: every click advances the opening, the player can't walk away,
 * and dying / teleporting / changing world ends it (the cards are never lost).
 */
public final class OpeningListener implements Listener {

    private final CardShopPlugin plugin;

    public OpeningListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean opening(Player player) {
        return plugin.openings().isOpening(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!opening(player)) {
            return;
        }
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        Action action = event.getAction();
        // Any hand counts (the main hand is often empty during an opening);
        // the click cooldown filters the duplicate main/off-hand events.
        boolean left = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        boolean right = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;
        if (left || right) {
            plugin.openings().click(player, player.isSneaking());
        }
    }

    /** A hit (left-click) on air doesn't always fire an interact event, but it always swings the arm. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwing(PlayerAnimationEvent event) {
        Player player = event.getPlayer();
        if (opening(player)) {
            plugin.openings().click(player, player.isSneaking());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (opening(player)) {
            event.setCancelled(true);
            plugin.openings().click(player, player.isSneaking());
        }
    }

    /** Armor stands fire this one instead. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        Player player = event.getPlayer();
        if (opening(player)) {
            event.setCancelled(true);
            plugin.openings().click(player, player.isSneaking());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && opening(player)) {
            event.setCancelled(true);
            plugin.openings().click(player, player.isSneaking());
        }
    }

    /** Keep the player in place so the cards stay in front of them (looking around is fine). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!opening(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            event.setTo(back);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (opening(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        // Our own position freeze (onMove) is applied by the server as a tiny teleport: ignore those.
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getWorld() != null && from.getWorld().equals(to.getWorld()) && from.distanceSquared(to) < 1.0) {
            return;
        }
        if (opening(event.getPlayer())) {
            plugin.openings().flush(event.getPlayer());
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        if (opening(event.getPlayer())) {
            plugin.openings().flush(event.getPlayer());
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        if (opening(event.getPlayer())) {
            plugin.openings().flush(event.getPlayer());
        }
    }
}

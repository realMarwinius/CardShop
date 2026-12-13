package dev.marwinius.cardshop.listener;

import dev.marwinius.cardshop.CardShopPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

public final class PlayerListener implements Listener {

    private final CardShopPlugin plugin;

    public PlayerListener(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.economy().ensureAccount(event.getPlayer());
        plugin.resourcePack().send(event.getPlayer());
        plugin.customers().load(event.getPlayer().getUniqueId());
        plugin.islands().join(event.getPlayer());
        // Hand out anything that was waiting (bought/pulled while offline, full inventory, restart...)
        plugin.delivery().claim(event.getPlayer(), true);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        // Items that arrived while the player was dead were kept in the database.
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                plugin.delivery().claim(player, true);
            }
        }, 1L);
    }

    /** Logs what happened with the resource pack, to find out why someone has no textures. */
    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        PlayerResourcePackStatusEvent.Status status = event.getStatus();
        String name = event.getPlayer().getName();
        switch (status) {
            case SUCCESSFULLY_LOADED -> plugin.getLogger().info(name + " loaded the resource pack.");
            case DECLINED -> plugin.getLogger().info(name + " declined the resource pack.");
            case ACCEPTED, DOWNLOADED -> {
                // in progress
            }
            default -> plugin.getLogger().warning(name + ": resource pack problem: " + status
                    + " (if the plugin hosts the pack: is resource-pack.host.port open?)");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Leaving during a pack opening: give the cards now so nothing is lost.
        plugin.openings().flush(event.getPlayer());
        plugin.battles().cancel(event.getPlayer().getUniqueId());
        plugin.customers().unload(event.getPlayer().getUniqueId());
        plugin.islands().quit(event.getPlayer().getUniqueId());
    }
}

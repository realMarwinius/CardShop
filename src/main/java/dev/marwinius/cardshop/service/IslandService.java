package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.util.Msg;
import dev.marwinius.cardshop.world.VoidGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Every player gets their own island shop in a world of its own ("islands.world", empty void). Islands sit in a
 * grid far apart, are built once on the first join and can be expanded to level 2 and 3. Other players may visit,
 * but nobody can change anything there (admins can still build).
 */
public final class IslandService implements Listener {

    private static final int COLUMNS = 50;

    /** An online player's island. */
    public record Island(int index, int level, boolean built) {
    }

    private final CardShopPlugin plugin;
    private final Map<UUID, Island> islands = new HashMap<>();
    private World world;

    public IslandService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("islands.enabled", true) && world != null;
    }

    private int height() {
        return plugin.getConfig().getInt("islands.height", 100);
    }

    private int spacing() {
        return Math.max(200, plugin.getConfig().getInt("islands.spacing", 300));
    }

    /** Creates (or loads) the island world. */
    public void start() {
        if (!plugin.getConfig().getBoolean("islands.enabled", true)) {
            return;
        }
        String name = plugin.getConfig().getString("islands.world", "cardshop_islands");
        world = plugin.getServer().getWorld(name);
        if (world == null) {
            plugin.getLogger().info("Creating the island world " + name + "...");
            world = new WorldCreator(name).generator(new VoidGenerator(height())).generateStructures(false)
                    .createWorld();
        }
        if (world == null) {
            plugin.getLogger().severe("Could not create the island world " + name + ". Islands are off.");
            return;
        }
        world.setSpawnLocation(0, height() + 1, 0);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            join(player);
        }
    }

    public World world() {
        return world;
    }

    private boolean inWorld(World w) {
        return world != null && world.equals(w);
    }

    /** The centre of an island: its shop's origin. */
    private Location center(int index) {
        int col = index % COLUMNS;
        int row = index / COLUMNS;
        return new Location(world, (col - COLUMNS / 2) * (double) spacing() + 0.5, height(),
                row * (double) spacing() + 0.5);
    }

    private Location spawn(Island island) {
        Location spawn = plugin.shopBuilder().marker(island.level(), center(island.index()), "spawn");
        return spawn != null ? spawn : center(island.index()).add(0, 1, 6);
    }

    public Island island(UUID player) {
        return islands.get(player);
    }

    // ---- Join / build ----

    /** Loads the player's island, giving them one if they have none, and builds it if needed. */
    public void join(Player player) {
        if (!enabled()) {
            return;
        }
        UUID id = player.getUniqueId();
        plugin.database().transaction(c -> {
            Storage.IslandRow row = Storage.island(c, id);
            if (row == null) {
                Storage.newIsland(c, id);
                row = Storage.island(c, id);
            }
            return row;
        }).whenComplete((row, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not load the island of " + id, error);
                return;
            }
            if (plugin.getServer().getPlayer(id) == null) {
                return;
            }
            Island island = new Island(row.index(), row.level(), row.built());
            islands.put(id, island);
            if (!island.built()) {
                build(id, player.getName(), island, true);
            }
        }));
    }

    public void quit(UUID player) {
        islands.remove(player);
    }

    private void build(UUID id, String name, Island island, boolean first) {
        Location center = center(island.index());
        plugin.shopBuilder().build(center, island.level(), id, name, ok -> {
            if (!ok) {
                plugin.getLogger().warning("Building the island of " + name + " failed; it is tried again on join.");
                return;
            }
            plugin.database().transaction(c -> {
                Storage.setIsland(c, id, island.level(), true);
                return null;
            }).exceptionally(error -> {
                plugin.getLogger().log(Level.SEVERE, "Could not save the island of " + id, error);
                return null;
            });
            Island built = new Island(island.index(), island.level(), true);
            if (islands.containsKey(id)) {
                islands.put(id, built);
            }
            // anyone standing on the island goes to its entrance, so nobody is stuck in a new wall
            Location spawn = spawn(built);
            int reach = plugin.shopBuilder().reach(built.level());
            for (Player near : world.getPlayers()) {
                Location at = near.getLocation();
                if (Math.abs(at.getX() - center.getX()) <= reach && Math.abs(at.getZ() - center.getZ()) <= reach) {
                    near.teleport(spawn);
                }
            }
            Player owner = plugin.getServer().getPlayer(id);
            if (owner != null) {
                Msg.ok(owner, first ? "Your own card shop island is ready! Type /island to go there."
                        : "Your island is now level " + built.level() + "!");
                owner.playSound(owner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            }
        });
    }

    // ---- Travel ----

    public void home(Player player) {
        Island island = islands.get(player.getUniqueId());
        if (!enabled() || island == null) {
            Msg.error(player, "Islands are not available right now.");
            return;
        }
        if (!island.built()) {
            Msg.info(player, "Your island is still being built. Try again in a moment.");
            return;
        }
        player.teleport(spawn(island));
        player.showTitle(Title.title(Component.text("Your Card Shop", NamedTextColor.GOLD),
                Component.text("Right-click a display to fill it", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
    }

    /** Visits someone else's island (look only). */
    public void visit(Player player, String name) {
        if (!enabled()) {
            Msg.error(player, "Islands are not available right now.");
            return;
        }
        UUID id = player.getUniqueId();
        plugin.database().submit(c -> Storage.islandByName(c, name)).whenComplete((row, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online == null) {
                return;
            }
            if (error != null || row == null || !row.built()) {
                Msg.error(online, "No shop found for " + name + ".");
                return;
            }
            visit(online, row);
        }));
    }

    public void visit(Player player, Storage.IslandRow row) {
        if (row.player().equals(player.getUniqueId())) {
            home(player);
            return;
        }
        player.teleport(spawn(new Island(row.index(), row.level(), true)));
        player.showTitle(Title.title(Component.text(row.name() + "'s Card Shop", NamedTextColor.GOLD),
                Component.text(ShopService.starText(row.rating()) + "  just looking around", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(400))));
    }

    // ---- Expanding ----

    private static long listValue(List<?> list, int index, long fallback) {
        if (index < list.size() && list.get(index) instanceof Number number) {
            return number.longValue();
        }
        return fallback;
    }

    /** Coins and player level needed to reach this island level. */
    public long expandCost(int toLevel) {
        return listValue(plugin.getConfig().getList("islands.expand-cost", List.of()), toLevel - 2,
                toLevel == 2 ? 25_000 : 100_000);
    }

    public int expandLevel(int toLevel) {
        return (int) listValue(plugin.getConfig().getList("islands.expand-level", List.of()), toLevel - 2,
                toLevel == 2 ? 6 : 12);
    }

    public void expand(Player player) {
        UUID id = player.getUniqueId();
        Island island = islands.get(id);
        if (!enabled() || island == null || !island.built()) {
            Msg.error(player, "Your island is not ready yet.");
            return;
        }
        if (plugin.shopBuilder().busy()) {
            Msg.error(player, "Another island is being built right now. Try again in a few seconds.");
            return;
        }
        var game = plugin.settings().gameplay();
        int to = island.level() + 1;
        plugin.actions().run(player, c -> {
            if (to > ShopBuilder.MAX_LEVEL) {
                throw new Refused("Your island is already as big as it gets.");
            }
            if (game.level(Storage.getXp(c, id)) < expandLevel(to)) {
                throw new Refused("You need level " + expandLevel(to) + " to expand your island.");
            }
            if (!Storage.trySpend(c, id, expandCost(to))) {
                throw new Refused("You need " + Msg.coins(expandCost(to)) + " coins to expand your island.");
            }
            Storage.setIsland(c, id, to, false);
            Storage.audit(c, id, "ISLAND_EXPAND", to + " for " + expandCost(to));
            return to;
        }, (online, level) -> {
            Island bigger = new Island(island.index(), level, false);
            islands.put(id, bigger);
            if (online != null) {
                Msg.ok(online, "Expanding your island to level " + level + "...");
                online.closeInventory();
            }
            build(id, player.getName(), bigger, false);
        });
    }

    // ---- Protection: nobody changes anything on the islands (admins excepted) ----

    private boolean blocked(Player player) {
        return inWorld(player.getWorld()) && !player.hasPermission("cardshop.admin");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true); // no trampling the garden
        } else if (event.getClickedBlock() != null) {
            event.setUseInteractedBlock(Event.Result.DENY); // no doors, barrels, pots... items still work
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && inWorld(player.getWorld())) {
            event.setCancelled(true);
            if (event.getCause() == EntityDamageEvent.DamageCause.VOID) {
                rescue(player);
            }
        }
    }

    /** Falling off an island: back to your own island (or the world spawn). */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo().getY() < height() - 60 && inWorld(event.getTo().getWorld())) {
            rescue(event.getPlayer());
        }
    }

    private void rescue(Player player) {
        Island own = islands.get(player.getUniqueId());
        player.teleport(own != null && own.built() ? spawn(own) : world.getSpawnLocation());
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        // only CardShop's own customers (spawned by the plugin) appear on the islands
        if (inWorld(event.getEntity().getWorld()) && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            event.setCancelled(true);
        }
    }

    // The islands stay exactly as built: no flowing water, spreading grass, growing crops or falling leaves.
    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(BlockGrowEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent event) {
        if (inWorld(event.getBlock().getWorld())) {
            event.setCancelled(true);
        }
    }
}

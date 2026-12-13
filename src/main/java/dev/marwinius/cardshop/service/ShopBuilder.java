package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Player;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Places the ready-made island shop (shop_template.txt, made by tools/shop_template.py) and sets it up as a
 * player's shop. One layer per tick, so even the whole island doesn't cause a lag spike.
 */
public final class ShopBuilder {

    /** The parsed template. Coordinates are template blocks; markers are template positions. */
    private record Template(int width, int height, int depth, int[] origin, Map<Character, BlockData> palette,
                            List<String[]> layers, Map<String, double[]> markers) {
    }

    private final CardShopPlugin plugin;
    private boolean building;

    public ShopBuilder(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    private Template load() throws IOException {
        try (InputStream in = plugin.getResource("shop_template.txt")) {
            if (in == null) {
                throw new IOException("shop_template.txt is missing from the jar");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            int[] size = null;
            int[] origin = null;
            Map<Character, BlockData> palette = new HashMap<>();
            Map<String, double[]> markers = new HashMap<>();
            List<String[]> layers = new ArrayList<>();
            List<String> rows = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#")) {
                    continue;
                }
                if (rows != null && !line.startsWith("layer ")) {
                    rows.add(line);
                    continue;
                }
                String[] parts = line.trim().split(" ");
                switch (parts[0]) {
                    case "size" -> size = new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                            Integer.parseInt(parts[3])};
                    case "origin" -> origin = new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                            Integer.parseInt(parts[3])};
                    case "palette" -> {
                        try {
                            palette.put(parts[1].charAt(0), Bukkit.createBlockData(parts[2]));
                        } catch (IllegalArgumentException e) {
                            // a block this Minecraft version doesn't know: leave it out instead of failing
                            plugin.getLogger().warning("Shop template: skipping unknown block " + parts[2]);
                        }
                    }
                    case "marker" -> markers.put(parts[1], new double[]{Double.parseDouble(parts[2]),
                            Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Double.parseDouble(parts[5])});
                    case "layer" -> {
                        if (rows != null) {
                            layers.add(rows.toArray(String[]::new));
                        }
                        rows = new ArrayList<>();
                    }
                    default -> {
                    }
                }
            }
            if (rows != null) {
                layers.add(rows.toArray(String[]::new));
            }
            if (size == null || origin == null || layers.size() != size[1]) {
                throw new IOException("shop_template.txt is broken");
            }
            return new Template(size[0], size[1], size[2], origin, palette, layers, markers);
        }
    }

    /** Where the template starts (its 0,0,0 corner) when the player stands at the origin. */
    private static Location base(Template t, Location feet) {
        return new Location(feet.getWorld(), feet.getBlockX() - t.origin()[0], feet.getBlockY() - t.origin()[1],
                feet.getBlockZ() - t.origin()[2]);
    }

    /** Tells the admin what will be replaced. */
    public void describe(Player admin) {
        try {
            Template t = load();
            Msg.info(admin, "This builds a floating island shop centered on you: " + t.width() + " x " + t.depth()
                    + " blocks, " + t.height() + " high. Blocks in that area are replaced and can't be undone.");
            Msg.info(admin, "The shop door faces south. Run it again with \"confirm\" at the end.");
        } catch (IOException | IllegalArgumentException e) {
            Msg.error(admin, "The shop template can't be read: " + e.getMessage());
        }
    }

    public void build(Player admin, Player owner) {
        if (building) {
            Msg.error(admin, "A shop is already being built.");
            return;
        }
        Template t;
        try {
            t = load();
        } catch (IOException | IllegalArgumentException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read shop_template.txt", e);
            Msg.error(admin, "The shop template can't be read, see the console.");
            return;
        }
        Location base = base(t, admin.getLocation());
        World world = base.getWorld();
        if (base.getBlockY() < world.getMinHeight() || base.getBlockY() + t.height() > world.getMaxHeight()) {
            Msg.error(admin, "Not enough room above or below you. Move up or down.");
            return;
        }
        building = true;
        BlockData air = Material.AIR.createBlockData();
        UUID adminId = admin.getUniqueId();
        UUID ownerId = owner.getUniqueId();
        String ownerName = owner.getName();
        Msg.info(admin, "Building the shop...");
        int[] layer = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            try {
                if (layer[0] < t.height()) {
                    String[] rows = t.layers().get(layer[0]);
                    for (int z = 0; z < rows.length && z < t.depth(); z++) {
                        String row = rows[z];
                        for (int x = 0; x < row.length() && x < t.width(); x++) {
                            char c = row.charAt(x);
                            if (c == ' ') {
                                continue;
                            }
                            BlockData data = c == '.' ? air : t.palette().get(c);
                            if (data != null) {
                                world.getBlockAt(base.getBlockX() + x, base.getBlockY() + layer[0],
                                        base.getBlockZ() + z).setBlockData(data, false);
                            }
                        }
                    }
                    layer[0]++;
                    return;
                }
                task.cancel();
                building = false;
                finish(t, base, adminId, ownerId, ownerName);
            } catch (RuntimeException e) {
                task.cancel();
                building = false;
                plugin.getLogger().log(Level.SEVERE, "Building the shop failed", e);
                Player online = plugin.getServer().getPlayer(adminId);
                if (online != null) {
                    Msg.error(online, "Building the shop failed, see the console.");
                }
            }
        }, 1L, 1L);
    }

    private Location at(Template t, Location base, String marker) {
        double[] m = t.markers().get(marker);
        if (m == null) {
            return null;
        }
        Location loc = base.clone().add(m[0], m[1], m[2]);
        loc.setYaw((float) m[3]);
        loc.setPitch(0);
        return loc;
    }

    private void finish(Template t, Location base, UUID adminId, UUID ownerId, String ownerName) {
        Location sign = at(t, base, "sign");
        if (sign != null && sign.getBlock().getState() instanceof Sign state) {
            var front = state.getSide(Side.FRONT);
            front.line(0, Component.text("~ ~ ~", NamedTextColor.GOLD));
            front.line(1, Component.text("CARD SHOP", NamedTextColor.DARK_RED));
            front.line(2, Component.text(ownerName, NamedTextColor.BLACK));
            front.line(3, Component.text("~ ~ ~", NamedTextColor.GOLD));
            state.setWaxed(true);
            state.update(true, false);
        }
        Location door = at(t, base, "door");
        Location counter = at(t, base, "counter");
        Location display = at(t, base, "display");
        Location path = at(t, base, "path");
        List<Location> shelves = new ArrayList<>();
        List<Location> stands = new ArrayList<>();
        for (int i = 0; t.markers().containsKey("shelf" + i); i++) {
            shelves.add(at(t, base, "shelf" + i));
            Location stand = at(t, base, "stand" + i);
            stands.add(stand != null ? stand : counter);
        }
        plugin.customers().install(ownerId, door, path == null ? List.of() : List.of(path), counter, display,
                shelves, stands);

        Player admin = plugin.getServer().getPlayer(adminId);
        Location owner = at(t, base, "owner");
        if (admin != null) {
            if (owner != null) {
                admin.teleport(owner);
            }
            Msg.ok(admin, "The shop of " + ownerName + " is built and open!");
            Msg.info(admin, "Right-click an empty shelf (the face-down cards) to put a card on it. "
                    + "Customers come in while someone is nearby.");
        }
    }
}

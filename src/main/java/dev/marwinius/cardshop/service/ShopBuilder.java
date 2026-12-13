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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Places the ready-made island shops (shop_template_1..3.txt, made by tools/shop_template.py) and sets them up as
 * a player's shop. One layer per tick and one island at a time, so building never causes a lag spike.
 */
public final class ShopBuilder {

    public static final int MAX_LEVEL = 3;

    /** The parsed template. Coordinates are template blocks; markers are template positions. */
    private record Template(int width, int height, int depth, int[] origin, Map<Character, BlockData> palette,
                            List<String[]> layers, Map<String, double[]> markers) {
    }

    private record Job(Location feet, int level, UUID owner, String ownerName, Consumer<Boolean> done) {
    }

    private final CardShopPlugin plugin;
    private final Map<Integer, Template> templates = new HashMap<>();
    private final Deque<Job> queue = new ArrayDeque<>();
    private boolean building;

    public ShopBuilder(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    private Template template(int level) throws IOException {
        Template cached = templates.get(level);
        if (cached != null) {
            return cached;
        }
        String file = "shop_template_" + level + ".txt";
        try (InputStream in = plugin.getResource(file)) {
            if (in == null) {
                throw new IOException(file + " is missing from the jar");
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
                throw new IOException(file + " is broken");
            }
            Template template = new Template(size[0], size[1], size[2], origin, palette, layers, markers);
            templates.put(level, template);
            return template;
        }
    }

    /** Where the template starts (its 0,0,0 corner) when its origin is at feet. */
    private static Location base(Template t, Location feet) {
        return new Location(feet.getWorld(), feet.getBlockX() - t.origin()[0], feet.getBlockY() - t.origin()[1],
                feet.getBlockZ() - t.origin()[2]);
    }

    /** A marker of a built shop (spawn, owner, counter...), or null. */
    public Location marker(int level, Location feet, String name) {
        try {
            Template t = template(level);
            return at(t, base(t, feet), name);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Half the width of a template: how far from the centre it reaches. */
    public int reach(int level) {
        try {
            return template(level).width() / 2 + 1;
        } catch (IOException | IllegalArgumentException e) {
            return 30;
        }
    }

    // ---- Admin command ----

    /** Tells the admin what will be replaced. */
    public void describe(Player admin, int level) {
        try {
            Template t = template(level);
            Msg.info(admin, "This builds a level " + level + " island shop centered on you: " + t.width() + " x "
                    + t.depth() + " blocks, " + t.height() + " high. Blocks in that area are replaced and can't be "
                    + "undone.");
            Msg.info(admin, "The shop door faces south. Run it again with \"confirm\" at the end.");
        } catch (IOException | IllegalArgumentException e) {
            Msg.error(admin, "The shop template can't be read: " + e.getMessage());
        }
    }

    public void buildHere(Player admin, Player owner, int level) {
        UUID adminId = admin.getUniqueId();
        Location feet = admin.getLocation();
        Msg.info(admin, "Building the shop...");
        build(feet, level, owner.getUniqueId(), owner.getName(), ok -> {
            Player online = plugin.getServer().getPlayer(adminId);
            if (online == null) {
                return;
            }
            if (!ok) {
                Msg.error(online, "Building the shop failed, see the console.");
                return;
            }
            Location spot = marker(level, feet, "owner");
            if (spot != null) {
                online.teleport(spot);
            }
            Msg.ok(online, "The shop of " + owner.getName() + " is built and open!");
            Msg.info(online, "Right-click a card display to fill it: face-down cards are free spots.");
        });
    }

    // ---- Building ----

    /** Builds (queued) a shop with its origin at feet and sets it up for the owner. done gets true if it worked. */
    public void build(Location feet, int level, UUID owner, String ownerName, Consumer<Boolean> done) {
        queue.add(new Job(feet.clone(), level, owner, ownerName, done));
        next();
    }

    public boolean busy() {
        return building || !queue.isEmpty();
    }

    private void next() {
        if (building || queue.isEmpty()) {
            return;
        }
        Job job = queue.poll();
        Template t;
        try {
            t = template(job.level());
        } catch (IOException | IllegalArgumentException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not read the shop template " + job.level(), e);
            job.done().accept(false);
            next();
            return;
        }
        Location base = base(t, job.feet());
        World world = base.getWorld();
        if (world == null || base.getBlockY() < world.getMinHeight()
                || base.getBlockY() + t.height() > world.getMaxHeight()) {
            plugin.getLogger().warning("No room to build a shop at " + job.feet());
            job.done().accept(false);
            next();
            return;
        }
        building = true;
        BlockData air = Material.AIR.createBlockData();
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
                finish(t, base, job.owner(), job.ownerName());
                building = false;
                job.done().accept(true);
                next();
            } catch (RuntimeException e) {
                task.cancel();
                building = false;
                plugin.getLogger().log(Level.SEVERE, "Building a shop failed", e);
                job.done().accept(false);
                next();
            }
        }, 1L, 1L);
    }

    private static Location at(Template t, Location base, String marker) {
        double[] m = t.markers().get(marker);
        if (m == null) {
            return null;
        }
        Location loc = base.clone().add(m[0], m[1], m[2]);
        loc.setYaw((float) m[3]);
        loc.setPitch(0);
        return loc;
    }

    private void finish(Template t, Location base, UUID ownerId, String ownerName) {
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
        Location counter = at(t, base, "counter");
        Location path = at(t, base, "path");
        List<Location> cases = new ArrayList<>();
        for (int i = 0; t.markers().containsKey("case" + i); i++) {
            cases.add(at(t, base, "case" + i));
        }
        List<Location> racks = new ArrayList<>();
        List<Location> stands = new ArrayList<>();
        for (int i = 0; t.markers().containsKey("rack" + i); i++) {
            racks.add(at(t, base, "rack" + i));
            Location stand = at(t, base, "stand" + i);
            stands.add(stand != null ? stand : counter);
        }
        plugin.customers().install(ownerId, at(t, base, "door"), path == null ? List.of() : List.of(path), counter,
                null, racks, stands, cases);
    }
}

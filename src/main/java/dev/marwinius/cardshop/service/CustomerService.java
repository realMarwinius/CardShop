package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The card shop in the world. Each player can mark a door, a counter and a card display. Villager customers walk
 * from the door to the counter, buy a card from the shelves and walk out again.
 * <p>
 * Built to be cheap: a shop only "wakes up" while a player is near it. Customers have no AI and no pathfinding;
 * they are moved along the owner's path once per tick, and there is a cap per shop and for the whole server.
 * Nothing is saved in the world, so a crash or restart leaves no villagers behind. The sale itself is the same
 * database sale as before: if no one is watching, cards still sell without customers.
 */
public final class CustomerService implements Listener {

    private static final List<Villager.Type> TYPES = List.of(Villager.Type.PLAINS, Villager.Type.DESERT,
            Villager.Type.JUNGLE, Villager.Type.SAVANNA, Villager.Type.SNOW, Villager.Type.SWAMP, Villager.Type.TAIGA);
    private static final List<Villager.Profession> JOBS = List.of(Villager.Profession.NONE,
            Villager.Profession.FARMER, Villager.Profession.LIBRARIAN, Villager.Profession.CLERIC,
            Villager.Profession.CARTOGRAPHER, Villager.Profession.FISHERMAN, Villager.Profession.SHEPHERD,
            Villager.Profession.NITWIT, Villager.Profession.ARMORER, Villager.Profession.BUTCHER);
    private static final List<String> BROWSING = List.of("Just looking!", "Nice cards!", "Hmm, a bit pricey...",
            "I'll come back later.", "Got any Legendaries?", "My kid would love these.");
    private static final int MAX_PATH_POINTS = 8;
    private static final int MAX_AGE_TICKS = 20 * 120;
    /** Card racks per shop, and cards per rack. */
    private static final int MAX_RACKS = ShopService.MAX_SHELVES / ShopService.PER_RACK;
    private static final int PER_RACK = ShopService.PER_RACK;
    /** Where queueing customers stand, sideways from the counter spot (in blocks). */
    private static final double[] COUNTER_SPOTS = {0, -1.1, 1.1, -2.2};

    /** A saved point: where it is and which way it faces. */
    public record Spot(String world, double x, double y, double z, float yaw) {

        Location at(World w) {
            return new Location(w, x, y, z, yaw, 0);
        }

        double distance(Spot other) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    /** A player's shop in the world. Main thread only. */
    private static final class Place {
        Spot door;
        Spot counter;
        Spot display;
        final List<Spot> path = new ArrayList<>();
        /** Where each card rack is (its middle), and (optional) where a customer stands to look at it. */
        final List<Spot> shelves = new ArrayList<>();
        final List<Spot> stands = new ArrayList<>();
        /** Counter cases: cards lie flat on the counter. */
        final List<Spot> cases = new ArrayList<>();

        /** door, waypoints, counter */
        List<Spot> route() {
            List<Spot> route = new ArrayList<>();
            route.add(door);
            route.addAll(path);
            route.add(counter);
            return route;
        }

        double length() {
            List<Spot> route = route();
            double total = 0;
            for (int i = 0; i + 1 < route.size(); i++) {
                total += route.get(i).distance(route.get(i + 1));
            }
            return total;
        }

        String world() {
            return counter != null ? counter.world() : door != null ? door.world()
                    : display != null ? display.world() : path.isEmpty() ? null : path.getFirst().world();
        }
    }

    private enum State { ENTER, WALK, SHELF, COUNTER, WISH, BUYING, DONE, LEAVE }

    /**
     * One display in the world: a card rack (4 cards standing) or the counter case (4 cards lying, flat = true).
     * card = its middle, facing the way its front faces; stand = where customers look at it.
     */
    private record Shelf(Location card, Location stand, boolean flat) {
    }

    /** What a customer with a wish is looking for: any card of a set, or a rarity or better. */
    private record Wish(String set, Rarity rarity, String text) {

        boolean matches(CardDefinition def) {
            return def != null && (set != null ? def.set().equals(set) : def.rarity().atLeast(rarity));
        }
    }

    private static final class Customer {
        final Villager villager;
        UUID card;
        String cardId;
        String conditionId;
        long sellsAt;
        /** A customer with a wish waits at the counter until a matching card is on a display. */
        Wish wish;
        long wishUntil;
        /** Place in the queue at the counter, and where that is. */
        int queue = -1;
        Location spot;
        State state = State.ENTER;
        double distance;
        int ticks;
        int wait;
        int age;
        boolean hop;
        TextDisplay bubble;
        int bubbleTicks;
        // walking between the counter and a shelf
        Location walkFrom;
        Location walkTo;
        double walked;
        State after;
        int shelf = -1;
        boolean carrying;

        Customer(Villager villager, Storage.Listing listing) {
            this.villager = villager;
            take(listing);
        }

        void take(Storage.Listing listing) {
            this.card = listing == null ? null : listing.card();
            this.cardId = listing == null ? null : listing.cardId();
            this.conditionId = listing == null ? null : listing.conditionId();
            this.sellsAt = listing == null ? 0 : listing.sellsAt();
        }
    }

    /** A shop that someone is looking at. */
    private static final class Shop {
        final UUID owner;
        final World world;
        final List<Location> points = new ArrayList<>();
        final double[] at;
        final double length;
        final Location counter;
        final List<Customer> customers = new ArrayList<>();
        final List<Shelf> shelves = new ArrayList<>();
        final List<Entity> shown = new ArrayList<>();
        /** The last known shelves (from the database) and how many are open. */
        Storage.Listing[] slots = new Storage.Listing[ShopService.MAX_SHELVES];
        int open;
        /** Cards a customer has picked up and is carrying to the counter. */
        final Set<UUID> carried = new java.util.HashSet<>();
        /** Foil cards on display: they sparkle. */
        final List<Location> foil = new ArrayList<>();
        String rendered = "";
        boolean loading;
        int rating = 50;
        Customer wisher;

        int slotOf(UUID card) {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] != null && slots[i].card().equals(card)) {
                    return i;
                }
            }
            return -1;
        }

        Shop(UUID owner, World world, Place place) {
            this.owner = owner;
            this.world = world;
            for (Spot spot : place.route()) {
                points.add(spot.at(world));
            }
            at = new double[points.size()];
            for (int i = 1; i < points.size(); i++) {
                at[i] = at[i - 1] + points.get(i - 1).distance(points.get(i));
            }
            length = at[at.length - 1];
            counter = points.getLast();
            for (Spot spot : place.cases) {
                if (shelves.size() < MAX_RACKS) {
                    shelves.add(new Shelf(spot.at(world), counter, true));
                }
            }
            if (!place.shelves.isEmpty()) {
                for (int i = 0; i < place.shelves.size() && shelves.size() < MAX_RACKS; i++) {
                    Location stand = i < place.stands.size() ? place.stands.get(i).at(world) : counter;
                    shelves.add(new Shelf(place.shelves.get(i).at(world), stand, false));
                }
            } else if (place.display != null && place.cases.isEmpty()) {
                // three racks side by side at the display spot
                Location base = place.display.at(world);
                double yaw = Math.toRadians(place.display.yaw());
                Vector right = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
                for (int i = 0; i < MAX_RACKS; i++) {
                    Location rack = base.clone().add(right.clone().multiply((i - 1) * 1.15));
                    rack.setYaw(place.display.yaw());
                    shelves.add(new Shelf(rack, counter, false));
                }
            }
        }

        /** Where a customer is after walking this far, facing the way they walk. */
        Location point(double distance, boolean back) {
            int i = 0;
            while (i < at.length - 2 && distance > at[i + 1]) {
                i++;
            }
            Location a = points.get(i);
            Location b = points.get(i + 1);
            double segment = at[i + 1] - at[i];
            double t = segment <= 0 ? 1 : Math.max(0, Math.min(1, (distance - at[i]) / segment));
            Vector step = b.toVector().subtract(a.toVector());
            Location result = a.clone().add(step.clone().multiply(t));
            Vector facing = back ? step.multiply(-1) : step;
            facing.setY(0);
            if (facing.lengthSquared() > 1.0E-4) {
                result.setDirection(facing);
            }
            result.setPitch(0);
            return result;
        }
    }

    private final CardShopPlugin plugin;
    private final NamespacedKey tag;
    private final Map<UUID, Place> places = new HashMap<>();
    private final Map<UUID, Shop> active = new HashMap<>();
    /** Read by the database thread: cards a customer is about to buy, and owners whose customers do the selling. */
    private final Set<UUID> reserved = ConcurrentHashMap.newKeySet();
    private final Set<UUID> watched = ConcurrentHashMap.newKeySet();
    /** Clickable shelf hitboxes: entity -> (owner, shelf). */
    private record ShelfClick(UUID owner, int shelf) {
    }

    private final Map<UUID, ShelfClick> clicks = new HashMap<>();
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private BukkitTask ticker;
    private BukkitTask scanner;

    private boolean enabled;
    private List<String> worlds = List.of();
    private double viewDistance;
    private int perShop;
    private int maxCustomers;
    private double browseChance;
    private double speed;
    private double maxPath;
    private double wishChance;
    private int wishSeconds;
    private double wishBonus;

    public CustomerService(CardShopPlugin plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "shop_entity");
    }

    public void start() {
        loadConfig();
        for (World world : plugin.getServer().getWorlds()) {
            for (Entity entity : world.getEntities()) {
                removeIfOurs(entity);
            }
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            load(player.getUniqueId());
        }
        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        scanner = plugin.getServer().getScheduler().runTaskTimer(plugin, this::scan, 20L, 20L);
    }

    public void stop() {
        if (ticker != null) {
            ticker.cancel();
        }
        if (scanner != null) {
            scanner.cancel();
        }
        for (UUID owner : new ArrayList<>(active.keySet())) {
            sleep(owner);
        }
    }

    public void loadConfig() {
        var cfg = plugin.getConfig();
        enabled = cfg.getBoolean("shop-world.enabled", true);
        worlds = cfg.getStringList("shop-world.worlds");
        viewDistance = Math.max(8, cfg.getDouble("shop-world.view-distance", 32));
        perShop = Math.max(1, cfg.getInt("shop-world.customers-per-shop", 4));
        maxCustomers = Math.max(0, cfg.getInt("shop-world.max-customers", 40));
        wishChance = Math.max(0, Math.min(1, cfg.getDouble("shop-world.wish-chance", 0.01)));
        wishSeconds = Math.max(20, cfg.getInt("shop-world.wish-seconds", 150));
        wishBonus = Math.max(0, cfg.getDouble("shop-world.wish-bonus", 0.3));
        browseChance = Math.max(0, Math.min(1, cfg.getDouble("shop-world.browse-chance", 0.04)));
        speed = Math.max(0.03, Math.min(0.5, cfg.getDouble("shop-world.walk-speed", 0.12)));
        maxPath = Math.max(4, cfg.getDouble("shop-world.max-path-length", 40));
        for (UUID owner : new ArrayList<>(active.keySet())) {
            sleep(owner);
        }
    }

    public Set<UUID> reserved() {
        return reserved;
    }

    public Set<UUID> watched() {
        return watched;
    }

    // ---- Loading and saving ----

    public void load(UUID owner) {
        plugin.database().submit(c -> Storage.loadSpots(c, owner)).whenComplete((rows, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Could not load the shop of " + owner, error);
                return;
            }
            if (plugin.getServer().getPlayer(owner) == null || rows.isEmpty()) {
                return;
            }
            Place place = new Place();
            for (Storage.SpotRow row : rows) {
                Spot spot = new Spot(row.world(), row.x(), row.y(), row.z(), row.yaw());
                switch (row.kind()) {
                    case "door" -> place.door = spot;
                    case "counter" -> place.counter = spot;
                    case "display" -> place.display = spot;
                    case "shelf" -> place.shelves.add(spot);
                    case "stand" -> place.stands.add(spot);
                    case "case" -> place.cases.add(spot);
                    default -> place.path.add(spot);
                }
            }
            places.put(owner, place);
        }));
    }

    public void unload(UUID owner) {
        sleep(owner);
        places.remove(owner);
    }

    private void save(UUID owner, Place place) {
        List<Storage.SpotRow> rows = new ArrayList<>();
        if (place != null) {
            add(rows, "door", 0, place.door);
            add(rows, "counter", 0, place.counter);
            add(rows, "display", 0, place.display);
            for (int i = 0; i < place.path.size(); i++) {
                add(rows, "path", i, place.path.get(i));
            }
            for (int i = 0; i < place.shelves.size(); i++) {
                add(rows, "shelf", i, place.shelves.get(i));
            }
            for (int i = 0; i < place.stands.size(); i++) {
                add(rows, "stand", i, place.stands.get(i));
            }
            for (int i = 0; i < place.cases.size(); i++) {
                add(rows, "case", i, place.cases.get(i));
            }
        }
        plugin.database().transaction(c -> {
            Storage.replaceSpots(c, owner, rows);
            return null;
        }).exceptionally(error -> {
            plugin.getLogger().log(Level.SEVERE, "Could not save the shop of " + owner, error);
            return null;
        });
    }

    private static void add(List<Storage.SpotRow> rows, String kind, int index, Spot spot) {
        if (spot != null) {
            rows.add(new Storage.SpotRow(kind, index, spot.world(), spot.x(), spot.y(), spot.z(), spot.yaw()));
        }
    }

    // ---- Setting up (/shop set ...) ----

    /** What is set up and what is missing, for /shop info and the shop menu. */
    public List<String> status(UUID owner) {
        Place place = places.get(owner);
        List<String> lines = new ArrayList<>();
        if (!enabled) {
            lines.add("Turned off on this server");
            return lines;
        }
        lines.add("Door: " + (place != null && place.door != null ? "set" : "not set"));
        lines.add("Counter: " + (place != null && place.counter != null ? "set" : "not set"));
        lines.add("Card displays: " + (place == null ? 0 : Math.min(MAX_RACKS, place.cases.size()
                + (!place.shelves.isEmpty() ? place.shelves.size() : place.display != null ? 3 : 0))));
        lines.add("Path points: " + (place == null ? 0 : place.path.size()));
        String problem = problem(place);
        lines.add(problem == null ? "Open! Customers come while someone is near." : problem);
        return lines;
    }

    /** Why the shop can't open, or null if it can. */
    private String problem(Place place) {
        if (place == null || place.door == null || place.counter == null) {
            return "Set a door and a counter to open.";
        }
        if (place.length() > maxPath) {
            return "The path is " + Math.round(place.length()) + " blocks long, the most is " + Math.round(maxPath)
                    + ". Move the door closer.";
        }
        return null;
    }

    public void set(Player player, String kind) {
        if (!enabled) {
            Msg.error(player, "Shops in the world are turned off on this server.");
            return;
        }
        if (!player.hasPermission("cardshop.shop.place")) {
            Msg.error(player, "You can't place a shop.");
            return;
        }
        World world = player.getWorld();
        if (!worlds.isEmpty() && !worlds.contains(world.getName())) {
            Msg.error(player, "Shops can only be placed in: " + String.join(", ", worlds));
            return;
        }
        Place place = places.computeIfAbsent(player.getUniqueId(), id -> new Place());
        String current = place.world();
        if (current != null && !current.equals(world.getName())) {
            Msg.error(player, "Your shop is in world " + current + ". Use /shop remove to start over.");
            return;
        }
        Location feet = player.getLocation();
        Spot spot = new Spot(world.getName(), feet.getX(), feet.getY(), feet.getZ(), feet.getYaw());
        if (kind.equals("display") || kind.equals("shelf")) {
            spot = displaySpot(player);
            if (spot == null) {
                Msg.error(player, "Look at the top of a block within 6 blocks: the rack goes on top of it.");
                return;
            }
        }
        Spot anchor = place.counter != null ? place.counter : spot;
        if (!kind.equals("counter") && spot.distance(anchor) > maxPath) {
            Msg.error(player, "That's too far from your counter (max " + Math.round(maxPath) + " blocks).");
            return;
        }
        switch (kind) {
            case "door" -> place.door = spot;
            case "counter" -> place.counter = spot;
            case "display" -> place.display = spot;
            case "shelf" -> {
                if (place.shelves.size() >= MAX_RACKS) {
                    Msg.error(player, "You already have " + MAX_RACKS + " card racks.");
                    return;
                }
                place.shelves.add(spot);
            }
            default -> {
                if (place.path.size() >= MAX_PATH_POINTS) {
                    Msg.error(player, "A path can have at most " + MAX_PATH_POINTS + " points.");
                    return;
                }
                place.path.add(spot);
            }
        }
        save(player.getUniqueId(), place);
        sleep(player.getUniqueId());
        Msg.ok(player, switch (kind) {
            case "door" -> "Door set: customers appear and disappear here.";
            case "counter" -> "Counter set: customers stand here, facing the way you face.";
            case "display" -> "Display set: your 3 card racks stand here side by side.";
            case "shelf" -> "Card rack " + place.shelves.size() + " placed. Right-click it to fill it.";
            default -> "Path point " + place.path.size() + " added.";
        });
        String problem = problem(place);
        Msg.info(player, problem == null ? "Your shop is open." : problem);
    }

    /** The cards stand on top of the looked-at block, or hang flat on the looked-at wall. */
    private Spot displaySpot(Player player) {
        RayTraceResult hit = player.rayTraceBlocks(6);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() != BlockFace.UP) {
            return null;
        }
        // the middle of the rack model, which then stands on the block, facing you
        Location loc = hit.getHitBlock().getLocation().add(0.5, 1.5, 0.5);
        float yaw = player.getYaw() + 180f;
        return new Spot(player.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), yaw);
    }

    /** Sets up a whole shop at once (used by the shop builder). */
    public void install(UUID owner, Location door, List<Location> path, Location counter, Location display,
                        List<Location> shelves, List<Location> stands, List<Location> cases) {
        Place place = new Place();
        place.door = spot(door);
        place.counter = spot(counter);
        place.display = display == null ? null : spot(display);
        for (Location point : path) {
            place.path.add(spot(point));
        }
        shelves.forEach(shelf -> place.shelves.add(spot(shelf)));
        stands.forEach(stand -> place.stands.add(spot(stand)));
        cases.forEach(box -> place.cases.add(spot(box)));
        if (plugin.getServer().getPlayer(owner) != null) {
            places.put(owner, place);
        }
        save(owner, place);
        sleep(owner);
    }

    private static Spot spot(Location loc) {
        return new Spot(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw());
    }

    /** "Counter" or "Card Rack N" for a display of a player's shop. */
    public String displayName(UUID owner, int display) {
        Place place = places.get(owner);
        int cases = place == null ? 0 : place.cases.size();
        return display < cases ? "Counter" : "Card Rack " + (display - cases + 1);
    }

    public void clearShelves(Player player) {
        Place place = places.get(player.getUniqueId());
        if (place != null) {
            place.shelves.clear();
            place.stands.clear();
            place.cases.clear();
            save(player.getUniqueId(), place);
            sleep(player.getUniqueId());
        }
        Msg.ok(player, "Card racks removed. With a display set, 3 racks stand there instead.");
    }

    public void clearPath(Player player) {
        Place place = places.get(player.getUniqueId());
        if (place != null) {
            place.path.clear();
            save(player.getUniqueId(), place);
            sleep(player.getUniqueId());
        }
        Msg.ok(player, "Path cleared: customers walk straight from the door to the counter.");
    }

    public void remove(Player player) {
        sleep(player.getUniqueId());
        places.remove(player.getUniqueId());
        save(player.getUniqueId(), null);
        Msg.ok(player, "Your shop in the world was removed. Your shelves still sell as before.");
    }

    /** Sends a customer who only looks around (to try the setup). */
    public void test(Player player) {
        Shop shop = active.get(player.getUniqueId());
        if (shop == null) {
            Place place = places.get(player.getUniqueId());
            String problem = problem(place);
            Msg.error(player, problem != null ? problem : "Stand near your counter and try again in a second.");
            return;
        }
        if (!spawn(shop, null)) {
            Msg.error(player, "Too many customers right now.");
        }
    }

    // ---- Waking shops up ----

    /** Every second: wake up shops someone is near, put the others to sleep, send customers. */
    private void scan() {
        for (Map.Entry<UUID, Place> entry : places.entrySet()) {
            UUID owner = entry.getKey();
            Place place = entry.getValue();
            World world = place.world() == null ? null : plugin.getServer().getWorld(place.world());
            boolean awake = enabled && world != null && problem(place) == null && loaded(world, place)
                    && !place.counter.at(world).getNearbyPlayers(viewDistance).isEmpty();
            Shop shop = active.get(owner);
            if (!awake) {
                if (shop != null) {
                    sleep(owner);
                }
                continue;
            }
            if (shop == null) {
                shop = new Shop(owner, world, place);
                active.put(owner, shop);
                watched.add(owner);
            }
            if (shop.loading) {
                continue;
            }
            shop.loading = true;
            Shop awakeShop = shop;
            var game = plugin.settings().gameplay();
            plugin.database().submit(c -> new Object[]{Storage.listings(c, owner),
                    ShopService.openShelves(c, owner, game), ShopService.rating(c, owner)}).whenComplete((data, error) ->
                    plugin.sync(() -> {
                        awakeShop.loading = false;
                        if (error == null && active.get(owner) == awakeShop) {
                            @SuppressWarnings("unchecked")
                            List<Storage.Listing> listings = (List<Storage.Listing>) data[0];
                            awakeShop.slots = ShopService.slots(listings);
                            awakeShop.open = (Integer) data[1];
                            awakeShop.rating = (Integer) data[2];
                            update(awakeShop, listings);
                        }
                    }));
            for (Location sparkle : shop.foil) {
                shop.world.spawnParticle(Particle.WAX_ON, sparkle, 2, 0.15, 0.2, 0.15, 0);
            }
        }
    }

    private static boolean loaded(World world, Place place) {
        for (Spot spot : place.route()) {
            if (!world.isChunkLoaded((int) Math.floor(spot.x()) >> 4, (int) Math.floor(spot.z()) >> 4)) {
                return false;
            }
        }
        List<Spot> more = new ArrayList<>(place.shelves);
        more.addAll(place.cases);
        if (place.display != null) {
            more.add(place.display);
        }
        for (Spot spot : more) {
            if (!world.isChunkLoaded((int) Math.floor(spot.x()) >> 4, (int) Math.floor(spot.z()) >> 4)) {
                return false;
            }
        }
        return true;
    }

    private void sleep(UUID owner) {
        watched.remove(owner);
        Shop shop = active.remove(owner);
        if (shop == null) {
            return;
        }
        for (Customer customer : shop.customers) {
            despawn(customer);
        }
        shop.customers.clear();
        hideCards(shop);
    }

    private int customerCount() {
        int count = 0;
        for (Shop shop : active.values()) {
            count += shop.customers.size();
        }
        return count;
    }

    private void update(Shop shop, List<Storage.Listing> listings) {
        render(shop);
        serveWish(shop);
        long now = System.currentTimeMillis();
        long walk = (long) (shop.length / speed * 50) + 1500;
        // at most one new customer per second, so they don't all walk in at once
        for (Storage.Listing listing : listings) {
            if (listing.sellsAt() > now + walk) {
                break;
            }
            if (reserved.contains(listing.card())) {
                continue;
            }
            if (shop.customers.size() < perShop) {
                spawn(shop, listing, null);
            }
            return;
        }
        var random = ThreadLocalRandom.current();
        double busy = 0.6 + 0.2 * ShopService.stars(shop.rating); // better shops get more visitors
        if (shop.wisher == null && shop.customers.size() < perShop && random.nextDouble() < wishChance * busy) {
            spawn(shop, null, wish(random));
        } else if (shop.customers.size() < Math.min(2, perShop) && random.nextDouble() < browseChance * busy) {
            spawn(shop, null, null);
        }
    }

    /** A random wish: any card of a set, or a Rare/Epic or better card. */
    private Wish wish(ThreadLocalRandom random) {
        List<String> sets = new ArrayList<>();
        for (CardDefinition def : plugin.cards().all()) {
            if (def.rarity() != Rarity.SECRET && !sets.contains(def.set())) {
                sets.add(def.set());
            }
        }
        if (!sets.isEmpty() && random.nextDouble() < 0.6) {
            String set = sets.get(random.nextInt(sets.size()));
            return new Wish(set, null, "Got any " + Character.toUpperCase(set.charAt(0)) + set.substring(1) + " card?");
        }
        Rarity rarity = random.nextDouble() < 0.7 ? Rarity.RARE : Rarity.EPIC;
        return new Wish(null, rarity, "I'm looking for a " + rarity.displayName() + " or better!");
    }

    /** If a customer with a wish is waiting and a matching card is on display, they go and get it. */
    private void serveWish(Shop shop) {
        Customer c = shop.wisher;
        if (c == null || c.state != State.WISH || c.card != null) {
            return;
        }
        if (System.currentTimeMillis() > c.wishUntil) {
            say(c, "Too bad, maybe next time.", NamedTextColor.GRAY);
            plugin.shop().rate(shop.owner, -5);
            shop.rating = Math.max(1, shop.rating - 5);
            shop.wisher = null;
            leave(shop, c);
            return;
        }
        for (int i = 0; i < shop.slots.length; i++) {
            Storage.Listing listing = shop.slots[i];
            if (listing == null || reserved.contains(listing.card()) || shop.carried.contains(listing.card())
                    || !c.wish.matches(plugin.cards().get(listing.cardId()))) {
                continue;
            }
            c.take(listing);
            reserved.add(c.card);
            say(c, "That's the one!", NamedTextColor.GREEN);
            int rack = i / PER_RACK;
            if (rack < shop.shelves.size() && !shop.shelves.get(rack).flat()) {
                c.shelf = rack;
                leaveQueue(c);
                walk(c, c.spot, shop.shelves.get(rack).stand(), State.SHELF);
            } else {
                c.state = State.COUNTER;
                c.ticks = 0;
                c.wait = 30;
                c.carrying = true;
                shop.carried.add(c.card);
                hold(c);
                render(shop);
            }
            return;
        }
    }

    // ---- Shelves in the world ----

    /** Shows every rack with its cards (face-down cards mark the free spots). Only rebuilt when something changed. */
    private void render(Shop shop) {
        StringBuilder key = new StringBuilder().append(shop.open).append('/').append(ShopService.stars(shop.rating));
        for (Storage.Listing listing : shop.slots) {
            key.append(',').append(listing == null ? "-" : listing.card() + (shop.carried.contains(listing.card())
                    ? "c" : ""));
        }
        if (key.toString().equals(shop.rendered)) {
            return;
        }
        hideCards(shop);
        shop.rendered = key.toString();
        float yawOffset = plugin.settings().displayYawOffset();
        for (int r = 0; r < shop.shelves.size(); r++) {
            boolean flat = shop.shelves.get(r).flat();
            Location anchor = shop.shelves.get(r).card().clone();
            anchor.setYaw(anchor.getYaw() + yawOffset);
            anchor.setPitch(0);
            shop.shown.add(shop.world.spawn(anchor, ItemDisplay.class, d -> {
                setup(d);
                d.setItemStack(flat ? plugin.items().counterCase() : plugin.items().rack());
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                d.setTransformation(scaled(plugin.settings().itemModels() ? 1f : 0.8f));
            }));
            int cards = 0;
            int free = 0;
            for (int i = 0; i < PER_RACK; i++) {
                int spot = r * PER_RACK + i;
                Storage.Listing listing = spot < shop.slots.length ? shop.slots[spot] : null;
                Location at = flat ? caseSpot(anchor, i) : cardSpot(anchor, i);
                if (listing != null) {
                    cards++;
                    if (shop.carried.contains(listing.card())) {
                        continue; // a customer is carrying it to the counter
                    }
                    CardDefinition def = plugin.cards().get(listing.cardId());
                    Condition condition = plugin.settings().condition(listing.conditionId());
                    if (def != null && condition != null) {
                        showItem(shop, at, plugin.items().createCardPreview(def, condition, listing.grade(),
                                listing.foil()), flat);
                        if (listing.foil()) {
                            shop.foil.add(at);
                        }
                    }
                } else if (spot < shop.open) {
                    free++;
                    showItem(shop, at, plugin.items().cardBack(null), flat);
                }
            }
            String status = cards + " for sale" + (free > 0 ? ", " + free + " free" : "")
                    + (cards + free < PER_RACK ? ", " + (PER_RACK - cards - free) + " locked" : "");
            showText(shop, anchor.clone().add(0, flat ? 0.45 : 1.0, 0),
                    Component.text(flat ? "Counter" : "Card Rack " + (r + 1), NamedTextColor.GOLD)
                            .append(Component.newline())
                            .append(Component.text(status, NamedTextColor.GRAY)));
            if (flat && r == 0) {
                Player owner = plugin.getServer().getPlayer(shop.owner);
                showText(shop, anchor.clone().add(0, 1.0, 0), Component.text(ShopService.starText(shop.rating) + " ",
                                NamedTextColor.YELLOW)
                        .append(Component.text((owner == null ? "Card" : owner.getName() + "'s Card") + " Shop",
                                NamedTextColor.GOLD)));
            }
            Interaction hitbox = shop.world.spawn(anchor.clone().add(0, -0.5, 0), Interaction.class, d -> {
                setup(d);
                d.setInteractionWidth(flat ? 2.1f : 1.05f);
                d.setInteractionHeight(flat ? 0.7f : 1.65f);
                d.setResponsive(true);
            });
            shop.shown.add(hitbox);
            clicks.put(hitbox.getUniqueId(), new ShelfClick(shop.owner, r));
        }
    }

    /**
     * Where card i sits on a rack: 0 and 1 on the low step in front, 2 and 3 on the high step behind.
     * Matches the rack model in tools/rack_model.py (1 block = 16 model pixels, middle at 8,8,8).
     */
    /** Where card i lies in the counter case: four in a row (see the case model in tools/rack_model.py). */
    private static Location caseSpot(Location anchor, int i) {
        double yaw = Math.toRadians(anchor.getYaw());
        Vector right = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
        Location at = anchor.clone().add(right.multiply((i - 1.5) * 0.5)).add(0, (2.4 - 8) / 16, 0);
        at.setYaw(anchor.getYaw());
        return at;
    }

    private static Location cardSpot(Location anchor, int i) {
        double yaw = Math.toRadians(anchor.getYaw());
        Vector front = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector right = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
        boolean high = i >= 2;
        Location at = anchor.clone()
                .add(right.multiply(i % 2 == 0 ? -0.25 : 0.25))
                .add(front.multiply(high ? -2.5 / 16 : 4.0 / 16))
                .add(0, high ? 7.3 / 16 : 0.3 / 16, 0);
        at.setYaw(anchor.getYaw());
        return at;
    }

    /** A card on a display: leaning back on a rack, or lying (tilted toward customers) in the counter case. */
    private void showItem(Shop shop, Location at, ItemStack item, boolean flat) {
        shop.shown.add(shop.world.spawn(at, ItemDisplay.class, d -> {
            setup(d);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(new Transformation(new Vector3f(),
                    new Quaternionf().rotateX((float) Math.toRadians(flat ? -75 : -10)),
                    new Vector3f(0.5f, 0.5f, 0.5f), new Quaternionf()));
        }));
    }

    private void showText(Shop shop, Location at, Component text) {
        shop.shown.add(shop.world.spawn(at, TextDisplay.class, d -> {
            setup(d);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setTransformation(scaled(0.45f));
        }));
    }

    private void hideCards(Shop shop) {
        shop.foil.clear();
        for (Entity entity : shop.shown) {
            clicks.remove(entity.getUniqueId());
            entity.remove();
        }
        shop.shown.clear();
        shop.rendered = "";
    }

    private static Transformation scaled(float scale) {
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale, scale, scale),
                new Quaternionf());
    }

    private void setup(Entity entity) {
        entity.setPersistent(false);
        entity.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
    }

    // ---- Customers ----

    private boolean spawn(Shop shop, Storage.Listing listing) {
        return spawn(shop, listing, null);
    }

    private boolean spawn(Shop shop, Storage.Listing listing, Wish wish) {
        if (customerCount() >= maxCustomers) {
            return false;
        }
        var random = ThreadLocalRandom.current();
        Location door = shop.point(0, false);
        Villager villager = shop.world.spawn(door, Villager.class, v -> {
            setup(v);
            v.setAI(false);
            v.setSilent(true);
            v.setInvulnerable(true);
            v.setCollidable(false);
            v.setAdult();
            v.setVillagerType(TYPES.get(random.nextInt(TYPES.size())));
            v.setProfession(JOBS.get(random.nextInt(JOBS.size())));
            v.setVillagerLevel(wish != null ? 5 : 1 + random.nextInt(5));
            v.getEquipment().setItemInMainHandDropChance(0f);
        });
        Customer customer = new Customer(villager, listing);
        customer.wish = wish;
        if (wish != null) {
            shop.wisher = customer;
        }
        if (customer.card != null) {
            reserved.add(customer.card);
        }
        shop.customers.add(customer);
        return true;
    }

    private void tick() {
        for (Shop shop : active.values()) {
            Iterator<Customer> it = shop.customers.iterator();
            while (it.hasNext()) {
                Customer customer = it.next();
                if (!step(shop, customer)) {
                    despawn(customer);
                    it.remove();
                }
            }
        }
    }

    /** Moves one customer on. Returns false when they are gone. */
    private boolean step(Shop shop, Customer c) {
        if (!c.villager.isValid() || ++c.age > MAX_AGE_TICKS) {
            return false;
        }
        if (c.bubble != null && --c.bubbleTicks <= 0) {
            c.bubble.remove();
            c.bubble = null;
        }
        var random = ThreadLocalRandom.current();
        c.ticks++;
        switch (c.state) {
            case ENTER -> {
                c.distance = Math.min(shop.length, c.distance + speed);
                c.villager.teleport(shop.point(c.distance, false));
                if (c.distance >= shop.length) {
                    arrived(shop, c);
                }
            }
            case WALK -> {
                double total = c.walkFrom.distance(c.walkTo);
                c.walked = Math.min(total, c.walked + speed);
                Location at = c.walkFrom.clone().add(c.walkTo.toVector().subtract(c.walkFrom.toVector())
                        .multiply(total <= 0 ? 1 : c.walked / total));
                Vector facing = c.walkTo.toVector().subtract(c.walkFrom.toVector()).setY(0);
                if (facing.lengthSquared() > 1.0E-4) {
                    at.setDirection(facing);
                }
                at.setPitch(0);
                c.villager.teleport(at);
                if (c.walked >= total) {
                    c.villager.teleport(c.walkTo);
                    c.state = c.after;
                    c.ticks = 0;
                    if (c.state == State.COUNTER) {
                        atCounter(shop, c);
                    }
                }
            }
            case SHELF -> {
                if (c.ticks == 1) {
                    Location look = c.walkTo.clone();
                    look.setPitch(25);
                    c.villager.teleport(look);
                }
                if (c.ticks == 30) {
                    if (c.card != null) { // takes the card off the shelf
                        c.carrying = true;
                        shop.carried.add(c.card);
                        hold(c);
                        render(shop);
                    } else {
                        say(c, BROWSING.get(random.nextInt(BROWSING.size())), NamedTextColor.WHITE);
                    }
                }
                if (c.ticks >= 55) {
                    toCounter(shop, c, c.walkTo);
                }
            }
            case WISH -> {
                if (c.ticks % 120 == 1) {
                    say(c, c.wish.text() + " (+" + Math.round(wishBonus * 100) + "%)", NamedTextColor.AQUA);
                }
                if (c.ticks % 25 == 0) {
                    Location look = c.spot.clone();
                    look.setYaw(look.getYaw() + random.nextInt(-40, 41));
                    c.villager.teleport(look);
                }
            }
            case COUNTER -> {
                if (c.ticks % 25 == 0) { // looks over the cards
                    Location look = c.spot.clone();
                    look.setYaw(look.getYaw() + random.nextInt(-25, 26));
                    look.setPitch(15 + random.nextInt(20));
                    c.villager.teleport(look);
                }
                if (c.ticks >= c.wait) {
                    if (c.card == null) {
                        browsed(shop, c);
                        leave(shop, c);
                    } else {
                        buy(shop, c);
                    }
                }
            }
            case BUYING -> {
                if (c.ticks > 200) {
                    leave(shop, c);
                }
            }
            case DONE -> {
                if (c.hop && c.ticks <= 10) {
                    c.villager.teleport(c.spot.clone().add(0, Math.sin(c.ticks / 10.0 * Math.PI) * 0.45, 0));
                }
                if (c.ticks >= 50) {
                    leave(shop, c);
                }
            }
            case LEAVE -> {
                c.distance = Math.max(0, c.distance - speed);
                c.villager.teleport(shop.point(c.distance, true));
                return c.distance > 0;
            }
        }
        return true;
    }

    /** At the counter after the walk in: first go to the display, if it is one customers walk up to. */
    private void arrived(Shop shop, Customer c) {
        c.villager.teleport(shop.counter);
        var random = ThreadLocalRandom.current();
        int shelf = -1; // which display
        if (c.card != null) {
            int spot = shop.slotOf(c.card);
            shelf = spot < 0 ? -1 : spot / PER_RACK;
        } else if (c.wish == null && shop.open > 0 && !shop.shelves.isEmpty() && random.nextDouble() < 0.75) {
            int inUse = Math.min(shop.shelves.size(), (shop.open + PER_RACK - 1) / PER_RACK);
            shelf = random.nextInt(inUse);
        }
        c.shelf = shelf;
        if (shelf >= 0 && shelf < shop.shelves.size() && !shop.shelves.get(shelf).flat()
                && shop.shelves.get(shelf).stand().distanceSquared(shop.counter) > 0.25) {
            walk(c, shop.counter, shop.shelves.get(shelf).stand(), State.SHELF);
            return;
        }
        toCounter(shop, c, shop.counter);
    }

    /** Joins the queue at the counter: up to 4 customers stand side by side. */
    private void toCounter(Shop shop, Customer c, Location from) {
        leaveQueue(c);
        boolean[] taken = new boolean[COUNTER_SPOTS.length];
        for (Customer other : shop.customers) {
            if (other != c && other.queue >= 0) {
                taken[other.queue] = true;
            }
        }
        int queue = COUNTER_SPOTS.length - 1;
        for (int i = 0; i < taken.length; i++) {
            if (!taken[i]) {
                queue = i;
                break;
            }
        }
        c.queue = queue;
        double yaw = Math.toRadians(shop.counter.getYaw());
        c.spot = shop.counter.clone().add(new Vector(Math.cos(yaw), 0, Math.sin(yaw)).multiply(COUNTER_SPOTS[queue]));
        if (from.distanceSquared(c.spot) > 0.04) {
            walk(c, from, c.spot, State.COUNTER);
        } else {
            c.villager.teleport(c.spot);
            c.state = State.COUNTER;
            c.ticks = 0;
            atCounter(shop, c);
        }
    }

    private static void leaveQueue(Customer c) {
        c.queue = -1;
    }

    /** Standing at the counter: wishes wait, browsers say something, buyers wait until the card is due. */
    private void atCounter(Shop shop, Customer c) {
        var random = ThreadLocalRandom.current();
        if (c.wish != null && c.card == null) {
            c.state = State.WISH;
            c.wishUntil = System.currentTimeMillis() + wishSeconds * 1000L;
            Player owner = plugin.getServer().getPlayer(shop.owner);
            if (owner != null) {
                Msg.info(owner, "A customer wishes: \"" + c.wish.text() + "\" Put a matching card on a display within "
                        + wishSeconds + "s for +" + Math.round(wishBonus * 100) + "% coins and a better rating.");
                owner.playSound(owner.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.4f);
            }
            return;
        }
        if (c.card == null) {
            c.wait = c.shelf >= 0 ? 15 : 60 + random.nextInt(60);
            if (c.shelf < 0) {
                say(c, BROWSING.get(random.nextInt(BROWSING.size())), NamedTextColor.WHITE);
            }
        } else {
            if (!c.carrying) {
                hold(c);
                c.carrying = true;
                shop.carried.add(c.card);
                render(shop);
            }
            long due = (c.sellsAt - System.currentTimeMillis()) / 50;
            c.wait = c.wish != null ? 30 : (int) Math.max(25, Math.min(160, due));
        }
    }

    /** A browser leaves: an empty shop costs rating, a full one sometimes earns a little. */
    private void browsed(Shop shop, Customer c) {
        int filled = 0;
        for (Storage.Listing listing : shop.slots) {
            if (listing != null) {
                filled++;
            }
        }
        if (filled == 0) {
            say(c, "Your shelves are empty...", NamedTextColor.GRAY);
            plugin.shop().rate(shop.owner, -2);
            shop.rating = Math.max(1, shop.rating - 2);
        } else if (filled * 2 >= shop.open && ThreadLocalRandom.current().nextDouble() < 0.3) {
            plugin.shop().rate(shop.owner, 1);
            shop.rating = Math.min(100, shop.rating + 1);
        }
    }

    private void walk(Customer c, Location from, Location to, State after) {
        c.walkFrom = from;
        c.walkTo = to;
        c.walked = 0;
        c.after = after;
        c.state = State.WALK;
        c.ticks = 0;
    }

    private void hold(Customer c) {
        CardDefinition def = plugin.cards().get(c.cardId);
        Condition condition = plugin.settings().condition(c.conditionId);
        if (def != null && condition != null) {
            c.villager.getEquipment().setItemInMainHand(plugin.items().createCardPreview(def, condition, 0));
        }
    }

    /** Back to the end of the path (if standing elsewhere in the queue), then out. */
    private void leave(Shop shop, Customer c) {
        leaveQueue(c);
        if (shop.wisher == c) {
            shop.wisher = null;
        }
        Location here = c.villager.getLocation();
        if (here.distanceSquared(shop.counter) > 0.04) {
            walk(c, here, shop.counter, State.LEAVE);
        } else {
            c.state = State.LEAVE;
            c.ticks = 0;
        }
    }

    private void buy(Shop shop, Customer c) {
        c.state = State.BUYING;
        c.ticks = 0;
        boolean wished = c.wish != null;
        plugin.shop().sellNow(shop.owner, c.card, wished ? wishBonus : 0, sale -> {
            reserved.remove(c.card);
            if (active.get(shop.owner) != shop || !shop.customers.contains(c) || !c.villager.isValid()) {
                return;
            }
            c.state = State.DONE;
            c.ticks = 0;
            shop.carried.remove(c.card);
            if (sale == null) {
                c.villager.getEquipment().setItemInMainHand(null);
                say(c, "Oh, it's gone already.", NamedTextColor.GRAY);
                return;
            }
            shop.rating = Math.min(100, shop.rating + (wished ? 5 : 1));
            celebrate(shop, c, sale.rarity());
            if (wished) {
                say(c, "Exactly what I was looking for!", NamedTextColor.AQUA);
                c.hop = true;
                shop.world.spawnParticle(Particle.HEART, c.villager.getLocation().add(0, 2, 0), 5, 0.3, 0.2, 0.3);
            }
        });
    }

    private void celebrate(Shop shop, Customer c, Rarity rarity) {
        Location head = c.villager.getLocation().add(0, 1.6, 0);
        World world = shop.world;
        world.spawnParticle(Particle.HAPPY_VILLAGER, head, 10, 0.4, 0.4, 0.4);
        world.playSound(shop.counter, Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        world.playSound(shop.counter, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        c.hop = rarity.atLeast(Rarity.RARE);
        switch (rarity) {
            case COMMON, UNCOMMON -> say(c, ThreadLocalRandom.current().nextBoolean()
                    ? "I'll take this one." : "Perfect for my deck!", NamedTextColor.WHITE);
            case RARE -> say(c, "Ooh, a Rare one!", rarity.color());
            case EPIC -> {
                say(c, "An Epic! Take my money!", rarity.color());
                world.spawnParticle(Particle.END_ROD, head, 20, 0.5, 0.5, 0.5, 0.05);
            }
            case SECRET -> {
                say(c, "...is this card glitching?", rarity.color());
                world.spawnParticle(Particle.PORTAL, head, 80, 0.5, 0.8, 0.5, 0.5);
                world.playSound(shop.counter, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.6f);
            }
            default -> {
                say(c, rarity == Rarity.MYTHIC ? "No way, a Mythic!" : "A LEGENDARY?! Deal!", rarity.color());
                world.spawnParticle(Particle.TOTEM_OF_UNDYING, head, 50, 0.5, 0.6, 0.5, 0.3);
                world.playSound(shop.counter, Sound.ENTITY_VILLAGER_CELEBRATE, 1f, 1f);
                world.playSound(shop.counter, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
            }
        }
    }

    /** A speech bubble above the customer for 2.5 seconds. */
    private void say(Customer c, String text, NamedTextColor color) {
        if (c.bubble != null) {
            c.bubble.remove();
        }
        c.bubble = c.villager.getWorld().spawn(c.villager.getLocation().add(0, 2.35, 0), TextDisplay.class, d -> {
            setup(d);
            d.text(Component.text(text, color));
            d.setBillboard(Display.Billboard.CENTER);
        });
        c.bubbleTicks = 50;
    }

    private void despawn(Customer c) {
        for (Shop each : active.values()) {
            if (each.wisher == c) {
                each.wisher = null;
            }
        }
        if (c.card != null) {
            reserved.remove(c.card);
            Shop shop = null;
            for (Shop each : active.values()) {
                if (each.customers.contains(c)) {
                    shop = each;
                }
            }
            if (shop != null && shop.carried.remove(c.card)) {
                render(shop);
            }
        }
        if (c.bubble != null) {
            c.bubble.remove();
        }
        c.villager.remove();
    }

    // ---- Protection ----

    private boolean ours(Entity entity) {
        return entity.getPersistentDataContainer().has(tag, PersistentDataType.BYTE);
    }

    private void removeIfOurs(Entity entity) {
        if (ours(entity)) {
            entity.remove();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (!ours(event.getRightClicked())) {
            return;
        }
        event.setCancelled(true);
        ShelfClick click = clicks.get(event.getRightClicked().getUniqueId());
        if (click != null && event.getHand() == EquipmentSlot.HAND) {
            clickShelf(event.getPlayer(), click);
        }
    }

    private void clickShelf(Player player, ShelfClick click) {
        long now = System.currentTimeMillis();
        Long last = lastClick.put(player.getUniqueId(), now);
        if (last != null && now - last < 300) {
            return;
        }
        Shop shop = active.get(click.owner());
        if (shop == null) {
            return;
        }
        if (player.getUniqueId().equals(click.owner())) {
            plugin.menus().rack(player, click.shelf(), null, true, 0);
            return;
        }
        // visitors may only look around
        player.sendActionBar(Component.text("You can only look around in other players' shops.", NamedTextColor.GRAY));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (ours(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Nothing of ours is saved, but just in case: never let an old customer come back with a chunk. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            removeIfOurs(entity);
        }
    }
}

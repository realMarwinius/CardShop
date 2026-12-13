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
import dev.marwinius.cardshop.gui.ListingMenu;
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
    private static final int MAX_DISPLAYED = 9;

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
        /** Where each shelf's card is, and (optional) where a customer stands to look at it. */
        final List<Spot> shelves = new ArrayList<>();
        final List<Spot> stands = new ArrayList<>();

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

    private enum State { ENTER, WALK, SHELF, COUNTER, BUYING, DONE, LEAVE }

    /** One shelf in the world: where the card is and where a customer stands to look at it. */
    private record Shelf(Location card, Location stand) {
    }

    private static final class Customer {
        final Villager villager;
        final UUID card;
        final String cardId;
        final String conditionId;
        final long sellsAt;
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
        Storage.Listing[] slots = new Storage.Listing[9];
        int open;
        /** Cards a customer has picked up and is carrying to the counter. */
        final Set<UUID> carried = new java.util.HashSet<>();
        String rendered = "";
        boolean loading;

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
            if (!place.shelves.isEmpty()) {
                for (int i = 0; i < place.shelves.size() && i < MAX_DISPLAYED; i++) {
                    Location stand = i < place.stands.size() ? place.stands.get(i).at(world) : counter;
                    shelves.add(new Shelf(place.shelves.get(i).at(world), stand));
                }
            } else if (place.display != null) {
                // a row of 9 at the display spot: 5 below, 4 above
                Location base = place.display.at(world);
                double yaw = Math.toRadians(place.display.yaw());
                Vector right = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
                for (int i = 0; i < MAX_DISPLAYED; i++) {
                    int row = i / 5;
                    int inRow = row == 0 ? 5 : MAX_DISPLAYED - 5;
                    double offset = (i % 5 - (inRow - 1) / 2.0) * 0.55;
                    Location card = base.clone().add(right.clone().multiply(offset)).add(0, row * 0.7, 0);
                    card.setYaw(place.display.yaw());
                    shelves.add(new Shelf(card, counter));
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
        perShop = Math.max(1, cfg.getInt("shop-world.customers-per-shop", 2));
        maxCustomers = Math.max(0, cfg.getInt("shop-world.max-customers", 30));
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
        lines.add("Shelves in the world: " + (place == null ? 0 : !place.shelves.isEmpty() ? place.shelves.size()
                : place.display != null ? MAX_DISPLAYED : 0));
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
                Msg.error(player, "Look at a block (a wall or the top of your counter) within 6 blocks.");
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
                if (place.shelves.size() >= MAX_DISPLAYED) {
                    Msg.error(player, "You already have " + MAX_DISPLAYED + " shelves.");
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
            case "display" -> "Card display set: your 9 shelves show here in a row.";
            case "shelf" -> "Shelf " + place.shelves.size() + " placed. Right-click it to put a card on it.";
            default -> "Path point " + place.path.size() + " added.";
        });
        String problem = problem(place);
        Msg.info(player, problem == null ? "Your shop is open." : problem);
    }

    /** The cards stand on top of the looked-at block, or hang flat on the looked-at wall. */
    private Spot displaySpot(Player player) {
        RayTraceResult hit = player.rayTraceBlocks(6);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null
                || hit.getHitBlockFace() == BlockFace.DOWN) {
            return null;
        }
        Location loc;
        float yaw;
        if (hit.getHitBlockFace() == BlockFace.UP) {
            loc = hit.getHitBlock().getLocation().add(0.5, 1.3, 0.5);
            yaw = player.getYaw() + 180f;
        } else {
            Vector normal = hit.getHitBlockFace().getDirection();
            loc = hit.getHitPosition().toLocation(player.getWorld()).add(normal.clone().multiply(0.04));
            loc.setDirection(normal);
            yaw = loc.getYaw();
        }
        return new Spot(player.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), yaw);
    }

    /** Sets up a whole shop at once (used by the shop builder). */
    public void install(UUID owner, Location door, List<Location> path, Location counter, Location display,
                        List<Location> shelves, List<Location> stands) {
        Place place = new Place();
        place.door = spot(door);
        place.counter = spot(counter);
        place.display = display == null ? null : spot(display);
        for (Location point : path) {
            place.path.add(spot(point));
        }
        shelves.forEach(shelf -> place.shelves.add(spot(shelf)));
        stands.forEach(stand -> place.stands.add(spot(stand)));
        if (plugin.getServer().getPlayer(owner) != null) {
            places.put(owner, place);
        }
        save(owner, place);
        sleep(owner);
    }

    private static Spot spot(Location loc) {
        return new Spot(loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(), loc.getYaw());
    }

    public void clearShelves(Player player) {
        Place place = places.get(player.getUniqueId());
        if (place != null) {
            place.shelves.clear();
            place.stands.clear();
            save(player.getUniqueId(), place);
            sleep(player.getUniqueId());
        }
        Msg.ok(player, "Shelves removed. With a display set, the cards show there in a row.");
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
            plugin.database().submit(c -> Map.entry(Storage.listings(c, owner),
                    ShopService.openShelves(c, owner, game))).whenComplete((data, error) ->
                    plugin.sync(() -> {
                        awakeShop.loading = false;
                        if (error == null && active.get(owner) == awakeShop) {
                            awakeShop.slots = ShopService.slots(data.getKey());
                            awakeShop.open = data.getValue();
                            update(awakeShop, data.getKey());
                        }
                    }));
        }
    }

    private static boolean loaded(World world, Place place) {
        for (Spot spot : place.route()) {
            if (!world.isChunkLoaded((int) Math.floor(spot.x()) >> 4, (int) Math.floor(spot.z()) >> 4)) {
                return false;
            }
        }
        List<Spot> more = new ArrayList<>(place.shelves);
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
        long now = System.currentTimeMillis();
        long walk = (long) (shop.length / speed * 50) + 1500;
        for (Storage.Listing listing : listings) {
            if (listing.sellsAt() > now + walk) {
                break;
            }
            if (reserved.contains(listing.card())) {
                continue;
            }
            if (shop.customers.size() >= perShop || !spawn(shop, listing)) {
                return;
            }
        }
        if (shop.customers.isEmpty() && ThreadLocalRandom.current().nextDouble() < browseChance) {
            spawn(shop, null);
        }
    }

    // ---- Shelves in the world ----

    /** Shows every shelf: its card and price, an empty card stand, or "locked". Only rebuilt when something changed. */
    private void render(Shop shop) {
        StringBuilder key = new StringBuilder().append(shop.open);
        for (Storage.Listing listing : shop.slots) {
            key.append(',').append(listing == null ? "-" : listing.card() + (shop.carried.contains(listing.card())
                    ? "c" : "") + listing.price());
        }
        if (key.toString().equals(shop.rendered)) {
            return;
        }
        hideCards(shop);
        shop.rendered = key.toString();
        for (int i = 0; i < shop.shelves.size(); i++) {
            Location at = shop.shelves.get(i).card().clone();
            at.setYaw(at.getYaw() + plugin.settings().displayYawOffset());
            at.setPitch(0);
            Storage.Listing listing = shop.slots[i];
            if (listing != null && shop.carried.contains(listing.card())) {
                continue; // a customer is carrying it to the counter
            }
            if (listing != null) {
                CardDefinition def = plugin.cards().get(listing.cardId());
                Condition condition = plugin.settings().condition(listing.conditionId());
                if (def != null && condition != null) {
                    showItem(shop, at, plugin.items().createCardPreview(def, condition, listing.grade()));
                }
                showText(shop, at, Component.text(Msg.coins(listing.price()) + " coins", NamedTextColor.GOLD));
            } else if (i < shop.open) {
                showItem(shop, at, plugin.items().cardBack(null));
                showText(shop, at, Component.text("Empty shelf\nRight-click", NamedTextColor.GRAY));
            } else {
                showText(shop, at, Component.text("Locked", NamedTextColor.DARK_GRAY));
            }
            Interaction hitbox = shop.world.spawn(at.clone().add(0, -0.3, 0), Interaction.class, d -> {
                setup(d);
                d.setInteractionWidth(0.55f);
                d.setInteractionHeight(0.65f);
                d.setResponsive(true);
            });
            shop.shown.add(hitbox);
            clicks.put(hitbox.getUniqueId(), new ShelfClick(shop.owner, i));
        }
    }

    private void showItem(Shop shop, Location at, ItemStack item) {
        shop.shown.add(shop.world.spawn(at, ItemDisplay.class, d -> {
            setup(d);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(scaled(0.5f));
        }));
    }

    private void showText(Shop shop, Location at, Component text) {
        shop.shown.add(shop.world.spawn(at.clone().add(0, 0.42, 0), TextDisplay.class, d -> {
            setup(d);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setTransformation(scaled(0.45f));
        }));
    }

    private void hideCards(Shop shop) {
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
            v.setVillagerLevel(1 + random.nextInt(5));
            v.getEquipment().setItemInMainHandDropChance(0f);
        });
        Customer customer = new Customer(villager, listing);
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
                        atCounter(c);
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
                    walk(c, c.walkTo, shop.counter, State.COUNTER);
                }
            }
            case COUNTER -> {
                if (c.ticks % 25 == 0) { // looks over the cards
                    Location look = shop.counter.clone();
                    look.setYaw(look.getYaw() + random.nextInt(-25, 26));
                    look.setPitch(15 + random.nextInt(20));
                    c.villager.teleport(look);
                }
                if (c.ticks >= c.wait) {
                    if (c.card == null) {
                        leave(c);
                    } else {
                        buy(shop, c);
                    }
                }
            }
            case BUYING -> {
                if (c.ticks > 200) {
                    leave(c);
                }
            }
            case DONE -> {
                if (c.hop && c.ticks <= 10) {
                    c.villager.teleport(shop.counter.clone().add(0, Math.sin(c.ticks / 10.0 * Math.PI) * 0.45, 0));
                }
                if (c.ticks >= 50) {
                    leave(c);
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

    /** At the counter after the walk in: first go to the shelf, if the shop has walk-up shelves. */
    private void arrived(Shop shop, Customer c) {
        c.villager.teleport(shop.counter);
        var random = ThreadLocalRandom.current();
        int shelf = -1;
        if (c.card != null) {
            shelf = shop.slotOf(c.card);
        } else if (shop.open > 0 && !shop.shelves.isEmpty() && random.nextDouble() < 0.75) {
            shelf = random.nextInt(Math.min(shop.open, shop.shelves.size()));
        }
        c.shelf = shelf;
        if (shelf >= 0 && shelf < shop.shelves.size()
                && shop.shelves.get(shelf).stand().distanceSquared(shop.counter) > 0.25) {
            walk(c, shop.counter, shop.shelves.get(shelf).stand(), State.SHELF);
            return;
        }
        c.state = State.COUNTER;
        c.ticks = 0;
        atCounter(c);
    }

    /** Standing at the counter: browsers say something, buyers wait until the card is due. */
    private void atCounter(Customer c) {
        var random = ThreadLocalRandom.current();
        if (c.card == null) {
            c.wait = c.shelf >= 0 ? 15 : 60 + random.nextInt(60);
            if (c.shelf < 0) {
                say(c, BROWSING.get(random.nextInt(BROWSING.size())), NamedTextColor.WHITE);
            }
        } else {
            if (!c.carrying) {
                hold(c);
                c.carrying = true;
            }
            long due = (c.sellsAt - System.currentTimeMillis()) / 50;
            c.wait = (int) Math.max(25, Math.min(160, due));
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

    private void leave(Customer c) {
        c.state = State.LEAVE;
        c.ticks = 0;
    }

    private void buy(Shop shop, Customer c) {
        c.state = State.BUYING;
        c.ticks = 0;
        plugin.shop().sellNow(shop.owner, c.card, sale -> {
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
            celebrate(shop, c, sale.rarity());
        });
    }

    private void celebrate(Shop shop, Customer c, Rarity rarity) {
        Location head = shop.counter.clone().add(0, 1.6, 0);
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
        Storage.Listing listing = shop.slots[click.shelf()];
        if (!player.getUniqueId().equals(click.owner())) {
            Player owner = plugin.getServer().getPlayer(click.owner());
            String name = owner == null ? "this shop" : owner.getName() + "'s shop";
            CardDefinition def = listing == null ? null : plugin.cards().get(listing.cardId());
            Msg.info(player, def == null ? "An empty shelf in " + name + "."
                    : def.name() + " (" + def.rarity().displayName() + ") for " + Msg.coins(listing.price())
                    + " coins in " + name + ".");
            return;
        }
        if (listing != null && shop.carried.contains(listing.card())) {
            Msg.info(player, "A customer is buying that card right now.");
        } else if (listing != null) {
            player.openInventory(new ListingMenu(plugin, listing, click.shelf()).getInventory());
        } else if (click.shelf() >= shop.open) {
            Msg.error(player, "This shelf is locked. Level up or buy Extra Shelf in /upgrades.");
        } else {
            plugin.menus().shelf(player, click.shelf(), null, true);
        }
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

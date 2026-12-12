package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * "Pack burst" opening, click by click:
 * <ol>
 *   <li>The pack floats in front of the player. Click: it shakes and bursts into a face-down stack.</li>
 *   <li>Click: the top card flips from back to front. Rare or better cards first "climb":
 *       every click lights the back up one rarity higher (Rare, Epic, Legendary...) until it
 *       reaches the card's real rarity; the next click flips it.</li>
 *   <li>Click: the card slides down into a row, the next card is on top.</li>
 *   <li>After the last card the cards go into the inventory.</li>
 * </ol>
 * Sneak-click skips to the end. Everything is shown only to the opening player.
 * The cards are already saved in the database before this starts, so nothing here can lose them.
 */
public final class PackOpeningManager {

    private static final int FLIP_HALF_TICKS = 4;
    private static final int CLICK_COOLDOWN_MS = 150;

    private final CardShopPlugin plugin;
    private final Map<UUID, Opening> active = new HashMap<>();
    /** When each player's last opening ended, so the skip-click doesn't also open the next pack. */
    private final Map<UUID, Long> lastFinished = new HashMap<>();

    /** Where a floating item sits, relative to the anchor in front of the player. */
    private static final class Pose {
        float x;
        float y;
        float z;
        float scale;
        float yaw;
        float roll;

        Pose(float x, float y, float z, float scale) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.scale = scale;
        }

        Pose copy() {
            Pose p = new Pose(x, y, z, scale);
            p.yaw = yaw;
            p.roll = roll;
            return p;
        }

        Transformation toTransformation() {
            Quaternionf rotation = new Quaternionf().rotateY(yaw).rotateZ(roll);
            return new Transformation(new Vector3f(x, y, z), rotation, new Vector3f(scale, scale, scale),
                    new Quaternionf());
        }
    }

    private enum Phase { PACK, CARDS, DONE }

    private static final class Opening {
        final UUID playerId;
        final PackDefinition pack;
        final List<Revealed> cards;
        final boolean preview;
        final List<ItemDisplay> cardDisplays = new ArrayList<>();
        final List<Pose> poses = new ArrayList<>();
        final List<BukkitTask> tasks = new ArrayList<>();
        Location anchor;
        ItemDisplay packDisplay;
        Pose packPose;
        Phase phase = Phase.PACK;
        int index;          // card on top of the stack
        int climbStep;      // how many rarity steps the top card has shown
        boolean shown;      // top card is face up
        boolean animating;
        boolean finished;
        long lastClick;
        long lastActivity;
        BukkitTask ticker;

        Opening(UUID playerId, PackDefinition pack, List<Revealed> cards, boolean preview) {
            this.playerId = playerId;
            this.pack = pack;
            this.cards = cards;
            this.preview = preview;
            this.lastClick = System.currentTimeMillis();
            this.lastActivity = this.lastClick;
        }
    }

    public PackOpeningManager(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isOpening(UUID playerId) {
        return active.containsKey(playerId);
    }

    public boolean isOpeningOrJustFinished(UUID playerId) {
        if (active.containsKey(playerId)) {
            return true;
        }
        Long finished = lastFinished.get(playerId);
        return finished != null && System.currentTimeMillis() - finished < 400;
    }

    // ---- Start ----

    /**
     * @param player may be null if the player already left; then the cards are simply delivered
     */
    public void start(Player player, UUID playerId, PackDefinition pack, List<Revealed> cards) {
        start(player, playerId, pack, cards, false);
    }

    /**
     * @param preview admin test: plays the animation but gives nothing (the cards are not real)
     */
    public void start(Player player, UUID playerId, PackDefinition pack, List<Revealed> cards, boolean preview) {
        List<Revealed> sorted = new ArrayList<>(cards);
        sorted.sort(Comparator.comparing((Revealed r) -> r.def().rarity())
                .thenComparingLong(Revealed::buylistPrice));
        Opening o = new Opening(playerId, pack, sorted, preview);
        if (player == null || !player.isOnline() || player.isDead() || !plugin.isEnabled()) {
            finish(o, player, false);
            return;
        }
        Opening old = active.get(playerId);
        if (old != null) {
            finish(old, player, false);
        }
        active.put(playerId, o);

        // Anchor: 2.2 blocks in front of the eyes, facing the player
        Location eye = player.getEyeLocation();
        Vector forward = eye.getDirection().setY(0);
        if (forward.lengthSquared() < 1.0E-4) {
            forward = new Vector(0, 0, 1);
        }
        forward.normalize();
        Location anchor = eye.clone().add(forward.multiply(2.2));
        anchor.setY(eye.getY() - 0.2);
        anchor.setYaw(eye.getYaw() + 180f + plugin.settings().displayYawOffset());
        anchor.setPitch(0);
        o.anchor = anchor;

        o.packPose = new Pose(0, 0, 0, 1.2f);
        o.packDisplay = spawn(player, anchor, plugin.items().createPack(UUID.randomUUID(), pack), o.packPose);

        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1f, 1.3f);
        hint(player, "Left-click to tear the pack open", true);
        o.ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> watch(o), 20L, 20L);
    }

    /** Checks every second: player gone or idle too long -> finish. */
    private void watch(Opening o) {
        if (o.finished) {
            return;
        }
        Player player = plugin.getServer().getPlayer(o.playerId);
        if (player == null || !player.isOnline() || player.isDead()) {
            finish(o, player, false);
            return;
        }
        long idleMs = System.currentTimeMillis() - o.lastActivity;
        if (idleMs > plugin.settings().idleTimeoutSeconds() * 1000L) {
            Msg.info(player, "Opening finished automatically.");
            finish(o, player, true);
        }
    }

    // ---- Clicks ----

    /**
     * Called by the listener for every click of a player who is opening a pack.
     *
     * @return true if the click was used by the opening (the event should be cancelled)
     */
    public boolean click(Player player, boolean skip) {
        Opening o = active.get(player.getUniqueId());
        if (o == null || o.finished) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - o.lastClick < CLICK_COOLDOWN_MS) {
            return true;
        }
        o.lastClick = now;
        o.lastActivity = now;
        if (skip) {
            finish(o, player, true);
            return true;
        }
        if (o.animating) {
            return true;
        }
        switch (o.phase) {
            case PACK -> burstPack(o, player);
            case CARDS -> {
                if (o.shown) {
                    tossCard(o, player);
                } else if (o.climbStep < climbTiers(o.cards.get(o.index).def().rarity()).size()) {
                    climb(o, player);
                } else {
                    flip(o, player);
                }
            }
            case DONE -> finish(o, player, true);
        }
        return true;
    }

    /** Rarities a card "climbs" through before it flips: Rare and up, ending at its own rarity. */
    static List<Rarity> climbTiers(Rarity rarity) {
        List<Rarity> tiers = new ArrayList<>();
        for (Rarity r : Rarity.values()) {
            if (r.atLeast(Rarity.RARE) && rarity.atLeast(r)) {
                tiers.add(r);
            }
        }
        return tiers;
    }

    // ---- Steps ----

    private void burstPack(Opening o, Player player) {
        o.animating = true;
        // Shake harder and harder, swell, then burst.
        float[] rolls = {0.12f, -0.12f, 0.18f, -0.18f, 0.24f, -0.24f};
        for (int i = 0; i < rolls.length; i++) {
            float roll = rolls[i];
            float scale = 1.2f + i * 0.04f;
            later(o, i * 2, () -> {
                o.packPose.roll = roll;
                o.packPose.scale = scale;
                move(o.packDisplay, o.packPose, 2);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.6f, 1.4f + scale / 4);
            });
        }
        later(o, 12, () -> {
            o.packPose.roll = 0;
            o.packPose.scale = 1.7f;
            move(o.packDisplay, o.packPose, 3);
        });
        later(o, 15, () -> {
            o.packDisplay.remove();
            o.packDisplay = null;
            Location at = o.anchor.clone();
            player.spawnParticle(Particle.POOF, at, 25, 0.25, 0.3, 0.25, 0.05);
            player.spawnParticle(Particle.FIREWORK, at, 30, 0.2, 0.2, 0.2, 0.15);
            player.playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.2f);
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.8f);
            // Face-down stack: the first card is on top (closest to the player).
            for (int i = 0; i < o.cards.size(); i++) {
                Pose pose = new Pose(i * 0.015f, -i * 0.02f, -i * 0.03f, 1.1f);
                o.poses.add(pose);
                o.cardDisplays.add(spawn(player, o.anchor, plugin.items().cardBack(null), pose));
            }
            o.phase = Phase.CARDS;
            o.index = 0;
            o.animating = false;
            hint(player, "Click to flip", false);
        });
    }

    /** Rare+ card: light the back up one rarity higher. */
    private void climb(Opening o, Player player) {
        Revealed card = o.cards.get(o.index);
        List<Rarity> tiers = climbTiers(card.def().rarity());
        Rarity tier = tiers.get(o.climbStep);
        o.climbStep++;
        ItemDisplay display = o.cardDisplays.get(o.index);
        Pose pose = o.poses.get(o.index);
        o.animating = true;

        display.setItemStack(plugin.items().cardBack(tier.name()));
        display.setGlowColorOverride(rgb(tier));
        display.setGlowing(true);
        pose.x = 0;
        pose.y = 0;
        pose.z = 0.25f;
        pose.scale = 1.15f + 0.08f * o.climbStep;
        move(display, pose, 3);

        float pitch = 0.6f + 0.3f * o.climbStep;
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, pitch);
        if (tier.atLeast(Rarity.EPIC)) {
            player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, pitch);
        }
        player.spawnParticle(Particle.DUST, o.anchor.clone().add(0, 0.2, 0), 20 + 15 * o.climbStep,
                0.35, 0.45, 0.35, 0, new Particle.DustOptions(rgb(tier), 1.4f));

        boolean last = o.climbStep == tiers.size();
        String text = switch (tier) {
            case RARE -> "Rare...?";
            case EPIC -> "EPIC?!";
            case LEGENDARY -> "LEGENDARY!!!";
            case MYTHIC -> "M Y T H I C";
            default -> tier.displayName();
        };
        player.showTitle(Title.title(Component.empty(),
                Component.text(text, tier.color()).decoration(TextDecoration.BOLD, true),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(300))));

        shake(o, display, pose, 3 + o.climbStep, () -> {
            o.animating = false;
            hint(player, last ? "Click to reveal it!" : "Click again...", false);
        });
    }

    /** Turns the top card from back to front. */
    private void flip(Opening o, Player player) {
        Revealed card = o.cards.get(o.index);
        ItemDisplay display = o.cardDisplays.get(o.index);
        Pose pose = o.poses.get(o.index);
        o.animating = true;

        pose.x = 0;
        pose.y = 0.05f;
        pose.z = 0.3f;
        pose.scale = 1.35f;
        pose.roll = 0;
        pose.yaw = (float) (Math.PI / 2);
        move(display, pose, FLIP_HALF_TICKS);
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);

        later(o, FLIP_HALF_TICKS, () -> {
            // Edge-on now: swap to the front and continue the turn from the other side.
            display.setItemStack(plugin.items().createCard(card.record(), card.def(), card.condition()));
            pose.yaw = (float) (-Math.PI / 2);
            move(display, pose, 0);
        });
        later(o, FLIP_HALF_TICKS + 1, () -> {
            pose.yaw = 0;
            move(display, pose, FLIP_HALF_TICKS);
        });
        later(o, FLIP_HALF_TICKS * 2 + 1, () -> {
            reveal(o, player, card, display);
            o.shown = true;
            o.animating = false;
            boolean lastCard = o.index == o.cards.size() - 1;
            hint(player, lastCard ? "Click to finish" : "Click for the next card", false);
        });
    }

    private void reveal(Opening o, Player player, Revealed card, ItemDisplay display) {
        Rarity rarity = card.def().rarity();
        player.showTitle(Title.title(
                Component.text(card.def().name(), rarity.color()).decoration(TextDecoration.BOLD, rarity.glint()),
                Component.text(rarity.displayName(), rarity.color())
                        .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(card.condition().name(), card.condition().color())),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2500), Duration.ofMillis(300))));
        if (rarity.atLeast(Rarity.RARE)) {
            display.setGlowColorOverride(rgb(rarity));
            display.setGlowing(true);
        } else {
            display.setGlowing(false);
        }
        Location at = o.anchor.clone().add(0, 0.2, 0);
        Location ear = player.getLocation();
        switch (rarity) {
            case COMMON -> player.playSound(ear, Sound.UI_BUTTON_CLICK, 0.8f, 1.4f);
            case UNCOMMON -> player.playSound(ear, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            case RARE -> {
                player.playSound(ear, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                player.spawnParticle(Particle.HAPPY_VILLAGER, at, 30, 0.4, 0.5, 0.4, 0.1);
            }
            case EPIC -> {
                player.playSound(ear, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.8f);
                player.playSound(ear, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
                player.spawnParticle(Particle.WITCH, at, 60, 0.4, 0.6, 0.4, 0.2);
            }
            default -> { // LEGENDARY, MYTHIC
                player.playSound(ear, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                player.playSound(ear, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
                player.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 120, 0.5, 0.8, 0.5, 0.5);
                if (plugin.settings().broadcastLegendary()) {
                    plugin.getServer().broadcast(Component.text(player.getName(), NamedTextColor.YELLOW)
                            .append(Component.text(" pulled a ", NamedTextColor.GRAY))
                            .append(Component.text(rarity.displayName().toUpperCase(Locale.ROOT) + " "
                                    + card.def().name(), rarity.color()).decoration(TextDecoration.BOLD, true))
                            .append(Component.text("!", NamedTextColor.GRAY)));
                }
            }
        }
    }

    /** Face-up card slides down into the row; the next card is on top. */
    private void tossCard(Opening o, Player player) {
        int i = o.index;
        ItemDisplay display = o.cardDisplays.get(i);
        Pose pose = o.poses.get(i);
        float spacing = 0.42f;
        pose.x = -spacing * (o.cards.size() - 1) / 2f + spacing * i;
        pose.y = -0.75f;
        pose.z = 0.1f;
        pose.scale = 0.45f;
        pose.roll = 0;
        move(display, pose, 5);
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.6f);

        o.index++;
        o.climbStep = 0;
        o.shown = false;
        if (o.index >= o.cards.size()) {
            o.phase = Phase.DONE;
            o.animating = true;
            later(o, 20, () -> finish(o, player, true));
            return;
        }
        // Bring the next card to the top of the stack
        Pose next = o.poses.get(o.index);
        next.x = 0;
        next.y = 0;
        next.z = 0;
        move(o.cardDisplays.get(o.index), next, 4);
        hint(player, "Click to flip", false);
    }

    // ---- End ----

    /**
     * Removes the floating items and gives the cards.
     *
     * @param summary show the chat summary of what was pulled
     */
    private void finish(Opening o, Player player, boolean summary) {
        if (o.finished) {
            return;
        }
        o.finished = true;
        active.remove(o.playerId, o);
        lastFinished.put(o.playerId, System.currentTimeMillis());
        for (BukkitTask task : o.tasks) {
            task.cancel();
        }
        if (o.ticker != null) {
            o.ticker.cancel();
        }
        if (o.packDisplay != null) {
            o.packDisplay.remove();
        }
        for (ItemDisplay display : o.cardDisplays) {
            display.remove();
        }
        if (o.preview) {
            if (player != null && player.isOnline()) {
                player.sendActionBar(Component.empty());
                Msg.info(player, "Preview finished (nothing was given).");
            }
            return;
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (Revealed card : o.cards) {
            stacks.add(plugin.items().createCard(card.record(), card.def(), card.condition()));
        }
        plugin.delivery().deliver(player, o.playerId, stacks);
        if (player == null || !player.isOnline() || !summary) {
            return;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 0.8f);
        player.sendActionBar(Component.empty());
        Msg.ok(player, "You pulled:");
        long total = 0;
        for (int i = o.cards.size() - 1; i >= 0; i--) {
            Revealed card = o.cards.get(i);
            total += card.buylistPrice();
            player.sendMessage(Component.text("  • ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(card.def().name(), card.def().rarity().color()))
                    .append(Component.text(" (" + card.def().rarity().displayName() + ", ", NamedTextColor.GRAY))
                    .append(Component.text(card.condition().name(), card.condition().color()))
                    .append(Component.text(") ", NamedTextColor.GRAY))
                    .append(Component.text(Msg.coins(card.buylistPrice()) + " coins", NamedTextColor.YELLOW)));
        }
        player.sendMessage(Component.text("  Buylist value: ", NamedTextColor.GRAY)
                .append(Component.text(Msg.coins(total) + " coins", NamedTextColor.GOLD)));
    }

    /** Called when a player quits, dies, teleports or changes world. */
    public void flush(Player player) {
        Opening o = active.get(player.getUniqueId());
        if (o != null) {
            finish(o, player, player.isOnline() && !player.isDead());
        }
    }

    /** Called on shutdown. */
    public void flushAll() {
        for (Opening o : new ArrayList<>(active.values())) {
            finish(o, plugin.getServer().getPlayer(o.playerId), false);
        }
    }

    // ---- Helpers ----

    private ItemDisplay spawn(Player viewer, Location anchor, ItemStack item, Pose pose) {
        ItemDisplay display = anchor.getWorld().spawn(anchor, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(item);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(pose.toTransformation());
        });
        viewer.showEntity(plugin, display);
        return display;
    }

    /** Smoothly moves a floating item to a pose over the given ticks (0 = instantly). */
    private static void move(ItemDisplay display, Pose pose, int ticks) {
        if (display == null || !display.isValid()) {
            return;
        }
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(ticks);
        display.setTransformation(pose.toTransformation());
    }

    private void shake(Opening o, ItemDisplay display, Pose pose, int times, Runnable then) {
        for (int i = 0; i < times; i++) {
            float roll = (i % 2 == 0 ? 1 : -1) * (0.10f + 0.03f * i);
            later(o, i * 2, () -> {
                Pose p = pose.copy();
                p.roll = roll;
                move(display, p, 2);
            });
        }
        later(o, times * 2, () -> {
            pose.roll = 0;
            move(display, pose, 2);
        });
        later(o, times * 2 + 2, then);
    }

    private void later(Opening o, int ticks, Runnable runnable) {
        BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!o.finished) {
                runnable.run();
            }
        }, Math.max(1, ticks));
        o.tasks.add(task);
    }

    private static void hint(Player player, String text, boolean withSkip) {
        Component message = Component.text(text, NamedTextColor.YELLOW);
        if (withSkip) {
            message = message.append(Component.text("   (sneak + click to skip)", NamedTextColor.GRAY));
        }
        player.sendActionBar(message);
    }

    private static Color rgb(Rarity rarity) {
        TextColor c = rarity.color();
        return Color.fromRGB(c.red(), c.green(), c.blue());
    }
}

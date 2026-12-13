package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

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
 * The better the card, the bigger the show: spins, rings, a night sky for Legendary, and The Glitch, which
 * first pretends to be Mythic and then "breaks" the game.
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
    /** Animations still to play in an admin preview. */
    private final Map<UUID, Deque<Runnable>> previews = new HashMap<>();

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
        final List<ItemDisplay> extras = new ArrayList<>();
        final Set<Integer> announced = new HashSet<>();
        boolean auto;          // admin preview: clicks itself
        boolean timeChanged;
        boolean darkness;
        long nextAuto;
        Runnable after;        // runs once when the opening ends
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
     * @param after  runs when the opening is over (rewards are told here so they don't spoil the reveal)
     */
    public void start(Player player, UUID playerId, PackDefinition pack, List<Revealed> cards, Runnable after) {
        begin(player, playerId, pack, cards, false, false, after);
    }

    /**
     * Admin test: plays one animation after the other and clicks for you. Gives nothing.
     *
     * @param singles one card per animation
     * @param extras  more animations after the cards (grading, level up); each gets a "done" callback
     */
    public void preview(Player player, PackDefinition pack, List<Revealed> singles,
                        List<Consumer<Runnable>> extras) {
        UUID id = player.getUniqueId();
        Deque<Runnable> queue = new ArrayDeque<>();
        previews.put(id, queue);
        boolean first = true;
        for (Revealed card : singles) {
            boolean withPack = first;
            first = false;
            queue.add(() -> {
                Player now = plugin.getServer().getPlayer(id);
                if (now == null) {
                    previews.remove(id);
                    return;
                }
                Msg.info(now, "Preview: " + card.def().rarity().displayName());
                begin(now, id, pack, List.of(card), true, !withPack, () -> nextPreview(id));
            });
        }
        for (Consumer<Runnable> extra : extras) {
            queue.add(() -> extra.accept(() -> nextPreview(id)));
        }
        nextPreview(id);
    }

    private void nextPreview(UUID id) {
        Deque<Runnable> queue = previews.get(id);
        if (queue == null || !plugin.isEnabled()) {
            return;
        }
        Runnable next = queue.poll();
        if (next == null) {
            previews.remove(id);
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) {
                Msg.info(player, "Preview finished (nothing was given).");
            }
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, next, 10L);
    }

    private void begin(Player player, UUID playerId, PackDefinition pack, List<Revealed> cards, boolean preview,
                       boolean skipPack, Runnable after) {
        List<Revealed> sorted = new ArrayList<>(cards);
        sorted.sort(Comparator.comparing((Revealed r) -> r.def().rarity())
                .thenComparingLong(Revealed::buylistPrice));
        Opening o = new Opening(playerId, pack, sorted, preview);
        o.after = after;
        o.auto = preview;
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

        if (skipPack) {
            buildStack(o, player);
        } else {
            o.packPose = new Pose(0, 0, 0, 1.2f);
            o.packDisplay = spawn(player, anchor, plugin.items().createPack(UUID.randomUUID(), pack), o.packPose);
            player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1f, 1.3f);
            hint(player, "Click to tear the pack open", true);
        }
        o.nextAuto = System.currentTimeMillis() + 800;
        o.ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> watch(o), 2L, 2L);
    }

    /** Player gone or idle too long -> finish. Also drives the admin preview. */
    private void watch(Opening o) {
        if (o.finished) {
            return;
        }
        Player player = plugin.getServer().getPlayer(o.playerId);
        if (player == null || !player.isOnline() || player.isDead()) {
            finish(o, player, false);
            return;
        }
        long now = System.currentTimeMillis();
        if (o.animating) {
            o.lastActivity = now;
            o.nextAuto = now + 900;
            return;
        }
        if (o.auto) {
            o.lastActivity = now;
            if (now >= o.nextAuto) {
                o.nextAuto = now + 900;
                step(o, player);
            }
            return;
        }
        long idleMs = now - o.lastActivity;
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
            previews.remove(o.playerId);
            finish(o, player, true);
            return true;
        }
        if (!o.animating && !o.auto) {
            step(o, player);
        }
        return true;
    }

    private void step(Opening o, Player player) {
        switch (o.phase) {
            case PACK -> burstPack(o, player);
            case CARDS -> {
                Rarity rarity = o.cards.get(o.index).def().rarity();
                if (o.shown) {
                    tossCard(o, player);
                } else if (o.climbStep < climbTiers(rarity).size()) {
                    climb(o, player);
                } else if (rarity == Rarity.SECRET) {
                    glitch(o, player);
                } else {
                    flip(o, player);
                }
            }
            case DONE -> finish(o, player, true);
        }
    }

    /** Rarities a card "climbs" through before it flips: Rare and up, ending at its own rarity. */
    static List<Rarity> climbTiers(Rarity rarity) {
        List<Rarity> tiers = new ArrayList<>();
        for (Rarity r : Rarity.values()) {
            if (r != Rarity.SECRET && r.atLeast(Rarity.RARE) && rarity.atLeast(r)) {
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
            buildStack(o, player);
            o.animating = false;
        });
    }

    /** Face-down stack: the first card is on top (closest to the player). */
    private void buildStack(Opening o, Player player) {
        for (int i = 0; i < o.cards.size(); i++) {
            Pose pose = new Pose(i * 0.015f, -i * 0.02f, -i * 0.03f, 1.1f);
            o.poses.add(pose);
            o.cardDisplays.add(spawn(player, o.anchor, plugin.items().cardBack(null), pose));
        }
        o.phase = Phase.CARDS;
        o.index = 0;
        hint(player, "Click to flip", false);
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

    /** Turns the top card from back to front. Better cards rise higher and spin first. */
    private void flip(Opening o, Player player) {
        Revealed card = o.cards.get(o.index);
        ItemDisplay display = o.cardDisplays.get(o.index);
        Pose pose = o.poses.get(o.index);
        Rarity rarity = card.def().rarity();
        o.animating = true;

        pose.x = 0;
        pose.z = 0.3f;
        pose.roll = 0;
        int spins;
        float height;
        float size;
        switch (rarity) {
            case COMMON -> { spins = 0; height = 0.02f; size = 1.3f; }
            case UNCOMMON -> { spins = 0; height = 0.14f; size = 1.4f; }
            case RARE -> { spins = 1; height = 0.18f; size = 1.5f; }
            case EPIC -> { spins = 2; height = 0.25f; size = 1.65f; }
            case LEGENDARY -> { spins = 4; height = 0.32f; size = 1.85f; }
            default -> { spins = 6; height = 0.36f; size = 2.0f; }
        }
        pose.y = height;
        pose.scale = size;

        int start = 1;
        if (rarity.atLeast(Rarity.LEGENDARY)) {
            night(o, player);
            player.playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.7f);
            // Rise slowly while a ring closes in
            move(display, pose, 14);
            Color color = rgb(rarity);
            for (int i = 0; i < 14; i++) {
                int step = i;
                later(o, 1 + i, () -> {
                    Effects.ring(player, o.anchor.clone().add(0, -0.5 + step * 0.06, 0), 1.6 - step * 0.09,
                            color, 24);
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HARP, 0.7f, 0.5f + step * 0.1f);
                });
            }
            start = 16;
        }

        // Spin with the back showing (quarter turns, so it always turns the same way)
        int quarter = rarity.atLeast(Rarity.LEGENDARY) ? 2 : 3;
        int at = start;
        for (int q = 1; q <= spins * 4; q++) {
            int turn = q;
            later(o, at, () -> {
                pose.yaw = (float) (turn % 4 * Math.PI / 2);
                move(display, pose, quarter);
                if (turn % 4 == 0) {
                    player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 0.8f + turn * 0.04f);
                }
                if (rarity.atLeast(Rarity.EPIC)) {
                    double a = turn * 0.8;
                    player.spawnParticle(Particle.END_ROD, o.anchor.clone()
                            .add(Math.cos(a) * 0.8, -0.4 + turn * 0.05, Math.sin(a) * 0.8), 1, 0, 0, 0, 0);
                }
            });
            at += quarter;
        }

        later(o, at, () -> {
            pose.yaw = (float) (Math.PI / 2);
            move(display, pose, FLIP_HALF_TICKS);
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
        });
        later(o, at + FLIP_HALF_TICKS, () -> {
            // Edge-on now: swap to the front and continue the turn from the other side.
            display.setItemStack(plugin.items().createCard(card.record(), card.def(), card.condition()));
            pose.yaw = (float) (-Math.PI / 2);
            move(display, pose, 0);
        });
        later(o, at + FLIP_HALF_TICKS + 1, () -> {
            pose.yaw = 0;
            move(display, pose, FLIP_HALF_TICKS);
        });
        later(o, at + FLIP_HALF_TICKS * 2 + 1, () -> {
            reveal(o, player, card, display);
            o.shown = true;
            int showTime = rarity.atLeast(Rarity.LEGENDARY) ? 50 : rarity.atLeast(Rarity.EPIC) ? 16 : 1;
            later(o, showTime, () -> {
                daylight(o, player);
                o.animating = false;
                boolean lastCard = o.index == o.cards.size() - 1;
                hint(player, lastCard ? "Click to finish" : "Click for the next card", false);
            });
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
            case UNCOMMON -> {
                player.playSound(ear, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
                player.spawnParticle(Particle.HAPPY_VILLAGER, at, 8, 0.3, 0.3, 0.3, 0);
            }
            case RARE -> {
                player.playSound(ear, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                player.spawnParticle(Particle.HAPPY_VILLAGER, at, 30, 0.4, 0.5, 0.4, 0.1);
                Effects.ring(player, o.anchor, 0.7, rgb(rarity), 28);
            }
            case EPIC -> {
                player.playSound(ear, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
                player.spawnParticle(Particle.WITCH, at, 60, 0.4, 0.6, 0.4, 0.2);
                Effects.sphere(player, at, Particle.END_ROD, 40, 0.15);
                for (int i = 0; i < 6; i++) {
                    int step = i;
                    later(o, i * 2, () -> {
                        player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f,
                                0.7f + step * 0.2f);
                        Effects.ring(player, o.anchor, 0.4 + step * 0.2, rgb(rarity), 24);
                    });
                }
            }
            case LEGENDARY, MYTHIC -> {
                boolean mythic = rarity == Rarity.MYTHIC;
                player.playSound(ear, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                player.playSound(ear, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 1.2f);
                if (mythic) {
                    player.playSound(ear, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1f);
                }
                player.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 150, 0.5, 0.8, 0.5, 0.5);
                Effects.sphere(player, at, Particle.END_ROD, 80, 0.35);
                for (int i = 0; i < 40; i++) {
                    int step = i;
                    later(o, i, () -> {
                        for (int arm = 0; arm < (mythic ? 4 : 2); arm++) {
                            double a = step * 0.35 + arm * Math.PI * 2 / (mythic ? 4 : 2);
                            player.spawnParticle(Particle.DUST, o.anchor.clone()
                                            .add(Math.cos(a), -0.8 + step * 0.045, Math.sin(a)), 3,
                                    0.03, 0.03, 0.03, 0, new Particle.DustOptions(rgb(rarity), 1.5f));
                        }
                        if (step % 8 == 0) {
                            Location burst = o.anchor.clone().add((step % 16 == 0 ? 1 : -1) * 1.1, 0.7, 0);
                            player.spawnParticle(Particle.FIREWORK, burst, 30, 0.1, 0.1, 0.1, 0.18);
                            player.playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
                        }
                    });
                }
                announce(o, player, o.index);
            }
            default -> {
            }
        }
    }

    /** Server-wide message for Legendary and better. Never for previews. */
    private void announce(Opening o, Player player, int index) {
        Revealed card = o.cards.get(index);
        Rarity rarity = card.def().rarity();
        if (o.preview || player == null || !rarity.atLeast(Rarity.LEGENDARY)
                || !plugin.settings().broadcastLegendary() || !o.announced.add(index)) {
            return;
        }
        plugin.getServer().broadcast(Component.text(player.getName(), NamedTextColor.YELLOW)
                .append(Component.text(" pulled a ", NamedTextColor.GRAY))
                .append(Component.text(rarity.displayName().toUpperCase(Locale.ROOT) + " "
                        + card.def().name(), rarity.color()).decoration(TextDecoration.BOLD, true))
                .append(Component.text("!", NamedTextColor.GRAY)));
        if (rarity == Rarity.SECRET) {
            for (Player other : plugin.getServer().getOnlinePlayers()) {
                other.playSound(other.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1.4f);
            }
        }
    }

    // ---- The Glitch ----

    /** The secret card: the game "breaks", the card shatters, everything goes silent, then it lands. */
    private void glitch(Opening o, Player player) {
        Revealed card = o.cards.get(o.index);
        ItemDisplay display = o.cardDisplays.get(o.index);
        Pose pose = o.poses.get(o.index);
        o.animating = true;
        // Everything else disappears
        for (int i = 0; i < o.cardDisplays.size(); i++) {
            if (i != o.index) {
                o.cardDisplays.get(i).setViewRange(0f);
            }
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Color[] colors = {Color.FUCHSIA, Color.AQUA, Color.LIME, Color.WHITE, Color.RED};
        String[] noise = {"ERR0R", "M Y T H 1 C", "n̷u̷l̷l̷", "0xDEADBEEF", "???", "DO NOT OPEN"};

        player.clearTitle();
        for (int beat : new int[]{1, 12, 20}) {
            later(o, beat, () -> player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 1f));
        }
        later(o, 6, () -> {
            night(o, player);
            o.darkness = true;
            player.sendPotionEffectChange(player,
                    new PotionEffect(PotionEffectType.DARKNESS, 200, 0, false, false, false));
        });

        // The card freaks out
        for (int t = 24; t < 84; t += 2) {
            int tick = t;
            later(o, tick, () -> {
                Pose p = pose.copy();
                float power = (tick - 20) / 64f;
                p.x = (float) random.nextDouble(-0.35, 0.35) * power;
                p.y = 0.15f + (float) random.nextDouble(-0.25, 0.25) * power;
                p.z = 0.35f;
                p.roll = (float) random.nextDouble(-1.2, 1.2) * power;
                p.yaw = (float) random.nextDouble(-0.9, 0.9) * power;
                p.scale = 1.4f + (float) random.nextDouble(-0.5, 0.7) * power;
                move(display, p, tick % 6 == 0 ? 0 : 2);
                if (tick % 4 == 0) {
                    Rarity fake = Rarity.values()[random.nextInt(Rarity.values().length)];
                    display.setItemStack(random.nextBoolean() ? plugin.items().cardBack(fake.name())
                            : plugin.items().createCard(card.record(), card.def(), card.condition()));
                }
                Color color = colors[random.nextInt(colors.length)];
                display.setGlowColorOverride(color);
                display.setGlowing(true);
                Location spot = o.anchor.clone().add(random.nextDouble(-1.2, 1.2), random.nextDouble(-0.7, 0.9),
                        random.nextDouble(-0.4, 0.4));
                player.spawnParticle(Particle.DUST, spot, 14, 0.18, 0.02, 0.02, 0,
                        new Particle.DustOptions(color, 1.6f));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BIT, 0.9f,
                        (float) random.nextDouble(0.5, 2.0));
                if (tick % 12 == 0) {
                    player.playSound(player.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
                    player.showTitle(Title.title(
                            Component.text(noise[random.nextInt(noise.length)], NamedTextColor.RED),
                            Component.text("abcdefghijklm", NamedTextColor.DARK_GRAY)
                                    .decorate(TextDecoration.OBFUSCATED),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(600), Duration.ZERO)));
                }
            });
        }

        // Shatter into pieces that circle the player's view
        int pieces = 10;
        later(o, 56, () -> {
            player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_SCREAM, 0.8f, 0.6f);
            for (int i = 0; i < pieces; i++) {
                Pose piece = new Pose(0, 0.15f, 0.2f, 0.3f);
                o.extras.add(spawn(player, o.anchor,
                        plugin.items().cardBack(Rarity.values()[i % Rarity.values().length].name()), piece));
            }
        });
        for (int t = 58; t < 90; t += 4) {
            int tick = t;
            later(o, tick, () -> orbit(o, (tick - 58) * 0.16f, 0.4f + (tick - 58) * 0.035f, 0.3f, 4));
        }

        // Implode, then silence
        later(o, 92, () -> {
            player.clearTitle();
            player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 1.5f, 0.8f);
            orbit(o, 6f, 0f, 0.02f, 16);
            pose.x = 0;
            pose.y = 0.2f;
            pose.z = 0.3f;
            pose.roll = 0;
            pose.yaw = 0;
            pose.scale = 0.02f;
            move(display, pose, 16);
        });

        // Land
        later(o, 126, () -> {
            display.setItemStack(plugin.items().createCard(card.record(), card.def(), card.condition()));
            display.setGlowColorOverride(Color.AQUA);
            pose.scale = 2.3f;
            move(display, pose, 5);
            Location at = o.anchor.clone().add(0, 0.2, 0);
            player.spawnParticle(Particle.SONIC_BOOM, at, 1);
            Effects.sphere(player, at, Particle.END_ROD, 140, 0.6);
            player.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 220, 0.6, 0.9, 0.6, 0.7);
            player.playSound(player.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 1.2f, 1f);
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 0.7f);
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
            o.darkness = false;
            player.sendPotionEffectChangeRemove(player, PotionEffectType.DARKNESS);
            Component corrupt = Component.text("##", NamedTextColor.LIGHT_PURPLE).decorate(TextDecoration.OBFUSCATED);
            player.showTitle(Title.title(
                    corrupt.append(Component.text(" " + card.def().name().toUpperCase(Locale.ROOT) + " ",
                                    NamedTextColor.AQUA).decoration(TextDecoration.OBFUSCATED, false)
                            .decorate(TextDecoration.BOLD)).append(corrupt),
                    Component.text("SECRET · " + card.condition().name(), NamedTextColor.WHITE)
                            .decoration(TextDecoration.OBFUSCATED, false),
                    Title.Times.times(Duration.ZERO, Duration.ofSeconds(4), Duration.ofMillis(600))));
            announce(o, player, o.index);
        });
        for (int t = 128; t < 196; t += 4) {
            int tick = t;
            later(o, tick, () -> {
                orbit(o, 6f + (tick - 128) * 0.07f, 1.25f, 0.35f, 4);
                double a = tick * 0.2;
                for (int arm = 0; arm < 3; arm++) {
                    double angle = a + arm * Math.PI * 2 / 3;
                    player.spawnParticle(Particle.DUST, o.anchor.clone()
                                    .add(Math.cos(angle) * 1.4, -0.7 + (tick - 128) * 0.025, Math.sin(angle) * 1.4),
                            6, 0.05, 0.05, 0.05, 0, new Particle.DustOptions(colors[arm], 1.8f));
                }
            });
        }
        later(o, 198, () -> {
            o.extras.forEach(ItemDisplay::remove);
            o.extras.clear();
            daylight(o, player);
            o.shown = true;
            o.animating = false;
            hint(player, "Click to finish", false);
        });
    }

    /** Places the shattered pieces on a circle facing the player. */
    private static void orbit(Opening o, float angle, float radius, float scale, int ticks) {
        for (int i = 0; i < o.extras.size(); i++) {
            float a = angle + (float) (Math.PI * 2 * i / o.extras.size());
            Pose p = new Pose((float) Math.cos(a) * radius, 0.15f + (float) Math.sin(a) * radius * 0.7f, 0.2f, scale);
            p.roll = a;
            move(o.extras.get(i), p, ticks);
        }
    }

    /** Darkens the sky for this player only. */
    private void night(Opening o, Player player) {
        o.timeChanged = true;
        player.setPlayerTime(18000L, false);
    }

    private void daylight(Opening o, Player player) {
        if (o.timeChanged && player != null) {
            o.timeChanged = false;
            player.resetPlayerTime();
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
        o.extras.forEach(ItemDisplay::remove);
        if (player != null && player.isOnline()) {
            daylight(o, player);
            if (o.darkness) {
                player.sendPotionEffectChangeRemove(player, PotionEffectType.DARKNESS);
            }
        }
        if (o.preview) {
            if (player != null && player.isOnline()) {
                player.sendActionBar(Component.empty());
            }
            if (o.after != null) {
                o.after.run();
            }
            return;
        }
        // Skipped openings still announce their big pulls
        for (int i = 0; i < o.cards.size(); i++) {
            announce(o, player, i);
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (Revealed card : o.cards) {
            // Cards for the storage are already there
            if (!CardRecord.STORED.equals(card.record().status())) {
                stacks.add(plugin.items().createCard(card.record(), card.def(), card.condition()));
            }
        }
        plugin.delivery().deliver(player, o.playerId, stacks);
        if (o.after != null && plugin.isEnabled()) {
            o.after.run();
        }
        if (player == null || !player.isOnline() || !summary) {
            return;
        }
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 0.8f);
        player.sendActionBar(Component.empty());
        Msg.ok(player, stacks.isEmpty() ? "You pulled (now in your /storage):" : "You pulled:");
        long total = 0;
        for (int i = o.cards.size() - 1; i >= 0; i--) {
            Revealed card = o.cards.get(i);
            total += card.buylistPrice();
            player.sendMessage(Component.text("  • ", NamedTextColor.DARK_GRAY)
                    .append(Component.text((card.record().foil() ? "Foil " : "") + card.def().name(),
                            card.def().rarity().color()))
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
        previews.remove(player.getUniqueId());
        Opening o = active.get(player.getUniqueId());
        if (o != null) {
            finish(o, player, player.isOnline() && !player.isDead());
        }
    }

    /** Called on shutdown. */
    public void flushAll() {
        previews.clear();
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
        return Effects.rgb(rarity.color());
    }
}

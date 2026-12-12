package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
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
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;

/** Small animations outside of pack openings, plus particle shapes. Everything is shown to one player only. */
public final class Effects {

    private Effects() {
    }

    private static void later(CardShopPlugin plugin, int ticks, Runnable runnable) {
        plugin.getServer().getScheduler().runTaskLater(plugin, runnable, Math.max(1, ticks));
    }

    static Color rgb(TextColor c) {
        return Color.fromRGB(c.red(), c.green(), c.blue());
    }

    /** A flat ring of dust around a point. */
    static void ring(Player player, Location center, double radius, Color color, int points) {
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.0f);
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            player.spawnParticle(Particle.DUST, center.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius),
                    1, 0, 0, 0, 0, dust);
        }
    }

    /** An even ball of particles flying outwards. */
    static void sphere(Player player, Location center, Particle particle, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double y = 1 - 2.0 * (i + 0.5) / points;
            double r = Math.sqrt(1 - y * y);
            double a = i * 2.399963;
            // count 0 = the offsets are the flying direction
            player.spawnParticle(particle, center, 0, Math.cos(a) * r, y, Math.sin(a) * r, speed);
        }
    }

    public static void levelUp(CardShopPlugin plugin, Player player) {
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.1f);
        for (int i = 0; i < 20; i++) {
            int step = i;
            later(plugin, i, () -> {
                if (!player.isOnline()) {
                    return;
                }
                Location feet = player.getLocation();
                for (int arm = 0; arm < 2; arm++) {
                    double a = step * 0.55 + arm * Math.PI;
                    player.spawnParticle(Particle.END_ROD,
                            feet.clone().add(Math.cos(a) * 0.9, step * 0.12, Math.sin(a) * 0.9), 1, 0, 0, 0, 0);
                }
                if (step % 4 == 0) {
                    player.playSound(feet, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 0.7f + step * 0.06f);
                }
            });
        }
    }

    /** The grading "slab" moment: the card spins faster, stops, and the grade is stamped on. */
    public static void grading(CardShopPlugin plugin, Player player, ItemStack card, int grade, Runnable done) {
        Location eye = player.getEyeLocation();
        Vector forward = eye.getDirection().setY(0);
        if (forward.lengthSquared() < 1.0E-4) {
            forward = new Vector(0, 0, 1);
        }
        Location anchor = eye.clone().add(forward.normalize().multiply(2.0));
        anchor.setY(eye.getY() - 0.15);
        anchor.setYaw(eye.getYaw() + 180f + plugin.settings().displayYawOffset());
        anchor.setPitch(0);

        ItemDisplay display = anchor.getWorld().spawn(anchor, ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setItemStack(card);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(transform(0, 1.2f));
        });
        player.showEntity(plugin, display);

        int quarters = 16;
        int at = 2;
        for (int i = 1; i <= quarters; i++) {
            int step = i;
            // fast in the middle, slow at the start and the end
            int duration = step < 4 || step > 12 ? 4 : 2;
            later(plugin, at, () -> {
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(duration);
                display.setTransformation(transform((float) (step % 4 * Math.PI / 2), 1.2f));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_SNARE, 0.6f, 0.6f + step * 0.08f);
            });
            at += duration;
        }
        later(plugin, at + 6, () -> {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(3);
            display.setTransformation(transform(0, 1.6f));
            TextColor color = grade >= 10 ? NamedTextColor.GOLD : grade >= 9 ? NamedTextColor.AQUA
                    : grade >= 7 ? NamedTextColor.GREEN : NamedTextColor.RED;
            display.setGlowColorOverride(rgb(color));
            display.setGlowing(true);
            player.showTitle(Title.title(
                    Component.text("GRADE " + grade, color).decorate(TextDecoration.BOLD),
                    Component.text(grade >= 10 ? "GEM MINT!" : grade >= 9 ? "Mint!" : grade >= 7 ? "Not bad"
                            : "Ouch...", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1800), Duration.ofMillis(300))));
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.5f, 1.8f);
            ring(player, anchor, 0.8, rgb(color), 30);
            if (grade >= 10) {
                player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                sphere(player, anchor, Particle.TOTEM_OF_UNDYING, 90, 0.5);
            } else if (grade >= 9) {
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
            }
        });
        later(plugin, at + 40, () -> {
            display.remove();
            done.run();
        });
    }

    private static Transformation transform(float yaw, float scale) {
        return new Transformation(new Vector3f(), new Quaternionf().rotateY(yaw),
                new Vector3f(scale, scale, scale), new Quaternionf());
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.service.UpgradeService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** The upgrader's odds wheel. The result is already saved; green slots show roughly the chance. */
public final class WheelMenu extends Menu {

    /** The ring, clockwise. */
    private static final int[] RING = {2, 3, 4, 5, 6, 16, 25, 34, 42, 41, 40, 39, 38, 28, 19, 10};
    private static final int LAPS = 3;
    private static final int TICKS = 70;

    private final UpgradeService.Offer offer;
    private final boolean win;
    private final Runnable onDone;
    private final int green;
    private final int stop;
    private BukkitTask task;
    private int tick;
    private int pointer = -1;
    private boolean done;

    public WheelMenu(CardShopPlugin plugin, UpgradeService.Offer offer, boolean win, Runnable onDone) {
        super(plugin, "Upgrader");
        this.offer = offer;
        this.win = win;
        this.onDone = onDone;
        this.green = Math.max(1, Math.min(RING.length - 1, (int) Math.round(offer.chance() * RING.length)));
        var random = ThreadLocalRandom.current();
        this.stop = win ? random.nextInt(green) : green + random.nextInt(RING.length - green);
        for (int i = 0; i < RING.length; i++) {
            set(RING[i], segment(i));
        }
        set(22, plugin.items().displayCard(offer.target(), List.of(Msg.plain(
                "Chance: " + String.format(Locale.US, "%.1f", offer.chance() * 100) + "%", NamedTextColor.GREEN))));
    }

    private ItemStack segment(int index) {
        return index < green
                ? icon(Material.LIME_STAINED_GLASS_PANE, "Win", NamedTextColor.GREEN, List.of())
                : icon(Material.RED_STAINED_GLASS_PANE, "Lose", NamedTextColor.RED, List.of());
    }

    public void start(Player player) {
        player.openInventory(getInventory());
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder(false) != this) {
                finish(null);
                return;
            }
            tick++;
            double t = Math.min(1.0, (double) tick / TICKS);
            int steps = (int) Math.round((LAPS * RING.length + stop) * (1 - Math.pow(1 - t, 3)));
            int next = steps % RING.length;
            if (next != pointer) {
                if (pointer >= 0) {
                    set(RING[pointer], segment(pointer));
                }
                pointer = next;
                set(RING[pointer], icon(Material.NETHER_STAR, "?", NamedTextColor.WHITE, List.of()));
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.8f);
            }
            if (tick >= TICKS) {
                finish(player);
            }
        }, 1L, 1L);
    }

    private void finish(Player player) {
        if (done) {
            return;
        }
        done = true;
        if (task != null) {
            task.cancel();
        }
        if (player != null) {
            set(31, icon(win ? Material.GOLD_BLOCK : Material.COAL_BLOCK, win ? "UPGRADED!" : "Lost",
                    win ? NamedTextColor.GOLD : NamedTextColor.RED,
                    lore(null, List.of(win ? offer.target().name() + " is in your /storage" : "Your card is gone"),
                            null)));
            player.playSound(player.getLocation(),
                    win ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_ITEM_BREAK, 1f, 1f);
            backButton();
        }
        onDone.run();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (done && slot == BACK_SLOT) {
            plugin.menus().upgrader(player, 0);
        }
    }
}

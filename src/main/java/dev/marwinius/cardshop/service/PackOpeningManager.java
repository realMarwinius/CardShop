package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The pack opening show: cards are revealed one by one as titles, worst first, best last.
 * The cards are given to the player at the end. If they leave early they get them right away;
 * if they are offline or dead, the cards wait in the database until they come back.
 */
public final class PackOpeningManager {

    private final CardShopPlugin plugin;
    private final Map<UUID, Opening> active = new HashMap<>();

    private static final class Opening {
        final UUID playerId;
        final PackDefinition pack;
        final List<Revealed> cards;
        int index = -1;
        BukkitTask task;

        Opening(UUID playerId, PackDefinition pack, List<Revealed> cards) {
            this.playerId = playerId;
            this.pack = pack;
            this.cards = cards;
        }
    }

    public PackOpeningManager(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isOpening(UUID playerId) {
        return active.containsKey(playerId);
    }

    /**
     * @param player may be null if the player already left; then the cards are delivered on next join
     */
    public void start(Player player, UUID playerId, PackDefinition pack, List<Revealed> cards) {
        List<Revealed> sorted = new ArrayList<>(cards);
        sorted.sort(Comparator.comparing((Revealed r) -> r.def().rarity())
                .thenComparingLong(Revealed::buylistPrice));
        Opening opening = new Opening(playerId, pack, sorted);
        if (player == null || !plugin.isEnabled()) {
            finish(opening, player);
            return;
        }
        active.put(playerId, opening);
        player.showTitle(Title.title(
                Component.text("Opening...", NamedTextColor.GOLD),
                Component.text(pack.name(), NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(900), Duration.ofMillis(150))));
        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1f, 1.2f);
        long period = plugin.settings().ticksBetweenCards();
        opening.task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> tick(opening), 20L, period);
    }

    private void tick(Opening opening) {
        Player player = plugin.getServer().getPlayer(opening.playerId);
        if (player == null || player.isDead()) {
            finish(opening, player);
            return;
        }
        opening.index++;
        if (opening.index >= opening.cards.size()) {
            finish(opening, player);
            return;
        }
        reveal(player, opening.cards.get(opening.index), opening.index == opening.cards.size() - 1);
    }

    private void reveal(Player player, Revealed card, boolean last) {
        Rarity rarity = card.def().rarity();
        long stayMs = plugin.settings().ticksBetweenCards() * 50L + (last ? 1200 : 200);
        player.showTitle(Title.title(
                Component.text(card.def().name(), rarity.color()).decoration(TextDecoration.BOLD, rarity.glint()),
                Component.text(rarity.displayName(), rarity.color())
                        .append(Component.text(" · ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(card.condition().name(), card.condition().color())),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(stayMs), Duration.ofMillis(200))));

        Location at = player.getLocation().add(0, 1, 0);
        switch (rarity) {
            case COMMON -> player.playSound(at, Sound.UI_BUTTON_CLICK, 0.8f, 1.4f);
            case UNCOMMON -> player.playSound(at, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            case RARE -> {
                player.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, 25, 0.5, 0.6, 0.5, 0.1);
            }
            case EPIC -> {
                player.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.8f);
                player.playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
                player.getWorld().spawnParticle(Particle.WITCH, at, 50, 0.5, 0.8, 0.5, 0.2);
            }
            default -> { // LEGENDARY, MYTHIC
                player.playSound(at, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, at, 80, 0.5, 0.8, 0.5, 0.4);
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

    private void finish(Opening opening, Player player) {
        if (opening.task != null) {
            opening.task.cancel();
        }
        active.remove(opening.playerId);
        List<ItemStack> stacks = new ArrayList<>();
        for (Revealed card : opening.cards) {
            stacks.add(plugin.items().createCard(card.record(), card.def(), card.condition()));
        }
        plugin.delivery().deliver(player, opening.playerId, stacks);
        if (player == null || !player.isOnline()) {
            return;
        }
        Msg.ok(player, "You pulled:");
        long total = 0;
        for (int i = opening.cards.size() - 1; i >= 0; i--) {
            Revealed card = opening.cards.get(i);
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

    /** Called when a player quits: hand out the cards immediately. */
    public void flush(Player player) {
        Opening opening = active.get(player.getUniqueId());
        if (opening != null) {
            finish(opening, player);
        }
    }

    /** Called on shutdown. */
    public void flushAll() {
        for (Opening opening : new ArrayList<>(active.values())) {
            finish(opening, plugin.getServer().getPlayer(opening.playerId));
        }
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.item.ItemFactory;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.service.BoxService;
import dev.marwinius.cardshop.service.PackService.Pull;
import dev.marwinius.cardshop.service.PackService.Revealed;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The spinning box reel. Only shows cards that are already saved; click to skip.
 * The cards flying past are rolled with the real odds, so there are no fake "near misses".
 */
public final class ReelMenu extends Menu {

    private static final int SPIN_TICKS = 60;
    private static final int STAGGER_TICKS = 8;
    private static final int PAUSE_TICKS = 25;
    /** The strip stops here, so the winning card is at RESULT + 4 (the middle of the row). */
    private static final int STOP = 28;

    /** One row of the reel. */
    private record Reel(int row, ItemStack[] strip, Revealed result) {
    }

    private final Boxes.Box box;
    private final List<List<Reel>> rounds = new ArrayList<>();
    private final Runnable onDone;
    private final Runnable results;
    private BukkitTask task;
    private int round;
    private int tick;
    private int lastPosition = -1;
    private boolean done;
    private int openCount;
    private List<Revealed> battleMine;
    private List<Revealed> battleTheirs;
    private String opponentName;

    private ReelMenu(CardShopPlugin plugin, String title, Boxes.Box box, Runnable onDone,
                     java.util.function.Consumer<ReelMenu> results) {
        super(plugin, title);
        this.box = box;
        this.onDone = onDone;
        this.results = () -> results.accept(this);
    }

    public static ReelMenu forBox(CardShopPlugin plugin, Boxes.Box box, int count, List<Revealed> cards,
                                  boolean toStorage, Runnable onDone) {
        ReelMenu menu = new ReelMenu(plugin, box.name(), box, onDone,
                m -> m.boxResults(count, cards, toStorage));
        // With more than five cards, the five best get a reel and all of them are shown afterwards
        List<Revealed> shown = cards.stream()
                .sorted(Comparator.comparingInt((Revealed r) -> r.def().rarity().ordinal()).reversed())
                .limit(5).toList();
        int first = shown.size() == 1 ? 2 : shown.size() <= 3 ? 1 : 0;
        List<Reel> reels = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            reels.add(menu.reel(first + i, shown.get(i)));
        }
        menu.rounds.add(reels);
        return menu;
    }

    public static ReelMenu forBattle(CardShopPlugin plugin, Boxes.Box box, List<Revealed> mine,
                                     List<Revealed> theirs, String opponent, int winner, Runnable onDone) {
        ReelMenu menu = new ReelMenu(plugin, "Box Battle", box, onDone,
                m -> m.battleResults(mine, theirs, opponent, winner));
        for (int i = 0; i < mine.size(); i++) {
            menu.rounds.add(List.of(menu.reel(1, mine.get(i)), menu.reel(3, theirs.get(i))));
        }
        menu.battleHeaders(mine, theirs, opponent, 0);
        return menu;
    }

    public void start(Player player) {
        frame(0);
        player.openInventory(getInventory());
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> spin(player), 1L, 1L);
    }

    private void spin(Player player) {
        if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder(false) != this) {
            finish();
            return;
        }
        tick++;
        int total = SPIN_TICKS + STAGGER_TICKS * (rounds.get(round).size() - 1);
        if (tick <= total) {
            int position = position(tick, 0);
            frame(tick);
            if (position != lastPosition) {
                lastPosition = position;
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.3f, 1.8f);
            }
            if (tick == total) {
                landed(player);
            }
        } else if (tick >= total + PAUSE_TICKS) {
            if (round + 1 < rounds.size()) {
                round++;
                tick = 0;
                lastPosition = -1;
                battleTotals();
            } else {
                finish();
                results.run();
            }
        }
    }

    /** Ease-out: fast at first, slower at the end. */
    private static int position(int tick, int reel) {
        double t = Math.min(1.0, (double) tick / (SPIN_TICKS + STAGGER_TICKS * reel));
        return (int) Math.round(STOP * (1 - Math.pow(1 - t, 3)));
    }

    private void frame(int at) {
        List<Reel> reels = rounds.get(round);
        for (int r = 0; r < reels.size(); r++) {
            Reel reel = reels.get(r);
            int position = position(at, r);
            for (int column = 0; column < 9; column++) {
                set(reel.row() * 9 + column, reel.strip()[position + column]);
            }
        }
        // Pointer above and below the middle column, where there is room
        ItemStack pointer = icon(Material.LIME_STAINED_GLASS_PANE, "Your card", NamedTextColor.GREEN, List.of());
        if (reels.size() == 1) {
            set((reels.getFirst().row() - 1) * 9 + 4, pointer);
            set((reels.getFirst().row() + 1) * 9 + 4, pointer);
        } else if (rounds.size() > 1) {
            set(22, icon(Material.LIME_STAINED_GLASS_PANE, "Round " + (round + 1) + " / " + rounds.size(),
                    NamedTextColor.GREEN, lore(null, null, "skip")));
        }
    }

    private void landed(Player player) {
        Rarity best = Rarity.COMMON;
        for (Reel reel : rounds.get(round)) {
            if (reel.result().def().rarity().atLeast(best)) {
                best = reel.result().def().rarity();
            }
        }
        Sound sound = best.atLeast(Rarity.LEGENDARY) ? Sound.UI_TOAST_CHALLENGE_COMPLETE
                : best.atLeast(Rarity.RARE) ? Sound.ENTITY_PLAYER_LEVELUP : Sound.ENTITY_ITEM_PICKUP;
        player.playSound(player.getLocation(), sound, 1f, 1.2f);
    }

    /** Runs the after-spin work exactly once. */
    private void finish() {
        if (done) {
            return;
        }
        done = true;
        if (task != null) {
            task.cancel();
        }
        onDone.run();
    }

    // ---- Result screens ----

    private void clear() {
        ItemStack filler = icon(Material.BLACK_STAINED_GLASS_PANE, " ", NamedTextColor.BLACK, List.of());
        ItemMeta meta = filler.getItemMeta();
        meta.setHideTooltip(true);
        filler.setItemMeta(meta);
        for (int i = 0; i < SIZE; i++) {
            set(i, filler);
        }
    }

    private void boxResults(int count, List<Revealed> cards, boolean toStorage) {
        clear();
        int first = cards.size() <= 5 ? 22 - (cards.size() - 1) / 2 : 20;
        for (int i = 0; i < cards.size() && i < 10; i++) {
            int slot = cards.size() <= 5 ? first + i : first + (i / 5) * 9 + i % 5;
            set(slot, card(cards.get(i)));
        }
        set(4, icon(Material.GOLD_INGOT, "Value: " + Msg.coins(total(cards)), NamedTextColor.GOLD, lore(null,
                List.of(toStorage ? "Saved in your /storage" : "Sent to your inventory"), null)));
        if (!box.free() && plugin.boxes().available(box)) {
            set(48, icon(Material.LIME_DYE, "Open " + count + " again", NamedTextColor.GREEN, lore(null, List.of(
                    box.key() ? "Costs " + count + " key(s)" : "Costs " + Msg.coins(box.price() * count) + " coins"),
                    "open again")));
        }
        set(50, icon(Material.CHEST, "Storage", NamedTextColor.AQUA, lore(null, null, "open your storage")));
        backButton();
        openCount = count;
    }

    private void battleHeaders(List<Revealed> mine, List<Revealed> theirs, String opponent, int shownRounds) {
        set(4, icon(Material.PLAYER_HEAD, "You: " + Msg.coins(total(mine.subList(0, shownRounds))),
                NamedTextColor.GREEN, List.of()));
        set(40, icon(Material.SKELETON_SKULL, opponent + ": " + Msg.coins(total(theirs.subList(0, shownRounds))),
                NamedTextColor.RED, List.of()));
        this.battleMine = mine;
        this.battleTheirs = theirs;
        this.opponentName = opponent;
    }

    /** Updates the running totals with the rounds that have landed. */
    private void battleTotals() {
        if (battleMine != null) {
            battleHeaders(battleMine, battleTheirs, opponentName, round);
        }
    }

    private void battleResults(List<Revealed> mine, List<Revealed> theirs, String opponent, int winner) {
        clear();
        for (int i = 0; i < mine.size(); i++) {
            set(11 + i, card(mine.get(i)));
            set(29 + i, card(theirs.get(i)));
        }
        set(9, icon(Material.PLAYER_HEAD, "You: " + Msg.coins(total(mine)), NamedTextColor.GREEN, List.of()));
        set(27, icon(Material.SKELETON_SKULL, opponent + ": " + Msg.coins(total(theirs)), NamedTextColor.RED,
                List.of()));
        set(4, icon(winner > 0 ? Material.GOLD_BLOCK : winner < 0 ? Material.COAL_BLOCK : Material.IRON_BLOCK,
                winner > 0 ? "YOU WIN!" : winner < 0 ? "YOU LOSE" : "DRAW",
                winner > 0 ? NamedTextColor.GOLD : winner < 0 ? NamedTextColor.RED : NamedTextColor.GRAY,
                lore(null, List.of(winner > 0 ? "All cards are in your /storage"
                        : winner < 0 ? "The cards went to " + opponent : "Everyone keeps their own cards"), null)));
        set(48, icon(Material.IRON_SWORD, "Battles", NamedTextColor.GREEN, lore(null, null, "battle again")));
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (!done) { // still spinning: skip
            finish();
            results.run();
            return;
        }
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == 48 && battleMine != null) {
            plugin.menus().battles(player);
        } else if (slot == 48 && !box.free()) {
            plugin.boxService().open(player, box, openCount);
        } else if (slot == 50 && battleMine == null) {
            plugin.menus().storage(player, 0);
        }
    }

    // ---- Items ----

    private long total(List<Revealed> cards) {
        return cards.stream().mapToLong(c -> ItemFactory.cardValue(c.def(), c.condition(),
                c.record() != null && c.record().foil(), plugin.settings().foilMultiplier())).sum();
    }

    private Reel reel(int row, Revealed result) {
        ItemStack[] strip = new ItemStack[STOP + 9];
        var random = ThreadLocalRandom.current();
        for (int i = 0; i < strip.length; i++) {
            Pull pull = BoxService.roll(box, 0, plugin.cards(), plugin.settings(), random);
            strip[i] = model(plugin.items().displayCard(pull.def(), List.of()), pull.def(), "clean");
        }
        strip[STOP + 4] = card(result);
        return new Reel(row, strip, result);
    }

    private ItemStack card(Revealed card) {
        boolean foil = card.record() != null && card.record().foil();
        List<Component> lore = new java.util.ArrayList<>(List.of(
                Msg.plain("Condition: " + card.condition().name(), card.condition().color()),
                Msg.plain("Value: " + Msg.coins(ItemFactory.cardValue(card.def(), card.condition(), foil,
                        plugin.settings().foilMultiplier())), NamedTextColor.YELLOW)));
        if (foil) {
            lore.add(Msg.plain("⭐ FOIL", NamedTextColor.AQUA));
        }
        ItemStack item = model(plugin.items().displayCard(card.def(), lore), card.def(), card.condition().texture());
        if (foil) {
            ItemMeta meta = item.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack model(ItemStack item, CardDefinition def, String texture) {
        if (plugin.settings().itemModels()) {
            ItemMeta meta = item.getItemMeta();
            meta.setItemModel(new NamespacedKey(ItemFactory.MODEL_NAMESPACE, "card/" + def.id() + "/" + texture));
            item.setItemMeta(meta);
        }
        return item;
    }
}

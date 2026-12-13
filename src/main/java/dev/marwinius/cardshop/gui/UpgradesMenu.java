package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shop upgrades and prestige. */
public final class UpgradesMenu extends Menu {

    private static final int[] SLOTS = {20, 21, 22, 23, 24};
    private static final int PRESTIGE_SLOT = 31;
    private static final int ISLAND_SLOT = 29;

    private final Map<Integer, Boxes.Upgrade> shown = new HashMap<>();

    public UpgradesMenu(CardShopPlugin plugin, Menus.Profile profile) {
        super(plugin, "Upgrades");
        Boxes boxes = plugin.boxes();
        set(4, icon(Material.EMERALD, "Coins: " + Msg.coins(profile.coins()), NamedTextColor.GREEN, List.of()));
        List<Boxes.Upgrade> upgrades = new ArrayList<>(boxes.upgrades().values());
        for (int i = 0; i < upgrades.size() && i < SLOTS.length; i++) {
            Boxes.Upgrade upgrade = upgrades.get(i);
            int level = (int) profile.stat("up_" + upgrade.id());
            boolean maxed = level >= upgrade.max();
            set(SLOTS[i], icon(upgrade.icon(), upgrade.name(), maxed ? NamedTextColor.GREEN : NamedTextColor.GOLD,
                    lore(List.of(describe(upgrade)), List.of("Level: " + level + " / " + upgrade.max(),
                            maxed ? "Maxed" : "Next: " + Msg.coins(upgrade.costOf(level + 1)) + " coins"),
                            maxed ? null : "buy (shift-click)")));
            shown.put(SLOTS[i], upgrade);
        }
        int prestige = (int) profile.stat("prestige");
        int playerLevel = plugin.settings().gameplay().level(profile.xp());
        boolean max = prestige >= boxes.prestigeMax();
        set(PRESTIGE_SLOT, icon(Material.NETHER_STAR, "Prestige " + prestige, NamedTextColor.LIGHT_PURPLE, lore(
                List.of("Go back to level 1 and", "keep your coins and cards."),
                max ? List.of("Highest prestige reached") : List.of(
                        "Needs level " + boxes.prestigeLevel() + " (you: " + playerLevel + ")",
                        "+" + Math.round(boxes.prestigeLuck() * 100) + "% luck, +" + boxes.prestigeKeys() + " keys"),
                max || playerLevel < boxes.prestigeLevel() ? null : "prestige (shift-click)")));
        int island = (int) Math.max(1, profile.stat("island_level"));
        var islands = plugin.islands();
        if (island >= dev.marwinius.cardshop.service.ShopBuilder.MAX_LEVEL) {
            set(ISLAND_SLOT, icon(Material.GRASS_BLOCK, "Island level " + island, NamedTextColor.GREEN,
                    lore(List.of("Your island is as big as it gets."), null, null)));
        } else {
            int to = island + 1;
            set(ISLAND_SLOT, icon(Material.GRASS_BLOCK, "Expand Island (level " + to + ")", NamedTextColor.GOLD, lore(
                    List.of("A bigger island and shop:", "one more card display (+4 spots),",
                            to == 2 ? "a pond, benches and more trees." : "a waterfall, fountain and garden."),
                    List.of("Cost: " + Msg.coins(islands.expandCost(to)) + " coins",
                            "Needs level " + islands.expandLevel(to) + " (you: " + playerLevel + ")"),
                    "expand (shift-click)")));
        }
        backButton();
    }

    private static String describe(Boxes.Upgrade upgrade) {
        long percent = Math.round(upgrade.amount() * 100);
        return switch (upgrade.id()) {
            case Boxes.LUCK -> "+" + percent + "% box luck per level";
            case Boxes.SHELVES -> "+1 shop shelf per level";
            case Boxes.SPEED -> "Customers come " + percent + "% faster";
            case Boxes.PRICE -> "Customers pay " + percent + "% more";
            case Boxes.TIMER -> "Free box " + Math.round(upgrade.amount()) + " min sooner";
            default -> upgrade.name();
        };
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == ISLAND_SLOT && click.isShiftClick()) {
            plugin.islands().expand(player);
        } else if (slot == PRESTIGE_SLOT && click.isShiftClick()) {
            plugin.upgrades().prestige(player);
        } else if (shown.containsKey(slot) && click.isShiftClick()) {
            plugin.upgrades().buy(player, shown.get(slot));
        }
    }
}

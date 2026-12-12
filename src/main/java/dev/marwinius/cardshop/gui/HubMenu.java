package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** /cardshop - the main menu with everything in it. */
public final class HubMenu extends Menu {

    public HubMenu(CardShopPlugin plugin, Menus.Profile profile) {
        super(plugin, "Card Shop");
        Gameplay game = plugin.settings().gameplay();
        int level = game.level(profile.xp());
        set(13, icon(Material.NAME_TAG, "Your Shop", NamedTextColor.GOLD, lore(null, List.of(
                "Level: " + level,
                "XP: " + Msg.coins(profile.xp()) + " / " + Msg.coins(game.xpFor(level + 1)),
                "Coins: " + Msg.coins(profile.coins()),
                "Shelves: " + game.shelves(level)), null)));
        set(20, icon(Material.BOOK, "Card Packs", NamedTextColor.AQUA,
                lore(List.of("Buy packs and open them."), null, "browse packs")));
        set(22, icon(Material.CHEST, "My Card Shop", NamedTextColor.GREEN, lore(
                List.of("Put cards on your shelves.", "Customers buy them over time."), null, "manage shelves")));
        set(24, icon(Material.WRITABLE_BOOK, "Daily Quests", NamedTextColor.LIGHT_PURPLE,
                lore(List.of("Three quests, new every day."), null, "view quests")));
        set(30, icon(Material.EMERALD, "Buylist", NamedTextColor.GREEN,
                lore(List.of("Sell instantly, for less."), null, "open the buylist")));
        set(31, icon(Material.SPYGLASS, "Grade a Card", NamedTextColor.YELLOW, lore(
                List.of("Hold a card, then click.", "Can raise or lower its value.", "Once per card."),
                List.of("Fee: " + Math.round(game.gradeFee() * 100) + "% of card value",
                        "Minimum: " + Msg.coins(game.minGradeFee())), "grade the held card")));
        set(32, icon(Material.BOOKSHELF, "Collection", NamedTextColor.GOLD,
                lore(List.of("Complete sets for big rewards."), null, "view your collection")));
        set(BACK_SLOT, icon(Material.BARRIER, "Close", NamedTextColor.RED, lore(null, null, "close")));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        switch (slot) {
            case 20 -> plugin.menus().packs(player);
            case 22 -> plugin.menus().shop(player, null);
            case 24 -> plugin.menus().quests(player);
            case 30 -> plugin.menus().buylist(player, null);
            case 31 -> {
                player.closeInventory();
                plugin.grading().gradeHand(player);
            }
            case 32 -> plugin.menus().collection(player, null);
            case BACK_SLOT -> player.closeInventory();
            default -> {
            }
        }
    }
}

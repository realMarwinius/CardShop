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
                "Shelves: " + Math.min(9, game.shelves(level) + (int) profile.stat("up_shelves")),
                "Prestige: " + profile.stat("prestige"),
                "Keys: " + profile.stat("keys"),
                "Shop rating: " + dev.marwinius.cardshop.service.ShopService.starText((int) profile.stat("rating"))),
                null)));
        set(20, icon(Material.CHEST, "Card Boxes", NamedTextColor.GOLD,
                lore(List.of("A free box every few minutes", "and paid boxes."), null, "open boxes")));
        set(22, icon(Material.IRON_SWORD, "Box Battles", NamedTextColor.RED,
                lore(List.of("Winner takes all cards.", "Against players or the bot."), null, "battle")));
        set(24, icon(Material.ANVIL, "Upgrader", NamedTextColor.LIGHT_PURPLE,
                lore(List.of("Bet a card for a better one."), null, "upgrade a card")));
        set(28, icon(Material.BOOK, "Card Packs", NamedTextColor.AQUA,
                lore(List.of("Buy packs and open them."), null, "browse packs")));
        set(29, icon(Material.ENDER_CHEST, "Storage", NamedTextColor.AQUA,
                lore(List.of("Your stored cards."), null, "open your storage")));
        set(30, icon(Material.OAK_SIGN, "My Card Shop", NamedTextColor.GREEN, lore(
                List.of("Put cards on your shelves.", "Customers buy them over time."), null, "manage shelves")));
        set(31, icon(Material.NETHER_STAR, "Upgrades", NamedTextColor.GOLD,
                lore(List.of("Luck, shelves, prestige."), null, "view upgrades")));
        set(32, icon(Material.WRITABLE_BOOK, "Daily Quests", NamedTextColor.LIGHT_PURPLE,
                lore(List.of("New every day. Some give keys."), null, "view quests")));
        set(33, icon(Material.BOOKSHELF, "Collection", NamedTextColor.GOLD,
                lore(List.of("Complete sets for big rewards."), null, "view your collection")));
        set(34, icon(Material.SPYGLASS, "Grade a Card", NamedTextColor.YELLOW, lore(
                List.of("Hold a card, then click.", "Can raise or lower its value.", "Once per card."),
                List.of("Fee: " + Math.round(game.gradeFee() * 100) + "% of card value",
                        "Minimum: " + Msg.coins(game.minGradeFee())), "grade the held card")));
        set(38, icon(Material.OAK_DOOR, "My Island", NamedTextColor.GREEN,
                lore(List.of("Go to your own card shop."), null, "go to your island")));
        set(42, icon(Material.SPYGLASS, "Visit Shops", NamedTextColor.AQUA,
                lore(List.of("Look around other", "players' shops."), null, "see all shops")));
        set(40, icon(Material.EMERALD, "Buylist", NamedTextColor.GREEN,
                lore(List.of("Sell instantly, for less."), null, "open the buylist")));
        set(BACK_SLOT, icon(Material.BARRIER, "Close", NamedTextColor.RED, lore(null, null, "close")));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        switch (slot) {
            case 20 -> plugin.menus().boxes(player);
            case 22 -> plugin.menus().battles(player);
            case 24 -> plugin.menus().upgrader(player, 0);
            case 28 -> plugin.menus().packs(player);
            case 29 -> plugin.menus().storage(player, 0);
            case 30 -> plugin.menus().shop(player, null);
            case 31 -> plugin.menus().upgrades(player);
            case 32 -> plugin.menus().quests(player);
            case 33 -> plugin.menus().collection(player, null);
            case 34 -> {
                player.closeInventory();
                plugin.grading().gradeHand(player);
            }
            case 40 -> plugin.menus().buylist(player, null);
            case 38 -> {
                player.closeInventory();
                plugin.islands().home(player);
            }
            case 42 -> plugin.menus().islands(player);
            case BACK_SLOT -> player.closeInventory();
            default -> {
            }
        }
    }
}

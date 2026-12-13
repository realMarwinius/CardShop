package dev.marwinius.cardshop.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.function.Consumer;

/** /cardshop - lists all commands. */
public final class CardShopCommand implements TabExecutor {

    private final Consumer<Player> menu;

    public CardShopCommand(Consumer<Player> menu) {
        this.menu = menu;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player && args.length == 0) {
            menu.accept(player);
            return true;
        }
        sender.sendMessage(Component.text("CardShop - test version", NamedTextColor.GOLD));
        line(sender, "/cardshop", "main menu");
        line(sender, "/island", "go to your own card shop island");
        line(sender, "/visit [player]", "look around other players' shops");
        line(sender, "/boxes", "free and paid card boxes");
        line(sender, "/battle", "box battles against players or the bot");
        line(sender, "/upgrader", "bet a card for a better one");
        line(sender, "/storage", "your stored cards");
        line(sender, "/upgrades", "shop upgrades and prestige");
        line(sender, "/shop", "your card shop");
        line(sender, "/shop help", "build a shop in the world for villager customers");
        line(sender, "/grade", "grade the card in your hand");
        line(sender, "/quests", "daily quests");
        line(sender, "/coins", "your coin balance");
        line(sender, "/pack buy [amount]", "buy packs");
        line(sender, "/pack odds", "see the pack odds");
        line(sender, "right-click a pack", "open it");
        line(sender, "/buylist", "price list, click a card to sell it");
        line(sender, "/sell hand|all", "sell cards to the buylist");
        line(sender, "/collection", "cards you have collected");
        if (sender.hasPermission("cardshop.admin")) {
            line(sender, "/cardadmin", "admin and test commands");
        }
        return true;
    }

    private static void line(CommandSender sender, String cmd, String what) {
        sender.sendMessage(Component.text("  " + cmd, NamedTextColor.YELLOW)
                .append(Component.text(" - " + what, NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

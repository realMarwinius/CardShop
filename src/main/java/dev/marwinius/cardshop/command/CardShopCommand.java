package dev.marwinius.cardshop.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.List;

/** /cardshop - lists all commands. */
public final class CardShopCommand implements TabExecutor {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage(Component.text("CardShop - test version", NamedTextColor.GOLD));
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

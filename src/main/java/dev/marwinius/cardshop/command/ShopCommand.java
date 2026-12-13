package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /shop opens the menu; the rest sets up the shop in the world. */
public final class ShopCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public ShopCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can use this.");
            return true;
        }
        if (args.length == 0) {
            plugin.menus().shop(player, null);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String what = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        var customers = plugin.customers();
        switch (sub) {
            case "set" -> {
                if (List.of("door", "counter", "display").contains(what)) {
                    customers.set(player, what);
                } else {
                    Msg.error(player, "Usage: /shop set <door|counter|display>");
                }
            }
            case "path" -> {
                if (what.equals("add")) {
                    customers.set(player, "path");
                } else if (what.equals("clear")) {
                    customers.clearPath(player);
                } else {
                    Msg.error(player, "Usage: /shop path <add|clear>");
                }
            }
            case "shelf" -> {
                if (what.equals("add")) {
                    customers.set(player, "shelf");
                } else if (what.equals("clear")) {
                    customers.clearShelves(player);
                } else {
                    Msg.error(player, "Usage: /shop shelf <add|clear>");
                }
            }
            case "remove" -> customers.remove(player);
            case "test" -> customers.test(player);
            case "info" -> info(player);
            default -> help(player);
        }
        return true;
    }

    private void info(Player player) {
        Msg.info(player, "Your shop in the world:");
        for (String line : plugin.customers().status(player.getUniqueId())) {
            player.sendMessage(Component.text("  " + line, NamedTextColor.GRAY));
        }
    }

    public static void help(Player player) {
        Msg.info(player, "Build a shop and let villager customers buy your shelf cards:");
        line(player, "/shop set counter", "stand where customers buy, facing your counter");
        line(player, "/shop set door", "where customers come in (a bit outside your shop)");
        line(player, "/shop path add", "optional corners between door and counter, in order");
        line(player, "/shop shelf add", "look at the top of a block: a card rack for 4 cards goes on it (up to 3)");
        line(player, "/shop set display", "or: look at a block to put all 3 racks there side by side");
        line(player, "/shop test", "send a customer who only looks around");
        line(player, "/shop info", "what is set up");
        line(player, "/shop remove", "remove it");
        player.sendMessage(Component.text("  Right-click a card rack to fill it (face-down cards are free spots). "
                + "Customers walk in a straight line between points, so add a path point at every corner.",
                NamedTextColor.DARK_GRAY));
    }

    private static void line(Player player, String cmd, String what) {
        player.sendMessage(Component.text("  " + cmd, NamedTextColor.YELLOW)
                .append(Component.text(" - " + what, NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Completion.matching(args[0], List.of("set", "shelf", "path", "test", "info", "remove", "help"));
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
            return Completion.matching(args[1], List.of("counter", "door", "display"));
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("path") || args[0].equalsIgnoreCase("shelf"))) {
            return Completion.matching(args[1], List.of("add", "clear"));
        }
        return List.of();
    }
}

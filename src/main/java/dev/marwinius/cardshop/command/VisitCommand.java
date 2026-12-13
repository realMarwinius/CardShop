package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /visit opens the list of shops, /visit <name> goes to that player's island. */
public final class VisitCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public VisitCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can visit shops.");
            return true;
        }
        if (args.length == 0) {
            plugin.menus().islands(player);
        } else {
            plugin.islands().visit(player, args[0]);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 ? Completion.players(plugin, args[0]) : List.of();
    }
}

package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.gui.BuylistMenu;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /buylist - opens the price list. */
public final class BuylistCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public BuylistCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can use the buylist.");
            return true;
        }
        player.openInventory(new BuylistMenu(plugin).getInventory());
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

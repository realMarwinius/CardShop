package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /claim - get cards and packs that are waiting for you (e.g. your inventory was full). */
public final class ClaimCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public ClaimCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can claim items.");
            return true;
        }
        plugin.delivery().claim(player, false);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

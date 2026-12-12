package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** /coins [player] */
public final class CoinsCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public CoinsCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player target;
        if (args.length >= 1) {
            if (!sender.hasPermission("cardshop.coins.others")) {
                Msg.error(sender, "You can only see your own coins.");
                return true;
            }
            target = plugin.getServer().getPlayerExact(args[0]);
            if (target == null) {
                Msg.error(sender, "Player not online: " + args[0]);
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            Msg.error(sender, "Usage: /coins <player>");
            return true;
        }
        UUID id = target.getUniqueId();
        String name = target.getName();
        boolean self = sender == target;
        plugin.economy().balance(id).whenComplete((coins, error) -> plugin.sync(() -> {
            if (error != null || coins == null || coins < 0) {
                Msg.error(sender, "Could not load the balance.");
                return;
            }
            Msg.info(sender, (self ? "You have " : name + " has ") + Msg.coins(coins) + " coins.");
        }));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender.hasPermission("cardshop.coins.others")) {
            return Completion.players(plugin, args[0]);
        }
        return List.of();
    }
}

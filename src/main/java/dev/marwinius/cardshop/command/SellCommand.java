package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /sell hand | /sell all */
public final class SellCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public SellCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players can sell cards.");
            return true;
        }
        String mode = args.length == 0 ? "hand" : args[0].toLowerCase(Locale.ROOT);
        switch (mode) {
            case "hand" -> plugin.buylist().sellHand(player);
            case "all" -> plugin.buylist().sellAll(player);
            default -> Msg.error(sender, "Usage: /sell <hand|all>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Completion.matching(args[0], List.of("hand", "all"));
        }
        return List.of();
    }
}

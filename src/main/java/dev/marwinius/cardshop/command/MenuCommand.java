package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.function.Consumer;

/** A command that only does one thing for a player: /shop, /grade, /quests, /buylist, /collection. */
public final class MenuCommand implements TabExecutor {

    private final Consumer<Player> action;

    public MenuCommand(Consumer<Player> action) {
        this.action = action;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) {
            action.accept(player);
        } else {
            Msg.error(sender, "Only players can use this.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

package dev.marwinius.cardshop.command;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.gui.CollectionMenu;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** /collection - every card you have ever pulled. */
public final class CollectionCommand implements TabExecutor {

    private final CardShopPlugin plugin;

    public CollectionCommand(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            Msg.error(sender, "Only players have a collection.");
            return true;
        }
        UUID id = player.getUniqueId();
        plugin.database().submit(c -> Storage.getCollection(c, id)).whenComplete((owned, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online == null) {
                return;
            }
            if (error != null) {
                Msg.error(online, "Could not load your collection.");
                return;
            }
            online.openInventory(new CollectionMenu(plugin, online.getName(), owned).getInventory());
        }));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}

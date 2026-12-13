package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.service.ShopService;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;
import java.util.UUID;

/** Every player's shop, best rated first. Click one to visit it (look only). */
public final class IslandsMenu extends Menu {

    private static final int HOME_SLOT = 4;
    private static final int FIRST = 9;
    private static final int PER_PAGE = 36;

    private final List<Storage.IslandRow> rows;

    public IslandsMenu(CardShopPlugin plugin, Player viewer, List<Storage.IslandRow> rows) {
        super(plugin, "Visit Card Shops");
        this.rows = rows;
        UUID me = viewer.getUniqueId();
        set(HOME_SLOT, icon(Material.OAK_DOOR, "My Island", NamedTextColor.GREEN, lore(
                List.of("Go to your own shop."), null, "go home")));
        for (int i = 0; i < rows.size() && i < PER_PAGE; i++) {
            Storage.IslandRow row = rows.get(i);
            boolean own = row.player().equals(me);
            set(FIRST + i, icon(Material.PLAYER_HEAD, (i + 1) + ". " + row.name() + (own ? " (you)" : ""),
                    own ? NamedTextColor.GREEN : NamedTextColor.GOLD, lore(null, List.of(
                            "Rating: " + ShopService.starText(row.rating()),
                            "Island level: " + row.level()),
                            own ? "go home" : "visit (look only)")));
        }
        if (rows.isEmpty()) {
            set(22, icon(Material.BARRIER, "No shops yet", NamedTextColor.GRAY, List.of()));
        }
        set(50, icon(Material.NAME_TAG, "Looking for someone?", NamedTextColor.AQUA, lore(
                List.of("Type /visit <name>"), null, null)));
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == HOME_SLOT) {
            player.closeInventory();
            plugin.islands().home(player);
        } else if (slot >= FIRST && slot < FIRST + PER_PAGE && slot - FIRST < rows.size()) {
            player.closeInventory();
            plugin.islands().visit(player, rows.get(slot - FIRST));
        }
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** A filled shelf the owner clicked in the world. */
public final class ListingMenu extends Menu {

    private static final int TAKE_SLOT = 29;
    private static final int CLOSE_SLOT = 33;

    private final Storage.Listing listing;

    public ListingMenu(CardShopPlugin plugin, Storage.Listing listing, int shelf) {
        super(plugin, "Shelf " + (shelf + 1));
        this.listing = listing;
        CardDefinition def = plugin.cards().get(listing.cardId());
        long minutes = Math.max(1, (listing.sellsAt() - System.currentTimeMillis()) / 60_000);
        if (def != null) {
            set(13, plugin.items().displayCard(def, List.of(
                    Msg.plain("Price: " + Msg.coins(listing.price()) + " coins", NamedTextColor.YELLOW),
                    Msg.plain("Customer in about " + minutes + " min", NamedTextColor.GRAY))));
        }
        set(TAKE_SLOT, icon(Material.HOPPER, "Take it back", NamedTextColor.GREEN,
                lore(null, List.of("Goes back to your storage"), "take it off the shelf")));
        set(CLOSE_SLOT, icon(Material.BARRIER, "Leave it", NamedTextColor.RED, lore(null, null, "close")));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == TAKE_SLOT) {
            plugin.shop().unlist(player, listing.card(), player::closeInventory);
        } else if (slot == CLOSE_SLOT || slot == BACK_SLOT) {
            player.closeInventory();
        }
    }
}

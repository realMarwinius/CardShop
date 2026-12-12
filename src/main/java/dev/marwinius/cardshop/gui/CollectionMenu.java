package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.Set;

/** Read-only view of every card a player has ever pulled. */
public final class CollectionMenu implements InventoryHolder {

    private final Inventory inventory;

    public CollectionMenu(CardShopPlugin plugin, String ownerName, Set<String> owned) {
        int total = plugin.cards().size();
        int have = 0;
        for (CardDefinition def : plugin.cards().all()) {
            if (owned.contains(def.id())) {
                have++;
            }
        }
        this.inventory = plugin.getServer().createInventory(this, 54,
                Component.text(ownerName + "'s collection (" + have + "/" + total + ")"));
        int slot = 0;
        for (CardDefinition def : plugin.cards().all()) {
            if (slot >= 54) {
                break;
            }
            if (owned.contains(def.id())) {
                inventory.setItem(slot++, plugin.items().displayCard(def,
                        List.of(Msg.plain("Collected", NamedTextColor.GREEN))));
            } else {
                ItemStack unknown = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
                ItemMeta meta = unknown.getItemMeta();
                meta.displayName(Msg.plain("#" + def.number() + " ???", NamedTextColor.DARK_GRAY));
                meta.lore(List.of(Msg.plain("Not collected yet", NamedTextColor.GRAY)));
                unknown.setItemMeta(meta);
                inventory.setItem(slot++, unknown);
            }
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}

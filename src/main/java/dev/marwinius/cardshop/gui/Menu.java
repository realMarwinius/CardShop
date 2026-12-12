package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * Base of every CardShop menu: always 6 rows, black filler, Back button in the same spot and
 * lore split into Description / Information / Click. Nothing can be taken out.
 */
public abstract class Menu implements InventoryHolder {

    public static final int SIZE = 54;
    public static final int BACK_SLOT = 49;

    protected final CardShopPlugin plugin;
    private final Inventory inventory;

    protected Menu(CardShopPlugin plugin, String title) {
        this.plugin = plugin;
        this.inventory = plugin.getServer().createInventory(this, SIZE, MiniMessage.miniMessage()
                .deserialize("<gradient:#7cf29a:#2fbf71><bold>" + title));
        ItemStack filler = icon(Material.BLACK_STAINED_GLASS_PANE, " ", NamedTextColor.BLACK, List.of());
        ItemMeta meta = filler.getItemMeta();
        meta.setHideTooltip(true);
        filler.setItemMeta(meta);
        for (int i = 0; i < SIZE; i++) {
            inventory.setItem(i, filler);
        }
    }

    /** A click on a slot of the menu. */
    public abstract void click(Player player, int slot, ClickType click);

    /** A click in the player's own inventory while the menu is open. */
    public void clickOwn(Player player, int slot, ItemStack item, ClickType click) {
    }

    protected void set(int slot, ItemStack item) {
        inventory.setItem(slot, item);
    }

    protected void backButton() {
        set(BACK_SLOT, icon(Material.ARROW, "Back", NamedTextColor.RED, lore(null, null, "go back")));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    protected static ItemStack icon(Material material, String name, NamedTextColor color, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Msg.plain(name, color).decoration(TextDecoration.BOLD, !name.isBlank()));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** The lore layout used everywhere. Each part may be null. */
    protected static List<Component> lore(List<String> description, List<String> information, String click) {
        List<Component> lines = new ArrayList<>();
        if (description != null) {
            lines.add(Component.empty());
            lines.add(Msg.plain("Description:", NamedTextColor.GREEN));
            description.forEach(line -> lines.add(Msg.plain(" " + line, NamedTextColor.GRAY)));
        }
        if (information != null) {
            lines.add(Component.empty());
            lines.add(Msg.plain("Information:", NamedTextColor.GREEN));
            information.forEach(line -> lines.add(Msg.plain(" " + line, NamedTextColor.WHITE)));
        }
        if (click != null) {
            lines.add(Component.empty());
            lines.add(Msg.plain("CLICK to " + click, NamedTextColor.YELLOW));
        }
        return lines;
    }

    protected static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}

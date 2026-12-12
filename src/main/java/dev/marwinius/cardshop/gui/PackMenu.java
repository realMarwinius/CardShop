package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.item.ItemFactory;
import dev.marwinius.cardshop.model.PackDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Buy packs. Locked packs show the level you need. */
public final class PackMenu extends Menu {

    private static final int[] SLOTS = {19, 21, 23, 25, 29, 31, 33};

    private final List<PackDefinition> packs;

    public PackMenu(CardShopPlugin plugin, Menus.Profile profile) {
        super(plugin, "Card Packs");
        this.packs = new ArrayList<>(plugin.settings().packs().values());
        packs.sort(Comparator.comparingLong(PackDefinition::price));
        int level = plugin.settings().gameplay().level(profile.xp());
        set(4, icon(Material.EMERALD, "Coins: " + Msg.coins(profile.coins()), NamedTextColor.GREEN, List.of()));
        for (int i = 0; i < packs.size() && i < SLOTS.length; i++) {
            PackDefinition pack = packs.get(i);
            boolean locked = level < pack.level();
            ItemStack item = icon(locked ? Material.BARRIER : Material.BOOK, pack.name(),
                    locked ? NamedTextColor.RED : NamedTextColor.GOLD, lore(null, List.of(
                                    "Price: " + Msg.coins(pack.price()) + " coins",
                                    "Cards: " + pack.size(),
                                    locked ? "Unlocks at level " + pack.level() : "Unlocked"),
                            locked ? null : "buy 1 (shift: 5)"));
            if (!locked && plugin.settings().itemModels()) {
                ItemMeta meta = item.getItemMeta();
                meta.setItemModel(new NamespacedKey(ItemFactory.MODEL_NAMESPACE, "pack/" + pack.id()));
                item.setItemMeta(meta);
            }
            set(SLOTS[i], item);
        }
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
            return;
        }
        if (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT) {
            return;
        }
        for (int i = 0; i < packs.size() && i < SLOTS.length; i++) {
            if (SLOTS[i] == slot) {
                player.closeInventory();
                plugin.packs().buy(player, packs.get(i), click.isShiftClick() ? 5 : 1);
                return;
            }
        }
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** A menu that shows one card set at a time, with a tab per set in the bottom row. */
public abstract class SetMenu extends Menu {

    private static final int[] TABS = {45, 46, 47, 48, 50};

    private final List<String> sets;
    protected final String set;

    protected SetMenu(CardShopPlugin plugin, String title, String wanted) {
        super(plugin, title);
        LinkedHashSet<String> all = new LinkedHashSet<>();
        for (CardDefinition def : plugin.cards().all()) {
            all.add(def.set());
        }
        this.sets = new ArrayList<>(all);
        this.set = sets.contains(wanted) ? wanted : sets.contains("overworld") ? "overworld" : sets.getFirst();
        for (int i = 0; i < sets.size() && i < TABS.length; i++) {
            boolean current = sets.get(i).equals(set);
            set(TABS[i], icon(current ? Material.FILLED_MAP : Material.MAP, capital(sets.get(i)) + " set",
                    current ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    lore(null, null, current ? null : "show this set")));
        }
        backButton();
    }

    /** Handles tabs and Back. Returns true if the click is done. */
    protected boolean navigate(Player player, int slot) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
            return true;
        }
        for (int i = 0; i < sets.size() && i < TABS.length; i++) {
            if (TABS[i] == slot) {
                open(player, sets.get(i));
                return true;
            }
        }
        return false;
    }

    protected abstract void open(Player player, String otherSet);

    @Override
    public void click(Player player, int slot, ClickType click) {
        navigate(player, slot);
    }
}

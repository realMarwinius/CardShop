package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A page of stored cards, most valuable first. */
public abstract class CardPageMenu extends Menu {

    private static final int PER_PAGE = 45;
    private static final int PREVIOUS = 45;
    private static final int NEXT = 53;

    private final List<CardRecord> cards = new ArrayList<>();
    protected final int page;

    protected CardPageMenu(CardShopPlugin plugin, String title, List<CardRecord> stored, int wanted, String action) {
        super(plugin, title);
        for (CardRecord record : stored) {
            if (plugin.cards().get(record.cardId()) != null
                    && plugin.settings().condition(record.conditionId()) != null) {
                cards.add(record);
            }
        }
        cards.sort(Comparator.comparingLong(this::value).reversed());
        this.page = Math.max(0, Math.min(wanted, (cards.size() - 1) / PER_PAGE));
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < cards.size(); i++) {
            set(i, item(cards.get(page * PER_PAGE + i), action));
        }
        if (page > 0) {
            set(PREVIOUS, icon(Material.SPECTRAL_ARROW, "Previous page", NamedTextColor.YELLOW, List.of()));
        }
        if ((page + 1) * PER_PAGE < cards.size()) {
            set(NEXT, icon(Material.SPECTRAL_ARROW, "Next page", NamedTextColor.YELLOW, List.of()));
        }
        backButton();
    }

    protected long value(CardRecord record) {
        CardDefinition def = plugin.cards().get(record.cardId());
        Condition condition = plugin.settings().condition(record.conditionId());
        return plugin.buylist().value(def, condition, record.grade(), record.foil(), plugin.settings());
    }

    protected ItemStack item(CardRecord record, String action) {
        CardDefinition def = plugin.cards().get(record.cardId());
        Condition condition = plugin.settings().condition(record.conditionId());
        ItemStack item = plugin.items().createCard(record, def, condition);
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        if (action != null) {
            lore.add(Msg.plain(action, NamedTextColor.YELLOW));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** The card shown in this slot, or null. */
    protected CardRecord at(int slot) {
        int index = page * PER_PAGE + slot;
        return slot >= 0 && slot < PER_PAGE && index < cards.size() ? cards.get(index) : null;
    }

    protected int count() {
        return cards.size();
    }

    /** Handles paging and Back. Returns true if the click is done. */
    protected boolean navigate(Player player, int slot) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == PREVIOUS && page > 0) {
            show(player, page - 1);
        } else if (slot == NEXT && (page + 1) * PER_PAGE < cards.size()) {
            show(player, page + 1);
        } else {
            return false;
        }
        return true;
    }

    protected abstract void show(Player player, int otherPage);
}

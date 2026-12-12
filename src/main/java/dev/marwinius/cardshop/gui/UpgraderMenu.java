package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Step 1 of the upgrader: pick a stored card. */
public final class UpgraderMenu extends CardPageMenu {

    private final List<CardRecord> stored;

    public UpgraderMenu(CardShopPlugin plugin, List<CardRecord> stored, int page) {
        super(plugin, "Upgrader - pick a card", stored, page, "CLICK to bet this card");
        this.stored = stored;
        if (count() == 0) {
            set(22, icon(Material.BARRIER, "Your storage is empty", NamedTextColor.RED,
                    lore(List.of("The upgrader uses cards", "from your storage."), null, null)));
        }
        set(47, icon(Material.BOOK, "How it works", NamedTextColor.AQUA, lore(
                List.of("Bet a card for a better one.", "Lose, and the card is gone."),
                List.of("House edge: " + Math.round(plugin.boxes().houseEdge() * 100) + "%"), null)));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (!navigate(player, slot) && at(slot) != null && click == ClickType.LEFT) {
            player.openInventory(new UpgradeChoiceMenu(plugin, at(slot), value(at(slot))).getInventory());
        }
    }

    @Override
    protected void show(Player player, int otherPage) {
        player.openInventory(new UpgraderMenu(plugin, stored, otherPage).getInventory());
    }
}

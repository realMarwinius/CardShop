package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.service.UpgradeService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Step 2 of the upgrader: pick what to try for. */
public final class UpgradeChoiceMenu extends Menu {

    private static final int[] SLOTS = {28, 30, 32, 34};

    private final CardRecord card;
    private final Map<Integer, UpgradeService.Offer> offers = new HashMap<>();

    public UpgradeChoiceMenu(CardShopPlugin plugin, CardRecord card, long value) {
        super(plugin, "Upgrader");
        this.card = card;
        CardDefinition def = plugin.cards().get(card.cardId());
        set(13, plugin.items().displayCard(def, List.of(
                Msg.plain("Your card, worth " + Msg.coins(value), NamedTextColor.YELLOW))));
        List<Double> multipliers = plugin.boxes().multipliers();
        for (int i = 0; i < multipliers.size() && i < SLOTS.length; i++) {
            String label = String.format(Locale.US, "%sx", multipliers.get(i)).replace(".0x", "x");
            UpgradeService.Offer offer = plugin.upgrades().offer(value, multipliers.get(i));
            if (offer == null) {
                set(SLOTS[i], icon(Material.BARRIER, label, NamedTextColor.RED,
                        lore(null, List.of("No card is that valuable"), null)));
                continue;
            }
            set(SLOTS[i], plugin.items().displayCard(offer.target(), List.of(
                    Msg.plain(label + " - worth " + Msg.coins(offer.value()), NamedTextColor.YELLOW),
                    Msg.plain("Chance: " + String.format(Locale.US, "%.1f", offer.chance() * 100) + "%",
                            NamedTextColor.GREEN),
                    Msg.plain("Lose and your card is gone", NamedTextColor.RED),
                    Msg.plain("SHIFT-CLICK to spin", NamedTextColor.YELLOW))));
            offers.put(SLOTS[i], offer);
        }
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().upgrader(player, 0);
        } else if (offers.containsKey(slot) && click.isShiftClick()) {
            UpgradeService.Offer offer = offers.remove(slot);
            offers.clear(); // one spin per card
            plugin.upgrades().gamble(player, card.uuid(), offer);
        }
    }
}

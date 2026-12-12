package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Set;

/** Every card you have ever pulled, one set per page. */
public final class CollectionMenu extends SetMenu {

    public CollectionMenu(CardShopPlugin plugin, Set<String> owned, String wanted) {
        super(plugin, "Collection", wanted);
        List<CardDefinition> cards = plugin.cards().inSet(set);
        int have = 0;
        int slot = 0;
        for (CardDefinition def : cards) {
            boolean got = owned.contains(def.id());
            have += got ? 1 : 0;
            if (slot >= 45) {
                continue;
            }
            set(slot++, got
                    ? plugin.items().displayCard(def, List.of(Msg.plain("Collected", NamedTextColor.GREEN)))
                    : icon(Material.GRAY_DYE, "#" + def.number() + " ???", NamedTextColor.DARK_GRAY,
                    lore(null, List.of("Not collected yet"), null)));
        }
        Long reward = plugin.settings().gameplay().setRewards().get(set);
        set(51, icon(Material.GOLD_INGOT, capital(set) + ": " + have + "/" + cards.size(), NamedTextColor.GOLD,
                lore(null, List.of(reward == null ? "No set reward"
                        : "Set reward: " + Msg.coins(reward) + " coins"), null)));
    }

    @Override
    protected void open(Player player, String otherSet) {
        plugin.menus().collection(player, otherSet);
    }
}

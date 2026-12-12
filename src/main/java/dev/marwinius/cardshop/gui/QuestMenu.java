package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.List;

/** Today's quests and how far you are. */
public final class QuestMenu extends Menu {

    private static final int[] SLOTS = {20, 22, 24, 30, 32};

    public QuestMenu(CardShopPlugin plugin, Menus.Profile profile) {
        super(plugin, "Daily Quests");
        List<Gameplay.Quest> quests = plugin.settings().gameplay().quests();
        for (int i = 0; i < quests.size() && i < SLOTS.length; i++) {
            Gameplay.Quest quest = quests.get(i);
            int count = profile.quests().getOrDefault(quest.id(), 0);
            boolean done = count >= quest.goal();
            set(SLOTS[i], icon(done ? Material.LIME_DYE : Material.PAPER, quest.name(),
                    done ? NamedTextColor.GREEN : NamedTextColor.WHITE, lore(null, List.of(
                            "Progress: " + Math.min(count, quest.goal()) + " / " + quest.goal(),
                            "Reward: " + Msg.coins(quest.coins()) + " coins, " + quest.xp() + " XP",
                            done ? "Done! Come back tomorrow." : "Paid automatically."), null)));
        }
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        }
    }
}

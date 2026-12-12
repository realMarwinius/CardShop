package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.service.BoxService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** All boxes on sale. */
public final class BoxesMenu extends Menu {

    private static final int[] SLOTS = {20, 21, 22, 23, 24, 29, 30, 31, 32, 33};
    private static final int AMOUNT_SLOT = 47;
    private static final int TARGET_SLOT = 51;
    private static final int[] AMOUNTS = {1, 3, 5, 10};

    private final Map<Integer, Boxes.Box> shown = new HashMap<>();
    private final int amount;

    public BoxesMenu(CardShopPlugin plugin, Menus.Profile profile, int amount) {
        super(plugin, "Card Boxes");
        this.amount = amount;
        Boxes boxes = plugin.boxes();
        int level = plugin.settings().gameplay().level(profile.xp());
        double luck = boxes.luck((int) profile.stat("prestige"), (int) profile.stat("up_" + Boxes.LUCK));
        long wait = profile.stat("free_next") - System.currentTimeMillis();

        set(4, icon(Material.EMERALD, "Coins: " + Msg.coins(profile.coins()), NamedTextColor.GREEN, lore(null,
                List.of("Keys: " + profile.stat("keys"), "Luck: +" + Math.round(luck * 100) + "%"), null)));

        List<Boxes.Box> list = new ArrayList<>(boxes.boxes().values().stream()
                .filter(boxes::available).toList());
        for (int i = 0; i < list.size() && i < SLOTS.length; i++) {
            Boxes.Box box = list.get(i);
            boolean locked = level < box.level();
            List<String> info = new ArrayList<>();
            info.add(box.free() ? "Free" : box.key() ? "Costs 1 key"
                    : "Price: " + Msg.coins(box.price()) + " coins");
            info.add("Cards: " + box.cards());
            if (box.equals(boxes.weekly())) {
                info.add("This week only!");
            }
            var weights = BoxService.weights(box, luck);
            long total = weights.values().stream().mapToLong(Integer::longValue).sum();
            weights.forEach((rarity, weight) -> info.add(rarity.displayName() + ": "
                    + String.format(Locale.US, "%.1f", weight * 100.0 / total) + "%"));
            int secret = plugin.settings().gameplay().secretOneIn();
            if (!box.free() && secret > 0) {
                info.add("Secret card: 1 in " + Msg.coins(secret));
            }
            String action = "open " + (box.free() ? "" : amount);
            if (locked) {
                info.add("Unlocks at level " + box.level());
                action = null;
            } else if (box.free() && wait > 0) {
                info.add("Ready in " + BoxService.duration(wait));
                action = null;
            }
            set(SLOTS[i], icon(locked ? Material.BARRIER : box.icon(), box.name(),
                    locked ? NamedTextColor.RED : box.free() ? NamedTextColor.GREEN : NamedTextColor.GOLD,
                    lore(null, info, action)));
            shown.put(SLOTS[i], box);
        }

        set(AMOUNT_SLOT, icon(Material.HOPPER, "Open at once: " + amount, NamedTextColor.YELLOW,
                lore(List.of("For paid and key boxes."), null, "change")));
        boolean toInventory = profile.stat("to_inv") == 1;
        set(TARGET_SLOT, icon(toInventory ? Material.PLAYER_HEAD : Material.CHEST,
                "Cards go to: " + (toInventory ? "Inventory" : "Storage"), NamedTextColor.AQUA,
                lore(null, null, "switch")));
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == AMOUNT_SLOT) {
            int next = AMOUNTS[0];
            for (int i = 0; i < AMOUNTS.length - 1; i++) {
                if (AMOUNTS[i] == amount) {
                    next = AMOUNTS[i + 1];
                }
            }
            plugin.menus().boxes(player, next);
        } else if (slot == TARGET_SLOT) {
            plugin.cardStorage().toggle(player, () -> plugin.menus().boxes(player, amount));
        } else if (shown.containsKey(slot)) {
            plugin.boxService().open(player, shown.get(slot), amount);
        }
    }
}

package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.model.CardRecord;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Fill one shelf: click a stored card, or a card in your own inventory. */
public final class ShelfMenu extends CardPageMenu {

    private static final int TIER_SLOT = 47;
    private static final int HELP_SLOT = 51;

    private final List<CardRecord> stored;
    private final int shelf;
    private final Gameplay.Tier tier;
    private final boolean fromWorld;

    public ShelfMenu(CardShopPlugin plugin, List<CardRecord> stored, int shelf, String tierId, boolean fromWorld,
                     int page) {
        super(plugin, "Shelf " + (shelf + 1) + " - pick a card", stored, page, "CLICK to put it on the shelf");
        this.stored = stored;
        this.shelf = shelf;
        this.fromWorld = fromWorld;
        Gameplay game = plugin.settings().gameplay();
        Gameplay.Tier chosen = game.tiers().get(tierId);
        this.tier = chosen != null ? chosen : game.tiers().values().iterator().next();
        if (count() == 0) {
            set(22, icon(Material.CHEST, "Your storage is empty", NamedTextColor.GRAY,
                    lore(List.of("Click a card in your", "inventory below instead."), null, null)));
        }
        List<String> prices = new ArrayList<>();
        for (Gameplay.Tier t : game.tiers().values()) {
            prices.add((t == tier ? "> " : "  ") + t.name() + ": " + Math.round(t.value() * 100) + "% value, ~"
                    + Math.max(1, t.seconds() / 60) + " min");
        }
        set(TIER_SLOT, icon(Material.OAK_SIGN, "Price: " + tier.name(), NamedTextColor.YELLOW,
                lore(List.of("Higher price = customers", "take longer."), prices, "change price")));
        set(HELP_SLOT, icon(Material.BOOK, "How it works", NamedTextColor.AQUA, lore(List.of(
                "Pick a card from your storage", "or click one in your inventory.",
                "Customers come and buy it,", "the coins go to you."), null, null)));
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            if (fromWorld) {
                player.closeInventory();
            } else {
                plugin.menus().shop(player, tier.id());
            }
            return;
        }
        if (navigate(player, slot)) {
            return;
        }
        if (slot == TIER_SLOT) {
            List<String> ids = new ArrayList<>(plugin.settings().gameplay().tiers().keySet());
            String next = ids.get((ids.indexOf(tier.id()) + 1) % ids.size());
            player.openInventory(new ShelfMenu(plugin, stored, shelf, next, fromWorld, page).getInventory());
        } else if (at(slot) != null && click == ClickType.LEFT) {
            plugin.shop().list(player.getUniqueId(), at(slot).uuid(), tier, shelf, null, () -> done(player));
        }
    }

    @Override
    public void clickOwn(Player player, int slot, ItemStack item, ClickType click) {
        if (!plugin.items().isCard(item) || click != ClickType.LEFT) {
            return;
        }
        ItemStack card = item.clone();
        card.setAmount(1);
        item.setAmount(item.getAmount() - 1);
        player.getInventory().setItem(slot, item.getAmount() <= 0 ? null : item);
        plugin.shop().list(player.getUniqueId(), plugin.items().cardUuid(card), tier, shelf, card,
                () -> done(player));
    }

    private void done(Player player) {
        Player online = plugin.getServer().getPlayer(player.getUniqueId());
        if (online == null || online.getOpenInventory().getTopInventory().getHolder(false) != this) {
            return;
        }
        if (fromWorld) {
            online.closeInventory();
        } else {
            plugin.menus().shop(online, tier.id());
        }
    }

    @Override
    protected void show(Player player, int otherPage) {
        player.openInventory(new ShelfMenu(plugin, stored, shelf, tier.id(), fromWorld, otherPage).getInventory());
    }
}

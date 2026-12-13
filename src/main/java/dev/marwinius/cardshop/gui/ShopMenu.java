package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.service.ShopService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Your shelves. Pick a price, then click a card in your own inventory to put it up for sale. */
public final class ShopMenu extends Menu {

    private static final int[] SHELVES = {19, 20, 21, 22, 23, 24, 25, 30, 32};
    private static final int TIER_SLOT = 40;
    private static final int REFRESH_SLOT = 4;
    private static final int WORLD_SLOT = 8;

    private final ShopService.View view;
    private final Gameplay.Tier tier;

    public ShopMenu(CardShopPlugin plugin, ShopService.View view, String tierId) {
        super(plugin, "My Card Shop");
        this.view = view;
        Gameplay game = plugin.settings().gameplay();
        Gameplay.Tier chosen = game.tiers().get(tierId);
        this.tier = chosen != null ? chosen : game.tiers().values().iterator().next();

        int open = Math.min(9, game.shelves(view.level()) + view.extraShelves());
        long now = System.currentTimeMillis();
        for (int i = 0; i < Math.max(open, game.maxShelves()) && i < SHELVES.length; i++) {
            if (i < view.listings().size()) {
                Storage.Listing listing = view.listings().get(i);
                CardDefinition def = plugin.cards().get(listing.cardId());
                long seconds = Math.max(0, (listing.sellsAt() - now) / 1000);
                set(SHELVES[i], icon(def == null ? Material.PAPER : def.icon(),
                        def == null ? listing.cardId() : def.name(), NamedTextColor.WHITE, lore(null, List.of(
                                "Price: " + Msg.coins(listing.price()) + " coins",
                                "Customer in about " + (seconds < 60 ? "1" : String.valueOf(seconds / 60)) + " min"),
                                "take it back")));
            } else if (i < open) {
                set(SHELVES[i], icon(Material.ITEM_FRAME, "Empty shelf", NamedTextColor.GRAY,
                        lore(List.of("Click a card in your inventory", "to put it up for sale."), null, null)));
            } else {
                int level = 1 + Math.max(1, i + 1 - game.baseShelves() - view.extraShelves())
                        * game.levelsPerShelf();
                set(SHELVES[i], icon(Material.BARRIER, "Locked shelf", NamedTextColor.RED,
                        lore(null, List.of("Unlocks at level " + level), null)));
            }
        }

        List<String> prices = new ArrayList<>();
        for (Gameplay.Tier t : game.tiers().values()) {
            prices.add((t == this.tier ? "> " : "  ") + t.name() + ": " + Math.round(t.value() * 100 * (1 + view.priceBonus()))
                    + "% value, ~" + Math.max(1, t.seconds() / 60) + " min");
        }
        set(TIER_SLOT, icon(Material.OAK_SIGN, "Price: " + this.tier.name(), NamedTextColor.YELLOW,
                lore(List.of("Used for the next card you list.", "Epic or better: shift-click."), prices,
                        "change price")));
        set(WORLD_SLOT, icon(Material.VILLAGER_SPAWN_EGG, "Your Shop in the World", NamedTextColor.GREEN, lore(
                List.of("Build a shop: villager customers", "walk in and buy your shelf cards."),
                plugin.customers().status(view.owner()),
                "see how to set it up")));
        set(REFRESH_SLOT, icon(Material.CLOCK, "Refresh", NamedTextColor.AQUA, lore(null, null, "refresh")));
        backButton();
    }

    @Override
    public void click(Player player, int slot, ClickType click) {
        if (slot == BACK_SLOT) {
            plugin.menus().hub(player);
        } else if (slot == WORLD_SLOT) {
            player.closeInventory();
            dev.marwinius.cardshop.command.ShopCommand.help(player);
        } else if (slot == REFRESH_SLOT) {
            plugin.menus().shop(player, tier.id());
        } else if (slot == TIER_SLOT) {
            List<String> ids = new ArrayList<>(plugin.settings().gameplay().tiers().keySet());
            plugin.menus().shop(player, ids.get((ids.indexOf(tier.id()) + 1) % ids.size()));
        } else if (click == ClickType.LEFT) {
            for (int i = 0; i < view.listings().size() && i < SHELVES.length; i++) {
                if (SHELVES[i] == slot) {
                    plugin.shop().unlist(player, view.listings().get(i).card(), () -> reopen(player));
                    return;
                }
            }
        }
    }

    @Override
    public void clickOwn(Player player, int slot, ItemStack item, ClickType click) {
        if (!plugin.items().isCard(item) || (click != ClickType.LEFT && click != ClickType.SHIFT_LEFT)) {
            return;
        }
        if (click == ClickType.LEFT && plugin.buylist().needsShiftClick(item)) {
            Msg.error(player, "This card is Epic or better. Shift-click to list it.");
            return;
        }
        ItemStack card = item.clone();
        card.setAmount(1);
        item.setAmount(item.getAmount() - 1);
        player.getInventory().setItem(slot, item.getAmount() <= 0 ? null : item);
        plugin.shop().list(player, card, tier, () -> reopen(player));
    }

    /** Shows the new shelves, but only if the player is still looking at the shop. */
    private void reopen(Player player) {
        Player online = plugin.getServer().getPlayer(player.getUniqueId());
        if (online != null && online.getOpenInventory().getTopInventory().getHolder(false) instanceof ShopMenu) {
            plugin.menus().shop(online, tier.id());
        }
    }
}

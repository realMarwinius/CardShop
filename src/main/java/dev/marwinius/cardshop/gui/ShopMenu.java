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

    /** Three 2x2 blocks, one per rack. */
    private static final int[] SHELVES = {10, 11, 19, 20, 13, 14, 22, 23, 16, 17, 25, 26};
    private static final int TIER_SLOT = 40;
    private static final int REFRESH_SLOT = 4;
    private static final int WORLD_SLOT = 8;

    private final ShopService.View view;
    private final Gameplay.Tier tier;
    private final Storage.Listing[] slots;
    private final int open;

    public ShopMenu(CardShopPlugin plugin, ShopService.View view, String tierId) {
        super(plugin, "My Card Shop");
        this.view = view;
        Gameplay game = plugin.settings().gameplay();
        Gameplay.Tier chosen = game.tiers().get(tierId);
        this.tier = chosen != null ? chosen : game.tiers().values().iterator().next();

        int open = Math.min(ShopService.MAX_SHELVES, game.shelves(view.level()) + view.extraShelves());
        this.slots = ShopService.slots(view.listings());
        this.open = open;
        long now = System.currentTimeMillis();
        for (int i = 0; i < SHELVES.length; i++) {
            Storage.Listing listing = slots[i];
            if (listing != null) {
                CardDefinition def = plugin.cards().get(listing.cardId());
                long seconds = Math.max(0, (listing.sellsAt() - now) / 1000);
                set(SHELVES[i], icon(def == null ? Material.PAPER : def.icon(),
                        def == null ? listing.cardId() : def.name(), NamedTextColor.WHITE, lore(null, List.of(
                                "Rack " + (i / 4 + 1) + ", spot " + (i % 4 + 1),
                                "Price: " + Msg.coins(listing.price()) + " coins",
                                "Customer in about " + (seconds < 60 ? "1" : String.valueOf(seconds / 60)) + " min"),
                                "take it back")));
            } else if (i < open) {
                set(SHELVES[i], icon(Material.ITEM_FRAME, "Rack " + (i / 4 + 1) + ": empty spot", NamedTextColor.GRAY,
                        lore(List.of("Click to fill this rack", "from your storage."), null, "fill the rack")));
            } else {
                set(SHELVES[i], icon(Material.BARRIER, "Rack " + (i / 4 + 1) + ": locked spot", NamedTextColor.RED,
                        lore(null, List.of("Level up or buy Extra Shelf", "in /upgrades"), null)));
            }
        }

        List<String> prices = new ArrayList<>();
        for (Gameplay.Tier t : game.tiers().values()) {
            prices.add((t == this.tier ? "> " : "  ") + t.name() + ": " + Math.round(t.value() * 100 * (1 + view.priceBonus()))
                    + "% value, ~" + Math.max(1, t.seconds() / 60) + " min");
        }
        set(TIER_SLOT, icon(Material.OAK_SIGN, "Price: " + this.tier.name(), NamedTextColor.YELLOW,
                lore(List.of("Used for the next card you list.", "Epic or better: shift-click", "when listing from inventory."), prices,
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
            for (int i = 0; i < SHELVES.length; i++) {
                if (SHELVES[i] != slot) {
                    continue;
                }
                if (slots[i] != null) {
                    plugin.shop().unlist(player, slots[i].card(), () -> reopen(player));
                } else if (i < open) {
                    plugin.menus().rack(player, i / ShopService.PER_RACK, tier.id(), false, 0);
                }
                return;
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

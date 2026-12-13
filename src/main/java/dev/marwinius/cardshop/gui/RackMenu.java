package dev.marwinius.cardshop.gui;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.service.ShopService;
import dev.marwinius.cardshop.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One card rack (4 spots) and your stored cards in one screen. Click a stored card (or one in your inventory) and
 * it goes into the next free spot; click a card on the rack to take it back; or fill the whole rack at once.
 */
public final class RackMenu extends Menu {

    /** The rack's 4 spots. */
    private static final int[] SPOTS = {11, 12, 14, 15};
    private static final int INFO_SLOT = 4;
    private static final int TIER_SLOT = 22;
    private static final int FILL_SLOT = 47;
    private static final int HELP_SLOT = 51;
    private static final int PREVIOUS = 45;
    private static final int NEXT = 53;
    private static final int FIRST_CARD = 27;
    private static final int PER_PAGE = 18;

    /** Everything the menu needs, loaded in one go. */
    public record Data(List<CardRecord> stored, Storage.Listing[] slots, int open) {
    }

    private final Data data;
    private final int rack;
    private final Gameplay.Tier tier;
    private final boolean fromWorld;
    private final int page;
    private final List<CardRecord> cards = new ArrayList<>();

    public RackMenu(CardShopPlugin plugin, Data data, int rack, String name, String tierId, boolean fromWorld,
                    int wantedPage) {
        super(plugin, name);
        this.data = data;
        this.rack = rack;
        this.fromWorld = fromWorld;
        Gameplay game = plugin.settings().gameplay();
        Gameplay.Tier chosen = tierId == null ? null : game.tiers().get(tierId);
        this.tier = chosen != null ? chosen : game.tiers().values().iterator().next();
        for (CardRecord record : data.stored()) {
            if (plugin.cards().get(record.cardId()) != null && plugin.settings().condition(record.conditionId()) != null) {
                cards.add(record);
            }
        }
        cards.sort(Comparator.comparingLong(this::value).reversed());
        this.page = Math.max(0, Math.min(wantedPage, (cards.size() - 1) / PER_PAGE));

        int free = 0;
        for (int i = 0; i < SPOTS.length; i++) {
            int spot = spot(i);
            Storage.Listing listing = data.slots()[spot];
            if (listing != null) {
                CardDefinition def = plugin.cards().get(listing.cardId());

                set(SPOTS[i], def == null ? icon(Material.PAPER, listing.cardId(), NamedTextColor.WHITE, List.of())
                        : plugin.items().displayCard(def, List.of(
                        Msg.plain("Price: " + Msg.coins(listing.price()) + " coins", NamedTextColor.YELLOW),
                        Msg.plain("Customer in " + Msg.soon(listing.sellsAt() - System.currentTimeMillis()),
                                NamedTextColor.GRAY),
                        Component.empty(),
                        Msg.plain("CLICK to take it back", NamedTextColor.YELLOW))));
            } else if (spot < data.open()) {
                free++;
                set(SPOTS[i], icon(Material.ITEM_FRAME, "Empty spot", NamedTextColor.GRAY,
                        lore(List.of("Click a card below, or one", "in your inventory, to put it here."), null, null)));
            } else {
                set(SPOTS[i], icon(Material.BARRIER, "Locked spot", NamedTextColor.RED,
                        lore(null, List.of("Level up, buy Extra Shelf", "or expand your island"), null)));
            }
        }
        set(INFO_SLOT, icon(Material.OAK_SIGN, "Spots", NamedTextColor.GOLD, lore(null, List.of(
                "Free spots: " + free, "Cards in storage: " + cards.size()), null)));

        List<String> prices = new ArrayList<>();
        for (Gameplay.Tier t : game.tiers().values()) {
            prices.add((t == tier ? "> " : "  ") + t.name() + ": " + Math.round(t.value() * 100) + "% value, cheap cards ~"
                    + Math.round(plugin.shop().saleSeconds(t, 20)) + "s");
        }
        set(TIER_SLOT, icon(Material.NAME_TAG, "Price: " + tier.name(), NamedTextColor.YELLOW,
                lore(List.of("Higher price = customers", "take longer."), prices, "change price")));

        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < cards.size(); i++) {
            set(FIRST_CARD + i, card(cards.get(page * PER_PAGE + i)));
        }
        if (cards.isEmpty()) {
            set(31, icon(Material.CHEST, "Your storage is empty", NamedTextColor.GRAY,
                    lore(List.of("Open boxes or packs, or click", "a card in your inventory."), null, null)));
        }
        if (page > 0) {
            set(PREVIOUS, icon(Material.SPECTRAL_ARROW, "Previous page", NamedTextColor.YELLOW, List.of()));
        }
        if ((page + 1) * PER_PAGE < cards.size()) {
            set(NEXT, icon(Material.SPECTRAL_ARROW, "Next page", NamedTextColor.YELLOW, List.of()));
        }
        set(FILL_SLOT, icon(Material.HOPPER, "Fill the rack", NamedTextColor.GREEN, lore(
                List.of("Puts your cheapest stored", "cards into every free spot.", "Your best cards stay safe."),
                List.of("Free spots: " + free), free > 0 && !cards.isEmpty() ? "fill it" : null)));
        set(HELP_SLOT, icon(Material.BOOK, "How it works", NamedTextColor.AQUA, lore(List.of(
                "Cards on the rack are for sale.", "Customers come in, pick one up", "and pay you at the counter."),
                null, null)));
        backButton();
    }

    private int spot(int i) {
        return rack * ShopService.PER_RACK + i;
    }

    private long value(CardRecord record) {
        CardDefinition def = plugin.cards().get(record.cardId());
        Condition condition = plugin.settings().condition(record.conditionId());
        return plugin.buylist().value(def, condition, record.grade(), record.foil(), plugin.settings());
    }

    private ItemStack card(CardRecord record) {
        ItemStack item = plugin.items().createCard(record, plugin.cards().get(record.cardId()),
                plugin.settings().condition(record.conditionId()));
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        lore.add(Msg.plain("CLICK to put it on the rack", NamedTextColor.YELLOW));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    /** The first free, unlocked spot of this rack, or -1. */
    private List<Integer> freeSpots() {
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < SPOTS.length; i++) {
            int spot = spot(i);
            if (spot < data.open() && data.slots()[spot] == null) {
                free.add(spot);
            }
        }
        return free;
    }

    private void reopen(Player player, int newPage, String tierId) {
        Player online = plugin.getServer().getPlayer(player.getUniqueId());
        if (online != null && online.getOpenInventory().getTopInventory().getHolder(false) instanceof RackMenu) {
            plugin.menus().rack(online, rack, tierId, fromWorld, newPage);
        }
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
        if (slot == PREVIOUS && page > 0) {
            reopen(player, page - 1, tier.id());
            return;
        }
        if (slot == NEXT && (page + 1) * PER_PAGE < cards.size()) {
            reopen(player, page + 1, tier.id());
            return;
        }
        if (slot == TIER_SLOT) {
            List<String> ids = new ArrayList<>(plugin.settings().gameplay().tiers().keySet());
            reopen(player, page, ids.get((ids.indexOf(tier.id()) + 1) % ids.size()));
            return;
        }
        for (int i = 0; i < SPOTS.length; i++) {
            Storage.Listing listing = data.slots()[spot(i)];
            if (SPOTS[i] == slot && listing != null) {
                plugin.shop().unlist(player, listing.card(), () -> reopen(player, page, tier.id()));
                return;
            }
        }
        List<Integer> free = freeSpots();
        if (slot == FILL_SLOT) {
            List<CardRecord> cheapest = new ArrayList<>(cards);
            cheapest.sort(Comparator.comparingLong(this::value));
            List<java.util.UUID> pick = cheapest.stream().limit(free.size()).map(CardRecord::uuid).toList();
            if (!pick.isEmpty()) {
                plugin.shop().listMany(player, pick, free, tier, () -> reopen(player, 0, tier.id()));
            }
            return;
        }
        int index = slot - FIRST_CARD;
        if (slot >= FIRST_CARD && index < PER_PAGE && page * PER_PAGE + index < cards.size()) {
            if (free.isEmpty()) {
                Msg.error(player, "This rack is full. Take a card back first.");
                return;
            }
            plugin.shop().list(player.getUniqueId(), cards.get(page * PER_PAGE + index).uuid(), tier, free.getFirst(),
                    null, () -> reopen(player, page, tier.id()));
        }
    }

    @Override
    public void clickOwn(Player player, int slot, ItemStack item, ClickType click) {
        if (!plugin.items().isCard(item) || click != ClickType.LEFT) {
            return;
        }
        List<Integer> free = freeSpots();
        if (free.isEmpty()) {
            Msg.error(player, "This rack is full. Take a card back first.");
            return;
        }
        ItemStack card = item.clone();
        card.setAmount(1);
        item.setAmount(item.getAmount() - 1);
        player.getInventory().setItem(slot, item.getAmount() <= 0 ? null : item);
        plugin.shop().list(player.getUniqueId(), plugin.items().cardUuid(card), tier, free.getFirst(), card,
                () -> reopen(player, page, tier.id()));
    }
}

package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.model.Rarity;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The buylist: the shop always buys any real card back at a fixed share of its value.
 * Price = base value x condition multiplier x buylist-rate.
 */
public final class BuylistService {

    private final CardShopPlugin plugin;

    public BuylistService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    public static long price(CardDefinition def, Condition condition, double rate) {
        return Math.max(1, Math.round(def.baseValue() * condition.multiplier() * rate));
    }

    public long price(CardDefinition def, Condition condition) {
        return price(def, condition, plugin.settings().buylistRate());
    }

    /** Card value including grade and foil. */
    public long value(CardDefinition def, Condition condition, int grade, boolean foil, Settings settings) {
        return Math.max(1, Math.round(value(def, condition, grade, settings) * settings.finish(foil)));
    }

    /** What the buylist pays for a card with this grade and finish. */
    public static long price(CardDefinition def, Condition condition, int grade, boolean foil, Settings settings) {
        return Math.max(1, Math.round(price(def, condition, grade, settings) * settings.finish(foil)));
    }

    /** Card value including its grade (0 = ungraded). */
    public long value(CardDefinition def, Condition condition, int grade, Settings settings) {
        return Math.max(1, Math.round(def.baseValue() * condition.multiplier()
                * settings.gameplay().gradeMultiplier(grade)));
    }

    /** What the buylist pays for a card with this grade. */
    public static long price(CardDefinition def, Condition condition, int grade, Settings settings) {
        return Math.max(1, Math.round(def.baseValue() * condition.multiplier()
                * settings.gameplay().gradeMultiplier(grade) * settings.buylistRate()));
    }

    /** True for Epic-or-better cards, which need a shift-click in the buylist menu. */
    public boolean needsShiftClick(ItemStack item) {
        CardDefinition def = plugin.cards().get(plugin.items().cardId(item));
        return def != null && def.rarity().atLeast(Rarity.EPIC);
    }

    /** Sells the card in the player's main hand. */
    public void sellHand(Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        if (!plugin.items().isCard(hand)) {
            Msg.error(player, "Hold a card in your main hand.");
            return;
        }
        ItemStack card = hand.clone();
        inv.setItemInMainHand(null);
        sell(player, List.of(card));
    }

    /** Sells every card in the player's inventory (not armor or off-hand). */
    public void sellAll(Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        List<ItemStack> removed = new ArrayList<>();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (plugin.items().isCard(item)) {
                removed.add(item.clone());
                inv.setItem(slot, null);
            }
        }
        if (removed.isEmpty()) {
            Msg.error(player, "You have no cards to sell.");
            return;
        }
        sell(player, removed);
    }

    /**
     * Sells cards that were ALREADY removed from the player's inventory.
     * Real cards are paid out. Duplicated or already-sold cards are kept (they're fake).
     * If the database fails, every item is given back.
     */
    public void sell(Player player, List<ItemStack> removed) {
        Map<UUID, ItemStack> byUuid = new LinkedHashMap<>();
        List<ItemStack> giveBack = new ArrayList<>();
        int sameItemTwice = 0;
        for (ItemStack item : removed) {
            UUID id = plugin.items().cardUuid(item);
            if (id == null) {
                giveBack.add(item);
            } else if (item.getAmount() != 1) {
                // Cards can't stack; a stack means copies were made. Sell one, keep the rest as fakes.
                sameItemTwice += item.getAmount() - 1;
                ItemStack single = item.clone();
                single.setAmount(1);
                byUuid.putIfAbsent(id, single);
            } else if (byUuid.putIfAbsent(id, item) != null) {
                sameItemTwice++;
            }
        }
        if (byUuid.isEmpty()) {
            plugin.delivery().deliver(player, player.getUniqueId(), giveBack);
            return;
        }

        UUID playerId = player.getUniqueId();
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        int copiesInSale = sameItemTwice;

        plugin.database().transaction(c -> {
            SaleResult result = new SaleResult();
            long now = System.currentTimeMillis();
            for (UUID id : byUuid.keySet()) {
                CardRecord record = Storage.getCard(c, id);
                if (record == null || !record.isActive()) {
                    result.fake.add(id);
                    Storage.audit(c, playerId, "SELL_REJECTED",
                            id + " status=" + (record == null ? "unknown" : record.status()));
                    continue;
                }
                CardDefinition def = cards.get(record.cardId());
                Condition condition = settings.condition(record.conditionId());
                if (def == null || condition == null) {
                    result.unknown.add(id);
                    continue;
                }
                long value = price(def, condition, record.grade(), record.foil(), settings);
                if (!Storage.markCardSold(c, id, playerId, value, now)) {
                    result.fake.add(id);
                    continue;
                }
                result.sold++;
                result.total += value;
            }
            if (result.total > 0 && !Storage.addCoins(c, playerId, result.total)) {
                throw new java.sql.SQLException("Player " + playerId + " has no account");
            }
            if (copiesInSale > 0) {
                Storage.audit(c, playerId, "SELL_DUPLICATE_ITEMS", copiesInSale + " copies in one sale");
            }
            Storage.audit(c, playerId, "SELL", result.sold + " cards for " + result.total);
            return result;
        }).whenComplete((result, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Buylist sale failed for " + playerId, error);
                List<ItemStack> all = new ArrayList<>(giveBack);
                all.addAll(byUuid.values());
                returnItems(online, playerId, all);
                if (online != null) {
                    Msg.error(online, "Something went wrong. Your cards were given back.");
                }
                return;
            }
            List<ItemStack> back = new ArrayList<>(giveBack);
            for (UUID id : result.unknown) {
                back.add(byUuid.get(id));
            }
            returnItems(online, playerId, back);

            int fakes = result.fake.size() + copiesInSale;
            if (fakes > 0) {
                plugin.getLogger().warning(playerId + " tried to sell " + fakes
                        + " duplicated/already-sold card(s): " + result.fake);
            }
            if (online == null) {
                return;
            }
            if (result.sold > 0) {
                Msg.ok(online, "Sold " + result.sold + " card" + (result.sold == 1 ? "" : "s")
                        + " for " + Msg.coins(result.total) + " coins.");
            }
            if (fakes > 0) {
                Msg.error(online, fakes + " card(s) were copies or already sold and have been removed.");
            }
            if (!result.unknown.isEmpty()) {
                Msg.error(online, result.unknown.size()
                        + " card(s) no longer exist in the config and were given back.");
            }
        }));
    }

    /** Gives cards back. If the player is offline they wait in the database until the next join. */
    private void returnItems(Player online, UUID playerId, List<ItemStack> stacks) {
        plugin.delivery().deliver(online, playerId, stacks);
    }

    private static final class SaleResult {
        int sold;
        long total;
        final List<UUID> fake = new ArrayList<>();
        final List<UUID> unknown = new ArrayList<>();
    }
}

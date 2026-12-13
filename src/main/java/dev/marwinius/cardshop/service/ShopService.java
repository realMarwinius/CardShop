package dev.marwinius.cardshop.service;

import dev.marwinius.cardshop.CardShopPlugin;
import dev.marwinius.cardshop.config.Boxes;
import dev.marwinius.cardshop.config.CardRegistry;
import dev.marwinius.cardshop.config.Gameplay;
import dev.marwinius.cardshop.config.Settings;
import dev.marwinius.cardshop.db.Storage;
import dev.marwinius.cardshop.model.CardDefinition;
import dev.marwinius.cardshop.model.CardRecord;
import dev.marwinius.cardshop.model.Condition;
import dev.marwinius.cardshop.util.Msg;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.marwinius.cardshop.model.Rarity;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * The player's card shop. There are no NPCs: listing a card just stores the time a customer will buy it.
 * {@link #settleOnline} pays out whatever is due with one small query.
 */
public final class ShopService {

    private final CardShopPlugin plugin;

    public ShopService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** Everything the shop menu shows. */
    public record View(UUID owner, List<Storage.Listing> listings, int level, int extraShelves, double priceBonus) {
    }

    /** Puts a card that was ALREADY removed from the inventory on a shelf. */
    public void list(Player player, ItemStack card, Gameplay.Tier tier, Runnable then) {
        UUID playerId = player.getUniqueId();
        UUID cardId = plugin.items().cardUuid(card);
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        Gameplay game = settings.gameplay();
        var boxes = plugin.boxes();
        // 50% to 150% of the average wait, so sales don't feel like a timer
        long wait = (long) (tier.seconds() * 1000L * (0.5 + ThreadLocalRandom.current().nextDouble()));
        plugin.database().transaction(c -> {
            CardRecord record = Storage.getCard(c, cardId);
            if (record == null || !record.isActive()) {
                return "That card is a copy or already gone. It has been removed.";
            }
            CardDefinition def = cards.get(record.cardId());
            Condition condition = settings.condition(record.conditionId());
            if (def == null || condition == null) {
                return "UNKNOWN";
            }
            int shelves = Math.min(9, game.shelves(game.level(Storage.getXp(c, playerId)))
                    + (int) Storage.getStat(c, playerId, "up_" + Boxes.SHELVES));
            if (Storage.listings(c, playerId).size() >= shelves) {
                return "FULL";
            }
            long value = plugin.buylist().value(def, condition, record.grade(), settings);
            double bonus = 1 + boxes.amount(Boxes.PRICE, (int) Storage.getStat(c, playerId, "up_" + Boxes.PRICE));
            double faster = 1 - Math.min(0.8,
                    boxes.amount(Boxes.SPEED, (int) Storage.getStat(c, playerId, "up_" + Boxes.SPEED)));
            long price = Math.max(1, Math.round(value * tier.value() * bonus));
            if (!Storage.listCard(c, cardId, playerId, price, System.currentTimeMillis() + (long) (wait * faster))) {
                return "That card is a copy or already gone. It has been removed.";
            }
            Storage.audit(c, playerId, "SHOP_LIST", cardId + " " + tier.id() + " for " + price);
            return "";
        }).whenComplete((problem, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            boolean giveBack = error != null || "FULL".equals(problem) || "UNKNOWN".equals(problem);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Listing a card failed for " + playerId, error);
            }
            if (giveBack) {
                plugin.delivery().deliver(online, playerId, List.of(card));
            }
            if (online == null) {
                return;
            }
            if (error != null) {
                Msg.error(online, "Something went wrong. Your card was given back.");
            } else if ("FULL".equals(problem)) {
                Msg.error(online, "All your shelves are full. Level up for more.");
            } else if ("UNKNOWN".equals(problem)) {
                Msg.error(online, "That card no longer exists in the config.");
            } else if (!problem.isEmpty()) {
                Msg.error(online, problem);
            } else {
                online.playSound(online.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.3f);
            }
            then.run();
        }));
    }

    /** Takes a card off the shelf and hands it back. */
    public void unlist(Player player, UUID card, Runnable then) {
        UUID playerId = player.getUniqueId();
        plugin.database().transaction(c -> {
            boolean ok = Storage.unlist(c, card, playerId);
            if (ok) {
                Storage.audit(c, playerId, "SHOP_UNLIST", card.toString());
            }
            return ok;
        }).whenComplete((ok, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Unlisting failed for " + playerId, error);
                return;
            }
            if (online == null) {
                return;
            }
            if (ok) {
                plugin.delivery().claim(online, true);
            } else {
                Msg.error(online, "A customer was faster: that card is sold.");
            }
            then.run();
        }));
    }

    /** Pays out every due sale of the online players. Cheap: one query per online player with no sales. */
    public void settleOnline() {
        List<UUID> ids = new ArrayList<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            ids.add(player.getUniqueId());
        }
        settle(ids);
    }

    public void settle(List<UUID> players) {
        if (players.isEmpty()) {
            return;
        }
        Gameplay game = plugin.settings().gameplay();
        CardRegistry cards = plugin.cards();
        Set<UUID> reserved = plugin.customers().reserved();
        Set<UUID> watched = plugin.customers().watched();
        plugin.database().transaction(c -> {
            Map<UUID, Sales> all = new HashMap<>();
            long now = System.currentTimeMillis();
            for (UUID playerId : players) {
                Sales sales = new Sales();
                for (Storage.Listing listing : Storage.listings(c, playerId)) {
                    if (listing.sellsAt() > now) {
                        break; // sorted by time
                    }
                    // A customer is on the way: they buy it in the world. After a minute it sells anyway.
                    if (reserved.contains(listing.card())
                            || (watched.contains(playerId) && now - listing.sellsAt() < 60_000)) {
                        continue;
                    }
                    sell(c, playerId, listing, cards, sales, now);
                }
                if (!sales.names.isEmpty()) {
                    Progress.addXp(c, playerId, (long) game.xpPerSale() * sales.names.size(), game, sales.progress);
                    Progress.quest(c, playerId, Gameplay.QUEST_SELL, sales.names.size(), game, sales.progress);
                    all.put(playerId, sales);
                }
            }
            return all;
        }).whenComplete((all, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Settling shop sales failed", error);
                return;
            }
            all.forEach((playerId, sales) -> {
                Player online = plugin.getServer().getPlayer(playerId);
                if (online == null) {
                    return;
                }
                String what = sales.names.size() == 1 ? sales.names.getFirst() : sales.names.size() + " cards";
                Msg.ok(online, "Shop: customers bought " + what + " for " + Msg.coins(sales.total) + " coins.");
                online.playSound(online.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.5f);
                Progress.announce(plugin, online, sales.progress);
            });
        }));
    }

    /** Sells one listed card. Returns false if it was already gone. */
    private static boolean sell(Connection c, UUID playerId, Storage.Listing listing, CardRegistry cards,
                                Sales sales, long now) throws SQLException {
        Storage.removeListing(c, listing.card());
        if (!Storage.markListedSold(c, listing.card(), listing.price(), now)) {
            return false;
        }
        Storage.addCoins(c, playerId, listing.price());
        Storage.audit(c, playerId, "SHOP_SALE", listing.card() + " for " + listing.price());
        CardDefinition def = cards.get(listing.cardId());
        sales.names.add(def == null ? listing.cardId() : def.name());
        sales.total += listing.price();
        if (def != null && def.rarity().atLeast(sales.best)) {
            sales.best = def.rarity();
        }
        return true;
    }

    /** A card a customer in the world bought. */
    public record Sale(String name, long price, Rarity rarity) {
    }

    /** A customer at the counter buys this card now. Gives null if it is no longer on a shelf. */
    public void sellNow(UUID owner, UUID card, Consumer<Sale> then) {
        Gameplay game = plugin.settings().gameplay();
        CardRegistry cards = plugin.cards();
        plugin.database().transaction(c -> {
            for (Storage.Listing listing : Storage.listings(c, owner)) {
                if (!listing.card().equals(card)) {
                    continue;
                }
                Sales sales = new Sales();
                if (!sell(c, owner, listing, cards, sales, System.currentTimeMillis())) {
                    return null;
                }
                Progress.addXp(c, owner, game.xpPerSale(), game, sales.progress);
                Progress.quest(c, owner, Gameplay.QUEST_SELL, 1, game, sales.progress);
                return sales;
            }
            return null;
        }).whenComplete((sales, error) -> plugin.sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "A customer sale failed for " + owner, error);
            }
            if (sales == null || error != null) {
                then.accept(null);
                return;
            }
            Player online = plugin.getServer().getPlayer(owner);
            if (online != null) {
                Msg.ok(online, "A customer bought " + sales.names.getFirst() + " for " + Msg.coins(sales.total)
                        + " coins.");
                Progress.announce(plugin, online, sales.progress);
            }
            then.accept(new Sale(sales.names.getFirst(), sales.total, sales.best));
        }));
    }

    private static final class Sales {
        final List<String> names = new ArrayList<>();
        final Progress.Result progress = new Progress.Result();
        long total;
        Rarity best = Rarity.COMMON;
    }
}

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

    /** Up to 5 displays (counter case and racks) with 4 cards each. */
    public static final int MAX_SHELVES = 20;
    public static final int PER_RACK = 4;

    private final CardShopPlugin plugin;

    public ShopService(CardShopPlugin plugin) {
        this.plugin = plugin;
    }

    /** Everything the shop menu shows. */
    public record View(UUID owner, List<Storage.Listing> listings, int level, int extraShelves, double priceBonus) {
    }

    /** Puts a card that was ALREADY removed from the inventory on the first free shelf. */
    public void list(Player player, ItemStack card, Gameplay.Tier tier, Runnable then) {
        list(player.getUniqueId(), plugin.items().cardUuid(card), tier, -1, card, then);
    }

    /** Puts an inventory card (already removed) or a stored card (item = null) on a given shelf (-1 = any). */
    public void list(UUID playerId, UUID cardId, Gameplay.Tier tier, int shelf, ItemStack item, Runnable then) {
        double wait = randomWait();
        plugin.database().transaction(c -> listOne(c, playerId, cardId, tier, shelf, wait))
                .whenComplete((problem, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            boolean giveBack = error != null || List.of("FULL", "UNKNOWN", "LOCKED", "TAKEN").contains(problem);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Listing a card failed for " + playerId, error);
            }
            if (giveBack && item != null) {
                plugin.delivery().deliver(online, playerId, List.of(item));
            }
            if (online == null) {
                return;
            }
            if (error != null) {
                Msg.error(online, "Something went wrong. Your card was given back.");
            } else if (!problem.isEmpty()) {
                Msg.error(online, problemText(problem));
            } else {
                online.playSound(online.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.3f);
            }
            then.run();
        }));
    }

    /** Puts several stored cards on shelves at once (cards.get(i) on shelves.get(i)). */
    public void listMany(Player player, List<UUID> cards, List<Integer> shelves, Gameplay.Tier tier, Runnable then) {
        UUID playerId = player.getUniqueId();
        List<Double> waits = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            waits.add(randomWait());
        }
        plugin.database().transaction(c -> {
            int done = 0;
            for (int i = 0; i < cards.size() && i < shelves.size(); i++) {
                if (listOne(c, playerId, cards.get(i), tier, shelves.get(i), waits.get(i)).isEmpty()) {
                    done++;
                }
            }
            return done;
        }).whenComplete((done, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Listing cards failed for " + playerId, error);
            }
            if (online != null) {
                if (error != null) {
                    Msg.error(online, "Something went wrong. Nothing was changed.");
                } else {
                    Msg.ok(online, "Put " + done + " card" + (done == 1 ? "" : "s") + " on the rack.");
                    online.playSound(online.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.3f);
                }
            }
            then.run();
        }));
    }

    /**
     * How long a customer takes for a card, in seconds, on average: cheap cards in well under a minute,
     * expensive ones a bit longer. config.yml: shop.sale-time.base and shop.sale-time.per-digit.
     */
    public double saleSeconds(Gameplay.Tier tier, long value) {
        var cfg = plugin.getConfig();
        double base = cfg.getDouble("shop.sale-time.base", 15);
        double perDigit = cfg.getDouble("shop.sale-time.per-digit", 10);
        return (base + perDigit * Math.log10(Math.max(1, value))) * tier.speed();
    }

    /** Stars from a rating score (0-100): 1 to 5. */
    public static int stars(int score) {
        return 1 + Math.min(4, Math.max(0, score) / 20);
    }

    public static String starText(int score) {
        return "⭐".repeat(stars(score));
    }

    /** The shop rating (0-100); new shops start at 50. */
    public static int rating(Connection c, UUID owner) throws SQLException {
        long value = Storage.getStat(c, owner, "rating");
        return value == 0 ? 50 : (int) value;
    }

    /** Changes the rating, inside a transaction. */
    public static int rate(Connection c, UUID owner, int delta) throws SQLException {
        int score = Math.max(1, Math.min(100, rating(c, owner) + delta));
        Storage.setStat(c, owner, "rating", score);
        return score;
    }

    /** Changes the rating (customer liked or didn't like the shop). */
    public void rate(UUID owner, int delta) {
        plugin.database().transaction(c -> rate(c, owner, delta)).exceptionally(error -> {
            plugin.getLogger().log(Level.WARNING, "Could not change the rating of " + owner, error);
            return null;
        });
    }

    private static String problemText(String problem) {
        return switch (problem) {
            case "FULL" -> "All your shelves are full. Level up or buy Extra Shelf in /upgrades.";
            case "LOCKED" -> "That spot is locked. Level up or buy Extra Shelf in /upgrades.";
            case "TAKEN" -> "That spot already has a card.";
            case "UNKNOWN" -> "That card no longer exists in the config.";
            default -> problem;
        };
    }

    /** 60% to 140% of the average wait, so sales don't feel like a timer. */
    private static double randomWait() {
        return 0.6 + ThreadLocalRandom.current().nextDouble() * 0.8;
    }

    /** Lists one card inside a transaction. Returns "" if it worked, otherwise what went wrong. */
    private String listOne(Connection c, UUID playerId, UUID cardId, Gameplay.Tier tier, int shelf, double wait)
            throws SQLException {
        Settings settings = plugin.settings();
        CardRegistry cards = plugin.cards();
        Gameplay game = settings.gameplay();
        var boxes = plugin.boxes();
        CardRecord record = cardId == null ? null : Storage.getCard(c, cardId);
        boolean usable = record != null && (record.isActive()
                || (CardRecord.STORED.equals(record.status()) && record.owner().equals(playerId)));
        if (!usable) {
            return "That card is a copy or already gone.";
        }
        CardDefinition def = cards.get(record.cardId());
        Condition condition = settings.condition(record.conditionId());
        if (def == null || condition == null) {
            return "UNKNOWN";
        }
        int open = openShelves(c, playerId, game);
        List<Storage.Listing> listings = Storage.listings(c, playerId);
        Storage.Listing[] slots = slots(listings);
        int slot = shelf;
        if (slot >= open) {
            return "LOCKED";
        }
        if (slot >= 0 && slots[slot] != null) {
            return "TAKEN";
        }
        for (int i = 0; i < open && slot < 0; i++) {
            if (slots[i] == null) {
                slot = i;
            }
        }
        if (slot < 0 || listings.size() >= open) {
            return "FULL";
        }
        double bonus = 1 + boxes.amount(Boxes.PRICE, (int) Storage.getStat(c, playerId, "up_" + Boxes.PRICE));
        double faster = 1 - Math.min(0.8,
                boxes.amount(Boxes.SPEED, (int) Storage.getStat(c, playerId, "up_" + Boxes.SPEED)));
        long value = plugin.buylist().value(def, condition, record.grade(), record.foil(), settings);
        long price = Math.max(1, Math.round(value * tier.value() * bonus));
        // well rated shops get customers sooner: 1 star x1.2 ... 5 stars x0.8
        double rated = 1.3 - 0.1 * stars(rating(c, playerId));
        long millis = (long) (saleSeconds(tier, value) * 1000 * wait * faster * rated);
        if (!Storage.listCard(c, cardId, playerId, price, System.currentTimeMillis() + millis, slot)) {
            return "That card is a copy or already gone.";
        }
        Storage.audit(c, playerId, "SHOP_LIST", cardId + " " + tier.id() + " for " + price + " shelf " + slot);
        return "";
    }

    /** How many shelves a player has: from their level plus the Extra Shelf upgrade, at most 9. */
    public static int openShelves(Connection c, UUID player, Gameplay game) throws SQLException {
        // a bigger island has one more display (4 spots) per level, and gives those 4 spots right away
        int island = Storage.islandLevel(c, player);
        int capacity = Math.min(MAX_SHELVES, PER_RACK * (2 + island));
        return Math.min(capacity, game.shelves(game.level(Storage.getXp(c, player)))
                + (int) Storage.getStat(c, player, "up_" + Boxes.SHELVES) + PER_RACK * (island - 1));
    }

    /** Which listing is on which of the 9 shelves. Cards without a shelf fill the first free ones. */
    public static Storage.Listing[] slots(List<Storage.Listing> listings) {
        Storage.Listing[] result = new Storage.Listing[MAX_SHELVES];
        List<Storage.Listing> rest = new ArrayList<>();
        for (Storage.Listing listing : listings) {
            if (listing.shelf() >= 0 && listing.shelf() < MAX_SHELVES && result[listing.shelf()] == null) {
                result[listing.shelf()] = listing;
            } else {
                rest.add(listing);
            }
        }
        for (Storage.Listing listing : rest) {
            for (int i = 0; i < MAX_SHELVES; i++) {
                if (result[i] == null) {
                    result[i] = listing;
                    break;
                }
            }
        }
        return result;
    }

    /** Takes a card off the shelf: back into storage, or the inventory if that is where new cards go. */
    public void unlist(Player player, UUID card, Runnable then) {
        UUID playerId = player.getUniqueId();
        plugin.database().transaction(c -> {
            boolean toStorage = Storage.getStat(c, playerId, "to_inv") == 0;
            if (!Storage.unlist(c, card, playerId, toStorage)) {
                return null;
            }
            Storage.audit(c, playerId, "SHOP_UNLIST", card.toString());
            return toStorage;
        }).whenComplete((toStorage, error) -> plugin.sync(() -> {
            Player online = plugin.getServer().getPlayer(playerId);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Unlisting failed for " + playerId, error);
                return;
            }
            if (online == null) {
                return;
            }
            if (toStorage == null) {
                Msg.error(online, "A customer was faster: that card is sold.");
            } else if (toStorage) {
                Msg.ok(online, "Took the card back. It is in your /storage.");
            } else {
                plugin.delivery().claim(online, true);
                Msg.ok(online, "Took the card back.");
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
        return sell(c, playerId, listing, cards, sales, now, 0);
    }

    /** @param bonus extra share of the price a customer pays (customer requests) */
    private static boolean sell(Connection c, UUID playerId, Storage.Listing listing, CardRegistry cards,
                                Sales sales, long now, double bonus) throws SQLException {
        long paid = listing.price() + Math.round(listing.price() * bonus);
        Storage.removeListing(c, listing.card());
        if (!Storage.markListedSold(c, listing.card(), paid, now)) {
            return false;
        }
        Storage.addCoins(c, playerId, paid);
        Storage.audit(c, playerId, "SHOP_SALE", listing.card() + " for " + paid);
        CardDefinition def = cards.get(listing.cardId());
        sales.names.add(def == null ? listing.cardId() : def.name());
        sales.total += paid;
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
        sellNow(owner, card, 0, then);
    }

    /**
     * @param bonus extra share paid on top (0.3 = +30%) when the card is what the customer asked for
     */
    public void sellNow(UUID owner, UUID card, double bonus, Consumer<Sale> then) {
        Gameplay game = plugin.settings().gameplay();
        CardRegistry cards = plugin.cards();
        plugin.database().transaction(c -> {
            for (Storage.Listing listing : Storage.listings(c, owner)) {
                if (!listing.card().equals(card)) {
                    continue;
                }
                Sales sales = new Sales();
                if (!sell(c, owner, listing, cards, sales, System.currentTimeMillis(), bonus)) {
                    return null;
                }
                rate(c, owner, bonus > 0 ? 5 : 1);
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
                        + " coins" + (bonus > 0 ? " (wish fulfilled, +" + Math.round(bonus * 100) + "%)." : "."));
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

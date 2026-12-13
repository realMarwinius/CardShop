package dev.marwinius.cardshop.db;

import dev.marwinius.cardshop.model.CardRecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * All SQL queries. Only call these from inside {@link Database#submit} or {@link Database#transaction}.
 */
public final class Storage {

    public static final String PACK_SEALED = "SEALED";
    public static final String PACK_OPENED = "OPENED";
    public static final String PACK_VOID = "VOID";
    /** Balances are capped here so numbers can never overflow. */
    public static final long MAX_COINS = 1_000_000_000_000L;

    private Storage() {
    }

    // ---- Players and coins ----

    /** Creates the player with starting coins if new, and keeps their name up to date. */
    public static void ensurePlayer(Connection c, UUID player, String name, long startingCoins) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO players (uuid, name, coins) VALUES (?, ?, ?) "
                        + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name")) {
            ps.setString(1, player.toString());
            ps.setString(2, name);
            ps.setLong(3, startingCoins);
            ps.executeUpdate();
        }
    }

    /** Returns the balance, or -1 if the player has no account. */
    public static long getCoins(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT coins FROM players WHERE uuid = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : -1;
            }
        }
    }

    /** Adds coins. Returns false if the player has no account. */
    public static boolean addCoins(Connection c, UUID player, long amount) throws SQLException {
        if (amount < 0) {
            throw new IllegalArgumentException("Use trySpend to remove coins");
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE players SET coins = MIN(coins + ?, ?) WHERE uuid = ?")) {
            ps.setLong(1, Math.min(amount, MAX_COINS));
            ps.setLong(2, MAX_COINS);
            ps.setString(3, player.toString());
            return ps.executeUpdate() == 1;
        }
    }

    /** Removes coins only if the player has enough. Returns true if it worked. */
    public static boolean trySpend(Connection c, UUID player, long amount) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE players SET coins = coins - ? WHERE uuid = ? AND coins >= ?")) {
            ps.setLong(1, amount);
            ps.setString(2, player.toString());
            ps.setLong(3, amount);
            return ps.executeUpdate() == 1;
        }
    }

    public static boolean setCoins(Connection c, UUID player, long amount) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE players SET coins = ? WHERE uuid = ?")) {
            ps.setLong(1, Math.max(0, Math.min(amount, MAX_COINS)));
            ps.setString(2, player.toString());
            return ps.executeUpdate() == 1;
        }
    }

    // ---- Packs ----

    public static void insertPack(Connection c, UUID pack, String packId, UUID owner, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO packs (uuid, pack_id, owner, status, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, pack.toString());
            ps.setString(2, packId);
            ps.setString(3, owner.toString());
            ps.setString(4, PACK_SEALED);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** Marks a sealed pack as opened. Returns false if it was already opened or doesn't exist (duplicate item). */
    public static boolean markPackOpened(Connection c, UUID pack, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE packs SET status = ?, opened_at = ? WHERE uuid = ? AND status = ?")) {
            ps.setString(1, PACK_OPENED);
            ps.setLong(2, now);
            ps.setString(3, pack.toString());
            ps.setString(4, PACK_SEALED);
            return ps.executeUpdate() == 1;
        }
    }

    /** Status of a pack, or null if unknown. */
    public static String packStatus(Connection c, UUID pack) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT status FROM packs WHERE uuid = ?")) {
            ps.setString(1, pack.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public static void voidPack(Connection c, UUID pack) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE packs SET status = ? WHERE uuid = ? AND status = ?")) {
            ps.setString(1, PACK_VOID);
            ps.setString(2, pack.toString());
            ps.setString(3, PACK_SEALED);
            ps.executeUpdate();
        }
    }

    // ---- Cards ----

    public static void insertCard(Connection c, CardRecord card, String source) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO cards (uuid, card_id, condition_id, owner, status, source, created_at, foil) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, card.uuid().toString());
            ps.setString(2, card.cardId());
            ps.setString(3, card.conditionId());
            ps.setString(4, card.owner().toString());
            ps.setString(5, card.status());
            ps.setString(6, source);
            ps.setLong(7, card.createdAt());
            ps.setInt(8, card.foil() ? 1 : 0);
            ps.executeUpdate();
        }
    }

    public static CardRecord getCard(Connection c, UUID card) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT card_id, condition_id, owner, status, created_at, grade, foil FROM cards WHERE uuid = ?")) {
            ps.setString(1, card.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new CardRecord(card, rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)),
                        rs.getString(4), rs.getLong(5), rs.getInt(6), rs.getInt(7) == 1);
            }
        }
    }

    /** Marks an active card as sold. Returns false if it was already sold (duplicate item). */
    public static boolean markCardSold(Connection c, UUID card, UUID seller, long price, long now)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, owner = ?, sold_at = ?, sold_for = ? WHERE uuid = ? AND status = ?")) {
            ps.setString(1, CardRecord.SOLD);
            ps.setString(2, seller.toString());
            ps.setLong(3, now);
            ps.setLong(4, price);
            ps.setString(5, card.toString());
            ps.setString(6, CardRecord.ACTIVE);
            return ps.executeUpdate() == 1;
        }
    }

    // ---- Delivery ----

    /** A sealed pack row, used to rebuild pack items that were never handed out. */
    public record PackRow(UUID uuid, String packId) {
    }

    /**
     * Marks cards/packs as handed out (true) or still waiting for the player (false).
     * Waiting items are given back on join, respawn or /claim.
     */
    public static void setDelivered(Connection c, String table, Collection<UUID> ids, boolean delivered)
            throws SQLException {
        if (!table.equals("cards") && !table.equals("packs")) {
            throw new IllegalArgumentException("Unknown table " + table);
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE " + table + " SET delivered = ? WHERE uuid = ?")) {
            for (UUID id : ids) {
                ps.setInt(1, delivered ? 1 : 0);
                ps.setString(2, id.toString());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    public static List<CardRecord> undeliveredCards(Connection c, UUID owner, int limit) throws SQLException {
        List<CardRecord> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT uuid, card_id, condition_id, created_at, grade, foil FROM cards "
                        + "WHERE owner = ? AND status = ? AND delivered = 0 ORDER BY created_at LIMIT ?")) {
            ps.setString(1, owner.toString());
            ps.setString(2, CardRecord.ACTIVE);
            ps.setInt(3, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new CardRecord(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                            owner, CardRecord.ACTIVE, rs.getLong(4), rs.getInt(5), rs.getInt(6) == 1));
                }
            }
        }
        return result;
    }

    public static List<PackRow> undeliveredPacks(Connection c, UUID owner, int limit) throws SQLException {
        List<PackRow> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT uuid, pack_id FROM packs WHERE owner = ? AND status = ? AND delivered = 0 "
                        + "ORDER BY created_at LIMIT ?")) {
            ps.setString(1, owner.toString());
            ps.setString(2, PACK_SEALED);
            ps.setInt(3, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new PackRow(UUID.fromString(rs.getString(1)), rs.getString(2)));
                }
            }
        }
        return result;
    }

    // ---- Test reset ----

    /** Test tool: voids all of a player's cards and packs, clears the collection, resets coins. */
    public static void resetPlayer(Connection c, UUID player, long coins) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = 'VOID' WHERE owner = ? AND status IN (?, ?, ?)")) {
            ps.setString(1, player.toString());
            ps.setString(2, CardRecord.ACTIVE);
            ps.setString(3, CardRecord.LISTED);
            ps.setString(4, CardRecord.STORED);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("UPDATE packs SET status = ? WHERE owner = ? AND status = ?")) {
            ps.setString(1, PACK_VOID);
            ps.setString(2, player.toString());
            ps.setString(3, PACK_SEALED);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM collection WHERE player = ?")) {
            ps.setString(1, player.toString());
            ps.executeUpdate();
        }
        for (String table : new String[]{"progress", "quests", "set_rewards", "player_stats"}) {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + table + " WHERE player = ?")) {
                ps.setString(1, player.toString());
                ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM listings WHERE owner = ?")) {
            ps.setString(1, player.toString());
            ps.executeUpdate();
        }
        setCoins(c, player, coins);
    }

    // ---- Card shop listings ----

    /** A card on a shelf: who listed it, what it will pay and when a customer takes it. */
    public record Listing(UUID card, String cardId, String conditionId, int grade, UUID owner, long price,
                          long sellsAt, int shelf, boolean foil) {
    }

    /** Puts an active card, or a card from the owner's storage, on a shelf. Returns false if it can't (copy). */
    public static boolean listCard(Connection c, UUID card, UUID owner, long price, long sellsAt, int shelf)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, owner = ?, delivered = 1 WHERE uuid = ? "
                        + "AND (status = ? OR (status = ? AND owner = ?))")) {
            ps.setString(1, CardRecord.LISTED);
            ps.setString(2, owner.toString());
            ps.setString(3, card.toString());
            ps.setString(4, CardRecord.ACTIVE);
            ps.setString(5, CardRecord.STORED);
            ps.setString(6, owner.toString());
            if (ps.executeUpdate() != 1) {
                return false;
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO listings (card_uuid, owner, price, sells_at, shelf) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, card.toString());
            ps.setString(2, owner.toString());
            ps.setLong(3, price);
            ps.setLong(4, sellsAt);
            ps.setInt(5, shelf);
            ps.executeUpdate();
        }
        return true;
    }

    public static List<Listing> listings(Connection c, UUID owner) throws SQLException {
        List<Listing> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT l.card_uuid, k.card_id, k.condition_id, k.grade, l.price, l.sells_at, l.shelf, k.foil FROM listings l "
                        + "JOIN cards k ON k.uuid = l.card_uuid WHERE l.owner = ? ORDER BY l.sells_at")) {
            ps.setString(1, owner.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Listing(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                            rs.getInt(4), owner, rs.getLong(5), rs.getLong(6), rs.getInt(7), rs.getInt(8) == 1));
                }
            }
        }
        return result;
    }

    /** Takes a card off the shelf again. Returns false if it was already sold. */
    public static boolean unlist(Connection c, UUID card, UUID owner, boolean toStorage) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM listings WHERE card_uuid = ? AND owner = ?")) {
            ps.setString(1, card.toString());
            ps.setString(2, owner.toString());
            if (ps.executeUpdate() != 1) {
                return false;
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, delivered = 0 WHERE uuid = ? AND status = ?")) {
            ps.setString(1, toStorage ? CardRecord.STORED : CardRecord.ACTIVE);
            ps.setString(2, card.toString());
            ps.setString(3, CardRecord.LISTED);
            return ps.executeUpdate() == 1;
        }
    }

    public static void removeListing(Connection c, UUID card) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM listings WHERE card_uuid = ?")) {
            ps.setString(1, card.toString());
            ps.executeUpdate();
        }
    }

    /** Test tool: every listing of this player is bought right away. */
    public static void finishListings(Connection c, UUID owner, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE listings SET sells_at = ? WHERE owner = ?")) {
            ps.setLong(1, now);
            ps.setString(2, owner.toString());
            ps.executeUpdate();
        }
    }

    /** Marks a listed card as sold. */
    public static boolean markListedSold(Connection c, UUID card, long price, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, sold_at = ?, sold_for = ? WHERE uuid = ? AND status = ?")) {
            ps.setString(1, CardRecord.SOLD);
            ps.setLong(2, now);
            ps.setLong(3, price);
            ps.setString(4, card.toString());
            ps.setString(5, CardRecord.LISTED);
            return ps.executeUpdate() == 1;
        }
    }

    /** Grades an ungraded active card. Returns false if that isn't possible. */
    public static boolean setGrade(Connection c, UUID card, int grade) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET grade = ? WHERE uuid = ? AND status = ? AND grade = 0")) {
            ps.setInt(1, grade);
            ps.setString(2, card.toString());
            ps.setString(3, CardRecord.ACTIVE);
            return ps.executeUpdate() == 1;
        }
    }

    // ---- Levels, quests, set rewards ----

    public static long getXp(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT xp FROM progress WHERE player = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public static void setXp(Connection c, UUID player, long xp) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO progress (player, xp) VALUES (?, ?) ON CONFLICT(player) DO UPDATE SET xp = excluded.xp")) {
            ps.setString(1, player.toString());
            ps.setLong(2, xp);
            ps.executeUpdate();
        }
    }

    public static int questCount(Connection c, UUID player, String day, String quest) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT count FROM quests WHERE player = ? AND day = ? AND quest = ?")) {
            ps.setString(1, player.toString());
            ps.setString(2, day);
            ps.setString(3, quest);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static void setQuestCount(Connection c, UUID player, String day, String quest, int count)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO quests (player, day, quest, count) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT(player, day, quest) DO UPDATE SET count = excluded.count")) {
            ps.setString(1, player.toString());
            ps.setString(2, day);
            ps.setString(3, quest);
            ps.setInt(4, count);
            ps.executeUpdate();
        }
    }

    /** Returns true the first time only, so every set reward is paid once. */
    public static boolean claimSetReward(Connection c, UUID player, String set) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO set_rewards (player, set_id) VALUES (?, ?)")) {
            ps.setString(1, player.toString());
            ps.setString(2, set);
            return ps.executeUpdate() == 1;
        }
    }

    // ---- Collection ----

    public static void addToCollection(Connection c, UUID player, String cardId, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO collection (player, card_id, first_at) VALUES (?, ?, ?)")) {
            ps.setString(1, player.toString());
            ps.setString(2, cardId);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }

    public static Set<String> getCollection(Connection c, UUID player) throws SQLException {
        Set<String> result = new HashSet<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT card_id FROM collection WHERE player = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
        }
        return result;
    }

    // ---- Stats (keys, prestige, upgrades, settings) ----

    /** 0 if never set. */
    public static long getStat(Connection c, UUID player, String name) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT value FROM player_stats WHERE player = ? AND name = ?")) {
            ps.setString(1, player.toString());
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public static void setStat(Connection c, UUID player, String name, long value) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO player_stats (player, name, value) VALUES (?, ?, ?) "
                        + "ON CONFLICT(player, name) DO UPDATE SET value = excluded.value")) {
            ps.setString(1, player.toString());
            ps.setString(2, name);
            ps.setLong(3, value);
            ps.executeUpdate();
        }
    }

    // ---- Card storage ----

    public static List<CardRecord> storedCards(Connection c, UUID owner) throws SQLException {
        List<CardRecord> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT uuid, card_id, condition_id, created_at, grade, foil FROM cards "
                        + "WHERE owner = ? AND status = ? ORDER BY created_at DESC")) {
            ps.setString(1, owner.toString());
            ps.setString(2, CardRecord.STORED);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new CardRecord(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                            owner, CardRecord.STORED, rs.getLong(4), rs.getInt(5), rs.getInt(6) == 1));
                }
            }
        }
        return result;
    }

    /**
     * Moves a card from one status to another and marks it as not yet handed out.
     * With from = null the card must be ACTIVE and it may come from another player (it was traded).
     */
    public static boolean changeStatus(Connection c, UUID card, UUID owner, String from, String to)
            throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, owner = ?, delivered = 0 WHERE uuid = ? AND status = ?"
                        + (from == null ? "" : " AND owner = ?"))) {
            ps.setString(1, to);
            ps.setString(2, owner.toString());
            ps.setString(3, card.toString());
            ps.setString(4, from == null ? CardRecord.ACTIVE : from);
            if (from != null) {
                ps.setString(5, owner.toString());
            }
            return ps.executeUpdate() == 1;
        }
    }

    public static boolean sellStored(Connection c, UUID card, UUID owner, long price, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE cards SET status = ?, sold_at = ?, sold_for = ? WHERE uuid = ? AND owner = ? AND status = ?")) {
            ps.setString(1, CardRecord.SOLD);
            ps.setLong(2, now);
            ps.setLong(3, price);
            ps.setString(4, card.toString());
            ps.setString(5, owner.toString());
            ps.setString(6, CardRecord.STORED);
            return ps.executeUpdate() == 1;
        }
    }

    // ---- Shop in the world ----

    public record SpotRow(String kind, int index, String world, double x, double y, double z, float yaw) {
    }

    public static List<SpotRow> loadSpots(Connection c, UUID player) throws SQLException {
        List<SpotRow> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT kind, idx, world, x, y, z, yaw FROM shop_spots WHERE player = ? ORDER BY kind, idx")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new SpotRow(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getDouble(4),
                            rs.getDouble(5), rs.getDouble(6), rs.getFloat(7)));
                }
            }
        }
        return result;
    }

    public static void replaceSpots(Connection c, UUID player, List<SpotRow> rows) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM shop_spots WHERE player = ?")) {
            ps.setString(1, player.toString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO shop_spots (player, kind, idx, world, x, y, z, yaw) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            for (SpotRow row : rows) {
                ps.setString(1, player.toString());
                ps.setString(2, row.kind());
                ps.setInt(3, row.index());
                ps.setString(4, row.world());
                ps.setDouble(5, row.x());
                ps.setDouble(6, row.y());
                ps.setDouble(7, row.z());
                ps.setFloat(8, row.yaw());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    // ---- Islands ----

    /** A player's island: its place in the grid, its level and whether it has been built. */
    public record IslandRow(UUID player, String name, int index, int level, boolean built, int rating) {
    }

    private static final String ISLAND_SELECT = "SELECT i.player, p.name, i.idx, i.level, i.built, "
            + "COALESCE(NULLIF(s.value, 0), 50) FROM islands i LEFT JOIN players p ON p.uuid = i.player "
            + "LEFT JOIN player_stats s ON s.player = i.player AND s.name = 'rating' ";

    private static IslandRow islandRow(ResultSet rs) throws SQLException {
        return new IslandRow(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3), rs.getInt(4),
                rs.getInt(5) == 1, rs.getInt(6));
    }

    public static IslandRow island(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(ISLAND_SELECT + "WHERE i.player = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? islandRow(rs) : null;
            }
        }
    }

    public static IslandRow islandByName(Connection c, String name) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(ISLAND_SELECT + "WHERE p.name = ? COLLATE NOCASE")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? islandRow(rs) : null;
            }
        }
    }

    /** Built islands, best rated first. */
    public static List<IslandRow> islands(Connection c, int limit) throws SQLException {
        List<IslandRow> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(ISLAND_SELECT
                + "WHERE i.built = 1 ORDER BY COALESCE(NULLIF(s.value, 0), 50) DESC, i.level DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(islandRow(rs));
                }
            }
        }
        return result;
    }

    /** Gives the player the next free place in the grid. */
    public static void newIsland(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO islands (player, idx, level, built) "
                        + "VALUES (?, (SELECT COALESCE(MAX(idx) + 1, 0) FROM islands), 1, 0)")) {
            ps.setString(1, player.toString());
            ps.executeUpdate();
        }
    }

    public static void setIsland(Connection c, UUID player, int level, boolean built) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE islands SET level = ?, built = ? WHERE player = ?")) {
            ps.setInt(1, level);
            ps.setInt(2, built ? 1 : 0);
            ps.setString(3, player.toString());
            ps.executeUpdate();
        }
    }

    /** 1 if the player has no island. */
    public static int islandLevel(Connection c, UUID player) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT level FROM islands WHERE player = ?")) {
            ps.setString(1, player.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 1;
            }
        }
    }

    // ---- Audit log ----

    /** Every coin and card movement is written here, so problems can be traced later. */
    public static void audit(Connection c, UUID player, String action, String detail) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO audit_log (at, player, action, detail) VALUES (?, ?, ?, ?)")) {
            ps.setLong(1, System.currentTimeMillis());
            ps.setString(2, player == null ? null : player.toString());
            ps.setString(3, action);
            ps.setString(4, detail);
            ps.executeUpdate();
        }
    }
}

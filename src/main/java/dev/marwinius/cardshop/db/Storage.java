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
                "INSERT INTO cards (uuid, card_id, condition_id, owner, status, source, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, card.uuid().toString());
            ps.setString(2, card.cardId());
            ps.setString(3, card.conditionId());
            ps.setString(4, card.owner().toString());
            ps.setString(5, card.status());
            ps.setString(6, source);
            ps.setLong(7, card.createdAt());
            ps.executeUpdate();
        }
    }

    public static CardRecord getCard(Connection c, UUID card) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT card_id, condition_id, owner, status, created_at FROM cards WHERE uuid = ?")) {
            ps.setString(1, card.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new CardRecord(card, rs.getString(1), rs.getString(2), UUID.fromString(rs.getString(3)),
                        rs.getString(4), rs.getLong(5));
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
                "SELECT uuid, card_id, condition_id, created_at FROM cards "
                        + "WHERE owner = ? AND status = ? AND delivered = 0 ORDER BY created_at LIMIT ?")) {
            ps.setString(1, owner.toString());
            ps.setString(2, CardRecord.ACTIVE);
            ps.setInt(3, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new CardRecord(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                            owner, CardRecord.ACTIVE, rs.getLong(4)));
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
                "UPDATE cards SET status = 'VOID' WHERE owner = ? AND status = ?")) {
            ps.setString(1, player.toString());
            ps.setString(2, CardRecord.ACTIVE);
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
        setCoins(c, player, coins);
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

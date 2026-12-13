package dev.marwinius.cardshop.db;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite database. All queries run on ONE background thread, so they never block the server
 * and never run at the same time (no race conditions between two sells of the same card).
 */
public final class Database {

    @FunctionalInterface
    public interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private final Logger logger;
    private final File file;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "CardShop-Database");
        thread.setDaemon(true);
        return thread;
    });
    private Connection connection;

    public Database(Logger logger, File file) {
        this.logger = logger;
        this.file = file;
    }

    /** Opens the database and creates the tables. Called once on startup. */
    public void start() throws SQLException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new SQLException("Could not create folder " + parent);
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("SQLite driver not found on the server", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("PRAGMA busy_timeout=5000");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS players (
                        uuid  TEXT PRIMARY KEY,
                        name  TEXT NOT NULL,
                        coins INTEGER NOT NULL DEFAULT 0 CHECK (coins >= 0)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS packs (
                        uuid       TEXT PRIMARY KEY,
                        pack_id    TEXT NOT NULL,
                        owner      TEXT NOT NULL,
                        status     TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        opened_at  INTEGER,
                        delivered  INTEGER NOT NULL DEFAULT 0
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS cards (
                        uuid         TEXT PRIMARY KEY,
                        card_id      TEXT NOT NULL,
                        condition_id TEXT NOT NULL,
                        owner        TEXT NOT NULL,
                        status       TEXT NOT NULL,
                        source       TEXT NOT NULL,
                        created_at   INTEGER NOT NULL,
                        sold_at      INTEGER,
                        sold_for     INTEGER,
                        delivered    INTEGER NOT NULL DEFAULT 0
                    )""");
            // Databases from an older build have no "delivered" column. Existing rows count as delivered.
            addColumnIfMissing("cards", "delivered", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("packs", "delivered", "INTEGER NOT NULL DEFAULT 1");
            addColumnIfMissing("cards", "grade", "INTEGER NOT NULL DEFAULT 0");
            addColumnIfMissing("cards", "foil", "INTEGER NOT NULL DEFAULT 0");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS listings (
                        card_uuid TEXT PRIMARY KEY,
                        owner     TEXT NOT NULL,
                        price     INTEGER NOT NULL,
                        sells_at  INTEGER NOT NULL
                    )""");
            addColumnIfMissing("listings", "shelf", "INTEGER NOT NULL DEFAULT -1");
            st.execute("CREATE INDEX IF NOT EXISTS idx_listings_owner ON listings(owner, sells_at)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS progress (
                        player TEXT PRIMARY KEY,
                        xp     INTEGER NOT NULL DEFAULT 0
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS quests (
                        player TEXT NOT NULL,
                        day    TEXT NOT NULL,
                        quest  TEXT NOT NULL,
                        count  INTEGER NOT NULL,
                        PRIMARY KEY (player, day, quest)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS set_rewards (
                        player TEXT NOT NULL,
                        set_id TEXT NOT NULL,
                        PRIMARY KEY (player, set_id)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS player_stats (
                        player TEXT NOT NULL,
                        name   TEXT NOT NULL,
                        value  INTEGER NOT NULL,
                        PRIMARY KEY (player, name)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS shop_spots (
                        player TEXT NOT NULL,
                        kind   TEXT NOT NULL,
                        idx    INTEGER NOT NULL,
                        world  TEXT NOT NULL,
                        x      REAL NOT NULL,
                        y      REAL NOT NULL,
                        z      REAL NOT NULL,
                        yaw    REAL NOT NULL,
                        PRIMARY KEY (player, kind, idx)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS islands (
                        player TEXT PRIMARY KEY,
                        idx    INTEGER NOT NULL UNIQUE,
                        level  INTEGER NOT NULL DEFAULT 1,
                        built  INTEGER NOT NULL DEFAULT 0
                    )""");
            st.execute("CREATE INDEX IF NOT EXISTS idx_cards_owner ON cards(owner, status, delivered)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_packs_owner ON packs(owner, status, delivered)");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS collection (
                        player   TEXT NOT NULL,
                        card_id  TEXT NOT NULL,
                        first_at INTEGER NOT NULL,
                        PRIMARY KEY (player, card_id)
                    )""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS audit_log (
                        id     INTEGER PRIMARY KEY AUTOINCREMENT,
                        at     INTEGER NOT NULL,
                        player TEXT,
                        action TEXT NOT NULL,
                        detail TEXT
                    )""");
        }
    }

    private void addColumnIfMissing(String table, String column, String definition) throws SQLException {
        try (Statement st = connection.createStatement();
             java.sql.ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return;
                }
            }
        }
        try (Statement st = connection.createStatement()) {
            st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    /** Runs work on the database thread. */
    public <T> CompletableFuture<T> submit(SqlWork<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.run(connection);
            } catch (SQLException e) {
                throw new CompletionException(e);
            }
        }, executor);
    }

    /** Runs work on the database thread inside one transaction: everything is saved, or nothing. */
    public <T> CompletableFuture<T> transaction(SqlWork<T> work) {
        return submit(c -> {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // keep the original error
                }
            }
        });
    }

    /** Waits until all work queued so far has finished (used on shutdown). */
    public void awaitIdle() {
        try {
            submit(c -> null).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Database did not become idle in time", e);
        }
    }

    /** Waits for queued work to finish, then closes the connection. */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("Database work did not finish within 10 seconds, stopping it");
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Could not close database", e);
            }
        }
    }
}

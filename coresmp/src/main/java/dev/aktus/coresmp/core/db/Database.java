package dev.aktus.coresmp.core.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * The connection pool plus ONE database thread.
 *
 * <p>Every query and update runs on that single thread, in submission order. This is deliberate: it makes
 * the order of money operations deterministic (the economy relies on it, see EconomyService), and SQLite only
 * allows one writer anyway. Bukkit code must never be called from this thread; hop back with
 * {@code Tasks#sync}.</p>
 */
public final class Database implements AutoCloseable {

    public record Settings(Dialect dialect, Path sqliteFile, String host, int port, String database,
                           String username, String password, int poolSize, Map<String, String> properties) {

        public static Settings sqlite(final Path file) {
            return new Settings(Dialect.SQLITE, file, "", 0, "", "", "", 1, Map.of());
        }
    }

    private final Dialect dialect;
    private final HikariDataSource dataSource;
    private final ExecutorService executor;
    private final Logger logger;
    private volatile Thread dbThread;

    public Database(final Settings settings, final Logger logger) {
        this.dialect = settings.dialect();
        this.logger = logger;
        final HikariConfig config = new HikariConfig();
        config.setPoolName("CoreSMP-Pool");
        if (dialect == Dialect.SQLITE) {
            try {
                Files.createDirectories(settings.sqliteFile().toAbsolutePath().getParent());
            } catch (final java.io.IOException e) {
                throw new IllegalStateException("Cannot create the folder for " + settings.sqliteFile(), e);
            }
            config.setDriverClassName("org.sqlite.JDBC");
            config.setJdbcUrl("jdbc:sqlite:" + settings.sqliteFile().toAbsolutePath());
            // Only the database thread uses connections, and SQLite has a single writer.
            config.setMaximumPoolSize(1);
            // sqlite-jdbc reads these driver properties as PRAGMAs on every new connection.
            config.addDataSourceProperty("foreign_keys", "true");
            config.addDataSourceProperty("busy_timeout", "5000");
            // WAL keeps reads fast while writing and survives crashes well.
            config.addDataSourceProperty("journal_mode", "WAL");
            config.addDataSourceProperty("synchronous", "NORMAL");
        } else {
            final String params = settings.properties().entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
            config.setDriverClassName("com.mysql.cj.jdbc.Driver");
            config.setJdbcUrl("jdbc:mysql://" + settings.host() + ":" + settings.port() + "/" + settings.database()
                + (params.isEmpty() ? "" : "?" + params));
            config.setUsername(settings.username());
            config.setPassword(settings.password());
            config.setMaximumPoolSize(Math.max(1, settings.poolSize()));
        }
        this.dataSource = new HikariDataSource(config);
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "CoreSMP-Database");
            thread.setDaemon(true);
            this.dbThread = thread;
            return thread;
        });
    }

    public Dialect dialect() {
        return dialect;
    }

    /** True when the caller is the database thread. */
    public boolean isDatabaseThread() {
        return Thread.currentThread() == dbThread;
    }

    /** Runs plain (non-SQL) work on the database thread, in order with all queries. */
    public <T> CompletableFuture<T> supply(final java.util.function.Supplier<T> work) {
        return CompletableFuture.supplyAsync(work, executor);
    }

    /** Runs {@code work} on the database thread with an auto-commit connection. */
    public <T> CompletableFuture<T> call(final SqlFunction<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try (Connection connection = dataSource.getConnection()) {
                return work.apply(connection);
            } catch (final SQLException e) {
                throw new DatabaseException(e);
            }
        }, executor);
    }

    /**
     * Runs {@code work} on the database thread inside one transaction. Throwing anything rolls the whole
     * transaction back; returning normally commits it.
     */
    public <T> CompletableFuture<T> transaction(final SqlFunction<T> work) {
        return CompletableFuture.supplyAsync(() -> runTransaction(work), executor);
    }

    /** Runs a transaction on the CURRENT thread. Only for code already running on the database thread. */
    public <T> T runTransaction(final SqlFunction<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            final boolean oldAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                final T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (final Throwable t) {
                try {
                    connection.rollback();
                } catch (final SQLException rollbackError) {
                    t.addSuppressed(rollbackError);
                }
                if (t instanceof SQLException sql) {
                    throw new DatabaseException(sql);
                }
                if (t instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (t instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException(t);
            } finally {
                connection.setAutoCommit(oldAutoCommit);
            }
        } catch (final SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** Applies every migration newer than the stored schema version. Blocks; call once on start-up. */
    public void migrate(final List<Migration> migrations) {
        call(connection -> {
            try (Statement st = connection.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS coresmp_schema ("
                    + " version INT NOT NULL PRIMARY KEY,"
                    + " description VARCHAR(128) NOT NULL,"
                    + " applied_at BIGINT NOT NULL"
                    + ")" + dialect.tableOptions());
            }
            int current = 0;
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT MAX(version) FROM coresmp_schema")) {
                if (rs.next()) {
                    current = rs.getInt(1);
                }
            }
            final List<Migration> pending = migrations.stream()
                .filter(m -> m.version() > 0)
                .sorted(Comparator.comparingInt(Migration::version))
                .toList();
            for (final Migration migration : pending) {
                if (migration.version() <= current) {
                    continue;
                }
                connection.setAutoCommit(false);
                try {
                    try (Statement st = connection.createStatement()) {
                        for (final String sql : migration.statements().apply(dialect)) {
                            st.execute(sql);
                        }
                    }
                    try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO coresmp_schema (version, description, applied_at) VALUES (?, ?, ?)")) {
                        ps.setInt(1, migration.version());
                        ps.setString(2, migration.description());
                        ps.setLong(3, System.currentTimeMillis());
                        ps.executeUpdate();
                    }
                    connection.commit();
                    logger.info("Applied database migration " + migration.version() + ": " + migration.description());
                } catch (final SQLException e) {
                    connection.rollback();
                    // Note: MySQL commits DDL implicitly, so a failed migration there may be half applied.
                    throw new SQLException("Migration " + migration.version() + " failed", e);
                } finally {
                    connection.setAutoCommit(true);
                }
            }
            return null;
        }).join();
    }

    /** Finishes queued work (up to 15 seconds), then closes the pool. */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.severe("Database work did not finish within 15 seconds; some changes may be lost.");
                executor.shutdownNow();
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            dataSource.close();
        } catch (final RuntimeException e) {
            logger.log(Level.WARNING, "Error closing the connection pool", e);
        }
    }

    /** Unchecked wrapper so SQL errors can travel through CompletableFutures. */
    public static final class DatabaseException extends RuntimeException {
        public DatabaseException(final SQLException cause) {
            super(cause.getMessage(), cause);
        }
    }
}

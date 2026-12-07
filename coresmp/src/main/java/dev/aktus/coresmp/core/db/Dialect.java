package dev.aktus.coresmp.core.db;

import java.util.List;
import java.util.stream.Collectors;

/** The few SQL differences between SQLite and MySQL/MariaDB that CoreSMP needs. */
public enum Dialect {
    SQLITE,
    MYSQL;

    /** Column definition for an auto-increment 64-bit primary key. */
    public String autoIncrementPrimaryKey() {
        return this == SQLITE ? "INTEGER PRIMARY KEY AUTOINCREMENT" : "BIGINT PRIMARY KEY AUTO_INCREMENT";
    }

    /** Suffix for CREATE TABLE (engine and charset on MySQL). */
    public String tableOptions() {
        return this == SQLITE ? "" : " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4";
    }

    /** {@code INSERT ... } that silently skips rows whose key already exists. */
    public String insertIgnore(final String table, final List<String> columns) {
        final String verb = this == SQLITE ? "INSERT OR IGNORE INTO " : "INSERT IGNORE INTO ";
        return verb + table + " (" + String.join(", ", columns) + ") VALUES (" + placeholders(columns.size()) + ")";
    }

    /** Insert, or update {@code updateColumns} when a row with the same {@code keyColumns} exists. */
    public String upsert(final String table, final List<String> keyColumns, final List<String> columns,
                         final List<String> updateColumns) {
        final String insert = "INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
            + placeholders(columns.size()) + ")";
        if (this == SQLITE) {
            return insert + " ON CONFLICT(" + String.join(", ", keyColumns) + ") DO UPDATE SET "
                + updateColumns.stream().map(c -> c + " = excluded." + c).collect(Collectors.joining(", "));
        }
        // VALUES() is deprecated on MySQL 8.0.20+ but still supported, and it is the only form MariaDB accepts.
        return insert + " ON DUPLICATE KEY UPDATE "
            + updateColumns.stream().map(c -> c + " = VALUES(" + c + ")").collect(Collectors.joining(", "));
    }

    private static String placeholders(final int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }
}

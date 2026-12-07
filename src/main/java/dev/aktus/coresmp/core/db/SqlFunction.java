package dev.aktus.coresmp.core.db;

import java.sql.Connection;
import java.sql.SQLException;

/** Work that runs on the database thread with a connection. */
@FunctionalInterface
public interface SqlFunction<T> {
    T apply(Connection connection) throws SQLException;
}

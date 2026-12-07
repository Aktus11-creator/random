package dev.aktus.coresmp.core.player;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Lets a module load its own per-player data inside the player's load transaction, before they join.
 * Runs on the database thread: no Bukkit calls.
 */
@FunctionalInterface
public interface PlayerLoadHook {

    /**
     * @return what to run after the transaction committed (still on the database thread), or null
     */
    Runnable load(Connection connection, PlayerRecord player) throws SQLException;
}

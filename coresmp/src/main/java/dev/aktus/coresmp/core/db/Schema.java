package dev.aktus.coresmp.core.db;

import java.util.List;

/**
 * Every CoreSMP table, as an ordered list of migrations. Tables of disabled modules are still created;
 * that keeps the version history linear and lets a module be switched on later without surprises.
 */
public final class Schema {

    private Schema() {
    }

    public static final List<Migration> MIGRATIONS = List.of(
        new Migration(1, "players and economy", d -> List.of(
            "CREATE TABLE players ("
                + " uuid CHAR(36) NOT NULL PRIMARY KEY,"
                + " name VARCHAR(16) NOT NULL,"
                + " name_lower VARCHAR(16) NOT NULL,"
                + " first_join BIGINT NOT NULL,"
                + " last_seen BIGINT NOT NULL"
                + ")" + d.tableOptions(),
            "CREATE INDEX idx_players_name ON players (name_lower)",
            "CREATE TABLE economy_accounts ("
                + " uuid CHAR(36) NOT NULL PRIMARY KEY,"
                + " balance BIGINT NOT NULL DEFAULT 0,"
                // Last line of defence: the database itself refuses a negative balance.
                + " CONSTRAINT chk_balance_non_negative CHECK (balance >= 0)"
                + ")" + d.tableOptions(),
            "CREATE INDEX idx_economy_balance ON economy_accounts (balance)",
            "CREATE TABLE economy_transactions ("
                + " id " + d.autoIncrementPrimaryKey() + ","
                + " created_at BIGINT NOT NULL,"
                + " type VARCHAR(32) NOT NULL,"
                + " from_uuid CHAR(36) NULL,"
                + " to_uuid CHAR(36) NULL,"
                + " amount BIGINT NOT NULL,"
                + " note VARCHAR(128) NULL"
                + ")" + d.tableOptions(),
            "CREATE INDEX idx_economy_tx_from ON economy_transactions (from_uuid, id)",
            "CREATE INDEX idx_economy_tx_to ON economy_transactions (to_uuid, id)"
        ))
    );
}

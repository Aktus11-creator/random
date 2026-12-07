package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.core.db.Dialect;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

/** Plain SQL for the economy tables. Every method runs on the database thread with a caller's connection. */
public final class EconomyRepository {

    public record TopEntry(UUID uuid, String name, long balance) {
    }

    public record TxRecord(long id, long createdAt, TxType type, UUID from, String fromName, UUID to, String toName,
                           long amount, String note) {
    }

    private final Dialect dialect;

    public EconomyRepository(final Dialect dialect) {
        this.dialect = dialect;
    }

    /** Creates the account with {@code initial} cents if it does not exist. Returns true if it was created. */
    public boolean ensureAccount(final Connection c, final UUID uuid, final long initial) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
            dialect.insertIgnore("economy_accounts", List.of("uuid", "balance")))) {
            ps.setString(1, uuid.toString());
            ps.setLong(2, initial);
            return ps.executeUpdate() == 1;
        }
    }

    public OptionalLong balance(final Connection c, final UUID uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT balance FROM economy_accounts WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
            }
        }
    }

    /**
     * Adds {@code delta} only if the result stays within [0, max]. The check and the write are one statement,
     * so it is atomic. Returns false when the account is missing or the check fails.
     */
    public boolean addChecked(final Connection c, final UUID uuid, final long delta, final long max) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
            "UPDATE economy_accounts SET balance = balance + ? WHERE uuid = ? AND balance + ? >= 0 AND balance + ? <= ?")) {
            ps.setLong(1, delta);
            ps.setString(2, uuid.toString());
            ps.setLong(3, delta);
            ps.setLong(4, delta);
            ps.setLong(5, max);
            return ps.executeUpdate() == 1;
        }
    }

    /** Writes an absolute balance. Returns false when the account does not exist. */
    public boolean set(final Connection c, final UUID uuid, final long balance) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE economy_accounts SET balance = ? WHERE uuid = ?")) {
            ps.setLong(1, balance);
            ps.setString(2, uuid.toString());
            return ps.executeUpdate() == 1;
        }
    }

    public void insertTransaction(final Connection c, final long createdAt, final TxType type, final UUID from,
                                  final UUID to, final long amount, final String note) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
            "INSERT INTO economy_transactions (created_at, type, from_uuid, to_uuid, amount, note) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, createdAt);
            ps.setString(2, type.name());
            setUuid(ps, 3, from);
            setUuid(ps, 4, to);
            ps.setLong(5, amount);
            if (note == null) {
                ps.setNull(6, Types.VARCHAR);
            } else {
                ps.setString(6, note.length() > 128 ? note.substring(0, 128) : note);
            }
            ps.executeUpdate();
        }
    }

    public List<TopEntry> top(final Connection c, final int limit) throws SQLException {
        final List<TopEntry> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
            "SELECT a.uuid, a.balance, p.name FROM economy_accounts a LEFT JOIN players p ON p.uuid = a.uuid"
                + " ORDER BY a.balance DESC, a.uuid ASC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TopEntry(UUID.fromString(rs.getString(1)), rs.getString(3), rs.getLong(2)));
                }
            }
        }
        return out;
    }

    public List<TxRecord> history(final Connection c, final UUID uuid, final int limit) throws SQLException {
        final List<TxRecord> out = new ArrayList<>();
        // Two indexed queries merged by UNION are much faster than "from = ? OR to = ?" on big logs.
        final String sql = "SELECT t.id, t.created_at, t.type, t.from_uuid, pf.name, t.to_uuid, pt.name, t.amount, t.note"
            + " FROM economy_transactions t"
            + " LEFT JOIN players pf ON pf.uuid = t.from_uuid"
            + " LEFT JOIN players pt ON pt.uuid = t.to_uuid"
            + " WHERE t.id IN (SELECT id FROM (SELECT id FROM economy_transactions WHERE from_uuid = ? ORDER BY id DESC LIMIT ?) f"
            + " UNION SELECT id FROM (SELECT id FROM economy_transactions WHERE to_uuid = ? ORDER BY id DESC LIMIT ?) r)"
            + " ORDER BY t.id DESC LIMIT ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, limit);
            ps.setString(3, uuid.toString());
            ps.setInt(4, limit);
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    TxType type;
                    try {
                        type = TxType.valueOf(rs.getString(3));
                    } catch (final IllegalArgumentException unknown) {
                        continue;
                    }
                    out.add(new TxRecord(rs.getLong(1), rs.getLong(2), type, uuidOrNull(rs.getString(4)),
                        rs.getString(5), uuidOrNull(rs.getString(6)), rs.getString(7), rs.getLong(8), rs.getString(9)));
                }
            }
        }
        return out;
    }

    private static void setUuid(final PreparedStatement ps, final int index, final UUID uuid) throws SQLException {
        if (uuid == null) {
            ps.setNull(index, Types.CHAR);
        } else {
            ps.setString(index, uuid.toString());
        }
    }

    private static UUID uuidOrNull(final String s) {
        return s == null ? null : UUID.fromString(s);
    }
}

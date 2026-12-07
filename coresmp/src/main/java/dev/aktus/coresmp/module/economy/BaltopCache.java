package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.core.db.Database;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The balance leaderboard (online and offline players), rebuilt from the database on a timer. Readers get an
 * immutable snapshot, so it is safe from any thread and never blocks.
 */
public final class BaltopCache {

    public record Entry(int rank, UUID uuid, String name, long balance) {
    }

    private record Snapshot(List<Entry> entries, Map<UUID, Entry> byUuid, long updatedAt) {
    }

    private final Database db;
    private final EconomyRepository repo;
    private volatile Snapshot snapshot = new Snapshot(List.of(), Map.of(), 0);

    public BaltopCache(final Database db, final EconomyRepository repo) {
        this.db = db;
        this.repo = repo;
    }

    /** Rebuilds the leaderboard in the background. Pending balance changes are flushed first (same queue). */
    public CompletableFuture<Void> refresh(final EconomyService service, final int size) {
        return service.flush().thenCompose(ignored -> db.call(c -> repo.top(c, size))).thenAccept(rows -> {
            final List<Entry> entries = new ArrayList<>(rows.size());
            final Map<UUID, Entry> byUuid = new HashMap<>();
            int rank = 0;
            for (final EconomyRepository.TopEntry row : rows) {
                final String name = row.name() != null ? row.name() : row.uuid().toString().substring(0, 8);
                final Entry entry = new Entry(++rank, row.uuid(), name, row.balance());
                entries.add(entry);
                byUuid.put(row.uuid(), entry);
            }
            snapshot = new Snapshot(List.copyOf(entries), Map.copyOf(byUuid), System.currentTimeMillis());
        });
    }

    public List<Entry> entries() {
        return snapshot.entries();
    }

    /** 1-based rank, or 0 when not on the leaderboard. */
    public int rank(final UUID uuid) {
        final Entry entry = snapshot.byUuid().get(uuid);
        return entry == null ? 0 : entry.rank();
    }

    /** The balance as of the last refresh, if the player is on the leaderboard. */
    public OptionalLong balance(final UUID uuid) {
        final Entry entry = snapshot.byUuid().get(uuid);
        return entry == null ? OptionalLong.empty() : OptionalLong.of(entry.balance());
    }

    public long ageSeconds() {
        final long updated = snapshot.updatedAt();
        return updated == 0 ? 0 : (System.currentTimeMillis() - updated) / 1000;
    }
}

package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.core.db.Database;
import dev.aktus.coresmp.core.util.Money;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Balances and every way money moves. Contains no Bukkit code so it can be unit tested.
 *
 * <h2>Consistency model</h2>
 * <ul>
 *   <li><b>Loaded accounts</b> (online players) live in memory, and memory is the truth for them. Changes happen
 *   under {@link #lock}, so checks and updates are atomic and the answer is immediate (Vault needs that).
 *   A changed account is marked dirty and a flush is queued on the database thread. The flush writes the
 *   <em>absolute</em> current value of every dirty account, plus the pending log rows, in ONE transaction.
 *   Absolute writes always hold a real, non-negative state, so the order of writes never matters.</li>
 *   <li><b>Unloaded accounts</b> (offline players) are changed with conditional SQL on the database thread.</li>
 *   <li>Only the database thread loads accounts, and every operation that touches an unloaded account runs
 *   there too. So while such an operation runs, no account can become loaded behind its back. If an account
 *   became loaded between queueing and running, the operation switches to the in-memory rules.</li>
 *   <li>An operation that touches both kinds (e.g. paying an offline player) holds the lock while it runs one SQL
 *   transaction that changes the offline account, writes the new absolute values of the online accounts and
 *   logs the transfer. Memory is only changed after the commit. A crash can never apply half of it.</li>
 * </ul>
 */
public final class EconomyService {

    /** One side of a transfer: add {@code delta} cents (negative = take) to {@code account}. */
    public record Leg(UUID account, long delta) {
    }

    private record PendingLog(long createdAt, TxType type, UUID from, UUID to, long amount, String note) {
    }

    /** Mutable balance cell. Guarded by {@link #lock}. */
    private static final class Cell {
        long balance;

        Cell(final long balance) {
            this.balance = balance;
        }
    }

    private final Database db;
    private final EconomyRepository repo;
    private final Logger logger;
    private final Object lock = new Object();

    // All guarded by lock.
    private final Map<UUID, Cell> loaded = new HashMap<>();
    private final Map<UUID, Cell> dirty = new HashMap<>();
    private final List<PendingLog> pendingLogs = new ArrayList<>();
    private boolean flushQueued;

    private volatile long startingBalance;
    private volatile long maxBalance;

    public EconomyService(final Database db, final Logger logger, final long startingBalance, final long maxBalance) {
        this.db = db;
        this.repo = new EconomyRepository(db.dialect());
        this.logger = logger;
        configure(startingBalance, maxBalance);
    }

    public void configure(final long startingBalance, final long maxBalance) {
        if (startingBalance < 0 || maxBalance <= 0 || startingBalance > maxBalance) {
            throw new IllegalArgumentException("invalid starting/max balance");
        }
        this.startingBalance = startingBalance;
        this.maxBalance = maxBalance;
    }

    public EconomyRepository repository() {
        return repo;
    }

    public long maxBalance() {
        return maxBalance;
    }

    // ------------------------------------------------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------------------------------------------------

    /**
     * Database thread only, inside the player's load transaction. Creates the account on the first join and
     * returns what to do after the transaction commits (put the balance in memory).
     */
    public Runnable loadInTransaction(final Connection c, final UUID uuid) throws SQLException {
        final long now = System.currentTimeMillis();
        final long start = startingBalance;
        if (repo.ensureAccount(c, uuid, start) && start > 0) {
            repo.insertTransaction(c, now, TxType.STARTING_BALANCE, null, uuid, start, null);
        }
        final OptionalLong balance = repo.balance(c, uuid);
        return () -> {
            if (balance.isEmpty()) {
                return;
            }
            synchronized (lock) {
                if (loaded.containsKey(uuid)) {
                    return;
                }
                // A dirty cell that has not been flushed yet (only after a failed flush) is newer than the database.
                final Cell pending = dirty.get(uuid);
                loaded.put(uuid, pending != null ? pending : new Cell(balance.getAsLong()));
            }
        };
    }

    /** Loads an account outside the player load flow (e.g. after /reload). */
    public CompletableFuture<Void> load(final UUID uuid) {
        // The after-commit step must run on the database thread too: with thenAccept it could run on the
        // caller's thread after later SQL changed the account, and memory would start from a stale value.
        return db.supply(() -> {
            db.runTransaction(c -> loadInTransaction(c, uuid)).run();
            return null;
        });
    }

    /** Stops caching an account. Safe at any time: a pending flush still writes its last value. */
    public void unload(final UUID uuid) {
        synchronized (lock) {
            loaded.remove(uuid);
        }
    }

    public boolean isLoaded(final UUID uuid) {
        synchronized (lock) {
            return loaded.containsKey(uuid);
        }
    }

    /** Balance from memory only; empty for unloaded accounts. Never blocks on the database. */
    public OptionalLong cachedBalance(final UUID uuid) {
        synchronized (lock) {
            final Cell cell = loaded.get(uuid);
            return cell == null ? OptionalLong.empty() : OptionalLong.of(cell.balance);
        }
    }

    /** Current balance, from memory or the database. Empty if the account does not exist. */
    public CompletableFuture<OptionalLong> balance(final UUID uuid) {
        final OptionalLong cached = cachedBalance(uuid);
        if (cached.isPresent()) {
            return CompletableFuture.completedFuture(cached);
        }
        return db.call(c -> {
            final OptionalLong now = cachedBalance(uuid);
            return now.isPresent() ? now : repo.balance(c, uuid);
        });
    }

    public CompletableFuture<Boolean> hasAccount(final UUID uuid) {
        return balance(uuid).thenApply(OptionalLong::isPresent);
    }

    /** Creates an empty account (Vault createPlayerAccount). */
    public CompletableFuture<Boolean> createAccount(final UUID uuid) {
        return db.call(c -> repo.ensureAccount(c, uuid, 0));
    }

    // ------------------------------------------------------------------------------------------------------------
    // Operations
    // ------------------------------------------------------------------------------------------------------------

    public CompletableFuture<EconomyResult> deposit(final UUID account, final long amount, final TxType type,
                                                    final String note) {
        return transfer(List.of(new Leg(account, amount)), type, null, account, amount, note);
    }

    public CompletableFuture<EconomyResult> withdraw(final UUID account, final long amount, final TxType type,
                                                     final String note) {
        return transfer(List.of(new Leg(account, -amount)), type, account, null, amount, note);
    }

    public CompletableFuture<EconomyResult> pay(final UUID from, final UUID to, final long amount) {
        if (from.equals(to)) {
            return CompletableFuture.completedFuture(EconomyResult.fail(EconomyResult.Status.INVALID));
        }
        return transfer(List.of(new Leg(from, -amount), new Leg(to, amount)), TxType.PAY, from, to, amount, null);
    }

    /**
     * Moves money atomically: either every leg is applied or none. The result's balance is the first leg's
     * account balance afterwards.
     */
    public CompletableFuture<EconomyResult> transfer(final List<Leg> legs, final TxType type, final UUID from,
                                                     final UUID to, final long amount, final String note) {
        if (!valid(legs, amount)) {
            return CompletableFuture.completedFuture(EconomyResult.fail(EconomyResult.Status.INVALID));
        }
        final long now = System.currentTimeMillis();
        final PendingLog log = new PendingLog(now, type, from, to, amount, note);
        synchronized (lock) {
            if (allLoaded(legs)) {
                return CompletableFuture.completedFuture(applyInMemory(legs, log));
            }
        }
        return db.supply(() -> transferOnDatabaseThread(legs, log)).exceptionally(t -> {
            logger.log(Level.SEVERE, "Economy transfer failed", t);
            return EconomyResult.fail(EconomyResult.Status.ERROR);
        });
    }

    /** Sets a balance to an exact value (admin). */
    public CompletableFuture<EconomyResult> set(final UUID account, final long value, final String note) {
        if (value < 0 || value > maxBalance) {
            return CompletableFuture.completedFuture(EconomyResult.fail(
                value < 0 ? EconomyResult.Status.INVALID : EconomyResult.Status.MAX_BALANCE));
        }
        final PendingLog log = new PendingLog(System.currentTimeMillis(), TxType.ADMIN_SET, null, account, value, note);
        synchronized (lock) {
            final Cell cell = loaded.get(account);
            if (cell != null) {
                setInMemory(account, cell, value, log);
                return CompletableFuture.completedFuture(EconomyResult.success(value));
            }
        }
        return db.supply(() -> {
            synchronized (lock) {
                // Same lock section as the loaded check: see flushedBeforeSql.
                if (!flushedBeforeSql(List.of(account))) {
                    return EconomyResult.fail(EconomyResult.Status.ERROR);
                }
                final Cell cell = loaded.get(account);
                if (cell != null) {
                    setInMemory(account, cell, value, log);
                    return EconomyResult.success(value);
                }
            }
            // Not loaded, and only this thread can load it: plain SQL is safe without the lock.
            return db.runTransaction(c -> {
                repo.ensureAccount(c, account, 0);
                repo.set(c, account, value);
                insertLog(c, log);
                return EconomyResult.success(value);
            });
        }).exceptionally(t -> {
            logger.log(Level.SEVERE, "Economy set failed", t);
            return EconomyResult.fail(EconomyResult.Status.ERROR);
        });
    }

    /** Queues a flush of all dirty accounts. Call periodically and on shutdown (before closing the database). */
    public CompletableFuture<Void> flush() {
        synchronized (lock) {
            flushQueued = true;
        }
        return db.supply(() -> {
            flushNow();
            return null;
        });
    }

    // ------------------------------------------------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------------------------------------------------

    private boolean valid(final List<Leg> legs, final long amount) {
        if (legs.isEmpty() || amount <= 0 || amount > Money.MAX_INPUT) {
            return false;
        }
        final Set<UUID> seen = new HashSet<>();
        for (final Leg leg : legs) {
            if (leg.delta() == 0 || Math.abs(leg.delta()) > Money.MAX_INPUT || !seen.add(leg.account())) {
                return false;
            }
        }
        return true;
    }

    /** Caller holds the lock. */
    private boolean allLoaded(final List<Leg> legs) {
        for (final Leg leg : legs) {
            if (!loaded.containsKey(leg.account())) {
                return false;
            }
        }
        return true;
    }

    /** Caller holds the lock and has checked that every leg is loaded. */
    private EconomyResult applyInMemory(final List<Leg> legs, final PendingLog log) {
        final EconomyResult.Status problem = checkInMemory(legs);
        if (problem != null) {
            return EconomyResult.fail(problem);
        }
        for (final Leg leg : legs) {
            final Cell cell = loaded.get(leg.account());
            cell.balance += leg.delta();
            dirty.put(leg.account(), cell);
        }
        pendingLogs.add(log);
        queueFlush();
        return EconomyResult.success(loaded.get(legs.getFirst().account()).balance);
    }

    /** Caller holds the lock. Returns null when every loaded leg can be applied. */
    private EconomyResult.Status checkInMemory(final List<Leg> legs) {
        final long max = maxBalance;
        for (final Leg leg : legs) {
            final Cell cell = loaded.get(leg.account());
            if (cell == null) {
                continue;
            }
            final long next = cell.balance + leg.delta(); // both bounded far below overflow
            if (next < 0) {
                return EconomyResult.Status.INSUFFICIENT_FUNDS;
            }
            if (leg.delta() > 0 && next > max) {
                return EconomyResult.Status.MAX_BALANCE;
            }
        }
        return null;
    }

    /** Caller holds the lock. */
    private void setInMemory(final UUID account, final Cell cell, final long value, final PendingLog log) {
        cell.balance = value;
        dirty.put(account, cell);
        pendingLogs.add(log);
        queueFlush();
    }

    /** Caller holds the lock. */
    private void queueFlush() {
        if (flushQueued) {
            return;
        }
        flushQueued = true;
        try {
            db.supply(() -> {
                flushNow();
                return null;
            });
        } catch (final java.util.concurrent.RejectedExecutionException shuttingDown) {
            flushQueued = false;
            logger.severe("Database is closed; a balance change could not be queued for saving.");
        }
    }

    /** Thrown inside a transaction to roll it back with a business reason. */
    private static final class Rejected extends RuntimeException {
        final EconomyResult.Status status;

        Rejected(final EconomyResult.Status status) {
            super(status.name(), null, false, false);
            this.status = status;
        }
    }

    /** Database thread only. */
    private EconomyResult transferOnDatabaseThread(final List<Leg> legs, final PendingLog log) {
        synchronized (lock) {
            // Same lock section as the loaded check: see flushedBeforeSql.
            if (!flushedBeforeSql(legs.stream().map(Leg::account).toList())) {
                return EconomyResult.fail(EconomyResult.Status.ERROR);
            }
            if (allLoaded(legs)) {
                // Every account became loaded while this was queued: plain in-memory rules.
                return applyInMemory(legs, log);
            }
            final List<Leg> memoryLegs = new ArrayList<>();
            for (final Leg leg : legs) {
                if (loaded.containsKey(leg.account())) {
                    memoryLegs.add(leg);
                }
            }
            if (!memoryLegs.isEmpty()) {
                // Mixed: hold the lock through the SQL so the online accounts cannot change meanwhile.
                return runSqlTransfer(legs, memoryLegs, log);
            }
        }
        // Nothing is loaded, and only this thread can load accounts: no lock needed.
        return runSqlTransfer(legs, List.of(), log);
    }

    /** Database thread only. When memoryLegs is not empty the caller holds the lock. */
    private EconomyResult runSqlTransfer(final List<Leg> legs, final List<Leg> memoryLegs, final PendingLog log) {
        final EconomyResult.Status problem = checkInMemory(memoryLegs);
        if (problem != null) {
            return EconomyResult.fail(problem);
        }
        final long max = maxBalance;
        final Map<UUID, Long> newMemoryBalances = new HashMap<>();
        for (final Leg leg : memoryLegs) {
            newMemoryBalances.put(leg.account(), loaded.get(leg.account()).balance + leg.delta());
        }
        final long firstBalance;
        try {
            firstBalance = db.runTransaction(c -> {
                for (final Leg leg : legs) {
                    final Long memoryValue = newMemoryBalances.get(leg.account());
                    if (memoryValue != null) {
                        if (!repo.set(c, leg.account(), memoryValue)) {
                            throw new Rejected(EconomyResult.Status.NO_ACCOUNT);
                        }
                        continue;
                    }
                    if (leg.delta() > 0) {
                        repo.ensureAccount(c, leg.account(), 0);
                    }
                    if (!repo.addChecked(c, leg.account(), leg.delta(), max)) {
                        final OptionalLong existing = repo.balance(c, leg.account());
                        if (existing.isEmpty()) {
                            throw new Rejected(EconomyResult.Status.NO_ACCOUNT);
                        }
                        throw new Rejected(leg.delta() < 0
                            ? EconomyResult.Status.INSUFFICIENT_FUNDS : EconomyResult.Status.MAX_BALANCE);
                    }
                }
                insertLog(c, log);
                final UUID first = legs.getFirst().account();
                final Long memoryFirst = newMemoryBalances.get(first);
                return memoryFirst != null ? memoryFirst : repo.balance(c, first).orElse(0);
            });
        } catch (final Rejected rejected) {
            return EconomyResult.fail(rejected.status);
        }
        // Committed: now mirror the online accounts. We still hold the lock if there are any.
        for (final Map.Entry<UUID, Long> entry : newMemoryBalances.entrySet()) {
            loaded.get(entry.getKey()).balance = entry.getValue();
        }
        return EconomyResult.success(firstBalance);
    }

    /**
     * Database thread only. An account that is dirty but no longer loaded (changed in memory, then unloaded
     * before its flush ran, or after a failed flush) has a newer balance in memory than in the database. SQL must not run on such an account, or a later flush
     * would overwrite the SQL result with the older value. So write those first; returns false if that fails.
     * Loaded accounts may be dirty at any time: the SQL path never reads them from the database.
     */
    private boolean flushedBeforeSql(final List<UUID> accounts) {
        // Caller holds the lock, and must keep holding it while it decides between the memory and SQL paths.
        // Otherwise another thread could change an account in memory (marking it dirty) and unload it in
        // between, and the SQL path would work on a stale database value that a later flush overwrites.
        // Once unloaded and clean, an account stays clean: only loaded accounts are changed in memory, and only
        // this (database) thread loads accounts.
        if (!hasUnloadedDirty(accounts)) {
            return true;
        }
        flushNow(); // re-entrant; SQL under the lock, but this only happens right after an unload
        return !hasUnloadedDirty(accounts);
    }

    /** Caller holds the lock. */
    private boolean hasUnloadedDirty(final List<UUID> accounts) {
        for (final UUID uuid : accounts) {
            if (dirty.containsKey(uuid) && !loaded.containsKey(uuid)) {
                return true;
            }
        }
        return false;
    }

    /** Database thread only. */
    private void flushNow() {
        final Map<UUID, Long> balances = new HashMap<>();
        final List<PendingLog> logs;
        synchronized (lock) {
            flushQueued = false;
            if (dirty.isEmpty() && pendingLogs.isEmpty()) {
                return;
            }
            for (final Map.Entry<UUID, Cell> entry : dirty.entrySet()) {
                balances.put(entry.getKey(), entry.getValue().balance);
            }
            logs = new ArrayList<>(pendingLogs);
            dirty.clear();
            pendingLogs.clear();
        }
        try {
            db.runTransaction(c -> {
                for (final Map.Entry<UUID, Long> entry : balances.entrySet()) {
                    if (!repo.set(c, entry.getKey(), entry.getValue())) {
                        // Loaded accounts always have a row; recreate it rather than lose money.
                        repo.ensureAccount(c, entry.getKey(), entry.getValue());
                    }
                }
                for (final PendingLog log : logs) {
                    insertLog(c, log);
                }
                return null;
            });
        } catch (final RuntimeException e) {
            logger.log(Level.SEVERE, "Could not save balances; will retry on the next flush", e);
            synchronized (lock) {
                for (final UUID uuid : balances.keySet()) {
                    // Keep the newest value: re-mark only if nothing newer is already waiting.
                    if (!dirty.containsKey(uuid)) {
                        final Cell cell = loaded.get(uuid);
                        dirty.put(uuid, cell != null ? cell : new Cell(balances.get(uuid)));
                    }
                }
                pendingLogs.addAll(0, logs);
            }
        }
    }

    private void insertLog(final Connection c, final PendingLog log) throws SQLException {
        repo.insertTransaction(c, log.createdAt(), log.type(), log.from(), log.to(), log.amount(), log.note());
    }
}

package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.core.db.Database;
import dev.aktus.coresmp.core.db.Schema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomyServiceTest {

    private static final long START = 100_00;
    private static final long MAX = 1_000_000_00;

    @TempDir
    Path dir;

    private Database db;
    private EconomyService eco;

    @BeforeEach
    void setUp() {
        db = new Database(Database.Settings.sqlite(dir.resolve("test.db")), Logger.getLogger("test"));
        db.migrate(Schema.MIGRATIONS);
        eco = new EconomyService(db, Logger.getLogger("test"), START, MAX);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    private UUID online() {
        final UUID uuid = UUID.randomUUID();
        eco.load(uuid).join();
        assertTrue(eco.isLoaded(uuid));
        return uuid;
    }

    /** A player who joined once and is now offline. */
    private UUID offline() {
        final UUID uuid = online();
        eco.unload(uuid);
        return uuid;
    }

    private long dbBalance(final UUID uuid) {
        eco.flush().join();
        return db.call(c -> eco.repository().balance(c, uuid)).join().orElseThrow();
    }

    private long balance(final UUID uuid) {
        return eco.balance(uuid).join().orElseThrow();
    }

    private int logCount() {
        eco.flush().join();
        return db.call(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM economy_transactions");
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }).join();
    }

    @Test
    void firstLoadGivesStartingBalanceOnce() {
        final UUID a = online();
        assertEquals(START, balance(a));
        eco.unload(a);
        eco.load(a).join();
        assertEquals(START, balance(a));
        assertEquals(START, dbBalance(a));
        assertEquals(1, logCount());
    }

    @Test
    void onlinePaymentIsImmediateAndPersisted() {
        final UUID a = online();
        final UUID b = online();
        final EconomyResult result = eco.pay(a, b, 40_00).join();
        assertTrue(result.success());
        assertEquals(60_00, result.balance());
        assertEquals(140_00, balance(b));
        assertEquals(60_00, dbBalance(a));
        assertEquals(140_00, dbBalance(b));
    }

    @Test
    void cannotOverdraw() {
        final UUID a = online();
        final UUID b = online();
        assertEquals(EconomyResult.Status.INSUFFICIENT_FUNDS, eco.pay(a, b, START + 1).join().status());
        assertEquals(START, balance(a));
        assertEquals(START, balance(b));
        assertTrue(eco.pay(a, b, START).join().success());
        assertEquals(0, balance(a));
    }

    @Test
    void rejectsInvalidRequests() {
        final UUID a = online();
        assertEquals(EconomyResult.Status.INVALID, eco.pay(a, a, 1).join().status());
        assertEquals(EconomyResult.Status.INVALID, eco.pay(a, online(), 0).join().status());
        assertEquals(EconomyResult.Status.INVALID, eco.pay(a, online(), -5).join().status());
        assertEquals(EconomyResult.Status.INVALID, eco.set(a, -1, null).join().status());
        assertEquals(START, balance(a));
    }

    @Test
    void payingAnOfflinePlayerIsOneTransaction() {
        final UUID a = online();
        final UUID b = offline();
        assertTrue(eco.pay(a, b, 25_00).join().success());
        assertEquals(75_00, balance(a));
        assertEquals(125_00, balance(b));
        // The online payer's new balance was written in the same SQL transaction, before any flush.
        assertEquals(75_00, db.call(c -> eco.repository().balance(c, a)).join().orElseThrow());
    }

    @Test
    void offlinePayerIsCheckedInSql() {
        final UUID a = offline();
        final UUID b = online();
        assertEquals(EconomyResult.Status.INSUFFICIENT_FUNDS, eco.pay(a, b, START + 1).join().status());
        assertTrue(eco.pay(a, b, START).join().success());
        assertEquals(0, balance(a));
        assertEquals(2 * START, balance(b));
    }

    @Test
    void offlineToOffline() {
        final UUID a = offline();
        final UUID b = offline();
        assertTrue(eco.pay(a, b, 10_00).join().success());
        assertEquals(90_00, dbBalance(a));
        assertEquals(110_00, dbBalance(b));
    }

    @Test
    void unknownAccountsCannotPay() {
        final UUID ghost = UUID.randomUUID();
        final UUID b = online();
        assertEquals(EconomyResult.Status.NO_ACCOUNT, eco.pay(ghost, b, 1).join().status());
        assertEquals(START, balance(b));
        assertEquals(OptionalLong.empty(), eco.balance(ghost).join());
    }

    @Test
    void depositCreatesMissingAccount() {
        final UUID ghost = UUID.randomUUID();
        assertTrue(eco.deposit(ghost, 5_00, TxType.ADMIN_GIVE, null).join().success());
        assertEquals(5_00, balance(ghost));
    }

    @Test
    void maxBalanceIsEnforcedOnlineAndOffline() {
        final UUID a = online();
        final UUID b = offline();
        assertEquals(EconomyResult.Status.MAX_BALANCE,
            eco.deposit(a, MAX - START + 1, TxType.ADMIN_GIVE, null).join().status());
        assertEquals(EconomyResult.Status.MAX_BALANCE,
            eco.deposit(b, MAX - START + 1, TxType.ADMIN_GIVE, null).join().status());
        assertTrue(eco.deposit(a, MAX - START, TxType.ADMIN_GIVE, null).join().success());
        assertEquals(MAX, balance(a));
        assertEquals(START, balance(b));
    }

    @Test
    void setWorksOnlineAndOffline() {
        final UUID a = online();
        final UUID b = offline();
        assertTrue(eco.set(a, 7_77, null).join().success());
        assertTrue(eco.set(b, 0, null).join().success());
        assertEquals(7_77, dbBalance(a));
        assertEquals(0, dbBalance(b));
        assertEquals(EconomyResult.Status.MAX_BALANCE, eco.set(a, MAX + 1, null).join().status());
    }

    @Test
    void operationQueuedBeforeLoadIsNotLost() {
        final UUID a = offline();
        // Queue an SQL withdraw, then a load, without waiting: the load must see the withdraw.
        final CompletableFuture<EconomyResult> withdraw = eco.withdraw(a, 30_00, TxType.PLUGIN_WITHDRAW, null);
        final CompletableFuture<Void> load = eco.load(a);
        assertTrue(withdraw.join().success());
        load.join();
        assertEquals(70_00, eco.cachedBalance(a).orElseThrow());
    }

    @RepeatedTest(20)
    void operationQueuedRightAfterLoadUsesMemory() {
        final UUID a = offline();
        final CompletableFuture<Void> load = eco.load(a);
        final CompletableFuture<EconomyResult> withdraw = eco.withdraw(a, 30_00, TxType.PLUGIN_WITHDRAW, null);
        load.join();
        assertTrue(withdraw.join().success());
        assertEquals(70_00, eco.cachedBalance(a).orElseThrow());
        assertEquals(70_00, dbBalance(a));
    }

    @Test
    void unloadWithPendingChangesKeepsThem() {
        final UUID a = online();
        final UUID b = online();
        assertTrue(eco.pay(a, b, 1_00).join().success());
        eco.unload(a);
        eco.unload(b);
        assertEquals(99_00, balance(a));
        assertEquals(101_00, balance(b));
        eco.load(a).join();
        assertEquals(99_00, eco.cachedBalance(a).orElseThrow());
    }

    /**
     * Many threads move money between online and offline accounts while accounts are loaded and unloaded at
     * random. Money must never be created or destroyed, nothing may go negative, and memory must match the
     * database at the end.
     */
    @RepeatedTest(5)
    void concurrentChaosConservesMoney() throws Exception {
        final List<UUID> accounts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            accounts.add(i % 2 == 0 ? online() : offline());
        }
        final long total = START * accounts.size();
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        final List<CompletableFuture<EconomyResult>> results = new ArrayList<>();
        final List<CompletableFuture<?>> churn = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            final int n = i;
            pool.submit(() -> {
                final ThreadLocalRandom r = ThreadLocalRandom.current();
                final UUID from = accounts.get(r.nextInt(accounts.size()));
                UUID to = accounts.get(r.nextInt(accounts.size()));
                while (to.equals(from)) {
                    to = accounts.get(r.nextInt(accounts.size()));
                }
                final CompletableFuture<EconomyResult> f = eco.pay(from, to, 1 + r.nextLong(60_00));
                synchronized (results) {
                    results.add(f);
                }
                if (n % 25 == 0) {
                    final UUID who = accounts.get(r.nextInt(accounts.size()));
                    if (r.nextBoolean()) {
                        eco.unload(who);
                    } else {
                        synchronized (churn) {
                            churn.add(eco.load(who));
                        }
                    }
                }
            });
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
        int ok = 0;
        for (final CompletableFuture<EconomyResult> f : results) {
            final EconomyResult result = f.get(30, TimeUnit.SECONDS);
            assertFalse(result.status() == EconomyResult.Status.ERROR, "no internal errors");
            if (result.success()) {
                ok++;
                assertTrue(result.balance() >= 0);
            }
        }
        for (final CompletableFuture<?> f : churn) {
            f.get(30, TimeUnit.SECONDS);
        }
        assertTrue(ok > 100, "a fair number of payments succeeded: " + ok);

        long memoryTotal = 0;
        long dbTotal = 0;
        for (final UUID uuid : accounts) {
            final long now = balance(uuid);
            final long stored = dbBalance(uuid);
            assertTrue(now >= 0);
            assertEquals(now, stored, "memory and database agree");
            memoryTotal += now;
            dbTotal += stored;
        }
        assertEquals(total, memoryTotal);
        assertEquals(total, dbTotal);
        assertEquals(accounts.size() / 2 + accounts.size() - accounts.size() / 2 + ok, logCount(),
            "one log row per starting balance and per successful payment");
    }
}

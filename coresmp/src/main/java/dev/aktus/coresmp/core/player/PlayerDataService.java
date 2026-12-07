package dev.aktus.coresmp.core.player;

import dev.aktus.coresmp.core.db.Database;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.scheduler.Tasks;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads every player's data before they join (in the async pre-login event, where blocking is allowed) and
 * forgets it when they leave. Modules plug in with {@link #addLoadHook} / {@link #addUnloadHook}.
 */
public final class PlayerDataService implements Listener {

    private final Database db;
    private final Tasks tasks;
    private final Messages messages;
    private final Logger logger;
    private final List<PlayerLoadHook> loadHooks = new CopyOnWriteArrayList<>();
    private final List<Consumer<UUID>> unloadHooks = new CopyOnWriteArrayList<>();
    private final Map<UUID, PlayerRecord> cache = new ConcurrentHashMap<>();

    public PlayerDataService(final Database db, final Tasks tasks, final Messages messages, final Logger logger) {
        this.db = db;
        this.tasks = tasks;
        this.messages = messages;
        this.logger = logger;
    }

    public void addLoadHook(final PlayerLoadHook hook) {
        loadHooks.add(hook);
    }

    /** Called on the main thread once a player has left (and not come straight back). */
    public void addUnloadHook(final Consumer<UUID> hook) {
        unloadHooks.add(hook);
    }

    public Optional<PlayerRecord> cached(final UUID uuid) {
        return Optional.ofNullable(cache.get(uuid));
    }

    /** Loads (and creates on first join) a player's data and runs every module's load hook. */
    public CompletableFuture<PlayerRecord> load(final UUID uuid, final String name) {
        return db.supply(() -> {
            final List<Runnable> afterCommit = new ArrayList<>();
            final PlayerRecord record = db.runTransaction(c -> {
                afterCommit.clear(); // in case a driver retried the lambda
                final PlayerRecord row = upsert(c, uuid, name);
                for (final PlayerLoadHook hook : loadHooks) {
                    final Runnable after = hook.load(c, row);
                    if (after != null) {
                        afterCommit.add(after);
                    }
                }
                return row;
            });
            afterCommit.forEach(Runnable::run);
            cache.put(uuid, record);
            return record;
        });
    }

    /** Loads everyone already online, e.g. after the plugin was enabled while players were on. */
    public void loadOnlinePlayers() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            load(player.getUniqueId(), player.getName()).exceptionally(t -> {
                logger.log(Level.SEVERE, "Could not load data of " + player.getName(), t);
                return null;
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(final AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            load(event.getUniqueId(), event.getName()).get(15, TimeUnit.SECONDS);
        } catch (final Exception e) {
            logger.log(Level.SEVERE, "Could not load data of " + event.getName() + "; refusing the login", e);
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, messages.get("general.data-load-failed"));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(final PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        if (!cache.containsKey(player.getUniqueId())) {
            // Normally loaded in pre-login; this covers plugin reloads and races with a quick re-login.
            load(player.getUniqueId(), player.getName()).exceptionally(t -> {
                logger.log(Level.SEVERE, "Could not load data of " + player.getName(), t);
                return null;
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(final PlayerQuitEvent event) {
        final UUID uuid = event.getPlayer().getUniqueId();
        final long now = System.currentTimeMillis();
        db.call(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE players SET last_seen = ? WHERE uuid = ?")) {
                ps.setLong(1, now);
                ps.setString(2, uuid.toString());
                ps.executeUpdate();
            }
            return null;
        }).exceptionally(t -> {
            logger.log(Level.WARNING, "Could not save last_seen", t);
            return null;
        });
        // One tick later, so a duplicate login that kicked this session keeps its freshly loaded data.
        tasks.later(() -> {
            if (Bukkit.getPlayer(uuid) == null) {
                cache.remove(uuid);
                for (final Consumer<UUID> hook : unloadHooks) {
                    hook.accept(uuid);
                }
            }
        }, 1L);
    }

    /**
     * Finds a player who has joined before by name: online players first, then the most recently seen
     * player with that name.
     */
    public CompletableFuture<Optional<PlayerRecord>> find(final String name) {
        final Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            final PlayerRecord cached = cache.get(online.getUniqueId());
            if (cached != null) {
                return CompletableFuture.completedFuture(Optional.of(cached));
            }
        }
        if (name.length() > 16) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return db.call(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                "SELECT uuid, name, first_join, last_seen FROM players WHERE name_lower = ? ORDER BY last_seen DESC LIMIT 1")) {
                ps.setString(1, name.toLowerCase(Locale.ROOT));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new PlayerRecord(UUID.fromString(rs.getString(1)), rs.getString(2),
                        rs.getLong(3), rs.getLong(4), false));
                }
            }
        });
    }

    private PlayerRecord upsert(final Connection c, final UUID uuid, final String rawName) throws SQLException {
        final String name = rawName.length() > 16 ? rawName.substring(0, 16) : rawName;
        final long now = System.currentTimeMillis();
        long firstSeen = now;
        boolean exists = false;
        try (PreparedStatement ps = c.prepareStatement("SELECT first_join FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    exists = true;
                    firstSeen = rs.getLong(1);
                }
            }
        }
        final String sql = exists
            ? "UPDATE players SET name = ?, name_lower = ?, last_seen = ? WHERE uuid = ?"
            : "INSERT INTO players (name, name_lower, last_seen, uuid, first_join) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, name.toLowerCase(Locale.ROOT));
            ps.setLong(3, now);
            ps.setString(4, uuid.toString());
            if (!exists) {
                ps.setLong(5, now);
            }
            ps.executeUpdate();
        }
        return new PlayerRecord(uuid, name, firstSeen, now, !exists);
    }
}

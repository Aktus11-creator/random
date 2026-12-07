package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.CoreSMP;
import dev.aktus.coresmp.core.config.CoreConfig;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.module.Module;
import dev.aktus.coresmp.module.economy.menu.BaltopMenu;
import dev.aktus.coresmp.module.economy.menu.HistoryMenu;
import dev.aktus.coresmp.module.economy.menu.WalletMenu;
import dev.aktus.coresmp.module.economy.vault.VaultBridge;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Wallet, payments, leaderboard, admin commands, Vault provider. */
public final class EconomyModule implements Module {

    public static final String PERM_BALANCE = "coresmp.economy.balance";
    public static final String PERM_BALANCE_OTHERS = "coresmp.economy.balance.others";
    public static final String PERM_BALTOP = "coresmp.economy.baltop";
    public static final String PERM_PAY = "coresmp.economy.pay";
    public static final String PERM_ADMIN = "coresmp.economy.admin";

    private final CoreSMP plugin;
    private EconomyService service;
    private BaltopCache baltop;
    private PayFlow payFlow;
    private BukkitTask baltopTask;
    private BukkitTask flushTask;
    private AutoCloseable vaultHook;

    // Settings (re-read on reload)
    private String symbol;
    private boolean symbolAfter;
    private String nameSingular;
    private String namePlural;
    private long minPay;
    private int baltopRefreshSeconds;
    private int baltopSize;
    private int historySize;

    public EconomyModule(final CoreSMP plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "economy";
    }

    @Override
    public void enable() {
        readSettings();
        final CoreConfig config = plugin.coreConfig();
        service = new EconomyService(plugin.database(), plugin.getLogger(),
            config.money("economy.starting-balance", 0), maxBalance());
        baltop = new BaltopCache(plugin.database(), service.repository());
        payFlow = new PayFlow(this);

        plugin.players().addLoadHook((connection, player) -> service.loadInTransaction(connection, player.uuid()));
        plugin.players().addUnloadHook(service::unload);

        scheduleBaltop();
        // Flushes are queued on every change; this timer only retries after a database hiccup.
        flushTask = plugin.tasks().timer(() -> service.flush(), 100L, 100L);

        if (config.raw().getBoolean("economy.vault.enabled", true)
            && Bukkit.getPluginManager().getPlugin("Vault") != null) {
            try {
                vaultHook = VaultBridge.register(this, config.raw().getString("economy.vault.priority", "High"));
                plugin.getLogger().info("Registered as the Vault economy provider.");
            } catch (final Throwable t) {
                plugin.getLogger().log(Level.WARNING, "Could not hook into Vault", t);
            }
        }
    }

    @Override
    public void disable() {
        if (baltopTask != null) {
            baltopTask.cancel();
        }
        if (flushTask != null) {
            flushTask.cancel();
        }
        if (vaultHook != null) {
            try {
                vaultHook.close();
            } catch (final Exception e) {
                plugin.getLogger().log(Level.WARNING, "Could not unregister from Vault", e);
            }
        }
        if (service != null) {
            try {
                service.flush().get(15, TimeUnit.SECONDS);
            } catch (final Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Could not save balances on shutdown", e);
            }
        }
    }

    @Override
    public void reload() {
        readSettings();
        service.configure(plugin.coreConfig().money("economy.starting-balance", 0), maxBalance());
        scheduleBaltop();
    }

    @Override
    public void registerCommands(final Commands commands) {
        new EconomyCommands(this).register(commands);
    }

    private long maxBalance() {
        return Math.max(1, plugin.coreConfig().money("economy.max-balance", 10_000_000_000_00L));
    }

    private void readSettings() {
        final var cfg = plugin.coreConfig().raw();
        symbol = cfg.getString("economy.currency.symbol", "$");
        symbolAfter = cfg.getBoolean("economy.currency.symbol-after", false);
        nameSingular = cfg.getString("economy.currency.name-singular", "Dollar");
        namePlural = cfg.getString("economy.currency.name-plural", "Dollars");
        minPay = Math.max(1, plugin.coreConfig().money("economy.pay.min-amount", 1));
        baltopRefreshSeconds = Math.max(10, cfg.getInt("economy.baltop.refresh-seconds", 60));
        baltopSize = Math.clamp(cfg.getInt("economy.baltop.size", 100), 10, 10_000);
        historySize = Math.clamp(cfg.getInt("economy.history.size", 90), 9, 1_000);
    }

    private void scheduleBaltop() {
        if (baltopTask != null) {
            baltopTask.cancel();
        }
        final long period = baltopRefreshSeconds * 20L;
        baltopTask = plugin.tasks().timer(() -> baltop.refresh(service, baltopSize).exceptionally(t -> {
            plugin.getLogger().log(Level.WARNING, "Could not refresh the balance leaderboard", t);
            return null;
        }), 20L, period);
    }

    // ---- helpers for menus, commands and hooks ------------------------------------------------------------------

    /** "$1,234.56" or "1,234.56$" as configured. */
    public String format(final long cents) {
        final String number = dev.aktus.coresmp.core.util.Money.format(Math.abs(cents));
        final String sign = cents < 0 ? "-" : "";
        return symbolAfter ? sign + number + symbol : sign + symbol + number;
    }

    /** Text for a failed operation, from economy.reasons in messages.yml. */
    public String reason(final EconomyResult.Status status) {
        final String key = switch (status) {
            case INSUFFICIENT_FUNDS -> "insufficient-funds";
            case MAX_BALANCE -> "max-balance";
            case NO_ACCOUNT -> "no-account";
            default -> "error";
        };
        return plugin.messages().string("economy.reasons." + key);
    }

    public String typeName(final TxType type) {
        return plugin.messages().string("economy.history.types." + type.name().toUpperCase(Locale.ROOT));
    }

    public void openWallet(final Player player) {
        plugin.tasks().then(service.balance(player.getUniqueId()), balance -> {
            if (player.isOnline()) {
                new WalletMenu(this, player, balance.orElse(0)).open();
            }
        }, error -> plugin.messages().send(player, "general.internal-error"));
    }

    public void openBaltop(final Player player, final Runnable back) {
        final BaltopMenu menu = new BaltopMenu(this, player);
        if (back != null) {
            menu.backTo(back);
        }
        menu.open();
    }

    public void openHistory(final Player player, final Runnable back) {
        plugin.tasks().then(
            plugin.database().call(c -> service.repository().history(c, player.getUniqueId(), historySize)),
            records -> {
                if (!player.isOnline()) {
                    return;
                }
                final HistoryMenu menu = new HistoryMenu(this, player, records);
                if (back != null) {
                    menu.backTo(back);
                }
                menu.open();
            },
            error -> plugin.messages().send(player, "general.internal-error"));
    }

    public void openPay(final Player player) {
        payFlow.open(player, null, "", null);
    }

    public CoreSMP plugin() {
        return plugin;
    }

    public Messages messages() {
        return plugin.messages();
    }

    public EconomyService service() {
        return service;
    }

    public BaltopCache baltop() {
        return baltop;
    }

    public long minPay() {
        return minPay;
    }

    public String nameSingular() {
        return nameSingular;
    }

    public String namePlural() {
        return namePlural;
    }
}

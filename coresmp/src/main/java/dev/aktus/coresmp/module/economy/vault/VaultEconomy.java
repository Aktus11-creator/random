package dev.aktus.coresmp.module.economy.vault;

import dev.aktus.coresmp.core.player.PlayerRecord;
import dev.aktus.coresmp.core.util.Money;
import dev.aktus.coresmp.module.economy.EconomyModule;
import dev.aktus.coresmp.module.economy.EconomyResult;
import dev.aktus.coresmp.module.economy.EconomyService;
import dev.aktus.coresmp.module.economy.TxType;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The Vault (and VaultUnlocked legacy) economy API on top of {@link EconomyService}.
 *
 * <p>Vault is synchronous. For online players every call is answered from memory instantly. For offline
 * players the call waits for the database (normally a few milliseconds, at most {@link #TIMEOUT_SECONDS}).
 * Amounts are converted from double to whole cents, rounding half-up.</p>
 */
final class VaultEconomy implements Economy {

    private static final long TIMEOUT_SECONDS = 5;

    private final EconomyModule economy;

    VaultEconomy(final EconomyModule economy) {
        this.economy = economy;
    }

    private EconomyService service() {
        return economy.service();
    }

    private <T> T await(final CompletableFuture<T> future, final T fallback) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return fallback;
        } catch (final Exception e) {
            economy.plugin().getLogger().log(Level.WARNING, "Vault economy call failed", e);
            return fallback;
        }
    }

    private UUID resolve(final String name) {
        final Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        final Optional<PlayerRecord> found = await(economy.plugin().players().find(name), Optional.empty());
        return found.map(PlayerRecord::uuid).orElse(null);
    }

    private long balanceCents(final UUID uuid) {
        if (uuid == null) {
            return 0;
        }
        final OptionalLong cached = service().cachedBalance(uuid);
        if (cached.isPresent()) {
            return cached.getAsLong();
        }
        return await(service().balance(uuid), OptionalLong.empty()).orElse(0);
    }

    private EconomyResponse change(final UUID uuid, final double amount, final boolean deposit) {
        if (uuid == null) {
            return new EconomyResponse(amount, 0, EconomyResponse.ResponseType.FAILURE, "Unknown player");
        }
        final long cents;
        try {
            cents = Money.fromDouble(amount);
        } catch (final IllegalArgumentException e) {
            return new EconomyResponse(amount, Money.toDouble(balanceCents(uuid)),
                EconomyResponse.ResponseType.FAILURE, "Invalid amount");
        }
        if (cents == 0) {
            return new EconomyResponse(0, Money.toDouble(balanceCents(uuid)), EconomyResponse.ResponseType.SUCCESS, null);
        }
        final CompletableFuture<EconomyResult> future = deposit
            ? service().deposit(uuid, cents, TxType.PLUGIN_DEPOSIT, null)
            : service().withdraw(uuid, cents, TxType.PLUGIN_WITHDRAW, null);
        final EconomyResult result = await(future, EconomyResult.fail(EconomyResult.Status.ERROR));
        if (result.success()) {
            return new EconomyResponse(Money.toDouble(cents), Money.toDouble(result.balance()),
                EconomyResponse.ResponseType.SUCCESS, null);
        }
        return new EconomyResponse(Money.toDouble(cents), Money.toDouble(balanceCents(uuid)),
            EconomyResponse.ResponseType.FAILURE, economy.reason(result.status()));
    }

    private static UUID uuid(final OfflinePlayer player) {
        return player == null ? null : player.getUniqueId();
    }

    // ---- general ----------------------------------------------------------------------------------------------

    @Override
    public boolean isEnabled() {
        return economy.plugin().isEnabled();
    }

    @Override
    public String getName() {
        return "CoreSMP";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 2;
    }

    @Override
    public String format(final double amount) {
        try {
            final long cents = Money.fromDouble(Math.abs(amount));
            return economy.format(amount < 0 ? -cents : cents);
        } catch (final IllegalArgumentException e) {
            return String.valueOf(amount);
        }
    }

    @Override
    public String currencyNamePlural() {
        return economy.namePlural();
    }

    @Override
    public String currencyNameSingular() {
        return economy.nameSingular();
    }

    // ---- accounts ---------------------------------------------------------------------------------------------

    @Override
    public boolean hasAccount(final OfflinePlayer player) {
        final UUID uuid = uuid(player);
        return uuid != null && (service().isLoaded(uuid) || await(service().hasAccount(uuid), false));
    }

    @Override
    @Deprecated
    public boolean hasAccount(final String playerName) {
        final UUID uuid = resolve(playerName);
        return uuid != null && await(service().hasAccount(uuid), false);
    }

    @Override
    @Deprecated
    public boolean hasAccount(final String playerName, final String worldName) {
        return hasAccount(playerName);
    }

    @Override
    public boolean hasAccount(final OfflinePlayer player, final String worldName) {
        return hasAccount(player);
    }

    @Override
    public boolean createPlayerAccount(final OfflinePlayer player) {
        final UUID uuid = uuid(player);
        return uuid != null && await(service().createAccount(uuid), false);
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(final String playerName) {
        final UUID uuid = resolve(playerName);
        return uuid != null && await(service().createAccount(uuid), false);
    }

    @Override
    @Deprecated
    public boolean createPlayerAccount(final String playerName, final String worldName) {
        return createPlayerAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(final OfflinePlayer player, final String worldName) {
        return createPlayerAccount(player);
    }

    // ---- balance ----------------------------------------------------------------------------------------------

    @Override
    public double getBalance(final OfflinePlayer player) {
        return Money.toDouble(balanceCents(uuid(player)));
    }

    @Override
    @Deprecated
    public double getBalance(final String playerName) {
        return Money.toDouble(balanceCents(resolve(playerName)));
    }

    @Override
    @Deprecated
    public double getBalance(final String playerName, final String world) {
        return getBalance(playerName);
    }

    @Override
    public double getBalance(final OfflinePlayer player, final String world) {
        return getBalance(player);
    }

    @Override
    public boolean has(final OfflinePlayer player, final double amount) {
        return hasCents(uuid(player), amount);
    }

    @Override
    @Deprecated
    public boolean has(final String playerName, final double amount) {
        return hasCents(resolve(playerName), amount);
    }

    @Override
    @Deprecated
    public boolean has(final String playerName, final String worldName, final double amount) {
        return has(playerName, amount);
    }

    @Override
    public boolean has(final OfflinePlayer player, final String worldName, final double amount) {
        return has(player, amount);
    }

    private boolean hasCents(final UUID uuid, final double amount) {
        try {
            return balanceCents(uuid) >= Money.fromDouble(amount);
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }

    // ---- withdraw / deposit -----------------------------------------------------------------------------------

    @Override
    public EconomyResponse withdrawPlayer(final OfflinePlayer player, final double amount) {
        return change(uuid(player), amount, false);
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(final String playerName, final double amount) {
        return change(resolve(playerName), amount, false);
    }

    @Override
    @Deprecated
    public EconomyResponse withdrawPlayer(final String playerName, final String worldName, final double amount) {
        return withdrawPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(final OfflinePlayer player, final String worldName, final double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(final OfflinePlayer player, final double amount) {
        return change(uuid(player), amount, true);
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(final String playerName, final double amount) {
        return change(resolve(playerName), amount, true);
    }

    @Override
    @Deprecated
    public EconomyResponse depositPlayer(final String playerName, final String worldName, final double amount) {
        return depositPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse depositPlayer(final OfflinePlayer player, final String worldName, final double amount) {
        return depositPlayer(player, amount);
    }

    // ---- banks (not supported) --------------------------------------------------------------------------------

    private static EconomyResponse noBanks() {
        return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "CoreSMP has no banks");
    }

    @Override
    @Deprecated
    public EconomyResponse createBank(final String name, final String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse createBank(final String name, final OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse deleteBank(final String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankBalance(final String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankHas(final String name, final double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankWithdraw(final String name, final double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankDeposit(final String name, final double amount) {
        return noBanks();
    }

    @Override
    @Deprecated
    public EconomyResponse isBankOwner(final String name, final String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(final String name, final OfflinePlayer player) {
        return noBanks();
    }

    @Override
    @Deprecated
    public EconomyResponse isBankMember(final String name, final String playerName) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(final String name, final OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public List<String> getBanks() {
        return List.of();
    }
}

package dev.aktus.coresmp.core.hook;

import dev.aktus.coresmp.CoreSMP;
import dev.aktus.coresmp.core.util.Money;
import dev.aktus.coresmp.module.economy.BaltopCache;
import dev.aktus.coresmp.module.economy.EconomyModule;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/**
 * {@code %coresmp_...%} placeholders. Never touches the database: PlaceholderAPI may call this on any thread
 * and many times per second, so everything comes from memory caches.
 *
 * <ul>
 *   <li>{@code balance}, {@code balance_plain}, {@code balance_compact}</li>
 *   <li>{@code baltop_rank} - the player's leaderboard position, or "-"</li>
 *   <li>{@code baltop_<n>_name}, {@code baltop_<n>_balance}, {@code baltop_<n>_balance_compact}</li>
 * </ul>
 */
final class CoreExpansion extends PlaceholderExpansion {

    private final CoreSMP plugin;

    CoreExpansion(final CoreSMP plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "coresmp";
    }

    @Override
    public String getAuthor() {
        return String.join(", ", plugin.getPluginMeta().getAuthors());
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        // Survive /papi reload; we unregister ourselves on disable.
        return true;
    }

    @Override
    public String onRequest(final OfflinePlayer player, final String params) {
        final String p = params.toLowerCase(Locale.ROOT);
        final EconomyModule economy = plugin.economy().orElse(null);
        if (economy == null) {
            return null;
        }
        if (p.startsWith("balance")) {
            if (player == null) {
                return "";
            }
            final long cents = balanceOf(economy, player);
            return switch (p) {
                case "balance" -> economy.format(cents);
                case "balance_plain" -> Money.plain(cents);
                case "balance_compact" -> Money.compact(cents);
                default -> null;
            };
        }
        if (p.equals("baltop_rank")) {
            if (player == null) {
                return "-";
            }
            final int rank = economy.baltop().rank(player.getUniqueId());
            return rank > 0 ? String.valueOf(rank) : "-";
        }
        if (p.startsWith("baltop_")) {
            // baltop_<n>_name | baltop_<n>_balance | baltop_<n>_balance_compact
            final String rest = p.substring("baltop_".length());
            final int underscore = rest.indexOf('_');
            if (underscore <= 0) {
                return null;
            }
            final int position;
            try {
                position = Integer.parseInt(rest.substring(0, underscore));
            } catch (final NumberFormatException e) {
                return null;
            }
            final List<BaltopCache.Entry> top = economy.baltop().entries();
            final String field = rest.substring(underscore + 1);
            if (position < 1 || position > top.size()) {
                return field.equals("name") ? "-" : "";
            }
            final BaltopCache.Entry entry = top.get(position - 1);
            return switch (field) {
                case "name" -> entry.name();
                case "balance" -> economy.format(entry.balance());
                case "balance_compact" -> Money.compact(entry.balance());
                default -> null;
            };
        }
        return null;
    }

    private static long balanceOf(final EconomyModule economy, final OfflinePlayer player) {
        final OptionalLong cached = economy.service().cachedBalance(player.getUniqueId());
        if (cached.isPresent()) {
            return cached.getAsLong();
        }
        return economy.baltop().balance(player.getUniqueId()).orElse(0);
    }
}

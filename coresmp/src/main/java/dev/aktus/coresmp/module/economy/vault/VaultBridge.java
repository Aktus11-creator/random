package dev.aktus.coresmp.module.economy.vault;

import dev.aktus.coresmp.module.economy.EconomyModule;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicePriority;

import java.util.Locale;

/**
 * Keeps Vault class references out of classes that load without Vault installed.
 * Only call when the Vault (or VaultUnlocked) plugin is present.
 */
public final class VaultBridge {

    private VaultBridge() {
    }

    /** Registers CoreSMP as the economy provider; closing the result unregisters it. */
    public static AutoCloseable register(final EconomyModule economy, final String priorityName) {
        ServicePriority priority;
        try {
            priority = ServicePriority.valueOf(priorityName.substring(0, 1).toUpperCase(Locale.ROOT)
                + priorityName.substring(1).toLowerCase(Locale.ROOT));
        } catch (final RuntimeException e) {
            priority = ServicePriority.High;
        }
        final VaultEconomy provider = new VaultEconomy(economy);
        Bukkit.getServicesManager().register(Economy.class, provider, economy.plugin(), priority);
        return () -> Bukkit.getServicesManager().unregister(Economy.class, provider);
    }
}

package dev.aktus.coresmp.core.config;

import dev.aktus.coresmp.core.db.Database;
import dev.aktus.coresmp.core.db.Dialect;
import dev.aktus.coresmp.core.util.Money;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Typed access to config.yml. Missing keys are filled in from the jar's defaults on every load. */
public final class CoreConfig {

    private final JavaPlugin plugin;
    private FileConfiguration config;

    public CoreConfig(final JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        config = plugin.getConfig();
        config.options().copyDefaults(true);
        plugin.saveConfig();
    }

    public FileConfiguration raw() {
        return config;
    }

    public boolean moduleEnabled(final String id) {
        return config.getBoolean("modules." + id, false);
    }

    public Database.Settings database() {
        final String type = config.getString("storage.type", "sqlite").toLowerCase(Locale.ROOT);
        if (type.equals("mysql") || type.equals("mariadb")) {
            final ConfigurationSection mysql = config.getConfigurationSection("storage.mysql");
            final Map<String, String> props = new LinkedHashMap<>();
            final ConfigurationSection p = mysql == null ? null : mysql.getConfigurationSection("properties");
            if (p != null) {
                for (final String key : p.getKeys(false)) {
                    props.put(key, String.valueOf(p.get(key)));
                }
            }
            return new Database.Settings(Dialect.MYSQL, null,
                config.getString("storage.mysql.host", "localhost"),
                config.getInt("storage.mysql.port", 3306),
                config.getString("storage.mysql.database", "coresmp"),
                config.getString("storage.mysql.username", "root"),
                config.getString("storage.mysql.password", ""),
                config.getInt("storage.mysql.pool-size", 4),
                props);
        }
        if (!type.equals("sqlite")) {
            plugin.getLogger().warning("Unknown storage.type '" + type + "', using sqlite.");
        }
        final String file = config.getString("storage.sqlite.file", "data.db");
        return Database.Settings.sqlite(plugin.getDataFolder().toPath().resolve(file));
    }

    public long clickCooldownMillis() {
        return Math.max(0, config.getLong("menus.click-cooldown-ms", 150));
    }

    public int dialogTimeoutSeconds() {
        return Math.max(10, config.getInt("dialogs.timeout-seconds", 300));
    }

    /**
     * Reads a money value written in currency units ("12.50") and returns cents.
     * Falls back to {@code defaultCents} (with a warning) when the value is invalid.
     */
    public long money(final String path, final long defaultCents) {
        final Object rawValue = config.get(path);
        if (rawValue == null) {
            return defaultCents;
        }
        // YAML turns 10000000000.00 into the double 1.0E10; BigDecimal prints it back without the exponent.
        final String value = rawValue instanceof Number number
            ? new java.math.BigDecimal(number.toString()).toPlainString()
            : rawValue.toString();
        final long cents = Money.tryParse(value);
        if (cents < 0) {
            plugin.getLogger().warning("config.yml: '" + path + "' is not a valid amount: " + value);
            return defaultCents;
        }
        return cents;
    }
}

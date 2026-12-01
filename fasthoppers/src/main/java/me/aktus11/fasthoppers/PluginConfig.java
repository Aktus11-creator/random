package me.aktus11.fasthoppers;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

/** Parsed contents of config.yml. Immutable; a reload builds a new instance. */
final class PluginConfig {

    private final boolean enabled;
    private final HopperSettings defaults;
    private final Map<String, HopperSettings> overrides;
    private final boolean whitelist;
    private final Set<String> worldList;
    private final boolean fireEvents;
    private final int rescanIntervalSeconds;
    private final ConfigurationSection messages;
    private final ConfigurationSection defaultMessages;

    PluginConfig(FileConfiguration cfg, Logger log) {
        enabled = cfg.getBoolean("enabled", true);

        HopperSettings builtin = new HopperSettings(true, 8, 8, true, true, true, true, true, true, true,
                -1, "", Set.of());
        defaults = HopperSettings.read(cfg.getConfigurationSection("settings"), builtin, log, "settings");

        overrides = new HashMap<>();
        ConfigurationSection ov = cfg.getConfigurationSection("world-overrides");
        if (ov != null) {
            for (String world : ov.getKeys(false)) {
                overrides.put(world.toLowerCase(Locale.ROOT),
                        HopperSettings.read(ov.getConfigurationSection(world), defaults, log,
                                "world-overrides." + world));
            }
        }

        String mode = cfg.getString("worlds.mode", "blacklist").toLowerCase(Locale.ROOT);
        if (!mode.equals("whitelist") && !mode.equals("blacklist")) {
            log.warning("worlds.mode must be 'whitelist' or 'blacklist', got '" + mode + "'; using blacklist");
            mode = "blacklist";
        }
        whitelist = mode.equals("whitelist");
        worldList = new HashSet<>();
        for (String w : cfg.getStringList("worlds.list")) {
            worldList.add(w.toLowerCase(Locale.ROOT));
        }

        fireEvents = cfg.getBoolean("performance.fire-events", true);
        rescanIntervalSeconds = Math.max(0, cfg.getInt("performance.rescan-interval-seconds", 60));

        messages = cfg.getConfigurationSection("messages");
        defaultMessages = cfg.getDefaults() == null ? null : cfg.getDefaults().getConfigurationSection("messages");
    }

    boolean enabled() {
        return enabled;
    }

    boolean fireEvents() {
        return fireEvents;
    }

    int rescanIntervalSeconds() {
        return rescanIntervalSeconds;
    }

    /** Settings for {@code world}; {@link HopperSettings#DISABLED} if the plugin should not run there. */
    HopperSettings forWorld(World world) {
        if (!enabled) {
            return HopperSettings.DISABLED;
        }
        String name = world.getName().toLowerCase(Locale.ROOT);
        if (whitelist != worldList.contains(name)) {
            return HopperSettings.DISABLED;
        }
        HopperSettings s = overrides.getOrDefault(name, defaults);
        return s.enabled() ? s : HopperSettings.DISABLED;
    }

    Component message(String key, TagResolver... placeholders) {
        String raw = messages == null ? null : messages.getString(key);
        if (raw == null && defaultMessages != null) {
            raw = defaultMessages.getString(key);
        }
        if (raw == null) {
            raw = key;
        }
        return MiniMessage.miniMessage().deserialize(raw, placeholders);
    }
}

package me.aktus11.fasthoppers;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** Effective hopper settings for one world. Immutable. */
public record HopperSettings(
        boolean enabled,
        int intervalTicks,
        int amount,
        boolean push,
        boolean pullContainers,
        boolean pullItemEntities,
        boolean multiSlot,
        boolean furnaces,
        boolean respectRedstone,
        boolean onlyTickingChunks,
        int vanillaInterval,
        String requiredName,
        Set<Material> itemBlacklist) {

    static final HopperSettings DISABLED = new HopperSettings(false, 8, 1, false, false, false,
            false, false, true, true, -1, "", Set.of());

    /** Whether the bulk engine has anything to do. */
    boolean bulkActive() {
        return push || pullContainers || pullItemEntities;
    }

    /** Reads {@code section}, falling back to {@code base} for every key that is not set. */
    static HopperSettings read(ConfigurationSection section, HopperSettings base, Logger log, String where) {
        if (section == null) {
            return base;
        }
        Set<Material> blacklist = base.itemBlacklist;
        if (section.isList("item-blacklist")) {
            blacklist = parseMaterials(section.getStringList("item-blacklist"), log, where);
        }
        return new HopperSettings(
                section.getBoolean("enabled", base.enabled),
                clamp(section.getInt("interval-ticks", base.intervalTicks), 1, 1200, "interval-ticks", log, where),
                clamp(section.getInt("amount", base.amount), 1, 64 * 27 * 2, "amount", log, where),
                section.getBoolean("push", base.push),
                section.getBoolean("pull-containers", base.pullContainers),
                section.getBoolean("pull-item-entities", base.pullItemEntities),
                section.getBoolean("multi-slot", base.multiSlot),
                section.getBoolean("furnaces", base.furnaces),
                section.getBoolean("respect-redstone", base.respectRedstone),
                section.getBoolean("only-ticking-chunks", base.onlyTickingChunks),
                clamp(section.getInt("vanilla-interval", base.vanillaInterval), -1, 1200, "vanilla-interval", log, where),
                section.getString("required-name", base.requiredName),
                blacklist);
    }

    private static int clamp(int value, int min, int max, String key, Logger log, String where) {
        if (value < min || value > max) {
            int clamped = Math.max(min, Math.min(max, value));
            log.warning(where + "." + key + " = " + value + " is out of range [" + min + ", " + max
                    + "], using " + clamped);
            return clamped;
        }
        return value;
    }

    private static Set<Material> parseMaterials(List<String> names, Logger log, String where) {
        Set<Material> out = EnumSet.noneOf(Material.class);
        for (String name : names) {
            Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
            if (m == null) {
                log.warning(where + ".item-blacklist: unknown material '" + name + "'");
            } else {
                out.add(m);
            }
        }
        return Set.copyOf(out);
    }
}

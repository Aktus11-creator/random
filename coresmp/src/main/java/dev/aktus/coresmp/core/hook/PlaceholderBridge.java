package dev.aktus.coresmp.core.hook;

import dev.aktus.coresmp.CoreSMP;

/**
 * Keeps every PlaceholderAPI class reference out of classes that load without PlaceholderAPI installed.
 * Only call this when the PlaceholderAPI plugin is enabled.
 */
public final class PlaceholderBridge {

    private PlaceholderBridge() {
    }

    /** Registers the expansion; closing the result unregisters it. */
    public static AutoCloseable register(final CoreSMP plugin) {
        final CoreExpansion expansion = new CoreExpansion(plugin);
        expansion.register();
        return expansion::unregister;
    }
}

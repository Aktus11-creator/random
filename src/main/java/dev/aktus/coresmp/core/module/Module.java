package dev.aktus.coresmp.core.module;

import io.papermc.paper.command.brigadier.Commands;

/**
 * A feature that can be switched off in config.yml ({@code modules.<id>}). Disabled modules are never
 * constructed, so they register nothing.
 */
public interface Module {

    /** The config key under {@code modules:}. */
    String id();

    /** Registers listeners, services and tasks. Called once from onEnable. */
    void enable();

    /** Saves state and stops tasks. Called from onDisable, before the database closes. */
    void disable();

    /** Re-reads config values after /coresmp reload. */
    default void reload() {
    }

    /** Registers this module's commands. Called by Paper's command lifecycle event (possibly more than once). */
    default void registerCommands(final Commands commands) {
    }
}

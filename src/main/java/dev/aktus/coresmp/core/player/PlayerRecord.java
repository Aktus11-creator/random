package dev.aktus.coresmp.core.player;

import java.util.UUID;

/** The core row of a player. {@code firstJoin} is true when this login created the row. */
public record PlayerRecord(UUID uuid, String name, long firstSeen, long lastSeen, boolean firstJoin) {
}

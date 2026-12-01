# FastHoppers

Configurable faster hoppers for **Paper 26.2** (built against `paper-api 26.2.build.135`, the latest 26.2 build).
Requires Java 25, which Paper 26.2 itself requires.

*Author: Aktus1_1*

## Install

Drop `release/FastHoppers-1.0.0.jar` into `plugins/` and restart. Edit `plugins/FastHoppers/config.yml`,
then run `/fasthoppers reload`.

## How it works

Two independent speed-ups, both configurable globally and per world:

1. **Bulk transfer engine.** Every `interval-ticks` ticks each hopper pushes up to `amount` items into the
   container it faces and pulls up to `amount` items from the container (or dropped items) above it.
   It handles chests, trapped chests, barrels, hoppers, droppers, dispensers, shulker boxes
   (no shulker-in-shulker) and furnaces / blast furnaces / smokers (top → input, side → fuel, bottom ← output).
2. **Vanilla cooldown cap** (`vanilla-interval`). Shortens the vanilla hopper cooldown, which speeds up
   every hopper interaction vanilla supports: brewing stands, composters, crafters, minecarts, and so on.

Vanilla hopper logic keeps running alongside the bulk engine, so anything the bulk engine does not handle
still works exactly like vanilla.

Measured on Paper 26.2 #135 with `/tick step 160` (chest → hopper → chest):

| Setting                                   | Items moved in 160 ticks |
|-------------------------------------------|-------------------------:|
| Vanilla (plugin disabled)                 | 19                       |
| Default (`interval-ticks: 8`, `amount: 8`) | 172                      |
| `vanilla-interval: 1` only                | 158                      |
| `interval-ticks: 1`, `amount: 64`         | 1728 (whole chest)       |

Also respected: redstone-locked hoppers, `/tick freeze`, non-ticking chunks, and (with `fire-events: true`)
`InventoryMoveItemEvent` / `InventoryPickupItemEvent`, so protection and logging plugins still see and can
cancel transfers.

## Config highlights

| Key | Meaning |
|---|---|
| `interval-ticks`, `amount` | Bulk engine speed |
| `push`, `pull-containers`, `pull-item-entities` | Turn each transfer type on or off |
| `multi-slot` | Let one transfer draw from several stacks |
| `furnaces` | Bulk engine for furnaces, blast furnaces and smokers |
| `vanilla-interval` | Vanilla cooldown cap in ticks (`-1` = untouched) |
| `required-name` | Only hoppers renamed to this text are fast |
| `item-blacklist` | Materials the bulk engine never moves |
| `worlds.mode` / `worlds.list` | Whitelist or blacklist worlds |
| `world-overrides.<world>.*` | Any setting per world |
| `performance.fire-events` | Fire Bukkit move/pickup events |
| `performance.rescan-interval-seconds` | Pick up hoppers placed by WorldEdit or `/setblock` |
| `messages.*` | All command messages, MiniMessage format |

## Commands

`/fasthoppers` (alias `/fh`), permission `fasthoppers.admin` (default: op)

- `reload`: reload config.yml
- `info`: tracked hoppers and effective speed per world
- `rescan`: re-index hoppers in all loaded chunks

## Build

```
JAVA_HOME=/path/to/jdk-25 mvn package
```
The jar is written to `target/FastHoppers-1.0.0.jar`.

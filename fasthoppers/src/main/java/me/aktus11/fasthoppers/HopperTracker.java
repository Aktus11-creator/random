package me.aktus11.fasthoppers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Keeps track of every hopper in loaded chunks, so the engine never has to search for them.
 * Positions are stored per world, grouped by chunk. Entries whose block is no longer a hopper
 * are dropped lazily by the engine.
 */
final class HopperTracker implements Listener {

    /** world -> chunk key -> hopper positions in that chunk (Paper block keys). */
    private final Map<UUID, Map<Long, HopperChunk>> worlds = new HashMap<>();

    /** Hopper positions of one chunk, as a plain array; chunks rarely hold many hoppers. */
    static final class HopperChunk {
        final int chunkX;
        final int chunkZ;
        long[] keys = new long[4];
        int size;

        HopperChunk(int chunkX, int chunkZ) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
        }

        void add(long key) {
            for (int i = 0; i < size; i++) {
                if (keys[i] == key) {
                    return;
                }
            }
            if (size == keys.length) {
                keys = java.util.Arrays.copyOf(keys, size * 2);
            }
            keys[size++] = key;
        }

        void removeAt(int index) {
            keys[index] = keys[--size];
        }
    }

    Map<Long, HopperChunk> chunks(World world) {
        return worlds.get(world.getUID());
    }

    int count(World world) {
        Map<Long, HopperChunk> map = worlds.get(world.getUID());
        if (map == null) {
            return 0;
        }
        int n = 0;
        for (HopperChunk c : map.values()) {
            n += c.size;
        }
        return n;
    }

    int total() {
        int n = 0;
        for (World w : Bukkit.getWorlds()) {
            n += count(w);
        }
        return n;
    }

    /** Rebuilds the index from every loaded chunk of every world. */
    void scanAll() {
        worlds.clear();
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                scan(chunk);
            }
        }
    }

    void clear() {
        worlds.clear();
    }

    private void scan(Chunk chunk) {
        Map<Long, HopperChunk> map = worlds.computeIfAbsent(chunk.getWorld().getUID(), k -> new HashMap<>());
        long chunkKey = Chunk.getChunkKey(chunk.getX(), chunk.getZ());
        HopperChunk hc = null;
        for (BlockState state : chunk.getTileEntities(b -> b.getType() == Material.HOPPER, false)) {
            if (hc == null) {
                hc = new HopperChunk(chunk.getX(), chunk.getZ());
            }
            hc.add(Block.getBlockKey(state.getX(), state.getY(), state.getZ()));
        }
        if (hc == null) {
            map.remove(chunkKey);
        } else {
            map.put(chunkKey, hc);
        }
    }

    private void add(Block block) {
        int cx = block.getX() >> 4;
        int cz = block.getZ() >> 4;
        worlds.computeIfAbsent(block.getWorld().getUID(), k -> new HashMap<>())
                .computeIfAbsent(Chunk.getChunkKey(cx, cz), k -> new HopperChunk(cx, cz))
                .add(block.getBlockKey());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        scan(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Map<Long, HopperChunk> map = worlds.get(event.getWorld().getUID());
        if (map != null) {
            map.remove(event.getChunk().getChunkKey());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        worlds.remove(event.getWorld().getUID());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() == Material.HOPPER) {
            add(event.getBlockPlaced());
        }
    }
}

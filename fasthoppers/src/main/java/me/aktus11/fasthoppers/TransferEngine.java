package me.aktus11.fasthoppers;

import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.ServerTickManager;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Hopper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

/**
 * Runs once per server tick on the main thread. For every tracked hopper it optionally caps the
 * vanilla transfer cooldown and, on the hopper's turn, performs a bulk push and pull.
 *
 * <p>Only plain storage blocks and furnaces are handled by the bulk engine. Everything else
 * (brewing stands, crafters, composters, minecarts, ...) is left to the vanilla hopper logic,
 * so their special slot rules stay exactly vanilla.
 */
final class TransferEngine implements Runnable {

    private static final int[] NONE = new int[0];
    private static final int[] FURNACE_INPUT = {0};
    private static final int[] FURNACE_FUEL = {1};
    private static final int[] FURNACE_OUTPUT = {2};
    private static final int[] FURNACE_OUTPUT_AND_BUCKET = {2, 1};
    /** Vanilla pickup area of a hopper, relative to its block position. */
    private static final double SUCK_MIN_Y = 11.0 / 16.0;
    private static final double SUCK_MAX_Y = 2.0;

    /** Which destination slots may receive a given item. */
    @FunctionalInterface
    private interface SlotRule {
        int[] slots(ItemStack item);
    }

    private final FastHoppersPlugin plugin;
    private long tick;

    TransferEngine(FastHoppersPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        PluginConfig cfg = plugin.config();
        if (!cfg.enabled()) {
            return;
        }
        // Honour /tick freeze: hoppers don't move while the game is frozen (unless stepping).
        ServerTickManager ticks = Bukkit.getServerTickManager();
        if (ticks.isFrozen() && !ticks.isStepping()) {
            return;
        }
        long now = tick++;
        boolean events = cfg.fireEvents();
        for (World world : Bukkit.getWorlds()) {
            HopperSettings s = cfg.forWorld(world);
            if (!s.enabled()) {
                continue;
            }
            boolean capVanilla = s.vanillaInterval() >= 0;
            boolean bulk = s.bulkActive();
            if (!capVanilla && !bulk) {
                continue;
            }
            Map<Long, HopperTracker.HopperChunk> chunks = plugin.tracker().chunks(world);
            if (chunks == null || chunks.isEmpty()) {
                continue;
            }
            // Snapshot: handlers of the events fired below may load or unload chunks.
            for (HopperTracker.HopperChunk hc : chunks.values().toArray(new HopperTracker.HopperChunk[0])) {
                if (!world.isChunkLoaded(hc.chunkX, hc.chunkZ)) {
                    chunks.remove(Chunk.getChunkKey(hc.chunkX, hc.chunkZ), hc);
                    continue;
                }
                if (s.onlyTickingChunks() && !isTicking(world.getChunkAt(hc.chunkX, hc.chunkZ))) {
                    continue;
                }
                // Backwards, so removeAt (swap with last) never skips an entry.
                for (int i = hc.size - 1; i >= 0; i--) {
                    if (i >= hc.size) {
                        continue;
                    }
                    long key = hc.keys[i];
                    boolean doBulk = bulk && Math.floorMod(now + phase(key), s.intervalTicks()) == 0;
                    if (!doBulk && !capVanilla) {
                        continue;
                    }
                    Block block = world.getBlockAt(Block.getBlockKeyX(key), Block.getBlockKeyY(key),
                            Block.getBlockKeyZ(key));
                    if (block.getType() != Material.HOPPER) {
                        hc.removeAt(i);
                        continue;
                    }
                    processHopper(block, s, events, doBulk, capVanilla);
                }
                if (hc.size == 0) {
                    chunks.remove(Chunk.getChunkKey(hc.chunkX, hc.chunkZ), hc);
                }
            }
        }
    }

    private static boolean isTicking(Chunk chunk) {
        Chunk.LoadLevel level = chunk.getLoadLevel();
        return level == Chunk.LoadLevel.TICKING || level == Chunk.LoadLevel.ENTITY_TICKING;
    }

    /** Spreads hoppers evenly over the interval so they don't all run on the same tick. */
    private static int phase(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32)) & 0x7fffffff;
    }

    private void processHopper(Block block, HopperSettings s, boolean events, boolean doBulk, boolean capVanilla) {
        BlockState state = block.getState(false);
        if (!(state instanceof Hopper hopper)) {
            return;
        }
        if (!s.requiredName().isEmpty()) {
            Component name = hopper.customName();
            if (name == null || !PlainTextComponentSerializer.plainText().serialize(name).equals(s.requiredName())) {
                return;
            }
        }
        if (capVanilla && hopper.getTransferCooldown() > s.vanillaInterval()) {
            hopper.setTransferCooldown(s.vanillaInterval());
        }
        if (!doBulk || !(block.getBlockData() instanceof org.bukkit.block.data.type.Hopper data)) {
            return;
        }
        if (s.respectRedstone() && !data.isEnabled()) {
            return;
        }
        Inventory inventory = hopper.getInventory();
        if (s.push()) {
            push(block, data.getFacing(), inventory, s, events);
        }
        if (s.pullContainers() || s.pullItemEntities()) {
            pull(block, inventory, s, events);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Push / pull
    // ---------------------------------------------------------------------------------------

    private void push(Block hopper, BlockFace facing, Inventory from, HopperSettings s, boolean events) {
        if (from.isEmpty()) {
            return;
        }
        Block target = relativeIfLoaded(hopper, facing);
        if (target == null || !(target.getState(false) instanceof Container container)) {
            return;
        }
        Inventory to = container.getInventory();
        SlotRule rule = insertRule(to, facing, s);
        if (rule == null) {
            return; // not a block the bulk engine handles; vanilla takes care of it
        }
        move(from, allSlots(from), to, rule, s, events, true);
    }

    private void pull(Block hopper, Inventory into, HopperSettings s, boolean events) {
        Block above = relativeIfLoaded(hopper, BlockFace.UP);
        if (above == null) {
            return;
        }
        if (above.getState(false) instanceof Container container) {
            if (!s.pullContainers()) {
                return;
            }
            Inventory from = container.getInventory();
            int[] slots = extractSlots(from, s);
            if (slots != null && slots.length > 0) {
                int[] all = allSlots(into);
                move(from, slots, into, item -> all, s, events, false);
            }
        } else if (s.pullItemEntities() && !blocksHopper(above)) {
            pullItems(hopper, into, s, events);
        }
    }

    private void pullItems(Block hopper, Inventory into, HopperSettings s, boolean events) {
        int x = hopper.getX();
        int y = hopper.getY();
        int z = hopper.getZ();
        BoundingBox box = new BoundingBox(x, y + SUCK_MIN_Y, z, x + 1, y + SUCK_MAX_Y, z + 1);
        int budget = s.amount();
        int[] all = allSlots(into);
        for (Entity entity : hopper.getWorld().getNearbyEntities(box, e -> e instanceof Item)) {
            if (budget <= 0) {
                break;
            }
            Item item = (Item) entity;
            if (!item.isValid()) {
                continue;
            }
            ItemStack stack = item.getItemStack();
            if (stack.isEmpty() || s.itemBlacklist().contains(stack.getType())) {
                continue;
            }
            if (capacity(into, all, stack, Math.min(budget, stack.getAmount())) <= 0) {
                continue;
            }
            if (events) {
                if (!new InventoryPickupItemEvent(into, item).callEvent() || !item.isValid()) {
                    continue;
                }
                stack = item.getItemStack();
                if (stack.isEmpty()) {
                    continue;
                }
            }
            int n = Math.min(budget, stack.getAmount());
            n = Math.min(n, capacity(into, all, stack, n));
            int inserted = n > 0 ? insert(into, all, stack, n) : 0;
            if (inserted <= 0) {
                continue;
            }
            if (inserted >= stack.getAmount()) {
                item.remove();
            } else {
                item.setItemStack(stack.asQuantity(stack.getAmount() - inserted));
            }
            budget -= inserted;
            if (!s.multiSlot()) {
                break;
            }
        }
    }

    /** Moves up to {@code s.amount()} items from {@code srcSlots} of {@code src} into {@code dst}. */
    private int move(Inventory src, int[] srcSlots, Inventory dst, SlotRule rule, HopperSettings s,
                     boolean events, boolean sourceInitiated) {
        int budget = s.amount();
        int moved = 0;
        for (int slot : srcSlots) {
            int left = budget - moved;
            if (left <= 0) {
                break;
            }
            ItemStack item = src.getItem(slot);
            if (item == null || item.isEmpty() || s.itemBlacklist().contains(item.getType())) {
                continue;
            }
            int[] dstSlots = rule.slots(item);
            if (dstSlots.length == 0) {
                continue;
            }
            int n = capacity(dst, dstSlots, item, Math.min(left, item.getAmount()));
            if (n <= 0) {
                continue;
            }
            if (events) {
                InventoryMoveItemEvent event = new InventoryMoveItemEvent(src, item.asQuantity(n), dst, sourceInitiated);
                if (!event.callEvent()) {
                    break; // a protection plugin said no; stop like vanilla does
                }
                ItemStack offered = event.getItem();
                if (offered == null || !offered.isSimilar(item)) {
                    break; // listener swapped the item; let vanilla deal with it
                }
                // Listeners may have touched the inventories; re-validate everything.
                item = src.getItem(slot);
                if (item == null || item.isEmpty() || !item.isSimilar(offered)) {
                    continue;
                }
                n = Math.min(Math.min(n, offered.getAmount()), item.getAmount());
                n = n > 0 ? capacity(dst, dstSlots, item, n) : 0;
                if (n <= 0) {
                    continue;
                }
            }
            int inserted = insert(dst, dstSlots, item, n);
            if (inserted > 0) {
                int rest = item.getAmount() - inserted;
                src.setItem(slot, rest > 0 ? item.asQuantity(rest) : null);
                moved += inserted;
                if (!s.multiSlot()) {
                    break;
                }
            }
        }
        return moved;
    }

    // ---------------------------------------------------------------------------------------
    // Slot rules
    // ---------------------------------------------------------------------------------------

    /** Slots a hopper facing {@code facing} may insert into, or null if the block is left to vanilla. */
    private static SlotRule insertRule(Inventory to, BlockFace facing, HopperSettings s) {
        switch (to.getType()) {
            case CHEST, BARREL, HOPPER, DISPENSER, DROPPER -> {
                int[] all = allSlots(to);
                return item -> all;
            }
            case SHULKER_BOX -> {
                int[] all = allSlots(to);
                return item -> Tag.SHULKER_BOXES.isTagged(item.getType()) ? NONE : all;
            }
            case FURNACE, BLAST_FURNACE, SMOKER -> {
                if (!s.furnaces() || !(to instanceof FurnaceInventory furnace)) {
                    return null;
                }
                if (facing == BlockFace.DOWN) {
                    return item -> FURNACE_INPUT;
                }
                return item -> furnace.isFuel(item) ? FURNACE_FUEL : NONE;
            }
            default -> {
                return null;
            }
        }
    }

    /** Slots a hopper below may take from, or null if the block is left to vanilla. */
    private static int[] extractSlots(Inventory from, HopperSettings s) {
        switch (from.getType()) {
            case CHEST, BARREL, HOPPER, DISPENSER, DROPPER, SHULKER_BOX -> {
                return allSlots(from);
            }
            case FURNACE, BLAST_FURNACE, SMOKER -> {
                if (!s.furnaces() || !(from instanceof FurnaceInventory furnace)) {
                    return null;
                }
                ItemStack fuel = furnace.getFuel();
                return fuel != null && fuel.getType() == Material.BUCKET ? FURNACE_OUTPUT_AND_BUCKET : FURNACE_OUTPUT;
            }
            default -> {
                return null;
            }
        }
    }

    private static int[] allSlots(Inventory inventory) {
        int[] slots = new int[inventory.getSize()];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = i;
        }
        return slots;
    }

    // ---------------------------------------------------------------------------------------
    // Inventory helpers
    // ---------------------------------------------------------------------------------------

    /** How many of {@code item} (at most {@code limit}) fit into {@code slots}. */
    private static int capacity(Inventory inv, int[] slots, ItemStack item, int limit) {
        int max = Math.min(item.getMaxStackSize(), inv.getMaxStackSize());
        int room = 0;
        for (int slot : slots) {
            ItemStack cur = inv.getItem(slot);
            if (cur == null || cur.isEmpty()) {
                room += max;
            } else if (cur.isSimilar(item)) {
                room += Math.max(0, max - cur.getAmount());
            }
            if (room >= limit) {
                return limit;
            }
        }
        return room;
    }

    /** Inserts {@code amount} of {@code item}, topping up existing stacks first. Returns how many fit. */
    private static int insert(Inventory inv, int[] slots, ItemStack item, int amount) {
        int max = Math.min(item.getMaxStackSize(), inv.getMaxStackSize());
        int left = amount;
        for (int slot : slots) {
            ItemStack cur = inv.getItem(slot);
            if (cur != null && !cur.isEmpty() && cur.isSimilar(item) && cur.getAmount() < max) {
                int add = Math.min(max - cur.getAmount(), left);
                inv.setItem(slot, cur.asQuantity(cur.getAmount() + add));
                left -= add;
                if (left == 0) {
                    return amount;
                }
            }
        }
        for (int slot : slots) {
            ItemStack cur = inv.getItem(slot);
            if (cur == null || cur.isEmpty()) {
                int add = Math.min(max, left);
                inv.setItem(slot, item.asQuantity(add));
                left -= add;
                if (left == 0) {
                    return amount;
                }
            }
        }
        return amount - left;
    }

    /** Vanilla: a full, solid block above a hopper stops it from collecting dropped items. */
    private static boolean blocksHopper(Block above) {
        Material type = above.getType();
        if (type.isAir() || Tag.DOES_NOT_BLOCK_HOPPERS.isTagged(type)) {
            return false;
        }
        var boxes = above.getCollisionShape().getBoundingBoxes();
        if (boxes.size() != 1) {
            return false;
        }
        BoundingBox b = boxes.iterator().next();
        return b.getWidthX() >= 1.0 && b.getHeight() >= 1.0 && b.getWidthZ() >= 1.0;
    }

    /** The neighbouring block, or null if it is outside the world or in an unloaded chunk. */
    private static Block relativeIfLoaded(Block block, BlockFace face) {
        World world = block.getWorld();
        int x = block.getX() + face.getModX();
        int y = block.getY() + face.getModY();
        int z = block.getZ() + face.getModZ();
        if (y < world.getMinHeight() || y >= world.getMaxHeight() || !world.isChunkLoaded(x >> 4, z >> 4)) {
            return null;
        }
        return world.getBlockAt(x, y, z);
    }
}

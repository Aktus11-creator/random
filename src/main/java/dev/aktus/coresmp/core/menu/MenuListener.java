package dev.aktus.coresmp.core.menu;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.EnumSet;
import java.util.Set;

/**
 * Enforces the menu safety rules. Runs at LOWEST priority so the click is cancelled before any other plugin
 * sees it, and ignores whether someone else un-cancelled it.
 */
public final class MenuListener implements Listener {

    /** Plain pick up / put down / swap. No shift, number keys, double-click collect, drops or bundles. */
    private static final Set<InventoryAction> PLAIN_ACTIONS = EnumSet.of(
        InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_SOME, InventoryAction.PICKUP_HALF,
        InventoryAction.PICKUP_ONE, InventoryAction.PLACE_ALL, InventoryAction.PLACE_SOME,
        InventoryAction.PLACE_ONE, InventoryAction.SWAP_WITH_CURSOR);
    private static final Set<ClickType> PLAIN_CLICKS = EnumSet.of(ClickType.LEFT, ClickType.RIGHT);

    private final MenuService menus;

    public MenuListener(final MenuService menus) {
        this.menus = menus;
    }

    private static Menu menuOf(final Inventory top) {
        return top.getHolder(false) instanceof Menu menu ? menu : null;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(final InventoryClickEvent event) {
        final Inventory top = event.getView().getTopInventory();
        final Menu menu = menuOf(top);
        if (menu == null) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        final Inventory clicked = event.getClickedInventory();
        if (clicked == null) {
            return; // click outside the window
        }
        final boolean plain = PLAIN_ACTIONS.contains(event.getAction()) && PLAIN_CLICKS.contains(event.getClick());

        // Decide top/bottom by raw slot: inventory wrapper objects are not guaranteed to be identical.
        if (event.getRawSlot() < top.getSize()) {
            final int slot = event.getSlot();
            if (menu.inputSlot(slot)) {
                if (plain) {
                    event.setCancelled(false);
                    Bukkit.getScheduler().runTask(menus.plugin(), () -> {
                        if (menu.isOpenFor(player)) {
                            menu.handleInputChanged();
                        }
                    });
                }
                return;
            }
            if (!menus.tryClick(player)) {
                return;
            }
            final Button button = menu.button(slot);
            if (button == null || button.action() == null) {
                return;
            }
            final MenuClick click = new MenuClick(player, event.getClick(), slot);
            // Opening/closing inventories inside a click event is unsafe; act on the next tick.
            Bukkit.getScheduler().runTask(menus.plugin(), () -> {
                if (menu.isOpenFor(player)) {
                    button.action().accept(click);
                }
            });
            return;
        }

        if (clicked instanceof PlayerInventory && menu.playerInventoryAllowed()) {
            if (plain) {
                event.setCancelled(false);
            } else if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY
                && event.getClick() == ClickType.SHIFT_LEFT && menus.tryClick(player)) {
                final int slot = event.getSlot();
                Bukkit.getScheduler().runTask(menus.plugin(), () -> {
                    if (menu.isOpenFor(player)) {
                        menu.handleShiftFromPlayer(slot);
                    }
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(final InventoryDragEvent event) {
        final Inventory top = event.getView().getTopInventory();
        final Menu menu = menuOf(top);
        if (menu == null) {
            return;
        }
        boolean touchesInput = false;
        for (final int raw : event.getRawSlots()) {
            if (raw < top.getSize()) {
                if (!menu.inputSlot(raw)) {
                    event.setCancelled(true);
                    return;
                }
                touchesInput = true;
            } else if (!menu.playerInventoryAllowed()) {
                event.setCancelled(true);
                return;
            }
        }
        if (touchesInput && event.getWhoClicked() instanceof Player player) {
            Bukkit.getScheduler().runTask(menus.plugin(), () -> {
                if (menu.isOpenFor(player)) {
                    menu.handleInputChanged();
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(final InventoryCloseEvent event) {
        final Menu menu = menuOf(event.getView().getTopInventory());
        if (menu == null) {
            return;
        }
        menu.handleClose();
        if (event.getPlayer() instanceof Player player) {
            scrub(player);
        }
    }

    @EventHandler
    public void onJoin(final PlayerJoinEvent event) {
        scrub(event.getPlayer());
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        menus.forget(event.getPlayer().getUniqueId());
    }

    /** Defence in depth: deletes any menu item that somehow ended up in a player's inventory or cursor. */
    private void scrub(final Player player) {
        final PlayerInventory inventory = player.getInventory();
        final ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (Items.isMenuItem(contents[i])) {
                inventory.setItem(i, null);
                menus.plugin().getLogger().warning("Removed a menu item from " + player.getName() + "'s inventory.");
            }
        }
        if (Items.isMenuItem(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }
}

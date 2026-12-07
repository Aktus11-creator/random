package dev.aktus.coresmp.core.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * A chest GUI. Subclasses put buttons into slots in {@link #draw()}.
 *
 * <p>Safety rules, enforced by {@link MenuListener}: every click and drag is cancelled, except plain clicks on
 * slots that {@link #isInputSlot(int)} whitelists and, if {@link #allowsPlayerInventory()} is true, plain
 * clicks inside the player's own inventory. Button actions run one tick later, and only if this menu is
 * still open.</p>
 */
public abstract class Menu implements InventoryHolder {

    protected final MenuService menus;
    protected final Player viewer;
    private final Inventory inventory;
    private final Map<Integer, Button> buttons = new HashMap<>();
    private Runnable back;

    protected Menu(final MenuService menus, final Player viewer, final int rows, final Component title) {
        if (rows < 1 || rows > 6) {
            throw new IllegalArgumentException("rows must be 1..6");
        }
        this.menus = menus;
        this.viewer = viewer;
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    /** Puts every button in place. Called on open and on every redraw. */
    protected abstract void draw();

    /** Called on the main thread after the inventory closed for any reason (also on quit and plugin disable). */
    protected void onClose() {
    }

    /** Whitelisted slots where the player may put and take items. None by default. */
    protected boolean isInputSlot(final int slot) {
        return false;
    }

    /** Called one tick after the player changed an input slot. */
    protected void onInputChanged() {
    }

    /** Whether plain clicks inside the player's own inventory are allowed while this menu is open. */
    protected boolean allowsPlayerInventory() {
        return false;
    }

    /** Shift-click on a player inventory slot (only if {@link #allowsPlayerInventory()}). Move items yourself. */
    protected void onShiftClickFromPlayer(final int playerSlot) {
    }

    public final void open() {
        redraw();
        viewer.openInventory(inventory);
    }

    public final void redraw() {
        buttons.clear();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (!isInputSlot(slot)) {
                inventory.setItem(slot, null);
            }
        }
        draw();
    }

    /** Makes the back button (see {@link #drawBack(int)}) run {@code back}, usually opening the parent menu. */
    public Menu backTo(final Runnable back) {
        this.back = back;
        return this;
    }

    protected boolean hasBack() {
        return back != null;
    }

    protected void drawBack(final int slot) {
        if (back != null) {
            set(slot, menus.backButton(back));
        }
    }

    protected void set(final int slot, final Button button) {
        if (slot < 0 || slot >= inventory.getSize() || isInputSlot(slot)) {
            throw new IllegalArgumentException("bad slot " + slot);
        }
        buttons.put(slot, button);
        inventory.setItem(slot, button.item());
    }

    protected void set(final int slot, final ItemStack decoration) {
        set(slot, Button.display(decoration));
    }

    /** Fills every slot that has no button (and is not an input slot) with {@code filler}. */
    protected void fillEmpty(final ItemStack filler) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (!buttons.containsKey(slot) && !isInputSlot(slot)) {
                set(slot, filler);
            }
        }
    }

    protected int size() {
        return inventory.getSize();
    }

    public Player viewer() {
        return viewer;
    }

    Button button(final int slot) {
        return buttons.get(slot);
    }

    void handleClose() {
        onClose();
    }

    void handleInputChanged() {
        onInputChanged();
    }

    void handleShiftFromPlayer(final int slot) {
        onShiftClickFromPlayer(slot);
    }

    boolean inputSlot(final int slot) {
        return isInputSlot(slot);
    }

    boolean playerInventoryAllowed() {
        return allowsPlayerInventory();
    }

    /** Whether {@code player} currently looks at this exact menu. */
    public boolean isOpenFor(final Player player) {
        return player.isOnline() && player.getOpenInventory().getTopInventory().getHolder(false) == this;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}

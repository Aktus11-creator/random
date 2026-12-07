package dev.aktus.coresmp.core.menu;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

/** A click on a menu button. The underlying event is already cancelled. */
public record MenuClick(Player player, ClickType type, int slot) {

    public boolean left() {
        return type.isLeftClick();
    }

    public boolean right() {
        return type.isRightClick();
    }

    public boolean shift() {
        return type.isShiftClick();
    }
}

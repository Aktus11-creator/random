package dev.aktus.coresmp.core.menu;

import org.bukkit.inventory.ItemStack;

import java.util.function.Consumer;

/** An item in a menu slot and what happens when it is clicked ({@code null} = decoration only). */
public record Button(ItemStack item, Consumer<MenuClick> action) {

    public static Button display(final ItemStack item) {
        return new Button(item, null);
    }

    public static Button of(final ItemStack item, final Consumer<MenuClick> action) {
        return new Button(item, action);
    }
}

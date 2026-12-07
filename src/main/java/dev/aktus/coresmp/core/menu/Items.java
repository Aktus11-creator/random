package dev.aktus.coresmp.core.menu;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.aktus.coresmp.core.message.Messages;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/** Fluent builder for menu items. Every item it builds carries a "menu item" tag (see {@link #isMenuItem}). */
public final class Items {

    private static NamespacedKey menuItemKey;

    private final ItemStack item;
    private Component name;
    private final List<Component> lore = new ArrayList<>();
    private PlayerProfile profile;
    private boolean glow;

    private Items(final Material material) {
        this.item = ItemStack.of(material);
    }

    private Items(final ItemStack base) {
        this.item = base.clone();
    }

    public static void init(final NamespacedKey key) {
        menuItemKey = key;
    }

    public static Items of(final Material material) {
        return new Items(material);
    }

    /** Starts from a copy of an existing item (e.g. to show a real item in a list). */
    public static Items copy(final ItemStack base) {
        return new Items(base);
    }

    public Items name(final Component name) {
        this.name = Messages.noItalic(name);
        return this;
    }

    public Items lore(final List<Component> lines) {
        for (final Component line : lines) {
            lore.add(Messages.noItalic(line));
        }
        return this;
    }

    public Items lore(final Component line) {
        lore.add(Messages.noItalic(line));
        return this;
    }

    public Items amount(final int amount) {
        item.setAmount(Math.clamp(amount, 1, item.getMaxStackSize()));
        return this;
    }

    public Items glow(final boolean glow) {
        this.glow = glow;
        return this;
    }

    /** For player heads. */
    public Items profile(final PlayerProfile profile) {
        this.profile = profile;
        return this;
    }

    public ItemStack build() {
        item.editMeta(meta -> {
            if (name != null) {
                meta.customName(name);
            }
            if (!lore.isEmpty()) {
                final List<Component> all = new ArrayList<>();
                final List<Component> existing = meta.lore();
                if (existing != null) {
                    all.addAll(existing);
                }
                all.addAll(lore);
                meta.lore(all);
            }
            if (glow) {
                meta.setEnchantmentGlintOverride(true);
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            if (profile != null && meta instanceof SkullMeta skull) {
                skull.setPlayerProfile(profile);
            }
            if (menuItemKey != null) {
                meta.getPersistentDataContainer().set(menuItemKey, PersistentDataType.BOOLEAN, true);
            }
        });
        return item;
    }

    /** True for items built here. Such an item in a player's inventory means something went wrong. */
    public static boolean isMenuItem(final ItemStack stack) {
        return menuItemKey != null && stack != null && !stack.isEmpty()
            && stack.getPersistentDataContainer().has(menuItemKey, PersistentDataType.BOOLEAN);
    }
}

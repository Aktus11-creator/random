package dev.aktus.coresmp.core.menu;

import dev.aktus.coresmp.core.message.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shared menu state: click cooldowns, navigation items, and closing every menu on shutdown. */
public final class MenuService {

    private final Plugin plugin;
    private final Messages messages;
    private final Map<UUID, Long> lastClick = new HashMap<>();
    private long cooldownMillis;

    public MenuService(final Plugin plugin, final Messages messages, final long cooldownMillis) {
        this.plugin = plugin;
        this.messages = messages;
        this.cooldownMillis = cooldownMillis;
    }

    public void setCooldown(final long cooldownMillis) {
        this.cooldownMillis = cooldownMillis;
    }

    public Plugin plugin() {
        return plugin;
    }

    public Messages messages() {
        return messages;
    }

    /** Records a click; false if the player clicked again within the cooldown. Main thread only. */
    boolean tryClick(final Player player) {
        final long now = System.currentTimeMillis();
        final Long last = lastClick.get(player.getUniqueId());
        if (last != null && now - last < cooldownMillis) {
            return false;
        }
        lastClick.put(player.getUniqueId(), now);
        return true;
    }

    void forget(final UUID uuid) {
        lastClick.remove(uuid);
    }

    /** Closes every open CoreSMP menu (their onClose runs). Call from onDisable. */
    public void closeAll() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) {
                player.closeInventory();
            }
        }
    }

    // ---- shared items ------------------------------------------------------------------------------------------

    public ItemStack filler() {
        return Items.of(Material.GRAY_STAINED_GLASS_PANE).name(net.kyori.adventure.text.Component.empty()).build();
    }

    public Button backButton(final Runnable back) {
        return Button.of(Items.of(Material.ARROW)
            .name(messages.get("menu.back-name"))
            .lore(messages.list("menu.back-lore"))
            .build(), click -> back.run());
    }

    public Button closeButton() {
        return Button.of(Items.of(Material.BARRIER).name(messages.get("menu.close-name")).build(),
            click -> click.player().closeInventory());
    }

    ItemStack previousItem() {
        return Items.of(Material.SPECTRAL_ARROW).name(messages.get("menu.previous-name")).build();
    }

    ItemStack nextItem() {
        return Items.of(Material.SPECTRAL_ARROW).name(messages.get("menu.next-name")).build();
    }

    ItemStack emptyItem() {
        return Items.of(Material.STRUCTURE_VOID).name(messages.get("menu.empty-name")).build();
    }

    ItemStack pageItem(final int page, final int pages, final int entries) {
        return Items.of(Material.PAPER)
            .name(messages.get("menu.page-name",
                Messages.raw("page", String.valueOf(page)), Messages.raw("pages", String.valueOf(pages))))
            .lore(messages.list("menu.page-lore", Messages.raw("entries", String.valueOf(entries))))
            .amount(Math.min(page, 64))
            .build();
    }
}

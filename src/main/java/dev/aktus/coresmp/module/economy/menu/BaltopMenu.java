package dev.aktus.coresmp.module.economy.menu;

import dev.aktus.coresmp.core.menu.Button;
import dev.aktus.coresmp.core.menu.Items;
import dev.aktus.coresmp.core.menu.PagedMenu;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.module.economy.BaltopCache;
import dev.aktus.coresmp.module.economy.EconomyModule;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** {@code /baltop}: the cached leaderboard, 45 players per page. */
public final class BaltopMenu extends PagedMenu<BaltopCache.Entry> {

    private final EconomyModule economy;

    public BaltopMenu(final EconomyModule economy, final Player viewer) {
        super(economy.plugin().menus(), viewer, 6, economy.messages().get("economy.baltop.title"),
            economy.baltop().entries());
        this.economy = economy;
    }

    @Override
    protected Button entry(final BaltopCache.Entry entry, final int index) {
        final Messages msg = economy.messages();
        final String color = switch (entry.rank()) {
            case 1 -> "<gold>";
            case 2 -> "<#c0c0c0>";
            case 3 -> "<#cd7f32>";
            default -> "<yellow>";
        };
        return Button.display(Items.of(Material.PLAYER_HEAD)
            .profile(Bukkit.createProfile(entry.uuid(), entry.name()))
            .amount(Math.min(entry.rank(), 64))
            .name(msg.get("economy.baltop.entry-name",
                Placeholder.parsed("rank_color", color),
                Messages.raw("rank", String.valueOf(entry.rank())),
                Messages.raw("player", entry.name())))
            .lore(msg.list("economy.baltop.entry-lore", Messages.raw("balance", economy.format(entry.balance()))))
            .glow(entry.uuid().equals(viewer.getUniqueId()))
            .build());
    }

    @Override
    protected void drawBar(final int barStart) {
        final Messages msg = economy.messages();
        final int rank = economy.baltop().rank(viewer.getUniqueId());
        final long balance = economy.service().cachedBalance(viewer.getUniqueId())
            .orElse(economy.baltop().balance(viewer.getUniqueId()).orElse(0));
        set(barStart + 1, Items.of(Material.PLAYER_HEAD)
            .profile(viewer.getPlayerProfile())
            .name(msg.get("economy.baltop.self-name", Messages.raw("rank",
                rank > 0 ? "#" + rank : msg.string("economy.baltop.unranked"))))
            .lore(msg.list("economy.baltop.self-lore",
                Messages.raw("balance", economy.format(balance)),
                Messages.raw("age", String.valueOf(economy.baltop().ageSeconds()))))
            .build());
    }
}

package dev.aktus.coresmp.module.economy.menu;

import dev.aktus.coresmp.core.menu.Button;
import dev.aktus.coresmp.core.menu.Items;
import dev.aktus.coresmp.core.menu.Menu;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.module.economy.EconomyModule;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** {@code /bal}: balance, Pay, leaderboard and history. */
public final class WalletMenu extends Menu {

    private final EconomyModule economy;
    private final long balance;

    public WalletMenu(final EconomyModule economy, final Player viewer, final long balance) {
        super(economy.plugin().menus(), viewer, 3, economy.messages().get("economy.wallet.title"));
        this.economy = economy;
        this.balance = balance;
    }

    @Override
    protected void draw() {
        final Messages msg = economy.messages();
        final int rank = economy.baltop().rank(viewer.getUniqueId());
        final String rankText = rank > 0 ? "#" + rank : msg.string("economy.baltop.unranked");

        set(10, Items.of(Material.PLAYER_HEAD)
            .profile(viewer.getPlayerProfile())
            .name(msg.get("economy.wallet.balance-name"))
            .lore(msg.list("economy.wallet.balance-lore",
                Messages.raw("balance", economy.format(balance)), Messages.raw("rank", rankText)))
            .build());

        final boolean canPay = viewer.hasPermission(EconomyModule.PERM_PAY);
        set(12, Button.of(Items.of(Material.EMERALD)
            .name(msg.get("economy.wallet.pay-name"))
            .lore(msg.list(canPay ? "economy.wallet.pay-lore" : "economy.wallet.pay-no-permission-lore"))
            .build(), click -> {
                if (canPay) {
                    economy.openPay(click.player());
                }
            }));

        if (viewer.hasPermission(EconomyModule.PERM_BALTOP)) {
            set(14, Button.of(Items.of(Material.GOLD_INGOT)
                .name(msg.get("economy.wallet.baltop-name"))
                .lore(msg.list("economy.wallet.baltop-lore"))
                .build(), click -> economy.openBaltop(click.player(), () -> economy.openWallet(click.player()))));
        }

        set(16, Button.of(Items.of(Material.WRITABLE_BOOK)
            .name(msg.get("economy.wallet.history-name"))
            .lore(msg.list("economy.wallet.history-lore"))
            .build(), click -> economy.openHistory(click.player(), () -> economy.openWallet(click.player()))));

        drawBack(18);
        set(22, menus.closeButton());
        fillEmpty(menus.filler());
    }
}

package dev.aktus.coresmp.module.economy;

import dev.aktus.coresmp.core.dialog.DialogClick;
import dev.aktus.coresmp.core.dialog.DialogInputSpec;
import dev.aktus.coresmp.core.dialog.DialogView;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.util.Money;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wallet → Pay: dialog 1 picks a recipient (online players) and an amount, dialog 2 confirms.
 * Who and how much are kept on the server between the two dialogs; the confirm dialog only sends "yes".
 */
final class PayFlow {

    /** The dropdown is meant for normal servers; beyond this, players are listed alphabetically and cut off. */
    private static final int MAX_RECIPIENTS = 200;

    private final EconomyModule economy;

    PayFlow(final EconomyModule economy) {
        this.economy = economy;
    }

    /**
     * @param preselect recipient to pre-select, or null
     * @param amountText what to pre-fill in the amount box
     * @param error      a red line explaining why the last attempt was rejected, or null
     */
    void open(final Player player, final UUID preselect, final String amountText, final Component error) {
        if (!player.hasPermission(EconomyModule.PERM_PAY)) {
            economy.messages().send(player, "general.no-permission");
            return;
        }
        final Messages msg = economy.messages();
        final Map<UUID, String> recipients = new LinkedHashMap<>();
        Bukkit.getOnlinePlayers().stream()
            .filter(p -> !p.getUniqueId().equals(player.getUniqueId()))
            .filter(player::canSee) // do not reveal vanished players
            .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER))
            .limit(MAX_RECIPIENTS)
            .forEach(p -> recipients.put(p.getUniqueId(), p.getName()));
        if (recipients.isEmpty()) {
            msg.send(player, "economy.pay.no-players");
            return;
        }
        final List<DialogInputSpec.Option> options = new ArrayList<>();
        recipients.forEach((uuid, name) -> options.add(new DialogInputSpec.Option(uuid.toString(), Component.text(name))));
        final String initial = preselect != null && recipients.containsKey(preselect)
            ? preselect.toString() : options.getFirst().id();
        final long balance = economy.service().cachedBalance(player.getUniqueId()).orElse(0);

        final DialogView.Builder view = DialogView.builder(msg.get("economy.pay.title"))
            .text(msg.get("economy.pay.body", Messages.raw("balance", economy.format(balance))));
        if (error != null) {
            view.text(error);
        }
        view.input(DialogInputSpec.choice("recipient", msg.get("economy.pay.recipient-label"), options, initial))
            .input(DialogInputSpec.text("amount", msg.get("economy.pay.amount-label"), amountText, 20))
            .button("next", msg.get("economy.pay.next-button"))
            .exit("cancel", msg.get("economy.pay.cancel-button"))
            .handler(click -> onDetails(click, recipients));
        economy.plugin().dialogs().open(player, view.build());
    }

    private void onDetails(final DialogClick click, final Map<UUID, String> recipients) {
        final Player player = click.player();
        if (click.is("cancel")) {
            economy.openWallet(player);
            return;
        }
        final Messages msg = economy.messages();
        // The router only accepts option ids we offered, so this is one of the listed UUIDs.
        final UUID recipient = UUID.fromString(click.response().text("recipient"));
        final String name = recipients.get(recipient);
        final String amountText = click.response().text("amount");
        final long amount = Money.tryParse(amountText);
        if (amount <= 0) {
            open(player, recipient, amountText, msg.get("economy.pay.error-invalid-amount"));
            return;
        }
        if (amount < economy.minPay()) {
            open(player, recipient, amountText, msg.get("economy.pay.error-min-amount",
                Messages.raw("min", economy.format(economy.minPay()))));
            return;
        }
        if (recipient.equals(player.getUniqueId()) || name == null) {
            open(player, null, amountText, msg.get("economy.pay.error-self"));
            return;
        }
        final long balance = economy.service().cachedBalance(player.getUniqueId()).orElse(0);
        if (amount > balance) {
            open(player, recipient, amountText, msg.get("economy.pay.error-insufficient",
                Messages.raw("balance", economy.format(balance))));
            return;
        }
        confirm(player, recipient, name, amount, amountText);
    }

    private void confirm(final Player player, final UUID recipient, final String name, final long amount,
                         final String amountText) {
        final Messages msg = economy.messages();
        final DialogView view = DialogView.builder(msg.get("economy.pay.confirm-title"))
            .text(msg.get("economy.pay.confirm-body",
                Messages.raw("amount", economy.format(amount)), Messages.raw("player", name)))
            .confirmation("confirm", msg.get("economy.pay.confirm-button"), "back", msg.get("economy.pay.back-button"))
            .handler(click -> {
                if (click.is("back")) {
                    open(player, recipient, amountText, null);
                } else {
                    execute(player, recipient, name, amount);
                }
            })
            .build();
        economy.plugin().dialogs().open(player, view);
    }

    private void execute(final Player player, final UUID recipient, final String name, final long amount) {
        final Messages msg = economy.messages();
        if (!player.hasPermission(EconomyModule.PERM_PAY)) {
            msg.send(player, "general.no-permission");
            return;
        }
        economy.plugin().tasks().then(economy.service().pay(player.getUniqueId(), recipient, amount), result -> {
            if (!result.success()) {
                msg.send(player, "economy.pay.failed", Messages.raw("reason", economy.reason(result.status())));
                return;
            }
            msg.send(player, "economy.pay.sent",
                Messages.raw("amount", economy.format(amount)), Messages.raw("player", name));
            final Player target = Bukkit.getPlayer(recipient);
            if (target != null) {
                msg.send(target, "economy.pay.received",
                    Messages.raw("amount", economy.format(amount)), Messages.raw("player", player.getName()));
            }
        }, error -> msg.send(player, "general.internal-error"));
    }
}

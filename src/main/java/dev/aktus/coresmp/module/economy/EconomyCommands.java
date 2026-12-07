package dev.aktus.coresmp.module.economy;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.player.PlayerRecord;
import dev.aktus.coresmp.core.util.Money;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /balance} (wallet GUI), {@code /baltop} (leaderboard GUI) and the admin {@code /eco give|take|set}.
 * Everything else in the economy is a button.
 */
final class EconomyCommands {

    private final EconomyModule economy;

    EconomyCommands(final EconomyModule economy) {
        this.economy = economy;
    }

    private static final SuggestionProvider<CommandSourceStack> ONLINE_PLAYERS = (ctx, builder) -> {
        final String typed = builder.getRemainingLowerCase();
        for (final Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                builder.suggest(player.getName());
            }
        }
        return builder.buildFuture();
    };

    void register(final Commands commands) {
        commands.register(Commands.literal("balance")
            .requires(src -> src.getSender().hasPermission(EconomyModule.PERM_BALANCE))
            .executes(ctx -> {
                if (ctx.getSource().getExecutor() instanceof Player player) {
                    economy.openWallet(player);
                } else {
                    economy.messages().send(ctx.getSource().getSender(), "general.player-only");
                }
                return Command.SINGLE_SUCCESS;
            })
            .then(Commands.argument("player", StringArgumentType.word())
                .requires(src -> src.getSender().hasPermission(EconomyModule.PERM_BALANCE_OTHERS))
                .suggests(ONLINE_PLAYERS)
                .executes(this::balanceOther))
            .build(), "Open your wallet", List.of("bal", "money", "wallet"));

        commands.register(Commands.literal("baltop")
            .requires(src -> src.getSender().hasPermission(EconomyModule.PERM_BALTOP))
            .executes(ctx -> {
                if (ctx.getSource().getExecutor() instanceof Player player) {
                    economy.openBaltop(player, null);
                } else {
                    printBaltop(ctx.getSource().getSender());
                }
                return Command.SINGLE_SUCCESS;
            })
            .build(), "Show the richest players", List.of("balancetop", "moneytop"));

        commands.register(Commands.literal("eco")
            .requires(src -> src.getSender().hasPermission(EconomyModule.PERM_ADMIN))
            .then(adminAction("give", "economy.eco.given",
                (target, amount) -> economy.service().deposit(target, amount, TxType.ADMIN_GIVE, null)))
            .then(adminAction("take", "economy.eco.taken",
                (target, amount) -> economy.service().withdraw(target, amount, TxType.ADMIN_TAKE, null)))
            .then(adminAction("set", "economy.eco.set",
                (target, amount) -> economy.service().set(target, amount, null)))
            .build(), "Change player balances (admin)", List.of("economy"));
    }

    @FunctionalInterface
    private interface AdminOperation {
        CompletableFuture<EconomyResult> apply(java.util.UUID target, long amount);
    }

    private LiteralArgumentBuilder<CommandSourceStack> adminAction(final String name, final String successKey,
                                                                   final AdminOperation operation) {
        return Commands.literal(name)
            .then(Commands.argument("player", StringArgumentType.word())
                .suggests(ONLINE_PLAYERS)
                .then(Commands.argument("amount", StringArgumentType.word())
                    .executes(ctx -> {
                        final CommandSender sender = ctx.getSource().getSender();
                        final String targetName = StringArgumentType.getString(ctx, "player");
                        final String amountText = StringArgumentType.getString(ctx, "amount");
                        final long amount = Money.tryParse(amountText);
                        // "set 0" is fine; give/take need a positive amount.
                        if (amount < 0 || (amount == 0 && !name.equals("set"))) {
                            economy.messages().send(sender, "general.invalid-amount", Messages.raw("input", amountText));
                            return 0;
                        }
                        withTarget(sender, targetName, target -> economy.plugin().tasks().then(
                            operation.apply(target.uuid(), amount),
                            result -> {
                                if (result.success()) {
                                    economy.messages().send(sender, successKey,
                                        Messages.raw("player", target.name()),
                                        Messages.raw("amount", economy.format(amount)),
                                        Messages.raw("balance", economy.format(result.balance())));
                                } else {
                                    economy.messages().send(sender, "economy.eco.failed",
                                        Messages.raw("player", target.name()),
                                        Messages.raw("reason", economy.reason(result.status())));
                                }
                            },
                            error -> economy.messages().send(sender, "general.internal-error")));
                        return Command.SINGLE_SUCCESS;
                    })));
    }

    private int balanceOther(final CommandContext<CommandSourceStack> ctx) {
        final CommandSender sender = ctx.getSource().getSender();
        withTarget(sender, StringArgumentType.getString(ctx, "player"), target ->
            economy.plugin().tasks().then(economy.service().balance(target.uuid()), balance ->
                    economy.messages().send(sender, "economy.balance-other",
                        Messages.raw("player", target.name()),
                        Messages.raw("balance", economy.format(balance.orElse(0)))),
                error -> economy.messages().send(sender, "general.internal-error")));
        return Command.SINGLE_SUCCESS;
    }

    /** Resolves a player name (online or offline) in the background, then runs {@code action} on the main thread. */
    private void withTarget(final CommandSender sender, final String name, final java.util.function.Consumer<PlayerRecord> action) {
        economy.plugin().tasks().then(economy.plugin().players().find(name), found -> {
            if (found.isEmpty()) {
                economy.messages().send(sender, "general.player-not-found", Messages.raw("player", name));
            } else {
                action.accept(found.get());
            }
        }, error -> economy.messages().send(sender, "general.internal-error"));
    }

    private void printBaltop(final CommandSender sender) {
        final Messages msg = economy.messages();
        sender.sendMessage(msg.get("economy.baltop.console-header",
            Messages.raw("age", String.valueOf(economy.baltop().ageSeconds()))));
        economy.baltop().entries().stream().limit(10).forEach(entry -> sender.sendMessage(
            msg.get("economy.baltop.console-line",
                Messages.raw("rank", String.valueOf(entry.rank())),
                Messages.raw("player", entry.name()),
                Messages.raw("balance", economy.format(entry.balance())))));
    }
}

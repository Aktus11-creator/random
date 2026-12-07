package dev.aktus.coresmp.core.command;

import com.mojang.brigadier.Command;
import dev.aktus.coresmp.CoreSMP;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.module.Module;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;

import java.util.List;
import java.util.logging.Level;
import java.util.stream.Collectors;

/** {@code /coresmp [version|reload]}. */
public final class CoreCommand {

    private final CoreSMP plugin;

    public CoreCommand(final CoreSMP plugin) {
        this.plugin = plugin;
    }

    public void register(final Commands commands) {
        commands.register(Commands.literal("coresmp")
            .executes(ctx -> version(ctx.getSource()))
            .then(Commands.literal("version").executes(ctx -> version(ctx.getSource())))
            .then(Commands.literal("reload")
                .requires(src -> src.getSender().hasPermission("coresmp.command.reload"))
                .executes(ctx -> {
                    try {
                        plugin.reload();
                        plugin.messages().send(ctx.getSource().getSender(), "general.reloaded");
                    } catch (final Exception e) {
                        plugin.getLogger().log(Level.SEVERE, "Reload failed", e);
                        plugin.messages().send(ctx.getSource().getSender(), "general.reload-failed",
                            Messages.raw("error", String.valueOf(e.getMessage())));
                    }
                    return Command.SINGLE_SUCCESS;
                }))
            .build(), "CoreSMP information and admin tools", List.of("csmp"));
    }

    private int version(final CommandSourceStack source) {
        final String modules = plugin.modules().stream().map(Module::id).collect(Collectors.joining(", "));
        plugin.messages().send(source.getSender(), "general.version",
            Messages.raw("version", plugin.getPluginMeta().getVersion()),
            Messages.raw("modules", modules.isEmpty() ? "none" : modules));
        return Command.SINGLE_SUCCESS;
    }
}

package me.aktus11.fasthoppers;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

final class FastHoppersCommand implements TabExecutor {

    private static final String PERMISSION = "fasthoppers.admin";
    private static final List<String> SUBCOMMANDS = List.of("reload", "info", "rescan");

    private final FastHoppersPlugin plugin;

    FastHoppersCommand(FastHoppersPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        PluginConfig cfg = plugin.config();
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage(cfg.message("no-permission"));
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                plugin.reload();
                sender.sendMessage(plugin.config().message("reloaded"));
            }
            case "rescan" -> {
                plugin.tracker().scanAll();
                sender.sendMessage(cfg.message("rescanned",
                        Placeholder.unparsed("count", String.valueOf(plugin.tracker().total()))));
            }
            case "info" -> {
                sender.sendMessage(cfg.message("info-header",
                        Placeholder.unparsed("total", String.valueOf(plugin.tracker().total()))));
                for (World world : plugin.getServer().getWorlds()) {
                    HopperSettings s = cfg.forWorld(world);
                    var status = s.enabled()
                            ? cfg.message("info-world-enabled",
                                    Placeholder.unparsed("interval", String.valueOf(s.intervalTicks())),
                                    Placeholder.unparsed("amount", String.valueOf(s.amount())))
                            : cfg.message("info-world-disabled");
                    sender.sendMessage(cfg.message("info-world",
                            Placeholder.unparsed("world", world.getName()),
                            Placeholder.unparsed("hoppers", String.valueOf(plugin.tracker().count(world))),
                            Placeholder.component("status", status)));
                }
            }
            default -> sender.sendMessage(cfg.message("usage", Placeholder.unparsed("label", label)));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1 || !sender.hasPermission(PERMISSION)) {
            return List.of();
        }
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return SUBCOMMANDS.stream().filter(s -> s.startsWith(prefix)).toList();
    }
}

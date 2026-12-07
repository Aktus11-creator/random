package dev.aktus.coresmp.core.message;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * messages.yml in MiniMessage format. Missing keys are copied in from the jar's defaults on every load, so
 * updates add new messages without touching edited ones.
 *
 * <p>Security: anything a player typed (names, home names, notes) must be passed with {@link #raw(String, String)}
 * ({@code Placeholder.unparsed}), which can never be read as MiniMessage tags.</p>
 */
public final class Messages {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Plugin plugin;
    private YamlConfiguration config = new YamlConfiguration();
    private TagResolver prefix = TagResolver.empty();

    public Messages(final Plugin plugin) {
        this.plugin = plugin;
    }

    public void load() throws IOException {
        final File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        final YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (InputStream in = plugin.getResource("messages.yml")) {
            if (in != null) {
                final YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
                loaded.setDefaults(defaults);
                loaded.options().copyDefaults(true);
                loaded.save(file);
            }
        }
        this.config = loaded;
        this.prefix = Placeholder.parsed("prefix", loaded.getString("prefix", ""));
    }

    /** An unparsed placeholder: safe for player-provided text. */
    public static TagResolver raw(final String key, final String value) {
        return Placeholder.unparsed(key, value == null ? "" : value);
    }

    /** A component placeholder. */
    public static TagResolver component(final String key, final Component value) {
        return Placeholder.component(key, value);
    }

    public String string(final String path) {
        final String value = config.getString(path);
        return value == null ? path : value;
    }

    public Component get(final String path, final TagResolver... resolvers) {
        return MM.deserialize(string(path), TagResolver.resolver(prefix, TagResolver.resolver(resolvers)));
    }

    public List<Component> list(final String path, final TagResolver... resolvers) {
        final List<String> lines = config.isList(path) ? config.getStringList(path) : List.of(string(path));
        final TagResolver all = TagResolver.resolver(prefix, TagResolver.resolver(resolvers));
        final List<Component> out = new ArrayList<>(lines.size());
        for (final String line : lines) {
            out.add(MM.deserialize(line, all));
        }
        return out;
    }

    /** Like {@link #get} but not italic, for item names. */
    public Component item(final String path, final TagResolver... resolvers) {
        return noItalic(get(path, resolvers));
    }

    /** Like {@link #list} but not italic, for item lore. */
    public List<Component> lore(final String path, final TagResolver... resolvers) {
        return list(path, resolvers).stream().map(Messages::noItalic).toList();
    }

    /** Sends a chat message; an empty message in messages.yml means "do not send". */
    public void send(final Audience audience, final String path, final TagResolver... resolvers) {
        if (string(path).isEmpty()) {
            return;
        }
        audience.sendMessage(get(path, resolvers));
    }

    public static Component noItalic(final Component component) {
        return Component.empty().decoration(TextDecoration.ITALIC, false).append(component);
    }
}

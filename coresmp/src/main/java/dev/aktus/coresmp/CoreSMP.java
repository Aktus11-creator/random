package dev.aktus.coresmp;

import dev.aktus.coresmp.core.command.CoreCommand;
import dev.aktus.coresmp.core.config.CoreConfig;
import dev.aktus.coresmp.core.db.Database;
import dev.aktus.coresmp.core.db.Schema;
import dev.aktus.coresmp.core.dialog.DialogRouter;
import dev.aktus.coresmp.core.hook.PlaceholderBridge;
import dev.aktus.coresmp.core.menu.Items;
import dev.aktus.coresmp.core.menu.MenuListener;
import dev.aktus.coresmp.core.menu.MenuService;
import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.module.Module;
import dev.aktus.coresmp.core.player.PlayerDataService;
import dev.aktus.coresmp.core.scheduler.Tasks;
import dev.aktus.coresmp.module.economy.EconomyModule;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;

/** Plugin entry point: builds the shared services, then every enabled module. */
public final class CoreSMP extends JavaPlugin {

    private final CoreConfig coreConfig = new CoreConfig(this);
    private final Messages messages = new Messages(this);
    private final Tasks tasks = new Tasks(this);
    private final List<Module> modules = new ArrayList<>();
    private Database database;
    private PlayerDataService players;
    private MenuService menus;
    private DialogRouter dialogs;
    private EconomyModule economy;
    private AutoCloseable placeholderHook;

    @Override
    public void onEnable() {
        try {
            coreConfig.load();
            messages.load();
        } catch (final Exception e) {
            getLogger().log(Level.SEVERE, "Could not load config.yml/messages.yml; disabling CoreSMP", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        try {
            database = new Database(coreConfig.database(), getLogger());
            database.migrate(Schema.MIGRATIONS);
        } catch (final Exception e) {
            getLogger().log(Level.SEVERE, "Could not open the database; disabling CoreSMP", e);
            if (database != null) {
                database.close();
                database = null;
            }
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Items.init(new NamespacedKey(this, "menu_item"));
        players = new PlayerDataService(database, tasks, messages, getLogger());
        menus = new MenuService(this, messages, coreConfig.clickCooldownMillis());
        dialogs = new DialogRouter(tasks, messages, getLogger(), coreConfig.dialogTimeoutSeconds());
        listen(players);
        listen(new MenuListener(menus));
        listen(dialogs);

        if (coreConfig.moduleEnabled("economy")) {
            economy = new EconomyModule(this);
            modules.add(economy);
        }
        for (final Module module : modules) {
            module.enable();
            getLogger().info("Enabled module: " + module.id());
        }
        players.loadOnlinePlayers();

        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            new CoreCommand(this).register(event.registrar());
            for (final Module module : modules) {
                module.registerCommands(event.registrar());
            }
        });

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            placeholderHook = PlaceholderBridge.register(this);
            getLogger().info("Registered PlaceholderAPI placeholders (%coresmp_...%).");
        }
    }

    @Override
    public void onDisable() {
        if (menus != null) {
            menus.closeAll();
        }
        if (dialogs != null) {
            dialogs.closeAll();
        }
        if (placeholderHook != null) {
            try {
                placeholderHook.close();
            } catch (final Exception e) {
                getLogger().log(Level.WARNING, "Could not unregister placeholders", e);
            }
        }
        final List<Module> reversed = new ArrayList<>(modules);
        Collections.reverse(reversed);
        for (final Module module : reversed) {
            try {
                module.disable();
            } catch (final RuntimeException e) {
                getLogger().log(Level.SEVERE, "Error disabling module " + module.id(), e);
            }
        }
        modules.clear();
        if (database != null) {
            database.close();
        }
    }

    /** Re-reads config.yml and messages.yml. Module toggles and storage need a restart. */
    public void reload() throws Exception {
        coreConfig.load();
        messages.load();
        menus.setCooldown(coreConfig.clickCooldownMillis());
        dialogs.setTimeout(coreConfig.dialogTimeoutSeconds());
        for (final Module module : modules) {
            module.reload();
        }
    }

    private void listen(final Listener listener) {
        getServer().getPluginManager().registerEvents(listener, this);
    }

    public CoreConfig coreConfig() {
        return coreConfig;
    }

    public Messages messages() {
        return messages;
    }

    public Tasks tasks() {
        return tasks;
    }

    public Database database() {
        return database;
    }

    public PlayerDataService players() {
        return players;
    }

    public MenuService menus() {
        return menus;
    }

    public DialogRouter dialogs() {
        return dialogs;
    }

    public List<Module> modules() {
        return Collections.unmodifiableList(modules);
    }

    public Optional<EconomyModule> economy() {
        return Optional.ofNullable(economy);
    }
}

package me.aktus11.fasthoppers;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class FastHoppersPlugin extends JavaPlugin {

    private PluginConfig config;
    private HopperTracker tracker;
    private BukkitTask engineTask;
    private BukkitTask rescanTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        config = new PluginConfig(getConfig(), getLogger());

        tracker = new HopperTracker();
        getServer().getPluginManager().registerEvents(tracker, this);
        tracker.scanAll();

        engineTask = getServer().getScheduler().runTaskTimer(this, new TransferEngine(this), 1L, 1L);
        scheduleRescan();

        PluginCommand command = getCommand("fasthoppers");
        if (command != null) {
            FastHoppersCommand executor = new FastHoppersCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
    }

    @Override
    public void onDisable() {
        if (engineTask != null) {
            engineTask.cancel();
        }
        if (rescanTask != null) {
            rescanTask.cancel();
        }
        if (tracker != null) {
            tracker.clear();
        }
    }

    void reload() {
        reloadConfig();
        config = new PluginConfig(getConfig(), getLogger());
        scheduleRescan();
    }

    private void scheduleRescan() {
        if (rescanTask != null) {
            rescanTask.cancel();
            rescanTask = null;
        }
        long period = config.rescanIntervalSeconds() * 20L;
        if (period > 0) {
            rescanTask = getServer().getScheduler().runTaskTimer(this, tracker::scanAll, period, period);
        }
    }

    PluginConfig config() {
        return config;
    }

    HopperTracker tracker() {
        return tracker;
    }
}

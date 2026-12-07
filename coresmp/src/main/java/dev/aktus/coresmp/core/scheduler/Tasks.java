package dev.aktus.coresmp.core.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Small helpers for hopping between the main thread and background work. */
public final class Tasks {

    private final Plugin plugin;
    private final Executor mainExecutor;

    public Tasks(final Plugin plugin) {
        this.plugin = plugin;
        this.mainExecutor = this::sync;
    }

    /** Runs on the main thread: now if already there, otherwise on the next tick. Dropped after disable. */
    public void sync(final Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /** An Executor that runs on the main thread, for {@code thenAcceptAsync(..., tasks.main())}. */
    public Executor main() {
        return mainExecutor;
    }

    public BukkitTask later(final Runnable task, final long delayTicks) {
        return Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks);
    }

    public BukkitTask timer(final Runnable task, final long delayTicks, final long periodTicks) {
        return Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
    }

    public BukkitTask asyncTimer(final Runnable task, final long delayTicks, final long periodTicks) {
        return Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, delayTicks, periodTicks);
    }

    /**
     * When {@code future} completes, runs {@code onSuccess} or {@code onError} on the main thread.
     * Errors are always logged.
     */
    public <T> void then(final CompletableFuture<T> future, final Consumer<? super T> onSuccess,
                         final Consumer<Throwable> onError) {
        future.whenComplete((value, error) -> sync(() -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Background task failed", error);
                onError.accept(error);
            } else {
                onSuccess.accept(value);
            }
        }));
    }
}

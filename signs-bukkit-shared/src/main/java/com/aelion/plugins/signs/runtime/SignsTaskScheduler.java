package com.aelion.plugins.signs.runtime;

import org.bukkit.Bukkit;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Lightweight scheduler facade that guards against {@link IllegalPluginAccessException}
 * during plugin disable/reload and enables unit testing without a live Bukkit server.
 */
public interface SignsTaskScheduler {

    interface TaskHandle {
        void cancel();
    }

    boolean isEnabled();

    TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks);

    boolean runSync(Runnable task);

    final class BukkitSchedulerAdapter implements SignsTaskScheduler {

        private final JavaPlugin plugin;

        public BukkitSchedulerAdapter(JavaPlugin plugin) {
            this.plugin = plugin;
        }

        @Override
        public boolean isEnabled() {
            return plugin != null && plugin.isEnabled();
        }

        @Override
        public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
            if (!isEnabled()) {
                return null;
            }
            try {
                final BukkitTask handle = Bukkit.getScheduler().runTaskTimer(plugin, task, delayTicks, periodTicks);
                return new TaskHandle() {
                    @Override
                    public void cancel() {
                        handle.cancel();
                    }
                };
            } catch (IllegalPluginAccessException ignored) {
                return null;
            }
        }

        @Override
        public boolean runSync(Runnable task) {
            if (!isEnabled() || task == null) {
                return false;
            }
            try {
                Bukkit.getScheduler().runTask(plugin, task);
                return true;
            } catch (IllegalPluginAccessException ignored) {
                return false;
            }
        }
    }
}

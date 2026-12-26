package com.aelion.plugins.signs;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.plugins.common.PluginsVersion;
import com.aelion.plugins.signs.command.SignsCommand;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.listener.SignInteractListener;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.wizard.SignWallWizard;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Shared enable/disable/reload for every Signs version band.
 */
public final class SignsBootstrap {

    private final JavaPlugin plugin;
    private final SignsPlatform platform;
    private SignStore store;
    private SignWallService wall;
    private SignWallWizard wizard;
    private AeroFleetService fleet;

    public SignsBootstrap(JavaPlugin plugin, SignsPlatform platform) {
        this.plugin = plugin;
        this.platform = platform;
    }

    public void enable() {
        plugin.saveDefaultConfig();
        store = new SignStore(plugin);
        store.load();
        SignsTaskScheduler scheduler = new SignsTaskScheduler.BukkitSchedulerAdapter(plugin);
        wall = new SignWallService(plugin.getLogger(), store, platform, scheduler);
        wizard = new SignWallWizard(store, wall, platform, scheduler);

        fleet = resolveFleet();
        if (fleet == null) {
            plugin.getLogger().severe("AelionAero fleet bridge not found. Install/enable Aelion Aero on this server.");
            plugin.getServer().getPluginManager().disablePlugin(plugin);
            return;
        }
        if (!fleet.isConfigured()) {
            plugin.getLogger().warning("Aero panel is not configured yet; signs will show searching until it is.");
        }

        SignsConfig config = SignsConfig.from(plugin.getConfig());
        if (!config.enabled()) {
            plugin.getLogger().info("Aelion Signs is disabled in config.yml");
            plugin.getServer().getPluginManager().disablePlugin(plugin);
            return;
        }

        wall.start(config, fleet);
        SignInteractListener interact = new SignInteractListener(store, wall, platform, wizard);
        plugin.getServer().getPluginManager().registerEvents(interact, plugin);
        interact.registerOpenSignGuard(plugin);

        SignsCommand command = new SignsCommand(store, wall, platform, wizard, new Runnable() {
            @Override
            public void run() {
                reloadAll();
            }
        });
        PluginCommand pluginCommand = plugin.getCommand("aesign");
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        if (store.isEmpty()) {
            plugin.getLogger().info("Aelion Signs enabled in zero-sign inert mode (v" + PluginsVersion.VERSION + ")");
        } else {
            plugin.getLogger().info("Aelion Signs enabled with " + store.size() + " signs (v" + PluginsVersion.VERSION + ")");
        }
    }

    public void disable() {
        if (wizard != null) {
            wizard.shutdown();
        }
        if (wall != null) {
            wall.stopTasks();
        }
        if (store != null) {
            // Never create or overwrite an empty signs.yml on zero-sign game servers.
            store.saveIfDirty();
        }
        plugin.getLogger().info("Aelion Signs disabled");
    }

    private void reloadAll() {
        plugin.reloadConfig();
        store.load();
        SignsConfig config = SignsConfig.from(plugin.getConfig());
        if (wizard != null) {
            wizard.shutdown();
        }
        wall.stopTasks();
        if (!config.enabled()) {
            plugin.getLogger().info("Aelion Signs is disabled in config.yml; tasks stopped.");
            return;
        }
        wall.start(config, fleet);
        if (!store.isEmpty()) {
            wall.reassignAndRender();
        }
    }

    private AeroFleetService resolveFleet() {
        RegisteredServiceProvider<AeroFleetService> rsp =
                plugin.getServer().getServicesManager().getRegistration(AeroFleetService.class);
        return rsp == null ? null : rsp.getProvider();
    }
}

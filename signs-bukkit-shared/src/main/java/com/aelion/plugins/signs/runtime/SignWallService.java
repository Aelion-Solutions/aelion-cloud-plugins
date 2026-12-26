package com.aelion.plugins.signs.runtime;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class SignWallService {

    static final long CLICK_COOLDOWN_MS = 750L;
    private static final long RENDER_ERROR_LOG_INTERVAL_MS = 60_000L;
    private static final int COOLDOWN_SWEEP_THRESHOLD = 64;

    private final Logger logger;
    private final SignStore store;
    private final SignsPlatform platform;
    private final SignsTaskScheduler scheduler;

    private SignsConfig config;
    private AeroFleetService fleet;
    private SignAssignmentEngine assignment;
    private SignRenderer renderer;
    private SignsTaskScheduler.TaskHandle animationTask;
    private SignsTaskScheduler.TaskHandle fleetTask;
    private SignsTaskScheduler.TaskHandle forcefieldTask;

    private final Map<UUID, Long> forcefieldCooldown = new HashMap<UUID, Long>();
    private final Map<UUID, Long> clickCooldown = new HashMap<UUID, Long>();
    private final Map<String, Long> lastRenderErrorAt = new HashMap<String, Long>();

    public SignWallService(JavaPlugin plugin, SignStore store, SignsPlatform platform) {
        this(
                plugin.getLogger(),
                store,
                platform,
                new SignsTaskScheduler.BukkitSchedulerAdapter(plugin)
        );
    }

    public SignWallService(
            Logger logger,
            SignStore store,
            SignsPlatform platform,
            SignsTaskScheduler scheduler
    ) {
        this.logger = logger == null ? Logger.getLogger(SignWallService.class.getName()) : logger;
        this.store = store;
        this.platform = platform;
        this.scheduler = scheduler;
    }

    public void start(SignsConfig config, AeroFleetService fleet) {
        stopTasks();
        this.config = config;
        this.fleet = fleet;
        this.assignment = new SignAssignmentEngine(config);
        this.renderer = new SignRenderer(config, platform);
        forcefieldCooldown.clear();
        clickCooldown.clear();
        lastRenderErrorAt.clear();

        syncTaskLifecycle();
    }

    /**
     * Zero-sign inert mode: periodic tasks ONLY run while enabled AND at least one sign exists.
     * When signs drop to 0, all periodic tasks are cancelled automatically; when the first sign
     * is bound, tasks start cleanly without requiring a restart or reload.
     */
    public void syncTaskLifecycle() {
        if (config == null || !config.enabled() || store.isEmpty() || !scheduler.isEnabled()) {
            stopTasks();
            return;
        }
        if (isTasksRunning()) {
            return;
        }

        long animTicks = Math.max(1L, config.animation().tickMs() / 50L);
        animationTask = scheduler.runTimer(new Runnable() {
            @Override
            public void run() {
                if (store.isEmpty()) {
                    stopTasks();
                    return;
                }
                renderer.tickAnimation();
                for (ManagedSign sign : store.all()) {
                    paintSign(sign, true);
                }
            }
        }, animTicks, animTicks);

        // Read Aero's volatile FleetSnapshotCache directly on the main thread — never call
        // fleet.refresh() here, because Aero already refreshes its snapshot cache in the background.
        long fleetTicks = Math.max(1L, config.fleetPollMs() / 50L);
        fleetTask = scheduler.runTimer(new Runnable() {
            @Override
            public void run() {
                if (store.isEmpty()) {
                    stopTasks();
                    return;
                }
                reassignAndRender();
            }
        }, fleetTicks, fleetTicks);

        if (config.forcefield().enabled()) {
            long interval = Math.max(1L, config.forcefield().checkIntervalTicks());
            forcefieldTask = scheduler.runTimer(new Runnable() {
                @Override
                public void run() {
                    if (store.isEmpty()) {
                        stopTasks();
                        return;
                    }
                    applyForcefield();
                }
            }, interval, interval);
        }
    }

    public boolean isTasksRunning() {
        return animationTask != null || fleetTask != null || forcefieldTask != null;
    }

    public void stopTasks() {
        if (animationTask != null) {
            animationTask.cancel();
            animationTask = null;
        }
        if (fleetTask != null) {
            fleetTask.cancel();
            fleetTask = null;
        }
        if (forcefieldTask != null) {
            forcefieldTask.cancel();
            forcefieldTask = null;
        }
    }

    /**
     * Call whenever signs are added, removed, or have their layout modified.
     */
    public void onSignsChanged() {
        pruneSignState();
        syncTaskLifecycle();
        if (!store.isEmpty()) {
            reassignAndRender();
        }
    }

    public void invalidateSign(String signKey) {
        if (renderer != null) {
            renderer.invalidate(signKey);
        }
    }

    public void onChunkLoad(String worldName, int chunkX, int chunkZ) {
        if (renderer == null || store.isEmpty()) {
            return;
        }
        renderer.invalidateChunk(worldName, chunkX, chunkZ, store.all());
        for (ManagedSign sign : store.all()) {
            if (worldName.equals(sign.world())
                    && (sign.x() >> 4) == chunkX
                    && (sign.z() >> 4) == chunkZ) {
                paintSign(sign, false);
            }
        }
    }

    public void onPlayerQuit(UUID playerId) {
        if (playerId == null) {
            return;
        }
        forcefieldCooldown.remove(playerId);
        clickCooldown.remove(playerId);
    }

    public boolean scheduleSyncIfEnabled(Runnable task) {
        return scheduler.runSync(task);
    }

    public SignsConfig config() {
        return config;
    }

    public Set<String> availableLayoutNames() {
        return config == null
                ? Collections.singleton(SignsConfig.DEFAULT_LAYOUT)
                : config.templateNames();
    }

    public List<String> availableGroupNames() {
        Set<String> names = new TreeSet<String>();
        if (fleet != null) {
            for (FleetGroupSnapshot group : fleet.listGroups()) {
                if (!Strings.isBlank(group.name())) {
                    names.add(group.name());
                }
            }
        }
        return new ArrayList<String>(names);
    }

    public void reassignAndRender() {
        if (fleet == null || assignment == null || renderer == null || store.isEmpty()) {
            return;
        }
        assignment.reassign(store.all(), fleet);
        for (ManagedSign sign : store.all()) {
            paintSign(sign, false);
        }
    }

    private void paintSign(ManagedSign sign, boolean animationFrame) {
        try {
            boolean ok = animationFrame ? renderer.renderAnimationFrame(sign) : renderer.render(sign);
            if (!ok) {
                logRenderFailure(sign.key(), "Sign tile update failed at " + sign.key());
            }
        } catch (RuntimeException ex) {
            logRenderFailure(sign.key(), "Sign render failed at " + sign.key() + ": " + ex.getMessage());
        }
    }

    private void logRenderFailure(String signKey, String message) {
        long now = System.currentTimeMillis();
        Long last = lastRenderErrorAt.get(signKey);
        if (last != null && now - last < RENDER_ERROR_LOG_INTERVAL_MS) {
            return;
        }
        lastRenderErrorAt.put(signKey, Long.valueOf(now));
        logger.warning(message);
    }

    private void pruneSignState() {
        Set<String> activeKeys = new HashSet<String>();
        for (ManagedSign sign : store.all()) {
            activeKeys.add(sign.key());
        }
        if (renderer != null) {
            renderer.pruneToKeys(activeKeys);
        }
        Iterator<String> it = lastRenderErrorAt.keySet().iterator();
        while (it.hasNext()) {
            if (!activeKeys.contains(it.next())) {
                it.remove();
            }
        }
    }

    public boolean tryConnect(Player player, ManagedSign sign) {
        if (fleet == null || Strings.isBlank(sign.assignedProxyName()) || !sign.assignedJoinable()) {
            return false;
        }
        return fleet.connectPlayer(player.getUniqueId(), sign.assignedProxyName());
    }

    /**
     * Checks and updates per-player sign click cooldown (evicted on quit and on expiry sweep).
     *
     * @return {@code true} if the click is rate-limited and should be ignored
     */
    public boolean isClickOnCooldown(UUID playerId, long nowMs) {
        if (playerId == null) {
            return false;
        }
        if (clickCooldown.size() > COOLDOWN_SWEEP_THRESHOLD) {
            sweepExpired(clickCooldown, nowMs, CLICK_COOLDOWN_MS);
        }
        Long last = clickCooldown.get(playerId);
        if (last != null && nowMs - last < CLICK_COOLDOWN_MS) {
            return true;
        }
        clickCooldown.put(playerId, Long.valueOf(nowMs));
        return false;
    }

    int forcefieldCooldownSize() {
        return forcefieldCooldown.size();
    }

    int clickCooldownSize() {
        return clickCooldown.size();
    }

    /**
     * Records a forcefield push timestamp and evicts expired entries when the map grows.
     * Package-private for unit tests.
     */
    boolean checkAndRecordForcefieldCooldown(UUID playerId, long nowMs, long cooldownMs) {
        if (forcefieldCooldown.size() > COOLDOWN_SWEEP_THRESHOLD) {
            sweepExpired(forcefieldCooldown, nowMs, cooldownMs);
        }
        Long last = forcefieldCooldown.get(playerId);
        if (last != null && nowMs - last < cooldownMs) {
            return false;
        }
        forcefieldCooldown.put(playerId, Long.valueOf(nowMs));
        return true;
    }

    private static void sweepExpired(Map<UUID, Long> map, long nowMs, long ttlMs) {
        long effectiveTtl = Math.max(1000L, ttlMs);
        Iterator<Map.Entry<UUID, Long>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            if (nowMs - entry.getValue().longValue() >= effectiveTtl) {
                it.remove();
            }
        }
    }

    /**
     * Dump fleet / filter debug lines for {@code /aesign debug}.
     */
    public List<String> debugLines(String groupFilter) {
        List<String> lines = new ArrayList<String>();
        if (fleet == null) {
            lines.add("&cFleet service unavailable");
            return lines;
        }
        if (!fleet.isConfigured()) {
            lines.add("&eAero panel not configured");
        }
        String want = groupFilter == null ? null : groupFilter.toLowerCase(Locale.ROOT);
        int groups = 0;
        for (FleetGroupSnapshot group : fleet.listGroups()) {
            groups++;
            if (want != null && (group.name() == null || !group.name().toLowerCase(Locale.ROOT).equals(want))) {
                continue;
            }
            lines.add("&6Group &f" + group.name()
                    + " &7live=&f" + group.liveStatus()
                    + " &7players=&f" + group.currentPlayers() + "/" + group.maxPlayers()
                    + " &7members=&f" + group.memberCount());
            MemberFilterSpec filter = config == null
                    ? MemberFilterSpec.empty()
                    : config.memberFilterFor(group.name());
            for (FleetServerSnapshot m : group.members()) {
                String explain = filter.explain(m);
                lines.add("  &7- &f" + m.name()
                        + " &7id=&f" + m.id()
                        + " &7live=&f" + m.liveStatus()
                        + " &7joinable=&f" + m.joinable()
                        + " &7players=&f" + m.currentPlayers() + "/" + m.maxPlayers()
                        + " &7motd=&f" + (m.motd() == null ? "(none)" : m.motd())
                        + " &7filter=&f" + explain);
            }
        }
        if (want != null && lines.size() <= (fleet.isConfigured() ? 0 : 1)) {
            lines.add("&cNo group named &e" + groupFilter);
        } else if (groups == 0) {
            lines.add("&eNo groups from Aero (cache empty?)");
        }
        lines.add("&7Managed signs: &f" + store.size()
                + " &7(tasks=" + (isTasksRunning() ? "active" : "inert") + ")");
        for (ManagedSign sign : store.all()) {
            if (want != null && !sign.targetGroup().toLowerCase(Locale.ROOT).equals(want)) {
                continue;
            }
            lines.add("  &7sign &f" + sign.key()
                    + " &7group=&f" + sign.targetGroup()
                    + " &7layout=&f" + (sign.layoutName() == null ? SignsConfig.DEFAULT_LAYOUT : sign.layoutName())
                    + " &7state=&f" + sign.wallState()
                    + " &7assigned=&f" + (sign.assignedServerId() == null ? "-" : sign.assignedDisplayName())
                    + " &7joinable=&f" + sign.assignedJoinable());
        }
        return lines;
    }

    private void applyForcefield() {
        if (config == null || !config.forcefield().enabled()) {
            return;
        }
        ForcefieldConfig ff = config.forcefield();
        double radius = Math.max(0.1, ff.radius());
        double height = Math.max(0.1, ff.height());
        String bypass = ff.bypassPermission();
        long now = System.currentTimeMillis();
        if (!forcefieldCooldown.isEmpty()) {
            sweepExpired(forcefieldCooldown, now, ff.cooldownMs());
        }

        for (ManagedSign sign : store.all()) {
            SignLayoutState state = SignLayoutState.fromConfigKey(sign.wallState());
            if (!ff.applyWhen().contains(state)) {
                continue;
            }
            Location loc = sign.location();
            if (loc == null || loc.getWorld() == null) {
                continue;
            }
            Location center = loc.clone().add(0.5, 0.5 + ff.yOffset(), 0.5);
            for (Player player : loc.getWorld().getPlayers()) {
                if (player.hasPermission(bypass) || player.hasPermission("aelion.signs.knockback.bypass")) {
                    continue;
                }
                if (!inside(player.getLocation(), center, ff.shape(), radius, height)) {
                    continue;
                }
                if (!checkAndRecordForcefieldCooldown(player.getUniqueId(), now, ff.cooldownMs())) {
                    continue;
                }

                Vector push = player.getLocation().toVector().subtract(center.toVector());
                if (push.lengthSquared() < 1.0E-4) {
                    push = player.getLocation().getDirection().multiply(-1);
                }
                push = push.normalize().multiply(ff.strength()).setY(ff.verticalStrength());
                player.setVelocity(push);

                if (ff.particlesEnabled()) {
                    platform.spawnForcefieldParticles(player.getLocation(), ff.particleType(), ff.particleCount());
                }
                playSound(player.getLocation(), ff);
            }
        }
    }

    private static boolean inside(
            Location playerLoc,
            Location center,
            ForcefieldShape shape,
            double radius,
            double height
    ) {
        if (playerLoc.getWorld() != center.getWorld()) {
            return false;
        }
        if (shape == ForcefieldShape.BOX) {
            return Math.abs(playerLoc.getX() - center.getX()) <= radius
                    && Math.abs(playerLoc.getZ() - center.getZ()) <= radius
                    && Math.abs(playerLoc.getY() - center.getY()) <= height;
        }
        return playerLoc.distanceSquared(center) <= radius * radius;
    }

    private void playSound(Location location, ForcefieldConfig ff) {
        if (!ff.soundEnabled() || Strings.isBlank(ff.soundType())) {
            return;
        }
        try {
            Sound sound = Sound.valueOf(ff.soundType().toUpperCase(Locale.ROOT));
            location.getWorld().playSound(location, sound, ff.soundVolume(), ff.soundPitch());
        } catch (IllegalArgumentException ignored) {
            // Sound enum name not present on this band.
        }
    }
}

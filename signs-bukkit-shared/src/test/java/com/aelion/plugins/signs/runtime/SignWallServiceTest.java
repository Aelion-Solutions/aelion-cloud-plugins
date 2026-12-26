package com.aelion.plugins.signs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.store.SignStore;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignWallServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void zeroSignInertModeSchedulesNoTasksAndNeverWritesEmptySignsYml() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.load();
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(true), fleet);

        assertFalse(service.isTasksRunning(), "Zero signs must stay inert with no scheduled tasks");
        assertEquals(0, scheduler.activeTimerCount());
        assertEquals(0, fleet.refreshCalls.get());

        // Simulating plugin disable with zero signs must not create signs.yml
        store.saveIfDirty();
        assertFalse(new File(tempDir.toFile(), "signs.yml").exists(), "Must not create empty signs.yml on disable");
    }

    @Test
    void tasksActivateOnFirstSignAndPauseAgainWhenAllSignsRemoved() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        CountingFleet fleet = new CountingFleet();
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(true), fleet);
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());

        // Bind first sign -> tasks start lazily
        store.put(new ManagedSign("world", 1, 64, 1, "bedwars", null));
        service.onSignsChanged();
        assertTrue(service.isTasksRunning());
        assertEquals(3, scheduler.activeTimerCount(), "animation + fleet + forcefield timers should start");

        // Run all scheduled timers 25 times -> MUST NEVER call fleet.refresh()!
        for (int i = 0; i < 25; i++) {
            scheduler.runAllTimersOnce();
        }
        assertEquals(0, fleet.refreshCalls.get(), "SignWallService must read Aero cache, never call fleet.refresh()");
        assertTrue(fleet.listGroupsCalls.get() >= 25, "Fleet timer should read cached listGroups()");

        // Remove last sign -> tasks pause cleanly back to inert mode
        store.removeAll();
        service.onSignsChanged();
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());
    }

    @Test
    void disabledConfigStopsTasksEvenWhenSignsExist() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.put(new ManagedSign("world", 1, 64, 1, "bedwars", null));
        FakeScheduler scheduler = new FakeScheduler(true);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        service.start(defaultConfig(false), new CountingFleet());
        assertFalse(service.isTasksRunning());
        assertEquals(0, scheduler.activeTimerCount());
    }

    @Test
    void scheduleSyncGuardsDisabledPlugin() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(false);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        AtomicInteger ran = new AtomicInteger();
        assertFalse(service.scheduleSyncIfEnabled(new Runnable() {
            @Override
            public void run() {
                ran.incrementAndGet();
            }
        }));
        assertEquals(0, ran.get());
    }

    @Test
    void cooldownMapsEvictOnQuitAndOnExpirySweep() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        FakeScheduler scheduler = new FakeScheduler(true);
        SignWallService service = new SignWallService(
                Logger.getAnonymousLogger(),
                store,
                noopPlatform(),
                scheduler
        );

        UUID p1 = UUID.randomUUID();
        assertTrue(service.checkAndRecordForcefieldCooldown(p1, 1000L, 250L));
        assertFalse(service.checkAndRecordForcefieldCooldown(p1, 1100L, 250L));
        assertFalse(service.isClickOnCooldown(p1, 1000L));
        assertTrue(service.isClickOnCooldown(p1, 1200L));

        // Quit immediately evicts both maps
        service.onPlayerQuit(p1);
        assertEquals(0, service.forcefieldCooldownSize());
        assertEquals(0, service.clickCooldownSize());

        // Populate >64 old entries and verify sweep evicts expired entries
        for (int i = 0; i < 80; i++) {
            service.checkAndRecordForcefieldCooldown(UUID.randomUUID(), 1000L, 250L);
            service.isClickOnCooldown(UUID.randomUUID(), 1000L);
        }
        // Trigger sweep after TTL elapsed
        service.checkAndRecordForcefieldCooldown(UUID.randomUUID(), 10_000L, 250L);
        service.isClickOnCooldown(UUID.randomUUID(), 10_000L);
        assertEquals(1, service.forcefieldCooldownSize());
        assertEquals(1, service.clickCooldownSize());
    }

    private static SignsConfig defaultConfig(boolean enabled) {
        AnimationConfig anim = new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0);
        ForcefieldConfig ff = new ForcefieldConfig(
                true,
                ForcefieldShape.SPHERE,
                1.0,
                2.0,
                0.0,
                0.8,
                0.25,
                5L,
                250L,
                "aelion.signs.forcefield.bypass",
                EnumSet.allOf(SignLayoutState.class),
                false,
                "CRIT",
                3,
                false,
                "ENTITY_PLAYER_ATTACK_KNOCKBACK",
                0.4f,
                1.2f
        );
        return new SignsConfig(
                enabled,
                2000L,
                true,
                anim,
                ff,
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, java.util.Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>()
        );
    }

    private static SignsPlatform noopPlatform() {
        return new SignsPlatform() {
            @Override
            public void setBehindBlock(Block signBlock, Material material) {
            }

            @Override
            public Block getTargetBlock(Player player, int maxDistance) {
                return null;
            }

            @Override
            public boolean writeSignLines(Block signBlock, String[] lines) {
                return true;
            }
        };
    }

    static final class FakeScheduler implements SignsTaskScheduler {
        private boolean enabled;
        private final List<FakeTask> timers = new ArrayList<FakeTask>();

        FakeScheduler(boolean enabled) {
            this.enabled = enabled;
        }

        void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        int activeTimerCount() {
            int count = 0;
            for (FakeTask t : timers) {
                if (!t.cancelled) {
                    count++;
                }
            }
            return count;
        }

        void runAllTimersOnce() {
            List<FakeTask> copy = new ArrayList<FakeTask>(timers);
            for (FakeTask t : copy) {
                if (!t.cancelled) {
                    t.task.run();
                }
            }
        }

        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
            if (!enabled) {
                return null;
            }
            FakeTask fake = new FakeTask(task);
            timers.add(fake);
            return fake;
        }

        @Override
        public boolean runSync(Runnable task) {
            if (!enabled) {
                return false;
            }
            task.run();
            return true;
        }

        private static final class FakeTask implements TaskHandle {
            final Runnable task;
            boolean cancelled;

            FakeTask(Runnable task) {
                this.task = task;
            }

            @Override
            public void cancel() {
                cancelled = true;
            }
        }
    }

    private static final class CountingFleet implements AeroFleetService {
        final AtomicInteger refreshCalls = new AtomicInteger();
        final AtomicInteger listGroupsCalls = new AtomicInteger();

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public void refresh() {
            refreshCalls.incrementAndGet();
        }

        @Override
        public List<FleetServerSnapshot> listServers() {
            return Collections.emptyList();
        }

        @Override
        public List<FleetGroupSnapshot> listGroups() {
            listGroupsCalls.incrementAndGet();
            return Collections.emptyList();
        }

        @Override
        public boolean connectPlayer(UUID playerId, String proxyServerName) {
            return false;
        }

        @Override
        public boolean kickPlayer(UUID playerId, String message) {
            return false;
        }

        @Override
        public boolean transferToServer(UUID playerId, String serverIdOrName) {
            return false;
        }

        @Override
        public boolean transferToGroup(UUID playerId, String groupIdOrName) {
            return false;
        }
    }
}

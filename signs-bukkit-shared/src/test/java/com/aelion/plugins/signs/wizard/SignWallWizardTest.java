package com.aelion.plugins.signs.wizard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.aero.api.AeroFleetService;
import com.aelion.aero.api.FleetGroupSnapshot;
import com.aelion.aero.api.FleetServerSnapshot;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationMode;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.ForcefieldConfig;
import com.aelion.plugins.signs.config.ForcefieldShape;
import com.aelion.plugins.signs.config.MemberFilterSpec;
import com.aelion.plugins.signs.config.SignLayoutFrame;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignWallWizardTest {

    @TempDir
    Path tempDir;

    @Test
    void gridWizardDetects2x3WallCommitsAndSupportsPostConfirmUndo() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        // Pre-existing sign in one slot to verify undo restores overwritten signs cleanly
        store.put(new ManagedSign("lobby", 10, 66, 0, "old-group", null, "compact"));

        TestScheduler scheduler = new TestScheduler();
        SignWallService wall = new SignWallService(Logger.getAnonymousLogger(), store, noopPlatform(), scheduler);
        wall.start(configWithTemplates("compact", "game-state", "lobby"), emptyFleet());
        SignWallWizard wizard = new SignWallWizard(store, wall, noopPlatform(), scheduler);

        UUID admin = UUID.randomUUID();
        long t = System.currentTimeMillis();

        // Start session
        SignWallWizard.WizardFeedback start = wizard.startSession(admin, "bedwars", "game-state", null, WizardMode.GRID, t);
        assertTrue(wizard.hasActiveSession(admin, t));
        assertTrue(wizard.isActionBarTaskRunning());
        assertNotNull(start.actionBarMessage());
        assertEquals(WizardStep.SELECT_CORNER_1, wizard.sessionFor(admin, t).step());

        // Define a 2-row x 3-col wall of signs (plus 1 non-sign air gap at (11,65,0) skipped)
        final Set<BlockPos> worldSigns = new HashSet<BlockPos>(Arrays.asList(
                new BlockPos("lobby", 10, 66, 0),
                new BlockPos("lobby", 11, 66, 0),
                new BlockPos("lobby", 12, 66, 0),
                new BlockPos("lobby", 10, 65, 0),
                new BlockPos("lobby", 12, 65, 0)
        ));
        WizardGridScanner.SignBlockPredicate predicate = new WizardGridScanner.SignBlockPredicate() {
            @Override
            public boolean isSign(String world, int x, int y, int z) {
                return worldSigns.contains(new BlockPos(world, x, y, z));
            }
        };

        // Click corner 1
        wizard.handleSignClick(admin, new BlockPos("lobby", 10, 66, 0), predicate, t + 100);
        assertEquals(WizardStep.SELECT_CORNER_2, wizard.sessionFor(admin, t + 100).step());

        // Click corner 2 -> auto-detects 5 signs in 2x3 grid sorted top-row first
        SignWallWizard.WizardFeedback detected = wizard.handleSignClick(
                admin,
                new BlockPos("lobby", 12, 65, 0),
                predicate,
                t + 200
        );
        assertEquals(WizardStep.CONFIRM, wizard.sessionFor(admin, t + 200).step());
        assertEquals(5, wizard.sessionFor(admin, t + 200).selectedSigns().size());
        assertEquals(2, wizard.sessionFor(admin, t + 200).detectedRows());
        assertEquals(3, wizard.sessionFor(admin, t + 200).detectedCols());
        assertEquals(new BlockPos("lobby", 10, 66, 0), wizard.sessionFor(admin, t + 200).selectedSigns().get(0));
        assertEquals(new BlockPos("lobby", 12, 65, 0), wizard.sessionFor(admin, t + 200).selectedSigns().get(4));
        assertTrue(detected.chatMessage().contains("2x3"));

        // Confirm commits all 5 signs with layout "game-state"
        SignWallWizard.WizardFeedback confirmed = wizard.confirm(admin);
        assertFalse(wizard.hasActiveSession(admin, t + 300));
        assertFalse(wizard.isActionBarTaskRunning(), "Actionbar reminder stops once no sessions remain");
        assertTrue(confirmed.chatMessage().contains("Bound"));
        assertEquals(5, store.size());
        assertEquals("bedwars", store.getAt("lobby", 10, 66, 0).targetGroup());
        assertEquals("game-state", store.getAt("lobby", 10, 66, 0).layoutName());
        assertEquals("game-state", store.getAt("lobby", 12, 65, 0).layoutName());

        // Post-confirm undo removes the 4 newly added signs AND restores the original sign at (10,66,0)
        SignWallWizard.WizardFeedback undone = wizard.undo(admin, t + 500);
        assertTrue(undone.chatMessage().contains("Undid"));
        assertEquals(1, store.size());
        ManagedSign restored = store.getAt("lobby", 10, 66, 0);
        assertNotNull(restored);
        assertEquals("old-group", restored.targetGroup());
        assertEquals("compact", restored.layoutName());
    }

    @Test
    void sequentialClickModeToggleUndoAndCancel() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        TestScheduler scheduler = new TestScheduler();
        SignWallService wall = new SignWallService(Logger.getAnonymousLogger(), store, noopPlatform(), scheduler);
        wall.start(configWithTemplates("compact", "lobby"), emptyFleet());
        SignWallWizard wizard = new SignWallWizard(store, wall, noopPlatform(), scheduler);

        UUID admin = UUID.randomUUID();
        long t = System.currentTimeMillis();

        wizard.startSession(admin, "hub", "lobby", null, WizardMode.CLICK, t);
        assertEquals(WizardStep.CLICK_SEQUENCE, wizard.sessionFor(admin, t).step());

        BlockPos p1 = new BlockPos("lobby", 0, 64, 0);
        BlockPos p2 = new BlockPos("lobby", 1, 64, 0);
        BlockPos p3 = new BlockPos("lobby", 2, 64, 0);
        WizardGridScanner.SignBlockPredicate alwaysSign = new WizardGridScanner.SignBlockPredicate() {
            @Override
            public boolean isSign(String world, int x, int y, int z) {
                return true;
            }
        };

        wizard.handleSignClick(admin, p1, alwaysSign, t + 10);
        wizard.handleSignClick(admin, p2, alwaysSign, t + 20);
        wizard.handleSignClick(admin, p3, alwaysSign, t + 30);
        assertEquals(3, wizard.sessionFor(admin, t + 30).selectedSigns().size());

        // Clicking an already-selected sign toggles it off
        wizard.handleSignClick(admin, p2, alwaysSign, t + 40);
        assertEquals(Arrays.asList(p1, p3), wizard.sessionFor(admin, t + 40).selectedSigns());

        // Undo pops last clicked sign (p3)
        wizard.undo(admin, t + 50);
        assertEquals(Collections.singletonList(p1), wizard.sessionFor(admin, t + 50).selectedSigns());

        // Change layout mid-session (rejects unknown, accepts known)
        SignWallWizard.WizardFeedback badLayout = wizard.setLayout(admin, "nonexistent", t + 60);
        assertTrue(badLayout.chatMessage().contains("Unknown layout"));
        assertEquals("lobby", wizard.sessionFor(admin, t + 60).layoutName());

        wizard.setLayout(admin, "compact", t + 70);
        assertEquals("compact", wizard.sessionFor(admin, t + 70).layoutName());

        // Cancel leaves store untouched and stops actionbar task
        wizard.cancel(admin);
        assertFalse(wizard.hasActiveSession(admin, t + 80));
        assertFalse(wizard.isActionBarTaskRunning());
        assertEquals(0, store.size());
    }

    @Test
    void gridScannerRejectsCrossWorldAndOversizedVolume() {
        WizardGridScanner.SignBlockPredicate alwaysSign = new WizardGridScanner.SignBlockPredicate() {
            @Override
            public boolean isSign(String world, int x, int y, int z) {
                return true;
            }
        };
        WizardGridScanner.ScanResult crossWorld = WizardGridScanner.scan(
                new BlockPos("world_a", 0, 64, 0),
                new BlockPos("world_b", 2, 64, 0),
                alwaysSign
        );
        assertFalse(crossWorld.ok());
        assertTrue(crossWorld.error().contains("same world"));

        WizardGridScanner.ScanResult huge = WizardGridScanner.scan(
                new BlockPos("world", 0, 0, 0),
                new BlockPos("world", 50, 50, 50),
                alwaysSign
        );
        assertFalse(huge.ok());
        assertTrue(huge.error().contains("too large"));
    }

    @Test
    void sessionExpiresOnIdleTimeoutAndCleansUpOnQuit() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        TestScheduler scheduler = new TestScheduler();
        SignWallService wall = new SignWallService(Logger.getAnonymousLogger(), store, noopPlatform(), scheduler);
        wall.start(configWithTemplates("compact"), emptyFleet());
        SignWallWizard wizard = new SignWallWizard(store, wall, noopPlatform(), scheduler);

        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        wizard.startSession(p1, "bw", null, null, WizardMode.GRID, 1000L);
        wizard.startSession(p2, "sw", null, null, WizardMode.GRID, 1000L);
        assertEquals(2, wizard.activeSessionCount());

        wizard.onPlayerQuit(p1);
        assertEquals(1, wizard.activeSessionCount());
        assertNull(wizard.sessionFor(p1));

        // Advance past idle timeout
        wizard.tickActionBars(1000L + SignWallWizard.SESSION_TIMEOUT_MS + 1L);
        assertEquals(0, wizard.activeSessionCount());
        assertFalse(wizard.isActionBarTaskRunning());
    }

    private static SignsConfig configWithTemplates(String... names) {
        Map<String, Map<SignLayoutState, SignLayoutsHolder>> templates =
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>();
        for (String name : names) {
            Map<SignLayoutState, SignLayoutsHolder> states =
                    new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class);
            states.put(
                    SignLayoutState.ONLINE,
                    new SignLayoutsHolder(
                            0,
                            AnimationMode.LOOP,
                            Collections.singletonList(new SignLayoutFrame(Arrays.asList(name, "%name%", "", ""), Material.GOLD_BLOCK))
                    )
            );
            templates.put(name, states);
        }
        return new SignsConfig(
                true,
                2000L,
                true,
                new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0),
                new ForcefieldConfig(
                        false,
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
                ),
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class),
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>(),
                templates,
                new HashMap<String, String>()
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

    private static AeroFleetService emptyFleet() {
        return new AeroFleetService() {
            @Override
            public boolean isConfigured() {
                return true;
            }

            @Override
            public void refresh() {
            }

            @Override
            public List<FleetServerSnapshot> listServers() {
                return Collections.emptyList();
            }

            @Override
            public List<FleetGroupSnapshot> listGroups() {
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
        };
    }

    private static final class TestScheduler implements SignsTaskScheduler {
        private final List<TaskHandle> handles = new ArrayList<TaskHandle>();

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public TaskHandle runTimer(Runnable task, long delayTicks, long periodTicks) {
            TaskHandle h = new TaskHandle() {
                @Override
                public void cancel() {
                }
            };
            handles.add(h);
            return h;
        }

        @Override
        public boolean runSync(Runnable task) {
            task.run();
            return true;
        }
    }
}

package com.aelion.plugins.signs.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class SignRendererTest {

    @Test
    void staticLayoutDoesNotPaintOnAnimationTick() {
        SignLayoutsHolder staticLayout = new SignLayoutsHolder(
                0,
                AnimationMode.LOOP,
                Collections.singletonList(new SignLayoutFrame(Collections.<String>emptyList(), null))
        );
        assertFalse(SignRenderer.paintsOnAnimationTick(staticLayout));
        assertFalse(SignRenderer.paintsOnAnimationTick(SignLayoutsHolder.empty()));
        assertFalse(SignRenderer.paintsOnAnimationTick(null));
    }

    @Test
    void animatedLayoutPaintsOnAnimationTick() {
        SignLayoutsHolder animated = new SignLayoutsHolder(
                1.0,
                AnimationMode.LOOP,
                Collections.singletonList(new SignLayoutFrame(Collections.<String>emptyList(), null))
        );
        assertTrue(SignRenderer.paintsOnAnimationTick(animated));
    }

    @Test
    void diffCacheSkipsRedundant20HzAnimationWritesUntilFrameChanges() {
        SignLayoutsHolder searching = new SignLayoutsHolder(
                1.0, // 1 frame per second = 20 ticks per frame at 50ms tick-ms
                AnimationMode.LOOP,
                Arrays.asList(
                        new SignLayoutFrame(Arrays.asList("[Aelion]", "Searching", ".", ""), Material.REDSTONE_BLOCK),
                        new SignLayoutFrame(Arrays.asList("[Aelion]", "Searching", "..", ""), Material.REDSTONE_BLOCK)
                )
        );
        Map<SignLayoutState, SignLayoutsHolder> defaults =
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class);
        defaults.put(SignLayoutState.SEARCHING, searching);

        SignsConfig config = testConfig(defaults, Collections.<String, Map<SignLayoutState, SignLayoutsHolder>>emptyMap());
        SignRenderer renderer = new SignRenderer(config, null);
        ManagedSign sign = new ManagedSign("world", 0, 64, 0, "bedwars", null);
        RecordingTarget target = new RecordingTarget();

        // Simulate 20 ticks (1 full second) -> frame 0 stays identical for ticks 0..19
        for (int tick = 0; tick < 20; tick++) {
            renderer.renderToTarget(sign, true, target);
            renderer.tickAnimation();
        }
        assertEquals(1, target.writes.size(), "Identical frames must skip redundant sign.update(true) writes");
        assertArrayEquals(new String[]{"[Aelion]", "Searching", ".", ""}, target.writes.get(0).lines);
        assertTrue(target.writes.get(0).behindChanged);

        // Tick 20 advances to frame 1 -> exactly 1 more write, and behind material did NOT change!
        renderer.renderToTarget(sign, true, target);
        assertEquals(2, target.writes.size());
        assertArrayEquals(new String[]{"[Aelion]", "Searching", "..", ""}, target.writes.get(1).lines);
        assertFalse(target.writes.get(1).behindChanged, "Same behind block should not re-trigger setBehindBlock");

        // Invalidate chunk forces repaint even when content is unchanged
        renderer.invalidateChunk("world", 0, 0, Collections.singletonList(sign));
        renderer.renderToTarget(sign, false, target);
        assertEquals(3, target.writes.size());
        assertTrue(target.writes.get(2).behindChanged);
    }

    @Test
    void pruneToKeysEvictsRemovedSignCaches() {
        SignLayoutsHolder searching = new SignLayoutsHolder(
                1.0,
                AnimationMode.LOOP,
                Collections.singletonList(new SignLayoutFrame(Arrays.asList("a", "b", "c", "d"), Material.GOLD_BLOCK))
        );
        Map<SignLayoutState, SignLayoutsHolder> defaults =
                new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class);
        defaults.put(SignLayoutState.SEARCHING, searching);

        AnimationConfig perSign = new AnimationConfig(50L, AnimationSyncMode.PER_SIGN, false, 32.0);
        SignsConfig config = new SignsConfig(
                true,
                2000L,
                true,
                perSign,
                defaultForcefield(),
                defaults,
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>()
        );
        SignRenderer renderer = new SignRenderer(config, null);
        ManagedSign s1 = new ManagedSign("world", 1, 64, 1, "bw", null);
        ManagedSign s2 = new ManagedSign("world", 2, 64, 1, "bw", null);
        RecordingTarget target = new RecordingTarget();

        renderer.renderToTarget(s1, true, target);
        renderer.renderToTarget(s2, true, target);
        assertEquals(2, renderer.cachedRenderCount());
        assertEquals(2, renderer.perSignTickCount());

        renderer.pruneToKeys(Collections.singleton(s1.key()));
        assertEquals(1, renderer.cachedRenderCount());
        assertEquals(1, renderer.perSignTickCount());
    }

    @Test
    void namedTemplatesAndExtendedStatesResolveWithPrecedence() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("layouts.online.frames", Collections.singletonList(frameMap(Arrays.asList("DEFAULT", "%name%", "", ""), "GOLD_BLOCK")));
        yaml.set("layouts.searching.frames", Collections.singletonList(frameMap(Arrays.asList("DEFAULT-SEARCH", "", "", ""), "REDSTONE_BLOCK")));
        yaml.set("templates.compact.online.frames", Collections.singletonList(frameMap(Arrays.asList("COMPACT", "%name%", "%online%/%max%", ""), "GOLD_BLOCK")));
        yaml.set("templates.game-state.ingame.frames", Collections.singletonList(frameMap(Arrays.asList("INGAME", "%name%", "%motd%", ""), "BEDROCK")));
        yaml.set("templates.game-state.draining.frames", Collections.singletonList(frameMap(Arrays.asList("DRAINING", "%name%", "", ""), "BEDROCK")));
        yaml.set("templates.game-state.offline.frames", Collections.singletonList(frameMap(Arrays.asList("OFFLINE", "%group%", "", ""), "REDSTONE_BLOCK")));
        yaml.set("group-layouts.bedwars", "game-state");

        SignsConfig config = SignsConfig.from(yaml);
        assertTrue(config.hasTemplate("default"));
        assertTrue(config.hasTemplate("compact"));
        assertTrue(config.hasTemplate("game-state"));

        SignRenderer renderer = new SignRenderer(config, null);
        RecordingTarget target = new RecordingTarget();

        // Per-sign explicit layout overrides group layout
        ManagedSign compactSign = new ManagedSign("world", 0, 64, 0, "bedwars", null, "compact");
        compactSign.assign("s1", "bw-1", "bw-1", 4, 16, true, "Waiting", "online");
        renderer.renderToTarget(compactSign, false, target);
        assertArrayEquals(new String[]{"COMPACT", "bw-1", "4/16", ""}, target.writes.get(0).lines);

        // Group-assigned template ("game-state") renders ingame, draining, offline states
        ManagedSign groupSign = new ManagedSign("world", 1, 64, 0, "bedwars", null, null);
        groupSign.assign("s2", "bw-2", "bw-2", 8, 16, false, "Arena Map", "ingame");
        renderer.renderToTarget(groupSign, false, target);
        assertArrayEquals(new String[]{"INGAME", "bw-2", "Arena Map", ""}, target.writes.get(1).lines);

        groupSign.assign("s2", "bw-2", "bw-2", 2, 16, false, "Maintenance", "draining");
        renderer.renderToTarget(groupSign, false, target);
        assertArrayEquals(new String[]{"DRAINING", "bw-2", "", ""}, target.writes.get(2).lines);

        groupSign.assign(null, null, "bedwars", 0, 0, false, null, "offline");
        renderer.renderToTarget(groupSign, false, target);
        assertArrayEquals(new String[]{"OFFLINE", "bedwars", "", ""}, target.writes.get(3).lines);
    }

    private static Map<String, Object> frameMap(List<String> lines, String material) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("lines", lines);
        m.put("block-material", material);
        return m;
    }

    private static SignsConfig testConfig(
            Map<SignLayoutState, SignLayoutsHolder> defaults,
            Map<String, Map<SignLayoutState, SignLayoutsHolder>> templates
    ) {
        return new SignsConfig(
                true,
                2000L,
                true,
                new AnimationConfig(50L, AnimationSyncMode.GLOBAL, false, 32.0),
                defaultForcefield(),
                defaults,
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>(),
                MemberFilterSpec.empty(),
                new HashMap<String, MemberFilterSpec>(),
                templates,
                new HashMap<String, String>()
        );
    }

    private static ForcefieldConfig defaultForcefield() {
        return new ForcefieldConfig(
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
        );
    }

    private static final class RecordingTarget implements SignRenderer.RenderTarget {
        final List<WriteEvent> writes = new ArrayList<WriteEvent>();

        @Override
        public boolean write(String[] lines, Material behindMaterial, boolean behindChanged) {
            writes.add(new WriteEvent(Arrays.copyOf(lines, lines.length), behindMaterial, behindChanged));
            return true;
        }
    }

    private static final class WriteEvent {
        final String[] lines;
        final Material behind;
        final boolean behindChanged;

        WriteEvent(String[] lines, Material behind, boolean behindChanged) {
            this.lines = lines;
            this.behind = behind;
            this.behindChanged = behindChanged;
        }
    }
}

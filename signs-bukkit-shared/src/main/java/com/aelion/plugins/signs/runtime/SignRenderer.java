package com.aelion.plugins.signs.runtime;

import com.aelion.plugins.common.Placeholders;
import com.aelion.plugins.signs.config.AnimationConfig;
import com.aelion.plugins.signs.config.AnimationSyncMode;
import com.aelion.plugins.signs.config.SignLayoutFrame;
import com.aelion.plugins.signs.config.SignLayoutState;
import com.aelion.plugins.signs.config.SignLayoutsHolder;
import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;

public final class SignRenderer {

    /**
     * Immutable cached visual output for one managed sign, used to skip redundant
     * {@code Block#getState()}, {@code Sign#update(true)}, and {@code setBehindBlock()} calls.
     */
    static final class RenderSnapshot {
        final String[] lines;
        final Material behindMaterial;

        RenderSnapshot(String[] lines, Material behindMaterial) {
            this.lines = lines;
            this.behindMaterial = behindMaterial;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof RenderSnapshot)) {
                return false;
            }
            RenderSnapshot other = (RenderSnapshot) obj;
            return behindMaterial == other.behindMaterial && Arrays.equals(lines, other.lines);
        }

        @Override
        public int hashCode() {
            int result = Arrays.hashCode(lines);
            result = 31 * result + (behindMaterial == null ? 0 : behindMaterial.hashCode());
            return result;
        }
    }

    /**
     * Abstraction over writing a sign block so diff-caching can be unit tested without Bukkit world mocks.
     */
    interface RenderTarget {
        boolean write(String[] lines, Material behindMaterial, boolean behindChanged);
    }

    private final SignsConfig config;
    private final SignsPlatform platform;
    private long globalAnimationTick;
    private final Map<String, Long> perSignTicks = new HashMap<String, Long>();
    private final Map<String, RenderSnapshot> renderCache = new HashMap<String, RenderSnapshot>();

    public SignRenderer(SignsConfig config, SignsPlatform platform) {
        this.config = config;
        this.platform = platform;
    }

    public void tickAnimation() {
        globalAnimationTick++;
    }

    public void invalidate(String signKey) {
        if (signKey != null) {
            renderCache.remove(signKey);
        }
    }

    public void invalidateAll() {
        renderCache.clear();
    }

    public void invalidateChunk(String worldName, int chunkX, int chunkZ, Iterable<ManagedSign> signs) {
        if (worldName == null || signs == null) {
            return;
        }
        for (ManagedSign sign : signs) {
            if (worldName.equals(sign.world())
                    && (sign.x() >> 4) == chunkX
                    && (sign.z() >> 4) == chunkZ) {
                renderCache.remove(sign.key());
            }
        }
    }

    /**
     * Prune per-sign animation counters and diff-cache entries for signs that were removed.
     */
    public void pruneToKeys(Set<String> activeKeys) {
        if (activeKeys == null || activeKeys.isEmpty()) {
            perSignTicks.clear();
            renderCache.clear();
            return;
        }
        pruneMap(perSignTicks, activeKeys);
        pruneMap(renderCache, activeKeys);
    }

    int cachedRenderCount() {
        return renderCache.size();
    }

    int perSignTickCount() {
        return perSignTicks.size();
    }

    /**
     * @return {@code false} only when a sign tile write was attempted and failed
     */
    public boolean render(ManagedSign managed) {
        return render(managed, false);
    }

    /**
     * Paint an animation frame. Static layouts ({@code animations-per-second: 0}) are skipped.
     *
     * @return {@code false} only when a sign tile write was attempted and failed
     */
    public boolean renderAnimationFrame(ManagedSign managed) {
        return render(managed, true);
    }

    /**
     * Whether the 50ms animation task should rewrite this layout.
     */
    static boolean paintsOnAnimationTick(SignLayoutsHolder holder) {
        return holder != null && holder.animationsPerSecond() > 0;
    }

    private boolean render(ManagedSign managed, boolean advanceAnimationTick) {
        Location location = managed.location();
        if (location == null || location.getWorld() == null) {
            return true;
        }
        World world = location.getWorld();
        if (!isChunkLoaded(world, location.getBlockX(), location.getBlockZ())) {
            return true;
        }

        AnimationConfig anim = config.animation();
        if (anim.onlyWhenPlayersNear() && !playersNear(location, anim.playerNearRadius())) {
            return true;
        }

        final Block block = location.getBlock();
        return renderToTarget(managed, advanceAnimationTick, new RenderTarget() {
            @Override
            public boolean write(String[] lines, Material behindMaterial, boolean behindChanged) {
                BlockState state = block.getState();
                if (!(state instanceof Sign)) {
                    return true;
                }
                boolean wrote = platform.writeSign((Sign) state, lines);
                if (behindChanged
                        && behindMaterial != null
                        && behindMaterial != Material.AIR
                        && behindMaterial.isBlock()) {
                    platform.setBehindBlock(block, behindMaterial);
                }
                return wrote;
            }
        });
    }

    /**
     * Computes the resolved lines &amp; behind-block material purely in memory and skips invoking
     * {@code target.write(...)} whenever the visual output is identical to the last painted snapshot.
     */
    boolean renderToTarget(ManagedSign managed, boolean advanceAnimationTick, RenderTarget target) {
        SignLayoutState state = SignLayoutState.fromConfigKey(managed.wallState());
        SignLayoutsHolder holder = config.layout(managed.layoutName(), managed.targetGroup(), state);
        if (advanceAnimationTick && !paintsOnAnimationTick(holder)) {
            return true;
        }

        AnimationConfig anim = config.animation();
        long animTick;
        if (anim.syncMode() == AnimationSyncMode.PER_SIGN) {
            Long current = perSignTicks.get(managed.key());
            long base = current == null ? 0L : current;
            if (advanceAnimationTick) {
                // Only advance once we've cleared every early-return gate, so ticks
                // reflect frames actually drawn rather than scheduler cadence.
                long next = current == null ? 0L : base + 1L;
                perSignTicks.put(managed.key(), next);
                animTick = next;
            } else {
                animTick = base;
            }
        } else {
            animTick = globalAnimationTick;
        }

        long frameIndex = animTick;
        if (holder.animationsPerSecond() > 0) {
            double ticksPerFrame = Math.max(
                    1.0,
                    (1000.0 / Math.max(1L, anim.tickMs())) / holder.animationsPerSecond());
            frameIndex = (long) (animTick / ticksPerFrame);
        }
        SignLayoutFrame frame = holder.frameAt(frameIndex);

        Map<String, String> values = new HashMap<String, String>();
        values.put("name", managed.assignedDisplayName() == null ? managed.targetGroup() : managed.assignedDisplayName());
        values.put("group", managed.targetGroup());
        values.put("online", String.valueOf(managed.assignedOnline()));
        values.put("max", String.valueOf(managed.assignedMax()));
        values.put("status", state.configKey());
        values.put("motd", managed.assignedMotd() == null ? "" : managed.assignedMotd());
        values.put("layout", managed.layoutName() == null ? SignsConfig.DEFAULT_LAYOUT : managed.layoutName());

        String[] lines = new String[4];
        for (int i = 0; i < 4; i++) {
            lines[i] = Placeholders.apply(frame.lines().get(i), values);
        }
        Material behind = frame.blockMaterial();
        RenderSnapshot next = new RenderSnapshot(lines, behind);

        RenderSnapshot previous = renderCache.get(managed.key());
        if (next.equals(previous)) {
            return true;
        }

        boolean behindChanged = previous == null || previous.behindMaterial != behind;
        boolean wrote = target.write(lines, behind, behindChanged);
        if (wrote) {
            renderCache.put(managed.key(), next);
        }
        return wrote;
    }

    private static void pruneMap(Map<String, ?> map, Set<String> activeKeys) {
        Iterator<String> it = map.keySet().iterator();
        while (it.hasNext()) {
            if (!activeKeys.contains(it.next())) {
                it.remove();
            }
        }
    }

    private static boolean isChunkLoaded(World world, int blockX, int blockZ) {
        return world.isChunkLoaded(blockX >> 4, blockZ >> 4);
    }

    private static boolean playersNear(Location location, double radius) {
        double r2 = radius * radius;
        for (Player player : location.getWorld().getPlayers()) {
            if (player.getLocation().distanceSquared(location) <= r2) {
                return true;
            }
        }
        return false;
    }
}

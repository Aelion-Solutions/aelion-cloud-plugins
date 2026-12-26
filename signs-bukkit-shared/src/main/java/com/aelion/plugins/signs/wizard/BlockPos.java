package com.aelion.plugins.signs.wizard;

import java.util.Objects;
import org.bukkit.block.Block;

/**
 * Immutable block coordinate used by the interactive wall setup wizard.
 */
public final class BlockPos {

    private final String world;
    private final int x;
    private final int y;
    private final int z;

    public BlockPos(String world, int x, int y, int z) {
        this.world = Objects.requireNonNull(world, "world");
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public static BlockPos fromBlock(Block block) {
        return new BlockPos(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    public String world() {
        return world;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    public String key() {
        return world + ":" + x + ":" + y + ":" + z;
    }

    public String shortCoords() {
        return "(" + x + ", " + y + ", " + z + ")";
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof BlockPos)) {
            return false;
        }
        BlockPos other = (BlockPos) obj;
        return x == other.x && y == other.y && z == other.z && world.equals(other.world);
    }

    @Override
    public int hashCode() {
        int result = world.hashCode();
        result = 31 * result + x;
        result = 31 * result + y;
        result = 31 * result + z;
        return result;
    }

    @Override
    public String toString() {
        return key();
    }
}

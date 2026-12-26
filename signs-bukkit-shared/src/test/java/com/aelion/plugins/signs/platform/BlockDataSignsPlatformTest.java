package com.aelion.plugins.signs.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Method;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

class BlockDataSignsPlatformTest {

    interface FakeDirectional {
        BlockFace getFacing();
    }

    interface FakeWallSign extends FakeDirectional {
    }

    interface FakeWallHangingSign extends FakeDirectional {
    }

    interface FakeStandingSign {
        BlockFace getRotation();
    }

    @Test
    void wallSignReturnsOppositeFace() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeWallSign wallSignFacingSouth = new FakeWallSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.SOUTH;
            }
        };
        FakeWallSign wallSignFacingEast = new FakeWallSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.EAST;
            }
        };

        assertEquals(
                BlockFace.NORTH,
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallSignFacingSouth,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
        assertEquals(
                BlockFace.WEST,
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallSignFacingEast,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
    }

    @Test
    void standingSignNeverDefaultsToNorth() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeStandingSign standing = new FakeStandingSign() {
            @Override
            public BlockFace getRotation() {
                return BlockFace.SOUTH;
            }
        };

        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        standing,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                ),
                "Standing signs must return null so adjacent blocks north of them are never overwritten"
        );
    }

    @Test
    void wallHangingSignNeverModifiesAdjacentBlock() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        FakeWallHangingSign wallHanging = new FakeWallHangingSign() {
            @Override
            public BlockFace getFacing() {
                return BlockFace.SOUTH;
            }
        };

        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        wallHanging,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                ),
                "Wall hanging signs hang from a post and must not overwrite behind-blocks"
        );
    }

    @Test
    void nullBlockDataReturnsNull() throws Exception {
        Method getFacing = FakeDirectional.class.getMethod("getFacing");
        assertNull(
                BlockDataSignsPlatform.resolveWallSignAttachedFace(
                        null,
                        FakeWallSign.class,
                        FakeWallHangingSign.class,
                        FakeDirectional.class,
                        getFacing
                )
        );
    }
}

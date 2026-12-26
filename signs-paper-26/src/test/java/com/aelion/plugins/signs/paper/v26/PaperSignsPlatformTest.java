package com.aelion.plugins.signs.paper.v26;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.HangingSign;
import org.bukkit.block.data.type.Sign;
import org.bukkit.block.data.type.WallHangingSign;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.junit.jupiter.api.Test;

class PaperSignsPlatformTest {

    @Test
    void onlyWallSignHasAttachedFaceNeverStandingOrHangingSigns() {
        PaperSignsPlatform platform = new PaperSignsPlatform();

        // 1. WallSign facing SOUTH -> behind block is NORTH
        WallSign wallSignSouth = proxy(WallSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.SOUTH : null);
        assertEquals(BlockFace.NORTH, platform.getWallSignAttachedFace(blockWithData(wallSignSouth)));

        // 2. WallSign facing EAST -> behind block is WEST
        WallSign wallSignEast = proxy(WallSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.EAST : null);
        assertEquals(BlockFace.WEST, platform.getWallSignAttachedFace(blockWithData(wallSignEast)));

        // 3. Standing Sign (Rotatable) -> MUST return null (never BlockFace.NORTH!)
        Sign standingData = proxy(Sign.class, (p, m, a) ->
                "getRotation".equals(m.getName()) ? BlockFace.SOUTH : null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(standingData)),
                "Standing sign must never default to BlockFace.NORTH");

        // 4. HangingSign -> MUST return null
        HangingSign hangingData = proxy(HangingSign.class, (p, m, a) -> null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(hangingData)));

        // 5. WallHangingSign (implements Directional!) -> MUST return null
        WallHangingSign wallHangingData = proxy(WallHangingSign.class, (p, m, a) ->
                "getFacing".equals(m.getName()) ? BlockFace.EAST : null);
        assertNull(platform.getWallSignAttachedFace(blockWithData(wallHangingData)),
                "WallHangingSign hangs from a post and must never mutate behind-blocks");
    }

    @Test
    void writeSignParsesMiniMessageAndLegacyWaxesAndUpdatesOnce() {
        PaperSignsPlatform platform = new PaperSignsPlatform();
        Component[] written = new Component[4];
        AtomicBoolean waxed = new AtomicBoolean(false);
        AtomicBoolean updated = new AtomicBoolean(false);

        SignSide frontSide = proxy(SignSide.class, (p, m, a) -> {
            if ("line".equals(m.getName()) && a != null && a.length == 2) {
                written[(Integer) a[0]] = (Component) a[1];
            }
            return null;
        });

        org.bukkit.block.Sign sign = proxy(org.bukkit.block.Sign.class, (p, m, a) -> {
            if ("getSide".equals(m.getName()) && a != null && a[0] == Side.FRONT) {
                return frontSide;
            }
            if ("setWaxed".equals(m.getName()) && a != null && a.length == 1) {
                waxed.set((Boolean) a[0]);
                return null;
            }
            if ("update".equals(m.getName())) {
                updated.set(true);
                return Boolean.TRUE;
            }
            return null;
        });

        boolean ok = platform.writeSign(sign, new String[]{
                "<gradient:#00d4ff:#00ff88><bold>Aelion</bold></gradient>",
                "&aArena-1",
                "<#ffaa00>4/16",
                "&7Click to join"
        });

        assertTrue(ok);
        assertTrue(waxed.get());
        assertTrue(updated.get());
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        assertEquals("Aelion", plain.serialize(written[0]));
        assertEquals("Arena-1", plain.serialize(written[1]));
        assertEquals("4/16", plain.serialize(written[2]));
        assertEquals("Click to join", plain.serialize(written[3]));
    }

    private static Block blockWithData(BlockData data) {
        return proxy(Block.class, (proxy, method, args) -> {
            if ("getBlockData".equals(method.getName())) {
                return data;
            }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> {
                    if ("toString".equals(m.getName())) {
                        return iface.getSimpleName() + "Proxy";
                    }
                    if ("hashCode".equals(m.getName())) {
                        return System.identityHashCode(p);
                    }
                    if ("equals".equals(m.getName())) {
                        return p == a[0];
                    }
                    return handler.invoke(p, m, a);
                }
        );
    }
}

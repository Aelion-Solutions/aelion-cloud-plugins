package com.aelion.plugins.signs.platform;

import com.aelion.plugins.signs.util.ColorMessages;
import java.util.HashSet;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.material.MaterialData;
import org.bukkit.material.Sign;

/**
 * Spigot 1.8-1.12: legacy MaterialData wall-sign facing + getTargetBlock(HashSet&lt;Byte&gt;).
 */
@SuppressWarnings("deprecation")
public final class LegacySignsPlatform implements SignsPlatform {

    @Override
    public BlockFace getWallSignAttachedFace(Block signBlock) {
        if (signBlock == null) {
            return null;
        }
        BlockState state = signBlock.getState();
        MaterialData data = state == null ? null : state.getData();
        if (data instanceof Sign) {
            Sign signData = (Sign) data;
            if (signData.isWallSign()) {
                return signData.getAttachedFace();
            }
        }
        return null;
    }

    @Override
    public void setBehindBlock(Block signBlock, Material material) {
        if (signBlock == null || material == null || material == Material.AIR || !material.isBlock()) {
            return;
        }
        BlockFace attachedFace = getWallSignAttachedFace(signBlock);
        if (attachedFace == null) {
            return;
        }
        Block support = signBlock.getRelative(attachedFace);
        if (support.getType() != material) {
            support.setType(material);
        }
    }

    @Override
    public Block getTargetBlock(Player player, int maxDistance) {
        return player.getTargetBlock((HashSet<Byte>) null, maxDistance);
    }

    @Override
    public boolean writeSignLines(Block signBlock, String[] lines) {
        if (signBlock == null) {
            return false;
        }
        BlockState state = signBlock.getState();
        if (!(state instanceof org.bukkit.block.Sign)) {
            return false;
        }
        return writeSign((org.bukkit.block.Sign) state, lines);
    }

    @Override
    public boolean writeSign(org.bukkit.block.Sign sign, String[] lines) {
        if (sign == null) {
            return false;
        }
        String[] colored = new String[4];
        for (int i = 0; i < 4; i++) {
            colored[i] = ColorMessages.color(SignWrites.lineAt(lines, i));
        }
        return SignWrites.writeLegacy(sign, colored);
    }
}

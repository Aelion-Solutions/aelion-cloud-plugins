package com.aelion.plugins.signs.platform;

import com.aelion.plugins.signs.util.ColorMessages;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Era-specific Bukkit helpers injected by each version band.
 */
public interface SignsPlatform {

    /**
     * Set the block behind an actual wall-mounted sign (facing opposite the text).
     * Implementations MUST NOT modify adjacent blocks for standing or hanging signs.
     */
    void setBehindBlock(Block signBlock, Material material);

    /**
     * Return the {@link BlockFace} pointing to the supporting block behind a wall-mounted sign,
     * or {@code null} if {@code signBlock} is not a wall-mounted sign (e.g. standing or hanging sign).
     */
    default BlockFace getWallSignAttachedFace(Block signBlock) {
        return null;
    }

    /**
     * Ray-trace to a target block for admin create/remove.
     */
    Block getTargetBlock(Player player, int maxDistance);

    /**
     * Write four lines onto a sign tile and push the update to clients.
     *
     * @return {@code true} if the tile was a sign and {@code update} reported success
     */
    boolean writeSignLines(Block signBlock, String[] lines);

    /**
     * Write four lines directly onto an already-fetched {@link Sign} state, avoiding redundant
     * {@code Block#getState()} tile-entity snapshot copies.
     */
    default boolean writeSign(Sign sign, String[] lines) {
        return sign != null && writeSignLines(sign.getBlock(), lines);
    }

    /**
     * Spawn forcefield push particles using platform-appropriate APIs (cached reflection or native).
     */
    default void spawnForcefieldParticles(Location location, String particleType, int count) {
        // Default no-op on 1.8 where org.bukkit.Particle does not exist.
    }

    /**
     * Send a formatted chat message (MiniMessage + legacy on Paper 1.21+/26.x, legacy otherwise).
     */
    default void sendMessage(CommandSender sender, String message) {
        ColorMessages.send(sender, message);
    }

    /**
     * Send live actionbar guidance to a player (falls back to chat on legacy bands).
     */
    default void sendActionBar(Player player, String message) {
        sendMessage(player, message);
    }
}

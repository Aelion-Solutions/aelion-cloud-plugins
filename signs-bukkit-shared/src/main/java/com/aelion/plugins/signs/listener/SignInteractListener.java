package com.aelion.plugins.signs.listener;

import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.wizard.SignWallWizard;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.java.JavaPlugin;

public final class SignInteractListener implements Listener {

    private static final String[] OPEN_SIGN_EVENTS = {
            "io.papermc.paper.event.player.PlayerOpenSignEvent",
            "org.bukkit.event.player.PlayerSignOpenEvent",
            "org.bukkit.event.player.PlayerOpenSignEvent"
    };

    private static final BlockFace[] CARDINAL_FACES = {
            BlockFace.NORTH,
            BlockFace.SOUTH,
            BlockFace.EAST,
            BlockFace.WEST
    };

    private final SignStore store;
    private final SignWallService wall;
    private final SignsPlatform platform;
    private final SignWallWizard wizard;

    public SignInteractListener(
            SignStore store,
            SignWallService wall,
            SignsPlatform platform,
            SignWallWizard wizard
    ) {
        this.store = store;
        this.wall = wall;
        this.platform = platform;
        this.wizard = wizard;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Player player = event.getPlayer();

        // Active wall setup wizard intercepts sign clicks before normal join behavior.
        if (wizard != null
                && (action == Action.RIGHT_CLICK_BLOCK || action == Action.LEFT_CLICK_BLOCK)
                && wizard.hasActiveSession(player.getUniqueId())) {
            if (!(block.getState() instanceof Sign)) {
                return;
            }
            event.setCancelled(true);
            if (isOffHand(event)) {
                return;
            }
            wizard.handleBukkitSignClick(player, block);
            return;
        }

        if (action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ManagedSign sign = managedAt(block);
        if (sign == null) {
            return;
        }
        if (!(block.getState() instanceof Sign)) {
            return;
        }
        event.setCancelled(true);
        if (isOffHand(event)) {
            return;
        }
        if (wall.isClickOnCooldown(player.getUniqueId(), System.currentTimeMillis())) {
            return;
        }
        if (!wall.tryConnect(player, sign)) {
            platform.sendMessage(player, "&cNo joinable server for &e" + sign.targetGroup());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (store.isEmpty()) {
            return;
        }
        Block block = event.getBlock();
        Player player = event.getPlayer();

        ManagedSign sign = managedAt(block);
        if (sign != null) {
            if (player != null && player.isSneaking() && player.hasPermission("aelion.signs.admin")) {
                store.remove(sign.key());
                store.save();
                wall.onSignsChanged();
                platform.sendMessage(player, "&aRemoved managed sign for &e" + sign.targetGroup());
                return;
            }
            event.setCancelled(true);
            if (player != null && player.hasPermission("aelion.signs.admin")) {
                platform.sendMessage(player, "&eSneak + break (or use &f/aesign remove&e) to remove this managed sign.");
            }
            return;
        }

        if (isSupportingBlockForManagedWallSign(block)) {
            event.setCancelled(true);
            if (player != null && player.hasPermission("aelion.signs.admin")) {
                platform.sendMessage(player, "&eCannot break block supporting a managed wall sign.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (store.isEmpty()) {
            return;
        }
        protectExplosionBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (store.isEmpty()) {
            return;
        }
        protectExplosionBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (store.isEmpty()) {
            return;
        }
        wall.onChunkLoad(event.getWorld().getName(), event.getChunk().getX(), event.getChunk().getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        wall.onPlayerQuit(event.getPlayer().getUniqueId());
        if (wizard != null) {
            wizard.onPlayerQuit(event.getPlayer().getUniqueId());
        }
    }

    /**
     * 1.20+ opens the vanilla editor on right-click; cancel that for managed signs
     * (and for admins currently in the wall setup wizard) so clicks work cleanly.
     */
    public void registerOpenSignGuard(JavaPlugin plugin) {
        final Class<? extends Event> type = findOpenSignEvent();
        if (type == null) {
            return;
        }
        EventExecutor executor = new EventExecutor() {
            @Override
            public void execute(Listener listener, Event event) {
                if (!type.isInstance(event)) {
                    return;
                }
                Block block = blockFromOpenEvent(event);
                if (block == null) {
                    return;
                }
                boolean blockManaged = managedAt(block) != null;
                boolean inWizard = wizard != null && isEventPlayerInWizard(event);
                if (!blockManaged && !inWizard) {
                    return;
                }
                if (event instanceof org.bukkit.event.Cancellable) {
                    ((org.bukkit.event.Cancellable) event).setCancelled(true);
                }
            }
        };
        plugin.getServer().getPluginManager().registerEvent(
                type,
                this,
                EventPriority.HIGH,
                executor,
                plugin,
                true
        );
    }

    private void protectExplosionBlocks(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (managedAt(block) != null || isSupportingBlockForManagedWallSign(block)) {
                it.remove();
            }
        }
    }

    private boolean isSupportingBlockForManagedWallSign(Block candidateSupport) {
        for (int i = 0; i < CARDINAL_FACES.length; i++) {
            Block neighbor = candidateSupport.getRelative(CARDINAL_FACES[i]);
            if (managedAt(neighbor) == null) {
                continue;
            }
            BlockFace attached = platform.getWallSignAttachedFace(neighbor);
            if (attached != null) {
                Block support = neighbor.getRelative(attached);
                if (support.getX() == candidateSupport.getX()
                        && support.getY() == candidateSupport.getY()
                        && support.getZ() == candidateSupport.getZ()) {
                    return true;
                }
            }
        }
        return false;
    }

    private ManagedSign managedAt(Block block) {
        return store.getAt(
                block.getWorld().getName(),
                block.getX(),
                block.getY(),
                block.getZ()
        );
    }

    private boolean isEventPlayerInWizard(Event event) {
        try {
            Method getPlayer = event.getClass().getMethod("getPlayer");
            Object p = getPlayer.invoke(event);
            if (p instanceof Player) {
                return wizard.hasActiveSession(((Player) p).getUniqueId());
            }
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
        return false;
    }

    private static boolean isOffHand(PlayerInteractEvent event) {
        try {
            Object hand = event.getClass().getMethod("getHand").invoke(event);
            return hand != null && "OFF_HAND".equals(String.valueOf(hand));
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Event> findOpenSignEvent() {
        for (int i = 0; i < OPEN_SIGN_EVENTS.length; i++) {
            try {
                Class<?> raw = Class.forName(OPEN_SIGN_EVENTS[i]);
                if (Event.class.isAssignableFrom(raw)) {
                    return (Class<? extends Event>) raw;
                }
            } catch (ClassNotFoundException ignored) {
                // try next name
            }
        }
        return null;
    }

    private static Block blockFromOpenEvent(Event event) {
        try {
            Method getSign = event.getClass().getMethod("getSign");
            Object sign = getSign.invoke(event);
            if (sign instanceof Sign) {
                return ((Sign) sign).getBlock();
            }
            if (sign instanceof Block) {
                return (Block) sign;
            }
        } catch (ReflectiveOperationException ignored) {
            // try getBlock
        }
        try {
            Method getBlock = event.getClass().getMethod("getBlock");
            Object block = getBlock.invoke(event);
            if (block instanceof Block) {
                return (Block) block;
            }
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
        return null;
    }
}

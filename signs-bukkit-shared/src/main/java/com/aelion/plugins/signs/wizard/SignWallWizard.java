package com.aelion.plugins.signs.wizard;

import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.runtime.SignsTaskScheduler;
import com.aelion.plugins.signs.store.SignStore;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;

/**
 * Interactive Wall Setup Wizard state machine with corner-to-corner grid auto-detection,
 * sequential click mode, layout presets, live actionbar/chat guidance, and full cancel/undo support.
 */
public final class SignWallWizard {

    static final long SESSION_TIMEOUT_MS = 5 * 60_000L;
    private static final int MAX_UNDO_HISTORY_PER_PLAYER = 5;
    private static final long ACTIONBAR_REFRESH_TICKS = 40L;

    public static final class WizardFeedback {
        private final String chatMessage;
        private final String actionBarMessage;

        public WizardFeedback(String chatMessage, String actionBarMessage) {
            this.chatMessage = chatMessage;
            this.actionBarMessage = actionBarMessage;
        }

        public String chatMessage() {
            return chatMessage;
        }

        public String actionBarMessage() {
            return actionBarMessage;
        }
    }

    private static final class CommitRecord {
        final String targetGroup;
        final List<String> addedKeys;
        final List<ManagedSign> previousSigns;

        CommitRecord(String targetGroup, List<String> addedKeys, List<ManagedSign> previousSigns) {
            this.targetGroup = targetGroup;
            this.addedKeys = addedKeys;
            this.previousSigns = previousSigns;
        }
    }

    private final SignStore store;
    private final SignWallService wall;
    private final SignsPlatform platform;
    private final SignsTaskScheduler scheduler;

    private final Map<UUID, WizardSession> sessions = new HashMap<UUID, WizardSession>();
    private final Map<UUID, Deque<CommitRecord>> undoHistory = new HashMap<UUID, Deque<CommitRecord>>();
    private SignsTaskScheduler.TaskHandle actionBarTask;

    public SignWallWizard(
            SignStore store,
            SignWallService wall,
            SignsPlatform platform,
            SignsTaskScheduler scheduler
    ) {
        this.store = store;
        this.wall = wall;
        this.platform = platform;
        this.scheduler = scheduler;
    }

    public boolean hasActiveSession(UUID playerId) {
        return hasActiveSession(playerId, System.currentTimeMillis());
    }

    public boolean hasActiveSession(UUID playerId, long nowMs) {
        if (playerId == null) {
            return false;
        }
        WizardSession session = sessions.get(playerId);
        if (session == null) {
            return false;
        }
        if (nowMs - session.lastActivityMs() > SESSION_TIMEOUT_MS) {
            sessions.remove(playerId);
            syncActionBarTask();
            return false;
        }
        return true;
    }

    public WizardSession sessionFor(UUID playerId) {
        return sessionFor(playerId, System.currentTimeMillis());
    }

    public WizardSession sessionFor(UUID playerId, long nowMs) {
        return hasActiveSession(playerId, nowMs) ? sessions.get(playerId) : null;
    }

    public int activeSessionCount() {
        return sessions.size();
    }

    boolean isActionBarTaskRunning() {
        return actionBarTask != null;
    }

    public WizardFeedback startSession(
            UUID playerId,
            String targetGroup,
            String layoutName,
            String templateFilter,
            WizardMode mode,
            long nowMs
    ) {
        WizardSession session = new WizardSession(playerId, targetGroup, layoutName, templateFilter, mode, nowMs);
        sessions.put(playerId, session);
        syncActionBarTask();

        String modeHint = session.mode() == WizardMode.CLICK
                ? "Click wall signs in sequence to add/toggle them, then run &e/signs wizard confirm&a."
                : "Click &fCorner 1 &aand &fCorner 2 &asigns to auto-detect the wall grid (or &e/signs wizard mode click&a).";
        String chat = "&aStarted sign wall wizard for group &e" + session.targetGroup()
                + " &7(layout: &f" + session.displayLayout() + "&7"
                + (session.templateFilter() == null ? "" : ", filter: &f" + session.templateFilter() + "&7")
                + "). " + modeHint;
        return new WizardFeedback(chat, session.actionBarText());
    }

    public WizardFeedback handleSignClick(
            UUID playerId,
            BlockPos clickedSign,
            WizardGridScanner.SignBlockPredicate gridPredicate,
            long nowMs
    ) {
        WizardSession session = sessions.get(playerId);
        if (session == null) {
            return new WizardFeedback("&cNo active wizard session.", null);
        }
        session.touch(nowMs);

        if (session.mode() == WizardMode.CLICK) {
            boolean added = session.toggleClickedSign(clickedSign);
            int count = session.selectedSigns().size();
            String chat = added
                    ? "&aAdded sign &f" + clickedSign.shortCoords() + " &7(" + count + " selected). Run &e/signs wizard confirm &7when ready."
                    : "&eRemoved sign &f" + clickedSign.shortCoords() + " &7(" + count + " selected).";
            return new WizardFeedback(chat, session.actionBarText());
        }

        if (session.step() == WizardStep.SELECT_CORNER_1 || session.step() == WizardStep.CONFIRM) {
            session.setCorner1(clickedSign);
            String chat = "&aCorner 1 set at &f" + clickedSign.shortCoords()
                    + "&a. Click &fCorner 2 &asign to auto-detect the wall grid.";
            return new WizardFeedback(chat, session.actionBarText());
        }

        // SELECT_CORNER_2
        WizardGridScanner.ScanResult scan = WizardGridScanner.scan(session.corner1(), clickedSign, gridPredicate);
        if (!scan.ok()) {
            return new WizardFeedback("&c" + scan.error(), session.actionBarText());
        }
        session.setCorner2AndGrid(clickedSign, scan.signs(), scan.rows(), scan.cols());
        int alreadyBound = 0;
        for (BlockPos pos : scan.signs()) {
            if (store.containsKey(pos.key())) {
                alreadyBound++;
            }
        }
        String overwriteNote = alreadyBound > 0
                ? " &7(" + alreadyBound + " already bound will be updated)"
                : "";
        String chat = "&aDetected &f" + scan.signs().size() + " &asigns (&f" + scan.rows()
                + "x" + scan.cols() + "&a) for group &e" + session.targetGroup()
                + " &7[layout: &f" + session.displayLayout() + "&7]" + overwriteNote
                + ". Run &e/signs wizard confirm&a, &eundo&a, or &ecancel&a.";
        return new WizardFeedback(chat, session.actionBarText());
    }

    public WizardFeedback setMode(UUID playerId, WizardMode mode, long nowMs) {
        WizardSession session = sessions.get(playerId);
        if (session == null) {
            return new WizardFeedback("&cNo active wizard session. Start with &e/signs wizard <group>", null);
        }
        session.touch(nowMs);
        session.switchMode(mode);
        String msg = mode == WizardMode.CLICK
                ? "&aSwitched wizard to &fclick &amode. Click signs in order, then &e/signs wizard confirm&a."
                : "&aSwitched wizard to &fgrid &amode. Click Corner 1 and Corner 2 signs.";
        return new WizardFeedback(msg, session.actionBarText());
    }

    public WizardFeedback setLayout(UUID playerId, String layoutName, long nowMs) {
        WizardSession session = sessions.get(playerId);
        if (session == null) {
            return new WizardFeedback("&cNo active wizard session. Start with &e/signs wizard <group>", null);
        }
        SignsConfig cfg = wall.config();
        if (cfg != null
                && !SignsConfig.DEFAULT_LAYOUT.equalsIgnoreCase(layoutName)
                && !"-".equals(layoutName)
                && !"none".equalsIgnoreCase(layoutName)
                && !cfg.hasTemplate(layoutName)) {
            return new WizardFeedback(
                    "&cUnknown layout &e" + layoutName + "&c. Available: &f" + cfg.templateNames(),
                    session.actionBarText()
            );
        }
        session.touch(nowMs);
        session.setLayoutName(layoutName);
        return new WizardFeedback(
                "&aWizard layout set to &e" + session.displayLayout(),
                session.actionBarText()
        );
    }

    public WizardFeedback confirm(UUID playerId) {
        WizardSession session = sessions.get(playerId);
        if (session == null) {
            return new WizardFeedback("&cNo active wizard session.", null);
        }
        List<BlockPos> selected = session.selectedSigns();
        if (selected.isEmpty()) {
            return new WizardFeedback(
                    "&cNo signs selected yet. Select corners or click signs first.",
                    session.actionBarText()
            );
        }

        List<String> addedKeys = new ArrayList<String>();
        List<ManagedSign> previousSigns = new ArrayList<ManagedSign>();
        for (BlockPos pos : selected) {
            ManagedSign existing = store.get(pos.key());
            if (existing != null) {
                previousSigns.add(existing);
            } else {
                addedKeys.add(pos.key());
            }
            ManagedSign bound = new ManagedSign(
                    pos.world(),
                    pos.x(),
                    pos.y(),
                    pos.z(),
                    session.targetGroup(),
                    session.templateFilter(),
                    session.layoutName()
            );
            store.put(bound);
            wall.invalidateSign(bound.key());
        }
        store.save();
        wall.onSignsChanged();

        pushUndoRecord(playerId, new CommitRecord(session.targetGroup(), addedKeys, previousSigns));
        sessions.remove(playerId);
        syncActionBarTask();

        String chat = "&aBound &f" + selected.size() + " &asigns to group &e" + session.targetGroup()
                + " &7[layout: &f" + session.displayLayout() + "&7]. Use &e/signs wizard undo &7to revert.";
        return new WizardFeedback(chat, "&aWall bound: &f" + selected.size() + " signs -> " + session.targetGroup());
    }

    public WizardFeedback undo(UUID playerId, long nowMs) {
        WizardSession session = sessions.get(playerId);
        if (session != null) {
            session.touch(nowMs);
            String undone = session.undoStep();
            if (undone != null) {
                return new WizardFeedback("&e" + undone, session.actionBarText());
            }
            return new WizardFeedback(
                    "&eNothing to undo in current wizard step. Use &f/signs wizard cancel &eto exit.",
                    session.actionBarText()
            );
        }

        Deque<CommitRecord> stack = undoHistory.get(playerId);
        if (stack == null || stack.isEmpty()) {
            return new WizardFeedback("&cNothing to undo.", null);
        }
        CommitRecord record = stack.pop();
        int removed = 0;
        for (String key : record.addedKeys) {
            if (store.remove(key)) {
                removed++;
            }
        }
        int restored = 0;
        for (ManagedSign prev : record.previousSigns) {
            store.put(prev);
            wall.invalidateSign(prev.key());
            restored++;
        }
        store.save();
        wall.onSignsChanged();
        if (stack.isEmpty()) {
            undoHistory.remove(playerId);
        }
        String chat = "&aUndid last wizard wall for &e" + record.targetGroup
                + " &7(removed &f" + removed + "&7, restored &f" + restored + "&7).";
        return new WizardFeedback(chat, "&eReverted " + (removed + restored) + " signs");
    }

    public WizardFeedback cancel(UUID playerId) {
        WizardSession removed = sessions.remove(playerId);
        syncActionBarTask();
        if (removed == null) {
            return new WizardFeedback("&eNo active wizard session to cancel.", null);
        }
        return new WizardFeedback(
                "&eCancelled sign wall wizard for &f" + removed.targetGroup() + "&e.",
                "&eSign wizard cancelled"
        );
    }

    public WizardFeedback status(UUID playerId) {
        WizardSession session = sessionFor(playerId);
        if (session == null) {
            return new WizardFeedback("&7No active wizard session. Start with &e/signs wizard <group>", null);
        }
        String chat = "&bWizard Status: &7group=&f" + session.targetGroup()
                + " &7mode=&f" + session.mode().name().toLowerCase()
                + " &7step=&f" + session.step().name().toLowerCase()
                + " &7layout=&f" + session.displayLayout()
                + " &7selected=&f" + session.selectedSigns().size();
        return new WizardFeedback(chat, session.actionBarText());
    }

    /**
     * Live Bukkit click helper wired from {@code SignInteractListener}.
     */
    public boolean handleBukkitSignClick(Player player, Block block) {
        if (player == null || block == null || !hasActiveSession(player.getUniqueId())) {
            return false;
        }
        final World world = block.getWorld();
        WizardGridScanner.SignBlockPredicate predicate = new WizardGridScanner.SignBlockPredicate() {
            @Override
            public boolean isSign(String worldName, int x, int y, int z) {
                World w = worldName.equals(world.getName()) ? world : Bukkit.getWorld(worldName);
                if (w == null || !w.isChunkLoaded(x >> 4, z >> 4)) {
                    return false;
                }
                return w.getBlockAt(x, y, z).getState() instanceof Sign;
            }
        };
        WizardFeedback feedback = handleSignClick(
                player.getUniqueId(),
                BlockPos.fromBlock(block),
                predicate,
                System.currentTimeMillis()
        );
        sendFeedback(player, feedback);
        return true;
    }

    public void sendFeedback(Player player, WizardFeedback feedback) {
        if (player == null || feedback == null) {
            return;
        }
        if (feedback.chatMessage() != null) {
            platform.sendMessage(player, feedback.chatMessage());
        }
        if (feedback.actionBarMessage() != null) {
            platform.sendActionBar(player, feedback.actionBarMessage());
        }
    }

    public void onPlayerQuit(UUID playerId) {
        if (playerId == null) {
            return;
        }
        sessions.remove(playerId);
        undoHistory.remove(playerId);
        syncActionBarTask();
    }

    public void shutdown() {
        sessions.clear();
        undoHistory.clear();
        stopActionBarTask();
    }

    private void pushUndoRecord(UUID playerId, CommitRecord record) {
        Deque<CommitRecord> stack = undoHistory.get(playerId);
        if (stack == null) {
            stack = new ArrayDeque<CommitRecord>();
            undoHistory.put(playerId, stack);
        }
        stack.push(record);
        while (stack.size() > MAX_UNDO_HISTORY_PER_PLAYER) {
            stack.removeLast();
        }
    }

    private void syncActionBarTask() {
        if (sessions.isEmpty() || scheduler == null || !scheduler.isEnabled()) {
            stopActionBarTask();
            return;
        }
        if (actionBarTask != null) {
            return;
        }
        actionBarTask = scheduler.runTimer(new Runnable() {
            @Override
            public void run() {
                tickActionBars(System.currentTimeMillis());
            }
        }, ACTIONBAR_REFRESH_TICKS, ACTIONBAR_REFRESH_TICKS);
    }

    private void stopActionBarTask() {
        if (actionBarTask != null) {
            actionBarTask.cancel();
            actionBarTask = null;
        }
    }

    void tickActionBars(long nowMs) {
        Iterator<Map.Entry<UUID, WizardSession>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, WizardSession> entry = it.next();
            WizardSession session = entry.getValue();
            if (nowMs - session.lastActivityMs() > SESSION_TIMEOUT_MS) {
                it.remove();
                Player player = Bukkit.getServer() == null ? null : Bukkit.getPlayer(entry.getKey());
                if (player != null) {
                    platform.sendMessage(player, "&eSign wall wizard expired due to inactivity.");
                }
                continue;
            }
            Player player = Bukkit.getServer() == null ? null : Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                platform.sendActionBar(player, session.actionBarText());
            }
        }
        if (sessions.isEmpty()) {
            stopActionBarTask();
        }
    }
}

package com.aelion.plugins.signs.wizard;

import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Mutable per-admin interactive wall setup session state.
 */
public final class WizardSession {

    private final UUID playerId;
    private final String targetGroup;
    private final String templateFilter;
    private String layoutName;
    private WizardMode mode;
    private WizardStep step;
    private BlockPos corner1;
    private BlockPos corner2;
    private final List<BlockPos> selectedSigns = new ArrayList<BlockPos>();
    private int detectedRows;
    private int detectedCols;
    private long lastActivityMs;

    public WizardSession(
            UUID playerId,
            String targetGroup,
            String layoutName,
            String templateFilter,
            WizardMode mode,
            long nowMs
    ) {
        this.playerId = playerId;
        this.targetGroup = targetGroup;
        this.layoutName = normalizeLayout(layoutName);
        this.templateFilter = Strings.isBlank(templateFilter) ? null : templateFilter.trim();
        this.mode = mode == null ? WizardMode.GRID : mode;
        this.step = this.mode == WizardMode.CLICK ? WizardStep.CLICK_SEQUENCE : WizardStep.SELECT_CORNER_1;
        this.lastActivityMs = nowMs;
    }

    private static String normalizeLayout(String raw) {
        if (Strings.isBlank(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if (SignsConfig.DEFAULT_LAYOUT.equalsIgnoreCase(trimmed)
                || "-".equals(trimmed)
                || "none".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed;
    }

    public UUID playerId() {
        return playerId;
    }

    public String targetGroup() {
        return targetGroup;
    }

    public String layoutName() {
        return layoutName;
    }

    public String displayLayout() {
        return layoutName == null ? SignsConfig.DEFAULT_LAYOUT : layoutName;
    }

    public void setLayoutName(String layoutName) {
        this.layoutName = normalizeLayout(layoutName);
    }

    public String templateFilter() {
        return templateFilter;
    }

    public WizardMode mode() {
        return mode;
    }

    public WizardStep step() {
        return step;
    }

    public BlockPos corner1() {
        return corner1;
    }

    public BlockPos corner2() {
        return corner2;
    }

    public List<BlockPos> selectedSigns() {
        return Collections.unmodifiableList(selectedSigns);
    }

    public int detectedRows() {
        return detectedRows;
    }

    public int detectedCols() {
        return detectedCols;
    }

    public long lastActivityMs() {
        return lastActivityMs;
    }

    public void touch(long nowMs) {
        this.lastActivityMs = nowMs;
    }

    public void switchMode(WizardMode newMode) {
        this.mode = newMode == null ? WizardMode.GRID : newMode;
        this.corner1 = null;
        this.corner2 = null;
        this.selectedSigns.clear();
        this.detectedRows = 0;
        this.detectedCols = 0;
        this.step = this.mode == WizardMode.CLICK ? WizardStep.CLICK_SEQUENCE : WizardStep.SELECT_CORNER_1;
    }

    public void setCorner1(BlockPos pos) {
        this.corner1 = pos;
        this.corner2 = null;
        this.selectedSigns.clear();
        this.detectedRows = 0;
        this.detectedCols = 0;
        this.step = WizardStep.SELECT_CORNER_2;
    }

    public void setCorner2AndGrid(BlockPos pos, List<BlockPos> detected, int rows, int cols) {
        this.corner2 = pos;
        this.selectedSigns.clear();
        this.selectedSigns.addAll(detected);
        this.detectedRows = rows;
        this.detectedCols = cols;
        this.step = WizardStep.CONFIRM;
    }

    /**
     * Toggle a clicked sign in sequential click mode.
     *
     * @return {@code true} if added, {@code false} if removed
     */
    public boolean toggleClickedSign(BlockPos pos) {
        int idx = selectedSigns.indexOf(pos);
        if (idx >= 0) {
            selectedSigns.remove(idx);
            return false;
        }
        selectedSigns.add(pos);
        return true;
    }

    /**
     * Undo one step within the active session.
     *
     * @return human-readable description of what was undone, or {@code null} if nothing to undo
     */
    public String undoStep() {
        if (mode == WizardMode.CLICK) {
            if (selectedSigns.isEmpty()) {
                return null;
            }
            BlockPos removed = selectedSigns.remove(selectedSigns.size() - 1);
            return "Removed last selected sign " + removed.shortCoords() + " (" + selectedSigns.size() + " remaining).";
        }
        if (step == WizardStep.CONFIRM) {
            this.corner2 = null;
            this.selectedSigns.clear();
            this.detectedRows = 0;
            this.detectedCols = 0;
            this.step = WizardStep.SELECT_CORNER_2;
            return "Cleared corner 2. Click corner 2 again to re-detect the wall.";
        }
        if (step == WizardStep.SELECT_CORNER_2) {
            this.corner1 = null;
            this.step = WizardStep.SELECT_CORNER_1;
            return "Cleared corner 1. Click corner 1 to restart selection.";
        }
        return null;
    }

    public String actionBarText() {
        String header = "&bWizard &7[&f" + targetGroup + "&7|&e" + displayLayout() + "&7] ";
        switch (step) {
            case SELECT_CORNER_1:
                return header + "&aClick Corner 1 sign &7(/signs wizard cancel)";
            case SELECT_CORNER_2:
                return header + "&aCorner 1 set " + corner1.shortCoords() + " &f-> &aClick Corner 2 sign";
            case CONFIRM:
                return header + "&a" + selectedSigns.size() + " signs (" + detectedRows + "x" + detectedCols
                        + ") &7— &e/signs wizard confirm &7| undo | cancel";
            case CLICK_SEQUENCE:
            default:
                return header + "&a" + selectedSigns.size() + " selected &7— click signs, &e/signs wizard confirm";
        }
    }
}

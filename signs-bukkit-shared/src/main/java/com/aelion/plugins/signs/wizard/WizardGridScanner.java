package com.aelion.plugins.signs.wizard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java wall sign row/grid auto-detector between two corner coordinates.
 */
public final class WizardGridScanner {

    public static final int MAX_SCAN_VOLUME = 4096;
    public static final int MAX_WALL_SIGNS = 256;

    public interface SignBlockPredicate {
        boolean isSign(String world, int x, int y, int z);
    }

    public static final class ScanResult {
        private final boolean ok;
        private final String error;
        private final List<BlockPos> signs;
        private final int rows;
        private final int cols;

        private ScanResult(boolean ok, String error, List<BlockPos> signs, int rows, int cols) {
            this.ok = ok;
            this.error = error;
            this.signs = Collections.unmodifiableList(signs);
            this.rows = rows;
            this.cols = cols;
        }

        public static ScanResult ok(List<BlockPos> signs, int rows, int cols) {
            return new ScanResult(true, null, signs, rows, cols);
        }

        public static ScanResult error(String message) {
            return new ScanResult(false, message, Collections.<BlockPos>emptyList(), 0, 0);
        }

        public boolean ok() {
            return ok;
        }

        public String error() {
            return error;
        }

        public List<BlockPos> signs() {
            return signs;
        }

        public int rows() {
            return rows;
        }

        public int cols() {
            return cols;
        }
    }

    private WizardGridScanner() {
    }

    public static ScanResult scan(BlockPos corner1, BlockPos corner2, SignBlockPredicate predicate) {
        if (corner1 == null || corner2 == null) {
            return ScanResult.error("Both corners must be selected first.");
        }
        if (!corner1.world().equals(corner2.world())) {
            return ScanResult.error("Corners must be in the same world.");
        }
        int minX = Math.min(corner1.x(), corner2.x());
        int maxX = Math.max(corner1.x(), corner2.x());
        int minY = Math.min(corner1.y(), corner2.y());
        int maxY = Math.max(corner1.y(), corner2.y());
        int minZ = Math.min(corner1.z(), corner2.z());
        int maxZ = Math.max(corner1.z(), corner2.z());

        long dx = (long) maxX - minX + 1L;
        long dy = (long) maxY - minY + 1L;
        long dz = (long) maxZ - minZ + 1L;
        long volume = dx * dy * dz;
        if (volume > MAX_SCAN_VOLUME) {
            return ScanResult.error(
                    "Selection too large (" + volume + " blocks; max " + MAX_SCAN_VOLUME + "). Pick tighter corners."
            );
        }

        String world = corner1.world();
        List<BlockPos> found = new ArrayList<BlockPos>();
        Map<Integer, Integer> perRowCounts = new HashMap<Integer, Integer>();
        for (int y = maxY; y >= minY; y--) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (predicate.isSign(world, x, y, z)) {
                        found.add(new BlockPos(world, x, y, z));
                        Integer prev = perRowCounts.get(Integer.valueOf(y));
                        perRowCounts.put(Integer.valueOf(y), Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
                        if (found.size() > MAX_WALL_SIGNS) {
                            return ScanResult.error(
                                    "Too many signs in selection (max " + MAX_WALL_SIGNS + "). Split into smaller walls."
                            );
                        }
                    }
                }
            }
        }

        if (found.isEmpty()) {
            return ScanResult.error("No signs found between " + corner1.shortCoords() + " and " + corner2.shortCoords() + ".");
        }

        // Sort top-row first (descending Y), then ascending X, then ascending Z to match SignAssignmentEngine order.
        Collections.sort(found, new Comparator<BlockPos>() {
            @Override
            public int compare(BlockPos a, BlockPos b) {
                int byY = Integer.compare(b.y(), a.y());
                if (byY != 0) {
                    return byY;
                }
                int byX = Integer.compare(a.x(), b.x());
                if (byX != 0) {
                    return byX;
                }
                return Integer.compare(a.z(), b.z());
            }
        });

        int rows = perRowCounts.size();
        int cols = 0;
        for (Integer count : perRowCounts.values()) {
            if (count.intValue() > cols) {
                cols = count.intValue();
            }
        }
        return ScanResult.ok(found, rows, cols);
    }
}

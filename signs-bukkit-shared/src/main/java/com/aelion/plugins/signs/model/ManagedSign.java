package com.aelion.plugins.signs.model;

import com.aelion.plugins.signs.util.Strings;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

public final class ManagedSign {

    private final String world;
    private final int x;
    private final int y;
    private final int z;
    private final String targetGroup;
    private final String templateFilter;
    private final String layoutName;

    private String assignedServerId;
    private String assignedProxyName;
    private String assignedDisplayName;
    private int assignedOnline;
    private int assignedMax;
    private boolean assignedJoinable;
    private String assignedMotd;
    private String wallState = "searching";

    public ManagedSign(String world, int x, int y, int z, String targetGroup, String templateFilter) {
        this(world, x, y, z, targetGroup, templateFilter, null);
    }

    public ManagedSign(
            String world,
            int x,
            int y,
            int z,
            String targetGroup,
            String templateFilter,
            String layoutName
    ) {
        this.world = Objects.requireNonNull(world, "world");
        this.x = x;
        this.y = y;
        this.z = z;
        this.targetGroup = Objects.requireNonNull(targetGroup, "targetGroup");
        this.templateFilter = Strings.isBlank(templateFilter) ? null : templateFilter.trim();
        this.layoutName = normalizeLayout(layoutName);
    }

    private static String normalizeLayout(String raw) {
        if (Strings.isBlank(raw)) {
            return null;
        }
        String trimmed = raw.trim();
        if ("default".equalsIgnoreCase(trimmed) || "-".equals(trimmed) || "none".equalsIgnoreCase(trimmed)) {
            return null;
        }
        return trimmed;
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

    public String targetGroup() {
        return targetGroup;
    }

    public String templateFilter() {
        return templateFilter;
    }

    /**
     * Optional named layout template assigned to this sign (e.g. {@code compact}, {@code game-state}, {@code lobby}).
     * {@code null} means fall back to group layout or default layout.
     */
    public String layoutName() {
        return layoutName;
    }

    public ManagedSign withLayout(String newLayoutName) {
        ManagedSign copy = new ManagedSign(world, x, y, z, targetGroup, templateFilter, newLayoutName);
        copy.assign(
                assignedServerId,
                assignedProxyName,
                assignedDisplayName,
                assignedOnline,
                assignedMax,
                assignedJoinable,
                assignedMotd,
                wallState
        );
        return copy;
    }

    public String key() {
        return world + ":" + x + ":" + y + ":" + z;
    }

    public Location location() {
        if (Bukkit.getServer() == null) {
            return null;
        }
        World w = Bukkit.getWorld(world);
        if (w == null) {
            return null;
        }
        return new Location(w, x, y, z);
    }

    public String assignedServerId() {
        return assignedServerId;
    }

    public String assignedProxyName() {
        return assignedProxyName;
    }

    public String assignedDisplayName() {
        return assignedDisplayName;
    }

    public int assignedOnline() {
        return assignedOnline;
    }

    public int assignedMax() {
        return assignedMax;
    }

    public boolean assignedJoinable() {
        return assignedJoinable;
    }

    public String assignedMotd() {
        return assignedMotd;
    }

    public String wallState() {
        return wallState;
    }

    public void clearAssignment() {
        this.assignedServerId = null;
        this.assignedProxyName = null;
        this.assignedDisplayName = null;
        this.assignedOnline = 0;
        this.assignedMax = 0;
        this.assignedJoinable = false;
        this.assignedMotd = null;
        this.wallState = "searching";
    }

    public void assign(
            String serverId,
            String proxyName,
            String displayName,
            int online,
            int max,
            boolean joinable,
            String motd,
            String wallState
    ) {
        this.assignedServerId = serverId;
        this.assignedProxyName = proxyName;
        this.assignedDisplayName = displayName;
        this.assignedOnline = online;
        this.assignedMax = max;
        this.assignedJoinable = joinable;
        this.assignedMotd = motd;
        this.wallState = wallState;
    }

    public static ManagedSign fromLocation(Location location, String targetGroup, String templateFilter) {
        return fromLocation(location, targetGroup, templateFilter, null);
    }

    public static ManagedSign fromLocation(
            Location location,
            String targetGroup,
            String templateFilter,
            String layoutName
    ) {
        return new ManagedSign(
                location.getWorld().getName(),
                location.getBlockX(),
                location.getBlockY(),
                location.getBlockZ(),
                targetGroup,
                templateFilter,
                layoutName
        );
    }
}

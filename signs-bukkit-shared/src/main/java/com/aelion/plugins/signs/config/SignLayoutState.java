package com.aelion.plugins.signs.config;

import java.util.Locale;

/**
 * Visual occupancy / lifecycle state for a wall sign.
 */
public enum SignLayoutState {
    SEARCHING,
    STARTING,
    EMPTY,
    ONLINE,
    FULL,
    INGAME,
    OFFLINE,
    DRAINING;

    public String configKey() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static SignLayoutState fromConfigKey(String key) {
        if (key == null) {
            return SEARCHING;
        }
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if ("starting".equals(normalized)
                || "provisioning".equals(normalized)
                || "restarting".equals(normalized)) {
            return STARTING;
        }
        if ("empty".equals(normalized)) {
            return EMPTY;
        }
        if ("online".equals(normalized)) {
            return ONLINE;
        }
        if ("full".equals(normalized)) {
            return FULL;
        }
        if ("ingame".equals(normalized)
                || "in-game".equals(normalized)
                || "in_game".equals(normalized)
                || "playing".equals(normalized)) {
            return INGAME;
        }
        if ("offline".equals(normalized)
                || "stopped".equals(normalized)
                || "stopping".equals(normalized)
                || "dead".equals(normalized)
                || "error".equals(normalized)) {
            return OFFLINE;
        }
        if ("draining".equals(normalized)
                || "drain".equals(normalized)
                || "maintenance".equals(normalized)) {
            return DRAINING;
        }
        return SEARCHING;
    }
}

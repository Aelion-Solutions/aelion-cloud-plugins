package com.aelion.plugins.signs.config;

import com.aelion.plugins.signs.util.Strings;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

public final class SignsConfig {

    public static final String DEFAULT_LAYOUT = "default";

    private final boolean enabled;
    private final long fleetPollMs;
    private final boolean switchToSearchingWhenFull;
    private final AnimationConfig animation;
    private final ForcefieldConfig forcefield;
    private final Map<SignLayoutState, SignLayoutsHolder> defaults;
    private final Map<String, Map<SignLayoutState, SignLayoutsHolder>> groupLayouts;
    private final MemberFilterSpec defaultMemberFilter;
    private final Map<String, MemberFilterSpec> groupFilters;
    private final Map<String, Map<SignLayoutState, SignLayoutsHolder>> namedLayouts;
    private final Map<String, String> groupLayoutRefs;

    public SignsConfig(
            boolean enabled,
            long fleetPollMs,
            boolean switchToSearchingWhenFull,
            AnimationConfig animation,
            ForcefieldConfig forcefield,
            Map<SignLayoutState, SignLayoutsHolder> defaults,
            Map<String, Map<SignLayoutState, SignLayoutsHolder>> groupLayouts,
            MemberFilterSpec defaultMemberFilter,
            Map<String, MemberFilterSpec> groupFilters
    ) {
        this(
                enabled,
                fleetPollMs,
                switchToSearchingWhenFull,
                animation,
                forcefield,
                defaults,
                groupLayouts,
                defaultMemberFilter,
                groupFilters,
                Collections.<String, Map<SignLayoutState, SignLayoutsHolder>>emptyMap(),
                Collections.<String, String>emptyMap()
        );
    }

    public SignsConfig(
            boolean enabled,
            long fleetPollMs,
            boolean switchToSearchingWhenFull,
            AnimationConfig animation,
            ForcefieldConfig forcefield,
            Map<SignLayoutState, SignLayoutsHolder> defaults,
            Map<String, Map<SignLayoutState, SignLayoutsHolder>> groupLayouts,
            MemberFilterSpec defaultMemberFilter,
            Map<String, MemberFilterSpec> groupFilters,
            Map<String, Map<SignLayoutState, SignLayoutsHolder>> namedLayouts,
            Map<String, String> groupLayoutRefs
    ) {
        this.enabled = enabled;
        this.fleetPollMs = fleetPollMs;
        this.switchToSearchingWhenFull = switchToSearchingWhenFull;
        this.animation = animation;
        this.forcefield = forcefield;
        this.defaults = defaults == null
                ? new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class)
                : defaults;
        this.groupLayouts = groupLayouts == null
                ? new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>()
                : groupLayouts;
        this.defaultMemberFilter = defaultMemberFilter == null ? MemberFilterSpec.empty() : defaultMemberFilter;
        this.groupFilters = groupFilters == null
                ? new HashMap<String, MemberFilterSpec>()
                : groupFilters;
        this.namedLayouts = namedLayouts == null
                ? new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>()
                : namedLayouts;
        this.groupLayoutRefs = groupLayoutRefs == null
                ? new HashMap<String, String>()
                : groupLayoutRefs;
    }

    public boolean enabled() {
        return enabled;
    }

    public long fleetPollMs() {
        return fleetPollMs;
    }

    public boolean switchToSearchingWhenFull() {
        return switchToSearchingWhenFull;
    }

    public AnimationConfig animation() {
        return animation;
    }

    public ForcefieldConfig forcefield() {
        return forcefield;
    }

    /** @deprecated use {@link #animation()} */
    @Deprecated
    public long animationTickMs() {
        return animation.tickMs();
    }

    /** @deprecated use {@link #forcefield()} */
    @Deprecated
    public ForcefieldConfig knockback() {
        return forcefield;
    }

    public SignLayoutsHolder layout(String groupName, SignLayoutState state) {
        return layout(null, groupName, state);
    }

    /**
     * Resolve the layout holder for a sign using precedence:
     * <ol>
     *   <li>Per-sign explicit named layout template ({@code layoutName})</li>
     *   <li>Per-group inline state override ({@code group-layouts.<group>.<state>})</li>
     *   <li>Per-group named layout reference ({@code group-layouts.<group>: <template>} or {@code layout: <template>})</li>
     *   <li>Top-level {@code layouts} defaults</li>
     * </ol>
     */
    public SignLayoutsHolder layout(String layoutName, String groupName, SignLayoutState state) {
        SignLayoutState effectiveState = state == null ? SignLayoutState.SEARCHING : state;

        if (!Strings.isBlank(layoutName)) {
            String key = layoutName.trim().toLowerCase(Locale.ROOT);
            Map<SignLayoutState, SignLayoutsHolder> template = namedLayouts.get(key);
            if (template != null) {
                SignLayoutsHolder resolved = lookupWithFallback(template, effectiveState);
                if (resolved != null) {
                    return resolved;
                }
            }
            if (DEFAULT_LAYOUT.equals(key)) {
                SignLayoutsHolder resolved = lookupWithFallback(defaults, effectiveState);
                if (resolved != null) {
                    return resolved;
                }
            }
        }

        if (!Strings.isBlank(groupName)) {
            String groupKey = groupName.trim().toLowerCase(Locale.ROOT);
            Map<SignLayoutState, SignLayoutsHolder> override = groupLayouts.get(groupKey);
            if (override != null) {
                SignLayoutsHolder direct = override.get(effectiveState);
                if (direct != null) {
                    return direct;
                }
            }
            String templateRef = groupLayoutRefs.get(groupKey);
            if (!Strings.isBlank(templateRef)) {
                Map<SignLayoutState, SignLayoutsHolder> template =
                        namedLayouts.get(templateRef.trim().toLowerCase(Locale.ROOT));
                if (template != null) {
                    SignLayoutsHolder resolved = lookupWithFallback(template, effectiveState);
                    if (resolved != null) {
                        return resolved;
                    }
                }
            }
            if (override != null) {
                SignLayoutsHolder fallbackOverride = lookupWithFallback(override, effectiveState);
                if (fallbackOverride != null) {
                    return fallbackOverride;
                }
            }
        }

        SignLayoutsHolder holder = lookupWithFallback(defaults, effectiveState);
        return holder == null ? SignLayoutsHolder.empty() : holder;
    }

    /**
     * Sorted names of all configured layout templates (always includes {@code default}).
     */
    public Set<String> templateNames() {
        Set<String> names = new TreeSet<String>();
        names.add(DEFAULT_LAYOUT);
        names.addAll(namedLayouts.keySet());
        return Collections.unmodifiableSet(names);
    }

    public boolean hasTemplate(String name) {
        if (Strings.isBlank(name)) {
            return false;
        }
        String key = name.trim().toLowerCase(Locale.ROOT);
        return DEFAULT_LAYOUT.equals(key) || namedLayouts.containsKey(key);
    }

    /**
     * Visibility filter for a target group (group-filters override, else member-filter).
     */
    public MemberFilterSpec memberFilterFor(String groupName) {
        if (groupName != null) {
            MemberFilterSpec override = groupFilters.get(groupName.toLowerCase(Locale.ROOT));
            if (override != null) {
                return override;
            }
        }
        return defaultMemberFilter;
    }

    private static SignLayoutsHolder lookupWithFallback(
            Map<SignLayoutState, SignLayoutsHolder> map,
            SignLayoutState state
    ) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        SignLayoutsHolder direct = map.get(state);
        if (direct != null) {
            return direct;
        }
        switch (state) {
            case EMPTY:
                return map.get(SignLayoutState.ONLINE);
            case OFFLINE:
                return map.get(SignLayoutState.SEARCHING);
            case DRAINING: {
                SignLayoutsHolder starting = map.get(SignLayoutState.STARTING);
                return starting != null ? starting : map.get(SignLayoutState.SEARCHING);
            }
            case INGAME: {
                SignLayoutsHolder full = map.get(SignLayoutState.FULL);
                if (full != null) {
                    return full;
                }
                SignLayoutsHolder online = map.get(SignLayoutState.ONLINE);
                return online != null ? online : map.get(SignLayoutState.SEARCHING);
            }
            default:
                return null;
        }
    }

    public static SignsConfig from(FileConfiguration yaml) {
        AnimationConfig animation = readAnimation(yaml);
        ForcefieldConfig forcefield = readForcefield(yaml);

        Map<SignLayoutState, SignLayoutsHolder> defaults = readLayouts(yaml.getConfigurationSection("layouts"));

        Map<String, Map<SignLayoutState, SignLayoutsHolder>> namedLayouts =
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>();
        readNamedLayoutsInto(yaml.getConfigurationSection("named-layouts"), namedLayouts);
        readNamedLayoutsInto(yaml.getConfigurationSection("templates"), namedLayouts);
        if (!namedLayouts.containsKey(DEFAULT_LAYOUT) && !defaults.isEmpty()) {
            namedLayouts.put(DEFAULT_LAYOUT, defaults);
        }

        Map<String, Map<SignLayoutState, SignLayoutsHolder>> groupLayouts =
                new HashMap<String, Map<SignLayoutState, SignLayoutsHolder>>();
        Map<String, String> groupLayoutRefs = new HashMap<String, String>();
        ConfigurationSection groups = yaml.getConfigurationSection("group-layouts");
        if (groups != null) {
            for (String key : groups.getKeys(false)) {
                String lower = key.toLowerCase(Locale.ROOT);
                if (groups.isString(key)) {
                    String ref = groups.getString(key);
                    if (!Strings.isBlank(ref)) {
                        groupLayoutRefs.put(lower, ref.trim().toLowerCase(Locale.ROOT));
                    }
                    continue;
                }
                ConfigurationSection groupSec = groups.getConfigurationSection(key);
                if (groupSec == null) {
                    continue;
                }
                String ref = groupSec.getString("layout", groupSec.getString("template"));
                if (!Strings.isBlank(ref)) {
                    groupLayoutRefs.put(lower, ref.trim().toLowerCase(Locale.ROOT));
                }
                Map<SignLayoutState, SignLayoutsHolder> inline = readLayouts(groupSec);
                if (!inline.isEmpty()) {
                    groupLayouts.put(lower, inline);
                }
            }
        }

        MemberFilterSpec defaultFilter = MemberFilterSpec.from(yaml.getConfigurationSection("member-filter"));
        Map<String, MemberFilterSpec> groupFilters = new HashMap<String, MemberFilterSpec>();
        ConfigurationSection filterGroups = yaml.getConfigurationSection("group-filters");
        if (filterGroups != null) {
            for (String key : filterGroups.getKeys(false)) {
                groupFilters.put(
                        key.toLowerCase(Locale.ROOT),
                        MemberFilterSpec.from(filterGroups.getConfigurationSection(key))
                );
            }
        }

        return new SignsConfig(
                yaml.getBoolean("enabled", true),
                Math.max(500L, yaml.getLong("fleet-poll-ms", 2000L)),
                yaml.getBoolean("switch-to-searching-when-full", true),
                animation,
                forcefield,
                defaults,
                groupLayouts,
                defaultFilter,
                groupFilters,
                namedLayouts,
                groupLayoutRefs
        );
    }

    private static void readNamedLayoutsInto(
            ConfigurationSection section,
            Map<String, Map<SignLayoutState, SignLayoutsHolder>> target
    ) {
        if (section == null) {
            return;
        }
        for (String name : section.getKeys(false)) {
            ConfigurationSection templateSec = section.getConfigurationSection(name);
            if (templateSec == null) {
                continue;
            }
            Map<SignLayoutState, SignLayoutsHolder> parsed = readLayouts(templateSec);
            if (!parsed.isEmpty()) {
                target.put(name.trim().toLowerCase(Locale.ROOT), parsed);
            }
        }
    }

    private static AnimationConfig readAnimation(FileConfiguration yaml) {
        ConfigurationSection section = yaml.getConfigurationSection("animation");
        long tickMs;
        AnimationSyncMode syncMode;
        boolean onlyNear;
        double nearRadius;
        if (section != null) {
            tickMs = Math.max(20L, section.getLong("tick-ms", 50L));
            syncMode = AnimationSyncMode.fromConfig(section.getString("sync-mode", "global"));
            onlyNear = section.getBoolean("only-when-players-near", false);
            nearRadius = Math.max(1.0, section.getDouble("player-near-radius", 32.0));
        } else {
            tickMs = Math.max(20L, yaml.getLong("animation-tick-ms", 50L));
            syncMode = AnimationSyncMode.GLOBAL;
            onlyNear = false;
            nearRadius = 32.0;
        }
        return new AnimationConfig(tickMs, syncMode, onlyNear, nearRadius);
    }

    private static ForcefieldConfig readForcefield(FileConfiguration yaml) {
        ConfigurationSection ff = yaml.getConfigurationSection("forcefield");
        ConfigurationSection knock = yaml.getConfigurationSection("knockback");
        ConfigurationSection src = ff != null ? ff : knock;

        boolean enabled = src == null || src.getBoolean("enabled", true);
        ForcefieldShape shape = ForcefieldShape.fromConfig(src == null ? "sphere" : src.getString("shape", "sphere"));
        double radius = src == null
                ? 1.0
                : src.getDouble("radius", src.getDouble("distance", 1.0));
        double height = src == null ? 2.0 : src.getDouble("height", 2.0);
        double yOffset = src == null ? 0.0 : src.getDouble("y-offset", 0.0);
        double strength = src == null ? 0.8 : src.getDouble("strength", 0.8);
        double verticalStrength = src == null ? 0.25 : src.getDouble("vertical-strength", 0.25);
        long checkInterval = src == null ? 5L : Math.max(1L, src.getLong("check-interval-ticks", 5L));
        long cooldownMs = src == null ? 250L : Math.max(0L, src.getLong("cooldown-ms", 250L));
        String bypass = src == null
                ? "aelion.signs.forcefield.bypass"
                : src.getString(
                        "bypass-permission",
                        ff != null
                                ? "aelion.signs.forcefield.bypass"
                                : "aelion.signs.knockback.bypass");

        Set<SignLayoutState> applyWhen = EnumSet.allOf(SignLayoutState.class);
        if (src != null && src.isList("apply-when")) {
            applyWhen = EnumSet.noneOf(SignLayoutState.class);
            for (String raw : src.getStringList("apply-when")) {
                applyWhen.add(SignLayoutState.fromConfigKey(raw));
            }
            if (applyWhen.isEmpty()) {
                applyWhen = EnumSet.allOf(SignLayoutState.class);
            }
        }

        boolean particlesEnabled = false;
        String particleType = "CRIT";
        int particleCount = 3;
        boolean soundEnabled = false;
        String soundType = "ENTITY_PLAYER_ATTACK_KNOCKBACK";
        float soundVolume = 0.4f;
        float soundPitch = 1.2f;
        if (src != null) {
            ConfigurationSection particles = src.getConfigurationSection("particles");
            if (particles != null) {
                particlesEnabled = particles.getBoolean("enabled", false);
                particleType = particles.getString("type", "CRIT");
                particleCount = Math.max(1, particles.getInt("count", 3));
            }
            ConfigurationSection sound = src.getConfigurationSection("sound");
            if (sound != null) {
                soundEnabled = sound.getBoolean("enabled", false);
                soundType = sound.getString("type", "ENTITY_PLAYER_ATTACK_KNOCKBACK");
                soundVolume = (float) sound.getDouble("volume", 0.4);
                soundPitch = (float) sound.getDouble("pitch", 1.2);
            }
        }

        return new ForcefieldConfig(
                enabled,
                shape,
                radius,
                height,
                yOffset,
                strength,
                verticalStrength,
                checkInterval,
                cooldownMs,
                bypass,
                applyWhen,
                particlesEnabled,
                particleType,
                particleCount,
                soundEnabled,
                soundType,
                soundVolume,
                soundPitch
        );
    }

    private static Map<SignLayoutState, SignLayoutsHolder> readLayouts(ConfigurationSection section) {
        Map<SignLayoutState, SignLayoutsHolder> map = new EnumMap<SignLayoutState, SignLayoutsHolder>(SignLayoutState.class);
        if (section == null) {
            return map;
        }
        for (SignLayoutState state : SignLayoutState.values()) {
            ConfigurationSection stateSec = section.getConfigurationSection(state.configKey());
            if (stateSec == null && state == SignLayoutState.INGAME) {
                stateSec = section.getConfigurationSection("in-game");
            }
            if (stateSec == null) {
                continue;
            }
            double aps = stateSec.getDouble("animations-per-second", 0);
            AnimationMode mode = AnimationMode.fromConfig(stateSec.getString("mode", "loop"));
            List<SignLayoutFrame> frames = new ArrayList<SignLayoutFrame>();
            List<?> rawFrames = stateSec.getList("frames");
            if (rawFrames != null) {
                for (Object raw : rawFrames) {
                    if (!(raw instanceof Map)) {
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typed = (Map<String, Object>) raw;
                    List<String> lines = new ArrayList<String>();
                    Object linesObj = typed.get("lines");
                    if (linesObj instanceof List) {
                        for (Object line : (List<?>) linesObj) {
                            lines.add(line == null ? "" : String.valueOf(line));
                        }
                    }
                    Material material = Material.AIR;
                    Object matObj = typed.get("block-material");
                    if (matObj != null) {
                        Material parsed = resolveMaterial(String.valueOf(matObj));
                        if (parsed != null) {
                            material = parsed;
                        }
                    }
                    frames.add(new SignLayoutFrame(lines, material));
                }
            }
            map.put(state, new SignLayoutsHolder(aps, mode, frames));
        }
        return map;
    }

    private static Material resolveMaterial(String name) {
        if (Strings.isBlank(name)) {
            return null;
        }
        Material matched = Material.matchMaterial(name);
        if (matched != null) {
            return matched;
        }
        String upper = name.trim().toUpperCase(Locale.ROOT);
        if ("REDSTONE_BLOCK".equals(upper)) {
            return Material.matchMaterial("REDSTONE_BLOCK");
        }
        if ("GOLD_BLOCK".equals(upper)) {
            return Material.matchMaterial("GOLD_BLOCK");
        }
        if ("EMERALD_BLOCK".equals(upper)) {
            return Material.matchMaterial("EMERALD_BLOCK");
        }
        if ("BEDROCK".equals(upper)) {
            return Material.matchMaterial("BEDROCK");
        }
        return null;
    }
}

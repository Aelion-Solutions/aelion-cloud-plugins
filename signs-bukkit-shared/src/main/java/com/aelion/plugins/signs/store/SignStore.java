package com.aelion.plugins.signs.store;

import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.util.Strings;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class SignStore {

    private final File dataFolder;
    private final Logger logger;
    private final File file;
    private final Map<String, ManagedSign> signs = new LinkedHashMap<String, ManagedSign>();
    private boolean dirty;

    public SignStore(JavaPlugin plugin) {
        this(plugin.getDataFolder(), plugin.getLogger());
    }

    public SignStore(File dataFolder, Logger logger) {
        this.dataFolder = dataFolder;
        this.logger = logger == null ? Logger.getLogger(SignStore.class.getName()) : logger;
        this.file = new File(dataFolder, "signs.yml");
    }

    public File file() {
        return file;
    }

    public boolean isDirty() {
        return dirty;
    }

    public Collection<ManagedSign> all() {
        return new ArrayList<ManagedSign>(signs.values());
    }

    public int size() {
        return signs.size();
    }

    public boolean isEmpty() {
        return signs.isEmpty();
    }

    public boolean containsKey(String key) {
        return signs.containsKey(key);
    }

    public ManagedSign get(String key) {
        return signs.get(key);
    }

    public ManagedSign getAt(String world, int x, int y, int z) {
        return signs.get(world + ":" + x + ":" + y + ":" + z);
    }

    public void put(ManagedSign sign) {
        signs.put(sign.key(), sign);
        dirty = true;
    }

    public boolean remove(String key) {
        boolean removed = signs.remove(key) != null;
        if (removed) {
            dirty = true;
        }
        return removed;
    }

    public int removeAll() {
        int size = signs.size();
        if (size > 0) {
            signs.clear();
            dirty = true;
        }
        return size;
    }

    public int removeWorld(String world) {
        List<String> keys = new ArrayList<String>();
        for (ManagedSign sign : signs.values()) {
            if (sign.world().equalsIgnoreCase(world)) {
                keys.add(sign.key());
            }
        }
        for (String key : keys) {
            signs.remove(key);
        }
        if (!keys.isEmpty()) {
            dirty = true;
        }
        return keys.size();
    }

    public void load() {
        signs.clear();
        dirty = false;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        List<?> list = yaml.getList("signs");
        if (list == null) {
            ConfigurationSection section = yaml.getConfigurationSection("signs");
            if (section != null) {
                for (String key : section.getKeys(false)) {
                    ConfigurationSection entry = section.getConfigurationSection(key);
                    if (entry != null) {
                        addFromSection(entry);
                    }
                }
            }
            return;
        }
        for (Object raw : list) {
            if (raw instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) raw;
                String world = readNonNullString(typed.get("world"));
                int x = toInt(typed.get("x"));
                int y = toInt(typed.get("y"));
                int z = toInt(typed.get("z"));
                String group = readNonNullString(typed.get("target-group"));
                String filter = readNullableString(typed.get("template-filter"));
                String layout = readNullableString(typed.get("layout"));
                if (!Strings.isBlank(world) && !Strings.isBlank(group)) {
                    signs.put(
                            world + ":" + x + ":" + y + ":" + z,
                            new ManagedSign(world, x, y, z, group, filter, layout)
                    );
                }
            }
        }
    }

    /**
     * Save only if signs have been modified since load/save.
     * Prevents creating or overwriting an empty {@code signs.yml} on zero-sign servers.
     */
    public void saveIfDirty() {
        if (!dirty) {
            return;
        }
        save();
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        for (ManagedSign sign : signs.values()) {
            Map<String, Object> entry = new LinkedHashMap<String, Object>();
            entry.put("world", sign.world());
            entry.put("x", sign.x());
            entry.put("y", sign.y());
            entry.put("z", sign.z());
            entry.put("target-group", sign.targetGroup());
            if (sign.templateFilter() != null) {
                entry.put("template-filter", sign.templateFilter());
            }
            if (sign.layoutName() != null) {
                entry.put("layout", sign.layoutName());
            }
            list.add(entry);
        }
        yaml.set("signs", list);
        try {
            if (!dataFolder.exists() && !dataFolder.mkdirs()) {
                logger.warning("Could not create plugin data folder");
            }
            File tmp = new File(dataFolder, "signs.yml.tmp");
            yaml.save(tmp);
            Path tmpPath = tmp.toPath();
            Path targetPath = file.toPath();
            try {
                Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Failed to save signs.yml", e);
        }
    }

    private void addFromSection(ConfigurationSection entry) {
        String world = entry.getString("world", "");
        String group = entry.getString("target-group", "");
        if (Strings.isBlank(world) || Strings.isBlank(group)) {
            return;
        }
        ManagedSign sign = new ManagedSign(
                world,
                entry.getInt("x"),
                entry.getInt("y"),
                entry.getInt("z"),
                group,
                entry.getString("template-filter"),
                entry.getString("layout")
        );
        signs.put(sign.key(), sign);
    }

    private static String readNonNullString(Object raw) {
        return raw == null ? "" : String.valueOf(raw).trim();
    }

    private static String readNullableString(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = String.valueOf(raw).trim();
        return value.isEmpty() ? null : value;
    }

    private static int toInt(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

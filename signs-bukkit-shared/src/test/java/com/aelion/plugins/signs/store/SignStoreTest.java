package com.aelion.plugins.signs.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aelion.plugins.signs.model.ManagedSign;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void saveIfDirtyDoesNotCreateEmptyFile() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.load();
        assertFalse(store.isDirty());

        store.saveIfDirty();
        assertFalse(new File(tempDir.toFile(), "signs.yml").exists());
    }

    @Test
    void roundTripPersistsLayoutAtomicallyWithoutLeavingTmpFile() {
        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.put(new ManagedSign("lobby", 10, 65, -4, "bedwars", "bw-", "game-state"));
        store.put(new ManagedSign("lobby", 11, 65, -4, "hub", null, "default"));
        assertTrue(store.isDirty());

        store.save();
        assertFalse(store.isDirty());
        assertTrue(new File(tempDir.toFile(), "signs.yml").exists());
        assertFalse(new File(tempDir.toFile(), "signs.yml.tmp").exists());

        SignStore reloaded = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        reloaded.load();
        assertEquals(2, reloaded.size());
        assertFalse(reloaded.isDirty());

        ManagedSign s1 = reloaded.getAt("lobby", 10, 65, -4);
        assertNotNull(s1);
        assertEquals("bedwars", s1.targetGroup());
        assertEquals("bw-", s1.templateFilter());
        assertEquals("game-state", s1.layoutName());

        ManagedSign s2 = reloaded.getAt("lobby", 11, 65, -4);
        assertNotNull(s2);
        assertNull(s2.layoutName(), "'default' normalizes to null");
    }

    @Test
    void loadIgnoresNullWorldOrGroupEntriesSafely() throws Exception {
        String yaml = "signs:\n"
                + "  - world: null\n"
                + "    x: 1\n"
                + "    y: 64\n"
                + "    z: 1\n"
                + "    target-group: bedwars\n"
                + "  - world: lobby\n"
                + "    x: 2\n"
                + "    y: 64\n"
                + "    z: 1\n"
                + "    target-group: null\n"
                + "  - world: lobby\n"
                + "    x: 3\n"
                + "    y: 64\n"
                + "    z: 1\n"
                + "    target-group: skywars\n"
                + "    layout: compact\n";
        Files.write(tempDir.resolve("signs.yml"), yaml.getBytes(StandardCharsets.UTF_8));

        SignStore store = new SignStore(tempDir.toFile(), Logger.getAnonymousLogger());
        store.load();

        assertEquals(1, store.size(), "Entries with null world or group must be skipped, never stored as 'null'");
        assertNull(store.getAt("null", 1, 64, 1));
        ManagedSign valid = store.getAt("lobby", 3, 64, 1);
        assertNotNull(valid);
        assertEquals("skywars", valid.targetGroup());
        assertEquals("compact", valid.layoutName());
    }
}

package com.abderrahmane.chestmemory;

import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.ChestMemoryStorage;
import com.abderrahmane.chestmemory.data.StoredItemEntry;
import com.abderrahmane.chestmemory.data.TrackedContainer;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import com.abderrahmane.chestmemory.search.SearchQueryEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ChestMemoryCoreTest {

    @Test
    void doubleChestCanonicalizationReplacesSingleHalfWithoutDuplicates() {
        ChestMemoryDatabase db = new ChestMemoryDatabase();

        TrackedContainer single = new TrackedContainer(
                10, 64, 5,
                false, 0, 0, 0,
                false, "overworld", "minecraft:chest", "", 1000L,
                List.of(new StoredItemEntry("minecraft:diamond", 12, "", List.of(), List.of(), false, ""))
        );
        db.putContainer(single);
        assertEquals(1, db.getRegularContainerCount());

        // Second half placed at (9, 64, 5) makes (9, 64, 5) canonical lower primary pos
        TrackedContainer doubleChest = new TrackedContainer(
                9, 64, 5,
                true, 10, 64, 5,
                false, "overworld", "minecraft:chest", "Treasure", 2000L,
                List.of(new StoredItemEntry("minecraft:diamond", 64, "", List.of(), List.of(), false, ""))
        );
        db.putContainer(doubleChest);

        assertEquals(1, db.getRegularContainerCount());
        assertNull(db.getByKey("10,64,5"));
        TrackedContainer stored = db.getByKey("9,64,5");
        assertNotNull(stored);
        assertTrue(stored.hasSecondPos);
        assertTrue(stored.matchesPos(new BlockPos(10, 64, 5)));

        AABB merged = stored.createMergedAABB();
        assertEquals(2.01, merged.getXsize(), 1e-4);
        assertEquals(1.01, merged.getYsize(), 1e-4);
        assertEquals(1.01, merged.getZsize(), 1e-4);
    }

    @Test
    void enderChestStoredGloballyUnderSpecialKey() {
        ChestMemoryDatabase db = new ChestMemoryDatabase();
        TrackedContainer ec = new TrackedContainer(
                100, 70, -40,
                false, 0, 0, 0,
                true, "overworld", "minecraft:ender_chest", "", 5000L,
                List.of(new StoredItemEntry("minecraft:netherite_ingot", 4, "", List.of(), List.of(), false, ""))
        );
        db.putContainer(ec);

        assertEquals(0, db.getRegularContainerCount());
        assertEquals(1, db.getTotalDisplayCount(true));
        assertEquals(0, db.getTotalDisplayCount(false));
        assertNotNull(db.getByKey(TrackedContainer.ENDER_CHEST_KEY));
    }

    @Test
    void asyncStoragePersistsAndClearsOnDisconnect(@TempDir Path tempDir) throws Exception {
        ChestMemoryStorage storage = new ChestMemoryStorage();
        ChestMemoryDatabase db = new ChestMemoryDatabase();
        String worldId = WorldKeyResolver.sanitizeWithShortHash("play.example.net");

        storage.setActiveSession(tempDir, worldId, "overworld", db);
        Thread.sleep(100);

        TrackedContainer chest = new TrackedContainer(
                4, 65, -8,
                false, 0, 0, 0,
                false, "overworld", "minecraft:barrel", "Tools", 9999L,
                List.of(new StoredItemEntry("minecraft:iron_pickaxe", 1, "Silk", List.of("Silk Touch"), List.of("silk_touch"), false, ""))
        );
        db.putContainer(chest);
        storage.markContainerUpdated(chest);

        storage.flushAndClearOnDisconnect(db);
        assertEquals(0, db.getTotalDisplayCount(true));

        storage.shutdownExecutor();
        Path expectedFile = ChestMemoryStorage.dimensionFilePath(tempDir, worldId, "overworld");
        assertTrue(Files.isRegularFile(expectedFile));

        // Reload in fresh session
        ChestMemoryStorage storage2 = new ChestMemoryStorage();
        ChestMemoryDatabase db2 = new ChestMemoryDatabase();
        storage2.setActiveSession(tempDir, worldId, "overworld", db2);
        Thread.sleep(250);
        TrackedContainer reloaded = db2.getByKey("4,65,-8");
        assertNotNull(reloaded);
        assertEquals("Tools", reloaded.customTitle);
        assertEquals(1, reloaded.items.size());
        assertEquals("minecraft:iron_pickaxe", reloaded.items.get(0).itemId);
        storage2.shutdownExecutor();
    }

    @Test
    void arabicAndEnglishSearchNormalization() {
        assertEquals("mending", SearchQueryEngine.normalizeSearchText("  Mending  "));
        assertEquals("الماس", SearchQueryEngine.normalizeSearchText("أَلْمَاس"));
        assertEquals("اصلاح", SearchQueryEngine.normalizeSearchText("إِصْلَاح"));
    }

    @Test
    void configSanitizesBoundsAndPersists(@TempDir Path tempDir) {
        Path cfgPath = tempDir.resolve("chestmemory.json");
        ChestMemoryConfig cfg = new ChestMemoryConfig();
        cfg.highlightRadius = 9999;
        cfg.highlightDurationSeconds = -5;
        cfg.saveToPath(cfgPath);

        ChestMemoryConfig loaded = ChestMemoryConfig.loadFromPath(cfgPath);
        assertEquals(ChestMemoryConfig.MAX_RADIUS, loaded.highlightRadius);
        assertEquals(0, loaded.highlightDurationSeconds);
        assertTrue(loaded.showGuideLine);
        assertTrue(loaded.autoClearOnOpen);
        assertTrue(loaded.indexShulkerContents);
        assertTrue(loaded.pruneBrokenContainers);
        assertTrue(loaded.rememberEnderChest);
    }
}

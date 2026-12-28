package com.abderrahmane.chestmemory.data;

import com.abderrahmane.chestmemory.ChestMemoryClient;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Asynchronous, debounced JSON persistence under
 * {@code <gameDir>/chestmemory/worlds/<safeWorldId>/<safeDimId>.json}.
 * Never performs disk IO on the render or client tick thread.
 */
public final class ChestMemoryStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long DEBOUNCE_DELAY_MS = 2000L;

    private static final class DimensionPayload {
        int schemaVersion = 1;
        String worldId = "";
        String dimensionId = "";
        List<TrackedContainer> containers = new ArrayList<>();
    }

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ChestMemory-IO");
        t.setDaemon(true);
        return t;
    });

    private final Object stateLock = new Object();
    private final Set<String> deletedKeysSinceLoad = new HashSet<>();

    private Path activeGameDir;
    private String activeWorldId = "";
    private String activeDimId = "";
    private long sessionEpoch;
    private boolean dimensionDirty;
    private boolean enderDirty;
    private boolean enderDeletedSinceLoad;
    private ScheduledFuture<?> pendingDebounceTask;
    private ChestMemoryDatabase attachedDb;

    public void setActiveSession(Path gameDir, String worldId, String dimId, ChestMemoryDatabase db) {
        if (gameDir == null || worldId == null || dimId == null || db == null) {
            return;
        }
        final Path prevDimensionPath;
        final Path prevEnderPath;
        final List<TrackedContainer> prevDimensionSnapshot;
        final TrackedContainer prevEnderSnapshot;
        final String prevWorldId;
        final String prevDimId;
        final boolean switchingWorld;
        final long loadEpoch;

        synchronized (stateLock) {
            cancelPendingDebounceLocked();
            switchingWorld = !worldId.equals(activeWorldId);
            boolean sameDimension = !switchingWorld && dimId.equals(activeDimId) && gameDir.equals(activeGameDir);
            if (sameDimension) {
                return;
            }

            if (attachedDb != null && activeGameDir != null && !activeWorldId.isEmpty() && !activeDimId.isEmpty()) {
                prevWorldId = activeWorldId;
                prevDimId = activeDimId;
                prevDimensionPath = dimensionFilePath(activeGameDir, activeWorldId, activeDimId);
                prevEnderPath = enderFilePath(activeGameDir, activeWorldId);
                prevDimensionSnapshot = dimensionDirty ? attachedDb.deepCopyRegularContainers() : null;
                TrackedContainer ec = attachedDb.getEnderChest();
                prevEnderSnapshot = (enderDirty && ec != null) ? ec.deepCopy() : null;
            } else {
                prevWorldId = "";
                prevDimId = "";
                prevDimensionPath = null;
                prevEnderPath = null;
                prevDimensionSnapshot = null;
                prevEnderSnapshot = null;
            }

            dimensionDirty = false;
            if (switchingWorld) {
                enderDirty = false;
                enderDeletedSinceLoad = false;
                db.clearAll();
            } else {
                db.clearDimensionOnly();
            }
            deletedKeysSinceLoad.clear();

            activeGameDir = gameDir;
            activeWorldId = worldId;
            activeDimId = dimId;
            attachedDb = db;
            loadEpoch = ++sessionEpoch;
        }

        if (prevDimensionSnapshot != null && prevDimensionPath != null) {
            executor.execute(() -> writeDimensionFile(prevDimensionPath, prevWorldId, prevDimId, prevDimensionSnapshot));
        }
        if (prevEnderSnapshot != null && prevEnderPath != null) {
            executor.execute(() -> writeEnderFile(prevEnderPath, prevEnderSnapshot));
        }

        final Path targetDimPath = dimensionFilePath(gameDir, worldId, dimId);
        final Path targetEnderPath = enderFilePath(gameDir, worldId);
        executor.execute(() -> loadSessionAsync(loadEpoch, targetDimPath, switchingWorld ? targetEnderPath : null, db));
    }

    public void markContainerUpdated(TrackedContainer container) {
        if (container == null) {
            return;
        }
        synchronized (stateLock) {
            if (container.isEnderChest) {
                enderDirty = true;
                enderDeletedSinceLoad = false;
            } else {
                dimensionDirty = true;
                deletedKeysSinceLoad.remove(container.canonicalKey());
            }
            scheduleDebouncedSaveLocked();
        }
    }

    public void markContainerRemoved(String key) {
        if (key == null) {
            return;
        }
        synchronized (stateLock) {
            if (TrackedContainer.ENDER_CHEST_KEY.equals(key)) {
                enderDirty = true;
                enderDeletedSinceLoad = true;
            } else {
                dimensionDirty = true;
                deletedKeysSinceLoad.add(key);
            }
            scheduleDebouncedSaveLocked();
        }
    }

    public void flushAndClearOnDisconnect(ChestMemoryDatabase db) {
        final Path dimPath;
        final Path enderPath;
        final String worldId;
        final String dimId;
        final List<TrackedContainer> dimSnapshot;
        final TrackedContainer enderSnapshot;
        final boolean writeEnderDeletion;

        synchronized (stateLock) {
            cancelPendingDebounceLocked();
            sessionEpoch++;

            if (activeGameDir != null && !activeWorldId.isEmpty() && !activeDimId.isEmpty() && db != null) {
                worldId = activeWorldId;
                dimId = activeDimId;
                dimPath = dimensionFilePath(activeGameDir, worldId, dimId);
                enderPath = enderFilePath(activeGameDir, worldId);
                dimSnapshot = dimensionDirty ? db.deepCopyRegularContainers() : null;
                TrackedContainer ec = db.getEnderChest();
                enderSnapshot = (enderDirty && ec != null) ? ec.deepCopy() : null;
                writeEnderDeletion = enderDirty && ec == null && enderDeletedSinceLoad;
            } else {
                worldId = "";
                dimId = "";
                dimPath = null;
                enderPath = null;
                dimSnapshot = null;
                enderSnapshot = null;
                writeEnderDeletion = false;
            }

            dimensionDirty = false;
            enderDirty = false;
            enderDeletedSinceLoad = false;
            deletedKeysSinceLoad.clear();
            activeGameDir = null;
            activeWorldId = "";
            activeDimId = "";
            attachedDb = null;

            if (db != null) {
                db.clearAll();
            }
        }

        if (dimSnapshot != null && dimPath != null) {
            executor.execute(() -> writeDimensionFile(dimPath, worldId, dimId, dimSnapshot));
        }
        if (enderSnapshot != null && enderPath != null) {
            executor.execute(() -> writeEnderFile(enderPath, enderSnapshot));
        } else if (writeEnderDeletion && enderPath != null) {
            executor.execute(() -> deleteFileQuietly(enderPath));
        }
    }

    public void shutdownExecutor() {
        flushAndClearOnDisconnect(attachedDb);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(2500L, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    private void scheduleDebouncedSaveLocked() {
        if (executor.isShutdown()) {
            return;
        }
        cancelPendingDebounceLocked();
        final long scheduledEpoch = sessionEpoch;
        pendingDebounceTask = executor.schedule(() -> runDebouncedSave(scheduledEpoch), DEBOUNCE_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private void cancelPendingDebounceLocked() {
        if (pendingDebounceTask != null) {
            pendingDebounceTask.cancel(false);
            pendingDebounceTask = null;
        }
    }

    private void runDebouncedSave(long scheduledEpoch) {
        final Path dimPath;
        final Path enderPath;
        final String worldId;
        final String dimId;
        final List<TrackedContainer> dimSnapshot;
        final TrackedContainer enderSnapshot;
        final boolean deleteEnder;

        synchronized (stateLock) {
            pendingDebounceTask = null;
            if (scheduledEpoch != sessionEpoch || attachedDb == null || activeGameDir == null
                    || activeWorldId.isEmpty() || activeDimId.isEmpty()) {
                return;
            }
            worldId = activeWorldId;
            dimId = activeDimId;
            dimPath = dimensionFilePath(activeGameDir, worldId, dimId);
            enderPath = enderFilePath(activeGameDir, worldId);
            dimSnapshot = dimensionDirty ? attachedDb.deepCopyRegularContainers() : null;
            TrackedContainer ec = attachedDb.getEnderChest();
            enderSnapshot = (enderDirty && ec != null) ? ec.deepCopy() : null;
            deleteEnder = enderDirty && ec == null && enderDeletedSinceLoad;
            dimensionDirty = false;
            enderDirty = false;
        }

        if (dimSnapshot != null) {
            writeDimensionFile(dimPath, worldId, dimId, dimSnapshot);
        }
        if (enderSnapshot != null) {
            writeEnderFile(enderPath, enderSnapshot);
        } else if (deleteEnder) {
            deleteFileQuietly(enderPath);
        }
    }

    private void loadSessionAsync(long expectedEpoch, Path dimPath, Path enderPathOrNull, ChestMemoryDatabase db) {
        List<TrackedContainer> loadedDim = readDimensionFile(dimPath);
        TrackedContainer loadedEnder = enderPathOrNull != null ? readEnderFile(enderPathOrNull) : null;

        synchronized (stateLock) {
            if (expectedEpoch != sessionEpoch) {
                return;
            }
            if (loadedDim != null && !loadedDim.isEmpty()) {
                db.mergeLoadedDimensionContainers(loadedDim, deletedKeysSinceLoad);
            }
            if (loadedEnder != null) {
                db.mergeLoadedEnderChest(loadedEnder, enderDeletedSinceLoad);
            }
        }
    }

    public static Path dimensionFilePath(Path gameDir, String worldId, String dimId) {
        return gameDir.resolve("chestmemory").resolve("worlds").resolve(worldId).resolve(dimId + ".json");
    }

    public static Path enderFilePath(Path gameDir, String worldId) {
        return gameDir.resolve("chestmemory").resolve("worlds").resolve(worldId).resolve("ender_chest.json");
    }

    private static List<TrackedContainer> readDimensionFile(Path path) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            DimensionPayload payload = GSON.fromJson(reader, DimensionPayload.class);
            if (payload != null && payload.containers != null) {
                return payload.containers;
            }
        } catch (Exception e) {
            ChestMemoryClient.LOGGER.warn("Failed to load ChestMemory file {}: {}", path, e.getMessage());
        }
        return null;
    }

    private static TrackedContainer readEnderFile(Path path) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, TrackedContainer.class);
        } catch (Exception e) {
            ChestMemoryClient.LOGGER.warn("Failed to load ChestMemory Ender Chest {}: {}", path, e.getMessage());
        }
        return null;
    }

    private static void writeDimensionFile(Path path, String worldId, String dimId, List<TrackedContainer> containers) {
        DimensionPayload payload = new DimensionPayload();
        payload.schemaVersion = 1;
        payload.worldId = worldId;
        payload.dimensionId = dimId;
        payload.containers = containers;
        writeAtomicJson(path, payload);
    }

    private static void writeEnderFile(Path path, TrackedContainer enderContainer) {
        writeAtomicJson(path, enderContainer);
    }

    private static void writeAtomicJson(Path path, Object payload) {
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(payload, writer);
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            ChestMemoryClient.LOGGER.warn("Failed to persist {}: {}", path, e.getMessage());
        }
    }

    private static void deleteFileQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            ChestMemoryClient.LOGGER.warn("Failed to remove {}: {}", path, e.getMessage());
        }
    }
}

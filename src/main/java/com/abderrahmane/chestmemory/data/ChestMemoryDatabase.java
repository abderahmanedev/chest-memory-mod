package com.abderrahmane.chestmemory.data;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory storage of remembered containers for the active world & dimension, plus global Ender Chest.
 */
public final class ChestMemoryDatabase {
    private final ConcurrentHashMap<String, TrackedContainer> containers = new ConcurrentHashMap<>();
    private final AtomicLong version = new AtomicLong(1L);
    private volatile TrackedContainer enderChest;

    public long getVersion() {
        return version.get();
    }

    public int getRegularContainerCount() {
        return containers.size();
    }

    public int getTotalDisplayCount(boolean includeEnderChest) {
        return containers.size() + (includeEnderChest && enderChest != null ? 1 : 0);
    }

    public TrackedContainer getByKey(String key) {
        if (TrackedContainer.ENDER_CHEST_KEY.equals(key)) {
            return enderChest;
        }
        return key != null ? containers.get(key) : null;
    }

    public TrackedContainer getEnderChest() {
        return enderChest;
    }

    public synchronized void putContainer(TrackedContainer container) {
        if (container == null) {
            return;
        }
        container.sanitize();
        if (container.isEnderChest) {
            enderChest = container;
            version.incrementAndGet();
            return;
        }

        BlockPos primary = container.primaryPos();
        BlockPos second = container.secondPosOrNull();
        String newKey = container.canonicalKey();

        // Remove any previously tracked single-chest or stale double-chest overlapping either half
        containers.entrySet().removeIf(entry -> {
            if (newKey.equals(entry.getKey())) {
                return false;
            }
            return entry.getValue().overlaps(primary, second);
        });
        containers.put(newKey, container);
        version.incrementAndGet();
    }

    public synchronized boolean removeContainerByKey(String key) {
        if (key == null) {
            return false;
        }
        if (TrackedContainer.ENDER_CHEST_KEY.equals(key)) {
            if (enderChest != null) {
                enderChest = null;
                version.incrementAndGet();
                return true;
            }
            return false;
        }
        if (containers.remove(key) != null) {
            version.incrementAndGet();
            return true;
        }
        return false;
    }

    public synchronized void mergeLoadedDimensionContainers(
            List<TrackedContainer> loaded,
            java.util.Set<String> deletedKeysSinceSessionStart
    ) {
        if (loaded == null || loaded.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (TrackedContainer item : loaded) {
            if (item == null || item.isEnderChest) {
                continue;
            }
            item.sanitize();
            String key = item.canonicalKey();
            if (deletedKeysSinceSessionStart != null && deletedKeysSinceSessionStart.contains(key)) {
                continue;
            }
            TrackedContainer existing = containers.get(key);
            if (existing == null || item.lastUpdatedEpochMs > existing.lastUpdatedEpochMs) {
                containers.put(key, item);
                changed = true;
            }
        }
        if (changed) {
            version.incrementAndGet();
        }
    }

    public synchronized void mergeLoadedEnderChest(TrackedContainer loadedEnder, boolean deletedSinceStart) {
        if (loadedEnder == null || deletedSinceStart) {
            return;
        }
        loadedEnder.sanitize();
        loadedEnder.isEnderChest = true;
        if (enderChest == null || loadedEnder.lastUpdatedEpochMs > enderChest.lastUpdatedEpochMs) {
            enderChest = loadedEnder;
            version.incrementAndGet();
        }
    }

    public List<TrackedContainer> snapshotContainers(boolean includeEnderChest) {
        List<TrackedContainer> list = new ArrayList<>(containers.size() + 1);
        for (TrackedContainer c : containers.values()) {
            list.add(c);
        }
        TrackedContainer ec = enderChest;
        if (includeEnderChest && ec != null) {
            list.add(ec);
        }
        return list;
    }

    public List<TrackedContainer> deepCopyRegularContainers() {
        List<TrackedContainer> copy = new ArrayList<>(containers.size());
        for (Map.Entry<String, TrackedContainer> entry : containers.entrySet()) {
            copy.add(entry.getValue().deepCopy());
        }
        return copy;
    }

    public List<String> snapshotRegularKeys() {
        return new ArrayList<>(containers.keySet());
    }

    public synchronized void clearDimensionOnly() {
        containers.clear();
        version.incrementAndGet();
    }

    public synchronized void clearAll() {
        containers.clear();
        enderChest = null;
        version.incrementAndGet();
    }
}

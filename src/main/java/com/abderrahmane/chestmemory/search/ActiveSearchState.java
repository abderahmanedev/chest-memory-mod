package com.abderrahmane.chestmemory.search;

import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.TrackedContainer;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the active 3D search tracking targets, precomputed AABBs, expiration,
 * and auto-clear state with zero per-frame allocations.
 */
public final class ActiveSearchState {
    public static final class HighlightTarget {
        public final String containerKey;
        public final BlockPos primaryPos;
        public final BlockPos secondPos;
        public final AABB renderAabb;
        public final Vec3 center;
        public final int itemCount;
        public final boolean isEnderChest;

        HighlightTarget(
                String containerKey,
                BlockPos primaryPos,
                BlockPos secondPos,
                AABB renderAabb,
                int itemCount,
                boolean isEnderChest
        ) {
            this.containerKey = containerKey;
            this.primaryPos = primaryPos;
            this.secondPos = secondPos;
            this.renderAabb = renderAabb;
            this.center = renderAabb.getCenter();
            this.itemCount = itemCount;
            this.isEnderChest = isEnderChest;
        }
    }

    private boolean active;
    private String itemLabel = "";
    private ItemStack iconStack = ItemStack.EMPTY;
    private String dimensionId = "";
    private long activatedEpochMs;
    private long databaseVersionSnapshot;
    private int totalItemCount;
    private final List<HighlightTarget> targets = new ArrayList<>();

    public boolean isActive() {
        return active && !targets.isEmpty();
    }

    public String itemLabel() {
        return itemLabel;
    }

    public ItemStack iconStack() {
        return iconStack;
    }

    public String dimensionId() {
        return dimensionId;
    }

    public int totalItemCount() {
        return totalItemCount;
    }

    public int targetCount() {
        return targets.size();
    }

    public List<HighlightTarget> targets() {
        return targets;
    }

    public void activateFromItemResult(
            SearchQueryEngine.ItemSearchResult result,
            String currentDimId,
            long dbVersion
    ) {
        if (result == null || result.containers.isEmpty()) {
            clear();
            return;
        }
        targets.clear();
        int sum = 0;
        for (SearchQueryEngine.ContainerMatch match : result.containers) {
            TrackedContainer container = match.container;
            if (container.isEnderChest && !isRenderableEnderChestInDim(container, currentDimId)) {
                sum += match.itemCount;
                continue;
            }
            targets.add(new HighlightTarget(
                    container.canonicalKey(),
                    container.primaryPos(),
                    container.secondPosOrNull(),
                    container.createMergedAABB(),
                    match.itemCount,
                    container.isEnderChest
            ));
            sum += match.itemCount;
        }
        if (targets.isEmpty()) {
            clear();
            return;
        }
        this.itemLabel = result.displayName;
        this.iconStack = result.iconStack != null ? result.iconStack.copy() : ItemStack.EMPTY;
        this.dimensionId = currentDimId != null ? currentDimId : "";
        this.activatedEpochMs = System.currentTimeMillis();
        this.databaseVersionSnapshot = dbVersion;
        this.totalItemCount = sum;
        this.active = true;
    }

    public void activateSingleContainer(
            TrackedContainer container,
            String label,
            ItemStack icon,
            int count,
            String currentDimId,
            long dbVersion
    ) {
        if (container == null) {
            clear();
            return;
        }
        if (container.isEnderChest && !isRenderableEnderChestInDim(container, currentDimId)) {
            clear();
            return;
        }
        targets.clear();
        targets.add(new HighlightTarget(
                container.canonicalKey(),
                container.primaryPos(),
                container.secondPosOrNull(),
                container.createMergedAABB(),
                Math.max(1, count),
                container.isEnderChest
        ));
        this.itemLabel = (label != null && !label.isBlank()) ? label : container.resolveDisplayTitle();
        this.iconStack = icon != null ? icon.copy() : container.createContainerIconStack();
        this.dimensionId = currentDimId != null ? currentDimId : "";
        this.activatedEpochMs = System.currentTimeMillis();
        this.databaseVersionSnapshot = dbVersion;
        this.totalItemCount = Math.max(0, count);
        this.active = true;
    }

    public void dismissOpenedContainer(String containerKey, BlockPos primaryPos, BlockPos secondPos) {
        if (!active || targets.isEmpty()) {
            return;
        }
        boolean removed = targets.removeIf(t ->
                (containerKey != null && containerKey.equals(t.containerKey))
                        || (primaryPos != null && (primaryPos.equals(t.primaryPos) || primaryPos.equals(t.secondPos)))
                        || (secondPos != null && (secondPos.equals(t.primaryPos) || secondPos.equals(t.secondPos)))
        );
        if (removed) {
            recomputeTotalOrClear();
        }
    }

    public void tick(Minecraft mc, ChestMemoryConfig config, ChestMemoryDatabase db) {
        if (!active) {
            return;
        }
        if (mc == null || mc.level == null) {
            clear();
            return;
        }
        String currentDim = WorldKeyResolver.resolveDimensionId(mc.level);
        if (!currentDim.equals(dimensionId)) {
            clear();
            return;
        }
        if (config.highlightDurationSeconds > 0) {
            long elapsedMs = System.currentTimeMillis() - activatedEpochMs;
            if (elapsedMs >= config.highlightDurationSeconds * 1000L) {
                clear();
                return;
            }
        }
        if (db != null && db.getVersion() != databaseVersionSnapshot) {
            databaseVersionSnapshot = db.getVersion();
            boolean changed = targets.removeIf(t -> {
                TrackedContainer c = db.getByKey(t.containerKey);
                if (c == null) {
                    return true;
                }
                if (t.isEnderChest && mc.level.isLoaded(t.primaryPos)) {
                    return !(mc.level.getBlockState(t.primaryPos).getBlock() instanceof EnderChestBlock);
                }
                return false;
            });
            if (changed) {
                recomputeTotalOrClear();
            }
        }
    }

    public void clear() {
        active = false;
        itemLabel = "";
        iconStack = ItemStack.EMPTY;
        dimensionId = "";
        activatedEpochMs = 0L;
        databaseVersionSnapshot = 0L;
        totalItemCount = 0;
        targets.clear();
    }

    private void recomputeTotalOrClear() {
        if (targets.isEmpty()) {
            clear();
            return;
        }
        int sum = 0;
        for (HighlightTarget t : targets) {
            sum += Math.max(0, t.itemCount);
        }
        totalItemCount = sum;
    }

    private static boolean isRenderableEnderChestInDim(TrackedContainer container, String currentDimId) {
        if (currentDimId == null || !currentDimId.equals(container.lastKnownDimension)) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null && mc.level.isLoaded(container.primaryPos())) {
            return mc.level.getBlockState(container.primaryPos()).getBlock() instanceof EnderChestBlock;
        }
        return true;
    }
}

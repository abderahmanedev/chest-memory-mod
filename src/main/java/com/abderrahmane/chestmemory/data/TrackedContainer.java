package com.abderrahmane.chestmemory.data;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Snapshot of a single container, double chest, or global Ender Chest remembered by ChestMemory.
 */
public final class TrackedContainer {
    public static final String ENDER_CHEST_KEY = "ender_chest";

    public int x;
    public int y;
    public int z;
    public boolean hasSecondPos;
    public int secondX;
    public int secondY;
    public int secondZ;
    public boolean isEnderChest;
    public String lastKnownDimension = "";
    public String containerBlockId = "minecraft:chest";
    public String customTitle = "";
    public long lastUpdatedEpochMs;
    public List<StoredItemEntry> items = new ArrayList<>();

    public TrackedContainer() {
    }

    public TrackedContainer(
            int x,
            int y,
            int z,
            boolean hasSecondPos,
            int secondX,
            int secondY,
            int secondZ,
            boolean isEnderChest,
            String lastKnownDimension,
            String containerBlockId,
            String customTitle,
            long lastUpdatedEpochMs,
            List<StoredItemEntry> items
    ) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.hasSecondPos = hasSecondPos;
        this.secondX = secondX;
        this.secondY = secondY;
        this.secondZ = secondZ;
        this.isEnderChest = isEnderChest;
        this.lastKnownDimension = lastKnownDimension != null ? lastKnownDimension : "";
        this.containerBlockId = containerBlockId != null ? containerBlockId : "minecraft:chest";
        this.customTitle = customTitle != null ? customTitle : "";
        this.lastUpdatedEpochMs = lastUpdatedEpochMs;
        this.items = items != null ? new ArrayList<>(items) : new ArrayList<>();
    }

    public static String canonicalKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    public static String canonicalKey(BlockPos pos) {
        return canonicalKey(pos.getX(), pos.getY(), pos.getZ());
    }

    public static int compareBlockPos(BlockPos a, BlockPos b) {
        int cmp = Integer.compare(a.getX(), b.getX());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(a.getY(), b.getY());
        if (cmp != 0) {
            return cmp;
        }
        return Integer.compare(a.getZ(), b.getZ());
    }

    public String canonicalKey() {
        return isEnderChest ? ENDER_CHEST_KEY : canonicalKey(x, y, z);
    }

    public BlockPos primaryPos() {
        return new BlockPos(x, y, z);
    }

    public BlockPos secondPosOrNull() {
        return hasSecondPos ? new BlockPos(secondX, secondY, secondZ) : null;
    }

    public boolean matchesPos(BlockPos pos) {
        if (pos == null) {
            return false;
        }
        if (pos.getX() == x && pos.getY() == y && pos.getZ() == z) {
            return true;
        }
        return hasSecondPos && pos.getX() == secondX && pos.getY() == secondY && pos.getZ() == secondZ;
    }

    public boolean overlaps(BlockPos a, BlockPos b) {
        return matchesPos(a) || (b != null && matchesPos(b));
    }

    public AABB createMergedAABB() {
        AABB box = new AABB(x, y, z, x + 1.0, y + 1.0, z + 1.0);
        if (hasSecondPos) {
            box = box.minmax(new AABB(secondX, secondY, secondZ, secondX + 1.0, secondY + 1.0, secondZ + 1.0));
        }
        return box.inflate(0.005);
    }

    public ItemStack createContainerIconStack() {
        Identifier id = Identifier.tryParse(containerBlockId);
        if (id != null) {
            Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.CHEST);
            if (block.asItem() != Items.AIR) {
                return new ItemStack(block.asItem());
            }
        }
        return new ItemStack(isEnderChest ? Items.ENDER_CHEST : Items.CHEST);
    }

    public String resolveDisplayTitle() {
        if (customTitle != null && !customTitle.isBlank()) {
            return customTitle;
        }
        Identifier id = Identifier.tryParse(containerBlockId);
        if (id != null) {
            Block block = BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.CHEST);
            return block.getName().getString();
        }
        return Blocks.CHEST.getName().getString();
    }

    public int totalItemCount() {
        int sum = 0;
        if (items != null) {
            for (StoredItemEntry entry : items) {
                sum += Math.max(0, entry.totalCount);
            }
        }
        return sum;
    }

    public void sanitize() {
        if (lastKnownDimension == null) {
            lastKnownDimension = "";
        }
        if (containerBlockId == null || containerBlockId.isBlank()) {
            containerBlockId = isEnderChest ? "minecraft:ender_chest" : "minecraft:chest";
        }
        if (customTitle == null) {
            customTitle = "";
        }
        if (items == null) {
            items = new ArrayList<>();
        } else {
            for (StoredItemEntry entry : items) {
                if (entry != null) {
                    entry.sanitize();
                }
            }
        }
    }

    public TrackedContainer deepCopy() {
        List<StoredItemEntry> copiedItems = new ArrayList<>(items != null ? items.size() : 0);
        if (items != null) {
            for (StoredItemEntry entry : items) {
                if (entry != null) {
                    copiedItems.add(entry.copy());
                }
            }
        }
        return new TrackedContainer(
                x, y, z,
                hasSecondPos, secondX, secondY, secondZ,
                isEnderChest,
                lastKnownDimension,
                containerBlockId,
                customTitle,
                lastUpdatedEpochMs,
                copiedItems
        );
    }
}

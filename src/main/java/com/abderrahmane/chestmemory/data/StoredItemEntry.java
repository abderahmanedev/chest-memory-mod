package com.abderrahmane.chestmemory.data;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated item record inside a remembered container, including optional custom name,
 * enchantments, and Shulker Box origin metadata.
 */
public final class StoredItemEntry {
    public String itemId = "minecraft:air";
    public int totalCount;
    public String customName = "";
    public List<String> enchantments = new ArrayList<>();
    public List<String> enchantmentIds = new ArrayList<>();
    public boolean fromShulker;
    public String shulkerColor = "";

    public StoredItemEntry() {
    }

    public StoredItemEntry(
            String itemId,
            int totalCount,
            String customName,
            List<String> enchantments,
            List<String> enchantmentIds,
            boolean fromShulker,
            String shulkerColor
    ) {
        this.itemId = itemId != null ? itemId : "minecraft:air";
        this.totalCount = Math.max(0, totalCount);
        this.customName = customName != null ? customName : "";
        this.enchantments = enchantments != null ? new ArrayList<>(enchantments) : new ArrayList<>();
        this.enchantmentIds = enchantmentIds != null ? new ArrayList<>(enchantmentIds) : new ArrayList<>();
        this.fromShulker = fromShulker;
        this.shulkerColor = shulkerColor != null ? shulkerColor : "";
    }

    public void sanitize() {
        if (itemId == null || itemId.isBlank()) {
            itemId = "minecraft:air";
        }
        if (totalCount < 0) {
            totalCount = 0;
        }
        if (customName == null) {
            customName = "";
        }
        if (enchantments == null) {
            enchantments = new ArrayList<>();
        }
        if (enchantmentIds == null) {
            enchantmentIds = new ArrayList<>();
        }
        if (shulkerColor == null) {
            shulkerColor = "";
        }
    }

    public StoredItemEntry copy() {
        return new StoredItemEntry(
                itemId,
                totalCount,
                customName,
                enchantments,
                enchantmentIds,
                fromShulker,
                shulkerColor
        );
    }

    public Item resolveItem() {
        Identifier id = Identifier.tryParse(itemId);
        if (id == null) {
            return Items.AIR;
        }
        return BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR);
    }

    public ItemStack createDisplayStack() {
        Item item = resolveItem();
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item);
    }

    public boolean isEnchanted() {
        return (enchantments != null && !enchantments.isEmpty())
                || (enchantmentIds != null && !enchantmentIds.isEmpty());
    }

    public String enchantmentSignature() {
        List<String> keys = (enchantmentIds != null && !enchantmentIds.isEmpty())
                ? enchantmentIds
                : enchantments;
        if (keys == null || keys.isEmpty()) {
            return "";
        }
        List<String> sorted = new ArrayList<>(keys);
        Collections.sort(sorted);
        return String.join(",", sorted);
    }

    public String mergeKey() {
        return itemId
                + "|" + Objects.toString(customName, "")
                + "|" + enchantmentSignature()
                + "|" + (fromShulker ? "1:" + Objects.toString(shulkerColor, "") : "0");
    }

    public String variantSignature() {
        return itemId
                + "|" + Objects.toString(customName, "")
                + "|" + enchantmentSignature()
                + "|" + (fromShulker ? "1" : "0");
    }
}

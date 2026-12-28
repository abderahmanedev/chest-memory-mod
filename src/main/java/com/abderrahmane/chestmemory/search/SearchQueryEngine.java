package com.abderrahmane.chestmemory.search;

import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.StoredItemEntry;
import com.abderrahmane.chestmemory.data.TrackedContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fast, multilingual search engine supporting localized English & Arabic names,
 * registry IDs, custom anvil names, enchantments, and nested Shulker Box contents.
 */
public final class SearchQueryEngine {
    public enum FilterMode {
        ALL_ITEMS("chestmemory.filter.all"),
        NEAREST_FIRST("chestmemory.filter.nearest"),
        MOST_QUANTITY("chestmemory.filter.most_quantity"),
        ENCHANTED("chestmemory.filter.enchanted"),
        REMEMBERED_CHESTS("chestmemory.filter.chests");

        private final String translationKey;

        FilterMode(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return translationKey;
        }
    }

    public static final class ContainerMatch {
        public final TrackedContainer container;
        public int itemCount;
        public boolean fromShulker;
        public String shulkerColor;
        public double distSq;
        public int distanceMeters;

        ContainerMatch(
                TrackedContainer container,
                int itemCount,
                boolean fromShulker,
                String shulkerColor,
                double distSq,
                int distanceMeters
        ) {
            this.container = container;
            this.itemCount = itemCount;
            this.fromShulker = fromShulker;
            this.shulkerColor = shulkerColor != null ? shulkerColor : "";
            this.distSq = distSq;
            this.distanceMeters = distanceMeters;
        }
    }

    public static final class ItemSearchResult {
        public final String itemId;
        public final String displayName;
        public final ItemStack iconStack;
        public final boolean enchanted;
        public final boolean anyFromShulker;
        public final String shulkerColor;
        public final List<String> enchantSummary;
        public final int totalCount;
        public final double nearestDistSq;
        public final int nearestMeters;
        public final List<ContainerMatch> containers;

        ItemSearchResult(
                String itemId,
                String displayName,
                ItemStack iconStack,
                boolean enchanted,
                boolean anyFromShulker,
                String shulkerColor,
                List<String> enchantSummary,
                int totalCount,
                double nearestDistSq,
                int nearestMeters,
                List<ContainerMatch> containers
        ) {
            this.itemId = itemId;
            this.displayName = displayName;
            this.iconStack = iconStack;
            this.enchanted = enchanted;
            this.anyFromShulker = anyFromShulker;
            this.shulkerColor = shulkerColor;
            this.enchantSummary = enchantSummary;
            this.totalCount = totalCount;
            this.nearestDistSq = nearestDistSq;
            this.nearestMeters = nearestMeters;
            this.containers = containers;
        }
    }

    public static final class ChestListResult {
        public final TrackedContainer container;
        public final int stackCount;
        public final int totalItemCount;
        public final double distSq;
        public final int distanceMeters;

        ChestListResult(
                TrackedContainer container,
                int stackCount,
                int totalItemCount,
                double distSq,
                int distanceMeters
        ) {
            this.container = container;
            this.stackCount = stackCount;
            this.totalItemCount = totalItemCount;
            this.distSq = distSq;
            this.distanceMeters = distanceMeters;
        }
    }

    private static final class MutableItemAccumulator {
        final String itemId;
        final String displayName;
        final ItemStack iconStack;
        final boolean enchanted;
        final List<String> enchantSummary;
        final Map<String, ContainerMatch> perContainer = new LinkedHashMap<>();
        boolean anyFromShulker;
        String shulkerColor = "";
        int totalCount;
        double nearestDistSq = Double.MAX_VALUE;
        int nearestMeters = -1;

        MutableItemAccumulator(
                String itemId,
                String displayName,
                ItemStack iconStack,
                boolean enchanted,
                List<String> enchantSummary
        ) {
            this.itemId = itemId;
            this.displayName = displayName;
            this.iconStack = iconStack;
            this.enchanted = enchanted;
            this.enchantSummary = enchantSummary;
        }

        void add(TrackedContainer container, StoredItemEntry entry, double distSq, int meters) {
            totalCount += entry.totalCount;
            if (entry.fromShulker) {
                anyFromShulker = true;
                if (shulkerColor.isEmpty() && entry.shulkerColor != null) {
                    shulkerColor = entry.shulkerColor;
                }
            }
            if (meters >= 0 && distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearestMeters = meters;
            }
            String key = container.canonicalKey();
            ContainerMatch existing = perContainer.get(key);
            if (existing != null) {
                existing.itemCount += entry.totalCount;
                if (entry.fromShulker) {
                    existing.fromShulker = true;
                    if (existing.shulkerColor.isEmpty() && entry.shulkerColor != null) {
                        existing.shulkerColor = entry.shulkerColor;
                    }
                }
            } else {
                perContainer.put(key, new ContainerMatch(
                        container,
                        entry.totalCount,
                        entry.fromShulker,
                        entry.shulkerColor,
                        distSq,
                        meters
                ));
            }
        }

        ItemSearchResult build() {
            List<ContainerMatch> sorted = new ArrayList<>(perContainer.values());
            sorted.sort(Comparator
                    .comparingDouble((ContainerMatch m) -> m.distanceMeters >= 0 ? m.distSq : Double.MAX_VALUE)
                    .thenComparingInt((ContainerMatch m) -> -m.itemCount));
            return new ItemSearchResult(
                    itemId,
                    displayName,
                    iconStack,
                    enchanted,
                    anyFromShulker,
                    shulkerColor,
                    enchantSummary,
                    totalCount,
                    nearestDistSq,
                    nearestMeters,
                    sorted
            );
        }
    }

    private SearchQueryEngine() {
    }

    public static List<ItemSearchResult> queryItems(
            ChestMemoryDatabase database,
            ChestMemoryConfig config,
            String rawQuery,
            FilterMode mode,
            BlockPos playerPos,
            String currentDimId
    ) {
        if (database == null) {
            return List.of();
        }
        String queryNorm = normalizeSearchText(rawQuery);
        boolean enchantedOnly = mode == FilterMode.ENCHANTED;
        List<TrackedContainer> snapshot = database.snapshotContainers(config.rememberEnderChest);
        Registry<Enchantment> enchantmentRegistry = resolveEnchantmentRegistry();
        Map<String, MutableItemAccumulator> grouped = new LinkedHashMap<>();

        for (TrackedContainer container : snapshot) {
            if (container.items == null || container.items.isEmpty()) {
                continue;
            }
            double distSq = computeDistSq(container, playerPos, currentDimId);
            int meters = distSq < Double.MAX_VALUE ? (int) Math.round(Math.sqrt(distSq)) : -1;

            for (StoredItemEntry entry : container.items) {
                if (entry == null || entry.totalCount <= 0) {
                    continue;
                }
                if (entry.fromShulker && !config.indexShulkerContents) {
                    continue;
                }
                if (enchantedOnly && !entry.isEnchanted()) {
                    continue;
                }
                if (!queryNorm.isEmpty() && !matchesEntry(entry, queryNorm, enchantmentRegistry)) {
                    continue;
                }

                String groupKey = entry.variantSignature();
                MutableItemAccumulator acc = grouped.get(groupKey);
                if (acc == null) {
                    Item item = entry.resolveItem();
                    ItemStack iconStack = item != Items.AIR ? new ItemStack(item) : ItemStack.EMPTY;
                    if (!iconStack.isEmpty() && entry.isEnchanted()) {
                        iconStack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                    }
                    String baseName = item != Items.AIR ? item.getName(iconStack).getString() : entry.itemId;
                    String displayName = (entry.customName != null && !entry.customName.isBlank())
                            ? entry.customName
                            : baseName;
                    List<String> enchantLabels = resolveEnchantmentLabels(entry, enchantmentRegistry);
                    acc = new MutableItemAccumulator(
                            entry.itemId,
                            displayName,
                            iconStack,
                            entry.isEnchanted(),
                            enchantLabels
                    );
                    grouped.put(groupKey, acc);
                }
                acc.add(container, entry, distSq, meters);
            }
        }

        List<ItemSearchResult> results = new ArrayList<>(grouped.size());
        for (MutableItemAccumulator acc : grouped.values()) {
            results.add(acc.build());
        }

        Comparator<ItemSearchResult> comparator = switch (mode) {
            case NEAREST_FIRST -> Comparator
                    .comparingDouble((ItemSearchResult r) -> r.nearestMeters >= 0 ? r.nearestDistSq : Double.MAX_VALUE)
                    .thenComparingInt((ItemSearchResult r) -> -r.totalCount)
                    .thenComparing(r -> r.displayName, String.CASE_INSENSITIVE_ORDER);
            case MOST_QUANTITY -> Comparator
                    .comparingInt((ItemSearchResult r) -> -r.totalCount)
                    .thenComparingDouble(r -> r.nearestMeters >= 0 ? r.nearestDistSq : Double.MAX_VALUE)
                    .thenComparing(r -> r.displayName, String.CASE_INSENSITIVE_ORDER);
            case ALL_ITEMS, ENCHANTED, REMEMBERED_CHESTS -> Comparator
                    .comparingInt((ItemSearchResult r) -> -r.totalCount)
                    .thenComparingDouble(r -> r.nearestMeters >= 0 ? r.nearestDistSq : Double.MAX_VALUE)
                    .thenComparing(r -> r.displayName, String.CASE_INSENSITIVE_ORDER);
        };
        results.sort(comparator);
        return results;
    }

    public static ItemSearchResult queryForExactItem(
            ChestMemoryDatabase database,
            ChestMemoryConfig config,
            Item targetItem,
            BlockPos playerPos,
            String currentDimId
    ) {
        if (database == null || targetItem == null || targetItem == Items.AIR) {
            return null;
        }
        String targetId = BuiltInRegistries.ITEM.getKey(targetItem).toString();
        ItemStack sample = new ItemStack(targetItem);
        String localizedName = targetItem.getName(sample).getString();
        MutableItemAccumulator acc = new MutableItemAccumulator(
                targetId,
                localizedName,
                sample,
                false,
                List.of()
        );

        List<TrackedContainer> snapshot = database.snapshotContainers(config.rememberEnderChest);
        for (TrackedContainer container : snapshot) {
            if (container.items == null || container.items.isEmpty()) {
                continue;
            }
            double distSq = computeDistSq(container, playerPos, currentDimId);
            int meters = distSq < Double.MAX_VALUE ? (int) Math.round(Math.sqrt(distSq)) : -1;

            for (StoredItemEntry entry : container.items) {
                if (entry == null || entry.totalCount <= 0) {
                    continue;
                }
                if (entry.fromShulker && !config.indexShulkerContents) {
                    continue;
                }
                if (targetId.equals(entry.itemId)) {
                    acc.add(container, entry, distSq, meters);
                }
            }
        }

        if (acc.totalCount <= 0 || acc.perContainer.isEmpty()) {
            return null;
        }
        return acc.build();
    }

    public static List<ChestListResult> queryChests(
            ChestMemoryDatabase database,
            ChestMemoryConfig config,
            String rawQuery,
            BlockPos playerPos,
            String currentDimId
    ) {
        if (database == null) {
            return List.of();
        }
        String queryNorm = normalizeSearchText(rawQuery);
        List<TrackedContainer> snapshot = database.snapshotContainers(config.rememberEnderChest);
        Registry<Enchantment> enchantmentRegistry = resolveEnchantmentRegistry();
        List<ChestListResult> results = new ArrayList<>(snapshot.size());

        for (TrackedContainer container : snapshot) {
            double distSq = computeDistSq(container, playerPos, currentDimId);
            int meters = distSq < Double.MAX_VALUE ? (int) Math.round(Math.sqrt(distSq)) : -1;
            int totalItems = container.totalItemCount();
            int stackCount = container.items != null ? container.items.size() : 0;

            if (!queryNorm.isEmpty() && !matchesContainer(container, queryNorm, enchantmentRegistry)) {
                continue;
            }
            results.add(new ChestListResult(container, stackCount, totalItems, distSq, meters));
        }

        results.sort(Comparator
                .comparingDouble((ChestListResult r) -> r.distanceMeters >= 0 ? r.distSq : Double.MAX_VALUE)
                .thenComparingInt(r -> -r.totalItemCount));
        return results;
    }

    public static double computeDistSq(TrackedContainer container, BlockPos playerPos, String currentDimId) {
        if (container == null || playerPos == null) {
            return Double.MAX_VALUE;
        }
        if (container.isEnderChest) {
            if (currentDimId == null || !currentDimId.equals(container.lastKnownDimension)
                    || (container.x == 0 && container.y == 0 && container.z == 0)) {
                return Double.MAX_VALUE;
            }
        }
        double cx = container.hasSecondPos ? (container.x + container.secondX + 1.0) * 0.5 : container.x + 0.5;
        double cy = container.y + 0.5;
        double cz = container.hasSecondPos ? (container.z + container.secondZ + 1.0) * 0.5 : container.z + 0.5;
        double dx = cx - (playerPos.getX() + 0.5);
        double dy = cy - (playerPos.getY() + 0.5);
        double dz = cz - (playerPos.getZ() + 0.5);
        return dx * dx + dy * dy + dz * dz;
    }

    private static boolean matchesContainer(
            TrackedContainer container,
            String queryNorm,
            Registry<Enchantment> enchantmentRegistry
    ) {
        if (normalizeSearchText(container.resolveDisplayTitle()).contains(queryNorm)) {
            return true;
        }
        if (normalizeSearchText(container.containerBlockId).contains(queryNorm)) {
            return true;
        }
        String coords = container.x + " " + container.y + " " + container.z;
        if (coords.contains(queryNorm)) {
            return true;
        }
        if (container.isEnderChest && normalizeSearchText(Component.translatable("chestmemory.ender_chest_name").getString()).contains(queryNorm)) {
            return true;
        }
        if (container.items != null) {
            for (StoredItemEntry entry : container.items) {
                if (entry != null && matchesEntry(entry, queryNorm, enchantmentRegistry)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesEntry(
            StoredItemEntry entry,
            String queryNorm,
            Registry<Enchantment> enchantmentRegistry
    ) {
        Item item = entry.resolveItem();
        if (item != Items.AIR) {
            String localized = item.getName(new ItemStack(item)).getString();
            if (normalizeSearchText(localized).contains(queryNorm)) {
                return true;
            }
        }
        if (entry.itemId != null) {
            String idLower = entry.itemId.toLowerCase(Locale.ROOT);
            if (idLower.contains(queryNorm) || idLower.replace('_', ' ').contains(queryNorm)) {
                return true;
            }
            int colon = idLower.indexOf(':');
            if (colon >= 0) {
                String path = idLower.substring(colon + 1);
                if (path.contains(queryNorm) || path.replace('_', ' ').contains(queryNorm)) {
                    return true;
                }
            }
        }
        if (entry.customName != null && !entry.customName.isEmpty()
                && normalizeSearchText(entry.customName).contains(queryNorm)) {
            return true;
        }
        if (entry.enchantments != null) {
            for (String ench : entry.enchantments) {
                if (ench != null && normalizeSearchText(ench).contains(queryNorm)) {
                    return true;
                }
            }
        }
        if (entry.enchantmentIds != null) {
            for (String enchId : entry.enchantmentIds) {
                if (enchId == null) {
                    continue;
                }
                String lower = enchId.toLowerCase(Locale.ROOT);
                if (lower.contains(queryNorm) || lower.replace('_', ' ').contains(queryNorm)) {
                    return true;
                }
                if (enchantmentRegistry != null) {
                    Identifier id = Identifier.fromNamespaceAndPath("minecraft", lower);
                    var holderOpt = enchantmentRegistry.get(ResourceKey.create(Registries.ENCHANTMENT, id));
                    if (holderOpt.isPresent()) {
                        String liveLocalized = holderOpt.get().value().description().getString();
                        if (normalizeSearchText(liveLocalized).contains(queryNorm)) {
                            return true;
                        }
                    }
                }
            }
        }
        if (entry.fromShulker) {
            if ("shulker".contains(queryNorm)
                    || normalizeSearchText(Component.translatable("chestmemory.badge.shulker").getString()).contains(queryNorm)
                    || (entry.shulkerColor != null && !entry.shulkerColor.isEmpty()
                    && entry.shulkerColor.toLowerCase(Locale.ROOT).contains(queryNorm))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> resolveEnchantmentLabels(
            StoredItemEntry entry,
            Registry<Enchantment> enchantmentRegistry
    ) {
        if (entry.enchantments != null && !entry.enchantments.isEmpty()) {
            return entry.enchantments;
        }
        if (entry.enchantmentIds == null || entry.enchantmentIds.isEmpty() || enchantmentRegistry == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>(entry.enchantmentIds.size());
        for (String idPath : entry.enchantmentIds) {
            Identifier id = Identifier.fromNamespaceAndPath("minecraft", idPath);
            var holderOpt = enchantmentRegistry.get(ResourceKey.create(Registries.ENCHANTMENT, id));
            if (holderOpt.isPresent()) {
                out.add(holderOpt.get().value().description().getString());
            } else {
                out.add(idPath);
            }
        }
        return out;
    }

    private static Registry<Enchantment> resolveEnchantmentRegistry() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.level != null) {
            return mc.level.registryAccess().lookup(Registries.ENCHANTMENT).orElse(null);
        }
        return null;
    }

    public static String normalizeSearchText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String trimmed = text.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            // Strip Arabic tatweel & diacritical harakat so Arabic search works naturally with or without tashkeel
            if (c == '\u0640' || (c >= '\u064B' && c <= '\u065F') || c == '\u0670') {
                continue;
            }
            if (c == '\u0623' || c == '\u0625' || c == '\u0622') {
                c = '\u0627';
            } else if (c == '\u0649') {
                c = '\u064A';
            }
            sb.append(c);
        }
        return sb.toString();
    }
}

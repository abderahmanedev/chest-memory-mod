package com.abderrahmane.chestmemory.capture;

import com.abderrahmane.chestmemory.ChestMemoryClient;
import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.ChestMemoryStorage;
import com.abderrahmane.chestmemory.data.StoredItemEntry;
import com.abderrahmane.chestmemory.data.TrackedContainer;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import com.abderrahmane.chestmemory.search.ActiveSearchState;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.Nameable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractMountInventoryMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.HorseInventoryMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.NonInteractiveResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DecoratedPotBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Passive, strictly client-side container capture, Paper-safe inventory snapshotting,
 * hovered-slot inspection, and low-overhead broken-container pruning.
 */
public final class ContainerCaptureTracker {
    private static final long PENDING_TIMEOUT_MS = 4000L;
    private static final int SNAPSHOT_INTERVAL_TICKS = 5;
    private static final int PRUNE_INTERVAL_TICKS = 5;
    private static final int PRUNE_CHECKS_PER_BATCH = 2; // 8 checks per second at 20 TPS

    private static final Set<String> VANILLA_CONTAINER_TITLES = Set.of(
            Component.translatable("container.chest").getString(),
            Component.translatable("container.chestDouble").getString(),
            Component.translatable("container.barrel").getString(),
            Component.translatable("container.shulkerBox").getString(),
            Component.translatable("container.hopper").getString(),
            Component.translatable("container.dispenser").getString(),
            Component.translatable("container.dropper").getString(),
            Component.translatable("container.furnace").getString(),
            Component.translatable("container.blast_furnace").getString(),
            Component.translatable("container.smoker").getString(),
            Component.translatable("container.brewing").getString(),
            Component.translatable("container.crafter").getString(),
            Component.translatable("container.enderchest").getString()
    );

    private static final Field HOVERED_SLOT_FIELD;
    private static final Field LEFT_POS_FIELD;
    private static final Field TOP_POS_FIELD;

    static {
        HOVERED_SLOT_FIELD = resolveField("hoveredSlot");
        LEFT_POS_FIELD = resolveField("leftPos");
        TOP_POS_FIELD = resolveField("topPos");
    }

    private static Field resolveField(String name) {
        try {
            Field f = AbstractContainerScreen.class.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) {
            ChestMemoryClient.LOGGER.warn("Could not reflect AbstractContainerScreen.{}: {}", name, e.getMessage());
            return null;
        }
    }

    private static final class PendingInteraction {
        final BlockPos primaryPos;
        final BlockPos secondPos;
        final boolean isEnderChest;
        final String dimensionId;
        final String blockId;
        final String customTitle;
        final long timestampMs;

        PendingInteraction(
                BlockPos primaryPos,
                BlockPos secondPos,
                boolean isEnderChest,
                String dimensionId,
                String blockId,
                String customTitle,
                long timestampMs
        ) {
            this.primaryPos = primaryPos;
            this.secondPos = secondPos;
            this.isEnderChest = isEnderChest;
            this.dimensionId = dimensionId;
            this.blockId = blockId;
            this.customTitle = customTitle;
            this.timestampMs = timestampMs;
        }
    }

    private static final class ActiveOpenContainer {
        final AbstractContainerScreen<?> screen;
        final PendingInteraction source;
        String resolvedCustomTitle;

        ActiveOpenContainer(AbstractContainerScreen<?> screen, PendingInteraction source, String resolvedCustomTitle) {
            this.screen = screen;
            this.source = source;
            this.resolvedCustomTitle = resolvedCustomTitle;
        }
    }

    private final ChestMemoryConfig config;
    private final ChestMemoryDatabase database;
    private final ChestMemoryStorage storage;
    private final ActiveSearchState activeSearchState;

    private final BlockPos.MutableBlockPos prunePos = new BlockPos.MutableBlockPos();
    private List<String> pruneKeys = new ArrayList<>();
    private long pruneKeysDbVersion = -1L;
    private int pruneCursor;
    private int tickCounter;

    private PendingInteraction pendingInteraction;
    private ActiveOpenContainer activeOpenContainer;

    public ContainerCaptureTracker(
            ChestMemoryConfig config,
            ChestMemoryDatabase database,
            ChestMemoryStorage storage,
            ActiveSearchState activeSearchState
    ) {
        this.config = config;
        this.database = database;
        this.storage = storage;
        this.activeSearchState = activeSearchState;
    }

    public static boolean isSupportedContainerBlock(Block block) {
        return block instanceof ChestBlock
                || block instanceof BarrelBlock
                || block instanceof ShulkerBoxBlock
                || block instanceof HopperBlock
                || block instanceof DispenserBlock
                || block instanceof AbstractFurnaceBlock
                || block instanceof BrewingStandBlock
                || block instanceof CrafterBlock
                || block instanceof DecoratedPotBlock
                || block instanceof EnderChestBlock;
    }

    public static boolean isSupportedPhysicalContainerBlock(Block block) {
        return isSupportedContainerBlock(block) && !(block instanceof EnderChestBlock);
    }

    public static boolean isIgnoredScreenOrMenu(AbstractContainerScreen<?> screen) {
        if (screen instanceof CreativeModeInventoryScreen) {
            return true;
        }
        AbstractContainerMenu menu = screen.getMenu();
        return menu instanceof InventoryMenu
                || menu instanceof CraftingMenu
                || menu instanceof AnvilMenu
                || menu instanceof EnchantmentMenu
                || menu instanceof GrindstoneMenu
                || menu instanceof LoomMenu
                || menu instanceof MerchantMenu
                || menu instanceof StonecutterMenu
                || menu instanceof CartographyTableMenu
                || menu instanceof SmithingMenu
                || menu instanceof BeaconMenu
                || menu instanceof LecternMenu
                || menu instanceof HorseInventoryMenu
                || menu instanceof AbstractMountInventoryMenu;
    }

    public InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hitResult) {
        if (level == null || !level.isClientSide() || hitResult == null) {
            return InteractionResult.PASS;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || player != mc.player || !(level instanceof ClientLevel clientLevel)) {
            return InteractionResult.PASS;
        }

        BlockPos clickedPos = hitResult.getBlockPos();
        BlockState state = clientLevel.getBlockState(clickedPos);
        Block block = state.getBlock();
        if (!isSupportedContainerBlock(block)) {
            return InteractionResult.PASS;
        }

        if (block instanceof EnderChestBlock) {
            if (!config.rememberEnderChest) {
                pendingInteraction = null;
                return InteractionResult.PASS;
            }
            pendingInteraction = new PendingInteraction(
                    clickedPos.immutable(),
                    null,
                    true,
                    WorldKeyResolver.resolveDimensionId(clientLevel),
                    "minecraft:ender_chest",
                    "",
                    System.currentTimeMillis()
            );
            return InteractionResult.PASS;
        }

        BlockPos primary = clickedPos.immutable();
        BlockPos secondary = null;
        if (block instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)) {
            ChestType chestType = state.getValue(ChestBlock.TYPE);
            if (chestType != ChestType.SINGLE) {
                Direction connectedDir = ChestBlock.getConnectedDirection(state);
                BlockPos otherPos = clickedPos.relative(connectedDir).immutable();
                BlockState otherState = clientLevel.getBlockState(otherPos);
                if (otherState.getBlock() == block) {
                    if (TrackedContainer.compareBlockPos(otherPos, primary) < 0) {
                        secondary = primary;
                        primary = otherPos;
                    } else {
                        secondary = otherPos;
                    }
                }
            }
        }

        String customTitle = readCustomNameFromBlockEntity(clientLevel, clickedPos, primary);
        String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
        pendingInteraction = new PendingInteraction(
                primary,
                secondary,
                false,
                WorldKeyResolver.resolveDimensionId(clientLevel),
                blockId,
                customTitle,
                System.currentTimeMillis()
        );

        return InteractionResult.PASS;
    }

    public void onScreenAfterInit(Minecraft mc, Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
            return;
        }
        if (isIgnoredScreenOrMenu(containerScreen)) {
            return;
        }
        if (activeOpenContainer != null && activeOpenContainer.screen == containerScreen) {
            return;
        }

        PendingInteraction pending = pendingInteraction;
        if (pending == null || mc == null || mc.level == null) {
            return;
        }
        long ageMs = System.currentTimeMillis() - pending.timestampMs;
        String currentDim = WorldKeyResolver.resolveDimensionId(mc.level);
        if (ageMs > PENDING_TIMEOUT_MS || !currentDim.equals(pending.dimensionId)) {
            pendingInteraction = null;
            return;
        }

        pendingInteraction = null;
        String customTitle = resolveCustomTitle(containerScreen, pending);
        activeOpenContainer = new ActiveOpenContainer(containerScreen, pending, customTitle);

        if (config.autoClearOnOpen && activeSearchState.isActive()) {
            String key = pending.isEnderChest
                    ? TrackedContainer.ENDER_CHEST_KEY
                    : TrackedContainer.canonicalKey(pending.primaryPos);
            activeSearchState.dismissOpenedContainer(key, pending.primaryPos, pending.secondPos);
        }
    }

    public void onScreenRemove(Minecraft mc, Screen screen) {
        if (activeOpenContainer != null && activeOpenContainer.screen == screen) {
            snapshotOpenContainer(mc, activeOpenContainer);
            activeOpenContainer = null;
        }
    }

    public void tick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        tickCounter++;

        if (activeOpenContainer != null) {
            if (mc.gui.screen() != activeOpenContainer.screen) {
                snapshotOpenContainer(mc, activeOpenContainer);
                activeOpenContainer = null;
            } else if (tickCounter % SNAPSHOT_INTERVAL_TICKS == 0) {
                snapshotOpenContainer(mc, activeOpenContainer);
            }
        }

        if (config.pruneBrokenContainers && (tickCounter % PRUNE_INTERVAL_TICKS == 0)) {
            pruneStaleContainers(mc.level);
        }
    }

    public void clearSessionState() {
        pendingInteraction = null;
        activeOpenContainer = null;
        pruneKeys.clear();
        pruneKeysDbVersion = -1L;
        pruneCursor = 0;
    }

    public static ItemStack extractHoveredItem(AbstractContainerScreen<?> screen, Minecraft mc) {
        if (screen == null || mc == null) {
            return ItemStack.EMPTY;
        }
        Slot hovered = null;
        if (HOVERED_SLOT_FIELD != null) {
            try {
                hovered = (Slot) HOVERED_SLOT_FIELD.get(screen);
            } catch (IllegalAccessException ignored) {
            }
        }
        if (hovered == null && LEFT_POS_FIELD != null && TOP_POS_FIELD != null && mc.mouseHandler != null && mc.getWindow() != null) {
            try {
                int leftPos = LEFT_POS_FIELD.getInt(screen);
                int topPos = TOP_POS_FIELD.getInt(screen);
                double mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
                double mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
                for (Slot slot : screen.getMenu().slots) {
                    if (!slot.isActive()) {
                        continue;
                    }
                    int sx = leftPos + slot.x;
                    int sy = topPos + slot.y;
                    if (mouseX >= sx - 1 && mouseX < sx + 17 && mouseY >= sy - 1 && mouseY < sy + 17) {
                        hovered = slot;
                        break;
                    }
                }
            } catch (IllegalAccessException ignored) {
            }
        }
        if (hovered != null && hovered.hasItem()) {
            ItemStack stack = hovered.getItem();
            if (!stack.isEmpty()) {
                return stack.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    private void snapshotOpenContainer(Minecraft mc, ActiveOpenContainer open) {
        if (mc == null || mc.player == null || mc.level == null) {
            return;
        }
        PendingInteraction src = open.source;
        if (src.isEnderChest && !config.rememberEnderChest) {
            return;
        }
        String currentDim = WorldKeyResolver.resolveDimensionId(mc.level);
        if (!src.isEnderChest && !currentDim.equals(src.dimensionId)) {
            return;
        }

        List<StoredItemEntry> extracted = extractMenuItems(open.screen.getMenu(), mc.player);
        TrackedContainer record = new TrackedContainer(
                src.primaryPos.getX(),
                src.primaryPos.getY(),
                src.primaryPos.getZ(),
                src.secondPos != null,
                src.secondPos != null ? src.secondPos.getX() : 0,
                src.secondPos != null ? src.secondPos.getY() : 0,
                src.secondPos != null ? src.secondPos.getZ() : 0,
                src.isEnderChest,
                currentDim,
                src.blockId,
                open.resolvedCustomTitle,
                System.currentTimeMillis(),
                extracted
        );
        database.putContainer(record);
        storage.markContainerUpdated(record);
    }

    private List<StoredItemEntry> extractMenuItems(AbstractContainerMenu menu, Player player) {
        Map<String, StoredItemEntry> merged = new LinkedHashMap<>();
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) {
                continue;
            }
            if (slot instanceof NonInteractiveResultSlot || slot.isFake() || !slot.hasItem()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            mergeStack(merged, stack, false, "");

            if (config.indexShulkerContents && stack.has(DataComponents.CONTAINER)) {
                ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
                if (contents != null) {
                    String shulkerColor = resolveShulkerColor(stack);
                    for (ItemStackTemplate template : contents.nonEmptyItems()) {
                        ItemStack nested = template.create();
                        if (!nested.isEmpty()) {
                            mergeStack(merged, nested, true, shulkerColor);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    private static void mergeStack(
            Map<String, StoredItemEntry> merged,
            ItemStack stack,
            boolean fromShulker,
            String shulkerColor
    ) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Component customComp = stack.get(DataComponents.CUSTOM_NAME);
        String customName = customComp != null ? customComp.getString() : "";

        List<String> enchantNames = new ArrayList<>();
        List<String> enchantIds = new ArrayList<>();
        collectEnchantments(stack.get(DataComponents.ENCHANTMENTS), enchantNames, enchantIds);
        collectEnchantments(stack.get(DataComponents.STORED_ENCHANTMENTS), enchantNames, enchantIds);

        StoredItemEntry candidate = new StoredItemEntry(
                itemId,
                stack.getCount(),
                customName,
                enchantNames,
                enchantIds,
                fromShulker,
                shulkerColor
        );
        String key = candidate.mergeKey();
        StoredItemEntry existing = merged.get(key);
        if (existing != null) {
            existing.totalCount += candidate.totalCount;
        } else {
            merged.put(key, candidate);
        }
    }

    private static void collectEnchantments(
            ItemEnchantments enchantments,
            List<String> outNames,
            List<String> outIds
    ) {
        if (enchantments == null || enchantments.isEmpty()) {
            return;
        }
        for (Object2IntMap.Entry<Holder<Enchantment>> entry : enchantments.entrySet()) {
            Holder<Enchantment> holder = entry.getKey();
            int level = entry.getIntValue();
            String display = Enchantment.getFullname(holder, level).getString();
            if (display != null && !display.isBlank()) {
                outNames.add(display);
            }
            holder.unwrapKey().ifPresent(rk -> outIds.add(rk.identifier().getPath()));
        }
    }

    private static String resolveShulkerColor(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock shulker) {
            DyeColor color = shulker.getColor();
            return color != null ? color.getName() : "undyed";
        }
        return "";
    }

    private static String readCustomNameFromBlockEntity(ClientLevel level, BlockPos clickedPos, BlockPos primaryPos) {
        BlockEntity be = level.getBlockEntity(clickedPos);
        if (be instanceof Nameable nameable && nameable.hasCustomName() && nameable.getCustomName() != null) {
            return nameable.getCustomName().getString();
        }
        if (!primaryPos.equals(clickedPos)) {
            BlockEntity primaryBe = level.getBlockEntity(primaryPos);
            if (primaryBe instanceof Nameable nameable && nameable.hasCustomName() && nameable.getCustomName() != null) {
                return nameable.getCustomName().getString();
            }
        }
        return "";
    }

    private static String resolveCustomTitle(AbstractContainerScreen<?> screen, PendingInteraction pending) {
        if (pending.customTitle != null && !pending.customTitle.isBlank()) {
            return pending.customTitle;
        }
        String screenTitle = screen.getTitle() != null ? screen.getTitle().getString().trim() : "";
        if (screenTitle.isEmpty() || VANILLA_CONTAINER_TITLES.contains(screenTitle)) {
            return "";
        }
        var blockId = net.minecraft.resources.Identifier.tryParse(pending.blockId);
        if (blockId != null) {
            Block block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null);
            if (block != null && screenTitle.equals(block.getName().getString())) {
                return "";
            }
        }
        return screenTitle;
    }

    private void pruneStaleContainers(ClientLevel level) {
        long dbVer = database.getVersion();
        if (dbVer != pruneKeysDbVersion) {
            pruneKeys = database.snapshotRegularKeys();
            pruneKeysDbVersion = dbVer;
            if (pruneCursor >= pruneKeys.size()) {
                pruneCursor = 0;
            }
        }
        if (pruneKeys.isEmpty()) {
            return;
        }

        int checks = Math.min(PRUNE_CHECKS_PER_BATCH, pruneKeys.size());
        for (int i = 0; i < checks; i++) {
            if (pruneCursor >= pruneKeys.size()) {
                pruneCursor = 0;
            }
            String key = pruneKeys.get(pruneCursor++);
            TrackedContainer container = database.getByKey(key);
            if (container == null || container.isEnderChest) {
                continue;
            }

            prunePos.set(container.x, container.y, container.z);
            if (!level.isLoaded(prunePos)) {
                continue;
            }
            BlockState primaryState = level.getBlockState(prunePos);
            boolean broken = !isSupportedPhysicalContainerBlock(primaryState.getBlock());

            if (!broken && container.hasSecondPos) {
                prunePos.set(container.secondX, container.secondY, container.secondZ);
                if (level.isLoaded(prunePos)) {
                    BlockState secondState = level.getBlockState(prunePos);
                    if (!(secondState.getBlock() instanceof ChestBlock)) {
                        broken = true;
                    }
                }
            }

            if (broken) {
                if (database.removeContainerByKey(key)) {
                    storage.markContainerRemoved(key);
                }
            }
        }
    }
}

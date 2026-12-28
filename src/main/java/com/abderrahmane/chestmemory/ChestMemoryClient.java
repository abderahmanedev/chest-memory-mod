package com.abderrahmane.chestmemory;

import com.abderrahmane.chestmemory.capture.ContainerCaptureTracker;
import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.ChestMemoryDatabase;
import com.abderrahmane.chestmemory.data.ChestMemoryStorage;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import com.abderrahmane.chestmemory.input.ChestMemoryKeybinds;
import com.abderrahmane.chestmemory.render.ChestHighlightWorldRenderer;
import com.abderrahmane.chestmemory.render.ChestMemoryHudOverlay;
import com.abderrahmane.chestmemory.search.ActiveSearchState;
import com.abderrahmane.chestmemory.search.SearchQueryEngine;
import com.abderrahmane.chestmemory.ui.ChestMemorySearchScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Strictly client-side Fabric entrypoint for ChestMemory.
 * Zero server entrypoints, zero Mixins, zero custom packets.
 */
public final class ChestMemoryClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger(ModBrand.MOD_NAME);

    private static ChestMemoryClient instance;

    private ChestMemoryConfig config;
    private ChestMemoryDatabase database;
    private ChestMemoryStorage storage;
    private ActiveSearchState activeSearchState;
    private ContainerCaptureTracker captureTracker;
    private ChestHighlightWorldRenderer worldRenderer;
    private ChestMemoryHudOverlay hudOverlay;

    private boolean sessionActive;

    public static ChestMemoryClient getInstance() {
        return instance;
    }

    public ChestMemoryConfig config() {
        return config;
    }

    public ChestMemoryDatabase database() {
        return database;
    }

    public ActiveSearchState activeSearchState() {
        return activeSearchState;
    }

    @Override
    public void onInitializeClient() {
        instance = this;
        LOGGER.info("Initializing {} by {} ({})",
                ModBrand.MOD_NAME, ModBrand.AUTHOR_NAME, ModBrand.DISCORD_URL);

        config = ChestMemoryConfig.load();
        database = new ChestMemoryDatabase();
        storage = new ChestMemoryStorage();
        activeSearchState = new ActiveSearchState();
        captureTracker = new ContainerCaptureTracker(config, database, storage, activeSearchState);
        worldRenderer = new ChestHighlightWorldRenderer(config, activeSearchState);
        hudOverlay = new ChestMemoryHudOverlay(activeSearchState);

        ChestMemoryKeybinds.register();

        // Container right-click & screen snapshotting + hovered-item quick-search
        UseBlockCallback.EVENT.register(captureTracker::onUseBlock);

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            captureTracker.onScreenAfterInit(client, screen);
            if (screen instanceof AbstractContainerScreen<?> containerScreen) {
                ScreenKeyboardEvents.beforeKeyPress(screen).register((s, keyEvent) ->
                        onContainerScreenKeyPress(client, containerScreen, keyEvent));
            }
            ScreenEvents.remove(screen).register(removed -> captureTracker.onScreenRemove(client, removed));
        });

        // 26.3 OIT-safe 3D highlight & minimal tracking HUD pill
        LevelExtractionEvents.END_EXTRACTION.register(worldRenderer::onEndExtraction);
        LevelRenderEvents.COLLECT_SUBMITS.register(worldRenderer::onCollectSubmits);
        HudElementRegistry.addLast(ModBrand.HUD_ELEMENT_ID, hudOverlay::render);

        // World/Dimension session lifecycle & strict disconnect memory cleanup
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (client != null) {
                client.execute(() -> initSession(client));
            }
        });

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> onDimensionChanged(client, level));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (client != null && client.isRunning()) {
                client.execute(this::cleanupOnDisconnect);
            } else {
                cleanupOnDisconnect();
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());
        ClientTickEvents.END_CLIENT_TICK.register(this::onEndClientTick);
    }

    private void onContainerScreenKeyPress(
            Minecraft mc,
            AbstractContainerScreen<?> screen,
            KeyEvent keyEvent
    ) {
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        if (screen.isInputCaptured() || screen.getFocused() instanceof EditBox) {
            return;
        }
        if (!ChestMemoryKeybinds.openSearch.matches(keyEvent)) {
            return;
        }

        ItemStack hovered = ContainerCaptureTracker.extractHoveredItem(screen, mc);
        if (hovered.isEmpty()) {
            return;
        }

        String dimId = WorldKeyResolver.resolveDimensionId(mc.level);
        SearchQueryEngine.ItemSearchResult result = SearchQueryEngine.queryForExactItem(
                database,
                config,
                hovered.getItem(),
                mc.player.blockPosition(),
                dimId
        );

        screen.onClose();

        if (result != null && !result.containers.isEmpty()) {
            activeSearchState.activateFromItemResult(result, dimId, database.getVersion());
            if (activeSearchState.isActive()) {
                String chestText = activeSearchState.targetCount() == 1
                        ? Component.translatable("chestmemory.row.chest_count_one").getString()
                        : Component.translatable("chestmemory.row.chest_count_many", activeSearchState.targetCount()).getString();
                mc.player.sendOverlayMessage(Component.translatable(
                        "chestmemory.message.tracking_started",
                        result.displayName,
                        chestText
                ));
                return;
            }
        }

        mc.player.sendOverlayMessage(Component.translatable(
                "chestmemory.message.no_matches",
                hovered.getHoverName().getString()
        ));
    }

    private void initSession(Minecraft mc) {
        if (mc == null) {
            return;
        }
        String worldId = WorldKeyResolver.resolveWorldId(mc);
        String dimId = mc.level != null ? WorldKeyResolver.resolveDimensionId(mc.level) : "overworld";
        Path gameDir = FabricLoader.getInstance().getGameDir();

        activeSearchState.clear();
        captureTracker.clearSessionState();
        hudOverlay.clearCache();
        storage.setActiveSession(gameDir, worldId, dimId, database);
        sessionActive = true;
    }

    private void onDimensionChanged(Minecraft mc, ClientLevel level) {
        activeSearchState.clear();
        captureTracker.clearSessionState();
        hudOverlay.clearCache();

        if (mc != null && level != null) {
            String worldId = WorldKeyResolver.resolveWorldId(mc);
            String dimId = WorldKeyResolver.resolveDimensionId(level);
            Path gameDir = FabricLoader.getInstance().getGameDir();
            storage.setActiveSession(gameDir, worldId, dimId, database);
            sessionActive = true;
        }
    }

    private void onEndClientTick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        if (!sessionActive) {
            initSession(mc);
        }

        handleInWorldKeybinds(mc);
        captureTracker.tick(mc);
        activeSearchState.tick(mc, config, database);
    }

    private void handleInWorldKeybinds(Minecraft mc) {
        while (ChestMemoryKeybinds.openSearch.consumeClick()) {
            Screen current = mc.gui.screen();
            if (current == null) {
                mc.gui.setScreen(new ChestMemorySearchScreen(config, database, storage, activeSearchState));
            }
        }
        while (ChestMemoryKeybinds.clearHighlight.consumeClick()) {
            if (activeSearchState.isActive()) {
                activeSearchState.clear();
                hudOverlay.clearCache();
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.translatable("chestmemory.message.cleared"));
                }
            }
        }
    }

    private void cleanupOnDisconnect() {
        sessionActive = false;
        activeSearchState.clear();
        captureTracker.clearSessionState();
        hudOverlay.clearCache();
        storage.flushAndClearOnDisconnect(database);
    }

    private void shutdown() {
        sessionActive = false;
        activeSearchState.clear();
        captureTracker.clearSessionState();
        hudOverlay.clearCache();
        storage.shutdownExecutor();
    }
}

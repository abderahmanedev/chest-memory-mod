package com.abderrahmane.chestmemory.ui;

import com.abderrahmane.chestmemory.ModBrand;
import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.net.URI;

/**
 * Configuration screen for ChestMemory, accessible from the Search menu or ModMenu.
 */
public final class ChestMemorySettingsScreen extends Screen {
    private static final int RADIUS_STEP = 8;

    private final Screen parent;
    private final ChestMemoryConfig config;
    private Button radiusLabelBtn;

    public ChestMemorySettingsScreen(Screen parent, ChestMemoryConfig config) {
        super(Component.translatable("chestmemory.screen.settings"));
        this.parent = parent;
        this.config = config;
    }

    @Override
    protected void init() {
        super.init();

        int colW = Math.min(240, Math.max(180, width - 32));
        int x = (width - colW) / 2;
        int footerY = height - 28;
        int startY = 48;
        int step = Math.min(26, Math.max(22, (footerY - 10 - startY) / 7));

        // 1. Highlight Radius (- / value / +)
        addRenderableWidget(Button.builder(Component.literal("-"), b -> {
            config.highlightRadius = Math.max(ChestMemoryConfig.MIN_RADIUS, config.highlightRadius - RADIUS_STEP);
            config.save();
            updateRadiusLabel();
        }).bounds(x, startY, 24, 20).build());

        radiusLabelBtn = addRenderableWidget(Button.builder(radiusText(), b -> {
            config.highlightRadius = ChestMemoryConfig.DEFAULT_RADIUS;
            config.save();
            updateRadiusLabel();
        }).bounds(x + 26, startY, colW - 52, 20).build());

        addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            config.highlightRadius = Math.min(ChestMemoryConfig.MAX_RADIUS, config.highlightRadius + RADIUS_STEP);
            config.save();
            updateRadiusLabel();
        }).bounds(x + colW - 24, startY, 24, 20).build());

        // 2. Guide Tracer Line
        addRenderableWidget(CycleButton.onOffBuilder(config.showGuideLine)
                .create(x, startY + step, colW, 20,
                        Component.translatable("chestmemory.setting.show_guide_line"),
                        (b, v) -> {
                            config.showGuideLine = v;
                            config.save();
                        }));

        // 3. Auto-Clear on Open
        addRenderableWidget(CycleButton.onOffBuilder(config.autoClearOnOpen)
                .create(x, startY + step * 2, colW, 20,
                        Component.translatable("chestmemory.setting.auto_clear_on_open"),
                        (b, v) -> {
                            config.autoClearOnOpen = v;
                            config.save();
                        }));

        // 4. Auto-Expire Duration
        addRenderableWidget(CycleButton.<Integer>builder(
                        sec -> sec == 0
                                ? Component.translatable("chestmemory.setting.highlight_duration.manual")
                                : Component.translatable("chestmemory.setting.highlight_duration.seconds", sec),
                        () -> snapDuration(config.highlightDurationSeconds))
                .withValues(0, 15, 30, 60, 120, 300)
                .create(x, startY + step * 3, colW, 20,
                        Component.translatable("chestmemory.setting.highlight_duration"),
                        (b, v) -> {
                            config.highlightDurationSeconds = v;
                            config.save();
                        }));

        // 5. Index Shulker Contents
        addRenderableWidget(CycleButton.onOffBuilder(config.indexShulkerContents)
                .create(x, startY + step * 4, colW, 20,
                        Component.translatable("chestmemory.setting.index_shulkers"),
                        (b, v) -> {
                            config.indexShulkerContents = v;
                            config.save();
                        }));

        // 6. Prune Broken Containers
        addRenderableWidget(CycleButton.onOffBuilder(config.pruneBrokenContainers)
                .create(x, startY + step * 5, colW, 20,
                        Component.translatable("chestmemory.setting.prune_broken"),
                        (b, v) -> {
                            config.pruneBrokenContainers = v;
                            config.save();
                        }));

        // 7. Remember Ender Chest
        addRenderableWidget(CycleButton.onOffBuilder(config.rememberEnderChest)
                .create(x, startY + step * 6, colW, 20,
                        Component.translatable("chestmemory.setting.remember_ender_chest"),
                        (b, v) -> {
                            config.rememberEnderChest = v;
                            config.save();
                        }));

        // Bottom Bar
        int panelW = Math.min(540, Math.max(260, width - 20));
        int panelLeft = (width - panelW) / 2;

        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.done"),
                b -> onClose()
        ).bounds(panelLeft, footerY, 72, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.reset"),
                b -> {
                    config.resetDefaults();
                    config.save();
                    rebuildWidgets();
                }
        ).bounds(panelLeft + 76, footerY, 96, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("chestmemory.button.discord"),
                b -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(ModBrand.DISCORD_URL))
        ).bounds(panelLeft + panelW - 56, footerY, 56, 20).tooltip(
                Tooltip.create(Component.translatable("chestmemory.tooltip.discord", ModBrand.DISCORD_URL))
        ).build());
    }

    private Component radiusText() {
        return Component.translatable("chestmemory.setting.highlight_radius", config.highlightRadius);
    }

    private void updateRadiusLabel() {
        if (radiusLabelBtn != null) {
            radiusLabelBtn.setMessage(radiusText());
        }
    }

    private static int snapDuration(int seconds) {
        if (seconds <= 0) return 0;
        if (seconds <= 15) return 15;
        if (seconds <= 30) return 30;
        if (seconds <= 60) return 60;
        if (seconds <= 120) return 120;
        return 300;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xCC070B0E);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        int panelW = Math.min(540, Math.max(260, width - 20));
        int panelLeft = (width - panelW) / 2;

        // Header
        graphics.fill(0, 0, width, 34, ModBrand.COLOR_PANEL_DARK);
        graphics.fill(0, 33, width, 34, ModBrand.COLOR_BORDER_PRIMARY);
        graphics.text(font, title, panelLeft, 12, ModBrand.COLOR_ACCENT_EMERALD, true);

        // Footer
        int footerY = height - 28;
        graphics.fill(0, footerY - 4, width, height, ModBrand.COLOR_PANEL_DARK);
        graphics.fill(0, footerY - 4, width, footerY - 3, ModBrand.COLOR_BORDER_PRIMARY);

        String credit = Component.translatable("chestmemory.footer.author", ModBrand.AUTHOR_NAME).getString();
        int creditX = panelLeft + panelW - 56 - 6 - font.width(credit);
        if (creditX > panelLeft + 178) {
            graphics.text(font, credit, creditX, footerY + 6, ModBrand.COLOR_TEXT_MUTED, false);
        }

        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        config.save();
        if (minecraft != null) {
            minecraft.gui.setScreen(parent);
        }
    }
}

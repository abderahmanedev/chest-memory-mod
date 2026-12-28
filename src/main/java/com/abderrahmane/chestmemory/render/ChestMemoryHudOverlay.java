package com.abderrahmane.chestmemory.render;

import com.abderrahmane.chestmemory.ModBrand;
import com.abderrahmane.chestmemory.input.ChestMemoryKeybinds;
import com.abderrahmane.chestmemory.search.ActiveSearchState;
import com.abderrahmane.chestmemory.ui.ChestMemorySearchScreen;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Minimal active-tracking HUD pill shown ONLY while an active 3D search highlight is running.
 * Hidden during normal gameplay, on F1/F3, and inside the search UI. Contains zero watermarks.
 */
public final class ChestMemoryHudOverlay {
    private static final int PILL_HEIGHT = 22;
    private static final int TOP_Y = 8;

    private final ActiveSearchState activeSearchState;

    private String lastLabel = "";
    private int lastTotalCount = -1;
    private int lastChestCount = -1;
    private int lastNearestMeters = Integer.MIN_VALUE;
    private String lastClearKey = "";
    private String cachedText = "";
    private int cachedTextWidth;

    public ChestMemoryHudOverlay(ActiveSearchState activeSearchState) {
        this.activeSearchState = activeSearchState;
    }

    public void clearCache() {
        lastLabel = "";
        lastTotalCount = -1;
        lastChestCount = -1;
        lastNearestMeters = Integer.MIN_VALUE;
        lastClearKey = "";
        cachedText = "";
        cachedTextWidth = 0;
    }

    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        if (mc.gui.hud.isHidden() || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        if (!activeSearchState.isActive()) {
            return;
        }
        if (mc.gui.screen() instanceof ChestMemorySearchScreen) {
            return;
        }

        double px = mc.player.getX();
        double py = mc.player.getY() + mc.player.getEyeHeight();
        double pz = mc.player.getZ();

        List<ActiveSearchState.HighlightTarget> targets = activeSearchState.targets();
        double nearestDistSq = Double.MAX_VALUE;
        for (int i = 0; i < targets.size(); i++) {
            ActiveSearchState.HighlightTarget t = targets.get(i);
            double dx = t.center.x - px;
            double dy = t.center.y - py;
            double dz = t.center.z - pz;
            double dSq = dx * dx + dy * dy + dz * dz;
            if (dSq < nearestDistSq) {
                nearestDistSq = dSq;
            }
        }
        int nearestMeters = nearestDistSq < Double.MAX_VALUE
                ? (int) Math.round(Math.sqrt(nearestDistSq))
                : -1;

        String label = activeSearchState.itemLabel();
        int totalCount = activeSearchState.totalItemCount();
        int chestCount = targets.size();
        String clearKey = ChestMemoryKeybinds.clearHighlight != null
                ? ChestMemoryKeybinds.clearHighlight.getTranslatedKeyMessage().getString()
                : "P";

        if (!label.equals(lastLabel)
                || totalCount != lastTotalCount
                || chestCount != lastChestCount
                || nearestMeters != lastNearestMeters
                || !clearKey.equals(lastClearKey)
                || cachedText.isEmpty()) {
            lastLabel = label;
            lastTotalCount = totalCount;
            lastChestCount = chestCount;
            lastNearestMeters = nearestMeters;
            lastClearKey = clearKey;

            String chestText = chestCount == 1
                    ? Component.translatable("chestmemory.row.chest_count_one").getString()
                    : Component.translatable("chestmemory.row.chest_count_many", chestCount).getString();

            if (nearestMeters >= 0) {
                String distText = Component.translatable("chestmemory.row.distance", nearestMeters).getString();
                cachedText = Component.translatable(
                        "chestmemory.hud.tracking",
                        label,
                        totalCount,
                        chestText,
                        distText,
                        clearKey
                ).getString();
            } else {
                cachedText = Component.translatable(
                        "chestmemory.hud.tracking_nodist",
                        label,
                        totalCount,
                        chestText,
                        clearKey
                ).getString();
            }
            cachedTextWidth = mc.font.width(cachedText);
        }

        int screenW = graphics.guiWidth();
        int maxPillW = Math.max(120, screenW - 24);
        ItemStack icon = activeSearchState.iconStack();
        boolean hasIcon = icon != null && !icon.isEmpty();
        int iconArea = hasIcon ? 22 : 8;

        String drawText = cachedText;
        int drawTextW = cachedTextWidth;
        if (iconArea + drawTextW + 10 > maxPillW) {
            drawText = mc.font.plainSubstrByWidth(drawText, Math.max(40, maxPillW - iconArea - 16)) + "...";
            drawTextW = mc.font.width(drawText);
        }

        int pillW = iconArea + drawTextW + 10;
        int pillX = (screenW - pillW) / 2;
        int pillY = TOP_Y;

        graphics.fill(pillX, pillY, pillX + pillW, pillY + PILL_HEIGHT, ModBrand.COLOR_PANEL_DARK);
        graphics.outline(pillX, pillY, pillW, PILL_HEIGHT, ModBrand.COLOR_ACCENT_EMERALD);

        if (hasIcon) {
            graphics.item(icon, pillX + 5, pillY + 3);
        }
        int textX = pillX + (hasIcon ? 24 : 8);
        int textY = pillY + (PILL_HEIGHT - mc.font.lineHeight) / 2 + 1;
        graphics.text(mc.font, drawText, textX, textY, ModBrand.COLOR_TEXT_PRIMARY, true);
    }
}

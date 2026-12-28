package com.abderrahmane.chestmemory.render;

import com.abderrahmane.chestmemory.ModBrand;
import com.abderrahmane.chestmemory.config.ChestMemoryConfig;
import com.abderrahmane.chestmemory.data.WorldKeyResolver;
import com.abderrahmane.chestmemory.search.ActiveSearchState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

/**
 * Minecraft 26.3 OIT-safe 3D chest highlight renderer.
 * Uses strictly {@link RenderTypes#lines()} (never translucent line pipelines lacking OIT setup) so both
 * Transparency Regular and Transparency Shader modes, as well as Sodium and Iris,
 * render with zero OIT crashes and zero per-frame object allocations.
 */
public final class ChestHighlightWorldRenderer {
    private static final int MAX_RENDERED_BOXES = 64;

    private static final RenderStateDataKey<ExtractedState> DATA_KEY =
            RenderStateDataKey.create(() -> "chestmemory:world_highlights");

    private static final class ExtractedBox {
        double minX, minY, minZ;
        double maxX, maxY, maxZ;
        double centerX, centerY, centerZ;
        double distSq;
        int itemCount;
        int cachedMeters = Integer.MIN_VALUE;
        int cachedCount = -1;
        boolean cachedNearest;
        FormattedCharSequence badgeText;
        int badgeWidth;
    }

    private static final class ExtractedState {
        final List<ExtractedBox> pool = new ArrayList<>(MAX_RENDERED_BOXES);
        int count;
        int nearestIndex = -1;
        boolean showGuideLine;
        float lookX, lookY, lookZ;
        float pulsePhase;

        ExtractedBox borrow(int index) {
            while (pool.size() <= index) {
                pool.add(new ExtractedBox());
            }
            return pool.get(index);
        }
    }

    private final ChestMemoryConfig config;
    private final ActiveSearchState activeSearchState;
    private final ExtractedState reusableState = new ExtractedState();

    public ChestHighlightWorldRenderer(ChestMemoryConfig config, ActiveSearchState activeSearchState) {
        this.config = config;
        this.activeSearchState = activeSearchState;
    }

    public void onEndExtraction(LevelExtractionContext context) {
        reusableState.count = 0;
        reusableState.nearestIndex = -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui.hud.isHidden() || !activeSearchState.isActive()) {
            context.levelState().setData(DATA_KEY, reusableState);
            return;
        }
        ClientLevel level = context.level();
        if (level == null) {
            context.levelState().setData(DATA_KEY, reusableState);
            return;
        }
        String dimId = WorldKeyResolver.resolveDimensionId(level);
        if (!dimId.equals(activeSearchState.dimensionId())) {
            context.levelState().setData(DATA_KEY, reusableState);
            return;
        }

        Vec3 camPos = context.camera().position();
        Vector3fc forward = context.camera().forwardVector();
        reusableState.lookX = forward.x();
        reusableState.lookY = forward.y();
        reusableState.lookZ = forward.z();
        reusableState.showGuideLine = config.showGuideLine;
        double timeSec = (level.getGameTime() + context.deltaTracker().getGameTimeDeltaPartialTick(true)) * 0.22;
        reusableState.pulsePhase = (float) (Math.sin(timeSec) * 0.5 + 0.5);

        double maxRadius = Math.max(ChestMemoryConfig.MIN_RADIUS, config.highlightRadius);
        double maxRadiusSq = maxRadius * maxRadius;

        List<ActiveSearchState.HighlightTarget> targets = activeSearchState.targets();
        int count = 0;
        int nearestIdx = -1;
        double nearestDistSq = Double.MAX_VALUE;

        for (int i = 0; i < targets.size(); i++) {
            ActiveSearchState.HighlightTarget target = targets.get(i);
            double dx = target.center.x - camPos.x;
            double dy = target.center.y - camPos.y;
            double dz = target.center.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > maxRadiusSq) {
                continue;
            }
            if (count >= MAX_RENDERED_BOXES) {
                break;
            }
            ExtractedBox box = reusableState.borrow(count);
            AABB aabb = target.renderAabb;
            box.minX = aabb.minX;
            box.minY = aabb.minY;
            box.minZ = aabb.minZ;
            box.maxX = aabb.maxX;
            box.maxY = aabb.maxY;
            box.maxZ = aabb.maxZ;
            box.centerX = target.center.x;
            box.centerY = target.center.y;
            box.centerZ = target.center.z;
            box.distSq = distSq;
            box.itemCount = target.itemCount;

            if (distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearestIdx = count;
            }
            count++;
        }

        // Update cached badge text only when distance/count/nearest changes
        for (int i = 0; i < count; i++) {
            ExtractedBox box = reusableState.pool.get(i);
            boolean isNearest = (i == nearestIdx);
            int meters = (int) Math.round(Math.sqrt(box.distSq));
            int itemCount = box.itemCount;

            if (box.badgeText == null || box.cachedMeters != meters || box.cachedCount != itemCount || box.cachedNearest != isNearest) {
                box.cachedMeters = meters;
                box.cachedCount = itemCount;
                box.cachedNearest = isNearest;
                Component comp = isNearest
                        ? Component.translatable("chestmemory.world.badge_nearest", meters, itemCount)
                        : Component.translatable("chestmemory.world.badge", meters, itemCount);
                box.badgeText = comp.getVisualOrderText();
                box.badgeWidth = mc.font.width(comp);
            }
        }

        reusableState.count = count;
        reusableState.nearestIndex = nearestIdx;
        context.levelState().setData(DATA_KEY, reusableState);
    }

    public void onCollectSubmits(LevelRenderContext context) {
        ExtractedState state = context.levelState().getData(DATA_KEY);
        if (state == null || state.count == 0) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        SubmitNodeCollector collector = context.submitNodeCollector();
        CameraRenderState camera = context.levelState().cameraRenderState;
        Vec3 camPos = camera.pos;

        final int nearestColor = lerpOpaqueArgb(
                ModBrand.COLOR_NEAREST_EMERALD,
                ModBrand.COLOR_NEAREST_GOLD,
                state.pulsePhase
        );
        final int otherColor = ModBrand.COLOR_OTHER_CYAN | 0xFF000000;

        poseStack.pushPose();
        try {
            collector.submitCustomGeometry(poseStack, RenderTypes.lines(), (pose, consumer) -> {
                for (int i = 0; i < state.count; i++) {
                    ExtractedBox box = state.pool.get(i);
                    boolean isNearest = (i == state.nearestIndex);
                    int argb = isNearest ? nearestColor : otherColor;
                    float lineWidth = isNearest ? 3.25f : 2.0f;

                    float x0 = (float) (box.minX - camPos.x);
                    float y0 = (float) (box.minY - camPos.y);
                    float z0 = (float) (box.minZ - camPos.z);
                    float x1 = (float) (box.maxX - camPos.x);
                    float y1 = (float) (box.maxY - camPos.y);
                    float z1 = (float) (box.maxZ - camPos.z);
                    emitBoxOutline(pose, consumer, x0, y0, z0, x1, y1, z1, argb, lineWidth);
                }

                if (state.showGuideLine && state.nearestIndex >= 0 && state.nearestIndex < state.count) {
                    ExtractedBox nearest = state.pool.get(state.nearestIndex);
                    float startX = state.lookX * 0.65f;
                    float startY = state.lookY * 0.65f;
                    float startZ = state.lookZ * 0.65f;
                    float endX = (float) (nearest.centerX - camPos.x);
                    float endY = (float) (nearest.centerY - camPos.y);
                    float endZ = (float) (nearest.centerZ - camPos.z);
                    emitLineSegment(pose, consumer, startX, startY, startZ, endX, endY, endZ, nearestColor, 2.25f);
                }
            });
        } finally {
            poseStack.popPose();
        }

        // Distance & count badges rendered via Font.DisplayMode.SEE_THROUGH (OIT-safe, visible through shelves)
        for (int i = 0; i < state.count; i++) {
            ExtractedBox box = state.pool.get(i);
            if (box.badgeText == null) {
                continue;
            }
            boolean isNearest = (i == state.nearestIndex);
            double dist = Math.sqrt(box.distSq);
            double labelDist = Math.min(dist, 48.0);
            float scale = (float) Math.max(0.016, Math.min(0.065, labelDist * 0.0020));
            float lx = (float) (box.centerX - camPos.x);
            float ly = (float) (box.maxY + 0.32 - camPos.y);
            float lz = (float) (box.centerZ - camPos.z);
            int textColor = isNearest ? nearestColor : otherColor;

            poseStack.pushPose();
            try {
                poseStack.translate(lx, ly, lz);
                poseStack.rotate(camera.orientation);
                poseStack.scale(scale, -scale, scale);

                collector.submitText(
                        poseStack,
                        -box.badgeWidth * 0.5f,
                        0.0f,
                        box.badgeText,
                        false,
                        Font.DisplayMode.SEE_THROUGH,
                        LightCoordsUtil.FULL_BRIGHT,
                        textColor,
                        0xA00B0F13,
                        0
                );
            } finally {
                poseStack.popPose();
            }
        }
    }

    private static void emitBoxOutline(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            int argb,
            float width
    ) {
        // Bottom 4 edges
        emitLineSegment(pose, consumer, x0, y0, z0, x1, y0, z0, argb, width);
        emitLineSegment(pose, consumer, x1, y0, z0, x1, y0, z1, argb, width);
        emitLineSegment(pose, consumer, x1, y0, z1, x0, y0, z1, argb, width);
        emitLineSegment(pose, consumer, x0, y0, z1, x0, y0, z0, argb, width);
        // Top 4 edges
        emitLineSegment(pose, consumer, x0, y1, z0, x1, y1, z0, argb, width);
        emitLineSegment(pose, consumer, x1, y1, z0, x1, y1, z1, argb, width);
        emitLineSegment(pose, consumer, x1, y1, z1, x0, y1, z1, argb, width);
        emitLineSegment(pose, consumer, x0, y1, z1, x0, y1, z0, argb, width);
        // Vertical 4 pillars
        emitLineSegment(pose, consumer, x0, y0, z0, x0, y1, z0, argb, width);
        emitLineSegment(pose, consumer, x1, y0, z0, x1, y1, z0, argb, width);
        emitLineSegment(pose, consumer, x1, y0, z1, x1, y1, z1, argb, width);
        emitLineSegment(pose, consumer, x0, y0, z1, x0, y1, z1, argb, width);
    }

    private static void emitLineSegment(
            PoseStack.Pose pose,
            VertexConsumer consumer,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            int argb,
            float width
    ) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float lenSq = dx * dx + dy * dy + dz * dz;
        if (lenSq < 1.0E-8f) {
            return;
        }
        float invLen = (float) (1.0 / Math.sqrt(lenSq));
        float nx = dx * invLen;
        float ny = dy * invLen;
        float nz = dz * invLen;

        consumer.addVertex(pose, x1, y1, z1)
                .setColor(argb)
                .setNormal(pose, nx, ny, nz)
                .setLineWidth(width);
        consumer.addVertex(pose, x2, y2, z2)
                .setColor(argb)
                .setNormal(pose, nx, ny, nz)
                .setLineWidth(width);
    }

    private static int lerpOpaqueArgb(int c1, int c2, float t) {
        float clamped = Math.max(0.0f, Math.min(1.0f, t));
        int r1 = (c1 >> 16) & 0xFF;
        int g1 = (c1 >> 8) & 0xFF;
        int b1 = c1 & 0xFF;
        int r2 = (c2 >> 16) & 0xFF;
        int g2 = (c2 >> 8) & 0xFF;
        int b2 = c2 & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * clamped);
        int g = Math.round(g1 + (g2 - g1) * clamped);
        int b = Math.round(b1 + (b2 - b1) * clamped);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}

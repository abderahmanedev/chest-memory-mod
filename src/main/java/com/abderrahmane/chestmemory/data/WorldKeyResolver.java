package com.abderrahmane.chestmemory.data;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * Resolves deterministic, filesystem-safe world and dimension identifiers.
 */
public final class WorldKeyResolver {
    private WorldKeyResolver() {
    }

    public static String resolveWorldId(Minecraft mc) {
        if (mc == null) {
            return "unknown_world";
        }
        ServerData server = mc.getCurrentServer();
        if (server != null && server.ip != null && !server.ip.isBlank()) {
            return "mp_" + sanitizeWithShortHash(server.ip);
        }
        IntegratedServer integrated = mc.getSingleplayerServer();
        if (integrated != null) {
            String levelName = integrated.getWorldData().getLevelName();
            if (levelName != null && !levelName.isBlank()) {
                return "sp_" + sanitizeWithShortHash(levelName);
            }
        }
        return "local_session";
    }

    public static String resolveDimensionId(ClientLevel level) {
        if (level == null) {
            return "overworld";
        }
        return resolveDimensionId(level.dimension().identifier());
    }

    public static String resolveDimensionId(Identifier id) {
        if (id == null) {
            return "overworld";
        }
        if ("minecraft".equals(id.getNamespace())) {
            return sanitizeSimple(id.getPath());
        }
        return sanitizeSimple(id.getNamespace() + "_" + id.getPath());
    }

    public static String formatDimensionName(String dimId) {
        if (dimId == null || dimId.isEmpty()) {
            return Component.translatable("chestmemory.dim.overworld").getString();
        }
        if ("overworld".equals(dimId) || "the_nether".equals(dimId) || "the_end".equals(dimId)) {
            return Component.translatable("chestmemory.dim." + dimId).getString();
        }
        return dimId.replace('_', ' ');
    }

    public static String sanitizeWithShortHash(String raw) {
        String base = sanitizeSimple(raw);
        if (base.length() > 36) {
            base = base.substring(0, 36);
        }
        CRC32 crc = new CRC32();
        crc.update(raw.getBytes(StandardCharsets.UTF_8));
        return base + "_" + Long.toHexString(crc.getValue());
    }

    private static String sanitizeSimple(String raw) {
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        boolean lastUnderscore = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.') {
                sb.append(c);
                lastUnderscore = false;
            } else if (!lastUnderscore) {
                sb.append('_');
                lastUnderscore = true;
            }
        }
        String result = sb.toString();
        while (result.startsWith("_") || result.startsWith(".")) {
            result = result.substring(1);
        }
        while (result.endsWith("_") || result.endsWith(".")) {
            result = result.substring(0, result.length() - 1);
        }
        return result.isEmpty() ? "world" : result;
    }
}

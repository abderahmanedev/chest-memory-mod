package com.abderrahmane.chestmemory;

import net.minecraft.resources.Identifier;

/**
 * Central branding, identity, and UI theme palette constants for ChestMemory.
 */
public final class ModBrand {
    public static final String MOD_ID = "chestmemory";
    public static final String MOD_NAME = "ChestMemory";
    public static final String AUTHOR_NAME = "abdou dev";
    public static final String DISCORD_URL = "https://discord.gg/YOUR_INVITE_LINK";

    public static final Identifier HUD_ELEMENT_ID =
            Identifier.fromNamespaceAndPath(MOD_ID, "tracking_hud");

    // 3D World Highlight Colors (strictly opaque 0xFF alpha for OIT-safe RenderTypes.lines())
    public static final int COLOR_NEAREST_EMERALD = 0xFF3CE800;
    public static final int COLOR_NEAREST_GOLD = 0xFFFFD700;
    public static final int COLOR_OTHER_CYAN = 0xFF00E5FF;
    public static final int COLOR_GUIDE_LINE = 0xFF3CE800;

    // UI & HUD Palette (ARGB)
    public static final int COLOR_PANEL_DARK = 0xE60B0F13;
    public static final int COLOR_PANEL_OBSIDIAN = 0xCC0E1419;
    public static final int COLOR_PANEL_ELEVATED = 0xEE141D24;
    public static final int COLOR_ROW_IDLE = 0xCC11181E;
    public static final int COLOR_ROW_HOVER = 0xEE1A2630;
    public static final int COLOR_BORDER_PRIMARY = 0xFF1F6E4A;
    public static final int COLOR_BORDER_CYAN = 0xFF00A8C6;
    public static final int COLOR_BORDER_SUBTLE = 0xFF283845;
    public static final int COLOR_TEXT_PRIMARY = 0xFFF2F6F8;
    public static final int COLOR_TEXT_MUTED = 0xFF97AAB6;
    public static final int COLOR_ACCENT_EMERALD = 0xFF3CE800;
    public static final int COLOR_ACCENT_GOLD = 0xFFFFD700;
    public static final int COLOR_ACCENT_CYAN = 0xFF00E5FF;
    public static final int COLOR_SHULKER_BADGE = 0xFFC58CFF;
    public static final int COLOR_SHULKER_BG = 0xDD28183D;
    public static final int COLOR_DANGER_RED = 0xFFFF453A;

    private ModBrand() {
    }
}

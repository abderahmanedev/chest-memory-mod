package com.abderrahmane.chestmemory.input;

import com.abderrahmane.chestmemory.ModBrand;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/**
 * Registers non-conflicting client keybinds for ChestMemory.
 */
public final class ChestMemoryKeybinds {
    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ModBrand.MOD_ID, "main"));

    public static KeyMapping openSearch;
    public static KeyMapping clearHighlight;

    private ChestMemoryKeybinds() {
    }

    public static void register() {
        openSearch = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.chestmemory.open_search",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_I,
                CATEGORY
        ));
        clearHighlight = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.chestmemory.clear_highlight",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_P,
                CATEGORY
        ));
    }
}

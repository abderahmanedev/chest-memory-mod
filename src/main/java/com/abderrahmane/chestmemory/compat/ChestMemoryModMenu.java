package com.abderrahmane.chestmemory.compat;

import com.abderrahmane.chestmemory.ChestMemoryClient;
import com.abderrahmane.chestmemory.ui.ChestMemorySettingsScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional soft ModMenu integration. Never loaded unless ModMenu is present at runtime.
 */
public final class ChestMemoryModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            ChestMemoryClient mod = ChestMemoryClient.getInstance();
            return mod != null ? new ChestMemorySettingsScreen(parent, mod.config()) : null;
        };
    }
}

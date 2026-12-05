package com.asteain.airline.colony;

import com.asteain.airline.Airline;
import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.core.client.gui.modules.building.MinimumStockModuleWindow;
import com.minecolonies.core.colony.buildings.moduleviews.MinimumStockModuleView;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/** The export table uses the minimum stock window and messages, with its own heading. */
public class ExportStockModuleView extends MinimumStockModuleView {
    public static final String TAB_KEY = "com." + Airline.MOD_ID + ".gui.airfield.export";

    @Override
    @OnlyIn(Dist.CLIENT)
    public BOWindow getWindow() {
        return new MinimumStockModuleWindow(this, ResourceLocation.fromNamespaceAndPath(Airline.MOD_ID, "gui/layouthuts/layoutexport.xml"));
    }

    @Override
    public Component getDesc() {
        return Component.translatable(TAB_KEY);
    }
}

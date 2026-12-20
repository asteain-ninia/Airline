package com.asteain.airline.colony;

import com.asteain.airline.Airline;
import com.asteain.airline.client.LoadingWindow;
import com.asteain.airline.route.ColonyLoading;
import com.ldtteam.blockui.views.BOWindow;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModuleView;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** Client side of the loading tab: what {@link LoadingModule} sent. */
public class LoadingModuleView extends AbstractBuildingModuleView {
    public static final String TAB_KEY = "com." + Airline.MOD_ID + ".gui.airfield.loading";

    /** A colony a route is drawn to: how it is loaded, why it is or is not loaded now, its chunks and citizens, whether MineColonies runs it. */
    public record Row(int colony, String name, ColonyLoading.Mode mode, ColonyLoading.Reason reason, int chunks, int citizens, boolean running) {}

    public final List<Row> rows = new ArrayList<>();
    /** The server's average tick in tenths of a millisecond, and the chunks the routes keep loaded in this dimension. */
    public int tickTenths, chunks;
    public int version;

    @Override
    public void deserialize(@NotNull RegistryFriendlyByteBuf buf) {
        tickTenths = buf.readVarInt();
        chunks = buf.readVarInt();
        rows.clear();
        for (int i = buf.readVarInt(); i > 0; i--) {
            rows.add(new Row(buf.readVarInt(), buf.readUtf(), buf.readEnum(ColonyLoading.Mode.class), buf.readEnum(ColonyLoading.Reason.class),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
        }
        version++;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public BOWindow getWindow() {
        return new LoadingWindow(this);
    }

    @Override
    public ResourceLocation getIconResourceLocation() {
        // For now the routes tab's picture.
        return ResourceLocation.fromNamespaceAndPath(Airline.MOD_ID, "textures/gui/modules/routes.png");
    }

    @Override
    public Component getDesc() {
        return Component.translatable(TAB_KEY);
    }
}

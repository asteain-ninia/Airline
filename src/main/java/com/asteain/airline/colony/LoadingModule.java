package com.asteain.airline.colony;

import com.asteain.airline.route.ColonyLoading;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The airfield's loading tab: every colony of the dimension that a route is drawn to (this colony first, then the
 * nearest), how the routes keep it loaded (chosen with the row's button, {@link com.asteain.airline.network.LoadingOrderPayload}),
 * whether it is loaded now or why not, how many chunks that takes and how many citizens live there; and at the top how
 * long the server takes for a tick, so that a player can see which colonies weigh on it.
 */
public class LoadingModule extends AbstractBuildingModule implements ITickingModule {
    private int ticks;

    @Override
    public void onColonyTick(@NotNull IColony colony) {
        if (++ticks % 5 == 0) markDirty();
    }

    @Override
    public void serializeToView(@NotNull RegistryFriendlyByteBuf buf) {
        final IColony own = building.getColony();
        if (!(own.getWorld() instanceof ServerLevel level)) {
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        buf.writeVarInt((int) Math.round(level.getServer().getAverageTickTimeNanos() / 1e5));
        buf.writeVarInt(ColonyLoading.ticketed(level.dimension()));
        final List<IColony> rows = new ArrayList<>(ColonyLoading.routed(level));
        rows.sort(Comparator.comparingDouble((IColony c) -> c == own ? -1 : c.getCenter().distSqr(own.getCenter())));
        final ColonyLoading loading = ColonyLoading.get(level.getServer());
        buf.writeVarInt(rows.size());
        for (final IColony colony : rows) {
            final ColonyLoading.Look look = ColonyLoading.look(level.dimension(), colony.getID());
            buf.writeVarInt(colony.getID());
            buf.writeUtf(colony.getName());
            buf.writeEnum(loading.mode(level.dimension(), colony.getID()));
            buf.writeEnum(look.reason());
            buf.writeVarInt(look.chunks());
            buf.writeVarInt(colony.getCitizenManager().getCurrentCitizenCount());
            buf.writeBoolean(colony.getState() == com.minecolonies.api.colony.ColonyState.ACTIVE);
        }
    }
}

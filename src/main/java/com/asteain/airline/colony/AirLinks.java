package com.asteain.airline.colony;

import com.asteain.airline.flight.Cargo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Telling people about the air network in terms of colonies: which colony a landing pad belongs to. (Colonies are told
 * about the routes their players drew by {@link com.asteain.airline.route.ColonyRoutes}.)
 */
public final class AirLinks {
    private AirLinks() {}

    /** The colony's name for a landing pad that belongs to an airfield; the place itself otherwise. */
    public static String name(ServerLevel level, BlockPos pad) {
        final BuildingAirfield airfield = Cargo.airfieldAt(level, pad);
        return airfield == null ? pad.toShortString() : airfield.getColony().getName();
    }

}

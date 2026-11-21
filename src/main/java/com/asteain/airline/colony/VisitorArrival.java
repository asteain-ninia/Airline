package com.asteain.airline.colony;

import com.asteain.airline.route.ColonyRoutes;
import com.asteain.airline.route.RouteNetwork;
import com.minecolonies.api.colony.buildings.IBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Where and when a tavern's visitor appears (TavernBuildingModuleMixin): in a colony that aircraft come to (see
 * {@link #byAir}), with the aircraft, at the edge of one of its airfields' pads (the side of its hut, where pilots step
 * off). Elsewhere when and where MineColonies puts it. Nothing here may stop a visitor from coming: on any failure, the
 * original places.
 */
public final class VisitorArrival {
    private VisitorArrival() {
    }

    /** What the mixin adds to MineColonies' tavern module (see TavernBuildingModuleMixin). */
    public interface Tavern {
        /** Visitors owed: their time came while the colony was joined to others by air. */
        int airline$owed();

        void airline$setOwed(int owed);

        /** The owed visitors appear now (as many as the tavern has room for); how many did. */
        int airline$deliver();
    }

    /** Where the visitors that come with an aircraft appear (set only while they do). */
    private static final ThreadLocal<BlockPos> ARRIVAL = new ThreadLocal<>();
    /**
     * When an aircraft from another colony last landed in a colony (game time; by dimension and colony id). Not saved: after
     * a restart a colony counts as having had no landing yet, and its owed visitors come the usual way.
     */
    private static final java.util.Map<String, Long> LANDED = new java.util.HashMap<>();

    /** A new server (or world): no landing known. */
    public static void forget() {
        LANDED.clear();
    }

    private static String key(com.minecolonies.api.colony.IColony colony) {
        return colony.getDimension().location() + "|" + colony.getID();
    }

    public static List<BlockPos> spawns(IBuilding tavern, List<BlockPos> original) {
        final BlockPos with = ARRIVAL.get();
        if (with != null) return List.of(with);
        try {
            if (tavern == null || !(tavern.getColony().getWorld() instanceof ServerLevel level)) return original;
            if (!byAir(level, tavern.getColony())) return original;
            final RouteNetwork net = RouteNetwork.get(level);
            final List<BlockPos> arrivals = new ArrayList<>();
            for (final IBuilding building : tavern.getColony().getServerBuildingManager().getBuildings().values()) {
                if (!(building instanceof BuildingAirfield airfield) || !airfield.facility().airfield() || airfield.getBuildingLevel() < 1) continue;
                final BlockPos pad = airfield.pad();
                final RouteNetwork.Node node = net.node(pad);
                if (node == null) continue;
                final double heading = Math.toRadians(node.heading());
                final int out = airfield.facility().padHalfSize() - 1;
                arrivals.add(pad.offset((int) Math.round(-Math.cos(heading) * out), 1, (int) Math.round(-Math.sin(heading) * out)));
            }
            if (arrivals.isEmpty()) return original;
            final BlockPos chosen = arrivals.get(ThreadLocalRandom.current().nextInt(arrivals.size()));
            LoggerFactory.getLogger("Airline").atLevel(com.asteain.airline.Airline.STEPS).log("[Airline/visitors] a visitor of colony {} arrives at the airfield, at {}", tavern.getColony().getID(), chosen.toShortString());
            return List.of(chosen);
        } catch (RuntimeException e) {
            LoggerFactory.getLogger("Airline").warn("[Airline/visitors] could not look for an airfield for a visitor; it comes the usual way", e);
            return original;
        }
    }

    /**
     * Whether the tavern's visitors come by air (then the tavern stops spawning them by itself; they are owed and come with
     * the next aircraft that lands here). Both are needed:
     * <ul>
     * <li>Aircraft come: one is on its way to land here now (by the timetable), or one from another colony landed here
     * less than three berths ago (an aircraft that flies to and fro lands in each of its colonies once every two berths
     * and the flights between). A colony no aircraft comes to (none is built, none can fly, nothing is wanted) has its
     * visitors the usual way, and what it owed comes at once.</li>
     * <li>The colony is joined to another by a route a player drew (see {@link ColonyRoutes}) that some class can fly now,
     * one way or the other. (A clear line of the network alone is not enough: a buoy beside the pad, or the line the
     * network makes by itself to a colony nearby, makes one, and no aircraft would ever come along it.)</li>
     * </ul>
     * False on any failure (they come the usual way).
     */
    public static boolean byAir(@org.jetbrains.annotations.Nullable IBuilding tavern) {
        try {
            if (tavern == null || !(tavern.getColony().getWorld() instanceof ServerLevel level)) return false;
            return byAir(level, tavern.getColony());
        } catch (RuntimeException e) {
            LoggerFactory.getLogger("Airline").warn("[Airline/visitors] could not look whether a colony's visitors come by air", e);
        }
        return false;
    }

    private static boolean byAir(ServerLevel level, com.minecolonies.api.colony.IColony colony) {
        final Long landed = LANDED.get(key(colony));
        final boolean coming = (landed != null && level.getGameTime() - landed < 3L * com.asteain.airline.flight.Cargo.berthTicks()) || onItsWay(level, colony);
        return coming && connected(level, colony);
    }

    /** Whether an aircraft flies toward one of the colony's pads now (by the timetable: a flight in the air is loaded and keeps its line up to date). */
    private static boolean onItsWay(ServerLevel level, com.minecolonies.api.colony.IColony colony) {
        final String dimension = level.dimension().location().toString();
        for (final com.asteain.airline.flight.Timetable.Entry entry : com.asteain.airline.flight.Timetable.get(level.getServer()).entries()) {
            if (!entry.flying() || entry.to() == null || !entry.dimension().equals(dimension)) continue;
            final BuildingAirfield there = com.asteain.airline.flight.Cargo.airfieldAt(level, entry.to());
            if (there != null && there.getColony().getID() == colony.getID()) return true;
        }
        return false;
    }

    /** Noted in the log when a visitor is owed. */
    public static void owed(IBuilding tavern, int owed) {
        LoggerFactory.getLogger("Airline").atLevel(com.asteain.airline.Airline.STEPS).log("[Airline/visitors] colony {}: a visitor's time came; it comes with the next aircraft ({} owed)", tavern.getColony().getID(), owed);
    }

    /**
     * An aircraft from another colony landed in this one: the visitors owed by its taverns appear where its pilot gets off,
     * and walk to their tavern. How many came.
     */
    public static int arrive(com.minecolonies.api.colony.IColony colony, BlockPos where) {
        LANDED.put(key(colony), colony.getWorld().getGameTime());
        int came = 0;
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            for (final com.minecolonies.core.colony.buildings.modules.TavernBuildingModule module : building.getModulesByType(com.minecolonies.core.colony.buildings.modules.TavernBuildingModule.class)) {
                if (!(module instanceof Tavern tavern) || tavern.airline$owed() <= 0) continue;
                ARRIVAL.set(where);
                try {
                    came += tavern.airline$deliver();
                } catch (RuntimeException e) {
                    LoggerFactory.getLogger("Airline").warn("[Airline/visitors] the visitors owed could not appear", e);
                } finally {
                    ARRIVAL.remove();
                }
            }
        }
        if (came > 0) LoggerFactory.getLogger("Airline").atLevel(com.asteain.airline.Airline.STEPS).log("[Airline/visitors] colony {}: {} visitor(s) came with the aircraft, at {}", colony.getID(), came, where.toShortString());
        return came;
    }

    /** Whether a route is drawn between this colony and another one of its dimension that some class can fly now, either way. */
    private static boolean connected(ServerLevel level, com.minecolonies.api.colony.IColony colony) {
        for (final com.minecolonies.api.colony.IColony other : com.minecolonies.api.colony.IColonyManager.getInstance().getColonies(level)) {
            // (Whether it is drawn first: that costs nothing; whether it is open looks for ways through the network.)
            if (other.getID() == colony.getID() || !ColonyRoutes.drawn(level, colony.getID(), other.getID())) continue;
            if (open(level, colony.getID(), other.getID()) || open(level, other.getID(), colony.getID())) return true;
        }
        return false;
    }

    /** Whether some class that colony {@code from} sends can fly to colony {@code to} now (as the routes tab says it). */
    private static boolean open(ServerLevel level, int from, int to) {
        for (final ColonyRoutes.ClassStatus line : ColonyRoutes.status(level, from, to)) if (line.open()) return true;
        return false;
    }
}

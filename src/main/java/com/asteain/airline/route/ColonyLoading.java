package com.asteain.airline.route;

import com.asteain.airline.colony.BuildingAirfield;
import com.asteain.airline.flight.Timetable;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildingextensions.IBuildingExtension;
import com.minecolonies.api.colony.claim.IChunkClaimData;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildingextensions.FarmField;
import com.minecolonies.core.colony.buildingextensions.PlantationField;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The air routes keep the colonies they join loaded, so that they work with nobody near them.
 *
 * <p>MineColonies runs a colony (its citizens, requests, building) only while a player is near it, or while more than 40
 * of the chunks it owns are loaded and its owner or an officer is online anywhere (Colony.updateState). So a colony that a
 * route is drawn to is kept loaded here while its owner or an officer is online: every chunk it owns, and the chunks of its
 * fields. A colony whose owner and officers are all away would not run however much of it were loaded, so it is not loaded.</p>
 *
 * <p>How each colony is loaded is chosen in the airfield's loading tab: always (the default), only while aircraft of other
 * colonies come to it or stand there, or never (as before). A colony loaded only on visits, or never, sends no aircraft of
 * its own while nobody is near: its home pad is not loaded.</p>
 *
 * <p>Why every owned chunk, and the strength of the ticket: a region ticket of distance 2 with forced ticks (as MineColonies
 * keeps its own colonies loaded) makes its own chunk tick entities and blocks and get random ticks (crops grow), the ring
 * around it tick blocks only, and the next ring be loaded only (DistanceManager, NeoForge 21.1). Entities in a chunk that
 * is not entity-ticking stand frozen: with tickets on the chunks of buildings only (as MineColonies chooses), a citizen
 * who walked into a gap between them would stay there until a player came. A new colony owns 81 chunks, more than 40.</p>
 */
public final class ColonyLoading extends SavedData {
    private static final String FILE = "airline_colony_loading";

    /** How a colony is loaded; chosen per colony in the loading tab. */
    public enum Mode {
        ALWAYS, VISITS, NEVER;

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** Why a colony is or is not loaded now, as the loading tab shows it. */
    public enum Reason {
        LOADED, NO_ROUTE, OFF, NO_MANAGER, NO_VISIT
    }

    /** What the last look found for a colony: why, and how many chunks were given tickets. */
    public record Look(Reason reason, int chunks) {}

    private static final TicketType<ChunkPos> TICKET = TicketType.create("airline:colony", Comparator.comparingLong(ChunkPos::toLong));
    /** Distance 2, as MineColonies' own: the ticket's chunk is entity-ticking (see the class's notes). */
    private static final int DISTANCE = 2;
    private static final int EVERY = 200;

    /** The chunks this mod gave tickets, per dimension (tickets are not saved: none are left after a restart). */
    private static final Map<ResourceKey<Level>, LongSet> TICKETED = new HashMap<>();
    /** The last look at each colony, "dimension|id". */
    private static final Map<String, Look> LOOKS = new HashMap<>();

    /** The colonies that are not loaded the default way (always): "dimension|id". */
    private final Map<String, Mode> modes = new HashMap<>();

    public static ColonyLoading get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(ColonyLoading::new, ColonyLoading::load), FILE);
    }

    private static String key(ResourceKey<Level> dimension, int colony) {
        return dimension.location() + "|" + colony;
    }

    public Mode mode(ResourceKey<Level> dimension, int colony) {
        return modes.getOrDefault(key(dimension, colony), Mode.ALWAYS);
    }

    public void set(ResourceKey<Level> dimension, int colony, Mode mode) {
        final String key = key(dimension, colony);
        final Mode was = mode == Mode.ALWAYS ? modes.remove(key) : modes.put(key, mode);
        if (was != (mode == Mode.ALWAYS ? null : mode)) setDirty();
    }

    /** A colony was deleted: a new colony with its id starts loaded the default way. */
    public void forget(ResourceKey<Level> dimension, int colony) {
        if (modes.remove(key(dimension, colony)) != null) setDirty();
        LOOKS.remove(key(dimension, colony));
    }

    /** The last look at a colony (before the first look: not loaded, no route). */
    public static Look look(ResourceKey<Level> dimension, int colony) {
        return LOOKS.getOrDefault(key(dimension, colony), new Look(Reason.NO_ROUTE, 0));
    }

    /** How many chunks this mod keeps loaded in a dimension. */
    public static int ticketed(ResourceKey<Level> dimension) {
        final LongSet set = TICKETED.get(dimension);
        return set == null ? 0 : set.size();
    }

    // ---- every tick ---------------------------------------------------------------------------------------

    public static void onServerTick(ServerTickEvent.Post event) {
        final MinecraftServer server = event.getServer();
        // A dimension with no player and no force-loaded chunk stops ticking entities and block entities after 300 ticks
        // (ServerLevel.tick); a region ticket does not count. Every tick, as the 300 are near the look's 200.
        for (final ServerLevel level : server.getAllLevels()) if (ticketed(level.dimension()) > 0) level.resetEmptyTime();
        if (server.getTickCount() % EVERY != 71) return;
        final ColonyLoading loading = get(server);
        final Timetable timetable = Timetable.get(server);
        for (final ServerLevel level : server.getAllLevels()) {
            final LongSet wanted = new LongOpenHashSet();
            for (final IColony colony : IColonyManager.getInstance().getColonies(level)) {
                final Reason reason = reason(level, loading, timetable, colony);
                LongSet chunks = null;
                if (reason == Reason.LOADED) {
                    chunks = chunksOf(level, colony);
                    wanted.addAll(chunks);
                }
                LOOKS.put(key(level.dimension(), colony.getID()), new Look(reason, chunks == null ? 0 : chunks.size()));
            }
            apply(level, wanted);
        }
    }

    /** Whether a colony is to be loaded now, or why not. */
    private static Reason reason(ServerLevel level, ColonyLoading loading, Timetable timetable, IColony colony) {
        if (!ColonyRoutes.anyDrawn(level, colony.getID())) return Reason.NO_ROUTE;
        final Mode mode = loading.mode(level.dimension(), colony.getID());
        if (mode == Mode.NEVER) return Reason.OFF;
        if (colony.getPackageManager().getImportantColonyPlayers().isEmpty()) return Reason.NO_MANAGER;
        if (mode == Mode.VISITS && !visited(level, timetable, colony)) return Reason.NO_VISIT;
        return Reason.LOADED;
    }

    /** Whether an aircraft is flying to one of the colony's pads, or stands on one that is not its home. */
    private static boolean visited(ServerLevel level, Timetable timetable, IColony colony) {
        final Set<BlockPos> pads = new HashSet<>();
        for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values())
            if (building instanceof BuildingAirfield facility) pads.addAll(facility.pads());
        if (pads.isEmpty()) return false;
        final String dimension = level.dimension().location().toString();
        for (final Timetable.Entry entry : timetable.entries()) {
            if (!entry.dimension().equals(dimension)) continue;
            if (entry.flying() && entry.to() != null && pads.contains(entry.to())) return true;
            if (entry.at() != null && pads.contains(entry.at()) && !entry.at().equals(entry.home())) return true;
        }
        return false;
    }

    /** The chunks to keep loaded for a colony: every chunk it owns, and the chunks of its fields. */
    static LongSet chunksOf(ServerLevel level, IColony colony) {
        final LongSet out = new LongOpenHashSet();
        final int id = colony.getID();
        if (colony instanceof Colony own) {
            // The colony's list of the chunks it ever claimed; the owner is read from the world's claims (one place per chunk).
            for (final LongIterator it = own.getClaimData().keySet().iterator(); it.hasNext(); ) {
                final long pos = it.nextLong();
                final IChunkClaimData claim = IColonyManager.getInstance().getClaimData(level.dimension(), new ChunkPos(pos));
                if (claim != null && claim.getOwningColony() == id) out.add(pos);
            }
        }
        // Crops grow by random ticks, which only the ticket's own chunks get with nobody near.
        for (final IBuildingExtension extension : colony.getServerBuildingManager().getBuildingExtensions(e -> true)) {
            final BlockPos at = extension.getPosition();
            out.add(ChunkPos.asLong(at));
            if (extension instanceof FarmField farm) {
                final int west = (at.getX() - farm.getRadius(Direction.WEST)) >> 4, east = (at.getX() + farm.getRadius(Direction.EAST)) >> 4;
                final int north = (at.getZ() - farm.getRadius(Direction.NORTH)) >> 4, south = (at.getZ() + farm.getRadius(Direction.SOUTH)) >> 4;
                for (int x = west; x <= east; x++) for (int z = north; z <= south; z++) out.add(ChunkPos.asLong(x, z));
            } else if (extension instanceof PlantationField plantation) {
                for (final BlockPos work : plantation.getWorkingPositions()) out.add(ChunkPos.asLong(work));
            }
        }
        return out;
    }

    /** Gives tickets to the chunks newly wanted and takes them from those no longer wanted. */
    private static void apply(ServerLevel level, LongSet wanted) {
        final LongSet had = TICKETED.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet());
        for (final LongIterator it = had.iterator(); it.hasNext(); ) {
            final long pos = it.nextLong();
            if (wanted.contains(pos)) continue;
            final ChunkPos chunk = new ChunkPos(pos);
            // The form with forceTicks: a ticket is told apart by it, and the four-argument form would take nothing away
            // (as MineColonies' own removal does, which leaves its tickets until the server stops).
            level.getChunkSource().removeRegionTicket(TICKET, chunk, DISTANCE, chunk, true);
            it.remove();
        }
        for (final LongIterator it = wanted.iterator(); it.hasNext(); ) {
            final long pos = it.nextLong();
            if (!had.add(pos)) continue;
            final ChunkPos chunk = new ChunkPos(pos);
            level.getChunkSource().addRegionTicket(TICKET, chunk, DISTANCE, chunk, true);
        }
    }

    /** A new server (or world): no tickets of this mod are there any more, and nothing has been looked at. */
    public static void forgetTickets() {
        TICKETED.clear();
        LOOKS.clear();
    }

    /** For the checks: whether this mod keeps a chunk loaded. */
    public static boolean ticketedAt(ResourceKey<Level> dimension, ChunkPos chunk) {
        final LongSet set = TICKETED.get(dimension);
        return set != null && set.contains(chunk.toLong());
    }

    // ---- saving -------------------------------------------------------------------------------------------

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider provider) {
        final CompoundTag list = new CompoundTag();
        for (final Map.Entry<String, Mode> entry : modes.entrySet()) list.putString(entry.getKey(), entry.getValue().name());
        tag.put("modes", list);
        return tag;
    }

    private static ColonyLoading load(CompoundTag tag, HolderLookup.Provider provider) {
        final ColonyLoading loading = new ColonyLoading();
        final CompoundTag list = tag.getCompound("modes");
        for (final String key : list.getAllKeys()) loading.modes.put(key, Mode.valueOf(list.getString(key)));
        return loading;
    }

    /** The colonies of the dimension that a route is drawn to (the loading tab lists these). */
    public static List<IColony> routed(ServerLevel level) {
        return IColonyManager.getInstance().getColonies(level).stream().filter(c -> ColonyRoutes.anyDrawn(level, c.getID())).toList();
    }
}

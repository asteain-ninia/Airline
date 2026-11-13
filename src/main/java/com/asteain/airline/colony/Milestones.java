package com.asteain.airline.colony;

import com.asteain.airline.Airline;
import com.asteain.airline.flight.AircraftBlockEntity;
import com.asteain.airline.flight.Cargo;
import com.asteain.airline.flight.Flights;
import com.asteain.airline.route.ColonyRoutes;
import com.asteain.airline.route.Facility;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.permissions.IPermissions;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What each colony has reached with its air routes, shown to its owner and officers as advancements (a branch of
 * MineColonies' "production" tree: the description of each tells what to do next).
 *
 * <p>An advancement belongs to a player, what was reached belongs to a colony; so the two are kept apart. What a
 * colony has reached is written down here, per colony, and stays (also when the airfield is taken down again). Most of it
 * is read from how the colony stands now and then (an airfield built, an aircraft at home, a drawn route open, an
 * aircraft on another colony's pad): a colony that had all that before this was written, and one whose aircraft was
 * finished while nobody looked, get it all the same. Only what leaves no trace is told from where it happens
 * ({@link #reached}: goods delivered, a rescue, a climb given up).</p>
 *
 * <p>Giving it to players is the other half: every owner and officer of the colony who is in the game gets the
 * advancements of what the colony has reached, now and then (so one who comes in later, or is made an officer later, gets
 * them then). The advancements themselves can be reached by nothing else (their one criterion is "impossible").</p>
 */
public final class Milestones extends SavedData {
    private static final String FILE = Airline.MOD_ID + "_milestones";
    /** The one criterion of every advancement. */
    public static final String CRITERION = "done";
    /** How often colonies are looked at and players given what is theirs (ticks). */
    private static final int EVERY = 100;

    /** Everything a colony can reach; each is the advancement {@code airline:airline/<key>}. */
    public static final List<String> KEYS = List.of("airfield", "aircraft", "route", "arrival", "delivery", "round",
            "medium_airfield", "stratus", "anchorage", "large_airfield", "oonagi", "rescue", "too_high");

    /** "dimension|colony" to what that colony has reached. */
    private final Map<String, Set<String>> reached = new TreeMap<>();

    public static Milestones get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(Milestones::new, Milestones::load), FILE);
    }

    public static ResourceLocation advancement(String key) {
        return ResourceLocation.fromNamespaceAndPath(Airline.MOD_ID, Airline.MOD_ID + "/" + key);
    }

    private static String place(ServerLevel level, int colony) {
        return level.dimension().location() + "|" + colony;
    }

    /** A colony has reached this (told from where it happens, or seen in {@link #look}). */
    public static void reached(ServerLevel level, int colony, String key) {
        if (colony <= 0 || !KEYS.contains(key)) return;
        final Milestones all = get(level.getServer());
        if (all.reached.computeIfAbsent(place(level, colony), k -> new TreeSet<>()).add(key)) all.setDirty();
    }

    /** What a colony has reached so far. */
    public static Set<String> of(ServerLevel level, int colony) {
        return Set.copyOf(get(level.getServer()).reached.getOrDefault(place(level, colony), Set.of()));
    }

    /** A colony is gone: nothing is kept of it. */
    public static void forget(ServerLevel level, int colony) {
        final Milestones all = get(level.getServer());
        if (all.reached.remove(place(level, colony)) != null) all.setDirty();
    }

    /** Reads off how the colonies of this level stand what they have reached. */
    public static void look(ServerLevel level) {
        final List<IColony> colonies = IColonyManager.getInstance().getColonies(level);
        for (final IColony colony : colonies) {
            final int id = colony.getID();
            final Set<String> has = of(level, id);
            for (final IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
                if (!(building instanceof BuildingAirfield airfield) || building.getBuildingLevel() < 1) continue;
                reached(level, id, switch (airfield.facility()) {
                    case SMALL_AIRFIELD -> "airfield";
                    case MEDIUM_AIRFIELD -> "medium_airfield";
                    case LARGE_AIRFIELD -> "large_airfield";
                    case ANCHORAGE -> "anchorage";
                });
                // (A colony that began with a larger airfield has an airfield too.)
                if (airfield.facility() != Facility.ANCHORAGE) reached(level, id, "airfield");
            }
            if (!has.contains("route")) {
                for (final IColony other : colonies) {
                    if (other.getID() == id || !ColonyRoutes.drawn(level, id, other.getID())) continue;
                    if (ColonyRoutes.status(level, id, other.getID()).stream().anyMatch(ColonyRoutes.ClassStatus::open)) reached(level, id, "route");
                }
            }
        }
        // The aircraft that are loaded: whose they are, and where they stand.
        for (final AircraftBlockEntity aircraft : Flights.aircraft(level)) {
            final BuildingAirfield home = Cargo.airfieldAt(level, aircraft.home);
            if (home == null) continue;
            final int id = home.getColony().getID();
            reached(level, id, "aircraft");
            reached(level, id, aircraft.type);
            final BuildingAirfield here = aircraft.at == null || aircraft.at.equals(aircraft.home) ? null : Cargo.airfieldAt(level, aircraft.at);
            if (here == null || here.getColony().getID() == id) continue;
            reached(level, id, "arrival");
            // (On a round the second colony called at is the one at 1.)
            if (aircraft.stops.size() >= 2 && aircraft.stopAt >= 1) reached(level, id, "round");
        }
    }

    /** Gives a player the advancements of what a colony has reached; returns how many were new to the player. */
    public static int give(ServerPlayer player, ServerLevel level, int colony) {
        int given = 0;
        for (final String key : of(level, colony)) {
            final AdvancementHolder holder = player.server.getAdvancements().get(advancement(key));
            if (holder != null && !player.getAdvancements().getOrStartProgress(holder).isDone() && player.getAdvancements().award(holder, CRITERION)) given++;
        }
        return given;
    }

    /** Every owner and officer of a colony who is in the game. */
    private static void giveAll(ServerLevel level, IColony colony) {
        if (of(level, colony.getID()).isEmpty()) return;
        final IPermissions permissions = colony.getPermissions();
        for (final ColonyPlayer member : permissions.getPlayersByRank(Set.of(permissions.getRankOwner(), permissions.getRankOfficer()))) {
            final ServerPlayer player = level.getServer().getPlayerList().getPlayer(member.getID());
            if (player != null) give(player, level, colony.getID());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        final MinecraftServer server = event.getServer();
        if (server.getTickCount() % EVERY != 0 || server.getPlayerList().getPlayerCount() == 0) return;
        for (final ServerLevel level : server.getAllLevels()) {
            final List<IColony> colonies = IColonyManager.getInstance().getColonies(level);
            if (colonies.isEmpty()) continue;
            look(level);
            for (final IColony colony : colonies) giveAll(level, colony);
        }
    }

    // ---- saving -------------------------------------------------------------------------------------------------

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider provider) {
        final CompoundTag colonies = new CompoundTag();
        reached.forEach((place, keys) -> {
            final ListTag list = new ListTag();
            keys.forEach(key -> list.add(StringTag.valueOf(key)));
            colonies.put(place, list);
        });
        tag.put("colonies", colonies);
        return tag;
    }

    private static Milestones load(CompoundTag tag, HolderLookup.Provider provider) {
        final Milestones all = new Milestones();
        final CompoundTag colonies = tag.getCompound("colonies");
        for (final String place : colonies.getAllKeys()) {
            final Set<String> keys = new TreeSet<>();
            for (final Tag key : colonies.getList(place, Tag.TAG_STRING)) keys.add(key.getAsString());
            all.reached.put(place, keys);
        }
        return all;
    }
}

package com.asteain.airline.flight;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One aircraft design as data: every block, where the devices are that the autopilot works (the same ones a player can
 * work by hand), where the pilot sits, how much room it needs, and the numbers its handling was measured with.
 * Positions are relative to the aircraft's own block (0, 0, 0), which is the middle block of the deck; +x is the nose,
 * -z the left side.
 *
 * <p>The autopilot knows nothing about how a design is driven. It asks for one of a few manoeuvres ({@link Drive}), and
 * the design says which value each of its drive levers gets for that manoeuvre; it holds the height with the levers of
 * the burners, all set alike. So a design is free in how many engines, propellers and levers it has and where they are.</p>
 *
 * <p>More designs can be added to {@link #ALL}; nothing else in the mod knows the shape of an aircraft. Every design has
 * to fit the outline the air network is verified for and the airfields are built for ({@link #fits}).</p>
 */
public final class AircraftType {
    /**
     * What the autopilot can ask of the drives. Left and right are turns on the spot, seen from above with the nose ahead.
     * The slow ones are for the last block and the last degrees: a design that is fast has to be able to be gentle as
     * well. A design that names none gets its ordinary manoeuvres in their place.
     */
    public enum Drive {
        OFF, AHEAD, ASTERN, LEFT, RIGHT, AHEAD_LEFT, AHEAD_RIGHT, AHEAD_SLOW, ASTERN_SLOW, LEFT_SLOW, RIGHT_SLOW;

        /** The ordinary manoeuvre a slow one stands in for; itself for the others. */
        public Drive ordinary() {
            return switch (this) {
                case AHEAD_SLOW -> AHEAD;
                case ASTERN_SLOW -> ASTERN;
                case LEFT_SLOW -> LEFT;
                case RIGHT_SLOW -> RIGHT;
                default -> this;
            };
        }
    }

    public final String name;
    /**
     * The size class of the design: where it may berth, which lines it may fly, which
     * airfields build it. From the file's {@code "class"} ("small", "medium", "large"); small when it says nothing.
     */
    public com.asteain.airline.route.ShipClass shipClass = com.asteain.airline.route.ShipClass.SMALL;
    /** Block states in the text form of commands ("create:shaft[axis=x]"). The aircraft's own block is not in this map. */
    public final Map<BlockPos, String> parts = new LinkedHashMap<>();
    /**
     * The materials of the parts that are made of others (Domum Ornamentum's blocks, such as the pillars of the oonagi):
     * a picture's slot to the block it is made of, as Domum Ornamentum keeps it ("textureData"). In a design file
     * after the state: {@code "domum_ornamentum:squarepillar[column=pillar_base]|minecraft:block/oak_planks=minecraft:spruce_log"}
     * (several slots apart with ";"), the way the airfields' blueprint tools write them.
     */
    public final Map<BlockPos, Map<String, String>> materials = new LinkedHashMap<>();

    /** The materials of a part as Domum Ornamentum keeps them in its block entity; null for a part that is not made of others. */
    @org.jetbrains.annotations.Nullable
    public net.minecraft.nbt.CompoundTag materialTag(BlockPos part) {
        final Map<String, String> made = materials.get(part);
        if (made == null) return null;
        final net.minecraft.nbt.CompoundTag texture = new net.minecraft.nbt.CompoundTag();
        for (final Map.Entry<String, String> slot : made.entrySet()) texture.putString(slot.getKey(), slot.getValue());
        final net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.put("textureData", texture);
        return tag;
    }

    /**
     * What a part is put in with: its block's item; for a part made of others, Domum Ornamentum's item made of the design's
     * materials (a pillar of spruce logs, not just any pillar).
     */
    public net.minecraft.world.item.ItemStack partItem(BlockPos part, net.minecraft.world.level.block.state.BlockState state) {
        final net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(state.getBlock().asItem());
        final net.minecraft.nbt.CompoundTag made = materialTag(part);
        if (made != null && !stack.isEmpty())
            com.ldtteam.domumornamentum.client.model.data.MaterialTextureData.deserializeFromNBT(made.getCompound("textureData")).writeToItemStack(stack);
        return stack;
    }

    /** The key a lacking part is counted under: the block's name, and for a part made of others its materials after a bar. */
    public String partKey(BlockPos part, net.minecraft.world.level.block.state.BlockState state) {
        final String block = state.getBlock().builtInRegistryHolder().key().location().toString();
        final Map<String, String> made = materials.get(part);
        if (made == null) return block;
        final StringBuilder key = new StringBuilder(block).append('|');
        made.forEach((slot, material) -> key.append(key.charAt(key.length() - 1) == '|' ? "" : ";").append(slot).append('=').append(material));
        return key.toString();
    }

    /** Whether a stack will do for a part: the same item, and for a part made of others the same materials. */
    public static boolean fits(net.minecraft.world.item.ItemStack have, net.minecraft.world.item.ItemStack need) {
        if (!have.is(need.getItem())) return false;
        final com.ldtteam.domumornamentum.client.model.data.MaterialTextureData wanted = com.ldtteam.domumornamentum.client.model.data.MaterialTextureData.readFromItemStack(need);
        return wanted == null || wanted.isEmpty() || wanted.equals(com.ldtteam.domumornamentum.client.model.data.MaterialTextureData.readFromItemStack(have));
    }

    /**
     * The item a lacking part's key stands for (see {@link #partKey}); empty for a block that has none. A key that names no
     * block names the item itself (what puts in a block that has no item of its own: the mechanical belt for a belt).
     */
    public static net.minecraft.world.item.ItemStack keyItem(String key) {
        final int bar = key.indexOf('|');
        final net.minecraft.resources.ResourceLocation name = net.minecraft.resources.ResourceLocation.parse(bar < 0 ? key : key.substring(0, bar));
        if (bar < 0 && !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(name)) return new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(name));
        final net.minecraft.world.level.block.Block block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(name);
        final net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(block.asItem());
        if (bar < 0 || stack.isEmpty()) return stack;
        final net.minecraft.nbt.CompoundTag texture = new net.minecraft.nbt.CompoundTag();
        for (final String slot : key.substring(bar + 1).split(";")) {
            final int is = slot.indexOf('=');
            if (is > 0) texture.putString(slot.substring(0, is), slot.substring(is + 1));
        }
        com.ldtteam.domumornamentum.client.model.data.MaterialTextureData.deserializeFromNBT(texture).writeToItemStack(stack);
        return stack;
    }

    /** Gives a part that was just put up the materials the design has for it (nothing for any other part). */
    public void applyMaterials(net.minecraft.world.level.Level level, BlockPos part, BlockPos at) {
        final net.minecraft.nbt.CompoundTag made = materialTag(part);
        final net.minecraft.world.level.block.entity.BlockEntity entity = made == null ? null : level.getBlockEntity(at);
        if (entity == null) return;
        final net.minecraft.nbt.CompoundTag tag = entity.saveWithoutMetadata(level.registryAccess());
        tag.merge(made);
        entity.loadWithComponents(tag, level.registryAccess());
        entity.setChanged();
        level.sendBlockUpdated(at, level.getBlockState(at), level.getBlockState(at), 3);
    }

    /**
     * How far the deck reaches to either side of the aircraft's own block (the widest of its blocks at the deck's height):
     * at an anchorage the aircraft is held so that this edge lies against the pier, where the pilot steps across.
     */
    public int deckReach() {
        int reach = 0;
        for (final BlockPos part : parts.keySet()) if (part.getY() == 0) reach = Math.max(reach, Math.abs(part.getZ()));
        return Math.min(reach, shipClass.halfWidth);
    }
    public BlockPos seat;
    /** The burners, the lever beside each (the height is held with these levers, all set alike), and the setting of each burner's own dial. */
    public BlockPos[] burners = {}, burnerLevers = {};
    public int[] burnerValues = {};
    /** The hold: containers that carry the cargo (barrels, or MineColonies racks, as in the stratus and the oonagi). */
    public final List<BlockPos> cargo = new ArrayList<>();
    /** Places on the deck where somebody can stand to work the hold (the block the feet are in). */
    public final List<BlockPos> access = new ArrayList<>();
    /**
     * Seats for passengers: players sit down on them while the
     * aircraft stands on a pad and ride along; flights do not wait for them. Kept away from where the pilot walks (a pilot
     * that is sat down on one is taken off it again). Optional; none for most designs.
     */
    public final List<BlockPos> passengers = new ArrayList<>();
    /**
     * The connectors on the sides of the hull and the lever beside each (at an anchorage the aircraft is joined to the
     * pier's connector, which pulls it so that its deck lies right against the pier). The
     * key is the side: "port" to the left looking ahead (toward -z of the ship), "starboard" to the right. Optional.
     */
    public final Map<String, Dock> docks = new LinkedHashMap<>();

    public record Dock(BlockPos connector, BlockPos lever) {}

    /** The engines: they burn out of the aircraft's tank. */
    public BlockPos[] engines = {};
    /** The levers of the drives, and for every manoeuvre the value (0 to 15) each of them gets. */
    public BlockPos[] driveLevers = {};
    public final int[][] drive = new int[Drive.values().length][];
    /**
     * Which of the drive levers are throttles: levers the autopilot moves a few steps at a time instead of setting them
     * at once ({@link #throttleStep} steps for every decision), and closes before any other drive lever is changed. A
     * ship under a balloon that gets all of a strong drive's push at once, or loses it at once, pitches over. Null: none.
     */
    @Nullable public boolean[] throttle;

    // ---- handling, as measured (10 ticks between two looks at the ship) ----
    /** Ticks between two decisions. Create breaks parts that are switched too often; never go below 10. */
    public int period = 10;
    /** Burner lever value around which the height is held, and the lever value while parked. */
    public double hoverLever = 10.5;
    public int parkedLever = 10;
    public double heightGain = 1.0, heightIntegral = 0.003, heightDamping = 4.0;
    /**
     * The drives are switched off this far before a point: stopDistance + speed x coastSeconds. Measured: with the drives
     * off the ship coasts about 3.1 blocks from 1.8 blocks per second.
     */
    public double stopDistance = 0.3, coastSeconds = 1.7;
    /**
     * A fast design is stopped with its drives astern: inside stopDistance + speed x brakeSeconds of a point the drives go
     * astern until the speed is down to brakeBelow, then off. 0: the design coasts to rest, as slow ones do.
     */
    public double brakeSeconds = 0.0, brakeBelow = 0.6;
    /**
     * What the slow manoeuvres settle at (blocks per second; degrees per second); 0: the design has none of its own.
     * Within creepWithin blocks of the end of a leg, nearly at rest, short slow pushes take the place of the full drive;
     * heading errors of less than fineTurnBelow degrees are closed with the slow turn. 0: never.
     */
    public double slowSpeed = 0.0, slowTurnRate = 0.0, creepWithin = 0.0, fineTurnBelow = 0.0;
    /** Blocks per second the height target is raised when climbing to the line; 0: set to the line's height at once. */
    public double climbRate = 0.0;
    /** Steps a throttle lever is moved for every decision (see {@link #throttle}); 0: throttles are set at once like the other levers. */
    public int throttleStep = 2;
    /** Seconds ahead the nose is predicted when steering; heading errors (degrees) above which one side, or both against each other, are used. */
    public double leadSeconds = 1.5, smallError = 5.0, bigError = 30.0;
    /** Degrees of heading correction per block off the line, and the most it leans toward the line. */
    public double leanPerBlock = 12.0, maxLean = 35.0;
    /**
     * A fast design keeps its heading under way with short pushes of the gentle turn (ahead_left, ahead_right) around
     * going ahead: degrees per second the gentle turn makes of a push at cruising speed, seconds the turning carries on
     * after it, and the heading error that is left alone. 0: the design is steered as the first ones were (one side of
     * the drive for a small error, a turn on the spot for a large one).
     */
    public double gentleTurnRate = 0.0, gentleLead = 1.0, cruiseDeadband = 1.5;
    /** Turning on the spot: seconds the turning takes to die away, ticks of push per degree, and the error that is left alone. */
    public double turnCoastSeconds = 1.5, turnTicksPerDegree = 1.1, turnDeadband = 1.0;
    /** Before landing the ship is placed over the middle of the pad to within this many blocks, along each of two axes. */
    public double placeWithin = 0.2;
    /** Blocks per second the height target is lowered for the last blocks of a landing ({@link #slowDescentWithin}). */
    public double descentRate = 0.4;
    /**
     * Blocks per second the height target is lowered higher up: while landing until it is {@link #slowDescentWithin} blocks
     * above where the aircraft comes to rest, and over a point down to a lower line (at the slow rate all the way, the
     * way down took 40 seconds of a short flight of koeda's; the last blocks stay slow, so that it is put down as softly
     * and as exactly).
     */
    public double fastDescentRate = 0.8, slowDescentWithin = 3.0;
    /** Notches taken off the lever that holds the height for the first part of a landing; 0: lower the height target as usual. */
    public int dropDrop = 0;
    /** Blocks to leave for the slow descent, and seconds of downward travel allowed for while the hot air comes back. */
    public double dropUntil = 2.0, dropLeadSeconds = 3.0;
    /** Average blocks per second with the lever held down, for the plans of flights. */
    public double dropSpeed = 1.0;
    /**
     * 1: the throttle levers are moved a few steps at a time only into and out of the manoeuvres under way (ahead,
     * astern, the gentle turns); a turn on the spot and a slow push set them at once (in the stratus and the oonagi the
     * throttle levers do the turns and the slow pushes as well, which in other designs a lever of their own sets at once;
     * moved step by step, every short push lasted a decision too long and the aircraft was never placed). 0: always.
     */
    public int throttleCruiseOnly = 0;
    /** Top speed (blocks per second), for looking ahead. */
    public double topSpeed = 1.9;
    /** Seconds a flight takes besides the way itself: climbing to the line, being placed over the pad, going down. */
    public double groundSeconds = 90.0;
    /**
     * For the plans aircraft keep clear of each other with: how fast the design climbs to the line (blocks per second,
     * all told), the seconds a point of the route costs it besides the way at top speed (getting under way, stopping,
     * turning into the next line), and the seconds it takes to be placed over a pad.
     */
    public double climbSpeed = 0.25, pointSeconds = 15.0, alignSeconds = 25.0;
    /**
     * Sable's air pressure (1 at the sea) where the design was measured hovering on the test bench: its burners' dials are
     * turned up by as much as the air is thinner than this ({@link Craft#dialToAir}). NaN: not measured, the dials stay.
     */
    public double benchAir = Double.NaN;
    /**
     * The thinnest air in which the burners at full lever, their dials turned up as far as they go, just carry the aircraft:
     * {@link #benchAir} x the hot air it hovered with / the most hot air it can get (the smaller of its balloon's room and
     * what its burners give at most). Lift goes with the pressure, so higher up than where the pressure is this (and a
     * margin: {@link #AIR_MARGIN}) it cannot climb (an airfield may lie higher than an aircraft's ceiling).
     * Measured by the test bench; NaN: not measured (a design under trial), no ceiling is known.
     */
    public double thinnestAir = Double.NaN;

    /** The most a burner's dial goes to (Aeronautics' setting hot_air_burner_max, as it comes). */
    public static final int BURNER_MOST = 500;
    /** The ceiling leaves this much of the full lever's lift unused: enough over the weight to climb to it and keep there. */
    public static final double AIR_MARGIN = 0.9;

    /**
     * The thinnest air every design of a class can still climb in (with the margin); NaN when no design of the class was
     * measured. Lines higher up than where the air is this thin are not flown by the class.
     */
    public static double thinnestAirFor(com.asteain.airline.route.ShipClass ship) {
        double worst = Double.NaN;
        for (final AircraftType type : ALL.values()) {
            if (type.shipClass != ship || Double.isNaN(type.thinnestAir)) continue;
            final double need = type.thinnestAir / AIR_MARGIN;
            if (Double.isNaN(worst) || need > worst) worst = need;
        }
        return worst;
    }

    private AircraftType(String name) {
        this.name = name;
    }

    private void manoeuvre(Drive which, int... values) {
        drive[which.ordinal()] = values;
    }

    /** Slow manoeuvres the design does not name are its ordinary ones. */
    private void gentleAsOrdinary() {
        for (final Drive which : Drive.values()) if (drive[which.ordinal()] == null) drive[which.ordinal()] = drive[which.ordinary().ordinal()];
    }

    /**
     * For the test bench only: a larger outline for the designs of this run, as "ahead x astern x half width x height"
     * (blocks from the aircraft's own block toward the nose and toward the tail, to either side, and layers; "5x7x4x12").
     * A design that needs it can be measured, but not put into the mod as it is: the pads and the tubes are made for the
     * outline above.
     */
    public static final String TRIAL_OUTLINE_PROPERTY = "airline.trialOutline";

    /** What is wrong with the design; null when it is complete and fits the outline. */
    @Nullable
    private String fault() {
        if (seat == null || !String.valueOf(parts.get(seat)).contains("_seat")) return "no seat at its place";
        if (burners.length == 0 || burnerLevers.length != burners.length || burnerValues.length != burners.length) return "no burner, or not one lever and one dial value for each";
        if (cargo.isEmpty()) return "no hold";
        if (access.isEmpty()) return "no place to stand at the hold";
        if (engines.length == 0) return "no engine";
        if (driveLevers.length == 0) return "no drive lever";
        for (final BlockPos at : burners) if (!String.valueOf(parts.get(at)).startsWith("aeronautics:adjustable_burner")) return "no burner at " + at.toShortString();
        for (final BlockPos at : engines) if (!String.valueOf(parts.get(at)).contains("portable_engine")) return "no engine at " + at.toShortString();
        for (final BlockPos at : cargo) {
            final String part = String.valueOf(parts.get(at));
            if (!part.startsWith("minecraft:barrel") && !part.startsWith("minecolonies:blockminecoloniesrack")) return "no barrel or rack at " + at.toShortString();
        }
        final List<BlockPos> levers = new ArrayList<>(List.of(burnerLevers));
        levers.addAll(List.of(driveLevers));
        // The burners' levers hold the height step by step: throttle levers. A drive lever may be a plain lever when it is
        // only ever on or off (0 or 15) and is no throttle (a throttle lever is not needed there).
        for (final BlockPos at : burnerLevers) if (!String.valueOf(parts.get(at)).startsWith("simulated:throttle_lever")) return "no throttle lever at " + at.toShortString();
        for (int i = 0; i < driveLevers.length; i++) {
            final String part = String.valueOf(parts.get(driveLevers[i]));
            if (part.startsWith("simulated:throttle_lever")) continue;
            if (!part.startsWith("minecraft:lever")) return "no lever at " + driveLevers[i].toShortString();
            if (throttle != null && throttle[i]) return "the plain lever at " + driveLevers[i].toShortString() + " is a throttle (throttles are throttle levers)";
            for (final int[] values : drive) if (values != null && values[i] != 0 && values[i] != 15) return "the plain lever at " + driveLevers[i].toShortString() + " is set to " + values[i] + " (a plain lever is only on or off)";
        }
        if (new java.util.HashSet<>(levers).size() != levers.size()) return "a lever is named twice";
        for (final Map.Entry<String, Dock> dock : docks.entrySet()) {
            if (!dock.getKey().equals("port") && !dock.getKey().equals("starboard") && !dock.getKey().equals("bottom")) return "a connector is on the side '" + dock.getKey() + "' (port, starboard or bottom)";
            if (!String.valueOf(parts.get(dock.getValue().connector())).startsWith("simulated:docking_connector")) return "no connector at " + dock.getValue().connector().toShortString();
            if (dock.getKey().equals("bottom") && !String.valueOf(parts.get(dock.getValue().connector())).contains("facing=down")) return "the bottom connector at " + dock.getValue().connector().toShortString() + " does not face down";
            if (!String.valueOf(parts.get(dock.getValue().lever())).startsWith("simulated:throttle_lever") && !String.valueOf(parts.get(dock.getValue().lever())).startsWith("minecraft:lever"))
                return "no lever at " + dock.getValue().lever().toShortString();
            if (levers.contains(dock.getValue().lever())) return "the lever of a connector is a lever of the burners or the drives";
        }
        for (final Drive which : Drive.values()) {
            final int[] values = drive[which.ordinal()];
            if (values == null || values.length != driveLevers.length) return "the manoeuvre " + which + " does not say what every drive lever gets";
            for (final int value : values) if (value < 0 || value > 15) return "a lever value of the manoeuvre " + which + " is not between 0 and 15";
        }
        int ahead = shipClass.halfLength, astern = shipClass.halfLength, half = shipClass.halfWidth, height = shipClass.height;
        final String[] wider = System.getProperty(TRIAL_OUTLINE_PROPERTY, "").split("x");
        if (wider.length == 4) {
            try {
                ahead = Integer.parseInt(wider[0].trim());
                astern = Integer.parseInt(wider[1].trim());
                half = Integer.parseInt(wider[2].trim());
                height = Integer.parseInt(wider[3].trim());
            } catch (NumberFormatException e) {
                return "the outline to try out is not four numbers";
            }
        }
        for (final BlockPos part : parts.keySet()) {
            if (part.getX() > ahead || part.getX() < -astern || Math.abs(part.getZ()) > half || part.getY() < 0 || part.getY() >= height) return "the block at " + part.toShortString() + " is outside the outline";
        }
        final BlockPos apart = apart();
        if (apart != null) return "the block at " + apart.toShortString() + " does not touch the rest by a face or an edge (it would fall off as a ship of its own)";
        return null;
    }

    /**
     * A block that is not joined to the aircraft's own block through blocks that touch by a face or an edge; null when all
     * are. Sable keeps a ship together only so (any block that is not air joins, a corner does not): a few ticks after
     * the ship is made, every piece that hangs on nothing but air or a corner is split off as a ship of its own and falls.
     */
    @Nullable
    private BlockPos apart() {
        final java.util.Set<BlockPos> seen = new java.util.HashSet<>(), all = new java.util.HashSet<>(parts.keySet());
        all.add(BlockPos.ZERO);
        final java.util.ArrayDeque<BlockPos> next = new java.util.ArrayDeque<>(List.of(BlockPos.ZERO));
        seen.add(BlockPos.ZERO);
        while (!next.isEmpty()) {
            final BlockPos at = next.poll();
            for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
                final int away = Math.abs(x) + Math.abs(y) + Math.abs(z);
                if (away == 0 || away == 3) continue;
                final BlockPos near = at.offset(x, y, z);
                if (all.contains(near) && seen.add(near)) next.add(near);
            }
        }
        return parts.keySet().stream().filter(part -> !seen.contains(part)).min(java.util.Comparator.<BlockPos>comparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX).thenComparingInt(BlockPos::getZ)).orElse(null);
    }

    private static BlockPos pos(JsonElement element) {
        final JsonArray a = element.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    private void readBlocks(JsonObject file) {
        parts.clear();
        materials.clear();
        for (final JsonElement each : file.getAsJsonArray("blocks")) {
            final JsonArray block = each.getAsJsonArray();
            final BlockPos at = pos(block);
            if (at.equals(BlockPos.ZERO)) continue;
            final String text = block.get(3).getAsString();
            final int bar = text.indexOf('|');
            parts.put(at, bar < 0 ? text : text.substring(0, bar));
            if (bar < 0) continue;
            final Map<String, String> made = new LinkedHashMap<>();
            for (final String slot : text.substring(bar + 1).split(";")) {
                final int is = slot.indexOf('=');
                if (is > 0) made.put(slot.substring(0, is), slot.substring(is + 1));
            }
            materials.put(at, made);
        }
    }

    private void readHandling(JsonObject file) throws ReflectiveOperationException {
        if (!file.has("handling")) return;
        for (final Map.Entry<String, JsonElement> number : file.getAsJsonObject("handling").entrySet()) {
            final java.lang.reflect.Field field = AircraftType.class.getField(number.getKey());
            if (field.getType() == int.class) field.setInt(this, number.getValue().getAsInt());
            else field.setDouble(this, number.getValue().getAsDouble());
        }
    }

    /**
     * A design from a file ("format": 2; the hulls around the machinery made in code went with the prototype):
     * {@code "blocks": [[x, y, z, "state"], ...]} with every block of the aircraft except its own block, and where its
     * devices are and how it is driven:
     * {@code "seat": [x, y, z]}, {@code "cargo": [[x, y, z], ...]} (barrels), {@code "access": [[x, y, z], ...]},
     * {@code "burners": [{"at": [x, y, z], "lever": [x, y, z], "value": 80}, ...]}, {@code "engines": [[x, y, z], ...]},
     * {@code "levers": {"name": [x, y, z], ...}} (the levers of the drives) and
     * {@code "drive": {"ahead": {"name": 15, ...}, "astern": ..., "left": ..., "right": ..., "ahead_left": ..., "ahead_right": ...}}
     * (for each manoeuvre the levers that are not at 0; "ahead_slow", "astern_slow", "left_slow" and "right_slow" may be
     * named as well, and "off" when the drives are off with a lever at something else than 0), and optionally
     * {@code "throttles": ["name", ...]}: the drive levers that are moved a few steps at a time.
     *
     * <p>It may carry {@code "handling": {"topSpeed": 2.1, ...}}: numbers that were measured with this design.</p>
     */
    public static AircraftType read(String name, java.io.Reader json) throws IOException {
        try {
            final JsonObject file = com.google.gson.JsonParser.parseReader(json).getAsJsonObject();
            if (!file.has("format") || file.get("format").getAsInt() != 2) throw new IOException("not a design file of format 2");
            final AircraftType t = new AircraftType(name);
            if (file.has("class")) t.shipClass = com.asteain.airline.route.ShipClass.of(file.get("class").getAsString());
            // A design of its own climbs to the line with its target raised two blocks a second (at one, the climb took
            // 15 seconds of a short flight); a design's own number goes first.
            t.climbRate = 2.0;
            t.readBlocks(file);
            t.seat = pos(file.get("seat"));
            for (final JsonElement each : file.getAsJsonArray("cargo")) t.cargo.add(pos(each));
            for (final JsonElement each : file.getAsJsonArray("access")) t.access.add(pos(each));
            if (file.has("passengers")) for (final JsonElement each : file.getAsJsonArray("passengers")) t.passengers.add(pos(each));
            if (file.has("docks")) {
                for (final Map.Entry<String, JsonElement> dock : file.getAsJsonObject("docks").entrySet()) {
                    final JsonObject one = dock.getValue().getAsJsonObject();
                    t.docks.put(dock.getKey(), new Dock(pos(one.get("connector")), pos(one.get("lever"))));
                }
            }
            final JsonArray burners = file.getAsJsonArray("burners");
            t.burners = new BlockPos[burners.size()];
            t.burnerLevers = new BlockPos[burners.size()];
            t.burnerValues = new int[burners.size()];
            for (int i = 0; i < burners.size(); i++) {
                final JsonObject burner = burners.get(i).getAsJsonObject();
                t.burners[i] = pos(burner.get("at"));
                t.burnerLevers[i] = pos(burner.get("lever"));
                t.burnerValues[i] = burner.get("value").getAsInt();
            }
            final JsonArray engines = file.getAsJsonArray("engines");
            t.engines = new BlockPos[engines.size()];
            for (int i = 0; i < engines.size(); i++) t.engines[i] = pos(engines.get(i));
            final List<String> names = new ArrayList<>(file.getAsJsonObject("levers").keySet());
            t.driveLevers = new BlockPos[names.size()];
            for (int i = 0; i < names.size(); i++) t.driveLevers[i] = pos(file.getAsJsonObject("levers").get(names.get(i)));
            final JsonObject drive = file.getAsJsonObject("drive");
            for (final Drive which : Drive.values()) {
                final String key = which.name().toLowerCase(java.util.Locale.ROOT);
                if (!drive.has(key) && which == Drive.OFF) {
                    // Not named: with the drives off every lever is at 0.
                    t.manoeuvre(Drive.OFF, new int[names.size()]);
                    continue;
                }
                if (!drive.has(key) && which.ordinary() != which) continue;
                if (!drive.has(key)) throw new IOException("the manoeuvre '" + key + "' is missing");
                final int[] values = new int[names.size()];
                for (final Map.Entry<String, JsonElement> lever : drive.getAsJsonObject(key).entrySet()) {
                    final int index = names.indexOf(lever.getKey());
                    if (index < 0) throw new IOException("the manoeuvre '" + key + "' names the lever '" + lever.getKey() + "', which is not among the levers");
                    values[index] = lever.getValue().getAsInt();
                }
                t.manoeuvre(which, values);
            }
            t.gentleAsOrdinary();
            if (file.has("throttles")) {
                t.throttle = new boolean[names.size()];
                for (final JsonElement each : file.getAsJsonArray("throttles")) {
                    final int index = names.indexOf(each.getAsString());
                    if (index < 0) throw new IOException("the throttle '" + each.getAsString() + "' is not among the levers");
                    t.throttle[index] = true;
                }
            }
            t.readHandling(file);
            final String fault = t.fault();
            if (fault != null) throw new IOException(fault);
            return t;
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IOException(e.toString(), e);
        }
    }

    /** The design of that name out of the jar ({@code airline_aircraft/<name>.json}); null (and a line in the log) when it cannot be read. */
    @Nullable
    private static AircraftType bundled(String name) {
        try (java.io.InputStream in = AircraftType.class.getResourceAsStream("/airline_aircraft/" + name + ".json")) {
            if (in == null) throw new IOException("no such file in the jar");
            final AircraftType type = read(name, new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            // A design of the mod has its ceiling measured (a design under trial may not have it yet).
            if (Double.isNaN(type.thinnestAir) || Double.isNaN(type.benchAir)) throw new IOException("its handling has no thinnestAir or benchAir (the test bench measures them)");
            return type;
        } catch (IOException e) {
            org.slf4j.LoggerFactory.getLogger("Airline").error("[Airline/flight] the aircraft design '{}' could not be read and is left out: {}", name, e.getMessage());
            return null;
        }
    }

    /** The designs that come as files in the jar (airline_aircraft/), in the order they are offered. */
    private static final String[] BUNDLED = {"koeda", "stratus", "oonagi"};
    /**
     * The design an airfield gets when nothing else is asked for (the fast one; larger and better ones are to follow
     * it). It is offered first.
     * Koeda, which replaced kokaze (kokaze itself is gone from 0.12.0: there is no backward compatibility before 1.0.0).
     */
    public static final String STANDARD = "koeda";

    /**
     * The parts a propeller bearing turns (the medium aircraft has them): the hub in front of the bearing and the sails
     * fastened to it in the same plane. Once the rotation reaches the bearing they are no longer blocks of the ship but a
     * turning contraption, and their places are empty; keeping the aircraft as it was built leaves those places alone.
     */
    @Nullable private java.util.Set<BlockPos> moving;

    public java.util.Set<BlockPos> moving() {
        if (moving != null) return moving;
        final java.util.Set<BlockPos> found = new java.util.HashSet<>();
        for (final Map.Entry<BlockPos, String> part : parts.entrySet()) {
            final String state = part.getValue();
            if (!state.startsWith("aeronautics:") || !state.contains("propeller_bearing")) continue;
            final java.util.regex.Matcher facing = java.util.regex.Pattern.compile("facing=([a-z]+)").matcher(state);
            final net.minecraft.core.Direction toward = facing.find() ? net.minecraft.core.Direction.byName(facing.group(1)) : null;
            if (toward == null) continue;
            final BlockPos hub = part.getKey().relative(toward);
            if (!parts.containsKey(hub)) continue;
            final java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>(List.of(hub));
            while (!todo.isEmpty()) {
                final BlockPos at = todo.poll();
                if (!found.add(at)) continue;
                for (final net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                    if (side.getAxis() == toward.getAxis()) continue;           // the plane the hub turns in
                    final BlockPos next = at.relative(side);
                    if (!found.contains(next) && String.valueOf(parts.get(next)).contains("_sail")) todo.add(next);
                }
            }
        }
        return moving = java.util.Collections.unmodifiableSet(found);
    }

    /**
     * For trying a design out before it is put into the mod: the path of a design file, given to the server as the
     * system property {@code airline.design}. It is offered under the file's name (without ".json") like any other.
     */
    public static final String TRIAL_PROPERTY = "airline.design";
    /** Why the design to try out could not be read; null when there is none, or it was read. */
    @Nullable public static String trialFault;

    /** The designs, in the order they are offered. The first one ({@link #STANDARD}) is what an airfield gets when nothing else is asked for. */
    public static final Map<String, AircraftType> ALL = all();
    public static final AircraftType DEFAULT = ALL.values().iterator().next();

    private static Map<String, AircraftType> all() {
        final Map<String, AircraftType> all = new LinkedHashMap<>();
        final AircraftType standard = bundled(STANDARD);
        if (standard == null) throw new IllegalStateException("the standard aircraft design '" + STANDARD + "' could not be read (see the log)");
        all.put(standard.name, standard);
        for (final String name : BUNDLED) {
            if (all.containsKey(name)) continue;
            final AircraftType type = bundled(name);
            if (type != null) all.put(type.name, type);
        }
        final String trial = System.getProperty(TRIAL_PROPERTY, "");
        if (!trial.isEmpty()) {
            final java.nio.file.Path path = java.nio.file.Path.of(trial);
            final String name = path.getFileName().toString().replaceFirst("\\.json$", "");
            try (java.io.Reader in = java.nio.file.Files.newBufferedReader(path, java.nio.charset.StandardCharsets.UTF_8)) {
                all.put(name, read(name, in));
            } catch (IOException | RuntimeException e) {
                trialFault = e.getMessage() == null ? e.toString() : e.getMessage();
                org.slf4j.LoggerFactory.getLogger("Airline").error("[Airline/flight] the aircraft design to try out ({}) could not be read: {}", trial, trialFault);
            }
        }
        return java.util.Collections.unmodifiableMap(all);
    }

    /** The design of that name (one that is not in the mod is a fault: an aircraft of it does not fly). */
    public static AircraftType of(String name) {
        final AircraftType type = ALL.get(name);
        if (type == null) throw new IllegalArgumentException("there is no aircraft design '" + name + "' in this version of the mod");
        return type;
    }

    /** The translation key of the design's name as players see it. */
    public String title() {
        return "aircraft.airline." + name;
    }
}

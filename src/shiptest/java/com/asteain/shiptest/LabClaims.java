package com.asteain.shiptest;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Lab scenarios that settle what the aircraft documents (airline_docs) say about Sable and Create Aeronautics where two of
 * their statements read against each other. They measure and write down; nothing is judged.
 */
final class LabClaims {
    private LabClaims() {}

    // ---- gasrate: how fast hot air comes and goes ------------------------------------------------------------------

    /**
     * The first test aircraft (60 m³ inside its envelope) is held still in the air, and its burner lever is set in steps:
     * full, off, full, half, full. Every tick the hot air in the balloon and its target are written down; for each step
     * the ticks to a half and to nine tenths of the way are worked out. Does the air leave as fast as it comes?
     */
    static void gasrate(Script s, ServerLevel level, BlockPos origin, Map<String, Double> p) {
        final int value = (int) (double) p.getOrDefault("value", 60.0), each = (int) (double) p.getOrDefault("each", 800.0);
        final int[] levels = {15, 0, 15, 7, 15};
        final BlockPos deck = origin.offset(0, 30, 0);
        final LabFlight.Craft[] craft = new LabFlight.Craft[1];
        final Vector3d[] holdPos = new Vector3d[1];
        final Quaterniond[] holdQ = new Quaterniond[1];
        final List<double[]> series = new ArrayList<>();     // per tick: phase, tick in phase, gas, target
        final int[] phase = {-1}, t = {0};
        s.step("gasrate: build and hold", () -> {
            Rig.force(level, origin, 48, 48);
            try {
                craft[0] = LabFlight.build(level, deck, value);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            final LabFlight.Craft c = craft[0];
            final Vec3 at = c.pos();
            holdPos[0] = new Vector3d(at.x, at.y, at.z);
            holdQ[0] = c.q();
            c.drive(0, 0);
            c.drive(1, 0);
            s.note(String.format("GAS built: the burner's value %d, held at y = %.1f", value, at.y));
            s.monitor(() -> {
                try {
                    Ships.teleport(c.ship, holdPos[0], holdQ[0]);
                    Ships.zeroVelocity(c.ship);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                if (phase[0] >= 0) series.add(new double[] {phase[0], t[0]++, c.gas(), c.gasTarget()});
            });
        });
        for (int i = 0; i < levels.length; i++) {
            final int k = i;
            s.step("gasrate: lever " + levels[k], () -> {
                craft[0].burner(levels[k]);
                phase[0] = k;
                t[0] = 0;
            });
            s.settle("gasrate: lever " + levels[k] + " held", each);
        }
        s.step("gasrate: results", () -> {
            s.clearMonitors();
            final LabFlight.Craft c = craft[0];
            s.note(String.format("GAS capacity %.2f", c.capacity()));
            for (int k = 0; k < levels.length; k++) {
                final List<double[]> rows = new ArrayList<>();
                for (final double[] row : series) if ((int) row[0] == k) rows.add(row);
                if (rows.size() < 2) continue;
                final double from = rows.get(0)[2], to = rows.get(rows.size() - 1)[3];
                int half = -1, ninety = -1;
                for (final double[] row : rows) {
                    final double done = (row[2] - from) / (to - from);
                    if (half < 0 && done >= 0.5) half = (int) row[1];
                    if (ninety < 0 && done >= 0.9) ninety = (int) row[1];
                }
                final StringBuilder curve = new StringBuilder();
                for (final double[] row : rows) if ((int) row[1] % 50 == 0) curve.append(String.format(" %d:%.2f", (int) row[1], row[2]));
                s.note(String.format("GAS step %d: lever %d, from %.2f toward target %.2f (target at the first tick %.2f): half way after %d ticks, nine tenths after %d ticks; at the end %.2f |%s",
                        k, levels[k], from, to, rows.get(0)[3], half, ninety, rows.get(rows.size() - 1)[2], curve));
            }
            try {
                Ships.removeNear(level, Vec3.atCenterOf(origin), 200);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
    }

    // ---- apart: blocks of one ship that do not touch ----------------------------------------------------------------

    /**
     * One ship assembled from a 3x3 deck and three planks that touch it in different ways: one with air between
     * (not touching at all), one touching a deck plank at a corner only, one along an edge. Is it one ship right after
     * it is assembled, after it has fallen a while, and after a block of the deck (far from the three) is taken out?
     */
    static void apart(Script s, ServerLevel level, BlockPos origin) {
        final BlockPos deck = origin.offset(0, 40, 0);
        final BlockState plank = Blocks.OAK_PLANKS.defaultBlockState();
        final String[] names = {"deck middle", "apart (air between)", "corner only", "edge"};
        final int[][] at = {{0, 0, 0}, {4, 0, 0}, {2, 1, 2}, {2, 1, 0}};
        final Object[] ship = new Object[1];
        final BlockPos[] inShip = new BlockPos[at.length];
        final Vector3d[] holdPos = new Vector3d[1];
        final Quaterniond[] holdQ = new Quaterniond[1];
        final boolean[] hold = {false};
        s.step("apart: build and assemble", () -> {
            Rig.force(level, origin, 48, 48);
            final LabKit.Plan plan = new LabKit.Plan(level, deck);
            plan.box(-1, 0, -1, 1, 0, 1, plank);
            for (int i = 1; i < at.length; i++) plan.put(at[i][0], at[i][1], at[i][2], plank);
            try {
                final int before = count(level, deck);
                ship[0] = plan.assemble();
                for (int i = 0; i < at.length; i++) inShip[i] = plan.inShip(at[i][0], at[i][1], at[i][2]);
                s.note("APART right after assembly: ships near " + before + " -> " + count(level, deck) + "; " + where(level, ship[0], names, inShip));
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
            s.monitor(() -> {
                if (!hold[0]) return;
                try {
                    Ships.teleport(ship[0], holdPos[0], holdQ[0]);
                    Ships.zeroVelocity(ship[0]);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
        });
        s.settle("apart: falls freely", 20);
        s.step("apart: after falling for a second; held from here on", () -> {
            try {
                s.note("APART after falling 20 ticks: ships near " + count(level, deck) + "; " + where(level, ship[0], names, inShip));
                final Vec3 pos = Ships.position(ship[0]);
                holdPos[0] = new Vector3d(pos.x, pos.y, pos.z);
                holdQ[0] = Ships.orientation(ship[0]);
                hold[0] = true;
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
        s.settle("apart: held", 100);
        s.step("apart: after 100 ticks more; a corner plank of the deck, away from the three, is taken out", () -> {
            try {
                s.note("APART after 120 ticks: ships near " + count(level, deck) + "; " + where(level, ship[0], names, inShip));
                level.removeBlock(inShip[0].offset(-1, 0, -1), false);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
        s.settle("apart: after the block is gone", 100);
        s.step("apart: results", () -> {
            try {
                s.note("APART 100 ticks after a deck plank was taken out: ships near " + count(level, deck) + "; " + where(level, ship[0], names, inShip));
                for (final Object other : near(level, deck)) {
                    if (other == ship[0]) continue;
                    s.note("APART another ship near: at " + Ships.position(other) + ", mass " + LabFlight.mass(other));
                }
                s.clearMonitors();
                Ships.removeNear(level, Vec3.atCenterOf(deck), 200);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
    }

    /** For each planned block: is it still in the first ship (the same place in that ship's own space), and where it is in the world. */
    private static String where(ServerLevel level, Object ship, String[] names, BlockPos[] inShip) throws Exception {
        final StringBuilder out = new StringBuilder("first ship removed " + Ships.isRemoved(ship) + ", mass " + String.format("%.2f", LabFlight.mass(ship)) + ";");
        final Vec3 middle = Ships.toWorld(ship, Vec3.atCenterOf(inShip[0]));
        for (int i = 0; i < names.length; i++) {
            final boolean there = level.getBlockState(inShip[i]).is(Blocks.OAK_PLANKS);
            final Vec3 world = Ships.toWorld(ship, Vec3.atCenterOf(inShip[i]));
            out.append(String.format(" %s: %s (from the deck's middle %.2f, %.2f, %.2f);", names[i], there ? "in the first ship" : "NOT in the first ship",
                    world.x - middle.x, world.y - middle.y, world.z - middle.z));
        }
        return out.toString();
    }

    private static int count(ServerLevel level, BlockPos centre) throws Throwable {
        return near(level, centre).size();
    }

    private static List<Object> near(ServerLevel level, BlockPos centre) throws Throwable {
        final Class<?> containerType = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
        final Class<?> holderType = Class.forName("dev.ryanhcode.sable.mixinterface.plot.SubLevelContainerHolder");
        final Object container = holderType.getMethod("sable$getPlotContainer").invoke(level);
        final List<?> all = new ArrayList<>((List<?>) MethodHandles.publicLookup()
                .findVirtual(containerType, "getAllSubLevels", MethodType.methodType(List.class)).invoke(container));
        final List<Object> out = new ArrayList<>();
        for (final Object sub : all) if (!Ships.isRemoved(sub) && Ships.position(sub).distanceTo(Vec3.atCenterOf(centre)) < 120) out.add(sub);
        return out;
    }
}

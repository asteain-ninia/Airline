package com.asteain.airline.flight;

import com.ldtteam.structurize.placement.IPlacementContext;
import com.ldtteam.structurize.placement.handlers.placement.IPlacementHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Tuple;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * How the colony's builders put up a Create belt. A builder sets one block at a time, and a belt that does not reach
 * from its first shaft to its last breaks itself on its next tick (Create's {@code BeltBlock.initBelt}) and drops its
 * shaft and the belt: put up segment by segment, as any other block is, no belt of an aircraft ever stood.
 *
 * <p>So the belt is put up whole, in one go, when the builder comes to its first segment (the one the design names its
 * start); at its other segments the builder has nothing to do, whether it comes to them before or after. A belt costs
 * what it gives back when it is broken, two shafts and one mechanical belt, all asked for at its first segment. A belt
 * that stands already is left alone whichever way round it runs: laid by hand from the other shaft it is the same belt.</p>
 *
 * <p>(Which belt a segment belongs to is read from the design of the building site it stands in. Outside a site a
 * segment is set down by itself, as it was before.)</p>
 */
public final class BeltPlacement implements IPlacementHandler {
    @Override
    public boolean canHandle(Level world, BlockPos pos, BlockState state) {
        // (Structurize remembers one handler for each kind of block: the answer must not depend on the place.)
        return Shipyard.isBelt(state);
    }

    @Override
    public boolean doesWorldStateMatchBlueprintState(BlockState there, BlockState wanted, @Nullable Tuple<BlockEntity, CompoundTag> data, IPlacementContext context) {
        return there.getBlock() == wanted.getBlock();
    }

    @Override
    public List<ItemStack> getRequiredItems(Level world, BlockPos pos, BlockState state, @Nullable CompoundTag data, IPlacementContext context) {
        final List<ItemStack> items = new ArrayList<>();
        if (Shipyard.value(state, "part").equals("start")) {
            items.add(new ItemStack(item("shaft"), 2));
            items.add(new ItemStack(item("belt_connector")));
        }
        return items;
    }

    @Override
    public ActionProcessingResult handle(Level world, BlockPos pos, BlockState state, @Nullable CompoundTag data, IPlacementContext context) {
        final List<Map.Entry<BlockPos, BlockState>> belt = world instanceof ServerLevel level ? Shipyard.beltAt(level, pos) : null;
        if (belt == null) {
            world.setBlock(pos, state, Block.UPDATE_ALL);
            return ActionProcessingResult.SUCCESS;
        }
        // It comes with its first segment.
        if (!Shipyard.value(state, "part").equals("start")) return ActionProcessingResult.PASS;
        // (Something that stands where another segment goes is taken down as a player would, not lost.)
        for (final Map.Entry<BlockPos, BlockState> segment : belt)
            if (!segment.getKey().equals(pos) && !world.getBlockState(segment.getKey()).isAir()) world.destroyBlock(segment.getKey(), true);
        for (final Map.Entry<BlockPos, BlockState> segment : belt) world.setBlock(segment.getKey(), segment.getValue(), Block.UPDATE_ALL);
        return ActionProcessingResult.SUCCESS;
    }

    private static net.minecraft.world.item.Item item(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", name));
    }
}

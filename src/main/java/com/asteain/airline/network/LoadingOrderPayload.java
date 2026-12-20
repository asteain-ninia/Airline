package com.asteain.airline.network;

import com.asteain.airline.Airline;
import com.asteain.airline.colony.BuildingAirfield;
import com.asteain.airline.route.ColonyLoading;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * From the loading tab to the server: how the routes are to keep a colony loaded. Only the owner and the officers of
 * that colony (the row's colony, not necessarily the airfield's) are heard.
 */
public record LoadingOrderPayload(BlockPos hut, int colony, int mode) implements CustomPacketPayload {
    public static final Type<LoadingOrderPayload> TYPE = new Type<>(Airline.id("loading_order"));
    public static final StreamCodec<ByteBuf, LoadingOrderPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LoadingOrderPayload::hut,
            ByteBufCodecs.VAR_INT, LoadingOrderPayload::colony,
            ByteBufCodecs.VAR_INT, LoadingOrderPayload::mode,
            LoadingOrderPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LoadingOrderPayload order, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
            if (order.mode() < 0 || order.mode() >= ColonyLoading.Mode.values().length) return;
            // Only a hut whose chunk is loaded (the window is opened at the hut): finding the colony of a place loads its chunk.
            if (!level.isLoaded(order.hut())) return;
            final IColony here = IColonyManager.getInstance().getColonyByPosFromWorld(level, order.hut());
            if (here == null || !(here.getServerBuildingManager().getBuilding(order.hut()) instanceof BuildingAirfield airfield)) return;
            final IColony colony = IColonyManager.getInstance().getColonyByDimension(order.colony(), level.dimension());
            if (colony == null) return;
            if (!colony.getPermissions().getRank(player).isColonyManager()) {
                player.sendSystemMessage(Component.translatable("message." + Airline.MOD_ID + ".loading.not_allowed", colony.getName()));
                return;
            }
            final ColonyLoading.Mode mode = ColonyLoading.Mode.values()[order.mode()];
            ColonyLoading.get(level.getServer()).set(level.dimension(), colony.getID(), mode);
            player.sendSystemMessage(Component.translatable("message." + Airline.MOD_ID + ".loading.set", colony.getName(),
                    Component.translatable("com." + Airline.MOD_ID + ".gui.loading.mode." + mode.name().toLowerCase(java.util.Locale.ROOT))));
            airfield.markDirty();
        });
    }
}

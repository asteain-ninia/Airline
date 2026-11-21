package com.asteain.airline.mixin;

import com.asteain.airline.colony.VisitorArrival;
import com.minecolonies.core.colony.buildings.modules.TavernBuildingModule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * A tavern's visitors and the air network.
 *
 * <p>Where one appears: in a colony whose visitors come by air (aircraft come to it, and a route a player drew is open;
 * see {@link VisitorArrival#byAir}), at an airfield, as if it had flown in, and it walks to the tavern from there.</p>
 *
 * <p>When it comes: in such a colony the tavern does not let one appear by itself when its time comes; the
 * visitor is owed instead (as many as the tavern has room for), and the owed ones arrive with the next aircraft that lands in
 * the colony from another one, where its pilot gets off. The tavern's own rules (its room, the time between two) are kept,
 * so that a colony with air routes gets visitors neither more nor less often than one without; only the moment they
 * arrive is moved to the landings. When aircraft stop coming, the tavern lets them appear by itself again, and what it
 * owed comes at once.</p>
 */
@Mixin(value = TavernBuildingModule.class, remap = false)
public abstract class TavernBuildingModuleMixin implements VisitorArrival.Tavern {
    @Shadow
    @Final
    private List<Integer> externalCitizens;

    @Shadow
    private void spawnVisitorInternal() {
    }

    /** Visitors whose time came while they come by air: they come with the next aircraft. */
    @Unique
    private int airline$owed;

    @ModifyArg(method = "spawnVisitor", index = 2, at = @At(value = "INVOKE",
            target = "Lcom/minecolonies/api/colony/managers/interfaces/IVisitorManager;spawnOrCreateCivilian(Lcom/minecolonies/api/colony/ICivilianData;Lnet/minecraft/world/level/Level;Ljava/util/List;Z)Lcom/minecolonies/api/colony/ICivilianData;"))
    private List<BlockPos> airline$arriveByAir(final List<BlockPos> spawns) {
        return VisitorArrival.spawns(((TavernBuildingModule) (Object) this).getBuilding(), spawns);
    }

    @Redirect(method = "onColonyTick", at = @At(value = "INVOKE",
            target = "Lcom/minecolonies/core/colony/buildings/modules/TavernBuildingModule;spawnVisitorInternal()V"))
    private void airline$owedByAir(final TavernBuildingModule self) {
        if (VisitorArrival.byAir(self.getBuilding())) {
            airline$owed = Math.min(airline$owed + 1, airline$room());
            VisitorArrival.owed(self.getBuilding(), airline$owed);
            return;
        }
        spawnVisitorInternal();
    }

    @Inject(method = "onColonyTick", at = @At("TAIL"))
    private void airline$noLongerByAir(final com.minecolonies.api.colony.IColony colony, final CallbackInfo ci) {
        // Owed while visitors came by air, and they do not any more: they come the usual way.
        if (airline$owed > 0 && !VisitorArrival.byAir(((TavernBuildingModule) (Object) this).getBuilding())) airline$deliver();
    }

    @Inject(method = "serializeNBT", at = @At("TAIL"))
    private void airline$save(final HolderLookup.Provider provider, final CompoundTag tag, final CallbackInfo ci) {
        if (airline$owed > 0) tag.putInt("airlineOwed", airline$owed);
    }

    @Inject(method = "deserializeNBT", at = @At("TAIL"))
    private void airline$load(final HolderLookup.Provider provider, final CompoundTag tag, final CallbackInfo ci) {
        airline$owed = tag.getInt("airlineOwed");
    }

    /** How many more visitors the tavern takes: as MineColonies counts it in onColonyTick (three for every level of the building). */
    @Unique
    private int airline$room() {
        return Math.max(0, 3 * ((TavernBuildingModule) (Object) this).getBuilding().getBuildingLevel() - externalCitizens.size());
    }

    @Override
    public int airline$owed() {
        return airline$owed;
    }

    @Override
    public void airline$setOwed(final int owed) {
        airline$owed = owed;
    }

    @Override
    public int airline$deliver() {
        final int n = Math.min(airline$owed, airline$room());
        for (int i = 0; i < n; i++) spawnVisitorInternal();
        // Those the tavern has no room for now stay owed (MineColonies, too, lets a visitor whose time came wait for room).
        airline$owed -= n;
        return n;
    }
}

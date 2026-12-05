package com.asteain.airline.colony;

import com.asteain.airline.flight.Cargo;
import com.asteain.airline.ledger.WantLedger;
import com.asteain.airline.route.ColonyRoutes;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The airfield's requests tab (which colony wants what, for every colony of the world): for each colony of the
 * dimension, its own first, what it wants (by the ledger: typed in, or read from the
 * requests nobody in it can meet), how much is covered and why a shipment may be waiting. At most {@link #ITEMS} items a colony.
 */
public class WantsModule extends AbstractBuildingModule implements ITickingModule {
    public static final int ITEMS = 8;
    private int ticks;

    public enum Status {
        ON_THE_WAY, WAITING, NO_EXPORTER, NO_ROUTE, NO_ROUTE_TO_EXPORTER
    }

    private record Exports(Map<Item, Set<Integer>> exporters, Map<Integer, Set<Item>> reachableItems) {
        Status status(int colony, Item item, int covered, boolean hasDrawnRoute) {
            if (covered > 0) return Status.ON_THE_WAY;
            if (!hasDrawnRoute) return Status.NO_ROUTE;
            if (reachableItems.getOrDefault(colony, Set.of()).contains(item)) return Status.WAITING;
            if (exporters.getOrDefault(item, Set.of()).stream().anyMatch(source -> source != colony))
                return Status.NO_ROUTE_TO_EXPORTER;
            return Status.NO_EXPORTER;
        }
    }

    @Override
    public void onColonyTick(@NotNull IColony colony) {
        if (++ticks % 5 == 0) markDirty();
    }

    @Override
    public void serializeToView(@NotNull RegistryFriendlyByteBuf buf) {
        final IColony own = building.getColony();
        if (!(own.getWorld() instanceof ServerLevel level)) {
            buf.writeVarInt(0);
            return;
        }
        final WantLedger ledger = WantLedger.get(level.getServer());
        final String dimension = level.dimension().location().toString();
        final Map<Integer, Map<Item, Integer>> wants = new LinkedHashMap<>();
        final Set<Item> wantedItems = new HashSet<>();
        for (final WantLedger.Entry entry : ledger.entries()) {
            if (!entry.key().dimension().equals(dimension)) continue;
            wants.computeIfAbsent(entry.key().colony(), c -> new LinkedHashMap<>()).merge(entry.item(), entry.count(), Integer::sum);
            wantedItems.add(entry.item());
        }
        final List<IColony> colonies = new ArrayList<>(IColonyManager.getInstance().getColonies(level));
        colonies.sort(Comparator.comparing((IColony c) -> c != own).thenComparingDouble(c -> c.getCenter().distSqr(own.getCenter())));
        final Exports exports = exports(level, ledger, colonies, wantedItems);
        buf.writeVarInt(colonies.size());
        for (final IColony colony : colonies) {
            buf.writeUtf(colony.getName());
            buf.writeBoolean(colony == own);
            final WantLedger.Key key = WantLedger.Key.of(colony);
            final List<Map.Entry<Item, Integer>> items = new ArrayList<>(wants.getOrDefault(colony.getID(), Map.of()).entrySet());
            items.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            final int shown = Math.min(ITEMS, items.size());
            final boolean hasDrawnRoute = shown > 0 && colonies.stream()
                .anyMatch(other -> ColonyRoutes.drawn(level, colony.getID(), other.getID()));
            buf.writeVarInt(shown);
            for (int i = 0; i < shown; i++) {
                final Item item = items.get(i).getKey();
                final int covered = ledger.covered(key, item);
                buf.writeResourceLocation(BuiltInRegistries.ITEM.getKey(item));
                buf.writeVarInt(items.get(i).getValue());
                buf.writeVarInt(covered);
                buf.writeEnum(exports.status(colony.getID(), item, covered, hasDrawnRoute));
            }
            buf.writeVarInt(items.size() - shown);
        }
    }

    private static Exports exports(ServerLevel level, WantLedger ledger, List<IColony> colonies, Set<Item> wantedItems) {
        final Map<Item, Set<Integer>> exporters = new HashMap<>();
        final Map<Integer, Set<Item>> reachableItems = new HashMap<>();
        if (wantedItems.isEmpty()) return new Exports(exporters, reachableItems);
        for (final IColony source : colonies) {
            for (final BuildingAirfield airfield : Cargo.facilitiesOf(level, source.getID())) {
                if (!airfield.hasModule(ExportStockModule.class)) continue;
                final ExportStockModule stock = airfield.getFirstModuleOccurance(ExportStockModule.class);
                final Set<Item> listed = new HashSet<>();
                for (final var row : stock.table().keySet()) {
                    final Item item = row.getItemStack().getItem();
                    if (!wantedItems.contains(item)) continue;
                    listed.add(item);
                    exporters.computeIfAbsent(item, ignored -> new HashSet<>()).add(source.getID());
                }
                if (listed.isEmpty()) continue;
                for (final WantLedger.Key destination : stock.reachable(ledger))
                    reachableItems.computeIfAbsent(destination.colony(), ignored -> new HashSet<>()).addAll(listed);
            }
        }
        return new Exports(exporters, reachableItems);
    }
}

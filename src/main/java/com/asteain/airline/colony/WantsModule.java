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
import java.util.WeakHashMap;

/**
 * The airfield's requests tab (which colony wants what, for every colony of the world): for each colony of the
 * dimension, its own first, what it wants (by the ledger: typed in, or read from the
 * requests nobody in it can meet), how much is covered and why a shipment may be waiting. At most {@link #ITEMS} items a colony.
 */
public class WantsModule extends AbstractBuildingModule implements ITickingModule {
    public static final int ITEMS = 8;
    private int ticks;

    public enum Status {
        ON_THE_WAY, WAITING, NO_EXPORTER, NO_ROUTE, NO_ROUTE_TO_EXPORTER, NOT_AVAILABLE
    }

    /** How long the colonies with an airfield and the colonies they reach are kept: every building view of the dimension shares them. */
    private static final long KEEP_TICKS = 100;
    private static final Map<ServerLevel, Kept> KEPT = new WeakHashMap<>();

    private record Kept(long at, Set<Item> items, Exports exports) {}

    /**
     * Every airfield collects whatever a colony it reaches wants (from stock or by crafting), so what matters is which
     * colonies have an airfield, which colonies each can fly to, and which items an airfield found nobody in its colony could
     * provide (kept live by its export table).
     */
    private record Exports(Set<Integer> exporters, Map<Integer, List<ExportStockModule>> reachedBy) {
        /** The status of what is not covered yet; only a want that is covered in full is on its way. */
        Status status(int colony, Item item, int wanted, int covered, boolean hasDrawnRoute) {
            if (covered >= wanted) return Status.ON_THE_WAY;
            if (!hasDrawnRoute) return Status.NO_ROUTE;
            final List<ExportStockModule> sources = reachedBy.getOrDefault(colony, List.of());
            if (!sources.isEmpty()) return sources.stream().allMatch(source -> source.nobodyCanProvide(item)) ? Status.NOT_AVAILABLE : Status.WAITING;
            if (exporters.stream().anyMatch(source -> source != colony)) return Status.NO_ROUTE_TO_EXPORTER;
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
                buf.writeEnum(exports.status(colony.getID(), item, items.get(i).getValue(), covered, hasDrawnRoute));
            }
            buf.writeVarInt(items.size() - shown);
        }
    }

    /** The colonies with an airfield and where they reach, worked out at most once every {@link #KEEP_TICKS} a dimension (routes are searched for this). */
    private static Exports exports(ServerLevel level, WantLedger ledger, List<IColony> colonies, Set<Item> wantedItems) {
        final Kept kept = KEPT.get(level);
        final long now = level.getGameTime();
        if (kept != null && now - kept.at() < KEEP_TICKS && now >= kept.at() && kept.items().equals(wantedItems)) return kept.exports();
        final Exports exports = search(level, ledger, colonies, wantedItems);
        KEPT.put(level, new Kept(now, Set.copyOf(wantedItems), exports));
        return exports;
    }

    private static Exports search(ServerLevel level, WantLedger ledger, List<IColony> colonies, Set<Item> wantedItems) {
        final Set<Integer> exporters = new HashSet<>();
        final Map<Integer, List<ExportStockModule>> reachedBy = new HashMap<>();
        if (wantedItems.isEmpty()) return new Exports(exporters, reachedBy);
        for (final IColony source : colonies) {
            for (final BuildingAirfield airfield : Cargo.facilitiesOf(level, source.getID())) {
                if (!airfield.hasModule(ExportStockModule.class)) continue;
                exporters.add(source.getID());
                final ExportStockModule stock = airfield.getFirstModuleOccurance(ExportStockModule.class);
                for (final WantLedger.Key destination : stock.reachable(ledger))
                    reachedBy.computeIfAbsent(destination.colony(), ignored -> new ArrayList<>()).add(stock);
            }
        }
        return new Exports(exporters, reachedBy);
    }
}

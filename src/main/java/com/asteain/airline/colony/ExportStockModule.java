package com.asteain.airline.colony;

import com.asteain.airline.ExportMath;
import com.asteain.airline.ledger.WantLedger;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.IBuildingEventsModule;
import com.minecolonies.api.colony.buildings.workerbuildings.IWareHouse;
import com.minecolonies.api.colony.requestsystem.manager.IRequestManager;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.resolver.player.IPlayerRequestResolver;
import com.minecolonies.api.colony.requestsystem.resolver.retrying.IRetryingRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.api.util.Utils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.colony.buildings.modules.MinimumStockModule;
import com.minecolonies.core.colony.requestsystem.resolvers.core.AbstractWarehouseRequestResolver;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.util.TriConsumer;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What an airfield collects for other colonies, and its export table.
 *
 * <p>Whatever a colony this airfield can fly to wants (see {@link WantLedger}) is asked for like any request of this
 * colony: the warehouses give it if they hold it, else a crafter that knows a recipe makes it. Couriers bring it onto the
 * airfield's racks. Only what nobody here can meet (the request goes to the retry queue or the player) is left alone, for
 * {@link #RETRY_TICKS}.</p>
 *
 * <p>The export table limits single items: for a listed item, how many stacks must stay in the colony's warehouses. Only
 * what the warehouses hold beyond that goes out, and it is never crafted for export. It reuses MineColonies' minimum stock
 * module (table, save format, window and network messages) and replaces what the table means: the parent asks for goods
 * until the building holds the listed amount; this one never does.</p>
 *
 * <p>The same tick also tells the ledger what this colony itself is missing: the requests that ended up with the player,
 * as far as they name one item and were not brought about by an airfield's own requests. They are only read, never
 * taken over.</p>
 *
 * <p>Requests are ordinary MineColonies requests ({@link Stack}); nothing of this mod is written into the request
 * system's save data. A plain {@link Stack} is used rather than the parent's MinimumStack on purpose: for a MinimumStack
 * the warehouse looks up the requesting building without a null check, which would throw if such a request were still
 * around after this mod (and with it the airfield) has been removed.</p>
 */
public class ExportStockModule extends MinimumStockModule implements IBuildingEventsModule {
    private static final TypeToken<Stack> REQUEST_TYPE = TypeToken.of(Stack.class);

    /** No limit on the number of rows (the parent allows five per building level). */
    @Override
    public void addMinimumStock(ItemStack itemStack, int quantity) {
        if (itemStack.isEmpty() || quantity < 0) return;
        minimumStock.put(new ItemStorage(itemStack), quantity);
        markDirty();
    }

    @Override
    public void removeMinimumStock(ItemStack itemStack) {
        minimumStock.remove(new ItemStorage(itemStack));
        if (building != null && building.getColony() != null) {
            IRequestManager requests = building.getColony().getRequestManager();
            for (IRequest<?> open : openRequests(requests)) if (matches(stackOf(open), itemStack)) cancel(requests, open.getId());
        }
        markDirty();
    }

    /** The table: item to the number of stacks that stay in the warehouses. */
    public Map<ItemStorage, Integer> table() {
        return Collections.unmodifiableMap(minimumStock);
    }

    @Override
    public void onColonyTick(@NotNull IColony colony) {
        if (colony.getWorld() == null || colony.getWorld().isClientSide || colony.getWorld().getServer() == null) return;
        if (building.getBuildingLevel() < 1 || !WorldUtil.isBlockLoaded(colony.getWorld(), building.getPosition())) return;
        collect(colony);
    }

    private void collect(IColony colony) {
        IRequestManager requests = colony.getRequestManager();
        WantLedger ledger = WantLedger.get(colony.getWorld().getServer());
        WantLedger.Key self = WantLedger.Key.of(colony);
        long now = colony.getWorld().getGameTime();
        ledger.setAutomatic(self, unmetWants(requests));

        // Requests nobody here can meet any more are withdrawn: a row's request that left the warehouse, any other that
        // went to the retry queue or the player (this colony can neither take it from stock nor craft it).
        for (IRequest<?> open : openRequests(requests)) {
            ItemStack stack = stackOf(open);
            if (rowFor(stack) != null ? !heldByWarehouse(requests, open.getId()) : nobodyCanMeet(requests, open.getId())) {
                cancel(requests, open.getId());
                if (rowFor(stack) == null) unmeetable.put(stack.getItem(), now);
            }
        }

        // Only for colonies this airfield can fly to: what is wanted where no line leads would only lie on the racks.
        Set<WantLedger.Key> reachable = reachable(ledger);

        // Everything those colonies want, and everything still asked for (so that a request whose want is gone is withdrawn).
        Set<Item> items = new LinkedHashSet<>();
        for (WantLedger.Entry entry : ledger.entries())
            if (!entry.key().equals(self) && reachable.contains(entry.key())) items.add(entry.item());
        for (IRequest<?> open : openRequests(requests)) items.add(stackOf(open).getItem());

        for (Item wantedItem : items) {
            ItemStack item = new ItemStack(wantedItem);
            Predicate<ItemStack> same = stack -> matches(stack, item);
            Integer keep = rowFor(item);

            IRequest<?> open = null;
            for (IRequest<?> candidate : openRequests(requests)) if (same.test(stackOf(candidate))) { open = candidate; break; }

            int wanted = ledger.wantedByOthers(self, wantedItem, reachable::contains);
            // Nobody else wants it, or this colony itself is short of it (never export what the colony is still asking for).
            if (wanted <= 0 || colonyIsShortOf(requests, item)) {
                if (open != null) cancel(requests, open.getId());
                continue;
            }
            if (open != null) continue; // one request per item at a time; the next one follows when this one has arrived

            int onRacks = InventoryUtils.getItemCountInItemHandler(building.getItemHandlerCap(), same);
            int quantity;
            if (keep != null) {
                // A row of the table: only what the warehouses hold beyond the stacks to keep, never crafted.
                int inWarehouses = 0;
                for (IWareHouse warehouse : colony.getServerBuildingManager().getWareHouses())
                    inWarehouses += InventoryUtils.hasBuildingEnoughElseCount(warehouse, same, Integer.MAX_VALUE);
                quantity = ExportMath.nextRequest(wanted, onRacks, 0, inWarehouses, keep, item.getMaxStackSize());
            } else {
                // Like any request of the colony: from the warehouses, else from a crafter that knows a recipe.
                Long gaveUp = unmeetable.get(wantedItem);
                if (gaveUp != null && now - gaveUp < RETRY_TICKS && now >= gaveUp) continue;
                quantity = ExportMath.nextOrder(wanted, onRacks, item.getMaxStackSize());
            }
            if (quantity <= 0) continue;

            // The last argument (false) is "cannot be resolved by the requesting building": without it the airfield's own
            // stock could "fulfil" the request and nothing would be fetched. It also marks the request as one of this table's.
            Stack request = new Stack(item.copyWithCount(1), false, true, ItemStackUtils.EMPTY, quantity, 1, false);
            IToken<?> token = building.createRequest(request, true);
            if (keep != null ? !heldByWarehouse(requests, token) : nobodyCanMeet(requests, token)) {
                cancel(requests, token);
                if (keep == null) unmeetable.put(wantedItem, now);
            } else {
                unmeetable.remove(wantedItem);
            }
        }
    }

    /**
     * How long an item nobody in the colony could meet is left alone before it is asked for again (a minute). Asking at
     * once again would only bounce off the retry queue on every colony tick; stock or a recipe may turn up meanwhile.
     */
    public static final long RETRY_TICKS = 1200;

    /** Items whose request went to the retry queue or the player, with the game time it was withdrawn. Not saved. */
    private final Map<Item, Long> unmeetable = new HashMap<>();

    /**
     * True when the last request for the item went to the retry queue or the player: the colony neither holds it nor has a
     * crafter for it. Stays true until a later request is taken (it is asked for again every {@link #RETRY_TICKS}).
     */
    public boolean nobodyCanProvide(Item item) {
        return unmeetable.containsKey(item);
    }

    /** True when the request sits with the retry queue or the player, or with nobody: neither stock nor a crafter meets it. */
    private static boolean nobodyCanMeet(IRequestManager requests, IToken<?> token) {
        try {
            IRequestResolver<?> resolver = requests.getResolverForRequest(token);
            return resolver == null || resolver instanceof IRetryingRequestResolver || resolver instanceof IPlayerRequestResolver;
        } catch (RuntimeException unassigned) {
            return true;
        }
    }

    /** For the checks: every colony in the ledger counts as one this airfield can fly to (they stand in for colonies with no airfield). */
    private static boolean reachAllForChecks;

    public static void reachAllForChecks(boolean all) {
        reachAllForChecks = all;
    }

    /** For the checks: the colonies of the ledger this place counts as ones it can send goods to, now. */
    public Set<WantLedger.Key> reachableForChecks() {
        final IColony colony = building.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level)) return Set.of();
        return reachable(WantLedger.get(level.getServer()));
    }

    /** The colonies in the ledger that this airfield can collect goods for: a drawn route and a way to a suitable pad. */
    Set<WantLedger.Key> reachable(WantLedger ledger) {
        final IColony colony = building.getColony();
        if (!(colony.getWorld() instanceof ServerLevel level) || !(building instanceof BuildingAirfield home)) return Set.of();
        final WantLedger.Key self = WantLedger.Key.of(colony);
        final Set<WantLedger.Key> out = new java.util.HashSet<>();
        com.asteain.airline.route.RouteNetwork net = com.asteain.airline.route.RouteNetwork.get(level);
        // For the class of the airfield's own aircraft (the largest it builds while it has none yet). (An anchorage has no
        // export list: it keeps no goods.)
        com.asteain.airline.route.ShipClass ship = com.asteain.airline.flight.Flights.ownClass(level, home);
        for (WantLedger.Key key : ledger.keys()) {
            if (key.equals(self) || !key.dimension().equals(self.dimension())) continue;
            // Only colonies a route is drawn to.
            if (!com.asteain.airline.route.ColonyRoutes.drawn(level, self.colony(), key.colony())) continue;
            if (reachAllForChecks) {
                out.add(key);
                continue;
            }
            facilities:
            for (BuildingAirfield there : com.asteain.airline.flight.Cargo.facilitiesOf(level, key.colony())) {
                for (net.minecraft.core.BlockPos pad : there.pads()) {
                    com.asteain.airline.route.RouteNetwork.Node node = net.node(pad);
                    if (node != null && node.berths(ship) && net.route(home.pad(), pad, ship).size() >= 2) {
                        out.add(key);
                        break facilities;
                    }
                }
            }
        }
        return out;
    }

    /**
     * What this colony cannot get by itself: the requests that wait for the player or in the retry queue and ask for one
     * named item. (Requests for a tool class, food, a tag or a list of alternatives are left out: they do not name an item.)
     * The retry queue counts as well: MineColonies tries a request there three times, some eleven minutes apart, before
     * it gives it to the player, and air freight that waited for that came half an hour late.
     */
    private Map<Item, Integer> unmetWants(IRequestManager requests) {
        Map<Item, Integer> wants = new LinkedHashMap<>();
        Set<IToken<?>> airfields = airfieldRequesters();
        List<IToken<?>> unresolved = new ArrayList<>(requests.getPlayerResolver().getAllAssignedRequests());
        unresolved.addAll(requests.getRetryingRequestResolver().getAllAssignedRequests());
        for (IToken<?> token : unresolved) {
            IRequest<?> request = requestOrNull(requests, token);
            if (request == null || !(request.getRequest() instanceof Stack stack) || stack.getStack().isEmpty()) continue;
            if (forAnAirfield(requests, request, airfields)) continue;
            wants.merge(stack.getStack().getItem(), stack.getCount(), Integer::sum);
        }
        return wants;
    }

    /**
     * True for the requests of the colony's airfields and for everything they brought about: a crafter that takes an export
     * request asks for its ingredients as children of it. Those must not go into the ledger as this colony's wants, or two
     * colonies could keep sending each other the parts of what they make for one another. Every airfield of the colony
     * counts, not only this one: they all write the same entry of the ledger, each for the whole colony.
     */
    private static boolean forAnAirfield(IRequestManager requests, IRequest<?> request, Set<IToken<?>> airfields) {
        IRequest<?> at = request;
        for (int depth = 0; at != null && depth < 32; depth++) {
            if (airfields.contains(at.getRequester().getId())) return true;
            if (!at.hasParent()) return false;
            at = requestOrNull(requests, at.getParent());
        }
        return false;
    }

    /** Who the requests of this colony's airfields come from (anchorages keep no export table and do not count). */
    private Set<IToken<?>> airfieldRequesters() {
        Set<IToken<?>> ids = new HashSet<>();
        for (IBuilding each : building.getColony().getServerBuildingManager().getBuildings().values())
            if (each.hasModule(ExportStockModule.class)) ids.add(each.getRequester().getId());
        return ids;
    }

    /** A colony without an airfield cannot receive air freight: its automatic wants go (another airfield would write them again). */
    @Override
    public void onDestroyed() {
        IColony colony = building.getColony();
        if (colony == null || colony.getWorld() == null || colony.getWorld().isClientSide || colony.getWorld().getServer() == null) return;
        WantLedger.get(colony.getWorld().getServer()).setAutomatic(WantLedger.Key.of(colony), Map.of());
    }

    /** True when some request of this colony for the item sits with the player or the retry queue: the colony lacks it. */
    private boolean colonyIsShortOf(IRequestManager requests, ItemStack item) {
        List<IToken<?>> unresolved = new ArrayList<>(requests.getPlayerResolver().getAllAssignedRequests());
        unresolved.addAll(requests.getRetryingRequestResolver().getAllAssignedRequests());
        for (IToken<?> token : unresolved) {
            IRequest<?> request = requestOrNull(requests, token);
            if (request == null || !(request.getRequest() instanceof IDeliverable deliverable)) continue;
            if (request.getRequester().getId().equals(building.getRequester().getId())) continue; // the airfield's own
            if (deliverable.matches(item)) return true;
        }
        return false;
    }

    private List<IRequest<?>> openRequests(IRequestManager requests) {
        Collection<IToken<?>> tokens = building.getOpenRequestsByRequestableType().get(REQUEST_TYPE);
        if (tokens == null || tokens.isEmpty()) return List.of();
        List<IRequest<?>> out = new ArrayList<>();
        for (IToken<?> token : new ArrayList<>(tokens)) {
            IRequest<?> request = requestOrNull(requests, token);
            if (request != null && request.getRequest() instanceof Stack stack && !stack.canBeResolvedByBuilding()) out.add(request);
        }
        return out;
    }

    private static IRequest<?> requestOrNull(IRequestManager requests, IToken<?> token) {
        try {
            return requests.getRequestForToken(token);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static boolean heldByWarehouse(IRequestManager requests, IToken<?> token) {
        try {
            IRequestResolver<?> resolver = requests.getResolverForRequest(token);
            return resolver instanceof AbstractWarehouseRequestResolver;
        } catch (RuntimeException unassigned) {
            return false;
        }
    }

    private static void cancel(IRequestManager requests, IToken<?> token) {
        requests.updateRequestState(token, RequestState.CANCELLED);
    }

    private static ItemStack stackOf(IRequest<?> request) {
        return ((Stack) request.getRequest()).getStack();
    }

    private Integer rowFor(ItemStack stack) {
        for (Map.Entry<ItemStorage, Integer> row : minimumStock.entrySet()) if (matches(stack, row.getKey().getItemStack())) return row.getValue();
        return null;
    }

    private static boolean matches(ItemStack stack, ItemStack item) {
        return !ItemStackUtils.isEmpty(stack) && ItemStackUtils.compareItemStacksIgnoreStackSize(stack, item, false, true);
    }

    /**
     * Everything on the export racks stays: a courier picking up at the airfield is told to leave every stack.
     * (The parent would keep only the listed amounts.)
     */
    @Override
    public void alterItemsToBeKept(TriConsumer<Predicate<ItemStack>, Integer, Boolean> consumer) {
        consumer.accept(stack -> true, Integer.MAX_VALUE, false);
    }

    /** Same wire format as the parent, without its row limit. */
    @Override
    public void serializeToView(@NotNull RegistryFriendlyByteBuf buf) {
        buf.writeInt(minimumStock.size());
        for (Map.Entry<ItemStorage, Integer> row : minimumStock.entrySet()) {
            Utils.serializeCodecMess(buf, row.getKey().getItemStack());
            buf.writeInt(row.getValue());
        }
        buf.writeBoolean(false);
    }
}

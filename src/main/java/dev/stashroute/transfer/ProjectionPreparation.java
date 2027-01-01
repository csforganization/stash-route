package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.client.StashRouteConfig;
import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.ShulkerStacks;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.transfer.PreparationResult.Issue;
import dev.stashroute.transfer.PreparationResult.StepState;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** Moves only one warehouse-owned box at a time. Child controllers own every actual menu click. */
public final class ProjectionPreparation {
    private enum Leg { NEXT, TAKE_BOX, TAKE_DIRECT, LOAD_CRAFT, TAKE_STATION, CRAFT_WAIT, CRAFT, FILL, STORE, SURPLUS }
    private record Terminal(Issue issue, Reason cause) {}
    private record Tool(int slot, ItemIdentity item) {}
    private record Crafting(CraftPlan.Plan plan, int historyOffset, int step, Map<CraftStation, Tool> tools) {
        Crafting next() { return new Crafting(plan, historyOffset, step + 1, tools); }
        List<Integer> toolSlots() { return tools.values().stream().map(Tool::slot).toList(); }
    }

    private final Minecraft client;
    private final TransferController warehouse;
    private final PortableShulker portable;
    private final PortableCrafting craftMenu;
    private final Supplier<TransferController.Scope> scope;
    private final BooleanSupplier openFence;
    private final Map<ItemIdentity, Long> stored = new LinkedHashMap<>(), inBox = new LinkedHashMap<>();
    private final List<PreparationResult.Step> history = new ArrayList<>();
    private final CraftedSurplus surplus = new CraftedSurplus();
    private final Map<ItemIdentity, Long> surplusStored = new LinkedHashMap<>();
    private ProjectionRequest request;
    private TransferController.Scope initial;
    private ClientLevel level;
    private LocalPlayer player;
    private ClientPacketListener connection;
    private PreparationInventory inventory;
    private ExtraCraftRecipes.Snapshot recipeSnapshot;
    private PreparationInventory.Load loading;
    private List<PortableShulker.Task> filling = List.of();
    private Crafting crafting;
    private Leg leg;
    private Reason stop;
    private Terminal terminal;
    private Map<ItemIdentity, Long> surplusMissing;
    private List<TransferOrder> surplusOrders = List.of();
    private Reason surplusCause;
    private boolean surplusUncertain, gatherCraftOutput;
    private PreparationResult result;
    private int box, fenceTicks;
    private ItemIdentity emptyBox;

    public ProjectionPreparation(Minecraft client, TransferController warehouse, PortableShulker portable,
                                 PortableCrafting craftMenu, Supplier<TransferController.Scope> scope, BooleanSupplier openFence) {
        this.client = client;
        this.warehouse = warehouse;
        this.portable = portable;
        this.craftMenu = craftMenu;
        this.scope = scope;
        this.openFence = openFence;
    }

    public Reason startDependency() {
        if (portable.needsReconnect() || craftMenu.needsReconnect()) return Reason.PORTABLE_RECONNECT;
        return portable.available() ? Reason.NONE : Reason.DISCONNECTED;
    }

    /** Returns NONE on acceptance; no interaction is sent until the tick after the panel is closed. */
    public Reason start(ProjectionRequest job) {
        var unavailable = startDependency();
        if (unavailable != Reason.NONE) return unavailable;
        var p = client.player;
        var at = scope.get();
        if (active() || warehouse.status().active() || portable.active() || craftMenu.active() || at == null
                || at.allowedKeys().isEmpty() || job.targets().isEmpty() || p == null || client.level == null
                || client.getConnection() == null || !client.isWindowActive()) return Reason.INTERFERENCE;
        if (!p.isAlive() || p.getAbilities().instabuild || p.isSpectator()) return Reason.UNSUPPORTED_MODE;
        if (p.isShiftKeyDown()) return Reason.RELEASE_SNEAK;
        if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return Reason.INTERFERENCE;
        if (!p.getMainHandItem().isEmpty() || !p.getOffhandItem().isEmpty()) return Reason.SCAN_EMPTY_HANDS;
        var inv = new PreparationInventory(p, InventoryProfilesSlots.locked());
        if (inv.work(-1).size() < 2) return Reason.INVENTORY_FULL;
        recipeSnapshot = ExtraCraftRecipes.Snapshot.disabled();
        request = job;
        initial = at;
        player = p;
        level = client.level;
        connection = client.getConnection();
        inventory = inv;
        box = -1;
        fenceTicks = 0;
        leg = Leg.NEXT;
        stop = null;
        result = null;
        stored.clear();
        progress = null;
        inBox.clear();
        history.clear();
        surplus.clear();
        surplusStored.clear();
        surplusOrders = List.of();
        surplusCause = Reason.NONE;
        surplusUncertain = gatherCraftOutput = false;
        terminal = null;
        surplusMissing = null;
        return Reason.NONE;
    }

    public record Row(ItemIdentity item, long stored, long requested) {}
    public record Progress(List<Row> items, long stored, long requested) {
        public Progress { items = List.copyOf(items); }
    }

    private Progress progress;

    /** Confirmed returned boxes only; a pending/staged box never advances the public checklist. */
    public Progress progress() {
        if (!active()) return null;
        if (progress == null) {
            var rows = request.targets().entrySet().stream()
                    .map(entry -> new Row(entry.getKey(), stored.getOrDefault(entry.getKey(), 0L), entry.getValue())).toList();
            progress = new Progress(rows, stored(), requested());
        }
        return progress;
    }

    public boolean active() { return request != null; }
    public long stored() { return sum(stored); }
    public long requested() { return active() ? sum(request.targets()) : 0; }
    public PreparationResult takeResult() { var value = result; result = null; return value; }
    public void cancel() { requestStop(Reason.CANCELLED); }
    public void onManualInteraction() {
        if (!active()) return;
        if (stop == null) stop = Reason.INTERFERENCE;
        warehouse.onManualInteraction();
        portable.invalidate();
        craftMenu.invalidate();
    }

    private void requestStop(Reason reason) {
        if (stop != null) return;
        stop = reason;
        warehouse.requestStop(reason);
        portable.requestStop(reason);
        craftMenu.requestStop(reason);
    }

    public void tick() {
        if (!active()) return;
        var at = scope.get();
        if (client.getConnection() != connection) requestStop(Reason.DISCONNECTED);
        else if (client.level != level || client.player != player) requestStop(Reason.DIMENSION_CHANGED);
        else if (at == null || at.bucket() != initial.bucket() || !at.identity().equals(initial.identity())) requestStop(Reason.SCOPE_CHANGED);
        else if (!client.isWindowActive()) requestStop(Reason.FOCUS_LOST);
        else if (!player.isAlive() || player.isSpectator() || player.getAbilities().instabuild) requestStop(Reason.UNSUPPORTED_MODE);
        else if (!legRecovery() && (!inventory.usable(portable.placing() || craftMenu.placing()) || !recipeSnapshot.valid(player)))
            requestStop(Reason.SOURCE_CHANGED);
        if (warehouse.status().active() || portable.active() || craftMenu.active()) return;
        if (leg == Leg.CRAFT && craftMenu.result() != null) recordCraft(craftMenu.result());
        if (leg == Leg.SURPLUS) {
            settleSurplus();
            return;
        }
        if (stop != null) {
            if (leg == Leg.STORE) creditReturn();
            finish(Issue.STOPPED, stop);
            return;
        }
        if (legRecovery()) {
            if (leg == Leg.STORE && creditReturn()) { finish(Issue.STOPPED, activeReason()); return; }
            finish(leg == Leg.STORE ? Issue.RETURN_FAILED : Issue.STOPPED, activeReason());
            return;
        }
        if (!idleInventory()) {
            if (leg == Leg.STORE && creditReturn()) { finish(Issue.STOPPED, activeReason()); return; }
            finish(leg == Leg.STORE ? Issue.RETURN_FAILED : Issue.STOPPED, activeReason());
            return;
        }
        // Wait for bundled data without blocking rendering or touching the inventory. Take exactly
        // one live snapshot after the editor closes and before the first warehouse interaction.
        if (request.craft() && recipeSnapshot.access() == null) {
            if (!ExtraCraftRecipes.ready(player)) return;
            recipeSnapshot = CraftRecipes.captureForJob(player, level, request.targets().keySet());
        }
        switch (leg) {
            case NEXT -> next(at);
            case TAKE_BOX -> boxTaken();
            case TAKE_DIRECT, LOAD_CRAFT -> stockTaken();
            case CRAFT_WAIT -> startCraft();
            case TAKE_STATION -> stationTaken();
            case CRAFT -> crafted();
            case FILL -> filled();
            case STORE -> returned();
            case SURPLUS -> throw new IllegalStateException("Surplus settles before the regular legs");
        }
    }

    private void next(TransferController.Scope at) {
        if (!inventory.matches()) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        var left = left();
        if (left.isEmpty() && box < 0) { finishWithSurplus(Issue.COMPLETE, Reason.COMPLETED); return; }
        var stock = stock(at);
        if (box < 0) {
            emptyBox = selectEmptyBox(stock, at);
            if (!potential(left, stock)) { finishWithSurplus(stockIssue(left), Reason.NO_STOCK); return; }
            if (!QuickOpen.available() && emptyBox == null && stock.keySet().stream().anyMatch(k -> ShulkerStacks.isEmptyBox(k.stack()))) {
                finishWithSurplus(Issue.STOPPED, Reason.PLACE_UNSAFE_ITEM);
                return;
            }
            takeBox();
            return;
        }
        var contents = boxSlots(inventory.at(box));
        if (left.isEmpty()) { returnBox(); return; }
        var allNeeded = new LinkedHashMap<ItemIdentity, Long>(left);
        var held = inventory.counts(box);
        var packing = fillTasks(left, contents);
        if (!packing.isEmpty() && (!gatherCraftOutput || hasDirect(left, stock, Map.of()))) {
            fill(packing);
            return;
        }
        if (!packing.isEmpty()) {
            // Reserve everything already staged before forecasting additional crafts for this box.
            for (var task : packing) {
                var item = task.item();
                var key = ItemIdentity.of(item);
                left.merge(key, -(long) task.amount(), Long::sum);
                held.merge(key, -(long) task.amount(), Long::sum);
                PackCapacity.reserve(item, contents, task.amount());
            }
            left.values().removeIf(n -> n == 0);
            if (left.isEmpty()) { fill(packing); return; }
        }
        var direct = new LinkedHashMap<ItemIdentity, Long>();
        var simulated = new ArrayList<>(contents);
        for (var entry : left.entrySet()) {
            var key = entry.getKey();
            ItemStack item = key.stack();
            long n = Math.min(Math.min(entry.getValue(), stock.getOrDefault(key, 0L)), room(key, simulated));
            if (n <= 0) continue;
            direct.put(key, n);
            PackCapacity.reserve(item, simulated, (int) n);
            if (request.singleItem()) break;
        }
        if (!direct.isEmpty()) {
            var load = inventory.load(direct, box, true);
            if (!load.orders().isEmpty()) { load(load, Leg.TAKE_DIRECT); return; }
        }
        // Finish all reachable existing projection stock before planning any craft. Another type
        // may require a new box (especially in single-item mode).
        if (hasDirect(left, stock, held)) {
            if (!packing.isEmpty()) fill(packing);
            else {
                if (inBox.isEmpty()) terminal = new Terminal(Issue.STOPPED, Reason.INVENTORY_FULL);
                returnBox();
            }
            return;
        }
        boolean craftSpaceFailure = false;
        Reason missingStation = null;
        if (request.craft()) {
            var raw = craftStock(stock, allNeeded, null);
            var materials = usableHeld(inventory.counts(box), allNeeded);
            boolean fast = StashRouteConfig.get().fastCrafting();
            var heldTools = EnumSet.noneOf(CraftStation.class);
            var stockedTools = new EnumMap<CraftStation, ItemIdentity>(CraftStation.class);
            boolean physical = !QuickOpen.available();
            boolean needsPickaxe = false;
            for (var station : CraftStation.values()) {
                if (inventory.stationSlot(station) >= 0) heldTools.add(station);
                else stock.keySet().stream().filter(key -> key.itemType() == station.item())
                        .filter(key -> !physical || PlacedBlockUse.placeable(key.stack()))
                        .findFirst().ifPresent(key -> stockedTools.put(station, key));
            }
            // A stonecutter without a recovery tool must not take precedence over an
            // executable workbench recipe, nor consume any of its ingredients.
            if (physical && (heldTools.contains(CraftStation.STONECUTTER) || stockedTools.containsKey(CraftStation.STONECUTTER))
                    && !inventory.hasPickaxe()) {
                needsPickaxe = true;
                heldTools.remove(CraftStation.STONECUTTER);
                stockedTools.remove(CraftStation.STONECUTTER);
            }
            var recipes = recipeSnapshot.recipes();
            var available = recipes.stream().filter(r -> heldTools.contains(r.station()) || stockedTools.containsKey(r.station())).toList();
            var preferred = stockedTools.isEmpty() ? available : available.stream().filter(r -> heldTools.contains(r.station())).toList();
            var heldForecast = new CraftPlan.Forecast(raw, materials, preferred);
            CraftPlan.Forecast availableForecast = null, allForecast = null;
            for (var entry : left.entrySet()) {
                var key = entry.getKey();
                long amount = Math.min(entry.getValue(), room(key, contents));
                if (amount <= 0) continue;
                for (long chunk = fast ? amount : Math.min(64, amount); chunk > 0; chunk /= 2) {
                    var plan = heldForecast.trial(key, chunk);
                    if (plan.supplied() <= 0 && preferred != available) {
                        if (availableForecast == null) availableForecast = new CraftPlan.Forecast(raw, materials, available);
                        plan = availableForecast.trial(key, chunk);
                    }
                    if (plan.supplied() <= 0) {
                        if (missingStation == null && available.size() != recipes.size()) {
                            if (allForecast == null) allForecast = new CraftPlan.Forecast(raw, materials, recipes);
                            var possible = allForecast.trial(key, 1);
                            var missing = possible.steps().stream().filter(s -> s.state() == CraftPlan.State.READY)
                                    .map(CraftPlan.Step::station).filter(s -> !heldTools.contains(s) && !stockedTools.containsKey(s))
                                    .findFirst().orElse(null);
                            if (missing != null) missingStation = needsPickaxe && missing == CraftStation.STONECUTTER
                                    ? Reason.PICKAXE_REQUIRED : missing.missing();
                        }
                        break;
                    }
                    var tools = reserveTools(plan, stockedTools);
                    if (tools == null) { craftSpaceFailure = true; continue; }
                    var work = inventory.work(box, tools.values().stream().map(Tool::slot).toList());
                    var load = inventory.load(plan.withdrawals(), work, false);
                    if (load != null && inventory.fit(plan, load, work, fast)) {
                        crafting = new Crafting(plan, addSteps(plan, false), 0, tools);
                        if (!load.orders().isEmpty()) load(load, Leg.LOAD_CRAFT);
                        else startCraft();
                        return;
                    }
                    craftSpaceFailure = true;
                }
            }
        }
        if (!packing.isEmpty()) {
            fill(packing);
            return;
        }
        if (inBox.isEmpty()) {
            // Returning an unchanged empty box makes no progress. Never let that return lead back to NEXT.
            terminal = craftSpaceFailure ? new Terminal(Issue.STOPPED, Reason.INVENTORY_FULL)
                    : missingStation != null ? new Terminal(Issue.STOPPED, missingStation)
                    : new Terminal(stockIssue(left), Reason.NO_STOCK);
        }
        returnBox();
    }

    /** Reserve capacity, not inventory: only the current executable step can take a tool. */
    private Map<CraftStation, Tool> reserveTools(CraftPlan.Plan plan, Map<CraftStation, ItemIdentity> stocked) {
        var empty = inventory.work(box).reversed().stream().filter(i -> inventory.at(i).isEmpty()).iterator();
        var tools = new EnumMap<CraftStation, Tool>(CraftStation.class);
        for (var step : plan.steps()) {
            if (step.state() != CraftPlan.State.READY) continue;
            var station = step.station();
            if (tools.containsKey(station) || inventory.stationSlot(station) >= 0) continue;
            if (!empty.hasNext() || !stocked.containsKey(station)) return null;
            tools.put(station, new Tool(empty.next(), stocked.get(station)));
        }
        return tools;
    }

    private enum ReturnSpace { AVAILABLE, POSSIBLE_RELEASE, UNKNOWN, FULL, NO_MATCH }

    private ItemIdentity selectEmptyBox(Map<ItemIdentity, Long> stock, TransferController.Scope at) {
        var destinations = at.bucket().entries().entrySet().stream()
                .filter(e -> at.allowedKeys().contains(e.getKey())
                        && !ContainerResolver.isShulker(e.getKey()))
                .map(Map.Entry::getValue).toList();
        return findEmptyBox(stock, destinations, warehouse.categoryMembership(), !QuickOpen.available());
    }

    static ItemIdentity findEmptyBox(Map<ItemIdentity, Long> stock, List<StoredContainer> destinations,
                                     Rule.CategoryMembership categories) {
        return findEmptyBox(stock, destinations, categories, false);
    }

    static ItemIdentity findEmptyBox(Map<ItemIdentity, Long> stock, List<StoredContainer> destinations,
                                     Rule.CategoryMembership categories, boolean physical) {
        ItemIdentity best = null;
        var bestSpace = ReturnSpace.NO_MATCH;
        for (var key : stock.keySet()) {
            var box = key.stack();
            if (!ShulkerStacks.isEmptyBox(box) || physical && !PlacedBlockUse.placeable(box)) continue;
            var space = returnSpace(box, destinations, categories);
            if (space == ReturnSpace.AVAILABLE) return key;
            if (best == null || space.compareTo(bestSpace) < 0) {
                best = key;
                bestSpace = space;
            }
        }
        return best;
    }

    private static ReturnSpace returnSpace(ItemStack box, List<StoredContainer> destinations,
                                           Rule.CategoryMembership categories) {
        boolean release = false, otherSource = false;
        var fallback = ReturnSpace.NO_MATCH;
        for (var entry : destinations) {
            boolean accepts = entry.rule().accepts(box, categories);
            if (accepts) {
                if (!entry.scanned()) fallback = ReturnSpace.UNKNOWN;
                else if (fallback == ReturnSpace.NO_MATCH) fallback = ReturnSpace.FULL;
                // A filled box cannot merge into a stack of empty boxes.
                if (entry.hasRoom(box) && (box.getMaxStackSize() == 1
                        || entry.slots().stream().anyMatch(ItemStack::isEmpty))) return ReturnSpace.AVAILABLE;
            }
            if (!entry.hasStock(box)) continue;
            // Withdrawal selects a source independently of its deposit rule.
            if (!accepts) { otherSource = true; continue; }
            for (var slot : entry.slots()) {
                if (!StackEquivalence.sameItem(slot, box)) continue;
                if (slot.getCount() == 1) release = true;
                else otherSource = true;
            }
        }
        return release ? (otherSource ? ReturnSpace.POSSIBLE_RELEASE : ReturnSpace.AVAILABLE) : fallback;
    }

    private void takeBox() {
        if (emptyBox == null) { finishWithSurplus(Issue.EMPTY_BOXES, Reason.NONE); return; }
        var check = portable.placementReadiness(emptyBox.stack());
        if (check != Reason.NONE) { finishWithSurplus(Issue.STOPPED, check); return; }
        int candidate = inventory.newBoxSlot();
        if (candidate < 0 || inventory.work(candidate).isEmpty()) { finishWithSurplus(Issue.STOPPED, Reason.INVENTORY_FULL); return; }
        box = candidate;
        if (!warehouse.startPrepared(List.of(withdraw(emptyBox, 1)), List.of(box), inventory.snapshot())) { finish(Issue.STOPPED, Reason.INTERFERENCE); return; }
        leg = Leg.TAKE_BOX;
    }

    private void boxTaken() {
        var outcome = warehouse.results().getFirst();
        if (outcome.confirmed() == 1 && outcome.reason() == Reason.COMPLETED
                && inventory.matches(Map.of(box, emptyBox.stack()))) {
            leg = Leg.NEXT;
        } else if (outcome.confirmed() == 0 && outcome.reason() == Reason.NO_STOCK && inventory.matches()) {
            box = -1;
            leg = Leg.NEXT;
        } else {
            finish(Issue.STOPPED, failed(outcome.reason()));
        }
    }

    private void load(PreparationInventory.Load load, Leg next) {
        if (!warehouse.startPrepared(load.orders(), load.slots(), inventory.snapshot())) { finish(Issue.STOPPED, Reason.INTERFERENCE); return; }
        loading = load;
        leg = next;
    }

    private void stockTaken() {
        var outcomes = warehouse.results();
        if (outcomes.size() != loading.orders().size()) { finish(Issue.STOPPED, Reason.INTERFERENCE); return; }
        var changes = new LinkedHashMap<Integer, ItemStack>();
        boolean shortfall = false;
        for (int i = 0; i < outcomes.size(); i++) {
            var outcome = outcomes.get(i);
            if (outcome.reason() != Reason.COMPLETED && outcome.reason() != Reason.NO_STOCK) {
                finish(Issue.STOPPED, outcome.reason()); return;
            }
            int slot = loading.slots().get(i);
            if (outcome.confirmed() > 0) {
                var old = changes.getOrDefault(slot, inventory.at(slot));
                changes.put(slot, outcome.order().item().copyWithCount(old.getCount() + (int) outcome.confirmed()));
            }
            if (outcome.confirmed() < outcome.order().amount()) {
                shortfall = true;
            }
        }
        if (!inventory.matches(changes)) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        if (leg == Leg.LOAD_CRAFT && !shortfall) startCraft();
        else {
            // A live shortfall invalidates the old dependency allocation. Replan from newly synced stock.
            crafting = null;
            leg = Leg.NEXT;
        }
    }

    private List<PortableShulker.Task> fillTasks(Map<ItemIdentity, Long> left, List<ItemStack> contents) {
        var tasks = new ArrayList<PortableShulker.Task>();
        var capacity = new ArrayList<>(contents);
        var need = new LinkedHashMap<>(left);
        for (int slot : inventory.work(box)) {
            var item = inventory.at(slot);
            if (item.isEmpty()) continue;
            var key = ItemIdentity.of(item);
            int n = (int) Math.min(Math.min(need.getOrDefault(key, 0L), item.getCount()), room(key, capacity));
            if (n <= 0) continue;
            tasks.add(new PortableShulker.Task(slot, item, n));
            PackCapacity.reserve(item, capacity, n);
            need.merge(key, -(long) n, Long::sum);
        }
        return List.copyOf(tasks);
    }

    private void fill(List<PortableShulker.Task> tasks) {
        if (!permitOpen()) return;
        filling = tasks;
        gatherCraftOutput = false;
        if (!portable.startBatch(box, inventory.at(box), filling, true, InventoryProfilesSlots.optimizationAvailable())) finish(Issue.STOPPED, Reason.OPEN_FAILED);
        else leg = Leg.FILL;
    }

    private void filled() {
        var outcome = portable.result();
        if (outcome == null || outcome.reason() != Reason.COMPLETED
                || outcome.moved() != filling.stream().mapToInt(PortableShulker.Task::amount).sum()) {
            finish(Issue.STOPPED, outcome == null ? Reason.INTERFERENCE : failed(outcome.reason())); return;
        }
        var changed = new LinkedHashMap<Integer, ItemStack>();
        for (var task : filling) {
            var old = inventory.at(task.stagingSlot());
            changed.put(task.stagingSlot(), TransferInventory.stack(old, old.getCount() - task.amount()));
            inBox.merge(ItemIdentity.of(old), (long) task.amount(), Long::sum);
        }
        var liveBox = player.getInventory().getItem(box);
        if (!PortableShulker.sameBoxShell(emptyBox.stack(), liveBox) || !inBox.equals(count(ShulkerStacks.items(liveBox).toList()))) {
            finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return;
        }
        changed.put(box, liveBox);
        if (!inventory.matches(changed)) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        for (var task : filling) surplus.remove(ItemIdentity.of(task.item()), task.amount());
        leg = Leg.NEXT;
    }

    private void startCraft() {
        // Only called for a plan built with the explicit craft option. Wait without consuming evidence.
        while (crafting.step() < crafting.plan().steps().size()
                && crafting.plan().steps().get(crafting.step()).state() != CraftPlan.State.READY) crafting = crafting.next();
        if (crafting.step() == crafting.plan().steps().size()) {
            gatherCraftOutput = StashRouteConfig.get().fastCrafting();
            crafting = null;
            leg = Leg.NEXT;
            return;
        }
        if (!inventory.matches()) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        var step = crafting.plan().steps().get(crafting.step());
        // A successful ingredient withdrawal can have revealed less stock than was cached.
        // Keep newly scarce materials for their own target instead of committing the old plan.
        var usable = usableHeld(inventory.counts(box), left());
        for (var input : step.inputs()) {
            if (usable.merge(ItemIdentity.of(input.item()), -step.runs(), Long::sum) < 0) {
                crafting = null;
                leg = Leg.NEXT;
                return;
            }
        }
        int slot = inventory.stationSlot(step.station());
        if (slot < 0) {
            var tool = crafting.tools().get(step.station());
            if (tool == null || !inventory.at(tool.slot()).isEmpty()
                    || !warehouse.startPrepared(List.of(withdraw(tool.item(), 1)), List.of(tool.slot()), inventory.snapshot())) {
                finish(Issue.STOPPED, Reason.SOURCE_CHANGED);
            } else leg = Leg.TAKE_STATION;
            return;
        }
        if (!permitOpen()) { if (active()) leg = Leg.CRAFT_WAIT; return; }
        if (!craftMenu.start(step.station(), slot, step.output(), step.inputs(), (int) step.runs(),
                inventory.work(box, crafting.toolSlots()))) {
            finish(Issue.STOPPED, craftMenu.needsReconnect() ? Reason.PORTABLE_RECONNECT : Reason.OPEN_FAILED);
            return;
        }
        leg = Leg.CRAFT;
    }

    private void crafted() {
        var live = craftMenu.result();
        if (live == null) { finish(Issue.STOPPED, Reason.INTERFERENCE); return; }
        var step = crafting.plan().steps().get(crafting.step());
        if (!inventory.acceptTool(craftMenu.usedToolSlot()) || !inventory.adoptCraft(box, step, live.repetitions())) {
            surplusUncertain = live.repetitions() > 0;
            finish(Issue.STOPPED, Reason.SOURCE_CHANGED);
            return;
        }
        surplus.crafted(step, live.repetitions());
        if (live.reason() != Reason.COMPLETED || live.repetitions() != step.runs()) {
            var cause = failed(live.reason());
            if (cause == Reason.INVENTORY_FULL || cause == Reason.NO_STOCK) finishWithSurplus(Issue.STOPPED, cause);
            else finish(Issue.STOPPED, cause);
            return;
        }
        crafting = crafting.next();
        startCraft();
    }

    private void stationTaken() {
        var step = crafting.plan().steps().get(crafting.step());
        var tool = crafting.tools().get(step.station());
        var results = warehouse.results();
        if (tool == null || results.size() != 1) { finish(Issue.STOPPED, Reason.INTERFERENCE); return; }
        var outcome = results.getFirst();
        if (outcome.confirmed() == 1 && outcome.reason() == Reason.COMPLETED
                && inventory.matches(Map.of(tool.slot(), tool.item().stack()))) {
            inventory.holdTool(tool.slot());
            startCraft();
        } else if (outcome.confirmed() == 0 && outcome.reason() == Reason.NO_STOCK && inventory.matches()) {
            crafting = null;
            leg = Leg.NEXT;
        } else {
            finish(Issue.STOPPED, failed(outcome.reason()));
        }
    }

    private void recordCraft(PortableCrafting.Result live) {
        var step = crafting.plan().steps().get(crafting.step());
        if (live.repetitions() < 0 || live.repetitions() > step.runs()) return;
        var index = crafting.historyOffset() + crafting.step();
        var row = history.get(index);
        var state = live.repetitions() == row.runs() ? StepState.DONE
                : live.repetitions() > 0 ? StepState.PARTIAL : StepState.NOT_RUN;
        history.set(index, new PreparationResult.Step(row.output(), row.yield(), row.runs(), live.repetitions(), state, row.requires()));
    }

    private void returnBox() {
        if (!inventory.matches() || !warehouse.startPrepared(List.of(new TransferOrder(TransferOrder.Direction.DEPOSIT,
                box, inventory.at(box), 1)), List.of(), inventory.snapshot())) { finish(Issue.RETURN_FAILED, Reason.SOURCE_CHANGED); return; }
        leg = Leg.STORE;
    }

    private boolean creditReturn() {
        var outcomes = warehouse.results();
        if (box < 0 || outcomes.size() != 1) return false;
        var receipt = outcomes.getFirst();
        var order = receipt.order();
        if (receipt.confirmed() != 1 || order.direction() != TransferOrder.Direction.DEPOSIT
                || order.inventorySlot() != box || order.amount() != 1
                || !StackEquivalence.matches(order.item(), inventory.at(box))) return false;
        // Don't let a different inventory slot invalidate a confirmed destination receipt.
        inBox.forEach((key, n) -> stored.merge(key, n, Long::sum));
        progress = null;
        inBox.clear();
        return true;
    }

    private void returned() {
        if (!creditReturn()) { finish(Issue.RETURN_FAILED, failed(warehouse.status().reason())); return; }
        if (!inventory.matches(Map.of(box, ItemStack.EMPTY))) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        box = -1;
        if (terminal != null) finishWithSurplus(terminal.issue(), terminal.cause());
        else leg = Leg.NEXT;
    }

    /** Entry only from confirmed idle terminal paths: never return materials while another step may use them. */
    private void finishWithSurplus(Issue issue, Reason cause) {
        if (!dev.stashroute.client.StashRouteConfig.get().returnCraftSurplus() || surplus.isEmpty()) { finish(issue, cause); return; }
        if (!inventory.matches()) { finish(Issue.STOPPED, Reason.SOURCE_CHANGED); return; }
        terminal = new Terminal(issue, cause);
        if (box >= 0) {
            returnBox();
            return;
        }
        surplusOrders = surplus.deposits(inventory.work(-1), inventory::at);
        if (surplusOrders.isEmpty()) {
            surplusUncertain = true;
            finish(issue, cause);
        } else if (warehouse.startPrepared(surplusOrders, List.of(), inventory.snapshot())) {
            // Audit before moving these same ingredients between the carried and stored ledgers.
            surplusMissing = auditMissing(issue);
            leg = Leg.SURPLUS;
        } else {
            surplusCause = Reason.INTERFERENCE;
            finish(issue, cause);
        }
    }

    private void settleSurplus() {
        var receipts = warehouse.results();
        var changes = new LinkedHashMap<Integer, ItemStack>();
        boolean valid = receipts.size() == surplusOrders.size();
        for (int i = 0; i < Math.min(receipts.size(), surplusOrders.size()); i++) {
            var receipt = receipts.get(i);
            var expected = surplusOrders.get(i);
            var reported = receipt.order();
            long n = receipt.confirmed();
            if (reported.direction() != expected.direction() || reported.inventorySlot() != expected.inventorySlot()
                    || reported.amount() != expected.amount() || !StackEquivalence.matches(reported.item(), expected.item())
                    || n < 0 || n > expected.amount()) {
                valid = false;
                break;
            }
            if (n == 0) continue;
            var old = inventory.at(expected.inventorySlot());
            var item = ItemIdentity.of(expected.item());
            surplusStored.merge(item, n, Long::sum);
            surplus.remove(item, n);
            changes.put(expected.inventorySlot(), TransferInventory.stack(old, old.getCount() - (int) n));
        }
        // The warehouse receipt proves a credit even if a subsequent interference invalidates the
        // backpack snapshot. Only advertise leftover provenance as physically carried when verified.
        var status = warehouse.status();
        surplusCause = stop != null ? stop : status.reason() == Reason.COMPLETED ? Reason.NONE : failed(status.reason());
        if (!valid || !sameInventorySession() || !inventory.matches(changes) || status.manualRecovery()
                || !idleInventory() || status.reason() == Reason.COMPLETED && !surplus.isEmpty()) {
            surplusUncertain = !surplus.isEmpty() || !valid;
            if (surplusCause == Reason.NONE) surplusCause = Reason.SOURCE_CHANGED;
        }
        finish(stop == null ? terminal.issue() : Issue.STOPPED, stop == null ? terminal.cause() : stop);
    }

    private boolean sameInventorySession() {
        return client.player == player && client.level == level && client.getConnection() == connection;
    }

    private boolean idleInventory() {
        return ClientUi.screen(client) == null && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty();
    }

    private Map<ItemIdentity, Long> left() {
        var left = new LinkedHashMap<ItemIdentity, Long>();
        request.targets().forEach((key, amount) -> {
            long n = amount - stored.getOrDefault(key, 0L) - inBox.getOrDefault(key, 0L);
            if (n > 0) left.put(key, n);
        });
        return left;
    }

    private boolean potential(Map<ItemIdentity, Long> left, Map<ItemIdentity, Long> stock) {
        var held = inventory.counts(-1);
        if (hasDirect(left, stock, held)) return true;
        if (!request.craft()) return false;
        var raw = craftStock(stock, left, emptyBox);
        var materials = usableHeld(held, left);
        var forecast = new CraftPlan.Forecast(raw, materials, recipeSnapshot.recipes());
        return left.keySet().stream().anyMatch(key -> packable(key) && forecast.trial(key, 1).supplied() > 0);
    }

    private static boolean hasDirect(Map<ItemIdentity, Long> left, Map<ItemIdentity, Long> stock, Map<ItemIdentity, Long> held) {
        return left.keySet().stream().anyMatch(key -> packable(key)
                && (stock.getOrDefault(key, 0L) > 0 || held.getOrDefault(key, 0L) > 0));
    }

    private Issue stockIssue(Map<ItemIdentity, Long> left) {
        return !left.isEmpty() && left.keySet().stream().noneMatch(ProjectionPreparation::packable) ? Issue.NOT_PACKABLE : Issue.STOCK;
    }

    private int room(ItemIdentity item, List<ItemStack> slots) {
        if (request.singleItem() && slots.stream().anyMatch(stack -> !stack.isEmpty() && !item.matches(stack))) return 0;
        return PackCapacity.room(item.stack(), slots);
    }
    private static boolean packable(ItemIdentity key) { return key.itemType().canFitInsideContainerItems(); }

    private static Map<ItemIdentity, Long> craftStock(Map<ItemIdentity, Long> stock, Map<ItemIdentity, Long> left,
                                                       ItemIdentity packingBox) {
        var raw = new LinkedHashMap<>(stock);
        // Stock promised to other outstanding projection materials is not a recipe ingredient.
        left.forEach((key, count) -> raw.computeIfPresent(key, (ignored, available) -> Math.max(0, available - count)));
        if (packingBox != null) raw.computeIfPresent(packingBox, (ignored, available) -> Math.max(0, available - 1));
        return raw;
    }

    static Map<ItemIdentity, Long> usableHeld(Map<ItemIdentity, Long> held, Map<ItemIdentity, Long> left) {
        var materials = new LinkedHashMap<>(held);
        left.forEach((key, count) -> materials.computeIfPresent(key, (ignored, available) ->
                Math.max(0, available - count)));
        return materials;
    }

    private static List<ItemStack> boxSlots(ItemStack box) {
        var contents = new ArrayList<>(ShulkerStacks.slots(box));
        while (contents.size() < 27) contents.add(ItemStack.EMPTY);
        return contents;
    }

    private static Map<ItemIdentity, Long> stock(TransferController.Scope scope) {
        var stocks = new LinkedHashMap<ItemIdentity, Long>();
        for (var entry : scope.bucket().entries().entrySet()) {
            if (!scope.allowedKeys().contains(entry.getKey())) continue;
            var slots = entry.getValue().slots();
            if (slots != null) count(slots).forEach((key, n) -> stocks.merge(key, n, Long::sum));
        }
        return stocks;
    }

    private static Map<ItemIdentity, Long> count(List<ItemStack> items) {
        var counts = new LinkedHashMap<ItemIdentity, Long>();
        for (var stack : items) if (!stack.isEmpty()) counts.merge(ItemIdentity.of(stack), (long) stack.getCount(), Long::sum);
        return counts;
    }

    private boolean permitOpen() {
        if (openFence.getAsBoolean()) { fenceTicks = 0; return true; }
        if (++fenceTicks >= 100) finish(Issue.STOPPED, Reason.OPEN_FENCE);
        return false;
    }

    private int addSteps(CraftPlan.Plan plan, boolean diagnostic) {
        int offset = history.size();
        for (var step : plan.steps()) {
            // Keep the executed plan and final shortage audit, not duplicate speculation from each batch.
            if (!diagnostic && step.state() != CraftPlan.State.READY) break;
            var state = step.state() == CraftPlan.State.READY ? StepState.NOT_RUN : StepState.valueOf(step.state().name());
            if (diagnostic && recipeSnapshot.limited() && state == StepState.NO_RECIPE
                    && request.targets().containsKey(ItemIdentity.of(step.output()))) state = StepState.RESTRICTED;
            history.add(new PreparationResult.Step(ItemIdentity.of(step.output()), step.output().getCount(), step.runs(), 0,
                    state, step.requires().stream().map(id -> id + offset).toList()));
        }
        return offset;
    }

    private boolean legRecovery() {
        return switch (leg) {
            case CRAFT -> craftMenu.manualRecovery();
            case FILL -> portable.manualRecovery();
            case TAKE_BOX, TAKE_DIRECT, LOAD_CRAFT, TAKE_STATION, STORE, SURPLUS -> warehouse.status().manualRecovery();
            default -> false;
        };
    }

    private Reason activeReason() {
        return switch (leg) {
            case CRAFT -> craftMenu.result() == null ? Reason.INTERFERENCE : failed(craftMenu.result().reason());
            case FILL -> portable.result() == null ? Reason.INTERFERENCE : failed(portable.result().reason());
            case TAKE_BOX, TAKE_DIRECT, LOAD_CRAFT, TAKE_STATION, STORE, SURPLUS -> failed(warehouse.status().reason());
            default -> Reason.INTERFERENCE;
        };
    }

    private Map<ItemIdentity, Long> auditMissing(Issue issue) {
        if (!request.craft() || issue != Issue.STOCK && issue != Issue.NOT_PACKABLE) return Map.of();
        var left = left();
        left.keySet().removeIf(key -> !packable(key));
        var held = inventory.counts(box);
        var current = scope.get();
        var currentStock = current == null ? Map.<ItemIdentity, Long>of() : stock(current);
        var audit = CraftPlan.plan(left, craftStock(currentStock, left, box < 0 && current != null ? selectEmptyBox(currentStock, current) : null),
                usableHeld(held, left), recipeSnapshot.recipes());
        addSteps(audit, true);
        return audit.missing();
    }

    private void finish(Issue issue, Reason cause) {
        var missing = surplusMissing == null ? auditMissing(issue) : surplusMissing;
        boolean recovery = legRecovery() || sameInventorySession() && !idleInventory();
        if (leg == Leg.CRAFT && craftMenu.result() != null && craftMenu.result().repetitions() > 0 && (stop != null || recovery)) {
            // Some results may have been confirmed before a stop, without an adoptable work snapshot.
            surplusUncertain = true;
        }
        boolean current = sameInventorySession();
        boolean remainderVerified = !surplusUncertain && (surplus.isEmpty() || current && inventory.matches());
        Map<ItemIdentity, Long> remaining = remainderVerified ? surplus.carried(inventory.counts(box)) : Map.of();
        if (surplusCause == Reason.NONE && !remaining.isEmpty() && issue != Issue.COMPLETE) surplusCause = cause;
        result = new PreparationResult(request, stored, missing, history, current ? inventory.liveContents() : Map.of(),
                surplusStored, remaining, surplusCause, !remainderVerified, issue, cause, recovery);
        request = null;
        initial = null;
        level = null;
        player = null;
        connection = null;
        inventory = null;
        recipeSnapshot = null;
        filling = List.of();
        loading = null;
        crafting = null;
        terminal = null;
        surplusMissing = null;
        surplusOrders = List.of();
        surplus.clear();
        surplusStored.clear();
    }

    private static Reason failed(Reason reason) { return reason == Reason.COMPLETED || reason == Reason.NONE ? Reason.INTERFERENCE : reason; }
    private static TransferOrder withdraw(ItemIdentity item, long count) {
        return new TransferOrder(TransferOrder.Direction.WITHDRAW, -1, item.stack(), count);
    }
    private static long sum(Map<ItemIdentity, Long> counts) { return counts.values().stream().mapToLong(Long::longValue).sum(); }
}

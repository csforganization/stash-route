package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.client.StashRouteConfig;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.transfer.TransferController.Reason;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/** One batch of fixed-grid recipes in a server-opened portable workbench. Client thread only. */
public final class PortableCrafting {
    private static final int CELLS = 9, FIRST_CELL = 1, FIRST_PLAYER = FIRST_CELL + CELLS;
    private static final int PLAYER = TransferMenu.PLAYER_SLOTS, SLOTS = FIRST_PLAYER + PLAYER, WAIT = 100;
    private static final int RESULT = CraftingMenu.RESULT_SLOT;

    public record Input(int cell, ItemStack item) {
        public Input { item = Objects.requireNonNull(item, "item").copy(); }
        @Override public ItemStack item() { return item.copy(); }
        ItemStack remainder() {
            var template = item.getItem().getCraftingRemainder();
            return template == null ? ItemStack.EMPTY : template.create();
        }
    }

    public record Result(int repetitions, Reason reason) {}

    private record Bound(AbstractContainerMenu menu, AbstractContainerScreen<?> screen, Slot[] slots, int[] playerSlots,
                         int[] workSlots, ItemStack[] items) {}
    record Placement(int slot, int button, ItemStack after, ItemStack carried) {}
    record IngredientMove(int source, int cellSlot, ItemStack stack, PickupPlanner.Plan plan) {}
    record Deposit(int slot, int count) {}
    private record Repetition(int count, List<Placement> fill, CraftBatch.Collection collection,
                              List<Placement> returns, boolean fast) {
        int end() { return fill.size() + collection.clicks() + returns.size(); }
    }
    private record PlannedClick(int slot, int button, ContainerInput input, ItemStack before, Evidence evidence) {}

    private final Minecraft client;
    private final PlacedBlockUse placement;
    private int usedToolSlot = -1;
    private LocalPlayer player;
    private ClientLevel level;
    private ClientPacketListener connection;
    private WeakReference<ClientPacketListener> ambiguousOpen;
    private Bound bound;
    private ItemStack[] beforeOpen;
    private ItemStack output, cursor;
    private List<Input> inputs;
    private List<Integer> workSlots;
    private int stationSlot, requested, completed, ticks, state, step;
    private CraftStation station;
    private Repetition repetition;
    private Evidence pending;
    private final ArrayDeque<Evidence> sentTail = new ArrayDeque<>();
    private Result result;
    private Reason stopping;
    private boolean manualRecovery, sending;

    public PortableCrafting(Minecraft client, PlacedBlockUse placement) {
        this.client = Objects.requireNonNull(client, "client");
        this.placement = Objects.requireNonNull(placement, "placement");
    }

    boolean placing() { return active() && placement.active(); }
    int usedToolSlot() { return usedToolSlot; }

    /** Player-inventory indices, not menu slots. The owner serializes opens and excludes locked work slots. */
    boolean start(CraftStation station, int stationSlot, ItemStack output, List<Input> inputs, int repetitions,
                  List<Integer> workSlots) {
        var current = client.player;
        var world = client.level;
        var listener = client.getConnection();
        if (active() || placement.active() || needsReconnect() || !client.isWindowActive() || world == null || listener == null
                || client.gameMode == null || current == null || !canOperate(current) || !idle(current)
                || !playerSlot(stationSlot) || !validStack(output) || repetitions <= 0
                || inputs == null || inputs.isEmpty() || inputs.size() > CELLS
                || workSlots == null || workSlots.isEmpty() || workSlots.size() >= PLAYER) return false;
        var cells = new boolean[CELLS];
        for (var input : inputs) {
            if (input == null || input.cell < 0 || input.cell >= CELLS || cells[input.cell]
                    || !validStack(input.item) || input.item.getCount() != 1) return false;
            cells[input.cell] = true;
        }
        if (station == CraftStation.STONECUTTER && (inputs.size() != 1 || inputs.getFirst().cell != 0)) return false;
        var inventory = current.getInventory();
        int selectedSlot = inventory.getSelectedSlot();
        if (!playerSlot(selectedSlot)) return false;
        var used = new boolean[PLAYER];
        used[stationSlot] = used[selectedSlot] = true;
        for (Integer slot : workSlots) {
            if (slot == null || !playerSlot(slot) || used[slot]) return false;
            used[slot] = true;
        }
        int menuSlot = QuickOpen.menuSlot(stationSlot);
        if (menuSlot < 0 || menuSlot >= current.inventoryMenu.slots.size()) return false;
        var selected = current.inventoryMenu.getSlot(menuSlot);
        var tool = inventory.getItem(stationSlot);
        if (!validStack(tool) || !tool.is(station.item()) || selected.container != inventory
                || selected.getContainerSlot() != stationSlot || !same(selected.getItem(), tool)) return false;

        this.beforeOpen = new ItemStack[PLAYER];
        for (int i = 0; i < PLAYER; i++) beforeOpen[i] = inventory.getItem(i).copy();
        this.player = current;
        this.level = world;
        this.connection = listener;
        this.stationSlot = stationSlot;
        this.station = station;
        this.output = output.copy();
        this.inputs = inputs.stream().sorted(Comparator.comparingInt(Input::cell)).toList();
        this.workSlots = List.copyOf(workSlots);
        this.requested = repetitions;
        completed = 0;
        manualRecovery = false;
        result = null;
        ticks = WAIT;
        usedToolSlot = -1;
        if (!QuickOpen.available()) {
            var reason = placement.start(stationSlot, tool, workSlots);
            if (reason != Reason.NONE) finish(reason, false);
            else beforeOpen[stationSlot] = TransferInventory.stack(tool, tool.getCount() - 1);
            return true;
        }
        try {
            QuickOpen.open(menuSlot);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            finish(Reason.NETWORK_ERROR, true);
        }
        return true;
    }

    public Result result() { return result; }
    public boolean active() { return connection != null; }
    public boolean manualRecovery() { return manualRecovery; }
    /** True only during the synchronous send of this transaction's own click or verified-empty close. */
    public boolean sending() { return sending; }

    public boolean needsReconnect() {
        var listener = client.getConnection();
        return listener != null && ambiguousOpen != null && ambiguousOpen.get() == listener;
    }

    /** Call before competing actions; their effects cannot be attributed to our pending click. */
    public void invalidate() { if (active()) finish(Reason.INTERFERENCE, true); }

    /** Settle only the already-sent clicks; do not send a new wave or close. */
    public void requestStop(Reason reason) {
        if (!active() || stopping != null) return;
        stopping = Objects.requireNonNull(reason, "reason");
        if (pending == null) finish(stopping, bound == null || !matchesLive());
    }

    public void tick() {
        if (placing()) {
            var end = placement.tick();
            if (end != null) {
                usedToolSlot = placement.toolSlot();
                finish(end, !placement.settled());
                return;
            }
            if (placement.handlingInventory()) return;
        }
        if (!mayRead()) return;
        if (bound == null) {
            if (!openingLive()) invalidate();
            else if (--ticks <= 0) finish(Reason.OPEN_FAILED, true);
        } else if (!matchesLive()) invalidate();
        else if (pending != null) {
            if (--ticks <= 0) finish(Reason.TIMEOUT, true);
        } else advance();
    }

    public void onContent(int menuId, int stateId, List<ItemStack> items, ItemStack carried) {
        if (!mayRead()) return;
        if (menuId == player.inventoryMenu.containerId) {
            checkUnchanged();
            return;
        }
        // Once bound, vanilla 26.2 sends full state on state disagreement. Do not treat it as a click ack.
        if (bound != null || (bound = bind(menuId, stateId, items, carried)) == null) invalidate();
        else {
            state = stateId;
            cursor = carried.copy();
            if (!matchesLive()) invalidate();
        }
    }

    public void onSlot(int menuId, int stateId, int slot, ItemStack item) {
        if (!mayRead()) return;
        if (menuId == player.inventoryMenu.containerId) {
            checkUnchanged();
        } else if (pending == null || menuId != bound.menu.containerId || slot < 0 || slot >= bound.slots.length
                || stateId != bound.menu.getStateId() || !same(item, bound.slots[slot].getItem())
                || !pending.slot(stateId, slot, item)) {
            invalidate();
        } else {
            state = stateId;
            bound.items[slot] = item.copy();
            if (!matchesLive()) invalidate();
            else if (pending.complete()) settle();
        }
    }

    public void onCursor(ItemStack item) {
        if (!mayRead()) return;
        if (bound == null) {
            if (!item.isEmpty() || !openingLive()) invalidate();
        } else if (pending == null || !same(item, bound.menu.getCarried()) || !pending.cursor(item)) {
            invalidate();
        } else {
            cursor = item.copy();
            if (!matchesLive()) {
                invalidate();
                return;
            }
            settle();
        }
    }

    private void settle() {
        boolean selectedRecipe = pending.selectRecipe;
        completed += pending.credit;
        pending = sentTail.pollFirst();
        if (!selectedRecipe && ++step == repetition.end()) {
            if (!emptyTable()) {
                invalidate();
                return;
            }
            repetition = null;
        }
        if (pending != null) ticks = WAIT;
        else if (stopping != null) finish(stopping, false);
    }

    public void onPlayerInventory(int slot, ItemStack item) {
        if (!mayRead()) return;
        // This stateless update can invalidate the snapshot, but can't substitute for a menu delta.
        if (playerSlot(slot) && !same(item, bound == null ? beforeOpen[slot] : bound.items[bound.playerSlots[slot]])) {
            invalidate();
        } else checkUnchanged();
    }

    private Bound bind(int menuId, int stateId, List<ItemStack> items, ItemStack carried) {
        if (!openingLive() || !(ClientUi.screen(client) instanceof AbstractContainerScreen<?> screen)
                || screen.getMenu().containerId != menuId || !carried.isEmpty()) return null;
        var menu = screen.getMenu();
        if (!TransferMenu.contentApplied(menu, stateId, items, carried)) return null;
        int first = playerStart();
        for (int i = 0; i < first; i++) if (!items.get(i).isEmpty()) return null;
        var mapping = menu instanceof CraftingMenu crafting ? playerMapping(crafting, player.getInventory())
                : menu instanceof StonecutterMenu stone ? stoneMapping(stone, player.getInventory()) : null;
        if (mapping == null) return null;
        for (int i = 0; i < PLAYER; i++) if (!same(items.get(mapping[i]), beforeOpen[i])) return null;
        return new Bound(menu, screen, menu.slots.toArray(Slot[]::new), mapping,
                workSlots.stream().mapToInt(i -> mapping[i]).toArray(), items.stream().map(ItemStack::copy).toArray(ItemStack[]::new));
    }

    static int[] playerMapping(CraftingMenu menu, Inventory inventory) {
        if (menu.getGridWidth() != 3 || menu.getGridHeight() != 3 || menu.slots.size() != SLOTS) return null;
        var resultSlot = menu.getSlot(RESULT);
        if (!(resultSlot instanceof ResultSlot) || !(resultSlot.container instanceof ResultContainer)
                || resultSlot.getContainerSlot() != 0) return null;
        var grid = menu.getSlot(FIRST_CELL).container;
        if (!(grid instanceof CraftingContainer crafting) || crafting.getWidth() != 3 || crafting.getHeight() != 3
                || grid.getContainerSize() != CELLS) return null;
        var mapping = new int[PLAYER];
        Arrays.fill(mapping, -1);
        for (int i = 0; i < SLOTS; i++) {
            var slot = menu.getSlot(i);
            int index = slot.getContainerSlot();
            if (slot.index != i) return null;
            if (i >= FIRST_PLAYER) {
                if (slot.container != inventory || !playerSlot(index) || mapping[index] != -1) return null;
                mapping[index] = i;
            } else if (i != RESULT && (slot.container != grid || index != i - FIRST_CELL)) return null;
        }
        return mapping;
    }

    private static int[] stoneMapping(StonecutterMenu menu, Inventory inventory) {
        int first = StonecutterMenu.RESULT_SLOT + 1;
        if (menu.slots.size() != first + PLAYER) return null;
        var input = menu.getSlot(StonecutterMenu.INPUT_SLOT);
        var result = menu.getSlot(StonecutterMenu.RESULT_SLOT);
        if (input.container != menu.container || input.getContainerSlot() != 0 || input.index != StonecutterMenu.INPUT_SLOT
                || !(result.container instanceof ResultContainer) || result.getContainerSlot() != 1
                || result.index != StonecutterMenu.RESULT_SLOT) return null;
        var mapping = new int[PLAYER];
        Arrays.fill(mapping, -1);
        for (int i = first; i < menu.slots.size(); i++) {
            var slot = menu.getSlot(i);
            int index = slot.getContainerSlot();
            if (slot.index != i || slot.container != inventory || !playerSlot(index) || mapping[index] != -1) return null;
            mapping[index] = i;
        }
        return mapping;
    }

    private int playerStart() { return station == CraftStation.TABLE ? FIRST_PLAYER : StonecutterMenu.RESULT_SLOT + 1; }
    private int resultSlot() { return station == CraftStation.TABLE ? RESULT : StonecutterMenu.RESULT_SLOT; }
    private int inputSlot(Input input) { return station == CraftStation.TABLE ? input.cell + FIRST_CELL : StonecutterMenu.INPUT_SLOT; }

    private void advance() {
        if (repetition == null) {
            if (!emptyTable()) {
                invalidate();
                return;
            }
            if (completed == requested) {
                close(Reason.COMPLETED);
                return;
            }
            Reason shortage = planNext();
            if (shortage == Reason.INTERFERENCE) {
                invalidate();
                return;
            }
            if (shortage != Reason.NONE) {
                close(shortage);
                return;
            }
            step = 0;
        }
        int fill = repetition.fill.size();
        if (step < fill) {
            if (repetition.fast && sendFillBatch()) return;
            var place = repetition.fill.get(step);
            if (!placementAllowed(place, cursor)) {
                invalidate();
                return;
            }
            send(place.slot, place.button, placementEvidence(step, state));
        } else if (station == CraftStation.STONECUTTER && step == fill && bound.items[resultSlot()].isEmpty()) selectStoneRecipe();
        else if (step < fill + repetition.collection.clicks()) collectResult(step - fill);
        else returnContainer(step - fill - repetition.collection.clicks());
    }

    // The server leaves one fixed container in each consumed cell. Pick it up only after
    // the exact result and all grid deltas were confirmed, then deposit into reserved slots.
    private void returnContainer(int offset) {
        var move = repetition.returns.get(offset);
        int slot = move.slot;
        if (!placementAllowed(move, cursor)) { invalidate(); return; }
        Evidence evidence;
        if (slot < FIRST_PLAYER) {
            if (!cursor.isEmpty() || !same(bound.items[slot], move.carried)) { invalidate(); return; }
            evidence = Evidence.pickupContainer(state, slot, move.carried);
        } else {
            var target = bound.items[slot];
            if (cursor.isEmpty() || !TransferInventory.sameItem(cursor, move.after)
                    || Math.min(cursor.getCount(), room(target, cursor, inventoryLimit(slot, cursor)))
                    != move.after.getCount() - target.getCount()) { invalidate(); return; }
            evidence = Evidence.inventory(state, slot, move.after, move.carried);
        }
        if (offset + 1 == repetition.returns.size()) evidence.credit(1);
        send(slot, 0, evidence);
    }

    private void selectStoneRecipe() {
        var menu = (StonecutterMenu) bound.menu;
        if (!exactGrid(repetition.count) || !cursor.isEmpty() || menu.getSelectedRecipeIndex() != -1) { invalidate(); return; }
        var context = SlotDisplayContext.fromLevel(level);
        var visible = menu.getVisibleRecipes().entries();
        for (int index = 0; index < visible.size(); index++) {
            var display = visible.get(index).recipe().optionDisplay();
            if (!same(output, CraftRecipes.stoneOutput(display, context, level.enabledFeatures()))) continue;
            try {
                pending = Evidence.stoneSelection(state, output);
                ticks = WAIT;
                sending = true;
                connection.send(new ServerboundContainerButtonClickPacket(menu.containerId, index));
            } catch (RuntimeException failure) {
                finish(Reason.NETWORK_ERROR, true);
            } finally { sending = false; }
            return;
        }
        invalidate();
    }

    private void collectResult(int offset) {
        int remaining = repetition.count;
        for (var take : repetition.collection.takes()) {
            if (offset < take.clicks()) {
                sendTake(take, offset, remaining);
                return;
            }
            offset -= take.clicks();
            remaining -= take.runs();
        }
        var actual = bound.items[RESULT];
        if (offset != 0 || remaining != repetition.collection.shiftRuns() || !cursor.isEmpty()
                || !collectible(remaining)) {
            invalidate();
            return;
        }
        // Recheck the real destination stacks, including all confirmed seeds.
        var targets = CraftBatch.destinations(bound.items, FIRST_PLAYER, bound.workSlots, actual,
                remaining, i -> bound.slots[i].getMaxStackSize(actual),
                i -> bound.slots[i].isActive() && bound.slots[i].mayPlace(actual));
        if (targets == null) {
            invalidate();
            return;
        }
        send(RESULT, 0, ContainerInput.QUICK_MOVE, Evidence.batch(state, inputs, actual, remaining, targets).credit(remaining));
    }

    private boolean collectible(int remaining) {
        if (!exactGrid(remaining)) return false;
        // A returned container may itself have a crafting recipe. This phase only deposits
        // the confirmed cursor stack and removes the containers. Never take their preview.
        if (remaining == 0) return !repetition.returns.isEmpty() || bound.items[resultSlot()].isEmpty();
        return same(bound.items[resultSlot()], output) && bound.slots[resultSlot()].isActive()
                && bound.slots[resultSlot()].mayPickup(player);
    }

    private void sendTake(CraftBatch.Take take, int offset, int beforeRuns) {
        int collected = Math.min(offset, take.runs());
        int carriedCount = collected * output.getCount();
        for (int i = 0; i < offset - collected; i++) carriedCount -= take.deposits().get(i).count();
        if (!collectible(beforeRuns - collected) || !same(cursor, TransferInventory.stack(output, carriedCount))) {
            invalidate();
            return;
        }
        int limit = repetition.fast ? StashRouteConfig.get().batchLimit() : 1;
        var clicks = new ArrayList<PlannedClick>();
        int predicted = state;
        var carried = cursor;
        for (int index = offset; index < take.clicks() && clicks.size() < limit; index++) {
            Evidence evidence;
            ItemStack after;
            int slot;
            if (index < take.runs()) {
                int count = carried.getCount() + output.getCount();
                if (count > output.getMaxStackSize()) { invalidate(); return; }
                after = output.copyWithCount(count);
                slot = resultSlot();
                evidence = station == CraftStation.STONECUTTER ? Evidence.stoneTake(predicted, inputs.getFirst().item, beforeRuns - index, after)
                        : Evidence.take(predicted, inputs, output, beforeRuns - index, after);
            } else {
                var dest = take.deposits().get(index - take.runs());
                slot = dest.slot();
                var current = bound.items[slot];
                if (Math.min(carried.getCount(), room(current, carried, inventoryLimit(slot, carried))) != dest.count()
                        || !bound.slots[slot].mayPlace(carried)) { invalidate(); return; }
                after = TransferInventory.stack(output, carried.getCount() - dest.count());
                var stack = output.copyWithCount(current.getCount() + dest.count());
                evidence = Evidence.inventory(predicted, slot, stack, after);
                if (index == take.clicks() - 1 && repetition.returns.isEmpty()) evidence.credit(take.runs());
            }
            clicks.add(new PlannedClick(slot, 0, ContainerInput.PICKUP, carried, evidence));
            predicted = evidence.lastState();
            carried = after;
        }
        sendWave(clicks);
    }

    private boolean placementAllowed(Placement place, ItemStack carried) {
        var slot = bound.slots[place.slot];
        return slot.isActive() && (carried.isEmpty() ? slot.mayPickup(player)
                : slot.mayPlace(carried) && TransferInventory.limit(slot, carried) >= place.after.getCount());
    }

    private Evidence placementEvidence(int index, int state) {
        var place = repetition.fill.get(index);
        if (station == CraftStation.STONECUTTER || place.slot >= FIRST_PLAYER) return Evidence.inventory(state, place.slot, place.after, place.carried);
        // Split sources can place several times in one cell. Only the last occupied cell's preview
        // must match; before that, a different partial-grid recipe may be displayed.
        var expected = place.slot == inputs.getLast().cell + FIRST_CELL ? output : null;
        return Evidence.place(state, place.slot, place.after, place.carried, expected);
    }

    private boolean sendFillBatch() {
        int from = step;
        int limit = Math.min(repetition.fill.size(), from + StashRouteConfig.get().batchLimit());
        if (limit - from < 2) return false;
        var clicks = new ArrayList<PlannedClick>(limit - from);
        int predicted = state;
        var carried = cursor;
        for (int i = from; i < limit; i++) {
            var place = repetition.fill.get(i);
            if (!placementAllowed(place, carried)) return false;
            var expected = placementEvidence(i, predicted);
            clicks.add(new PlannedClick(place.slot, place.button, ContainerInput.PICKUP, carried, expected));
            predicted = expected.lastState();
            carried = place.carried;
        }
        sendWave(clicks);
        return true;
    }

    private void sendWave(List<PlannedClick> clicks) {
        try {
            int predicted = state;
            var packets = new ArrayList<ServerboundContainerClickPacket>(clicks.size());
            for (var click : clicks) {
                packets.add(packet(click.slot, click.button, click.input, predicted, click.before));
                predicted = click.evidence.lastState();
            }
            ticks = WAIT;
            sending = true;
            for (int i = 0; i < packets.size(); i++) {
                if (pending == null) pending = clicks.get(i).evidence;
                else sentTail.addLast(clicks.get(i).evidence);
                connection.send(packets.get(i));
            }
        } catch (RuntimeException failure) {
            finish(Reason.NETWORK_ERROR, pending != null);
        } finally {
            sending = false;
        }
    }

    private Reason planNext() {
        if (StashRouteConfig.get().fastCrafting() && requested - completed >= 2 && vanillaBatchMenu()) {
            IntUnaryOperator source = slot -> inventoryLimit(slot, bound.items[slot]);
            IntUnaryOperator destination = slot -> bound.slots[slot].getMaxStackSize(output);
            var batch = station == CraftStation.TABLE
                    ? CraftBatch.plan(bound.items, FIRST_PLAYER, bound.workSlots, inputs, output, requested - completed,
                            input -> gridLimit(inputSlot(input), input.item), source, destination)
                    : CraftBatch.stone(bound.items, playerStart(), bound.workSlots, inputs.getFirst(), output, requested - completed,
                            StonecutterMenu.INPUT_SLOT, gridLimit(StonecutterMenu.INPUT_SLOT, inputs.getFirst().item), source, destination);
            if (batch != null) {
                repetition = new Repetition(batch.repetitions(), batch.fill(), batch.collection(), List.of(), true);
                return Reason.NONE;
            }
        }
        return planRepetition();
    }

    private boolean vanillaBatchMenu() {
        if (station == CraftStation.STONECUTTER) {
            if (bound.menu.getClass() != StonecutterMenu.class || player.getInventory().getClass() != Inventory.class) return false;
            if (bound.slots[StonecutterMenu.INPUT_SLOT].getClass() != Slot.class) return false;
            for (int i = playerStart(); i < bound.slots.length; i++) if (bound.slots[i].getClass() != Slot.class) return false;
            return true;
        }
        if (bound.menu.getClass() != CraftingMenu.class || bound.slots[RESULT].getClass() != ResultSlot.class
                || bound.slots[RESULT].container.getClass() != ResultContainer.class
                || bound.slots[FIRST_CELL].container.getClass() != TransientCraftingContainer.class
                || player.getInventory().getClass() != Inventory.class) return false;
        // These plain Slot instances have vanilla mayPlace/limit behavior; no modded route is assumed.
        for (int i = FIRST_CELL; i < SLOTS; i++) if (bound.slots[i].getClass() != Slot.class) return false;
        return true;
    }

    /** Preflight one whole repetition on copies, including space freed by its input consumption. */
    private Reason planRepetition() {
        var simulated = bound.items.clone();
        var moves = new ArrayList<IngredientMove>();
        for (var input : inputs) {
            int target = inputSlot(input);
            int targetLimit = TransferInventory.limit(bound.slots[target], input.item);
            if (targetLimit < 1 || !bound.slots[target].isActive()) return Reason.INTERFERENCE;
            int source = -1;
            PickupPlanner.Plan pick = null;
            for (int slot : bound.workSlots) {
                var stack = simulated[slot];
                if (!TransferInventory.sameItem(stack, input.item) || stack.getCount() > inventoryLimit(slot, stack)
                        || source >= 0 && stack.getCount() >= simulated[source].getCount()) continue;
                var candidate = PickupPlanner.plan(stack.getCount(), inventoryLimit(slot, stack), 0, targetLimit, 1);
                if (candidate.isPresent()) {
                    source = slot;
                    pick = candidate.get();
                }
            }
            if (pick == null) return Reason.NO_STOCK;
            var stack = simulated[source];
            moves.add(new IngredientMove(source, target, stack, pick));
            // Prefer consuming the smallest exact stack to free space, and return any held excess to its own slot.
            simulated[source] = TransferInventory.stack(stack, stack.getCount() - 1);
        }
        var deposit = deposits(simulated, bound.workSlots, output, i -> inventoryLimit(i, output));
        if (deposit == null) return Reason.INVENTORY_FULL;
        var collection = new CraftBatch.Collection(List.of(new CraftBatch.Take(1, deposit)), 0, List.of());
        var returns = new ArrayList<Placement>();
        if (station == CraftStation.TABLE) {
            for (var dest : deposit) simulated[dest.slot] = output.copyWithCount(simulated[dest.slot].getCount() + dest.count);
            for (var input : inputs) {
                var item = input.remainder();
                if (item.isEmpty()) continue;
                var destinations = deposits(simulated, bound.workSlots, item, i -> inventoryLimit(i, item));
                if (destinations == null) return Reason.INVENTORY_FULL;
                returns.add(new Placement(inputSlot(input), 0, ItemStack.EMPTY, item));
                int left = item.getCount();
                for (var dest : destinations) {
                    simulated[dest.slot] = item.copyWithCount(simulated[dest.slot].getCount() + dest.count);
                    left -= dest.count;
                    returns.add(new Placement(dest.slot, 0, simulated[dest.slot], TransferInventory.stack(item, left)));
                }
            }
        }
        repetition = new Repetition(1, fillClicks(moves, InventoryProfilesSlots.optimizationAvailable()), collection, returns, false);
        return Reason.NONE;
    }

    static List<Placement> fillClicks(List<IngredientMove> moves, boolean compact) {
        var result = new ArrayList<Placement>();
        for (int first = 0; first < moves.size();) {
            var move = moves.get(first);
            int end = first + 1;
            while (compact && end < moves.size() && moves.get(end).source == move.source
                    && ItemStack.isSameItemSameComponents(move.stack, moves.get(end).stack)
                    && moves.get(end).stack.getCount() == move.stack.getCount() - (end - first)) end++;
            var run = moves.subList(first, end);
            var individual = run.stream().flatMap(m -> ingredientClicks(m.source, m.cellSlot, m.stack, m.plan).stream()).toList();
            // Bundle/right-click overrides are not part of ordinary PICKUP semantics.
            if (run.size() > 1 && !move.stack.has(DataComponents.BUNDLE_CONTENTS)) {
                var grouped = groupedClicks(run);
                if (grouped.size() < individual.size()) individual = grouped;
            }
            result.addAll(individual);
            first = end;
        }
        return List.copyOf(result);
    }

    private static List<Placement> groupedClicks(List<IngredientMove> run) {
        var origin = run.getFirst();
        int count = origin.stack.getCount();
        int half = (count + 1) / 2;
        // Choose an exact pickup if possible; otherwise hold the smallest sufficient amount.
        boolean secondary = half >= run.size() && count != run.size();
        int picked = secondary ? half : count;
        var placed = new ArrayList<Placement>();
        placed.add(new Placement(origin.source, secondary ? 1 : 0, TransferInventory.stack(origin.stack, count - picked),
                TransferInventory.stack(origin.stack, picked)));
        int carried = picked;
        for (var move : run) {
            placed.add(new Placement(move.cellSlot, carried == 1 ? 0 : 1, move.stack.copyWithCount(1),
                    TransferInventory.stack(origin.stack, --carried)));
        }
        if (carried > 0) {
            placed.add(new Placement(origin.source, 0, origin.stack.copyWithCount(count - run.size()), ItemStack.EMPTY));
        }
        return placed;
    }

    static List<Placement> ingredientClicks(int source, int target, ItemStack stack, PickupPlanner.Plan pick) {
        return pick.steps().stream().map(leg -> {
            boolean fromSource = leg.side() == PickupPlanner.Side.SOURCE;
            int amount = fromSource ? leg.after().source() : leg.after().target();
            return new Placement(fromSource ? source : target, leg.button(), TransferInventory.stack(stack, amount),
                    TransferInventory.stack(stack, leg.after().carried()));
        }).toList();
    }

    static List<Deposit> deposits(ItemStack[] items, int[] slots, ItemStack output, IntUnaryOperator limit) {
        int left = output.getCount();
        var result = new ArrayList<Deposit>();
        // Both passes are restricted to work inventory; merge exact stacks before using holes.
        for (int pass = 0; pass < 2; pass++) {
            for (int slot : slots) {
                var current = items[slot];
                if (current.isEmpty() != (pass == 1)) continue;
                int amount = Math.min(left, room(current, output, limit.applyAsInt(slot)));
                if (amount <= 0) continue;
                result.add(new Deposit(slot, amount));
                if ((left -= amount) == 0) return List.copyOf(result);
            }
        }
        return null;
    }

    private int gridLimit(int slot, ItemStack stack) {
        var physical = bound.slots[slot];
        return physical.isActive() ? TransferInventory.limit(physical, stack) : 0;
    }

    private int inventoryLimit(int slot, ItemStack stack) {
        var physical = bound.slots[slot];
        return physical.isActive() && physical.mayPickup(player) ? TransferInventory.limit(physical, stack) : 0;
    }

    private static int room(ItemStack target, ItemStack item, int limit) {
        return target.isEmpty() || ItemStack.isSameItemSameComponents(target, item) ? limit - target.getCount() : 0;
    }

    private boolean exactGrid(int count) {
        if (station == CraftStation.STONECUTTER) return same(bound.items[StonecutterMenu.INPUT_SLOT],
                TransferInventory.stack(inputs.getFirst().item, count));
        int next = 0;
        for (int cell = 0; cell < CELLS; cell++) {
            var input = next < inputs.size() && inputs.get(next).cell == cell ? inputs.get(next++) : null;
            ItemStack expected = input == null ? ItemStack.EMPTY : count == 0 ? input.remainder() : input.item.copyWithCount(count);
            if (!same(expected, bound.items[cell + FIRST_CELL])) return false;
        }
        return true;
    }

    private void send(int slot, int button, Evidence evidence) {
        send(slot, button, ContainerInput.PICKUP, evidence);
    }

    private ServerboundContainerClickPacket packet(int slot, int button, ContainerInput kind, int state, ItemStack before) {
        // No predicted slot hashes: the server must return every changed slot as evidence.
        return new ServerboundContainerClickPacket(bound.menu.containerId, state, (short) slot, (byte) button,
                kind, Int2ObjectMaps.emptyMap(), HashedStack.create(before, connection.decoratedHashOpsGenenerator()));
    }

    private void send(int slot, int button, ContainerInput kind, Evidence evidence) {
        try {
            var packet = packet(slot, button, kind, state, cursor);
            pending = evidence;
            ticks = WAIT;
            sending = true;
            connection.send(packet);
        } catch (RuntimeException failure) {
            finish(Reason.NETWORK_ERROR, pending != null);
        } finally {
            sending = false;
        }
    }

    private void close(Reason reason) {
        if (pending != null || !emptyTable() || !matchesLive()) {
            invalidate();
            return;
        }
        try {
            // Leaving anything in the real menu would let vanilla move/drop it outside the work slots.
            sending = true;
            player.closeContainer();
        } catch (RuntimeException failure) {
            finish(Reason.NETWORK_ERROR, true);
            return;
        } finally {
            sending = false;
        }
        if (placing() && idle(player)) placement.recover(reason, null);
        else finish(reason, !idle(player));
    }

    private boolean mayRead() {
        if (!active()) return false;
        if (client.getConnection() != connection || client.player == null || client.level == null || client.gameMode == null) {
            finish(Reason.DISCONNECTED, true);
        } else if (client.player != player || client.level != level) {
            finish(Reason.DIMENSION_CHANGED, true);
        } else if (!canOperate(player)) {
            finish(Reason.UNSUPPORTED_MODE, true);
        } else if (workSlots.contains(player.getInventory().getSelectedSlot()) || bound != null && !owns()) {
            invalidate();
        } else if (!client.isWindowActive()) requestStop(Reason.FOCUS_LOST);
        else if (stopping == null) {
            var locks = InventoryProfilesSlots.locked();
            if (!locks.isEmpty() && workSlots.stream().anyMatch(locks::contains)) requestStop(Reason.INVENTORY_SLOT_LOCKED);
        }
        return active();
    }

    private boolean owns() { return player.containerMenu == bound.menu && ClientUi.screen(client) == bound.screen; }

    private boolean idle(LocalPlayer current) {
        return ClientUi.screen(client) == null && current.containerMenu == current.inventoryMenu
                && current.inventoryMenu.getCarried().isEmpty();
    }

    private boolean openingLive() {
        for (int i = 0; i < PLAYER; i++) if (!same(beforeOpen[i], player.getInventory().getItem(i))) return false;
        if (player.containerMenu == player.inventoryMenu) return idle(player);
        var menu = player.containerMenu;
        if (menu.containerId <= 0 || !menu.getCarried().isEmpty() || !player.inventoryMenu.getCarried().isEmpty()) return false;
        return switch (station) {
            case TABLE -> menu instanceof CraftingMenu && menu.getType() == MenuType.CRAFTING
                    && ClientUi.screen(client) instanceof CraftingScreen screen && screen.getMenu() == menu;
            case STONECUTTER -> menu instanceof StonecutterMenu && menu.getType() == MenuType.STONECUTTER
                    && ClientUi.screen(client) instanceof StonecutterScreen screen && screen.getMenu() == menu;
        };
    }

    private void checkUnchanged() {
        if (!(bound == null ? openingLive() : matchesLive())) invalidate();
    }

    private boolean matchesLive() {
        if (!owns() || bound.menu.getStateId() != state || bound.menu.slots.size() != bound.slots.length
                || !same(cursor, bound.menu.getCarried()) || !player.inventoryMenu.getCarried().isEmpty()
                || !same(beforeOpen[stationSlot], player.getInventory().getItem(stationSlot))) return false;
        for (int i = 0; i < bound.slots.length; i++) {
            var live = bound.menu.getSlot(i);
            if (live != bound.slots[i] || live.index != i) return false;
            if (same(bound.items[i], live.getItem())) continue;
            // Applying the empty input packet resets the client's preview before the server's
            // corresponding result-slot packet arrives. Do not treat this local clear as proof.
            if (station != CraftStation.STONECUTTER || i != StonecutterMenu.RESULT_SLOT || !live.getItem().isEmpty()
                    || pending == null || !pending.awaitingStoneClear()) return false;
        }
        return true;
    }

    private boolean emptyTable() {
        if (!cursor.isEmpty()) return false;
        for (int i = 0; i < playerStart(); i++) if (!bound.items[i].isEmpty()) return false;
        return true;
    }

    private void finish(Reason reason, boolean uncertain) {
        // The ordinary open response has no request id to distinguish a late response from a retry.
        if (bound == null && uncertain && (!placing() || placement.opened())) ambiguousOpen = new WeakReference<>(connection);
        if (placing()) placement.finish(reason);
        manualRecovery = uncertain || pending != null || bound != null && !emptyTable();
        result = new Result(completed, reason);
        player = null;
        level = null;
        connection = null;
        bound = null;
        beforeOpen = null;
        output = cursor = null;
        inputs = null;
        workSlots = null;
        repetition = null;
        pending = null;
        sentTail.clear();
        stopping = null;
    }

    private static boolean canOperate(LocalPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().instabuild;
    }
    private static boolean playerSlot(int index) { return index >= 0 && index < PLAYER; }
    private static boolean validStack(ItemStack item) {
        return item != null && !item.isEmpty() && item.getCount() <= item.getMaxStackSize();
    }
    private static boolean same(ItemStack a, ItemStack b) { return StackEquivalence.matches(a, b); }

    /** Ordered raw 26.2 deltas for one click. A stateless cursor is evidence only after all deltas. */
    static final class Evidence {
        // A null exact value means a transient recipe preview, never a stack to take or account for.
        private record Delta(int slot, ItemStack exact) {}
        private final List<Delta> deltas;
        private final ItemStack carried;
        private final boolean cursorRequired;
        private int state, next, credit;
        private boolean rejected, complete, selectRecipe, stoneClear;

        private Evidence(int state, List<Delta> deltas, ItemStack carried) {
            this(state, deltas, carried, true);
        }

        private Evidence(int state, List<Delta> deltas, ItemStack carried, boolean cursorRequired) {
            this.state = state;
            this.deltas = deltas;
            this.carried = carried;
            this.cursorRequired = cursorRequired;
        }

        static Evidence inventory(int state, int slot, ItemStack after, ItemStack carried) {
            return new Evidence(state, List.of(new Delta(slot, after)), carried);
        }

        static Evidence place(int state, int slot, ItemStack after, ItemStack carried, ItemStack expectedResult) {
            // CraftingMenu.slotsChanged directly publishes result slot 0 before normal slot/cursor sync.
            return new Evidence(state, List.of(new Delta(RESULT, expectedResult), new Delta(slot, after)), carried);
        }

        static Evidence pickupContainer(int state, int slot, ItemStack carried) {
            // Taking the whole stack calls both removeItem and setByPlayer on the grid.
            return new Evidence(state, List.of(new Delta(RESULT, null), new Delta(RESULT, null),
                    new Delta(slot, ItemStack.EMPTY)), carried);
        }

        static Evidence stoneSelection(int state, ItemStack result) {
            var evidence = new Evidence(state, List.of(new Delta(StonecutterMenu.RESULT_SLOT, result)), ItemStack.EMPTY, false);
            evidence.selectRecipe = true;
            return evidence;
        }

        static Evidence stoneTake(int state, ItemStack input, int beforeRuns, ItemStack carried) {
            // A nonempty input keeps the same selected output, so vanilla only syncs the input count.
            var deltas = beforeRuns == 1
                    ? List.of(new Delta(StonecutterMenu.INPUT_SLOT, ItemStack.EMPTY), new Delta(StonecutterMenu.RESULT_SLOT, ItemStack.EMPTY))
                    : List.of(new Delta(StonecutterMenu.INPUT_SLOT, TransferInventory.stack(input, beforeRuns - 1)));
            var evidence = new Evidence(state, deltas, carried);
            evidence.stoneClear = beforeRuns == 1;
            return evidence;
        }

        private boolean awaitingStoneClear() {
            return stoneClear && next == 1 && !rejected;
        }

        static Evidence take(int state, List<Input> inputs, ItemStack actual) {
            return take(state, inputs, actual, 1, actual);
        }

        static Evidence take(int state, List<Input> inputs, ItemStack actual, int beforeRuns, ItemStack carried) {
            var deltas = new ArrayList<Delta>();
            // ResultSlot.onTake updates the preview on each ingredient change, then vanilla
            // broadcasts the final grid and carried stack. A seed leaves every cell populated.
            boolean hasContainer = false;
            for (int i = 0; i < inputs.size(); i++) {
                // Replacing a consumed ingredient with a container triggers a second preview.
                if (!inputs.get(i).remainder().isEmpty()) {
                    hasContainer = true;
                    deltas.add(new Delta(RESULT, null));
                }
                // An empty grid must clear the preview. If containers remain, their recipe
                // is irrelevant to this take. Verify each cell and the cursor below.
                boolean empty = !hasContainer && i == inputs.size() - 1;
                deltas.add(new Delta(RESULT, beforeRuns > 1 ? actual : empty ? ItemStack.EMPTY : null));
            }
            for (var input : inputs) {
                deltas.add(new Delta(input.cell + FIRST_CELL,
                        beforeRuns == 1 ? input.remainder() : TransferInventory.stack(input.item, beforeRuns - 1)));
            }
            return new Evidence(state, deltas, carried);
        }

        static Evidence batch(int state, List<Input> inputs, ItemStack output, int repetitions,
                              List<CraftBatch.Destination> destinations) {
            var deltas = new ArrayList<Delta>();
            // During all but the final repetition every ingredient stays present, so even the repeated
            // per-cell recomputations yield the exact recipe result. In the last repetition smaller
            // recipes may briefly match, just as with an ordinary result PICKUP.
            for (int run = 1; run <= repetitions; run++) {
                for (int i = 0; i < inputs.size(); i++) {
                    deltas.add(new Delta(RESULT, run < repetitions ? output.copy()
                            : i == inputs.size() - 1 ? ItemStack.EMPTY : null));
                }
            }
            for (var input : inputs) deltas.add(new Delta(input.cell + FIRST_CELL, ItemStack.EMPTY));
            for (var dest : destinations) deltas.add(new Delta(dest.slot(), dest.after().copy()));
            return new Evidence(state, List.copyOf(deltas), ItemStack.EMPTY, false);
        }

        Evidence credit(int runs) {
            credit = runs;
            return this;
        }

        int lastState() { return (state + deltas.size() - next) & ClickConfirmation.STATE_MASK; }

        boolean complete() { return complete && !rejected; }

        boolean slot(int id, int slot, ItemStack item) {
            if (rejected || complete || next == deltas.size() || id != ((state + 1) & ClickConfirmation.STATE_MASK)) {
                return reject();
            }
            var delta = deltas.get(next);
            if (delta.slot != slot || delta.exact != null && !same(delta.exact, item)) return reject();
            state = id;
            if (++next == deltas.size() && !cursorRequired) complete = true;
            return true;
        }

        boolean cursor(ItemStack item) {
            if (rejected || complete || !cursorRequired || next != deltas.size() || !same(carried, item)) return reject();
            complete = true;
            return true;
        }

        private boolean reject() { rejected = true; return false; }
    }
}

package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.client.StashRouteConfig;
import dev.stashroute.panel.PackRequest;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.ShulkerStacks;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.StoredContainer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** Confirmed warehouse and portable-menu visits, with a read-only capacity check for stale destinations. */
public final class PackWorkflow {
    enum Leg { NEXT, TAKE_STOCK, FILL_BOX, CHECK_SPACE, TAKE_BOX, DEPOSIT, RETURN }
    private record Chunk(int order, PortableShulker.Task task) {}
    public record Summary(boolean packing, long moved, long requested, int staged, TransferController.Reason reason) {}

    private final Minecraft client;
    private final TransferController warehouse;
    private final PortableShulker portable;
    private final Supplier<TransferController.Scope> scope;
    private final Supplier<Rule.CategoryMembership> categories;
    private final BooleanSupplier openFence;
    private PackRequest request;
    private TransferController.Scope initial;
    private ClientLevel level;
    private ClientPacketListener connection;
    private LocalPlayer player;
    private ItemStack[] expected;
    private List<Integer> stages = List.of();
    private long[] remaining;
    private final List<ItemStack> skippedTypes = new ArrayList<>();
    private final Set<ContainerKey> checkedKeys = new HashSet<>();
    private final Set<ContainerKey> failedKeys = new HashSet<>();
    private List<Chunk> batch = List.of();
    private List<PortableShulker.Task> tasks = List.of();
    private Leg leg, waitingLeg;
    private boolean waitingInsert, hadUnplaced;
    private int box, fenceWait;
    private long moved, requested;
    private Summary summary;
    private TransferController.Reason stop, shortfall;

    public PackWorkflow(Minecraft client, TransferController warehouse, PortableShulker portable,
                        Supplier<TransferController.Scope> scope, Supplier<Rule.CategoryMembership> categories,
                        BooleanSupplier openFence) {
        this.client = client;
        this.warehouse = warehouse;
        this.portable = portable;
        this.scope = scope;
        this.categories = categories;
        this.openFence = openFence;
    }

    public boolean start(PackRequest job) {
        if (active() || warehouse.status().active() || portable.active() || !portable.available()
                || job.boxes().isEmpty() || job.intoBox() != !job.orders().isEmpty() || !client.isWindowActive()) return false;
        var p = client.player;
        var at = scope.get();
        if (p == null || client.level == null || client.getConnection() == null || at == null || at.allowedKeys().isEmpty()
                || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || !p.isAlive() || p.getAbilities().instabuild || p.isSpectator() || p.isShiftKeyDown()
                || !p.getMainHandItem().isEmpty() || !p.getOffhandItem().isEmpty()) return false;
        var locks = InventoryProfilesSlots.locked();
        if (lockedBox(job, locks)) return false;
        var used = new HashSet<Integer>();
        var boxes = new ItemStack[job.boxes().size()];
        for (int i = 0; i < boxes.length; i++) {
            var selection = job.boxes().get(i);
            if (selection.slot() < 0 || selection.slot() >= 36 || !used.add(selection.slot())) return false;
            var live = p.getInventory().getItem(selection.slot());
            if (!PackRequest.isBox(live) || !StackEquivalence.matches(live, selection.expected())) return false;
            boxes[i] = live.copy();
        }
        for (var pick : job.orders()) if (pick.direction() != TransferOrder.Direction.WITHDRAW) return false;
        var empty = new ArrayList<Integer>();
        boolean reverse = !job.intoBox() && StashRouteConfig.get().fastTransfers();
        for (int i = 0; i < 36 && empty.size() < 27; i++) {
            // Shift-click fills the hotbar and main inventory in reverse menu order.
            int slot = ((reverse ? 35 - i : i) + 9) % 36;
            if (!used.contains(slot) && !locks.contains(slot) && slot != p.getInventory().getSelectedSlot()
                    && p.getInventory().getItem(slot).isEmpty()) empty.add(slot);
        }
        if (empty.isEmpty()) return false;
        request = job;
        initial = at;
        level = client.level;
        connection = client.getConnection();
        player = p;
        stages = List.copyOf(empty);
        expected = boxes;
        box = 0;
        moved = 0;
        remaining = job.orders().stream().mapToLong(TransferOrder::amount).toArray();
        requested = job.intoBox() ? java.util.Arrays.stream(remaining).reduce(0, PackWorkflow::sum)
                : job.boxes().stream().flatMap(b -> contents(b.expected()).stream()).mapToLong(ItemStack::getCount).sum();
        leg = Leg.NEXT;
        waitingLeg = null;
        stop = shortfall = null;
        hadUnplaced = false;
        summary = null;
        skippedTypes.clear();
        return true;
    }

    private static long sum(long a, long b) { return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b; }
    static boolean lockedBox(PackRequest job, Set<Integer> locks) {
        return job.boxes().stream().anyMatch(selection -> locks.contains(selection.slot()));
    }
    public boolean active() { return request != null; }
    public Summary takeSummary() { var value = summary; summary = null; return value; }
    public long moved() { return moved; }
    public long requested() { return requested; }
    public void cancel() { stop(TransferController.Reason.CANCELLED); }

    /** A competing action that actually goes to the server invalidates pending evidence. */
    public void onManualInteraction() {
        if (!active()) return;
        if (stop == null) stop = TransferController.Reason.INTERFERENCE;
        warehouse.onManualInteraction();
        portable.invalidate();
    }

    private void stop(TransferController.Reason cause) {
        if (!active() || stop != null) return;
        stop = cause;
        warehouse.requestStop(cause);
        portable.requestStop(cause);
    }

    public void tick() {
        if (!active()) return;
        if (client.getConnection() != connection || client.player != player || client.level != level) stop(TransferController.Reason.DIMENSION_CHANGED);
        else if (!client.isWindowActive()) stop(TransferController.Reason.FOCUS_LOST);
        else if (!validScope()) stop(TransferController.Reason.SCOPE_CHANGED);
        else if (lockedBox(request, InventoryProfilesSlots.locked())) stop(TransferController.Reason.INVENTORY_SLOT_LOCKED);
        if (warehouse.status().active() || portable.active()) return;
        if (stop != null) {
            // The last in-flight destination click can still be confirmed after cancellation.
            // A leg waiting to open has not started, and the preceding leg was already counted.
            if (waitingLeg == null) creditSettledLeg();
            finish(stop);
            return;
        }
        if (ClientUi.screen(client) != null || player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) {
            // Preserve the portable failure reason if its open had already failed.
            var result = portable.result();
            finish((leg == Leg.FILL_BOX || leg == Leg.TAKE_BOX || leg == Leg.RETURN) && result != null
                    && result.reason() != TransferController.Reason.COMPLETED ? result.reason() : TransferController.Reason.INTERFERENCE);
            return;
        }
        if (waitingLeg != null) {
            if (openFence.getAsBoolean()) {
                var next = waitingLeg;
                waitingLeg = null;
                portableMove(waitingInsert, next);
            } else if (--fenceWait <= 0) finish(TransferController.Reason.OPEN_FENCE);
            return;
        }
        switch (leg) {
            case NEXT -> {
                if (!liveBoxes() || stagedUnits() != 0) finish(TransferController.Reason.SOURCE_CHANGED);
                else if (request.intoBox()) nextPack();
                else nextUnpack();
            }
            case TAKE_STOCK -> stockTaken();
            case FILL_BOX -> boxFilled();
            case CHECK_SPACE -> spaceChecked();
            case TAKE_BOX -> boxTaken();
            case DEPOSIT -> deposited();
            case RETURN -> returned();
        }
    }

    private void nextPack() {
        if (java.util.Arrays.stream(remaining).noneMatch(n -> n > 0)) {
            finish(shortfall == null ? TransferController.Reason.COMPLETED : shortfall);
            return;
        }
        batch = List.of();
        for (box = 0; box < expected.length; box++) {
            batch = planPacking();
            if (!batch.isEmpty()) break;
        }
        if (batch.isEmpty()) { finish(TransferController.Reason.CONTAINER_FULL); return; }
        var check = portable.placementReadiness(expected[box]);
        if (check != TransferController.Reason.NONE) { finish(check); return; }
        var orders = batch.stream().map(chunk -> new TransferOrder(TransferOrder.Direction.WITHDRAW, -1,
                chunk.task().item(), chunk.task().amount())).toList();
        if (!warehouse.start(orders, batch.stream().map(c -> c.task().stagingSlot()).toList())) {
            finish(TransferController.Reason.INTERFERENCE);
            return;
        }
        leg = Leg.TAKE_STOCK;
    }

    private List<Chunk> planPacking() {
        var simulated = contents(expected[box]);
        var planned = new ArrayList<Chunk>();
        boolean fast = StashRouteConfig.get().fastTransfers();
        for (int i = 0; i < remaining.length && planned.size() < stages.size(); i++) {
            if (remaining[i] <= 0) continue;
            var item = request.orders().get(i).item();
            long left = remaining[i];
            while (left > 0 && planned.size() < stages.size()) {
                int n = packingAmount(item, simulated, left, stages.size() - planned.size(), fast);
                if (n == 0) break;
                PackCapacity.reserve(item, simulated, n);
                planned.add(new Chunk(i, new PortableShulker.Task(stages.get(planned.size()), item, n)));
                left -= n;
            }
        }
        return List.copyOf(planned);
    }

    static int packingAmount(ItemStack item, List<ItemStack> slots, long left, int stages, boolean fast) {
        int limit = item.getMaxStackSize();
        int wave = (int) Math.min(left, Math.min(PackCapacity.room(item, slots), limit * stages));
        int amount = Math.min(wave, limit);
        if (fast && amount > 0 && VanillaItemClicks.pickup(item)) {
            for (var existing : slots) {
                int room = limit - existing.getCount();
                if (room <= 0 || existing.isEmpty() || !ItemStack.isSameItemSameComponents(item, existing)) continue;
                // The first compatible partial stack takes a whole stage in two clicks when sizes
                // align. Only use the smaller stage if the same item volume still fits this wave.
                if (room < amount && wave <= room + limit * (stages - 1)) return room;
                break;
            }
        }
        return amount;
    }

    private void stockTaken() {
        var results = warehouse.results();
        if (results.size() != batch.size() || !liveBoxes()) { finish(TransferController.Reason.SOURCE_CHANGED); return; }
        var ready = new ArrayList<PortableShulker.Task>();
        for (int i = 0; i < batch.size(); i++) {
            var chunk = batch.get(i);
            var task = chunk.task();
            var result = results.get(i);
            if (!safeWarehouse(result.reason())) { finish(result.reason()); return; }
            if (!exactStage(task, (int) result.confirmed())) { finish(TransferController.Reason.SOURCE_CHANGED); return; }
            if (result.confirmed() > 0) ready.add(new PortableShulker.Task(task.stagingSlot(), task.item(), (int) result.confirmed()));
            remaining[chunk.order()] = Math.max(0, remaining[chunk.order()] - result.confirmed());
            if (result.confirmed() < task.amount()) {
                remaining[chunk.order()] = 0;
                if (shortfall == null) shortfall = result.reason();
            }
        }
        if (ready.isEmpty()) { leg = Leg.NEXT; return; }
        tasks = List.copyOf(ready);
        portableMove(true, Leg.FILL_BOX);
    }

    private void boxFilled() {
        var result = portable.result();
        creditSettledLeg();
        if (!acceptBoxResult(result)) return;
        if (!stagesEmpty(tasks)) { finish(TransferController.Reason.CONTAINER_FULL); return; }
        leg = Leg.NEXT;
    }

    private void nextUnpack() {
        var at = scope.get();
        var destinations = new LinkedHashMap<ContainerKey, StoredContainer>();
        for (var key : at.allowedKeys()) {
            var entry = at.bucket().entry(key);
            if (entry != null && !failedKeys.contains(key)) destinations.put(key, entry);
        }
        var capacity = new UnpackCapacity(destinations, categories.get());
        var locks = InventoryProfilesSlots.locked();
        boolean combine = StashRouteConfig.get().fastTransfers();
        var available = stages.stream().filter(slot -> !locks.contains(slot)
                && slot != player.getInventory().getSelectedSlot()).toList();
        if (available.isEmpty()) { finish(TransferController.Reason.INVENTORY_FULL); return; }
        while (box < expected.length) {
            var piles = contents(expected[box]);
            tasks = unpackTasks(piles, available, combine, stack ->
                    skippedTypes.stream().anyMatch(skip -> StackEquivalence.sameItem(skip, stack))
                            ? 0 : capacity.reserve(stack));
            if (!tasks.isEmpty()) {
                portableMove(false, Leg.TAKE_BOX);
                return;
            }
            // Only after exhausting known room. A scan never opens the portable box or clicks a slot.
            var targets = capacity.toRefresh(checkedKeys);
            if (!targets.isEmpty()) {
                if (!warehouse.startScan(targets)) { finish(TransferController.Reason.INTERFERENCE); return; }
                checkedKeys.addAll(targets);
                leg = Leg.CHECK_SPACE;
                return;
            }
            if (piles.stream().anyMatch(stack -> !stack.isEmpty())) hadUnplaced = true;
            box++;
            skippedTypes.clear();
        }
        finish(!hadUnplaced ? TransferController.Reason.COMPLETED
                : shortfall != null ? shortfall : TransferController.Reason.CONTAINER_FULL);
    }

    private void spaceChecked() {
        var reason = warehouse.status().reason();
        if (reason == TransferController.Reason.SCAN_PARTIAL) {
            shortfall = reason;
            for (var failure : warehouse.scanStatus().orElseThrow().failures()) failedKeys.add(failure.key());
        } else if (reason != TransferController.Reason.COMPLETED) {
            finish(reason);
            return;
        }
        // Re-enter through NEXT to check the live boxes, stages and locks before replanning.
        leg = Leg.NEXT;
    }

    /** Reserve warehouse capacity for every pile, including those sharing a stage. */
    static List<PortableShulker.Task> unpackTasks(List<ItemStack> contents, List<Integer> stages, boolean combine,
                                                ToIntFunction<ItemStack> reserve) {
        var tasks = new ArrayList<PortableShulker.Task>();
        for (var stack : contents) {
            if (stack.isEmpty()) continue;
            boolean canCombine = combine && VanillaItemClicks.pickup(stack);
            int limit = stack.getMaxStackSize();
            int amount = Math.min(stack.getCount(), limit);
            int best = -1, fullest = 0;
            if (canCombine && amount < limit) {
                for (int i = 0; i < tasks.size(); i++) {
                    var task = tasks.get(i);
                    if (task.amount() > fullest && task.amount() + amount <= limit
                            && ItemStack.isSameItemSameComponents(task.item(), stack)) {
                        best = i;
                        fullest = task.amount();
                    }
                }
            }
            if (best < 0 && tasks.size() == stages.size()) continue;
            amount = Math.min(amount, reserve.applyAsInt(stack));
            if (amount <= 0) continue;
            if (best >= 0) {
                var task = tasks.get(best);
                tasks.set(best, new PortableShulker.Task(task.stagingSlot(), stack, fullest + amount));
            } else {
                tasks.add(new PortableShulker.Task(stages.get(tasks.size()), stack, amount));
            }
            // When the stage list is full, later compatible piles may still fit existing tasks.
            if (!combine && tasks.size() == stages.size()) break;
        }
        return List.copyOf(tasks);
    }

    private void boxTaken() {
        if (!acceptBoxResult(portable.result())) return;
        if (tasks.stream().anyMatch(task -> !exactStage(task, task.amount()))) { finish(TransferController.Reason.SOURCE_CHANGED); return; }
        var orders = tasks.stream().map(task -> new TransferOrder(TransferOrder.Direction.DEPOSIT, task.stagingSlot(),
                task.item(), task.amount())).toList();
        if (!warehouse.start(orders, List.of())) { finish(TransferController.Reason.INTERFERENCE); return; }
        leg = Leg.DEPOSIT;
    }

    private void deposited() {
        var results = warehouse.results();
        moved += confirmedFinalMoves(leg, null, results);
        if (results.size() != tasks.size() || !liveBoxes()) { finish(TransferController.Reason.SOURCE_CHANGED); return; }
        var returns = new ArrayList<PortableShulker.Task>();
        for (int i = 0; i < tasks.size(); i++) {
            var task = tasks.get(i);
            var result = results.get(i);
            if (!safeWarehouse(result.reason())) { finish(result.reason()); return; }
            int residue = task.amount() - (int) result.confirmed();
            if (!exactStage(task, residue)) { finish(TransferController.Reason.SOURCE_CHANGED); return; }
            if (residue > 0) {
                hadUnplaced = true;
                skippedTypes.add(task.item());
                returns.add(new PortableShulker.Task(task.stagingSlot(), task.item(), residue));
            }
        }
        if (returns.isEmpty()) { leg = Leg.NEXT; return; }
        tasks = List.copyOf(returns);
        portableMove(true, Leg.RETURN);
    }

    private void creditSettledLeg() {
        moved += confirmedFinalMoves(leg, leg == Leg.FILL_BOX ? portable.result() : null,
                leg == Leg.DEPOSIT ? warehouse.results() : List.of());
    }

    static long confirmedFinalMoves(Leg leg, PortableShulker.Result box, List<TransferController.OrderResult> deposited) {
        return switch (leg) {
            case FILL_BOX -> box == null ? 0 : box.moved();
            case DEPOSIT -> deposited.stream().mapToLong(TransferController.OrderResult::confirmed).sum();
            default -> 0;
        };
    }

    private void returned() {
        if (!acceptBoxResult(portable.result())) return;
        if (!stagesEmpty(tasks)) { finish(TransferController.Reason.CONTAINER_FULL); return; }
        leg = Leg.NEXT;
    }

    private void portableMove(boolean insert, Leg next) {
        if (!portable.available()) { finish(portable.needsReconnect() ? TransferController.Reason.PORTABLE_RECONNECT : TransferController.Reason.OPEN_FAILED); return; }
        if (!openFence.getAsBoolean()) {
            waitingLeg = next;
            waitingInsert = insert;
            fenceWait = 100;
            return;
        }
        if (!liveBoxes() || tasks.stream().anyMatch(task -> task.stagingSlot() == player.getInventory().getSelectedSlot()
                || !exactStage(task, insert ? task.amount() : 0))) {
            finish(TransferController.Reason.SOURCE_CHANGED);
            return;
        }
        var locks = InventoryProfilesSlots.locked();
        if (tasks.stream().anyMatch(task -> locks.contains(task.stagingSlot()))) {
            finish(TransferController.Reason.INVENTORY_SLOT_LOCKED);
            return;
        }
        if (!portable.startBatch(request.boxes().get(box).slot(), expected[box], tasks, insert)) {
            finish(TransferController.Reason.OPEN_FAILED);
            return;
        }
        leg = next;
    }

    private boolean acceptBoxResult(PortableShulker.Result result) {
        if (result == null || result.reason() != TransferController.Reason.COMPLETED) {
            finish(result == null ? TransferController.Reason.INTERFERENCE : result.reason());
            return false;
        }
        var live = player.getInventory().getItem(request.boxes().get(box).slot());
        if (!PackRequest.isBox(live) || !PortableShulker.sameBoxShell(expected[box], live)) {
            finish(TransferController.Reason.SOURCE_CHANGED);
            return false;
        }
        expected[box] = live.copy();
        if (!liveBoxes()) { finish(TransferController.Reason.SOURCE_CHANGED); return false; }
        return true;
    }

    private boolean stagesEmpty(List<PortableShulker.Task> checks) { return checks.stream().allMatch(t -> exactStage(t, 0)); }

    private boolean exactStage(PortableShulker.Task task, int count) {
        var live = player.getInventory().getItem(task.stagingSlot());
        return count == 0 ? live.isEmpty() : live.getCount() == count && StackEquivalence.sameItem(live, task.item());
    }

    private int stagedUnits() {
        return stages.stream().mapToInt(slot -> player.getInventory().getItem(slot).getCount()).sum();
    }

    private boolean liveBoxes() {
        for (int i = 0; i < expected.length; i++) {
            if (!StackEquivalence.matches(expected[i], player.getInventory().getItem(request.boxes().get(i).slot()))) return false;
        }
        return true;
    }

    private boolean validScope() {
        var at = scope.get();
        return player.isAlive() && !player.getAbilities().instabuild && !player.isSpectator()
                && at != null && at.bucket() == initial.bucket() && at.identity().equals(initial.identity());
    }

    private static boolean safeWarehouse(TransferController.Reason reason) {
        return switch (reason) {
            case COMPLETED, CONTAINER_FULL, NO_MATCHING_CONTAINER, NO_STOCK, INVENTORY_FULL, APPROACH_MANUALLY, TARGET_CHANGED -> true;
            default -> false;
        };
    }

    private static List<ItemStack> contents(ItemStack box) {
        var view = ShulkerStacks.slots(box);
        var stacks = new ArrayList<>(view.subList(0, Math.min(27, view.size())));
        while (stacks.size() < 27) stacks.add(ItemStack.EMPTY);
        return stacks;
    }

    private void finish(TransferController.Reason reason) {
        summary = new Summary(request.intoBox(), moved, requested, client.player == player ? stagedUnits() : 0, reason);
        request = null;
        player = null;
        level = null;
        connection = null;
        initial = null;
        expected = null;
        checkedKeys.clear();
        failedKeys.clear();
        stages = List.of();
        batch = List.of();
        tasks = List.of();
        skippedTypes.clear();
    }
}

package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.transfer.TransferController.Reason;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** One ordered batch in a single portable menu. Forward original packets after vanilla applies them. */
public final class PortableShulker {
    private static final int STORAGE = 27, PLAYER = TransferMenu.PLAYER_SLOTS, WAIT = 100;
    public record Result(int moved, Reason reason) {}
    public record Task(int stagingSlot, ItemStack item, int amount) {
        public Task {
            item = Objects.requireNonNull(item, "item").copy();
        }
        @Override public ItemStack item() { return item.copy(); }
    }
    private enum Phase { OPENING, READY, CLICK, WRITEBACK }
    private record Bound(AbstractContainerMenu menu, AbstractContainerScreen<?> screen,
                         int[] playerSlots, ItemStack[] items) {}
    private record Sent(PickupPlanner.Step step, int slot, int evidenceState, ClickConfirmation<ItemStack> evidence) {}

    private final Minecraft client;
    private Phase phase;
    private Result result;
    private ClientLevel level;
    private LocalPlayer player;
    private ClientPacketListener connection;
    // There is no request id on the vanilla OpenScreen response. On an ambiguous open,
    // refuse additional portable opens on that connection rather than bind a late response.
    private WeakReference<ClientPacketListener> ambiguousOpen;
    private record Stage(Task task, ItemStack initial) {}
    private ItemStack expectedBox, cursor;
    private List<Stage> stages = List.of();
    private int boxSlot, moved, taskMoved, taskIndex, ticks, state, stepIndex;
    private boolean intoBox, manualRecovery;
    private Bound bound;
    private TransferInventory.Move move;
    private Sent pending;
    private Reason stopping, closing;

    public PortableShulker(Minecraft client) { this.client = Objects.requireNonNull(client, "client"); }

    public static boolean installed() { return FabricLoader.getInstance().isModLoaded("quickshulker"); }

    public boolean available() {
        return installed() && client.getConnection() != null && !needsReconnect() && QuickApi.available();
    }

    /** A timed out or otherwise ambiguous open cannot be correlated safely until reconnect. */
    public boolean needsReconnect() {
        var listener = client.getConnection();
        return listener != null && ambiguousOpen != null && ambiguousOpen.get() == listener;
    }

    /** Slots are Player Inventory indices (0–35) and the caller must exclude competing opens. */
    public boolean start(int boxSlot, ItemStack expectedBox, int stagingSlot, ItemStack item, int amount, boolean intoBox) {
        return item != null && startBatch(boxSlot, expectedBox, List.of(new Task(stagingSlot, item, amount)), intoBox);
    }

    /** Execute ordered tasks in one verified menu. The first task shortfall stops the batch without rollback. */
    public boolean startBatch(int boxSlot, ItemStack expectedBox, List<Task> tasks, boolean intoBox) {
        var current = client.player;
        if (active() || !available() || !client.isWindowActive() || client.level == null || client.gameMode == null
                || current == null || !canOperate(current) || !idle(current)
                || boxSlot < 0 || boxSlot >= PLAYER || !isBox(expectedBox)
                || !same(current.getInventory().getItem(boxSlot), expectedBox) || !contentsMatch(expectedBox, null)) return false;
        int menuSlot = inventoryMenuSlot(boxSlot);
        var inventory = current.getInventory();
        var selected = current.inventoryMenu.getSlot(menuSlot);
        if (selected.container != inventory || selected.getContainerSlot() != boxSlot
                || !same(selected.getItem(), expectedBox)) return false;
        if (tasks == null || tasks.isEmpty() || tasks.size() >= PLAYER) return false;
        var stages = new ArrayList<Stage>(tasks.size());
        var used = new boolean[PLAYER];
        used[boxSlot] = true;
        long total = 0;
        for (var task : tasks) {
            if (task == null || task.stagingSlot() < 0 || task.stagingSlot() >= PLAYER || used[task.stagingSlot()]
                    || task.item.isEmpty() || task.amount() <= 0) return false;
            total += task.amount();
            if (total > Integer.MAX_VALUE) return false;
            int slot = task.stagingSlot();
            var stage = inventory.getItem(slot);
            if ((intoBox || !stage.isEmpty()) && !TransferInventory.sameItem(stage, task.item)) return false;
            used[slot] = true;
            stages.add(new Stage(task, stage.copy()));
        }
        player = current;
        level = client.level;
        connection = client.getConnection();
        this.boxSlot = boxSlot;
        this.expectedBox = expectedBox.copy();
        this.stages = List.copyOf(stages);
        this.intoBox = intoBox;
        moved = taskMoved = taskIndex = 0;
        manualRecovery = false;
        result = null;
        phase = Phase.OPENING;
        ticks = WAIT;
        try {
            QuickApi.open(menuSlot);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            finish(Reason.NETWORK_ERROR, true);
        }
        return true;
    }

    public boolean active() { return phase != null; }
    public Result result() { return active() ? null : result; }
    /** The owner must not progress if an in-flight click, cursor, or box writeback may be unresolved. */
    public boolean manualRecovery() { return manualRecovery; }
    public void cancel() { requestStop(Reason.CANCELLED); }
    /** Call before a competing manual action: its effects cannot serve as click evidence. */
    public void invalidate() { if (active()) finish(Reason.INTERFERENCE, true); }

    public void tick() {
        if (!mayRead()) return;
        switch (phase) {
            case OPENING -> {
                if (!openingLive()) finish(Reason.INTERFERENCE, true);
                else if (--ticks <= 0) finish(Reason.OPEN_FAILED, true);
            }
            case READY -> {
                if (!matchesLive()) finish(Reason.INTERFERENCE, true);
                else advance();
            }
            case CLICK -> {
                if (!matchesLive()) finish(Reason.INTERFERENCE, true);
                else if (--ticks <= 0) finish(Reason.TIMEOUT, true);
            }
            case WRITEBACK -> {
                if (!closedLive()) finish(Reason.INTERFERENCE, true);
                else if (matchesOuter(outer())) finish(stopping == null ? closing : stopping, false);
                else if (--ticks <= 0) finish(Reason.TIMEOUT, true);
            }
        }
    }

    public void onContent(int menuId, int stateId, List<ItemStack> rawItems, ItemStack rawCarried) {
        if (!mayRead()) return;
        if (phase == Phase.WRITEBACK) {
            if (menuId == player.inventoryMenu.containerId) {
                if (!TransferMenu.contentApplied(player.inventoryMenu, stateId, rawItems, rawCarried)
                        || !rawCarried.isEmpty() || !acceptClosedBox(rawItems.get(inventoryMenuSlot(boxSlot)))) {
                    finish(Reason.INTERFERENCE, true);
                }
            } else if (!closedLive()) finish(Reason.INTERFERENCE, true);
            return;
        }
        var menu = player.containerMenu;
        if (menu == player.inventoryMenu || menuId != menu.containerId) {
            unrelated();
            return;
        }
        if (phase == Phase.OPENING) {
            bound = bind(menu, stateId, rawItems, rawCarried);
            if (bound == null) finish(Reason.INTERFERENCE, true);
            else {
                cursor = rawCarried.copy();
                state = stateId;
                phase = Phase.READY;
            }
            return;
        }
        if (pending == null || stateId != nextState(state)
                || !TransferMenu.contentApplied(menu, stateId, rawItems, rawCarried)) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        int box = boxMenuSlot();
        var snapshot = rawItems.toArray(ItemStack[]::new);
        for (int i = 0; i < snapshot.length; i++) {
            if (i == pending.slot() || same(bound.items()[i], snapshot[i])) continue;
            if (i != box || !sameBoxShell(expectedBox, snapshot[i]) || !contentsMatch(snapshot[i], snapshot)) {
                finish(Reason.INTERFERENCE, true);
                return;
            }
        }
        var outcome = pending.evidence().content(pending.evidenceState(), snapshot[pending.slot()], rawCarried);
        if (outcome != ClickConfirmation.Outcome.REJECTED) {
            state = stateId;
            cursor = rawCarried.copy();
            bound.items()[pending.slot()] = snapshot[pending.slot()].copy();
            bound.items()[box] = snapshot[box].copy();
        }
        settle(outcome);
    }

    public void onSlot(int menuId, int stateId, int slot, ItemStack raw) {
        if (!mayRead()) return;
        if (phase == Phase.WRITEBACK) {
            if (menuId == player.inventoryMenu.containerId && slot == inventoryMenuSlot(boxSlot)) {
                if (stateId != player.inventoryMenu.getStateId() || !acceptClosedBox(raw)) finish(Reason.INTERFERENCE, true);
            } else if (!closedLive()) finish(Reason.INTERFERENCE, true);
            return;
        }
        if (menuId != player.containerMenu.containerId || player.containerMenu == player.inventoryMenu) {
            if (bound != null && menuId == player.inventoryMenu.containerId && slot == inventoryMenuSlot(boxSlot)) {
                if (stateId != player.inventoryMenu.getStateId() || !acceptBox(raw) || !matchesLive()) {
                    finish(Reason.INTERFERENCE, true);
                }
            } else unrelated();
            return;
        }
        if (!owns() || slot < 0 || slot >= bound.items().length || stateId != nextState(state)
                || stateId != bound.menu().getStateId() || !same(raw, bound.menu().getSlot(slot).getItem())) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        if (slot == boxMenuSlot()) {
            // Storage slots precede player slots in the broadcast. The exact outer writeback may
            // follow storage, but can never substitute for the awaited click's slot evidence.
            if (!acceptBox(raw)) finish(Reason.INTERFERENCE, true);
            else {
                state = stateId;
                if (!matchesLive()) finish(Reason.INTERFERENCE, true);
            }
            return;
        }
        if (pending == null || stateId != pending.evidenceState()) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        var outcome = pending.evidence().slot(stateId, slot, raw);
        if (outcome != ClickConfirmation.Outcome.REJECTED) {
            state = stateId;
            bound.items()[slot] = raw.copy();
        }
        settle(outcome);
    }

    public void onCursor(ItemStack raw) {
        if (!mayRead()) return;
        if (phase == Phase.OPENING || phase == Phase.WRITEBACK) {
            if (!raw.isEmpty() || (phase == Phase.WRITEBACK && !closedLive())) finish(Reason.INTERFERENCE, true);
            return;
        }
        if (pending == null || !same(raw, bound.menu().getCarried())) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        var outcome = pending.evidence().cursor(raw);
        if (outcome != ClickConfirmation.Outcome.REJECTED) cursor = raw.copy();
        settle(outcome);
    }

    public void onPlayerInventory(int inventorySlot, ItemStack raw) {
        if (!mayRead()) return;
        if (phase == Phase.WRITEBACK) {
            if (inventorySlot == boxSlot ? !acceptClosedBox(raw) : !closedLive()) finish(Reason.INTERFERENCE, true);
        } else if (phase == Phase.OPENING) {
            if (!openingLive()) finish(Reason.INTERFERENCE, true);
        } else if (inventorySlot >= 0 && inventorySlot < PLAYER) {
            if ((inventorySlot == boxSlot ? !acceptBox(raw) : !same(raw, bound.items()[bound.playerSlots()[inventorySlot]]))
                    || !matchesLive()) finish(Reason.INTERFERENCE, true);
        }
    }

    private Bound bind(AbstractContainerMenu menu, int stateId, List<ItemStack> raw, ItemStack rawCarried) {
        if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen) || screen.getMenu() != menu
                || menu.containerId <= 0 || menu.getType() != MenuType.SHULKER_BOX || !rawCarried.isEmpty()
                || raw.size() != STORAGE + PLAYER || !TransferMenu.contentApplied(menu, stateId, raw, rawCarried)) return null;
        var inventory = player.getInventory();
        var storage = menu.getSlot(0).container;
        if (inventory == storage) return null;
        int[] mapping = new int[PLAYER];
        Arrays.fill(mapping, -1);
        var items = new ItemStack[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            var slot = menu.getSlot(i);
            int index = slot.getContainerSlot();
            if (i < STORAGE) {
                if (slot.container != storage || index != i) return null;
            } else {
                if (slot.container != inventory || index < 0 || index >= PLAYER || mapping[index] != -1) return null;
                mapping[index] = i;
            }
            items[i] = raw.get(i).copy();
        }
        if (!same(items[mapping[boxSlot]], expectedBox) || !contentsMatch(expectedBox, items)) return null;
        for (var stage : stages) {
            if (!same(items[mapping[stage.task().stagingSlot()]], stage.initial())) return null;
        }
        return new Bound(menu, screen, mapping, items);
    }

    private void advance() {
        if (move == null) {
            if (!cursor.isEmpty()) {
                finish(Reason.INTERFERENCE, true);
                return;
            }
            if (taskMoved == task().amount()) {
                taskIndex++;
                taskMoved = 0;
                if (taskIndex == stages.size()) {
                    close(Reason.COMPLETED);
                    return;
                }
            }
            move = plan();
            if (move == null) {
                var stage = bound.menu().getSlot(stageMenuSlot(task().stagingSlot()));
                var stack = bound.items()[stageMenuSlot(task().stagingSlot())];
                Reason reason = intoBox
                        ? (stack.isEmpty() ? Reason.NO_STOCK : Reason.CONTAINER_FULL)
                        : (stack.getCount() >= TransferInventory.limit(stage, task().item) ? Reason.INVENTORY_FULL : Reason.NO_STOCK);
                close(reason);
                return;
            }
            stepIndex = 0;
        }
        var step = move.plan().steps().get(stepIndex);
        var before = step.before();
        if (!same(bound.items()[move.source()], stack(before.source()))
                || !same(bound.items()[move.target()], stack(before.target())) || !same(cursor, stack(before.carried()))) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        boolean source = step.side() == PickupPlanner.Side.SOURCE;
        int slot = source ? move.source() : move.target();
        try {
            var packet = new ServerboundContainerClickPacket(bound.menu().containerId, state, (short) slot,
                    (byte) step.button(), ContainerInput.PICKUP, Int2ObjectMaps.emptyMap(),
                    HashedStack.create(cursor, connection.decoratedHashOpsGenenerator()));
            var evidence = new ClickConfirmation<>(slot, state,
                    stack(source ? step.after().source() : step.after().target()), stack(step.after().carried()),
                    StackEquivalence::matches);
            pending = new Sent(step, slot, nextState(state), evidence);
            phase = Phase.CLICK;
            ticks = WAIT;
            // Normal vanilla click without local simulation or predicted slot/cursor changes.
            connection.send(packet);
        } catch (RuntimeException failure) {
            finish(Reason.NETWORK_ERROR, pending != null);
        }
    }

    private TransferInventory.Move plan() {
        var task = task();
        int stage = stageMenuSlot(task.stagingSlot());
        var item = task.item;
        TransferInventory.Move best = null;
        boolean bestUsesEmpty = false;
        for (int i = 0; i < STORAGE; i++) {
            int source = intoBox ? stage : i;
            int target = intoBox ? i : stage;
            var sourceSlot = bound.menu().getSlot(source);
            var src = bound.items()[source];
            var dst = bound.items()[target];
            if (!TransferInventory.sameItem(src, item) || !sourceSlot.mayPickup(player)
                    || !dst.isEmpty() && !TransferInventory.sameItem(dst, item)) continue;
            var candidate = PickupPlanner.plan(src.getCount(), TransferInventory.limit(sourceSlot, item),
                    dst.getCount(), TransferInventory.limit(bound.menu().getSlot(target), item), task.amount() - taskMoved);
            if (candidate.isEmpty()) continue;
            var pick = candidate.get();
            // Fill existing matching stacks first so one type does not consume empty box space
            // that a later batch task needs for a different type.
            boolean usesEmpty = intoBox && dst.isEmpty();
            if (best == null || (bestUsesEmpty && !usesEmpty) || bestUsesEmpty == usesEmpty
                    && (pick.amount() > best.plan().amount()
                    || pick.amount() == best.plan().amount() && pick.steps().size() < best.plan().steps().size())) {
                best = new TransferInventory.Move(source, target, pick);
                bestUsesEmpty = usesEmpty;
            }
        }
        return best;
    }

    private void settle(ClickConfirmation.Outcome outcome) {
        if (outcome == ClickConfirmation.Outcome.REJECTED || !matchesLive()) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        if (outcome == ClickConfirmation.Outcome.WAITING) return;
        int credit = pending.step().credit();
        moved += credit;
        taskMoved += credit;
        pending = null;
        if (outcome == ClickConfirmation.Outcome.CONFIRMED_AND_STOP) {
            finish(stopping, false);
            return;
        }
        if (++stepIndex == move.plan().steps().size()) move = null;
        phase = Phase.READY;
    }

    private void close(Reason reason) {
        if (!matchesLive() || !cursor.isEmpty() || pending != null || !player.inventoryMenu.getCarried().isEmpty()) {
            finish(Reason.INTERFERENCE, true);
            return;
        }
        closing = reason;
        phase = Phase.WRITEBACK;
        ticks = WAIT;
        try {
            player.closeContainer();
        } catch (RuntimeException failure) {
            finish(Reason.NETWORK_ERROR, true);
        }
    }

    private boolean acceptBox(ItemStack raw) {
        if (!same(raw, outer())) return false;
        int i = boxMenuSlot();
        if (same(raw, bound.items()[i])) return true;
        if (!matchesOuter(raw)) return false;
        bound.items()[i] = raw.copy();
        return true;
    }

    private boolean acceptClosedBox(ItemStack raw) { return acceptBox(raw) && closedLive(); }
    private boolean matchesOuter(ItemStack raw) { return sameBoxShell(expectedBox, raw) && contentsMatch(raw, bound.items()); }

    static boolean sameBoxShell(ItemStack original, ItemStack raw) {
        if (!isBox(raw) || !ItemStack.isSameItem(original, raw)) return false;
        var a = original.getComponents();
        var b = raw.getComponents();
        for (var component : a.keySet()) {
            if (component != DataComponents.CONTAINER && !Objects.equals(a.get(component), b.get(component))) return false;
        }
        for (var component : b.keySet()) {
            if (component != DataComponents.CONTAINER && !a.keySet().contains(component)) return false;
        }
        return true;
    }

    /** Compare all 27 indexed positions, including holes, not just totals or non-empty items. */
    static boolean contentsMatch(ItemStack box, ItemStack[] storage) {
        var contents = box.get(DataComponents.CONTAINER);
        var slots = contents == null ? List.<ItemStack>of() : contents.allItemsCopyStream().toList();
        if (slots.size() > STORAGE && slots.subList(STORAGE, slots.size()).stream().anyMatch(stack -> !stack.isEmpty())) return false;
        if (storage == null) return true;
        for (int i = 0; i < STORAGE; i++) {
            if (!same(i < slots.size() ? slots.get(i) : ItemStack.EMPTY, storage[i])) return false;
        }
        return true;
    }

    private boolean mayRead() {
        if (!active()) return false;
        if (client.getConnection() != connection || client.player == null || client.level == null || client.gameMode == null) {
            finish(Reason.DISCONNECTED, phase == Phase.OPENING || phase == Phase.WRITEBACK);
        } else if (client.player != player || client.level != level) {
            finish(Reason.DIMENSION_CHANGED, true);
        } else if (!canOperate(player)) {
            finish(Reason.UNSUPPORTED_MODE, true);
        } else if ((phase == Phase.READY || phase == Phase.CLICK) && !owns()) {
            finish(Reason.INTERFERENCE, true);
        } else if (!client.isWindowActive()) {
            requestStop(Reason.FOCUS_LOST);
        }
        return active();
    }

    void requestStop(Reason reason) {
        if (!active() || stopping != null) return;
        stopping = reason;
        if (pending != null) pending.evidence().stop();
        else if (phase != Phase.WRITEBACK) finish(reason, phase == Phase.OPENING);
    }

    private void unrelated() {
        if (!(phase == Phase.OPENING ? openingLive() : matchesLive())) finish(Reason.INTERFERENCE, true);
    }

    private boolean owns() {
        return bound != null && player.containerMenu == bound.menu() && client.gui.screen() == bound.screen();
    }

    private boolean openingLive() {
        if (!same(outer(), expectedBox)) return false;
        for (var stage : stages) {
            if (!same(player.getInventory().getItem(stage.task().stagingSlot()), stage.initial())) return false;
        }
        var menu = player.containerMenu;
        if (menu == player.inventoryMenu) return idle(player);
        return menu.getType() == MenuType.SHULKER_BOX && client.gui.screen() instanceof AbstractContainerScreen<?> screen
                && screen.getMenu() == menu && menu.getCarried().isEmpty();
    }

    private boolean closedLive() {
        if (!idle(player) || !same(outer(), bound.items()[boxMenuSlot()])) return false;
        for (var stage : stages) {
            int slot = stage.task().stagingSlot();
            if (!same(player.getInventory().getItem(slot), bound.items()[stageMenuSlot(slot)])) return false;
        }
        return true;
    }

    private boolean matchesLive() {
        if (!owns() || state != bound.menu().getStateId() || !same(cursor, bound.menu().getCarried())
                || bound.menu().slots.size() != bound.items().length) return false;
        for (int i = 0; i < bound.items().length; i++) {
            if (!same(bound.items()[i], bound.menu().getSlot(i).getItem())) return false;
        }
        return true;
    }

    private void finish(Reason reason, boolean uncertain) {
        if (phase == Phase.OPENING && uncertain) ambiguousOpen = new WeakReference<>(connection);
        manualRecovery = uncertain || pending != null || bound != null && (cursor == null || !cursor.isEmpty()
                || !bound.menu().getCarried().isEmpty() || !matchesOuter(outer()));
        result = new Result(moved, reason);
        phase = null;
        player = null;
        level = null;
        connection = null;
        expectedBox = cursor = null;
        stages = List.of();
        pending = null;
        bound = null;
        move = null;
        stopping = closing = null;
    }

    private boolean idle(LocalPlayer current) {
        return client.gui.screen() == null && current.containerMenu == current.inventoryMenu
                && current.inventoryMenu.getCarried().isEmpty();
    }

    private ItemStack outer() { return player.getInventory().getItem(boxSlot); }
    private int boxMenuSlot() { return bound.playerSlots()[boxSlot]; }
    private Task task() { return stages.get(taskIndex).task(); }
    private int stageMenuSlot(int slot) { return bound.playerSlots()[slot]; }
    private ItemStack stack(int count) { return TransferInventory.stack(task().item, count); }
    private static int nextState(int state) { return (state + 1) & ClickConfirmation.STATE_MASK; }
    private static int inventoryMenuSlot(int index) { return index < 9 ? 36 + index : index; }
    private static boolean same(ItemStack a, ItemStack b) { return StackEquivalence.matches(a, b); }
    private static boolean canOperate(LocalPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().instabuild;
    }
    private static boolean isBox(ItemStack stack) {
        return stack != null && stack.getCount() == 1 && stack.getItem() instanceof BlockItem block
                && block.getBlock() instanceof ShulkerBoxBlock;
    }

    private static final class QuickApi {
        // Only the ordinary QuickShulker entry point; never construct a custom payload.
        private static final String PACKET = "net.kyrptonaught.quickshulker.network.OpenShulkerPacket";
        private static final Method OPEN = find();
        private static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("quickshulker", "open_shulker_packet");
        static boolean available() { return OPEN != null && ClientPlayNetworking.canSend(CHANNEL); }
        static void open(int menuSlot) throws ReflectiveOperationException { OPEN.invoke(null, menuSlot); }
        private static Method find() {
            try {
                var method = Class.forName(PACKET, false, PortableShulker.class.getClassLoader())
                        .getMethod("sendOpenPacket", int.class);
                return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class ? method : null;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                return null;
            }
        }
    }
}

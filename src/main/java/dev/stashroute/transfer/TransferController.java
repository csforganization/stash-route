package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Client-thread transfer queue. Only the real server menu and applied server packets can authorize a click. */
public final class TransferController {
    private static final int OPEN_TICKS = 100;
    private static final int CLICK_TICKS = 100;

    public record Scope(WarehouseStore.Bucket bucket, Object identity, Set<ContainerKey> allowedKeys) {
        public Scope {
            Objects.requireNonNull(bucket, "bucket");
            Objects.requireNonNull(identity, "identity");
            allowedKeys = Set.copyOf(allowedKeys);
        }
    }

    public interface Access {
        /** Null outside the selected warehouse scope. Identity must remain equal across cache refreshes. */
        Scope scope();
        /** Creative-category membership captured for this queue (NONE when unavailable). */
        Rule.CategoryMembership categoryMembership();
        /** Identity of this exact menu object, resolved by MenuTracker from the actual open and full sync. */
        Optional<ContainerKey> menuKey(AbstractContainerMenu menu);
        default boolean hasAuthoritativeSnapshot(AbstractContainerMenu menu) { return false; }
        /** Whether the previous normal uses are settled enough to associate a new open safely. */
        boolean canOpenAutomatically();
        /** Register the imminent normal block interaction with MenuTracker. */
        void expectOpen(BlockPos clicked);
    }

    public interface Walker {
        WalkResult tick(Minecraft client, ContainerKey target, boolean verified);
        /** When a walk started, do not interact until movement is released and the player has landed. */
        default boolean readyToInteract(Minecraft client, ContainerKey target) { return true; }
        default boolean awaitingStop() { return false; }
        /** Stop just the movement owned by this walker. */
        void stop(Minecraft client);
    }

    public enum WalkResult { MOVING, UNREACHABLE, INTERRUPTED }

    public enum Phase {
        IDLE("Idle"), SELECTING("Selecting container"), WALKING("Approaching container"),
        OPENING("Waiting for container contents"), TRANSFERRING("Transferring"),
        AWAITING_CONFIRMATION("Waiting for server confirmation"), CANCELLING("Stopping; settling last click"),
        FINISHED("Finished");

        private final String label;
        Phase(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum Reason {
        NONE(""), COMPLETED("Completed"), CANCELLED("Cancelled"), NOT_ATTEMPTED("Not attempted"),
        FOCUS_LOST("Game window lost focus"), DISCONNECTED("Disconnected"), DIMENSION_CHANGED("World or dimension changed"),
        SCOPE_CHANGED("Warehouse scope or container classification changed"),
        INTERFERENCE("Manual input or unexpected menu changes"), TIMEOUT("Server did not confirm the last click"),
        NO_STOCK("Not enough matching stock"), NO_MATCHING_CONTAINER("No matching classified container"),
        CONTAINER_FULL("No compatible container space"), INVENTORY_FULL("No compatible space in inventory or hotbar"),
        SOURCE_CHANGED("Selected inventory slot no longer holds the selected item"),
        APPROACH_MANUALLY("Baritone could not reach the container"),
        OPEN_FAILED("No matching server container contents received"),
        RELEASE_SNEAK("Release sneak before opening a container"),
        TARGET_CHANGED("The cached container is no longer at its recorded position"),
        UNSUPPORTED_MODE("Unavailable in creative, spectator, or while dead"),
        NETWORK_ERROR("Could not send the normal interaction"),
        PORTABLE_RECONNECT("The previous portable menu could not be verified; reconnect before trying again"),
        OPEN_FENCE("Previous interaction is still unconfirmed"),
        SCAN_PARTIAL("Some containers could not be scanned"), SCAN_EMPTY_HANDS("Empty both hands before scanning");

        private final String label;
        Reason(String label) { this.label = label; }
        public String label() { return label; }
    }

    /** Counts apply to the current (or last) order; orderIndex is one-based, zero when idle. */
    public record Status(boolean active, Phase phase, int orderIndex, int orderCount, long confirmed,
                         long requested, Reason reason, boolean manualRecovery) {}

    public record OrderResult(TransferOrder order, long confirmed, Reason reason) {}

    public record ScanFailure(ContainerKey key, Reason reason) {}
    public record ScanStatus(int total, int scanned, int failed, int remaining, List<ScanFailure> failures) {}

    private record Sent(PickupPlanner.Step step, int slot, ClickConfirmation<ItemStack> evidence) {}

    private final Minecraft client;
    private final Access access;
    private final Walker walker;
    private List<TransferOrder> orders = List.of();
    private final List<OrderResult> results = new ArrayList<>();
    private final Set<ContainerKey> tried = new HashSet<>();
    private final Set<ContainerKey> scanPending = new HashSet<>();
    private final List<ScanFailure> scanFailures = new ArrayList<>();
    private int scanTotal, scanned;
    private LocalPlayer player;
    private ClientLevel level;
    private ClientPacketListener connection;
    private WarehouseStore.Bucket bucket;
    private Object scopeIdentity;
    private int orderIndex = -1;
    private long confirmed;
    private Phase phase = Phase.IDLE;
    private Reason reason = Reason.NONE;
    private Reason firstPartial = Reason.NONE;
    private Reason bestMiss = Reason.NONE;
    private ContainerKey target;
    private TransferMenu binding;
    private TransferInventory.Move move;
    private int nextStep;
    private List<Integer> stagingSlots = List.of();
    private final Set<ContainerKey> checkedStorage = new HashSet<>();
    private Sent pending;
    private long clock;
    private long deadline;
    private boolean walking;
    private boolean waitingOpenFence;
    private boolean automaticUse;
    private boolean manualRecovery;

    public TransferController(Minecraft client, Access access, Walker walker) {
        this.client = Objects.requireNonNull(client, "client");
        this.access = Objects.requireNonNull(access, "access");
        this.walker = Objects.requireNonNull(walker, "walker");
    }

    /** The current transfer target for read-only HUD display, or null while no target is active. */
    public ContainerKey activeTarget() {
        return active() && client.level == level && client.player == player && client.getConnection() == connection
                ? target : null;
    }

    /** Called from the warehouse panel. True means the caller may now close its own panel. */
    public boolean start(List<TransferOrder> requested) { return start(requested, List.of()); }

    public boolean start(List<TransferOrder> requested, List<Integer> destinations) {
        if ((!destinations.isEmpty() && (destinations.size() != requested.size()
                || destinations.stream().anyMatch(slot -> slot < 0 || slot >= TransferMenu.PLAYER_SLOTS)))
                || requested.isEmpty() || !begin(false)) return false;
        stagingSlots = List.copyOf(destinations);
        orders = List.copyOf(requested);
        orderIndex = 0;
        return true;
    }

    private int stagingSlot(int index) { return stagingSlots.isEmpty() ? -1 : stagingSlots.get(index); }

    public boolean startScan() {
        if (!begin(true)) return false;
        scanTotal = scanPending.size();
        return true;
    }

    private boolean begin(boolean scan) {
        if (active() || !client.isWindowActive()) return false;
        LocalPlayer current = client.player;
        ClientLevel world = client.level;
        ClientPacketListener listener = client.getConnection();
        if (current == null || world == null || listener == null || client.gameMode == null) return false;
        Scope scope = access.scope();
        if (scope == null || !canOperate(current) || current.containerMenu != current.inventoryMenu
                || !current.inventoryMenu.getCarried().isEmpty()) return false;
        if (scan && (!(scope.identity() instanceof Region) || scope.allowedKeys().isEmpty()
                || !current.getMainHandItem().isEmpty() || !current.getOffhandItem().isEmpty())) return false;
        orders = List.of();
        stagingSlots = List.of();
        checkedStorage.clear();
        results.clear();
        scanPending.clear();
        scanFailures.clear();
        scanTotal = scanned = 0;
        if (scan) scanPending.addAll(scope.allowedKeys());
        tried.clear();
        player = current;
        level = world;
        connection = listener;
        bucket = scope.bucket();
        scopeIdentity = scope.identity();
        orderIndex = -1;
        confirmed = 0;
        reason = firstPartial = bestMiss = Reason.NONE;
        manualRecovery = false;
        phase = Phase.SELECTING;
        return true;
    }

    /** Remains available while reporting the finished run. */
    public Optional<ScanStatus> scanStatus() {
        return scanning() ? Optional.of(new ScanStatus(scanTotal, scanned, scanFailures.size(),
                scanTotal - scanned - scanFailures.size(), List.copyOf(scanFailures))) : Optional.empty();
    }

    private boolean scanning() { return scanTotal != 0; }

    public void tick() {
        if (!active()) return;
        clock++;
        Scope scope = validateContext();
        if (scope == null) return;
        observeFocus();
        if (!active()) return;
        if (binding != null && !binding.matchesLive()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        switch (phase) {
            case SELECTING -> {
                if (scanning()) selectScan(scope);
                else select(scope);
            }
            case WALKING -> approach();
            case OPENING -> waitForOpen();
            case TRANSFERRING -> {
                if (scanning()) finishScannedContainer();
                else transfer();
            }
            case AWAITING_CONFIRMATION, CANCELLING -> {
                if (clock >= deadline) abort(Reason.TIMEOUT);
            }
            default -> { }
        }
    }

    /** Never sends a new click or closes a screen. A click already sent can still be confirmed. */
    public void cancel() { requestStop(Reason.CANCELLED); }

    void requestStop(Reason why) { stopAfterPending(why); }

    private void observeFocus() {
        if (!client.isWindowActive()) stopAfterPending(Reason.FOCUS_LOST);
    }

    private void stopAfterPending(Reason why) {
        if (!active() || phase == Phase.CANCELLING) return;
        stopWalking();
        if (pending != null) {
            pending.evidence().stop();
            phase = Phase.CANCELLING;
            reason = why;
        } else {
            abort(why);
        }
    }

    /** Applies the same focus rule even when the next packet runs before the next client tick. */
    private boolean mayReadEvidence() {
        if (!active() || validateContext() == null) return false;
        observeFocus();
        return active();
    }

    /** A stopped queue may only settle existing evidence, never dispatch an interaction. */
    private boolean mayDispatch() {
        observeFocus();
        return active() && phase != Phase.CANCELLING;
    }

    public void disconnected() {
        if (active()) abort(Reason.DISCONNECTED);
    }

    /** Must precede a competing manual interaction; unlike Cancel it invalidates ambiguous evidence. */
    public void onManualInteraction() {
        if (active() && !automaticUse) abort(Reason.INTERFERENCE);
    }

    public boolean openingAutomatically() {
        return automaticUse;
    }

    public Status status() {
        long requested = orderIndex >= 0 ? order().amount() : 0;
        boolean carried = binding != null && !binding.menu.getCarried().isEmpty();
        return new Status(active(), phase, scanning() ? Math.min(scanTotal, scanned + scanFailures.size() + 1) : orderIndex + 1,
                scanning() ? scanTotal : orders.size(), scanning() ? scanned : confirmed, scanning() ? scanTotal : requested, reason,
                manualRecovery || carried && phase == Phase.CANCELLING);
    }

    public List<OrderResult> results() {
        return List.copyOf(results);
    }

    /** Forward the original packet payload after vanilla has applied it, and after MenuTracker. */
    public void onContent(int menuId, int stateId, List<ItemStack> rawItems, ItemStack rawCarried) {
        if (!mayReadEvidence()) return;
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == player.inventoryMenu || menuId != menu.containerId) {
            verifyUnrelatedMenuUpdate(menuId);
            return;
        }
        if (phase == Phase.OPENING) {
            if (!keyMatches(menu) || scanning() && !access.hasAuthoritativeSnapshot(menu)) {
                abort(Reason.INTERFERENCE);
                return;
            }
            binding = TransferMenu.bind(client, player, target, stateId, rawItems, rawCarried);
            if (binding == null) abort(Reason.INTERFERENCE);
            else {
                checkedStorage.add(target);
                phase = Phase.TRANSFERRING;
            }
            return;
        }
        if (binding == null || pending == null || !TransferMenu.contentApplied(menu, stateId, rawItems, rawCarried)
                || !binding.unchangedExcept(pending.slot(), rawItems)) {
            abort(Reason.INTERFERENCE);
            return;
        }
        var outcome = pending.evidence().content(stateId, rawItems.get(pending.slot()), rawCarried);
        if (outcome != ClickConfirmation.Outcome.REJECTED) binding.install(stateId, rawItems, rawCarried);
        settle(outcome);
    }

    public void onSlot(int menuId, int stateId, int slot, ItemStack rawItem) {
        if (!mayReadEvidence()) return;
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == player.inventoryMenu || menuId != menu.containerId) {
            verifyUnrelatedMenuUpdate(menuId);
            return;
        }
        if (binding == null || pending == null || slot < 0 || slot >= binding.items.length
                || stateId != menu.getStateId() || !StackEquivalence.matches(rawItem, menu.getSlot(slot).getItem())) {
            abort(Reason.INTERFERENCE);
            return;
        }
        var outcome = pending.evidence().slot(stateId, slot, rawItem);
        if (outcome != ClickConfirmation.Outcome.REJECTED) {
            binding.state = stateId;
            binding.items[slot] = rawItem.copy();
        }
        settle(outcome);
    }

    public void onCursor(ItemStack rawCarried) {
        if (!mayReadEvidence()) return;
        if (binding == null) {
            if (!rawCarried.isEmpty()) abort(Reason.INTERFERENCE);
            return;
        }
        if (pending == null || !StackEquivalence.matches(rawCarried, binding.menu.getCarried())) {
            abort(Reason.INTERFERENCE);
            return;
        }
        var outcome = pending.evidence().cursor(rawCarried);
        if (outcome != ClickConfirmation.Outcome.REJECTED) binding.cursor = rawCarried.copy();
        settle(outcome);
    }

    /** Separate, stateless player-slot packets must never acknowledge a container click. */
    public void onPlayerInventory(int inventorySlot, ItemStack rawItem) {
        if (!mayReadEvidence()) return;
        if (binding != null && inventorySlot >= 0 && inventorySlot < TransferMenu.PLAYER_SLOTS) {
            int slot = binding.playerSlots[inventorySlot];
            if (!StackEquivalence.matches(binding.items[slot], rawItem) || !binding.matchesLive()) abort(Reason.INTERFERENCE);
        }
    }

    private void verifyUnrelatedMenuUpdate(int menuId) {
        // An inventory-menu packet can still affect the same backing hotbar. Never count it as evidence.
        if (menuId == 0 && binding != null && !binding.matchesLive()) abort(Reason.INTERFERENCE);
    }

    private boolean active() {
        return phase != Phase.IDLE && phase != Phase.FINISHED;
    }

    private TransferOrder order() {
        return orders.get(orderIndex);
    }

    private static boolean canOperate(LocalPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().instabuild;
    }

    /** Checks identity and live authority, but deliberately does not require partial acknowledgements to be atomic. */
    private Scope validateContext() {
        if (client.getConnection() != connection || client.player == null || client.level == null || client.gameMode == null) {
            abort(Reason.DISCONNECTED);
            return null;
        }
        if (client.level != level || client.player != player) {
            abort(Reason.DIMENSION_CHANGED);
            return null;
        }
        if (!canOperate(player)) {
            abort(Reason.UNSUPPORTED_MODE);
            return null;
        }
        Scope current = access.scope();
        if (current == null || current.bucket() != bucket || !scopeIdentity.equals(current.identity())) {
            return stopForScopeChange();
        }
        if (target != null) {
            StoredContainer entry = current.bucket().entry(target);
            if (!current.allowedKeys().contains(target) || entry == null) {
                if (scanning() && phase == Phase.WALKING && !waitingOpenFence) finishScanTarget(Reason.TARGET_CHANGED);
                else return stopForScopeChange();
            } else if (!scanning() && order().direction() == TransferOrder.Direction.DEPOSIT
                    && !entry.rule().accepts(order().item(), access.categoryMembership())) {
                return stopForScopeChange();
            }
            if (binding != null && !ownsLiveTarget()) {
                abort(Reason.INTERFERENCE);
                return null;
            }
        }
        return current;
    }

    private Scope stopForScopeChange() {
        // Never schedule another action out of scope. An already-sent click may still settle
        // if the exact menu and loaded physical target remain verifiable in this session.
        if (pending == null || binding == null || !ownsLiveTarget()) {
            abort(Reason.SCOPE_CHANGED);
            return null;
        }
        stopAfterPending(Reason.SCOPE_CHANGED);
        return new Scope(bucket, scopeIdentity, Set.of());
    }

    private boolean ownsLiveTarget() {
        return binding.owns(client, player) && keyMatches(binding.menu) && resolved(target);
    }

    private boolean keyMatches(AbstractContainerMenu menu) {
        return target != null && access.menuKey(menu).filter(target::equals).isPresent();
    }

    private boolean idleMenu() {
        return client.gui.screen() == null && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty();
    }

    private void select(Scope scope) {
        if (!idleMenu()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        TransferOrder order = order();
        ItemStack item = order.item();
        if (order.direction() == TransferOrder.Direction.DEPOSIT) {
            ItemStack source = player.getInventory().getItem(order.inventorySlot());
            if (!TransferInventory.sameItem(source, item)) {
                advance(source.isEmpty() && confirmed > 0 ? Reason.NO_STOCK : Reason.SOURCE_CHANGED);
                return;
            }
        } else if (!TransferInventory.playerHasSpace(player, item, stagingSlot(orderIndex))) {
            advance(Reason.INVENTORY_FULL);
            return;
        }
        ContainerKey best = null;
        int bestRank = Integer.MAX_VALUE;
        double bestDistance = Double.POSITIVE_INFINITY;
        Map<ContainerKey, StoredContainer> entries = scope.bucket().entries();
        for (ContainerKey key : scope.allowedKeys()) {
            if (tried.contains(key)) continue;
            StoredContainer entry = entries.get(key);
            if (entry == null) continue;
            int rank = TransferInventory.cacheRank(order.direction(), entry, item, access.categoryMembership());
            if (rank < 0) continue;
            if (rank == 2 && checkedStorage.contains(key)) {
                remember(Reason.CONTAINER_FULL);
                continue;
            }
            double distance = distance(key);
            if (best == null || rank < bestRank || rank == bestRank && (distance < bestDistance
                    || distance == bestDistance && compare(key, best) < 0)) {
                best = key;
                bestRank = rank;
                bestDistance = distance;
            }
        }
        if (best == null) {
            advance(bestMiss != Reason.NONE ? bestMiss : order.direction() == TransferOrder.Direction.DEPOSIT
                    ? Reason.NO_MATCHING_CONTAINER : Reason.NO_STOCK);
        } else {
            target = best;
            tried.add(best);
            phase = Phase.WALKING;
        }
    }

    private void selectScan(Scope scope) {
        if (!idleMenu()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        for (var iterator = scanPending.iterator(); iterator.hasNext();) {
            var key = iterator.next();
            if (!scope.allowedKeys().contains(key) || scope.bucket().entry(key) == null) {
                scanFailures.add(new ScanFailure(key, Reason.TARGET_CHANGED));
                iterator.remove();
            }
        }
        if (scanPending.isEmpty()) {
            finish(scanFailures.isEmpty() ? Reason.COMPLETED : Reason.SCAN_PARTIAL);
            return;
        }
        target = scanPending.stream().min(java.util.Comparator.comparingDouble(this::distance)
                .thenComparing(TransferController::compare).thenComparing(key -> key.blockId().toString())).orElseThrow();
        phase = Phase.WALKING;
    }

    private void finishScannedContainer() {
        // The packet path already verified, bound and saved this exact menu's full snapshot.
        // No pickup planning or slot clicks run on a scan, even with an empty box.
        if (binding == null || !binding.cursor.isEmpty()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        finishScanTarget(Reason.COMPLETED);
    }

    private void finishScanTarget(Reason outcome) {
        ContainerKey completed = target;
        if (!releaseForProgress()) return;
        scanPending.remove(completed);
        if (outcome == Reason.COMPLETED) scanned++;
        else scanFailures.add(new ScanFailure(completed, outcome));
        phase = Phase.SELECTING;
    }

    private void approach() {
        if (!mayDispatch()) return;
        if (!idleMenu() || client.options.keyUse.isDown() || client.options.keyAttack.isDown()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        if (scanning() && (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty())) {
            abort(Reason.SCAN_EMPTY_HANDS);
            return;
        }
        if (player.isShiftKeyDown() || player.isSecondaryUseActive()) {
            abort(Reason.RELEASE_SNEAK);
            return;
        }
        boolean verified = resolved(target);
        if (!verified && ContainerResolver.allChunksLoaded(level, target)) {
            tryNext(Reason.TARGET_CHANGED);
            return;
        }
        if (waitingOpenFence && clock >= deadline) {
            abort(Reason.OPEN_FENCE);
            return;
        }
        BlockHitResult hit = verified ? reachable(target) : null;
        if (hit == null || walking && !walker.readyToInteract(client, target)) {
            if (waitingOpenFence) {
                tryNext(Reason.APPROACH_MANUALLY);
                return;
            }
            // Allow the owned goto to settle before interacting, including while landing.
            if (hit != null && walking && walker.awaitingStop()) return;
            walking = true;
            try {
                switch (walker.tick(client, target, verified)) {
                    case MOVING -> { }
                    case UNREACHABLE -> tryNext(Reason.APPROACH_MANUALLY);
                    case INTERRUPTED -> abort(Reason.INTERFERENCE);
                }
            } catch (RuntimeException ex) {
                System.getLogger(TransferController.class.getName()).log(System.Logger.Level.WARNING, "Baritone goto failed", ex);
                tryNext(Reason.APPROACH_MANUALLY);
            }
            return;
        }
        stopWalking();
        if (!access.canOpenAutomatically()) {
            if (!waitingOpenFence) {
                waitingOpenFence = true;
                deadline = clock + OPEN_TICKS;
            }
            return;
        }
        waitingOpenFence = false;
        phase = Phase.OPENING;
        deadline = clock + OPEN_TICKS;
        automaticUse = true;
        try {
            access.expectOpen(hit.getBlockPos());
            // Normal main-hand block interaction; do not dispatch a separate item-use action.
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        } catch (RuntimeException ex) {
            abort(Reason.NETWORK_ERROR);
        } finally {
            automaticUse = false;
        }
    }

    private void waitForOpen() {
        // Do not retry an ambiguous open: a delayed server response might still open an unrelated GUI.
        if (clock >= deadline) {
            abort(Reason.OPEN_FAILED);
            return;
        }
        if (player.containerMenu == player.inventoryMenu && !idleMenu()) abort(Reason.INTERFERENCE);
    }

    private void transfer() {
        if (binding == null || !binding.matchesLive() || reachable(target) == null) {
            abort(Reason.INTERFERENCE);
            return;
        }
        TransferOrder order = order();
        if (move == null) {
            if (!binding.cursor.isEmpty()) {
                abort(Reason.INTERFERENCE);
                return;
            }
            long remaining = order.amount() - confirmed;
            if (remaining == 0) {
                advance(Reason.COMPLETED);
                return;
            }
            ItemStack item = order.item();
            if (order.direction() == TransferOrder.Direction.DEPOSIT) {
                ItemStack source = binding.items[binding.playerSlots[order.inventorySlot()]];
                if (!TransferInventory.sameItem(source, item)) {
                    advance(source.isEmpty() && confirmed > 0 ? Reason.NO_STOCK : Reason.SOURCE_CHANGED);
                    return;
                }
                move = TransferInventory.deposit(binding, player, order.inventorySlot(), item, remaining);
                if (move == null) {
                    tryNext(Reason.CONTAINER_FULL);
                    return;
                }
            } else {
                if (!TransferInventory.playerHasSpace(player, item, stagingSlot(orderIndex))) {
                    advance(Reason.INVENTORY_FULL);
                    return;
                }
                if (!TransferInventory.hasStock(binding, item)) {
                    tryNext(Reason.NO_STOCK);
                    return;
                }
                move = TransferInventory.withdraw(binding, player, item, remaining, stagingSlot(orderIndex));
                if (move == null) {
                    tryNext(Reason.INVENTORY_FULL);
                    return;
                }
            }
            nextStep = 0;
        }
        sendNext(order.item());
    }

    private void sendNext(ItemStack item) {
        if (!mayDispatch()) return;
        PickupPlanner.Step step = move.plan().steps().get(nextStep);
        var before = step.before();
        if (pending != null || !StackEquivalence.matches(binding.items[move.source()], TransferInventory.stack(item, before.source()))
                || !StackEquivalence.matches(binding.items[move.target()], TransferInventory.stack(item, before.target()))
                || !StackEquivalence.matches(binding.cursor, TransferInventory.stack(item, before.carried()))) {
            abort(Reason.INTERFERENCE);
            return;
        }
        boolean source = step.side() == PickupPlanner.Side.SOURCE;
        int slot = source ? move.source() : move.target();
        int state = binding.menu.getStateId();
        try {
            var evidence = new ClickConfirmation<>(slot, state,
                    TransferInventory.stack(item, source ? step.after().source() : step.after().target()),
                    TransferInventory.stack(item, step.after().carried()), StackEquivalence::matches);
            var previousCarried = HashedStack.create(binding.cursor, connection.decoratedHashOpsGenenerator());
            var packet = new ServerboundContainerClickPacket(binding.menu.containerId, state, (short) slot,
                    (byte) step.button(), ContainerInput.PICKUP, Int2ObjectMaps.emptyMap(), previousCarried);
            pending = new Sent(step, slot, evidence);
            phase = Phase.AWAITING_CONFIRMATION;
            deadline = clock + CLICK_TICKS;
            // No local click simulation and no claim about a changed slot or predicted cursor.
            connection.send(packet);
        } catch (RuntimeException ex) {
            abort(Reason.NETWORK_ERROR);
        }
    }

    private void settle(ClickConfirmation.Outcome outcome) {
        if (outcome == ClickConfirmation.Outcome.REJECTED || !binding.matchesLive()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        if (outcome == ClickConfirmation.Outcome.WAITING) return;
        Sent done = pending;
        pending = null;
        confirmed += done.step().credit();
        if (outcome == ClickConfirmation.Outcome.CONFIRMED_AND_STOP) {
            abort(reason);
            return;
        }
        if (++nextStep == move.plan().steps().size()) move = null;
        phase = Phase.TRANSFERRING;
    }

    private void tryNext(Reason miss) {
        if (scanning()) {
            finishScanTarget(miss);
            return;
        }
        remember(miss);
        if (!releaseForProgress()) return;
        phase = Phase.SELECTING;
    }

    private void remember(Reason miss) {
        if (bestMiss == Reason.NONE || miss == Reason.APPROACH_MANUALLY) bestMiss = miss;
    }

    private void advance(Reason outcome) {
        boolean more = orderIndex + 1 < orders.size();
        boolean retain = false;
        if (outcome == Reason.COMPLETED && more) {
            if (!mayDispatch()) return;
            retain = canKeepMenuFor(orders.get(orderIndex + 1));
        }
        if (!retain && (more || outcome == Reason.COMPLETED) && !releaseForProgress()) return;
        results.add(new OrderResult(order(), confirmed, outcome));
        if (outcome != Reason.COMPLETED && firstPartial == Reason.NONE) firstPartial = outcome;
        if (more) {
            orderIndex++;
            confirmed = 0;
            bestMiss = Reason.NONE;
            tried.clear();
            if (retain) tried.add(target);
            phase = retain ? Phase.TRANSFERRING : Phase.SELECTING;
        } else {
            finish(firstPartial == Reason.NONE ? Reason.COMPLETED : firstPartial);
        }
    }

    /** Reuse a verified menu for the next compatible order, in either direction. */
    private boolean canKeepMenuFor(TransferOrder next) {
        if (binding == null || pending != null || move != null || !binding.cursor.isEmpty()
                || !ownsLiveTarget() || !binding.matchesLive() || reachable(target) == null) return false;
        ItemStack item = next.item();
        if (next.direction() == TransferOrder.Direction.WITHDRAW) {
            return TransferInventory.withdraw(binding, player, item, next.amount(), stagingSlot(orderIndex + 1)) != null;
        }
        StoredContainer entry = bucket.entry(target);
        return entry != null && entry.rule().accepts(item, access.categoryMembership())
                && TransferInventory.deposit(binding, player, next.inventorySlot(), item, next.amount()) != null;
    }

    /** Successful progression alone closes an owned, empty-cursor vanilla GUI. */
    private boolean releaseForProgress() {
        if (!mayDispatch()) return false;
        stopWalking();
        if (binding != null) {
            if (pending != null || !binding.owns(client, player) || !keyMatches(binding.menu)
                    || !binding.cursor.isEmpty() || !binding.matchesLive()) {
                abort(Reason.INTERFERENCE);
                return false;
            }
            player.closeContainer();
        }
        binding = null;
        move = null;
        target = null;
        waitingOpenFence = false;
        return true;
    }

    private void abort(Reason failure) {
        if (scanning()) {
            if (target != null && phase == Phase.OPENING && failure == Reason.OPEN_FAILED) {
                scanFailures.add(new ScanFailure(target, failure));
            }
        } else {
            results.add(new OrderResult(order(), confirmed, failure));
            for (int i = orderIndex + 1; i < orders.size(); i++) {
                results.add(new OrderResult(orders.get(i), 0, Reason.NOT_ATTEMPTED));
            }
        }
        finish(failure);
    }

    private void finish(Reason outcome) {
        stopWalking();
        // A dispatched click may still be processed after a stop. Never close or try to fix the GUI.
        manualRecovery = pending != null || binding != null && (!binding.cursor.isEmpty()
                || !binding.menu.getCarried().isEmpty());
        target = null;
        binding = null;
        move = null;
        pending = null;
        player = null;
        level = null;
        connection = null;
        bucket = null;
        scopeIdentity = null;
        tried.clear();
        scanPending.clear();
        waitingOpenFence = false;
        reason = outcome;
        phase = Phase.FINISHED;
    }

    private void stopWalking() {
        if (walking) {
            walking = false;
            walker.stop(client);
        }
    }

    private boolean resolved(ContainerKey key) {
        return ContainerResolver.resolve(level, key.first()).filter(key::equals).isPresent();
    }

    private BlockHitResult reachable(ContainerKey key) {
        BlockHitResult hit = hit(key.first());
        return hit == null && key.second() != null ? hit(key.second()) : hit;
    }

    private BlockHitResult hit(BlockPos pos) {
        if (!level.getWorldBorder().isWithinBounds(pos) || !player.isWithinBlockInteractionRange(pos, 0.0)
                || !ContainerResolver.resolve(level, pos).filter(target::equals).isPresent()) return null;
        Vec3 eye = player.getEyePosition();
        var boxes = level.getBlockState(pos).getShape(level, pos).toAabbs().stream()
                .map(box -> box.move(pos)).toList();
        return ContainerReach.find(eye, pos, boxes, player.blockInteractionRange(), end ->
                level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)));
    }

    private double distance(ContainerKey key) {
        Vec3 eye = player.getEyePosition();
        double first = eye.distanceToSqr(Vec3.atCenterOf(key.first()));
        return key.second() == null ? first : Math.min(first, eye.distanceToSqr(Vec3.atCenterOf(key.second())));
    }

    private static int compare(ContainerKey a, ContainerKey b) {
        int x = Integer.compare(a.first().getX(), b.first().getX());
        if (x != 0) return x;
        int y = Integer.compare(a.first().getY(), b.first().getY());
        return y != 0 ? y : Integer.compare(a.first().getZ(), b.first().getZ());
    }
}

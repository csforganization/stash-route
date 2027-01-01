package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.client.StashRouteConfig;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.MenuTracker;
import dev.stashroute.panel.WarehouseScope;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.ArrayDeque;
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
    private static final int OPEN_TICKS = MenuTracker.AUTOMATIC_OPEN_TICKS;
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
        PLACE_SPACE("No safe space nearby to place the block"),
        PLACE_REFUSED("The server did not allow placement"),
        PLACE_UNSAFE_ITEM("This item may lose data when placed"),
        PLACE_RECOVERY("Check the temporary work site and recover the item"),
        PICKAXE_REQUIRED("An unlocked pickaxe with enough durability is needed to recover the stonecutter"),
        PORTABLE_RECONNECT("The previous portable menu could not be verified; reconnect before trying again"),
        OPEN_FENCE("Previous interaction is still unconfirmed"),
        INVENTORY_SLOT_LOCKED("The inventory slot is locked by Inventory Profiles Next"),
        CRAFT_TABLE_REQUIRED("No crafting table in the inventory or the scanned warehouse stock"),
        STONECUTTER_REQUIRED("No stonecutter in the inventory or the scanned warehouse stock"),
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

    private record Sent(int credit, int pickupSlot, ClickConfirmation<ItemStack> evidence) {
        boolean whole() { return pickupSlot < 0; }
    }

    private record BatchPending(int orderIndex, Sent sent) {}
    private record PlannedClick(int orderIndex, int revision, int slot, int button, ContainerInput input,
                                ItemStack beforeCursor, Sent sent) {}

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
    private ItemStack[] heldSnapshot;
    private boolean ordinaryQueue;
    private ItemStack findItem = ItemStack.EMPTY;
    private final Set<ContainerKey> checkedStorage = new HashSet<>();
    private Sent pending;
    private final ArrayDeque<BatchPending> sentTail = new ArrayDeque<>();
    private boolean burstInFlight;
    private int batchLimit;
    private long clock;
    private long deadline;
    private boolean walking;
    private boolean waitingOpenFence;
    private boolean automaticUse;
    private boolean manualRecovery;
    private boolean sendingMenuInput;

    public TransferController(Minecraft client, Access access, Walker walker) {
        this.client = Objects.requireNonNull(client, "client");
        this.access = Objects.requireNonNull(access, "access");
        this.walker = Objects.requireNonNull(walker, "walker");
    }

    Rule.CategoryMembership categoryMembership() { return access.categoryMembership(); }

    public boolean sendingMenuInput() { return sendingMenuInput; }

    /** The current transfer target for read-only HUD display, or null while no target is active. */
    public ContainerKey activeTarget() {
        return active() && client.level == level && client.player == player && client.getConnection() == connection
                ? target : null;
    }

    /** Called from the warehouse panel. True means the caller may now close its own panel. */
    public boolean start(List<TransferOrder> requested) {
        if (!startPrepared(requested, List.of(), List.of())) return false;
        ordinaryQueue = requested.stream().noneMatch(order -> order.preferredHandSlot() >= 0);
        return true;
    }

    public boolean start(List<TransferOrder> requested, List<Integer> destinations) {
        return startPrepared(requested, destinations, List.of());
    }

    /** Projection-only inventory lease including the state before the first warehouse click. */
    boolean startPrepared(List<TransferOrder> requested, List<Integer> destinations, List<ItemStack> held) {
        if (!destinations.isEmpty() && requested.stream().anyMatch(order -> order.preferredHandSlot() >= 0)) return false;
        if (!held.isEmpty() && held.size() != TransferMenu.PLAYER_SLOTS) return false;
        if ((!destinations.isEmpty() && (destinations.size() != requested.size()
                || destinations.stream().anyMatch(slot -> slot < 0 || slot >= TransferMenu.PLAYER_SLOTS)))
                || requested.isEmpty() || !begin(false, null)) return false;
        stagingSlots = List.copyOf(destinations);
        heldSnapshot = held.isEmpty() ? null : held.stream().map(ItemStack::copy).toArray(ItemStack[]::new);
        var config = StashRouteConfig.get();
        // A hand-first request must pin the selected slot and check each acknowledged placement.
        batchLimit = config.fastTransfers() && requested.stream().noneMatch(order -> order.preferredHandSlot() >= 0)
                ? config.batchLimit() : 1;
        orders = List.copyOf(requested);
        orderIndex = 0;
        return true;
    }

    private int stagingSlot(int index) { return stagingSlots.isEmpty() ? -1 : stagingSlots.get(index); }

    /** Open the nearest matching cached container in the caller's active warehouse scope. */
    public boolean startFind(ItemStack item) {
        if (item == null || item.isEmpty() || !begin(false, null)) return false;
        findItem = item.copyWithCount(1);
        return true;
    }

    public boolean startScan() { return startScan(null); }

    /** A capacity check must not open unrelated classified containers. Null requests a full scan. */
    boolean startScan(Set<ContainerKey> targets) {
        if (!begin(true, targets)) return false;
        scanTotal = scanPending.size();
        return true;
    }

    private boolean begin(boolean scan, Set<ContainerKey> targets) {
        if (active() || !client.isWindowActive()) return false;
        LocalPlayer current = client.player;
        ClientLevel world = client.level;
        ClientPacketListener listener = client.getConnection();
        if (current == null || world == null || listener == null || client.gameMode == null) return false;
        Scope scope = access.scope();
        if (scope == null || !canOperate(current) || current.containerMenu != current.inventoryMenu
                || !current.inventoryMenu.getCarried().isEmpty()) return false;
        if (targets != null && (targets.isEmpty() || !scope.allowedKeys().containsAll(targets))) return false;
        if (scan && (!(scope.identity() instanceof Region || scope.identity() == WarehouseScope.Mode.LOADED) || scope.allowedKeys().isEmpty()
                || !current.getMainHandItem().isEmpty() || !current.getOffhandItem().isEmpty())) return false;
        orders = List.of();
        stagingSlots = List.of();
        heldSnapshot = null;
        findItem = ItemStack.EMPTY;
        ordinaryQueue = false;
        checkedStorage.clear();
        results.clear();
        scanPending.clear();
        scanFailures.clear();
        scanTotal = scanned = 0;
        if (scan) scanPending.addAll(targets == null ? scope.allowedKeys() : targets);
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
        if (binding == null && !expectedPlayerSlots()) { abort(Reason.SOURCE_CHANGED); return; }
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
            if (!burstInFlight) pending.evidence().stop();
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
            if (!expectedPlayerSlots()) { abort(Reason.SOURCE_CHANGED); return; }
            if (!keyMatches(menu) || (scanning() || !findItem.isEmpty()) && !access.hasAuthoritativeSnapshot(menu)) {
                abort(Reason.INTERFERENCE);
                return;
            }
            binding = TransferMenu.bind(client, player, target, stateId, rawItems, rawCarried);
            if (binding == null) abort(Reason.INTERFERENCE);
            else if (!findItem.isEmpty()) {
                // Hand off only a verified menu with stock. Empty candidates follow the normal close-and-reselect path.
                if (!ownsLiveTarget() || reachable(target) == null) abort(Reason.INTERFERENCE);
                else if (TransferInventory.hasStock(binding, findItem)) finish(Reason.COMPLETED);
                else tryNext(Reason.NO_STOCK);
            } else {
                checkedStorage.add(target);
                phase = Phase.TRANSFERRING;
            }
            return;
        }
        if (burstInFlight || binding == null || !TransferMenu.contentApplied(menu, stateId, rawItems, rawCarried)) {
            abort(Reason.INTERFERENCE);
            return;
        }
        if (pending == null && binding.refreshOpening(stateId)) return;
        if (pending == null || !binding.unchangedExcept(pending.evidence()::changesSlot, rawItems)) {
            abort(Reason.INTERFERENCE);
            return;
        }
        var outcome = pending.evidence().contents(stateId, rawItems, rawCarried);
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
        if (binding == null || slot < 0 || slot >= binding.items.length
                || stateId != menu.getStateId() || !StackEquivalence.matches(rawItem, menu.getSlot(slot).getItem())) {
            abort(Reason.INTERFERENCE);
            return;
        }
        if (pending == null) {
            if (!binding.refreshOpening(stateId)) abort(Reason.INTERFERENCE);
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
        if (pending == null && rawCarried.isEmpty() && binding.refreshOpening(binding.state)) return;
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

    private boolean expectedPlayerSlots() {
        if (heldSnapshot == null) return true;
        for (int i = 0; i < heldSnapshot.length; i++) {
            if (!StackEquivalence.matches(heldSnapshot[i], player.getInventory().getItem(i))) return false;
        }
        return true;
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
        if (orderIndex >= 0 && order().preferredHandSlot() >= 0
                && (player.getInventory().getSelectedSlot() != order().preferredHandSlot()
                    || !TransferInventory.sameItem(player.getMainHandItem(), order().item()))) {
            abort(Reason.SOURCE_CHANGED);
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
            } else if (!scanning() && findItem.isEmpty() && order().direction() == TransferOrder.Direction.DEPOSIT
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
        return ClientUi.screen(client) == null && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty();
    }

    private void select(Scope scope) {
        if (!idleMenu()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        if (!findItem.isEmpty()) {
            selectCached(scope, TransferOrder.Direction.WITHDRAW, findItem);
            return;
        }
        TransferOrder order = order();
        ItemStack item = order.item();
        var policy = InventoryProfilesSlots.policy();
        if (order.direction() == TransferOrder.Direction.DEPOSIT) {
            if (policy.isLocked(order.inventorySlot())) { advance(Reason.INVENTORY_SLOT_LOCKED); return; }
            ItemStack source = player.getInventory().getItem(order.inventorySlot());
            if (!TransferInventory.sameItem(source, item)) {
                advance(source.isEmpty() && confirmed > 0 ? Reason.NO_STOCK : Reason.SOURCE_CHANGED);
                return;
            }
        } else if (!TransferInventory.playerHasSpace(player, item, stagingSlot(orderIndex), policy)) {
            advance(Reason.INVENTORY_FULL);
            return;
        }
        selectCached(scope, order.direction(), item);
    }

    private void selectCached(Scope scope, TransferOrder.Direction direction, ItemStack item) {
        ContainerKey best = null;
        int bestRank = Integer.MAX_VALUE;
        double bestDistance = Double.POSITIVE_INFINITY;
        var categories = access.categoryMembership();
        Vec3 eye = player.getEyePosition();
        for (ContainerKey key : scope.allowedKeys()) {
            if (tried.contains(key)) continue;
            StoredContainer entry = scope.bucket().entry(key);
            if (entry == null) continue;
            int rank = TransferInventory.cacheRank(direction, entry, item, categories);
            if (rank < 0) continue;
            if (rank == 2 && checkedStorage.contains(key)) {
                remember(Reason.CONTAINER_FULL);
                continue;
            }
            double distance = distance(key, eye);
            if (best == null || rank < bestRank || rank == bestRank && (distance < bestDistance
                    || distance == bestDistance && compare(key, best) < 0)) {
                best = key;
                bestRank = rank;
                bestDistance = distance;
            }
        }
        if (best == null) {
            Reason miss = bestMiss != Reason.NONE ? bestMiss : direction == TransferOrder.Direction.DEPOSIT
                    ? Reason.NO_MATCHING_CONTAINER : Reason.NO_STOCK;
            if (findItem.isEmpty()) advance(miss);
            else finish(miss);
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
        Vec3 eye = player.getEyePosition();
        ContainerKey nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (var iterator = scanPending.iterator(); iterator.hasNext();) {
            var key = iterator.next();
            if (!scope.allowedKeys().contains(key) || scope.bucket().entry(key) == null) {
                scanFailures.add(new ScanFailure(key, Reason.TARGET_CHANGED));
                iterator.remove();
                continue;
            }
            double distance = distance(key, eye);
            int byDistance = Double.compare(distance, nearestDistance);
            if (nearest == null || byDistance < 0 || byDistance == 0 && compareScanKeys(key, nearest) < 0) {
                nearest = key;
                nearestDistance = distance;
            }
        }
        if (nearest == null) {
            finish(scanFailures.isEmpty() ? Reason.COMPLETED : Reason.SCAN_PARTIAL);
            return;
        }
        target = nearest;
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
        // Adjacent completed orders can reuse their confirmed menu without an empty transition tick.
        while (move == null && confirmed == order().amount()) {
            advance(Reason.COMPLETED);
            if (phase != Phase.TRANSFERRING) return;
        }
        TransferOrder order = order();
        if (move == null) {
            if (!binding.cursor.isEmpty()) {
                abort(Reason.INTERFERENCE);
                return;
            }
            long remaining = order.amount() - confirmed;
            ItemStack item = order.item();
            var policy = InventoryProfilesSlots.policy();
            var whole = preferredWhole(order, remaining, policy);
            if (whole != null) {
                sendWholeOrBatch(whole, policy);
                return;
            }
            if (order.direction() == TransferOrder.Direction.DEPOSIT) {
                if (policy.isLocked(order.inventorySlot())) {
                    if (releaseForProgress()) advance(Reason.INVENTORY_SLOT_LOCKED);
                    return;
                }
                ItemStack source = binding.items[binding.playerSlots[order.inventorySlot()]];
                if (!TransferInventory.sameItem(source, item)) {
                    advance(source.isEmpty() && confirmed > 0 ? Reason.NO_STOCK : Reason.SOURCE_CHANGED);
                    return;
                }
                move = TransferInventory.deposit(binding, player, order.inventorySlot(), item, remaining, policy);
                if (move == null) {
                    tryNext(Reason.CONTAINER_FULL);
                    return;
                }
            } else {
                if (!TransferInventory.playerHasSpace(player, item, stagingSlot(orderIndex), policy)) {
                    advance(Reason.INVENTORY_FULL);
                    return;
                }
                if (!TransferInventory.hasStock(binding, item)) {
                    tryNext(Reason.NO_STOCK);
                    return;
                }
                move = order.preferredHandSlot() >= 0
                        ? TransferInventory.withdrawToHand(binding, player, item, remaining, order.preferredHandSlot(), policy)
                        : TransferInventory.withdraw(binding, player, item, remaining, stagingSlot(orderIndex), policy);
                if (move == null) {
                    tryNext(Reason.INVENTORY_FULL);
                    return;
                }
            }
            nextStep = 0;
            if (tryExactBatch(policy)) return;
        }
        sendNext(order);
    }

    private void sendNext(TransferOrder order) {
        if (!mayDispatch()) return;
        int playerSlot = order.direction() == TransferOrder.Direction.DEPOSIT ? move.source() : move.target();
        if (InventoryProfilesSlots.policy().isLocked(binding.menu.getSlot(playerSlot).getContainerSlot())) {
            abort(Reason.INVENTORY_SLOT_LOCKED);
            return;
        }
        ItemStack item = order.item();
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
        if (order.preferredHandSlot() >= 0) {
            var liveSlot = binding.menu.getSlot(slot);
            int after = source ? step.after().source() : step.after().target();
            int was = source ? before.source() : before.target();
            if (!liveSlot.isActive() || (after < was ? !liveSlot.mayPickup(player) : after > TransferInventory.limit(liveSlot, item))) {
                abort(Reason.INTERFERENCE);
                return;
            }
        }
        int state = binding.state;
        var evidence = new ClickConfirmation<>(slot, state,
                TransferInventory.stack(item, source ? step.after().source() : step.after().target()),
                TransferInventory.stack(item, step.after().carried()), StackEquivalence::matches);
        dispatch(slot, step.button(), ContainerInput.PICKUP, new Sent(step.credit(), slot, evidence));
    }

    private WholeStackMove.Plan preferredWhole(TransferOrder order, long remaining, InventoryProfilesSlots.Policy policy) {
        if (!ordinaryQueue || order.preferredHandSlot() >= 0) return null;
        var whole = WholeStackMove.plan(binding, player, order, remaining, policy);
        if (whole == null || order.direction() != TransferOrder.Direction.WITHDRAW
                || whole.amount() == remaining || remaining > order.item().getMaxStackSize()) return whole;
        // An exact two-click withdrawal beats (or ties) pulling one whole stack and a remainder.
        var exact = TransferInventory.withdraw(binding, player, order.item(), remaining, -1, policy);
        return exact != null && exact.plan().amount() == remaining && exact.plan().steps().size() <= 2 ? null : whole;
    }

    private void sendWholeOrBatch(WholeStackMove.Plan plan, InventoryProfilesSlots.Policy policy) {
        if (batchLimit > 1 && pending == null && ownsLiveTarget() && binding.matchesLive()) {
            var steps = WholeStackMove.batch(binding, player.getInventory(), orders, orderIndex,
                    order().amount() - confirmed, policy, batchLimit, index -> {
                        var order = orders.get(index);
                        return order.direction() == TransferOrder.Direction.WITHDRAW || canDepositHere(order, policy);
                    }, plan);
            if (steps.size() > 1) {
                sendBatch(steps.stream().map(step -> {
                    var move = step.plan();
                    var evidence = ClickConfirmation.slotsOnly(step.state(), move.changes(), ItemStack.EMPTY, StackEquivalence::matches);
                    return new PlannedClick(step.orderIndex(), step.state(), move.source(), 0, ContainerInput.QUICK_MOVE,
                            ItemStack.EMPTY, new Sent(move.amount(), -1, evidence));
                }).toList());
                return;
            }
        }
        sendWhole(plan);
    }

    /** Simulate only complete cursor-empty moves on detached slots, keeping the order's pinned source/target. */
    private boolean tryExactBatch(InventoryProfilesSlots.Policy policy) {
        if (batchLimit < 2 || pending != null || !ownsLiveTarget() || !binding.matchesLive()
                || !WholeStackMove.vanillaSnapshot(binding, player.getInventory())) return false;
        var simulated = binding.items.clone();
        var clicks = new ArrayList<PlannedClick>();
        int revision = binding.state, index = orderIndex;
        long left = order().amount() - confirmed;
        var part = move;
        var direction = order().direction();
        int hand = player.getInventory().getSelectedSlot();
        while (part != null && clicks.size() + part.plan().steps().size() <= batchLimit) {
            var order = orders.get(index);
            var item = order.item();
            if (!VanillaItemClicks.pickup(item)) break;
            int playerSlot = direction == TransferOrder.Direction.DEPOSIT ? part.source() : part.target();
            if (binding.menu.getSlot(playerSlot).getContainerSlot() == hand) break;
            for (var step : part.plan().steps()) {
                boolean source = step.side() == PickupPlanner.Side.SOURCE;
                int slot = source ? part.source() : part.target();
                var after = TransferInventory.stack(item, source ? step.after().source() : step.after().target());
                var evidence = new ClickConfirmation<>(slot, revision, after,
                        TransferInventory.stack(item, step.after().carried()), StackEquivalence::matches);
                clicks.add(new PlannedClick(index, revision, slot, step.button(), ContainerInput.PICKUP,
                        TransferInventory.stack(item, step.before().carried()), new Sent(step.credit(), slot, evidence)));
                simulated[slot] = after;
                revision = (revision + 1) & ClickConfirmation.STATE_MASK;
            }
            left -= part.plan().amount();
            if (clicks.size() + 2 > batchLimit) break;
            if (left == 0) {
                if (++index >= orders.size() || orders.get(index).direction() != direction) break;
                left = orders.get(index).amount();
            }
            var next = orders.get(index);
            part = direction == TransferOrder.Direction.WITHDRAW
                    ? TransferInventory.withdraw(binding, simulated, player, next.item(), left, stagingSlot(index), policy)
                    : canDepositHere(next, policy)
                        ? TransferInventory.deposit(binding, simulated, player, next.inventorySlot(), next.item(), left, policy) : null;
        }
        if (clicks.size() < 2) return false;
        move = null; // Already-sent actions advance through their evidence queue, not nextStep.
        sendBatch(clicks);
        return true;
    }

    /** Vanilla TCP order, but not a transaction: each already-sent click can still execute. */
    private void sendBatch(List<PlannedClick> steps) {
        if (!mayDispatch()) return;
        if (!connection.isAcceptingMessages()) {
            abort(Reason.DISCONNECTED);
            return;
        }
        if (pending != null || !sentTail.isEmpty() || !binding.cursor.isEmpty() || !binding.matchesLive()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        try {
            phase = Phase.AWAITING_CONFIRMATION;
            deadline = clock + CLICK_TICKS;
            burstInFlight = true;
            binding.inputSent = true;
            sendingMenuInput = true;
            for (var step : steps) {
                var carried = HashedStack.create(step.beforeCursor(), connection.decoratedHashOpsGenenerator());
                var packet = new ServerboundContainerClickPacket(binding.menu.containerId, step.revision(), (short) step.slot(),
                        (byte) step.button(), step.input(), Int2ObjectMaps.emptyMap(), carried);
                // Register before send: a failed send can't prove the packet didn't go out.
                if (pending == null) pending = step.sent();
                else sentTail.addLast(new BatchPending(step.orderIndex(), step.sent()));
                connection.send(packet);
            }
        } catch (RuntimeException ex) {
            abort(Reason.NETWORK_ERROR);
        } finally {
            sendingMenuInput = false;
        }
    }

    private void sendWhole(WholeStackMove.Plan plan) {
        if (!mayDispatch()) return;
        if (pending != null || !binding.cursor.isEmpty() || !binding.matchesLive()) {
            abort(Reason.INTERFERENCE);
            return;
        }
        var evidence = ClickConfirmation.slotsOnly(binding.state, plan.changes(), ItemStack.EMPTY, StackEquivalence::matches);
        dispatch(plan.source(), 0, ContainerInput.QUICK_MOVE, new Sent(plan.amount(), -1, evidence));
    }

    private void dispatch(int slot, int button, ContainerInput input, Sent sent) {
        try {
            var previousCarried = HashedStack.create(binding.cursor, connection.decoratedHashOpsGenenerator());
            var packet = new ServerboundContainerClickPacket(binding.menu.containerId, binding.state, (short) slot,
                    (byte) button, input, Int2ObjectMaps.emptyMap(), previousCarried);
            pending = sent;
            binding.inputSent = true;
            phase = Phase.AWAITING_CONFIRMATION;
            deadline = clock + CLICK_TICKS;
            // No local click simulation and no claim about a changed slot or predicted cursor.
            sendingMenuInput = true;
            try { connection.send(packet); } finally { sendingMenuInput = false; }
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
        confirmed += done.credit();
        if (heldSnapshot != null && done.pickupSlot() >= binding.storageSlots) {
            int index = binding.menu.getSlot(done.pickupSlot()).getContainerSlot();
            heldSnapshot[index] = binding.items[done.pickupSlot()].copy();
        }
        if (burstInFlight && !settleBatch()) return;
        if (outcome == ClickConfirmation.Outcome.CONFIRMED_AND_STOP) {
            abort(reason);
            return;
        }
        if (move != null && ++nextStep == move.plan().steps().size()) move = null;
        phase = Phase.TRANSFERRING;
        if (done.whole() && (confirmed < order().amount() || orderIndex + 1 < orders.size())) {
            // 26.2 drains the inbound packet queue before scheduled client tasks. `execute` can
            // run inline; `schedule` lets an unexpected later packet in this drain stop the queue.
            TransferMenu acknowledged = binding;
            int state = acknowledged.state, index = orderIndex;
            long amount = confirmed;
            client.schedule(() -> continueWhole(acknowledged, state, index, amount));
        }
    }

    /** Credits only complete acknowledged actions, including on cancellation of an already-sent batch. */
    private boolean settleBatch() {
        var next = sentTail.peekFirst();
        boolean stopping = phase == Phase.CANCELLING;
        var stopReason = reason;
        if (next != null) {
            if (next.orderIndex() != orderIndex) {
                if (next.orderIndex() != orderIndex + 1 || confirmed != order().amount()) {
                    abort(Reason.INTERFERENCE);
                    return false;
                }
                recordProgress(Reason.COMPLETED, true, true);
            }
            pending = sentTail.removeFirst().sent();
            phase = stopping ? Phase.CANCELLING : Phase.AWAITING_CONFIRMATION;
            return false;
        }
        burstInFlight = false;
        if (stopping) {
            abort(stopReason);
            return false;
        }
        return true;
    }

    private void continueWhole(TransferMenu acknowledged, int state, int index, long amount) {
        if (!ordinaryQueue || phase != Phase.TRANSFERRING || pending != null || move != null || sendingMenuInput
                || binding != acknowledged || binding.state != state || orderIndex != index || confirmed != amount) return;
        if (!connection.isAcceptingMessages()) {
            abort(Reason.DISCONNECTED);
            return;
        }
        if (validateContext() == null || !mayDispatch()) return;
        if (!binding.cursor.isEmpty() || !binding.matchesLive() || reachable(target) == null) {
            abort(Reason.INTERFERENCE);
            return;
        }

        long remaining = order().amount() - confirmed;
        boolean next = remaining == 0;
        if (next && index + 1 >= orders.size()) return;
        var candidate = next ? orders.get(index + 1) : order();
        var policy = InventoryProfilesSlots.policy();
        if (candidate.direction() == TransferOrder.Direction.DEPOSIT && !canDepositHere(candidate, policy)) return;
        var plan = preferredWhole(candidate, next ? candidate.amount() : remaining, policy);
        if (plan == null) return; // The existing tick path owns precise moves, menu changes and completion.
        if (next) recordProgress(Reason.COMPLETED, true, true);
        sendWholeOrBatch(plan, policy);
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
        recordProgress(outcome, more, retain);
    }

    /** Records an order after the caller has proved it may keep or release its menu. */
    private void recordProgress(Reason outcome, boolean more, boolean retain) {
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
        if (next.preferredHandSlot() >= 0) return false;
        if (binding == null || pending != null || move != null || !binding.cursor.isEmpty()
                || !ownsLiveTarget() || !binding.matchesLive() || reachable(target) == null) return false;
        ItemStack item = next.item();
        var policy = InventoryProfilesSlots.policy();
        if (next.direction() == TransferOrder.Direction.DEPOSIT && !canDepositHere(next, policy)) return false;
        if (preferredWhole(next, next.amount(), policy) != null) return true;
        return next.direction() == TransferOrder.Direction.WITHDRAW
                ? TransferInventory.withdraw(binding, player, item, next.amount(), stagingSlot(orderIndex + 1), policy) != null
                : TransferInventory.deposit(binding, player, next.inventorySlot(), item, next.amount(), policy) != null;
    }

    private boolean canDepositHere(TransferOrder order, InventoryProfilesSlots.Policy policy) {
        StoredContainer entry = bucket.entry(target);
        return entry != null && !policy.isLocked(order.inventorySlot()) && entry.rule().accepts(order.item(), access.categoryMembership());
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
            sendingMenuInput = true;
            try { player.closeContainer(); } finally { sendingMenuInput = false; }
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
        } else if (findItem.isEmpty()) {
            int lastSentOrder = sentTail.isEmpty() ? orderIndex : sentTail.getLast().orderIndex();
            results.add(new OrderResult(order(), confirmed, failure));
            for (int i = orderIndex + 1; i < orders.size(); i++) {
                // A later sent click may already have executed; do not report it as not attempted.
                results.add(new OrderResult(orders.get(i), 0, i <= lastSentOrder ? failure : Reason.NOT_ATTEMPTED));
            }
        }
        finish(failure);
    }

    private void finish(Reason outcome) {
        stopWalking();
        // A dispatched click may still be processed after a stop. Never close or try to fix the GUI.
        manualRecovery = pending != null || !sentTail.isEmpty() || binding != null && (!binding.cursor.isEmpty()
                || !binding.menu.getCarried().isEmpty());
        target = null;
        binding = null;
        move = null;
        pending = null;
        sentTail.clear();
        burstInFlight = false;
        player = null;
        level = null;
        connection = null;
        findItem = ItemStack.EMPTY;
        heldSnapshot = null;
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
        return distance(key, player.getEyePosition());
    }

    private static double distance(ContainerKey key, Vec3 eye) {
        double first = eye.distanceToSqr(Vec3.atCenterOf(key.first()));
        return key.second() == null ? first : Math.min(first, eye.distanceToSqr(Vec3.atCenterOf(key.second())));
    }

    private static int compareScanKeys(ContainerKey a, ContainerKey b) {
        int coordinates = compare(a, b);
        return coordinates == 0 ? a.blockId().toString().compareTo(b.blockId().toString()) : coordinates;
    }

    private static int compare(ContainerKey a, ContainerKey b) {
        int x = Integer.compare(a.first().getX(), b.first().getX());
        if (x != 0) return x;
        int y = Integer.compare(a.first().getY(), b.first().getY());
        return y != 0 ? y : Integer.compare(a.first().getZ(), b.first().getZ());
    }
}

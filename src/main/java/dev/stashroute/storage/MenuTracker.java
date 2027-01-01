package dev.stashroute.storage;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Client-thread correlator. The vanilla OpenScreen packet itself has no block position. */
public final class MenuTracker {
    public static final int AUTOMATIC_OPEN_TICKS = PendingMenuOpen.AUTOMATIC_OPEN_TICKS;
    private static final double MAX_PLAYER_TO_HIT_DISTANCE_SQUARED = 36;
    private static final int SAVE_INTERVAL_TICKS = 20;

    private WarehouseStore.Bucket bucket;
    private final PendingMenuOpen<Attempt> attempts = new PendingMenuOpen<>();
    private Binding active;

    public void bindBucket(WarehouseStore.Bucket bucket) {
        if (this.bucket != bucket) {
            closeMenu();
            this.bucket = bucket;
        }
    }

    /** An actual sequenced outbound block use which is eligible to open a known storage block. */
    public void onRightClick(ClientLevel level, BlockHitResult hit, int sequence, long tick, boolean manual) {
        Attempt possible = null;
        if (bucket != null && hit.getType() == HitResult.Type.BLOCK && !hit.isInside()) {
            ContainerKey key = ContainerResolver.resolve(level, hit.getBlockPos()).orElse(null);
            if (key != null) {
                possible = new Attempt(level, hit.getBlockPos().immutable(), hit.getLocation(), key, manual);
            }
        }
        attempts.observe(possible, sequence, tick, System.nanoTime(), !manual);
    }

    /** Actual outbound action that cannot bind a storage menu; use -1 for an unsequenced action. */
    public void onOtherInteraction(int sequence, long tick) {
        attempts.observe(null, sequence, tick, System.nanoTime());
    }

    public void onUseAcknowledged(int sequence) {
        attempts.acknowledge(sequence);
    }

    public void onBlockAction(int sequence) { attempts.observeBlockAction(sequence); }
    public void onStatsRequested() { attempts.statsRequested(); }
    public void onStatsReceived() { attempts.statsReceived(); }
    public boolean needsStatsRequest(long tick) { return bucket != null && attempts.needsStatsRequest(tick); }

    public boolean canOpenAutomatically() {
        return bucket != null && attempts.mayBeginUse();
    }

    /** Discard the candidate without forgetting an unresolved send. */
    public void forgetPendingOpen() {
        attempts.cancelCandidate();
    }

    public void onOpenScreen(ClientLevel level, AbstractContainerMenu menu, Vec3 playerPosition, long tick, boolean awaitingOpen) {
        Attempt attempt = attempts.consume(tick, System.nanoTime());
        active = null; // Every OpenScreen replaces the live binding, including incompatible menus.
        if (bucket == null || attempt == null || (!attempt.manual() && !awaitingOpen)
                || attempt.level() != level || menu == null || menu.containerId <= 0
                || attempt.hit().distanceToSqr(playerPosition) > MAX_PLAYER_TO_HIT_DISTANCE_SQUARED
                || ContainerResolver.resolve(level, attempt.clicked()).filter(attempt.key()::equals).isEmpty()) {
            return;
        }
        ContainerKey key = attempt.key();
        boolean provisional = !recognizedShape(menu, key);
        if (provisional) {
            // A uniquely attributed six-row open is only a candidate; its full packet must confirm the shape.
            if (!attempt.manual() || !ContainerResolver.isBarrel(key) || key.second() != null
                    || CarpetLargeBarrel.enabled(level)) return;
            key = ContainerResolver.resolve(level, attempt.clicked(), bucket::hasStoredPair).orElse(null);
            if (key == null || key.second() == null || !recognizedShape(menu, key)) return;
        }
        active = new Binding(level, attempt.clicked(), key, menu,
                new ServerMenuSnapshot(menu, menu.containerId, ContainerResolver.slots(key)), provisional);
    }

    public void onInitialContents(AbstractContainerMenu menu, int containerId, List<ItemStack> contents,
                                  java.util.function.BooleanSupplier recoverLargeBarrels) {
        Binding binding = active;
        if (binding == null || binding.menu() != menu || menu.containerId != containerId || !topologyMatches(binding)) return;
        if (!binding.snapshot().install(menu, containerId, contents)) {
            closeMenu();
            return;
        }
        if (binding.provisional()) {
            if (!recoverLargeBarrels.getAsBoolean()) {
                closeMenu();
                return;
            }
            // The rule transition cleared the old bindings. Carry only the menu just verified above.
            active = new Binding(binding.level(), binding.clicked(), binding.key(), menu, binding.snapshot(), false);
        }
        commit(active);
    }

    /** Called before allowing vanilla to predict a click, including before the first classification. */
    public void onPredictedClick(AbstractContainerMenu menu, int containerId) {
        if (active != null) {
            active.snapshot().invalidatePrediction(menu, containerId);
        }
    }

    public void onSlotUpdate(AbstractContainerMenu menu, int containerId, int slot, ItemStack stack) {
        Binding binding = bindingFor(menu);
        if (binding != null && binding.snapshot().applySlot(menu, containerId, slot, stack)) {
            commit(binding);
        }
    }

    public Optional<ContainerKey> menuKey(AbstractContainerMenu menu) {
        Binding binding = bindingFor(menu);
        return binding == null ? Optional.empty() : Optional.of(binding.key());
    }

    public Optional<Rule> rule(AbstractContainerMenu menu) {
        return menuKey(menu).map(key -> bucket.ruleFor(key));
    }

    public boolean classified(AbstractContainerMenu menu) {
        return rule(menu).isPresent();
    }

    /** A server-only copy without player slots, unavailable after prediction until a full refresh. */
    public Optional<List<ItemStack>> authoritativeSlots(AbstractContainerMenu menu) {
        Binding binding = bindingFor(menu);
        return binding == null ? Optional.empty() : Optional.ofNullable(binding.snapshot().slots());
    }

    /** Apply an already observed snapshot after an external UI changes this menu's classification. */
    public void saveCurrentSnapshot(AbstractContainerMenu menu) {
        Binding binding = bindingFor(menu);
        if (binding != null) {
            commit(binding);
        }
    }

    public boolean classify(AbstractContainerMenu menu, Rule rule) {
        Objects.requireNonNull(rule, "rule");
        Binding binding = bindingFor(menu);
        if (binding == null) {
            return false;
        }
        bucket.classify(binding.key(), rule);
        commit(binding); // Includes a full scan received before this menu was classified.
        return true;
    }

    public boolean unclassify(AbstractContainerMenu menu) {
        Binding binding = bindingFor(menu);
        if (binding == null || !bucket.contains(binding.key())) {
            return false;
        }
        bucket.unclassify(binding.key());
        return true;
    }

    /** Only call on a server block update, not prediction or chunk unload. Prefer the raw state overload. */
    public void onBlockUpdate(ClientLevel level, BlockPos changed) {
        if (level.getChunkSource().hasChunk(changed.getX() >> 4, changed.getZ() >> 4)) {
            onBlockUpdate(level, changed, level.getBlockState(changed));
        }
    }

    public void onBlockUpdate(ClientLevel level, BlockPos changed, BlockState serverState) {
        if (bucket == null || !level.getChunkSource().hasChunk(changed.getX() >> 4, changed.getZ() >> 4)) {
            return;
        }
        checkBindings(level, changed, serverState);
        // A barrel can pair vertically, too.
        invalidate(level, changed, serverState, changed);
        for (var offset : net.minecraft.core.Direction.values()) {
            invalidate(level, changed, serverState, changed.relative(offset));
        }
    }

    public void onLargeBarrelRule(ClientLevel level, CarpetLargeBarrel.State rule) {
        if (active != null && ContainerResolver.isBarrel(active.key())) active = null;
        Attempt pending = attempts.candidate();
        if (pending != null && ContainerResolver.isBarrel(pending.key())) attempts.cancelCandidate();
        if (bucket != null) {
            CarpetLargeBarrel.bind(level, rule, bucket::hasStoredPair);
            bucket.observeLargeBarrelRule(rule,
                    key -> ContainerResolver.resolve(level, key.first()).filter(pair -> pair.second() != null).isPresent());
        }
    }

    /** Only after insertion of a fresh server chunk packet; a dropped chunk is not evidence. */
    public void onChunkData(ClientLevel level, int chunkX, int chunkZ) {
        if (bucket == null || !level.getChunkSource().hasChunk(chunkX, chunkZ)) {
            return;
        }
        for (ContainerKey key : bucket.keysNearChunk(chunkX, chunkZ)) {
            boolean changed = ContainerResolver.changedInChunk(level, key, chunkX, chunkZ);
            if (changed) {
                bucket.unclassify(key);
            }
        }
        if (active != null && active.level() == level
                && ContainerResolver.changedInChunk(level, active.key(), chunkX, chunkZ)) {
            active = null;
        }
        Attempt pending = attempts.candidate();
        if (pending != null && pending.level() == level
                && ContainerResolver.changedInChunk(level, pending.key(), chunkX, chunkZ)) {
            attempts.cancelCandidate();
        }
    }

    public void tick(ClientLevel level, long tick) {
        attempts.expire(tick, System.nanoTime());
        Attempt pending = attempts.candidate();
        if (pending != null && pending.level() != level) {
            attempts.cancelCandidate();
        }
        if (active != null && (active.level() != level || !topologyMatches(active))) {
            // Losing visibility breaks the live binding, but never deletes the cached entry.
            active = null;
        }
        if (bucket != null && tick % SAVE_INTERVAL_TICKS == 0) {
            bucket.requestFlush();
        }
    }

    public void closeMenu() {
        attempts.cancelCandidate();
        active = null;
    }

    /** Retire the old level without forgetting outbound actions on the same connection. */
    public void changeSequenceDomain() {
        closeMenu();
        attempts.changeSequenceDomain();
        bucket = null;
    }

    /** Only call on connection replacement or disconnect. */
    public void reset() {
        closeMenu();
        attempts.clear();
        bucket = null;
    }

    private static boolean recognizedShape(AbstractContainerMenu menu, ContainerKey key) {
        int slots = ContainerResolver.slots(key);
        if (menu.slots.size() != slots + 36) {
            return false;
        }
        if (ContainerResolver.isShulker(key)) {
            return slots == 27 && menu instanceof ShulkerBoxMenu && menu.getType() == MenuType.SHULKER_BOX;
        }
        return menu instanceof ChestMenu && menu.getType() == (slots == 54 ? MenuType.GENERIC_9x6 : MenuType.GENERIC_9x3);
    }

    private boolean topologyMatches(Binding binding) {
        var resolved = binding.provisional()
                ? ContainerResolver.resolve(binding.level(), binding.clicked(), bucket::hasStoredPair)
                : ContainerResolver.resolve(binding.level(), binding.clicked());
        return resolved.filter(binding.key()::equals).isPresent();
    }

    private Binding bindingFor(AbstractContainerMenu menu) {
        return active == null || active.provisional() || active.menu() != menu || !topologyMatches(active) ? null : active;
    }

    private void commit(Binding binding) {
        if (bucket.contains(binding.key())) {
            List<ItemStack> slots = binding.snapshot().slots();
            if (slots != null) {
                bucket.saveSnapshot(binding.key(), slots, binding.snapshot().observedAtMillis());
            }
        }
    }

    private void checkBindings(ClientLevel level, BlockPos changed, BlockState state) {
        if (active != null && active.level() == level && ContainerResolver.changedIdentity(level, active.key(), changed, state)) {
            active = null;
        }
        Attempt pending = attempts.candidate();
        if (pending != null && pending.level() == level && ContainerResolver.changedIdentity(level, pending.key(), changed, state)) {
            attempts.cancelCandidate();
        }
    }

    private void invalidate(ClientLevel level, BlockPos changed, BlockState state, BlockPos position) {
        for (ContainerKey key : bucket.keysAt(position)) {
            if (ContainerResolver.changedIdentity(level, key, changed, state)) {
                bucket.unclassify(key);
            }
        }
    }

    private record Attempt(ClientLevel level, BlockPos clicked, Vec3 hit, ContainerKey key, boolean manual) {}
    private record Binding(ClientLevel level, BlockPos clicked, ContainerKey key, AbstractContainerMenu menu,
                           ServerMenuSnapshot snapshot, boolean provisional) {}
}

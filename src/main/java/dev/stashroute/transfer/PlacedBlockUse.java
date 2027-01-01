package dev.stashroute.transfer;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.compat.GameDataAccess;
import dev.stashroute.navigation.BaritoneWalker;
import dev.stashroute.storage.ShulkerStacks;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * One survival-mode placement, verified menu and recovery. The existing menu controllers still
 * own every storage/crafting click. Only a server-confirmed placement may ever be mined.
 */
public final class PlacedBlockUse {
    private static final System.Logger LOG = System.getLogger("StashRoute/PlacedBlock");
    private static final int WAIT = 100;
    private enum Phase { EQUIP, PLACE, CONFIRM, OPEN, MENU, EQUIP_TOOL, BREAK, MINING, COLLECT, RESTORE, REJECTED }
    private final Minecraft client;
    private final BaritoneWalker walker;
    private LocalPlayer player;
    private ClientLevel level;
    private PlacementSite site;
    private Block block;
    private BlockState confirmed;
    private BlockEntity placedEntity;
    private PlacementInventory inventory;
    private ItemStack original;
    private ItemStack[] contents;
    private Phase phase;
    private Reason closing;
    private boolean sending, changed, removed, walking, acknowledged, placementSent, opened;
    private int sequence, ticks, steps;
    private boolean consumed, restored, settled, ownDig;
    private BlockPos destination;

    public PlacedBlockUse(Minecraft client, BaritoneWalker walker) {
        this.client = client;
        this.walker = walker;
    }

    boolean active() { return phase != null; }
    public boolean sending() { return sending; }
    public boolean mining() { return phase == Phase.MINING; }
    public boolean handlingInventory() { return active() && phase != Phase.MENU; }
    boolean opened() { return opened; }
    boolean settled() { return settled; }
    int toolSlot() { return inventory.tool; }

    static boolean placeable(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
        var plain = stack.getItem().getDefaultInstance();
        if (ShulkerStacks.isVanillaBox(stack)) {
            // The vanilla box loot table carries its name and contents. Do not risk opaque
            // payloads, loot tables, locks, custom block states, or other non-round-tripping data.
            if (stack.has(DataComponents.CUSTOM_NAME)) plain.set(DataComponents.CUSTOM_NAME, stack.get(DataComponents.CUSTOM_NAME));
            return PortableShulker.sameBoxShell(plain, stack) && PortableShulker.contentsMatch(stack, null);
        }
        return (stack.is(Items.CRAFTING_TABLE) || stack.is(Items.STONECUTTER))
                && ItemStack.isSameItemSameComponents(plain, stack);
    }

    Reason start(int source, ItemStack stack, List<Integer> workSlots) {
        if (active() || client.player == null || client.level == null || client.gameMode == null
                || client.gameMode.isDestroying() || client.player.isUsingItem()) return Reason.INTERFERENCE;
        if (!placeable(stack)) return Reason.PLACE_UNSAFE_ITEM;
        var current = client.player;
        if (!current.mayBuild()) return Reason.PLACE_REFUSED;
        if (current.isShiftKeyDown()) return Reason.RELEASE_SNEAK;
        if (moving(current)) return Reason.INTERFERENCE;
        if (!current.getMainHandItem().isEmpty() || !current.getOffhandItem().isEmpty()) return Reason.SCAN_EMPTY_HANDS;
        var locks = InventoryProfilesSlots.locked();
        int tool = stack.is(Items.STONECUTTER) ? PlacementInventory.pickaxe(current, locks, workSlots) : -1;
        if (stack.is(Items.STONECUTTER) && tool < 0) return Reason.PICKAXE_REQUIRED;
        var view = new PlacementInventory(current, source, tool);
        if (!view.usable(locks) || !view.canRecover(locks)) return Reason.INVENTORY_SLOT_LOCKED;
        var target = PlacementSite.find(client.level, current);
        if (target == null) return Reason.PLACE_SPACE;
        player = current;
        level = client.level;
        site = target;
        inventory = view;
        original = stack.copy();
        block = ((BlockItem) stack.getItem()).getBlock();
        changed = removed = walking = acknowledged = placementSent = opened = false;
        closing = null;
        consumed = restored = settled = ownDig = false;
        sequence = steps = 0;
        destination = null;
        moveTo(Phase.EQUIP);
        return Reason.NONE;
    }

    private void moveTo(Phase next) {
        phase = next;
        ticks = next == Phase.MINING ? 400 : WAIT;
    }

    /** Called after closing only a verified, cursor-empty menu. */
    void recover(Reason reason, ItemStack[] boxContents) {
        closing = reason;
        contents = boxContents;
        inventory.capture();
        moveTo(Phase.EQUIP_TOOL);
    }

    private boolean ownsBlock() {
        return !changed && confirmed != null && level.isLoaded(site.pos()) && level.getBlockState(site.pos()) == confirmed
                && level.getBlockEntity(site.pos()) == placedEntity;
    }

    private static boolean moving(LocalPlayer player) {
        var input = player.input.keyPresses;
        return input.forward() || input.backward() || input.left() || input.right() || input.jump();
    }

    /** Null while waiting or while the caller owns the open menu. */
    Reason tick() {
        if (client.getConnection() != player.connection || client.gameMode == null) return Reason.DISCONNECTED;
        if (client.player != player || client.level != level) return Reason.DIMENSION_CHANGED;
        if (!player.isAlive() || player.isSpectator() || player.getAbilities().instabuild || !player.mayBuild()) return Reason.UNSUPPORTED_MODE;
        if (!client.isWindowActive()) return Reason.FOCUS_LOST;
        if (changed || player.isUsingItem() || player.isShiftKeyDown()
                || (!walking && !walker.awaitingStop() && moving(player))
                || client.options.keyAttack.isDown() || client.options.keyUse.isDown()) return Reason.INTERFERENCE;
        if (!inventory.usable(InventoryProfilesSlots.locked())) return Reason.INVENTORY_SLOT_LOCKED;
        if (phase == Phase.MENU) return ownsBlock() ? null : Reason.TARGET_CHANGED;
        if (ClientUi.screen(client) != null || player.containerMenu != player.inventoryMenu) return Reason.INTERFERENCE;
        if (--ticks <= 0) return switch (phase) {
            case COLLECT, MINING, RESTORE -> Reason.PLACE_RECOVERY;
            case CONFIRM -> Reason.PLACE_REFUSED;
            default -> Reason.TIMEOUT;
        };
        sending = true;
        try {
            return step();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Temporary work block interrupted", failure);
            return Reason.NETWORK_ERROR;
        } finally {
            sending = false;
        }
    }

    private Reason step() {
        switch (phase) {
            case EQUIP -> {
                if (!inventory.matches()) return Reason.SOURCE_CHANGED;
                inventory.swapBlock();
                moveTo(Phase.PLACE);
            }
            case PLACE -> {
                if (!inventory.matches()) return null;
                var support = site.support(level, player);
                if (support == null || !StackEquivalence.matches(original, player.getMainHandItem())) {
                    return reject(Reason.PLACE_SPACE);
                }
                moveTo(Phase.CONFIRM);
                place(support);
                if (!placementSent) return reject(Reason.PLACE_REFUSED);
            }
            case CONFIRM -> {
                // Local placement prediction is not evidence. Require the server's block update,
                // the matching vanilla interaction ACK and the exact consumed stack.
                if (!acknowledged) return null;
                if (!consumed) {
                    if (inventory.matches() && (restored || confirmed == null && level.getBlockState(site.pos()).isAir())) {
                        return reject(Reason.PLACE_REFUSED);
                    }
                    return null;
                }
                if (confirmed == null) return null;
                if (level.getBlockState(site.pos()) != confirmed) return Reason.TARGET_CHANGED;
                inventory.consumedOne();
                if (!inventory.matches()) return Reason.SOURCE_CHANGED;
                placedEntity = level.getBlockEntity(site.pos());
                if (block instanceof ShulkerBoxBlock && placedEntity == null) return Reason.TARGET_CHANGED;
                if (!inventory.handEmpty()) inventory.swapBlock();
                moveTo(Phase.OPEN);
            }
            case OPEN -> {
                if (!inventory.matches()) return null;
                if (!ownsBlock()) return Reason.TARGET_CHANGED;
                var hit = site.hit(level, player);
                if (hit == null || !player.getMainHandItem().isEmpty()) return Reason.OPEN_FAILED;
                moveTo(Phase.MENU);
                use(hit);
                if (!opened) return Reason.OPEN_FAILED;
            }
            case EQUIP_TOOL -> {
                if (!ownsBlock() || !inventory.matches() || !player.inventoryMenu.getCarried().isEmpty()) return Reason.INTERFERENCE;
                if (inventory.tool >= 0) inventory.swapTool();
                moveTo(Phase.BREAK);
            }
            case BREAK, MINING -> {
                if (!ownsBlock()) return Reason.TARGET_CHANGED;
                if (!inventory.matches()) return phase == Phase.BREAK ? null : Reason.INTERFERENCE;
                var hit = site.hit(level, player);
                if (hit == null || !site.safeToCollect(level, player) || !player.hasCorrectToolForDrops(confirmed)
                        || !player.onGround() || !level.mayInteract(player, site.pos())) return Reason.PLACE_RECOVERY;
                if (phase == Phase.BREAK) {
                    int pickup = player.getInventory().getSlotWithRemainingSpace(original);
                    if (pickup < 0) pickup = player.getInventory().getFreeSlot();
                    if (pickup < 0) return Reason.INVENTORY_FULL;
                    if (InventoryProfilesSlots.locked().contains(pickup)) return Reason.INVENTORY_SLOT_LOCKED;
                    if (!acknowledged) return null;
                    if (client.gameMode.isDestroying()) return Reason.INTERFERENCE;
                    moveTo(Phase.MINING);
                    if (!client.gameMode.startDestroyBlock(site.pos(), hit.getDirection())) return Reason.PLACE_RECOVERY;
                } else if (!client.gameMode.isDestroying() || !client.gameMode.continueDestroyBlock(site.pos(), hit.getDirection())) {
                    return Reason.PLACE_RECOVERY;
                }
                GameDataAccess.swingMainHand(player);
                if (!client.gameMode.isDestroying()) moveTo(Phase.COLLECT);
            }
            case COLLECT -> {
                if (!removed || !acknowledged || !level.getBlockState(site.pos()).isAir()) return null;
                int pickup = inventory.collect(original, contents);
                if (pickup == -2) return Reason.SOURCE_CHANGED;
                if (pickup < 0) {
                    approachDrop();
                    return null;
                }
                if (walking) { walker.stop(client); walking = false; }
                if (!inventory.usable(InventoryProfilesSlots.locked())) return Reason.INVENTORY_SLOT_LOCKED;
                if (inventory.tool >= 0) inventory.returnTool();
                moveTo(Phase.RESTORE);
            }
            case RESTORE -> {
                if (!inventory.matches() || walker.awaitingStop() || steps > 0 && !player.onGround()) return null;
                if (!inventory.restore()) return null;
                if (!player.getMainHandItem().isEmpty() || !player.inventoryMenu.getCarried().isEmpty()) return Reason.SOURCE_CHANGED;
                settled = true;
                return closing;
            }
            case REJECTED -> {
                if (inventory.matches()) {
                    settled = true;
                    return closing;
                }
            }
            case MENU -> throw new IllegalStateException("Menu controller owns this phase");
        }
        return null;
    }

    private void approachDrop() {
        if (ticks > WAIT - 14) return;
        if (walking) {
            if (!site.clear(level) || !walker.ownsPickup(client)
                    || player.onGround() && PlacementSite.feet(player).equals(destination)) {
                walker.stop(client);
                walking = false;
            }
            return;
        }
        if (steps >= 2 || walker.awaitingStop()) return;
        var drops = level.getEntitiesOfClass(ItemEntity.class, site.nearby(),
                entity -> PlacementInventory.matchesDrop(original, contents, entity.getItem()));
        if (drops.size() != 1) return;
        destination = site.pickupStep(level, player, drops.getFirst());
        if (destination != null && walker.approachPickup(client, destination)) {
            walking = true;
            steps++;
        }
    }

    private Reason reject(Reason reason) {
        if (!inventory.matches()) return reason;
        inventory.swapBlock();
        closing = reason;
        moveTo(Phase.REJECTED);
        return null;
    }

    /** Secondary use bypasses the support's menu only for this one placement. The client
     * and server both read the shift bit from player input. Leave key bindings untouched. */
    private void place(BlockHitResult support) {
        if (!site.sneak()) {
            use(support);
            return;
        }
        var input = player.input;
        var before = input.keyPresses;
        var sneak = new Input(before.forward(), before.backward(), before.left(), before.right(),
                before.jump(), true, before.sprint());
        var connection = player.connection;
        try {
            input.keyPresses = sneak;
            connection.send(new ServerboundPlayerInputPacket(sneak));
            use(support);
        } finally {
            input.keyPresses = before;
            if (client.getConnection() == connection) connection.send(new ServerboundPlayerInputPacket(before));
        }
    }

    private void use(BlockHitResult hit) {
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        GameDataAccess.swingMainHand(player);
    }

    // Vanilla predicts the consumed block locally. Only a packet for the selected slot
    // proves that the server also consumed it, even if a matching block appears meanwhile.
    public void inventorySlot(int index, ItemStack stack) {
        if (phase != Phase.CONFIRM || !placementSent || index != inventory.handSlot()) return;
        if (StackEquivalence.matches(TransferInventory.stack(original, original.getCount() - 1), stack)) consumed = true;
        else if (StackEquivalence.matches(original, stack) && !consumed) restored = true;
        else changed = true;
    }

    public void menuSlot(int id, int slot, ItemStack stack) {
        if (phase == Phase.CONFIRM && id == player.inventoryMenu.containerId && slot == QuickOpen.menuSlot(inventory.handSlot()))
            inventorySlot(inventory.handSlot(), stack);
    }

    public void menuContents(int id, List<ItemStack> items) {
        if (phase != Phase.CONFIRM || id != player.inventoryMenu.containerId) return;
        int slot = QuickOpen.menuSlot(inventory.handSlot());
        if (slot < items.size()) inventorySlot(inventory.handSlot(), items.get(slot));
    }

    public void sentUse(BlockPos pos, int id) {
        if (!sending || id <= 0) return;
        if (phase == Phase.CONFIRM && pos.equals(site.anchor())) placementSent = true;
        else if (phase == Phase.MENU && pos.equals(site.pos())) opened = true;
        else { changed = true; return; }
        sequence = id;
        acknowledged = false;
    }

    public void sentAction(ServerboundPlayerActionPacket action) {
        if (!active()) return;
        ownDig = false;
        if (!sending || !mining() || !site.pos().equals(action.getPos())) { changed = true; return; }
        ownDig = action.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        sequence = action.getSequence();
        acknowledged = false;
    }

    public void acknowledge(int id) {
        if (active() && sequence > 0 && sequence == id) acknowledged = true;
    }

    public void blockChanged(BlockPos pos, BlockState state) {
        if (!active() || !site.pos().equals(pos)) return;
        if (phase == Phase.CONFIRM && placementSent && confirmed == null) {
            if (state.is(block) && (!(block instanceof ShulkerBoxBlock)
                    || state.getValue(ShulkerBoxBlock.FACING) == site.face())) confirmed = state;
            else if (!state.isAir()) changed = true;
        } else if (phase == Phase.COLLECT && state.isAir()) removed = true;
        else if (state != confirmed) changed = true;
    }

    public void chunkReceived(int x, int z) {
        if (active() && site.pos().getX() >> 4 == x && site.pos().getZ() >> 4 == z) changed = true;
    }

    /** Stop only our own dig/walk. Lost authority never triggers another click or another dig. */
    void finish(Reason reason) {
        if (walking) walker.stop(client);
        if (mining() && ownDig && client.player == player && client.level == level && client.gameMode != null
                && client.gameMode.isDestroying()) {
            sending = true;
            try { client.gameMode.stopDestroyBlock(); } finally { sending = false; }
        }
        if (placementSent && !settled && client.player == player && client.level == level) {
            var pos = site.pos();
            player.sendSystemMessage(Component.translatable("stashroute.placement.check", pos.getX(), pos.getY(), pos.getZ()));
        }
        if (reason != Reason.COMPLETED) LOG.log(System.Logger.Level.DEBUG, "Temporary block stopped in " + phase + ": " + reason);
        phase = null;
        level = null;
        player = null;
        inventory = null;
        site = null;
        placedEntity = null;
        confirmed = null;
        original = null;
        contents = null;
        block = null;
    }
}

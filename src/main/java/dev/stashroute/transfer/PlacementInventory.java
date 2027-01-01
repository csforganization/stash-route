package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.List;
import java.util.Set;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/** Temporary hand swaps use the real inventory menu. Never predict a click into the local inventory. */
final class PlacementInventory {
    private final LocalPlayer player;
    private final ItemStack[] expected = new ItemStack[TransferMenu.PLAYER_SLOTS];
    private ItemStack cursor = ItemStack.EMPTY;
    private final int source, hand;
    final int tool;
    private List<PickupPlanner.Step> restore = List.of();
    private int next, pickedUp;
    private ItemStack recovered;

    PlacementInventory(LocalPlayer player, int source, int tool) {
        this.player = player;
        this.source = source;
        this.tool = tool;
        hand = player.getInventory().getSelectedSlot();
        capture();
    }

    void capture() {
        for (int i = 0; i < expected.length; i++) expected[i] = live(i).copy();
    }

    static int pickaxe(LocalPlayer player, Set<Integer> locked, List<Integer> work) {
        for (int i = 0; i < TransferMenu.PLAYER_SLOTS; i++) {
            var item = player.getInventory().getItem(i);
            if (!locked.contains(i) && !work.contains(i) && item.is(ItemTags.PICKAXES) && safeTool(item)
                    && item.isCorrectToolForDrops(Blocks.STONECUTTER.defaultBlockState())) return i;
        }
        return -1;
    }

    static boolean safeTool(ItemStack item) {
        var tool = item.get(DataComponents.TOOL);
        return item.getCount() == 1 && tool != null && tool.damagePerBlock() <= 1
                && (!item.isDamageableItem() || item.getMaxDamage() - item.getDamageValue() > 1);
    }

    int handSlot() { return hand; }

    /** Check the vanilla pickup order before placing, then use the live order again before mining.
     * Both hands start empty. During cutter recovery the pick moves from its slot into the hand. */
    boolean canRecover(Set<Integer> locks) {
        return locks.isEmpty() || !locks.contains(predictedPickup(expected, source, hand, tool));
    }

    static int predictedPickup(ItemStack[] slots, int source, int hand, int tool) {
        var block = slots[source];
        int free = -1;
        for (int i = 0; i < slots.length; i++) {
            if (i == hand && tool >= 0) continue;
            var stack = slots[i];
            if (i == tool || stack.isEmpty() || i == source && stack.getCount() == 1) {
                if (free < 0) free = i;
            } else if (i == source || stack.getCount() < stack.getMaxStackSize()
                    && ItemStack.isSameItemSameComponents(stack, block)) return i;
        }
        return free;
    }

    boolean usable(Set<Integer> locks) {
        return player.getInventory().getSelectedSlot() == hand && player.getOffhandItem().isEmpty()
                && !locks.contains(hand) && !locks.contains(source) && !locks.contains(tool)
                && (recovered == null || !locks.contains(pickedUp));
    }

    boolean matches() {
        if (!same(cursor, player.inventoryMenu.getCarried())) return false;
        for (int i = 0; i < expected.length; i++) if (!same(live(i), expected[i])) return false;
        return true;
    }

    boolean handEmpty() { return expected[hand].isEmpty(); }
    void consumedOne() { expected[hand] = TransferInventory.stack(expected[hand], expected[hand].getCount() - 1); }
    void swapBlock() { swap(source); }
    void swapTool() { swap(tool); }

    private void swap(int index) {
        send(index, hand, ContainerInput.SWAP);
        var old = expected[index];
        expected[index] = expected[hand];
        expected[hand] = old;
    }

    private void send(int index, int button, ContainerInput type) {
        var menu = player.inventoryMenu;
        int slot = QuickOpen.menuSlot(index);
        var physical = menu.getSlot(slot);
        if (player.containerMenu != menu || physical.container != player.getInventory()
                || physical.getContainerSlot() != index || !physical.isActive() || !physical.mayPickup(player)
                || !matches()) throw new IllegalStateException("Player inventory changed before temporary block click");
        player.connection.send(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(), (short) slot,
                (byte) button, type, Int2ObjectMaps.emptyMap(),
                HashedStack.create(cursor, player.connection.decoratedHashOpsGenenerator())));
    }

    static boolean toolReturned(ItemStack original, ItemStack current) {
        if (same(original, current)) return true; // Unbreaking can prevent wear.
        if (original.isEmpty() || current.isEmpty() || !original.isDamageableItem()
                || current.getDamageValue() != original.getDamageValue() + 1) return false;
        var worn = original.copy();
        worn.setDamageValue(current.getDamageValue());
        return same(worn, current);
    }

    /** The only admissible delta is exactly one matching drop plus normal wear on the selected pick. */
    static int dropSlot(ItemStack[] before, ItemStack[] after, int toolHand, ItemStack original, ItemStack[] contents) {
        int found = -1;
        for (int i = 0; i < before.length; i++) {
            if (same(before[i], after[i])) continue;
            if (i == toolHand && toolReturned(before[i], after[i])) continue;
            if (found != -1 || i == toolHand || after[i].getCount() != before[i].getCount() + 1
                    || !before[i].isEmpty() && !StackEquivalence.sameItem(before[i], after[i])
                    || !matchesDrop(original, contents, after[i])) return -2;
            found = i;
        }
        return found;
    }

    static boolean matchesDrop(ItemStack original, ItemStack[] contents, ItemStack drop) {
        return contents == null ? StackEquivalence.sameItem(original, drop)
                : PortableShulker.sameBoxShell(original, drop) && PortableShulker.contentsMatch(drop, contents);
    }

    int collect(ItemStack original, ItemStack[] contents) {
        var current = new ItemStack[expected.length];
        for (int i = 0; i < current.length; i++) current[i] = live(i);
        int slot = dropSlot(expected, current, tool < 0 ? -1 : hand, original, contents);
        if (slot >= 0) {
            recovered = current[slot].copyWithCount(1);
            pickedUp = slot;
            capture();
        }
        return slot;
    }

    void returnTool() {
        swapTool();
        if (pickedUp == tool) pickedUp = hand;
    }

    /** Vanilla may pick up into a hotbar hole or merge with an earlier stack. Move only the single drop. */
    boolean restore() {
        if (pickedUp == source) return true;
        if (restore.isEmpty()) {
            var from = expected[pickedUp];
            var to = expected[source];
            if (pickedUp == hand && from.getCount() == 1 && to.isEmpty()) {
                swapBlock();
                pickedUp = source;
                return false;
            }
            if (!to.isEmpty() && !StackEquivalence.sameItem(to, recovered)) throw new IllegalStateException("Occupied source slot");
            restore = PickupPlanner.plan(from.getCount(), from.getMaxStackSize(), to.getCount(),
                    recovered.getMaxStackSize(), 1).orElseThrow().steps();
        }
        if (next == restore.size()) return true;
        var step = restore.get(next++);
        var take = step.side() == PickupPlanner.Side.SOURCE;
        int slot = take ? pickedUp : source;
        send(slot, step.button(), ContainerInput.PICKUP);
        expected[slot] = TransferInventory.stack(recovered, take ? step.after().source() : step.after().target());
        cursor = TransferInventory.stack(recovered, step.after().carried());
        return false;
    }

    private ItemStack live(int slot) { return player.getInventory().getItem(slot); }
    private static boolean same(ItemStack a, ItemStack b) { return StackEquivalence.matches(a, b); }
}

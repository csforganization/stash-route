package dev.stashroute.transfer;

import dev.stashroute.panel.TransferOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.ShulkerBoxSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Read-only prediction of one complete 26.2 vanilla QUICK_MOVE in an already bound storage menu. */
final class WholeStackMove {
    /** Raw menu-slot indices and their exact post-click stacks, sorted in slot order. */
    record Plan(int source, int amount, Map<Integer, ItemStack> changes) {
        Plan { changes = detached(changes); }
        @Override public Map<Integer, ItemStack> changes() { return detached(changes); }

        private static Map<Integer, ItemStack> detached(Map<Integer, ItemStack> original) {
            var copy = new TreeMap<Integer, ItemStack>();
            original.forEach((index, stack) -> copy.put(index, stack.copy()));
            return Collections.unmodifiableSortedMap(copy);
        }
    }

    /** One action in an immutable ordered prefix; its state is the predicted pre-click revision. */
    record BatchStep(int orderIndex, int state, Plan plan) {}

    private WholeStackMove() {}

    static Plan plan(TransferMenu binding, LocalPlayer player, TransferOrder order, long remaining,
                     InventoryProfilesSlots.Policy policy) {
        if (player == null || player.containerMenu != binding.menu) return null;
        return predict(binding, player.getInventory(), order, remaining, policy);
    }

    static Plan predict(TransferMenu binding, Inventory inventory, TransferOrder order, long remaining,
                        InventoryProfilesSlots.Policy policy) {
        if (!vanillaSnapshot(binding, inventory)) return null;
        return predictSlots(binding, inventory, binding.items, order, remaining, policy);
    }

    /** Build a same-direction prefix on copies after the ordinary path has preferred its first whole move. */
    static List<BatchStep> batch(TransferMenu binding, Inventory inventory, List<TransferOrder> orders, int firstOrder,
                                 long remaining, InventoryProfilesSlots.Policy policy, int limit,
                                 IntPredicate allowedOrder, Plan firstPlan) {
        if (limit < 2 || firstPlan == null || !vanillaSnapshot(binding, inventory)) return List.of();
        var simulated = java.util.Arrays.stream(binding.items).map(ItemStack::copy).toArray(ItemStack[]::new);
        var steps = new ArrayList<BatchStep>();
        int state = binding.state;
        var direction = orders.get(firstOrder).direction();
        for (int index = firstOrder; index < orders.size() && steps.size() < limit; index++) {
            var order = orders.get(index);
            if (order.direction() != direction || !allowedOrder.test(index)) break;
            // Posting a hand change is fine in the old path for an explicitly selected deposit, but
            // don't do it speculatively in a burst or trigger IPN hand/refill behavior mid-batch.
            if (direction == TransferOrder.Direction.DEPOSIT && order.inventorySlot() == inventory.getSelectedSlot()) break;
            long left = index == firstOrder ? remaining : order.amount();
            while (left > 0 && steps.size() < limit) {
                var plan = steps.isEmpty() ? firstPlan : predictSlots(binding, inventory, simulated, order, left, policy);
                if (plan == null) return List.copyOf(steps);
                // Preserve the exact split planner's optimization for small residual requests (e.g.
                // take 32 from 64 + 10). On simulation, defer rather than guessing a competing PICKUP.
                if (!steps.isEmpty() && direction == TransferOrder.Direction.WITHDRAW
                        && plan.amount() < left && left <= order.item().getMaxStackSize()) return List.copyOf(steps);
                steps.add(new BatchStep(index, state, plan));
                var changes = plan.changes();
                changes.forEach((slot, stack) -> simulated[slot] = stack);
                state = (state + changes.size()) & ClickConfirmation.STATE_MASK;
                left -= plan.amount();
            }
        }
        return List.copyOf(steps);
    }

    private static Plan predictSlots(TransferMenu binding, Inventory inventory, ItemStack[] items, TransferOrder order,
                                     long remaining, InventoryProfilesSlots.Policy policy) {
        if (remaining <= 0 || remaining > order.amount()) return null;
        ItemStack wanted = order.item();
        if (order.direction() == TransferOrder.Direction.DEPOSIT) {
            int slot = order.inventorySlot();
            return policy.isLocked(slot) ? null : candidate(binding, inventory, items, binding.playerSlots[slot], wanted, remaining, policy);
        }
        Plan best = null;
        for (int slot = 0; slot < binding.storageSlots; slot++) {
            if (best != null && items[slot].getCount() <= best.amount()) continue;
            var next = candidate(binding, inventory, items, slot, wanted, remaining, policy);
            if (next != null) {
                if (next.amount() == remaining) return next;
                best = next;
            }
        }
        return best;
    }

    static boolean vanillaSnapshot(TransferMenu binding, Inventory inventory) {
        var menu = binding.menu;
        int storageSize = binding.storageSlots;
        boolean chest = menu.getClass() == ChestMenu.class;
        if (chest) {
            if (!((storageSize == 27 && menu.getType() == MenuType.GENERIC_9x3)
                    || (storageSize == 54 && menu.getType() == MenuType.GENERIC_9x6))
                    || ((ChestMenu) menu).getRowCount() * 9 != storageSize) return false;
        } else if (menu.getClass() != ShulkerBoxMenu.class || menu.getType() != MenuType.SHULKER_BOX || storageSize != 27) return false;

        if (inventory.getClass() != Inventory.class || binding.playerSlots.length != TransferMenu.PLAYER_SLOTS
                || binding.items.length != storageSize + TransferMenu.PLAYER_SLOTS
                || menu.slots.size() != binding.items.length || menu.getStateId() != binding.state
                || !binding.cursor.isEmpty() || !menu.getCarried().isEmpty()) return false;
        var storage = menu.getSlot(0).container;
        // The client constructors of both menus use a SimpleContainer. Reject altered slot geometry or limits.
        if (storage.getClass() != SimpleContainer.class || storage.getContainerSize() != storageSize
                || chest && ((ChestMenu) menu).getContainer() != storage) return false;
        var storageSlotType = chest ? Slot.class : ShulkerBoxSlot.class;
        for (int index = 0; index < binding.items.length; index++) {
            var slot = menu.getSlot(index);
            if (slot.index != index || !ItemStack.matches(binding.items[index], slot.getItem())) return false;
            if (index < storageSize) {
                if (slot.getClass() != storageSlotType || slot.container != storage || slot.getContainerSlot() != index) return false;
            } else {
                // addStandardInventorySlots appends main inventory (9–35), then hotbar (0–8).
                int physical = (index - storageSize + 9) % TransferMenu.PLAYER_SLOTS;
                if (slot.getClass() != Slot.class || slot.container != inventory || slot.getContainerSlot() != physical
                        || binding.playerSlots[physical] != index) return false;
            }
        }
        return true;
    }

    private static Plan candidate(TransferMenu binding, Inventory inventory, ItemStack[] items, int source,
                                  ItemStack wanted, long remaining, InventoryProfilesSlots.Policy policy) {
        int selected = inventory.getSelectedSlot();
        return candidate(binding.menu, inventory.player, binding.storageSlots, items, source, wanted, remaining,
                i -> i < binding.storageSlots || !blocked(binding.menu.getSlot(i), true, selected, policy));
    }

    /** Predict a complete shift-click with an explicit destination predicate. */
    static Plan candidate(AbstractContainerMenu menu, Player player, int storageSize, ItemStack[] items,
                          int source, ItemStack wanted, long remaining, IntPredicate allowedDestination) {
        var stack = items[source];
        var from = menu.getSlot(source);
        int count = stack.getCount();
        if (stack.isEmpty() || count > remaining || !ItemStack.isSameItemSameComponents(stack, wanted)
                || !from.isActive() || !from.mayPickup(player) || count > from.getMaxStackSize(stack)) return null;

        var changes = new HashMap<Integer, ItemStack>();
        int left = count;
        boolean withdraw = source < storageSize;
        // ChestMenu/ShulkerBoxMenu scan storage forward and player slots in reverse.
        int first = withdraw ? items.length - 1 : 0;
        int end = withdraw ? storageSize - 1 : storageSize;
        int step = withdraw ? -1 : 1;
        if (stack.isStackable()) {
            for (int i = first; i != end && left > 0; i += step) {
                ItemStack existing = items[i];
                if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(stack, existing)) continue;
                var to = menu.getSlot(i);
                int moved = Math.min(left, to.getMaxStackSize(existing) - existing.getCount());
                if (moved <= 0) continue;
                // Vanilla can merge without mayPlace. Decline if that would touch a slot we disallow.
                if (!to.isActive() || !to.mayPlace(stack) || !allowedDestination.test(i)) return null;
                changes.put(i, existing.copyWithCount(existing.getCount() + moved));
                left -= moved;
            }
        }
        if (left > 0) {
            for (int i = first; i != end; i += step) {
                var to = menu.getSlot(i);
                if (!items[i].isEmpty() || !to.mayPlace(stack)) continue;
                // Vanilla inserts into only the first acceptable empty slot per quickMoveStack call.
                // Reject any residue: the enclosing QUICK_MOVE loop could otherwise repeat on the source.
                if (!to.isActive() || !allowedDestination.test(i) || left > to.getMaxStackSize(stack)) return null;
                changes.put(i, stack.copyWithCount(left));
                left = 0;
                break;
            }
        }
        if (left != 0) return null;
        changes.put(source, ItemStack.EMPTY);
        return new Plan(source, count, changes);
    }

    private static boolean blocked(Slot slot, boolean withdraw, int selected, InventoryProfilesSlots.Policy policy) {
        // Never skip a locked/selected destination during simulation: the server has no IPN slot policy.
        return withdraw && (slot.getContainerSlot() == selected || policy.isLocked(slot.getContainerSlot()));
    }
}

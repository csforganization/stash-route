package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.TransferOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import net.minecraft.world.item.ItemStack;

/** Confirmed crafted units still in the pinned inventory, not a count of all items of that type. */
final class CraftedSurplus {
    private final Map<ItemIdentity, Long> held = new LinkedHashMap<>();

    void crafted(CraftPlan.Step step, int runs) {
        if (runs <= 0) return;
        // If crafted and uncrafted stacks share a component-exact identity, count inputs against
        // crafted units first. This lower bound can't reclassify unused warehouse stock as output.
        for (var input : step.inputs()) remove(ItemIdentity.of(input.item()), runs);
        if (step.station() == CraftStation.TABLE) for (var input : step.inputs()) {
            var remainder = input.remainder();
            if (!remainder.isEmpty()) held.merge(ItemIdentity.of(remainder), (long) runs * remainder.getCount(), Long::sum);
        }
        var output = step.output();
        held.merge(ItemIdentity.of(output), (long) output.getCount() * runs, Long::sum);
    }

    void remove(ItemIdentity item, long count) {
        held.computeIfPresent(item, (key, before) -> before <= count ? null : before - count);
    }

    boolean isEmpty() { return held.isEmpty(); }
    void clear() { held.clear(); }

    Map<ItemIdentity, Long> carried(Map<ItemIdentity, Long> inventory) {
        var result = new LinkedHashMap<ItemIdentity, Long>();
        held.forEach((item, amount) -> {
            long known = Math.min(amount, inventory.getOrDefault(item, 0L));
            if (known > 0) result.put(item, known);
        });
        return result;
    }

    List<TransferOrder> deposits(List<Integer> workSlots, IntFunction<ItemStack> at) {
        var available = new LinkedHashMap<>(held);
        var orders = new ArrayList<TransferOrder>();
        for (int slot : workSlots) {
            var stack = at.apply(slot);
            if (stack.isEmpty()) continue;
            var item = ItemIdentity.of(stack);
            long amount = Math.min(stack.getCount(), available.getOrDefault(item, 0L));
            if (amount <= 0) continue;
            available.put(item, available.get(item) - amount);
            orders.add(new TransferOrder(TransferOrder.Direction.DEPOSIT, slot, stack, amount));
        }
        return List.copyOf(orders);
    }
}

package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Capacity of the ordinary 27-slot portable shulker menu, without mutating its snapshot. */
final class PackCapacity {
    private PackCapacity() {}

    static void reserve(ItemStack item, List<ItemStack> slots, int amount) {
        for (int pass = 0; pass < 2 && amount > 0; pass++) {
            for (int i = 0; i < slots.size() && amount > 0; i++) {
                var slot = slots.get(i);
                if (pass == 0 ? !StackEquivalence.sameItem(item, slot) : !slot.isEmpty()) continue;
                int n = Math.min(amount, Math.max(0, item.getMaxStackSize() - slot.getCount()));
                if (n > 0) slots.set(i, item.copyWithCount(slot.getCount() + n));
                amount -= n;
            }
        }
    }

    static int room(ItemStack item, List<ItemStack> slots) {
        if (item.isEmpty() || !item.getItem().canFitInsideContainerItems()) return 0;
        int limit = item.getMaxStackSize();
        int room = 0;
        for (var slot : slots) {
            if (slot.isEmpty()) room += limit;
            else if (StackEquivalence.sameItem(item, slot)) room += Math.max(0, limit - slot.getCount());
        }
        return room;
    }
}

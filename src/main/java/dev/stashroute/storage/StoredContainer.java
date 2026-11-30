package dev.stashroute.storage;

import java.util.List;
import java.util.Objects;
import net.minecraft.world.item.ItemStack;

/** A classified entry. Null slots mean no full authoritative scan has been recorded. */
public record StoredContainer(Rule rule, List<ItemStack> slots, long scannedAtMillis) {
    public StoredContainer {
        Objects.requireNonNull(rule, "rule");
        if (slots == null) {
            scannedAtMillis = 0;
        } else {
            slots = copySlots(slots);
        }
    }

    @Override
    public List<ItemStack> slots() {
        return slots == null ? null : copySlots(slots);
    }

    public boolean scanned() {
        return slots != null;
    }

    StoredContainer withRule(Rule replacement) {
        return new StoredContainer(replacement, slots, scannedAtMillis);
    }

    static List<ItemStack> copySlots(List<ItemStack> slots) {
        return slots.stream().map(ItemStack::copy).toList();
    }
}

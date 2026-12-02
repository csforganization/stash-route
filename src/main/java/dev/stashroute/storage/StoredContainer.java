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

    /** Test cached membership without exporting or copying any stack. */
    public boolean hasStock(ItemStack item) {
        if (slots == null || item.isEmpty()) return false;
        for (var slot : slots) if (!slot.isEmpty() && StackEquivalence.sameItem(item, slot)) return true;
        return false;
    }

    /** A cache hint only; the actual menu still determines placement and capacity. */
    public boolean hasRoom(ItemStack item) {
        if (slots == null || item.isEmpty()) return false;
        int max = item.getMaxStackSize();
        for (var slot : slots) {
            if (slot.isEmpty() || slot.getCount() < max && StackEquivalence.sameItem(item, slot)) return true;
        }
        return false;
    }

    StoredContainer withRule(Rule replacement) {
        return new StoredContainer(replacement, slots, scannedAtMillis);
    }

    static List<ItemStack> copySlots(List<ItemStack> slots) {
        return slots.stream().map(ItemStack::copy).toList();
    }
}

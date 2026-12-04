package dev.stashroute.marker;

import dev.stashroute.storage.StoredContainer;

/** Occupancy of the last authoritative slot snapshot, not remaining item stacking capacity. */
public enum MarkerStatus {
    UNKNOWN(0xffd0d8e4),
    EMPTY(0xff68c8ff),
    STOCKED(0xff6deb9c),
    FULL(0xffff849c);

    private final int color;

    MarkerStatus(int color) {
        this.color = color;
    }

    public static MarkerStatus from(StoredContainer entry) {
        return fromSlots(entry == null ? null : entry.slots());
    }

    static MarkerStatus fromSlots(java.util.List<net.minecraft.world.item.ItemStack> slots) {
        if (slots == null) return UNKNOWN;
        int occupied = 0;
        for (var slot : slots) {
            if (!slot.isEmpty()) occupied++;
        }
        if (occupied == 0) return EMPTY;
        return occupied == slots.size() ? FULL : STOCKED;
    }

    public int color() {
        return color;
    }
}

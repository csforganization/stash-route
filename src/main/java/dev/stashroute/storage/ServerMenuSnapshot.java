package dev.stashroute.storage;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Only packet data enters this copy. Vanilla's optimistically mutated Slots are never read. */
final class ServerMenuSnapshot {
    private static final int PLAYER_SLOTS = 36;
    private final Object menu;
    private final int containerId;
    private final int storageSlots;
    private List<ItemStack> slots;
    private long observedAtMillis;

    ServerMenuSnapshot(Object menu, int containerId, int storageSlots) {
        this.menu = menu;
        this.containerId = containerId;
        this.storageSlots = storageSlots;
    }

    /** A predicted click may be accepted without any slot echo. Only a full packet can repair this gap. */
    void invalidatePrediction(Object source, int sourceId) {
        if (source == menu && sourceId == containerId) {
            slots = null;
            observedAtMillis = 0;
        }
    }

    boolean install(Object source, int sourceId, List<ItemStack> contents) {
        if (source != menu || sourceId != containerId || contents.size() != storageSlots + PLAYER_SLOTS) {
            return false;
        }
        slots = new ArrayList<>(StoredContainer.copySlots(contents.subList(0, storageSlots)));
        observedAtMillis = System.currentTimeMillis();
        return true;
    }

    boolean applySlot(Object source, int sourceId, int slot, ItemStack stack) {
        if (source != menu || sourceId != containerId || slots == null || slot < 0 || slot >= storageSlots) {
            return false;
        }
        slots.set(slot, stack.copy());
        observedAtMillis = System.currentTimeMillis();
        return true;
    }

    long observedAtMillis() {
        return observedAtMillis;
    }

    List<ItemStack> slots() {
        return slots == null ? null : StoredContainer.copySlots(slots);
    }
}

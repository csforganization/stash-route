package dev.stashroute.panel;

import dev.stashroute.panel.TransferOrder.Direction;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongBiFunction;

/** Ordered client-side selections; no Minecraft client or transfer side effects. */
final class SelectionQueue {
    private final Map<Target, Entry> entries = new LinkedHashMap<>();

    void put(Target target, ItemIdentity item, long amount) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(item, "item");
        if (amount <= 0 || (target.direction() == Direction.WITHDRAW && !item.equals(target.warehouseItem()))) {
            throw new IllegalArgumentException("Invalid selection");
        }
        entries.put(target, new Entry(target, item, amount));
    }

    boolean contains(Target target) {
        return entries.containsKey(target);
    }

    boolean remove(Target target) {
        return entries.remove(target) != null;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    int size() {
        return entries.size();
    }

    void clear() {
        entries.clear();
    }

    /** Drop rather than clamp or replace selections whose exact source cannot satisfy the request. */
    int revalidate(ToLongBiFunction<Target, ItemIdentity> available) {
        int oldSize = entries.size();
        entries.values().removeIf(entry -> available.applyAsLong(entry.target(), entry.item()) < entry.amount());
        return oldSize - entries.size();
    }

    List<Entry> entries() {
        return List.copyOf(entries.values());
    }

    List<TransferOrder> orders() {
        return entries.values().stream().map(e -> new TransferOrder(
                e.target().direction(), e.target().inventorySlot(), e.item().stack(), e.amount())).toList();
    }

    record Target(Direction direction, int inventorySlot, ItemIdentity warehouseItem) {
        Target {
            Objects.requireNonNull(direction, "direction");
            if (direction == Direction.DEPOSIT ? (inventorySlot < 0 || inventorySlot >= 36 || warehouseItem != null)
                    : (inventorySlot != -1 || warehouseItem == null)) {
                throw new IllegalArgumentException("Invalid selection target");
            }
        }

        static Target deposit(int slot) {
            return new Target(Direction.DEPOSIT, slot, null);
        }

        static Target withdraw(ItemIdentity item) {
            return new Target(Direction.WITHDRAW, -1, item);
        }
    }

    record Entry(Target target, ItemIdentity item, long amount) {}

    static long parseAmount(String value, long maximum) {
        try {
            long count = Long.parseLong(value);
            return count > 0 && count <= maximum ? count : 0;
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    /** Never toggle one screen slot or one exact target twice in the same press/drag. */
    static final class Gesture {
        private final Set<Integer> visitedSlots = new HashSet<>();
        private final Set<Target> visitedTargets = new HashSet<>();

        boolean visitSlot(int gridSlot) {
            return visitedSlots.add(gridSlot);
        }

        boolean visitTarget(Target target) {
            return visitedTargets.add(target);
        }
    }
}

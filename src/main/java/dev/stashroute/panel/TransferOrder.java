package dev.stashroute.panel;

import java.util.Objects;
import net.minecraft.world.item.ItemStack;

/** An immutable transfer request; the runtime must still verify the live source and destination. */
public record TransferOrder(Direction direction, int inventorySlot, ItemStack item, long amount) {
    public enum Direction { DEPOSIT, WITHDRAW }

    public TransferOrder {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(item, "item");
        if (direction == Direction.DEPOSIT ? (inventorySlot < 0 || inventorySlot >= 36) : inventorySlot != -1) {
            throw new IllegalArgumentException("Invalid inventory slot for " + direction);
        }
        if (item.isEmpty() || amount <= 0) throw new IllegalArgumentException("Empty transfer order");
        item = item.copyWithCount(1);
    }

    /** Component-exact representative; count is always 1. Use {@link #amount()} for the quantity. */
    @Override
    public ItemStack item() {
        return item.copy();
    }
}

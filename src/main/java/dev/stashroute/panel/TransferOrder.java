package dev.stashroute.panel;

import java.util.Objects;
import net.minecraft.world.item.ItemStack;

/** An immutable transfer request; the runtime must still verify the live source and destination. */
public record TransferOrder(Direction direction, int inventorySlot, ItemStack item, long amount, int preferredHandSlot) {
    public enum Direction { DEPOSIT, WITHDRAW }

    public TransferOrder(Direction direction, int inventorySlot, ItemStack item, long amount) {
        this(direction, inventorySlot, item, amount, -1);
    }

    public static TransferOrder withdrawToHand(int slot, ItemStack item, long amount) {
        if (slot < 0 || slot >= 9) throw new IllegalArgumentException("Expected a hotbar slot");
        return new TransferOrder(Direction.WITHDRAW, -1, item, amount, slot);
    }

    public TransferOrder {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(item, "item");
        if (direction == Direction.DEPOSIT ? (inventorySlot < 0 || inventorySlot >= 36) : inventorySlot != -1) {
            throw new IllegalArgumentException("Invalid inventory slot for " + direction);
        }
        if (preferredHandSlot < -1 || preferredHandSlot >= 9 || preferredHandSlot >= 0 && direction != Direction.WITHDRAW) {
            throw new IllegalArgumentException("Invalid preferred hand slot");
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

package dev.stashroute.panel;

import dev.stashroute.storage.StackEquivalence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Hashable immutable component-exact identity, deliberately excluding stack count. */
public final class ItemIdentity {
    private final ItemStack stack;
    private final int hash;

    private ItemIdentity(ItemStack source) {
        if (source.isEmpty()) throw new IllegalArgumentException("Empty item has no identity");
        stack = source.copyWithCount(1);
        hash = StackEquivalence.hash(stack);
    }

    public static ItemIdentity of(ItemStack stack) {
        return new ItemIdentity(stack);
    }

    public ItemStack stack() {
        return stack.copy();
    }

    public Item itemType() {
        return stack.getItem();
    }

    public boolean matches(ItemStack other) {
        return !other.isEmpty() && StackEquivalence.sameItem(stack, other);
    }

    public long availableIn(ItemStack other) {
        return matches(other) ? other.getCount() : 0;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || (other instanceof ItemIdentity identity && matches(identity.stack));
    }

    @Override
    public int hashCode() {
        return hash;
    }
}

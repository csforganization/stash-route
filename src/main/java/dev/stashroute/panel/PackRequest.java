package dev.stashroute.panel;

import java.util.List;
import java.util.Objects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** Snapshot of a portable transfer. Unpack uses only the boxes; pack also carries warehouse withdrawals. */
public record PackRequest(boolean intoBox, List<TransferOrder> orders, List<PackRequest.Box> boxes) {
    public PackRequest {
        orders = List.copyOf(orders);
        boxes = List.copyOf(boxes);
    }

    /** Inventory slot and component-exact expected stack; execution must verify the live slot again. */
    public record Box(int slot, ItemStack expected) {
        public Box {
            expected = Objects.requireNonNull(expected, "expected").copy();
        }

        @Override public ItemStack expected() {
            return expected.copy();
        }
    }

    /** Only a single vanilla shulker box (undyed or dyed) is a valid portable source/destination. */
    public static boolean isBox(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() == 1 && stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof ShulkerBoxBlock
                && Identifier.DEFAULT_NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(blockItem).getNamespace());
    }
}

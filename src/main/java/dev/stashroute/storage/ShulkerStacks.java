package dev.stashroute.storage;

import dev.stashroute.compat.GameDataAccess;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** Read-only shulker views. A displayed item never replaces the box's transfer identity. */
public final class ShulkerStacks {
    private ShulkerStacks() {}

    public static boolean isVanillaBox(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getCount() == 1 && isBoxType(stack)
                && Identifier.DEFAULT_NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
    }

    public static boolean isEmptyBox(ItemStack stack) {
        return isVanillaBox(stack) && !stack.has(DataComponents.CONTAINER_LOOT)
                && !stack.has(DataComponents.BLOCK_ENTITY_DATA) && items(stack).findAny().isEmpty();
    }

    private static boolean isBoxType(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
    }

    public static Stream<ItemStack> items(ItemStack stack) {
        return !isBoxType(stack) ? Stream.empty()
                : indexed(stack).filter(item -> !item.isEmpty());
    }

    public static List<ItemStack> slots(ItemStack box) { return indexed(box).toList(); }

    private static Stream<ItemStack> indexed(ItemStack box) {
        return GameDataAccess.indexedCopies(box.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY));
    }

    public static ItemStack contentBadge(ItemStack stack) {
        return items(stack).findFirst().map(item -> item.copyWithCount(1)).orElse(ItemStack.EMPTY);
    }
}

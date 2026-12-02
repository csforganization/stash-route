package dev.stashroute.transfer;

import dev.stashroute.transfer.PortableCrafting.IngredientMove;
import dev.stashroute.transfer.PortableCrafting.Input;
import dev.stashroute.transfer.PortableCrafting.Placement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Read-only preflight for one 26.2 vanilla crafting-result QUICK_MOVE. */
final class CraftBatch {
    private static final int MAX_REPETITIONS = 16;
    record Plan(int repetitions, List<Placement> fill) {}
    /** Menu index and exact final stack, ordered as the vanilla slot broadcast. */
    record Destination(int slot, ItemStack after) {}

    private CraftBatch() {}

    static Plan plan(ItemStack[] items, int firstPlayer, int[] workSlots, List<Input> inputs, ItemStack output,
                     int remaining, ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit,
                     IntUnaryOperator outputLimit) {
        if (remaining < 2 || !plainOutput(output)) return null;
        for (var input : inputs) {
            var item = input.item();
            if (item.getItem().getCraftingRemainder() != null || item.has(DataComponents.BUNDLE_CONTENTS)) return null;
        }
        for (int count = Math.min(remaining, MAX_REPETITIONS); count >= 2; count--) {
            var simulated = items.clone();
            var fill = new ArrayList<Placement>();
            if (!fillGrid(simulated, workSlots, inputs, count, gridLimit, sourceLimit, fill)) continue;
            if (destinations(simulated, firstPlayer, workSlots, output, count, outputLimit, slot -> true) != null) {
                return new Plan(count, List.copyOf(fill));
            }
        }
        return null;
    }

    // Default Item/BlockItem inherit Item.onCraftedPostProcess (no-op). Don't predict outputs whose
    // specialized hooks can rewrite or otherwise change the result during quickMoveStack.
    private static boolean plainOutput(ItemStack output) {
        if (output.isEmpty() || output.getCount() > output.getMaxStackSize() || output.has(DataComponents.BUNDLE_CONTENTS)) return false;
        var item = output.getItem();
        return (item.getClass() == Item.class || item.getClass() == BlockItem.class)
                && Identifier.DEFAULT_NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(item).getNamespace());
    }

    private static boolean fillGrid(ItemStack[] items, int[] workSlots, List<Input> inputs, int count,
                                    ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit, List<Placement> fill) {
        for (var input : inputs) {
            var ingredient = input.item();
            int grid = input.cell() + 1;
            int targetLimit = gridLimit.applyAsInt(input);
            if (targetLimit < count) return false;
            int source = -1;
            PickupPlanner.Plan pick = null;
            for (int slot : workSlots) {
                var stack = items[slot];
                int size = stack.getCount();
                if (size < count || source >= 0 && size >= items[source].getCount()
                        || !ItemStack.isSameItemSameComponents(ingredient, stack)) continue;
                int limit = sourceLimit.applyAsInt(slot);
                if (size > limit) continue;
                var candidate = PickupPlanner.plan(size, limit, 0, targetLimit, count);
                if (candidate.isPresent()) {
                    source = slot;
                    pick = PickupPlanner.compact(candidate.get(), limit, targetLimit);
                }
            }
            // One ingredient source per cell keeps the preflight bounded; the ordinary path can still
            // consume ingredients split over multiple small stacks.
            if (pick == null) return false;
            var stack = items[source];
            fill.addAll(PortableCrafting.ingredientClicks(source, grid, stack, pick));
            items[source] = TransferInventory.stack(stack, stack.getCount() - count);
            items[grid] = ingredient.copyWithCount(count);
        }
        return true;
    }

    /** Simulate each result independently: the empty-slot pass stops after the first accepted slot. */
    static List<Destination> destinations(ItemStack[] items, int firstPlayer, int[] workSlots, ItemStack output,
                                          int repetitions, IntUnaryOperator limit, IntPredicate mayPlace) {
        var simulated = items.clone();
        var work = new boolean[items.length];
        for (int slot : workSlots) work[slot] = true;
        for (int round = 0; round < repetitions; round++) {
            int left = output.getCount();
            if (output.isStackable()) {
                for (int i = items.length - 1; i >= firstPlayer && left > 0; i--) {
                    var current = simulated[i];
                    if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, output)) continue;
                    int count = Math.min(left, limit.applyAsInt(i) - current.getCount());
                    if (count <= 0) continue;
                    // The vanilla merge pass itself ignores mayPlace, so never skip a blocked write.
                    if (!work[i] || !mayPlace.test(i)) return null;
                    simulated[i] = current.copyWithCount(current.getCount() + count);
                    left -= count;
                }
            }
            if (left > 0) {
                for (int i = items.length - 1; i >= firstPlayer; i--) {
                    if (!simulated[i].isEmpty() || !mayPlace.test(i)) continue;
                    if (!work[i] || limit.applyAsInt(i) < left) return null;
                    simulated[i] = output.copyWithCount(left);
                    left = 0;
                    break;
                }
            }
            // Partial insertions are unsafe: CraftingMenu.quickMoveStack can drop the rest.
            if (left != 0) return null;
        }
        var changed = new ArrayList<Destination>();
        for (int i = firstPlayer; i < items.length; i++) {
            if (simulated[i] != items[i]) changed.add(new Destination(i, simulated[i]));
        }
        return List.copyOf(changed);
    }
}

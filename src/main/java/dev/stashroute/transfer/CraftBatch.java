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
    private static final int MAX_REPETITIONS = 64;
    record Plan(int repetitions, List<Placement> fill, List<PortableCrafting.Deposit> seed,
                List<Destination> collected) {
        void forecastInventory(ItemStack[] items, int firstPlayer, ItemStack output) {
            for (var place : fill) if (place.slot() >= firstPlayer) items[place.slot()] = place.after();
            for (var deposit : seed) items[deposit.slot()] = output;
            for (var dest : collected) items[dest.slot] = dest.after;
        }
    }
    /** Menu index and exact final stack, ordered as the vanilla slot broadcast. */
    record Destination(int slot, ItemStack after) {}

    private CraftBatch() {}

    static Plan plan(ItemStack[] items, int firstPlayer, int[] workSlots, List<Input> inputs, ItemStack output,
                     int remaining, ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit,
                     IntUnaryOperator outputLimit) {
        if (remaining < 2 || !plainOutput(output)) return null;
        for (var input : inputs) {
            var item = input.item();
            if (item.getItem().getCraftingRemainder() != null || item.has(DataComponents.BUNDLE_CONTENTS)
                    || !vanillaItem(item.getItem())) return null;
        }
        int protectedMerge = firstPlayer - 1;
        var work = new boolean[items.length];
        for (int slot : workSlots) work[slot] = true;
        for (int slot = items.length - 1; slot >= firstPlayer; slot--) {
            var stack = items[slot];
            if (!work[slot] && !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, output)
                    && stack.getCount() < outputLimit.applyAsInt(slot)) {
                protectedMerge = slot;
                break;
            }
        }
        for (int count = Math.min(remaining, MAX_REPETITIONS); count >= 2; count--) {
            var simulated = items.clone();
            var fill = new ArrayList<Placement>();
            if (!fillGrid(simulated, workSlots, inputs, count, protectedMerge, gridLimit, sourceLimit, fill)) continue;
            var direct = destinations(simulated, firstPlayer, workSlots, output, count, outputLimit, slot -> true);
            if (direct != null) return new Plan(count, List.copyOf(fill), List.of(), direct);
            // Seed one whole result in a reserved slot. Vanilla merges there before considering
            // empty hotbar/locked slots. Never seed a split result: the subsequent merge proof is exact.
            int seed = -1;
            for (int slot : workSlots) {
                if (slot > seed && simulated[slot].isEmpty() && outputLimit.applyAsInt(slot) >= output.getCount()) seed = slot;
            }
            // The highest eligible slot merges before every lower slot. Seeding a lower one
            // could needlessly hit a protected matching stack first in vanilla's reverse pass.
            if (seed >= 0) {
                simulated[seed] = output;
                var collected = destinations(simulated, firstPlayer, workSlots, output, count - 1, outputLimit, i -> true);
                if (collected != null) {
                    return new Plan(count, List.copyOf(fill), List.of(new PortableCrafting.Deposit(seed, output.getCount())), collected);
                }
            }
        }
        return null;
    }

    // Default Item/BlockItem inherit Item.onCraftedPostProcess (no-op). Don't predict outputs whose
    // specialized hooks can rewrite or otherwise change the result during quickMoveStack.
    private static boolean plainOutput(ItemStack output) {
        if (output.isEmpty() || output.getCount() > output.getMaxStackSize() || output.has(DataComponents.BUNDLE_CONTENTS)) return false;
        var item = output.getItem();
        return (item.getClass() == Item.class || item.getClass() == BlockItem.class) && vanillaItem(item);
    }

    private static boolean vanillaItem(Item item) {
        return !(item instanceof net.minecraft.world.item.BundleItem)
                && Identifier.DEFAULT_NAMESPACE.equals(BuiltInRegistries.ITEM.getKey(item).getNamespace());
    }

    private static boolean fillGrid(ItemStack[] items, int[] workSlots, List<Input> inputs, int count, int protectedMerge,
                                    ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit, List<Placement> fill) {
        boolean needHole = java.util.Arrays.stream(workSlots).noneMatch(slot -> slot > protectedMerge && items[slot].isEmpty());
        for (var input : inputs) {
            var ingredient = input.item();
            int grid = input.cell() + 1;
            int targetLimit = gridLimit.applyAsInt(input);
            if (targetLimit < count) return false;
            for (int placed = 0; placed < count;) {
                int source = -1;
                PickupPlanner.Plan pick = null;
                for (int slot : workSlots) {
                    var stack = items[slot];
                    if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(ingredient, stack)) continue;
                    int limit = sourceLimit.applyAsInt(slot);
                    if (stack.getCount() > limit) continue;
                    var candidate = PickupPlanner.plan(stack.getCount(), limit, placed, targetLimit, count - placed);
                    if (candidate.isEmpty()) continue;
                    var compact = compactFill(PickupPlanner.compact(candidate.get(), limit, targetLimit), targetLimit);
                    boolean drains = slot > protectedMerge && compact.amount() == stack.getCount();
                    boolean bestDrains = pick != null && source > protectedMerge && pick.amount() == items[source].getCount();
                    if (pick == null || (needHole && drains != bestDrains ? drains
                            : compact.amount() > pick.amount()
                            || compact.amount() == pick.amount() && (compact.steps().size() < pick.steps().size()
                            || compact.steps().size() == pick.steps().size() && stack.getCount() < items[source].getCount()))) {
                        source = slot;
                        pick = compact;
                    }
                }
                if (pick == null) return false;
                var stack = items[source];
                fill.addAll(PortableCrafting.ingredientClicks(source, grid, stack, pick));
                placed += pick.amount();
                items[source] = TransferInventory.stack(stack, stack.getCount() - pick.amount());
                if (source > protectedMerge && items[source].isEmpty()) needHole = false;
                items[grid] = ingredient.copyWithCount(placed);
            }
        }
        return true;
    }

    /** A half-pickup from the grid can replace many individual right-click placements. */
    static PickupPlanner.Plan compactFill(PickupPlanner.Plan ordinary, int gridLimit) {
        if (ordinary.steps().size() <= 4) return ordinary;
        var before = ordinary.steps().getFirst().before();
        int target = before.target() + ordinary.amount();
        for (int button = 0; button < 2; button++) {
            int picked = button == 0 ? before.source() : (before.source() + 1) / 2;
            int staged = before.target() + picked;
            if (staged > gridLimit || staged / 2 != target) continue;
            var pickup = new PickupPlanner.Counts(before.source() - picked, before.target(), picked);
            var placed = new PickupPlanner.Counts(pickup.source(), staged, 0);
            var half = new PickupPlanner.Counts(placed.source(), target, staged - target);
            var done = new PickupPlanner.Counts(before.source() - ordinary.amount(), target, 0);
            return new PickupPlanner.Plan(ordinary.amount(), List.of(
                    new PickupPlanner.Step(PickupPlanner.Side.SOURCE, button, before, pickup),
                    new PickupPlanner.Step(PickupPlanner.Side.TARGET, 0, pickup, placed),
                    new PickupPlanner.Step(PickupPlanner.Side.TARGET, 1, placed, half),
                    new PickupPlanner.Step(PickupPlanner.Side.SOURCE, 0, half, done)));
        }
        return ordinary;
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

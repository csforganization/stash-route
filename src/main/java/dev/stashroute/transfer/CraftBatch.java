package dev.stashroute.transfer;

import dev.stashroute.transfer.PortableCrafting.Deposit;
import dev.stashroute.transfer.PortableCrafting.Input;
import dev.stashroute.transfer.PortableCrafting.Placement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;
import net.minecraft.world.item.ItemStack;

/** Read-only preflight for one 26.2 vanilla crafting-result QUICK_MOVE. */
final class CraftBatch {
    private static final int MAX_REPETITIONS = 64;
    record Take(int runs, List<Deposit> deposits) {
        int clicks() { return runs + deposits.size(); }
    }
    record Collection(List<Take> takes, int shiftRuns, List<Destination> shifted) {
        int clicks() { return takes.stream().mapToInt(Take::clicks).sum() + (shiftRuns > 0 ? 1 : 0); }
    }
    record Plan(int repetitions, List<Placement> fill, Collection collection) {
        void forecastInventory(ItemStack[] items, int firstPlayer, ItemStack output) {
            for (var place : fill) if (place.slot() >= firstPlayer) items[place.slot()] = place.after();
            for (var take : collection.takes) applyDeposits(items, output, take.deposits);
            for (var dest : collection.shifted) items[dest.slot] = dest.after;
        }
    }
    /** Menu index and exact final stack, ordered as the vanilla slot broadcast. */
    record Destination(int slot, ItemStack after) {}

    private CraftBatch() {}

    static Plan plan(ItemStack[] items, int firstPlayer, int[] workSlots, List<Input> inputs, ItemStack output,
                     int remaining, ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit,
                     IntUnaryOperator outputLimit) {
        return plan(items, firstPlayer, workSlots, inputs, output, remaining, gridLimit, sourceLimit, outputLimit,
                cell -> cell + 1, true);
    }

    static Plan stone(ItemStack[] items, int firstPlayer, int[] workSlots, Input input, ItemStack output,
                      int remaining, int inputSlot, int inputLimit, IntUnaryOperator sourceLimit, IntUnaryOperator outputLimit) {
        return plan(items, firstPlayer, workSlots, List.of(input), output, remaining, ignored -> inputLimit,
                sourceLimit, outputLimit, cell -> inputSlot, false);
    }

    private static Plan plan(ItemStack[] items, int firstPlayer, int[] workSlots, List<Input> inputs, ItemStack output,
                             int remaining, ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit,
                             IntUnaryOperator outputLimit, IntUnaryOperator cellSlot, boolean allowQuickMove) {
        if (remaining < 2 || output.isEmpty() || output.getCount() > output.getMaxStackSize()
                || !VanillaItemClicks.craftPickup(output)) return null;
        for (var input : inputs) {
            var item = input.item();
            if (item.getItem().getCraftingRemainder() != null || !VanillaItemClicks.pickup(item)) return null;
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
            if (!fillGrid(simulated, workSlots, inputs, count, protectedMerge, gridLimit, sourceLimit, cellSlot, fill)) continue;
            var collection = collect(simulated, firstPlayer, workSlots, output, count, outputLimit, allowQuickMove);
            if (collection != null) return new Plan(count, List.copyOf(fill), collection);
        }
        return null;
    }

    private static Collection collect(ItemStack[] staged, int firstPlayer, int[] workSlots, ItemStack output,
                                      int runs, IntUnaryOperator limit, boolean allowQuickMove) {
        // Prefer vanilla shift-click, seeding reserved slots from highest to lowest menu priority
        // so the merge phase can avoid empty hotbar slots even for several output stacks.
        if (allowQuickMove && VanillaItemClicks.craftQuickMove(output)) {
            var inventory = staged.clone();
            var seeds = new ArrayList<Take>();
            for (int left = runs; left > 1; left--) {
                var shifted = destinations(inventory, firstPlayer, workSlots, output, left, limit, slot -> true);
                if (shifted != null) return new Collection(List.copyOf(seeds), left, shifted);
                int seed = -1;
                for (int slot : workSlots) {
                    if (slot > seed && inventory[slot].isEmpty() && limit.applyAsInt(slot) >= output.getCount()) seed = slot;
                }
                if (seed < 0) break;
                inventory[seed] = output;
                seeds.add(new Take(1, List.of(new Deposit(seed, output.getCount()))));
            }
        }
        // A protected matching stack may make shift-click impossible. Build full cursor stacks
        // using ordinary result PICKUP, then write exclusively to the chosen work slots.
        var inventory = staged.clone();
        var takes = new ArrayList<Take>();
        int maxRuns = output.getMaxStackSize() / output.getCount();
        for (int left = runs; left > 0;) {
            int n = Math.min(left, maxRuns);
            var deposits = PortableCrafting.deposits(inventory, workSlots, output.copyWithCount(n * output.getCount()), limit);
            if (deposits == null) return null;
            takes.add(new Take(n, deposits));
            applyDeposits(inventory, output, deposits);
            left -= n;
        }
        return new Collection(List.copyOf(takes), 0, List.of());
    }

    private static void applyDeposits(ItemStack[] items, ItemStack output, List<Deposit> deposits) {
        for (var deposit : deposits) {
            var stack = items[deposit.slot()];
            items[deposit.slot()] = output.copyWithCount(stack.getCount() + deposit.count());
        }
    }

    private static boolean fillGrid(ItemStack[] items, int[] workSlots, List<Input> inputs, int count, int protectedMerge,
                                    ToIntFunction<Input> gridLimit, IntUnaryOperator sourceLimit, IntUnaryOperator cellSlot, List<Placement> fill) {
        boolean needHole = java.util.Arrays.stream(workSlots).noneMatch(slot -> slot > protectedMerge && items[slot].isEmpty());
        for (var input : inputs) {
            var ingredient = input.item();
            int grid = cellSlot.applyAsInt(input.cell());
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

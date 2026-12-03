package dev.stashroute.transfer;

import dev.stashroute.storage.StackEquivalence;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Detached plans for portable PICKUP clicks and their bound-menu revisions. */
final class PortablePickupBatch {
    record Click(int taskIndex, int slot, int sentState, boolean writesOuter, PickupPlanner.Step step,
                 ItemStack beforeCursor, ItemStack afterSlot, ItemStack afterCursor) {
        int slotState() { return nextState(sentState); }
        int lastState() { return writesOuter ? nextState(slotState()) : slotState(); }

        boolean expectsOuter(int previousState, int receivedState) {
            return writesOuter && previousState == slotState() && receivedState == lastState();
        }

        ClickConfirmation<ItemStack> evidence() {
            return new ClickConfirmation<>(slot, sentState, afterSlot, afterCursor, StackEquivalence::matches);
        }

        ClickConfirmation.Outcome confirmCursor(int state, ClickConfirmation<ItemStack> evidence, ItemStack raw) {
            if (state != lastState()) return ClickConfirmation.Outcome.REJECTED;
            return evidence.cursor(raw);
        }
    }

    private PortablePickupBatch() {}

    /** Largest smaller exact move with a cursor-empty boundary inside a fresh click budget. */
    static PickupPlanner.Plan fit(PickupPlanner.Plan ordinary, int sourceLimit, int targetLimit, int budget) {
        if (ordinary.steps().size() <= budget) return ordinary;
        var before = ordinary.steps().getFirst().before();
        for (int amount = ordinary.amount() - 1; amount > 0; amount--) {
            var smaller = PickupPlanner.plan(before.source(), sourceLimit, before.target(), targetLimit, amount);
            if (smaller.isEmpty()) continue;
            var plan = PickupPlanner.compact(smaller.get(), sourceLimit, targetLimit);
            if (plan.steps().size() <= budget) return plan;
        }
        return null;
    }

    /** Append a complete, cursor-empty move. Mutates only the caller's detached slot array. */
    static List<Click> append(int taskIndex, int state, int storageSize, int limit, ItemStack item,
                              TransferInventory.Move move, ItemStack[] slots) {
        var steps = move.plan().steps();
        if (steps.size() > limit || steps.getFirst().before().carried() != 0 || steps.getLast().after().carried() != 0) {
            return List.of();
        }
        var clicks = new ArrayList<Click>(steps.size());
        for (var step : steps) {
            boolean source = step.side() == PickupPlanner.Side.SOURCE;
            int slot = source ? move.source() : move.target();
            var afterSlot = TransferInventory.stack(item, source ? step.after().source() : step.after().target());
            // Quick Shulker 3.1.0-26.2 writes the storage change into the outer box before vanilla
            // broadcasts the slots. Storage precedes the player inventory, then comes the cursor.
            var click = new Click(taskIndex, slot, state, slot < storageSize, step,
                    TransferInventory.stack(item, step.before().carried()), afterSlot,
                    TransferInventory.stack(item, step.after().carried()));
            clicks.add(click);
            slots[slot] = afterSlot;
            state = click.lastState();
        }
        return List.copyOf(clicks);
    }

    private static int nextState(int state) { return (state + 1) & ClickConfirmation.STATE_MASK; }
}

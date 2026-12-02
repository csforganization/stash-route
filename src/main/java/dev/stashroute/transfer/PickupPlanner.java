package dev.stashroute.transfer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Pure two-slot vanilla PICKUP planning. Both nonempty stacks must already match by components. */
final class PickupPlanner {
    enum Side { SOURCE, TARGET }

    record Counts(int source, int target, int carried) {}

    record Step(Side side, int button, Counts before, Counts after) {
        int credit() {
            return after.target() - before.target();
        }
    }

    record Plan(int amount, List<Step> steps) {
        Plan {
            steps = List.copyOf(steps);
        }
    }

    private PickupPlanner() {}

    /** Maximum of 99 in vanilla; reject overstacked inputs instead of simulating exotic slots. */
    static Optional<Plan> plan(int source, int sourceLimit, int target, int targetLimit, long requested) {
        if (source <= 0 || source > 99 || sourceLimit < 0 || target < 0 || targetLimit > 99
                || target >= targetLimit || requested <= 0) {
            return Optional.empty();
        }
        int exact = (int) Math.min(requested, Math.min(source, targetLimit - target));
        var primary = candidate(source, sourceLimit, target, targetLimit, exact, 0, source);
        int half = (source + 1) / 2;
        if (half != source && half >= exact) {
            var secondary = candidate(source, sourceLimit, target, targetLimit, exact, 1, half);
            if (secondary != null && (primary == null || secondary.steps().size() <= primary.steps().size())) {
                // With equal click counts prefer carrying fewer items between confirmations.
                return Optional.of(secondary);
            }
        }
        return Optional.ofNullable(primary);
    }

    /** Same move and credit, but return a small pickup excess before placing the exact remainder. */
    static Plan compact(Plan ordinary, int sourceLimit, int targetLimit) {
        var before = ordinary.steps.getFirst().before;
        if (ordinary.steps.size() <= 3) return ordinary;
        var best = ordinary;
        for (int button = 0; button <= 1; button++) {
            int picked = button == 0 ? before.source : (before.source + 1) / 2;
            int excess = picked - ordinary.amount;
            if (excess < 0 || excess + 2 >= best.steps.size() || before.source - ordinary.amount > sourceLimit
                    || before.target + ordinary.amount > targetLimit) continue;
            var steps = new ArrayList<Step>();
            var state = new Counts(before.source - picked, before.target, picked);
            steps.add(new Step(Side.SOURCE, button, before, state));
            for (int i = 0; i < excess; i++) {
                var after = new Counts(state.source + 1, state.target, state.carried - 1);
                steps.add(new Step(Side.SOURCE, 1, state, after));
                state = after;
            }
            steps.add(new Step(Side.TARGET, 0, state, new Counts(state.source, state.target + state.carried, 0)));
            best = new Plan(ordinary.amount, steps);
        }
        return best;
    }

    private static Plan candidate(int source, int sourceLimit, int target, int targetLimit, int exact,
                                  int pickupButton, int picked) {
        if (picked > exact && source - exact > sourceLimit) {
            return null;
        }
        var steps = new ArrayList<Step>();
        var state = new Counts(source - picked, target, picked);
        steps.add(new Step(Side.SOURCE, pickupButton, new Counts(source, target, 0), state));
        int remaining = exact;
        while (remaining > 0) {
            int fullPlacement = Math.min(state.carried(), targetLimit - state.target());
            int moved = fullPlacement == remaining ? fullPlacement : 1;
            var next = new Counts(state.source(), state.target() + moved, state.carried() - moved);
            steps.add(new Step(Side.TARGET, fullPlacement == remaining ? 0 : 1, state, next));
            state = next;
            remaining -= moved;
        }
        if (state.carried() > 0) {
            steps.add(new Step(Side.SOURCE, 0, state, new Counts(source - exact, state.target(), 0)));
        }
        return new Plan(exact, steps);
    }
}

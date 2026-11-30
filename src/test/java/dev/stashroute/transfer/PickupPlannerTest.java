package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PickupPlannerTest {
    @Test
    void fullStackUsesTwoOrdinaryPrimaryClicks() {
        var plan = PickupPlanner.plan(64, 64, 0, 64, Long.MAX_VALUE).orElseThrow();
        assertEquals(2, plan.steps().size());
        assertEquals(PickupPlanner.Side.SOURCE, plan.steps().getFirst().side());
        assertEquals(0, plan.steps().getFirst().button());
        assertEquals(0, plan.steps().getLast().button());
        assertEquals(64, plan.amount());
    }

    @Test
    void oddRightPickupTakesTheBiggerHalf() {
        var plan = PickupPlanner.plan(9, 64, 0, 64, 5).orElseThrow();
        assertEquals(2, plan.steps().size());
        assertEquals(1, plan.steps().getFirst().button());
        assertEquals(new PickupPlanner.Counts(4, 0, 5), plan.steps().getFirst().after());
        assertEquals(new PickupPlanner.Counts(4, 5, 0), plan.steps().getLast().after());
    }

    @Test
    void capacityLimitedLeftClickLeavesAndThenReturnsResidue() {
        var plan = PickupPlanner.plan(10, 64, 60, 64, 8).orElseThrow();
        assertEquals(4, plan.amount());
        assertEquals(3, plan.steps().size());
        assertEquals(new PickupPlanner.Counts(5, 64, 1), plan.steps().get(1).after());
        assertEquals(4, plan.steps().get(1).credit());
        assertEquals(PickupPlanner.Side.SOURCE, plan.steps().getLast().side());
        assertEquals(new PickupPlanner.Counts(6, 64, 0), plan.steps().getLast().after());
        assertEquals(0, plan.steps().getLast().credit());
    }

    @Test
    void aSourceThatRejectsReturnsCanOnlyMoveWhatCanBePutDownExactly() {
        assertTrue(PickupPlanner.plan(9, 0, 0, 64, 5).isPresent());
        assertFalse(PickupPlanner.plan(9, 0, 0, 64, 4).isPresent());
        assertTrue(PickupPlanner.plan(9, 0, 0, 64, 9).isPresent());
        assertFalse(PickupPlanner.plan(9, 64, 64, 64, 9).isPresent());
    }

    @Test
    void oneItemNeverUsesASecondaryClick() {
        var plan = PickupPlanner.plan(1, 1, 0, 1, 1).orElseThrow();
        assertTrue(plan.steps().stream().allMatch(step -> step.button() == 0));
    }

    @Test
    void everySmallPlanCanBeIndependentlySimulatedWithoutExcessOrCursorResidue() {
        for (int source = 1; source <= 24; source++) {
            for (int target = 0; target < 16; target++) {
                for (int requested = 1; requested <= 24; requested++) {
                    var plan = PickupPlanner.plan(source, 64, target, 16, requested).orElseThrow();
                    int exact = Math.min(Math.min(source, 16 - target), requested);
                    int s = source, t = target, c = 0, credited = 0;
                    for (var step : plan.steps()) {
                        assertEquals(new PickupPlanner.Counts(s, t, c), step.before());
                        int oldTarget = t;
                        if (step.side() == PickupPlanner.Side.SOURCE && c == 0) {
                            c = step.button() == 0 ? s : (s + 1) / 2;
                            s -= c;
                        } else if (step.side() == PickupPlanner.Side.SOURCE) {
                            int moved = Math.min(step.button() == 0 ? c : 1, 64 - s);
                            s += moved;
                            c -= moved;
                        } else {
                            int moved = Math.min(step.button() == 0 ? c : 1, 16 - t);
                            t += moved;
                            c -= moved;
                        }
                        credited += step.credit();
                        assertEquals(t - oldTarget, step.credit());
                        assertTrue(t <= target + exact);
                        assertEquals(step.after(), new PickupPlanner.Counts(s, t, c));
                    }
                    assertEquals(new PickupPlanner.Counts(source - exact, target + exact, 0),
                            new PickupPlanner.Counts(s, t, c));
                    assertEquals(exact, credited);
                }
            }
        }
    }
}

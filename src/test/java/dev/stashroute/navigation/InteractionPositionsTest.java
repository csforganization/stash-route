package dev.stashroute.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class InteractionPositionsTest {
    @Test void highBarrelCanBeReachedFromTheLowerFloorButNotThePlayersStartingCell() {
        var barrel = new BlockPos(0, 5, 0);
        var start = new BlockPos(5, 1, 0);
        var closer = new BlockPos(3, 1, 0);
        var solidFloor = Set.of(start, closer);
        var outline = new AABB(barrel);
        assertTrue(outline.distanceToSqr(eye(start)) >= 4.5 * 4.5);
        // There is no floor at any of the native GoalGetToBlock adjacent cells.
        assertEquals(List.of(closer), InteractionPositions.find(barrel, null, Vec3.atBottomCenterOf(start),
                1.62, 4.5, Set.of(start), pos -> solidFloor.contains(pos) ? eye(pos) : null,
                (from, target) -> outline.distanceToSqr(from) < 4.5 * 4.5));
    }

    @Test void onlyStandableCellsWithAVisibleOutlineCanBeGoals() {
        var barrel = new BlockPos(0, 5, 0);
        var noFloor = new BlockPos(0, 1, 0);
        var occluded = new BlockPos(1, 1, 0);
        var visible = new BlockPos(2, 1, 0);
        var visited = new HashSet<Vec3>();
        var result = InteractionPositions.find(barrel, null, new Vec3(.5, 1, .5), 1.62, 4.5, Set.of(),
                pos -> (occluded.equals(pos) || visible.equals(pos)) ? eye(pos) : null,
                (from, target) -> {
                    visited.add(from);
                    return from.equals(eye(visible));
                });
        assertEquals(List.of(visible), result);
        assertTrue(visited.contains(eye(occluded)));
        assertFalse(visited.contains(eye(noFloor)));
    }

    @Test void eitherChestHalfCanBeVisibleAndPreviouslyAttemptedFeetAreIgnored() {
        var first = new BlockPos(0, 5, 0);
        var second = new BlockPos(1, 5, 0);
        var attempted = new BlockPos(3, 1, 0);
        var alternate = new BlockPos(3, 1, 1);
        assertEquals(List.of(alternate), InteractionPositions.find(first, second, Vec3.atBottomCenterOf(attempted),
                1.62, 4.5, Set.of(attempted), pos -> {
                    assertFalse(attempted.equals(pos));
                    return alternate.equals(pos) ? eye(pos) : null;
                }, (from, target) -> second.equals(target)));
    }

    @Test void fallbackDoesNotCheckFeetThatAreOutOfReachOrGrowUnboundedWithReach() {
        var barrel = new BlockPos(0, 5, 0);
        var far = new BlockPos(8, 1, 0);
        assertEquals(List.of(), InteractionPositions.find(barrel, null, Vec3.ZERO, 1.62, 4.5, Set.of(),
                pos -> {
                    assertFalse(far.equals(pos));
                    return null;
                }, (from, target) -> true));
        var checks = new AtomicInteger();
        InteractionPositions.find(barrel, null, Vec3.ZERO, 1.62, 1024, Set.of(),
                pos -> { checks.incrementAndGet(); return null; }, (from, target) -> true);
        assertTrue(checks.get() > 0 && checks.get() < 5000);
    }

    @Test void returnsABoundedSetInDeterministicNearestFirstOrder() {
        var barrel = new BlockPos(0, 5, 0);
        var start = new Vec3(-8.5, 1, .5);
        var choices = InteractionPositions.find(barrel, null, start, 1.62, 4.5, Set.of(),
                pos -> pos.getY() == 1 ? eye(pos) : null, (from, target) -> true);
        assertFalse(choices.isEmpty());
        assertTrue(choices.size() <= 16);
        assertEquals(new BlockPos(-4, 1, 0), choices.getFirst());
        for (int i = 1; i < choices.size(); i++) {
            assertTrue(start.distanceToSqr(Vec3.atBottomCenterOf(choices.get(i - 1)))
                    <= start.distanceToSqr(Vec3.atBottomCenterOf(choices.get(i))));
        }
    }

    private static Vec3 eye(BlockPos feet) { return Vec3.atBottomCenterOf(feet).add(0, 1.62, 0); }
}

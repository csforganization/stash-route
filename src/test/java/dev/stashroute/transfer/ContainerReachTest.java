package dev.stashroute.transfer;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContainerReachTest {
    @Test void acceptsReachableFacesAtFourAndFiveBlocksOfHeight() {
        check(new Vec3(.5, 1.62, .9), new BlockPos(3, 4, 2));
        check(new Vec3(.5, 1.62, .5), new BlockPos(2, 5, 1));
    }

    private void check(Vec3 eye, BlockPos pos) {
        var box = new AABB(pos);
        assertTrue(eye.distanceTo(box.getCenter()) > 4.38);
        var hit = ContainerReach.find(eye, pos, List.of(box), 4.5,
                end -> box.clip(eye, end).map(p -> new BlockHitResult(p, Direction.DOWN, pos, false))
                        .orElseGet(() -> BlockHitResult.miss(end, Direction.DOWN, pos)));
        assertNotNull(hit);
        assertTrue(eye.distanceTo(hit.getLocation()) < 4.5);
    }

    @Test void firstBlockingSurfaceCannotBeBypassed() {
        var pos = new BlockPos(2, 5, 1);
        var wall = pos.below();
        var eye = new Vec3(0.5, 1.62, 0.5);
        assertNull(ContainerReach.find(eye, pos, List.of(new AABB(pos)), 4.5,
                end -> new BlockHitResult(eye.lerp(end, .5), Direction.DOWN, wall, false)));
    }

    @Test void looksForAnotherVisiblePointWhenCenterIsObstructed() {
        var pos = new BlockPos(2, 5, 1);
        var box = new AABB(pos);
        var eye = new Vec3(.5, 1.62, .5);
        var hit = ContainerReach.find(eye, pos, List.of(box), 4.5, end ->
                end.x > pos.getX() + .1
                        ? new BlockHitResult(eye.lerp(end, .5), Direction.DOWN, pos.below(), false)
                        : box.clip(eye, end).map(p -> new BlockHitResult(p, Direction.DOWN, pos, false))
                        .orElseGet(() -> BlockHitResult.miss(end, Direction.DOWN, pos)));
        assertNotNull(hit);
    }

    @Test void neverAcceptsAHitBeyondActualReach() {
        var pos = new BlockPos(0, 7, 0);
        assertNull(ContainerReach.find(new Vec3(.5, 1.62, .5), pos, List.of(new AABB(pos)), 4.5,
                end -> fail("a box completely beyond reach need not be raycast")));
    }
}

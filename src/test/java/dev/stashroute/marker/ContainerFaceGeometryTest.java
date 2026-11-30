package dev.stashroute.marker;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContainerFaceGeometryTest {
    private static final AABB CHEST = new AABB(10, 20, 30, 12, 20.875, 31);

    @Test void faceBorderIsInsideTheSurfacePerimeterOnEveryFace() {
        for (var side : Direction.values()) {
            var plane = ContainerFaceGeometry.face(CHEST, side);
            for (var point : plane.border()) {
                var outward = Vec3.atLowerCornerOf(side.getUnitVec3i());
                var inward = point.subtract(outward.scale(0.02));
                assertTrue(CHEST.contains(inward), side + " at " + point);
                assertFalse(CHEST.contains(point), side + " should be drawn just off the surface");
            }
        }
    }

    @Test void enumeratesAllVisibleOuterFacesAndRejectsCameraInside() {
        assertEquals(java.util.Set.of(Direction.UP, Direction.SOUTH, Direction.EAST),
                java.util.Set.copyOf(ContainerFaceGeometry.exposedFaces(CHEST, new Vec3(13, 22, 32))));
        assertEquals(java.util.Set.of(Direction.DOWN, Direction.NORTH, Direction.WEST),
                java.util.Set.copyOf(ContainerFaceGeometry.exposedFaces(CHEST, new Vec3(9, 19, 29))));
        assertTrue(ContainerFaceGeometry.exposedFaces(CHEST, new Vec3(11, 20.4, 30.5)).isEmpty());
    }

    @Test void onlyAFullTouchingNeighborOccludesAnInsetFace() {
        var face = new AABB(10, 20, 30, 12, 20.875, 31);
        assertTrue(ContainerFaceGeometry.fullyCovered(face, Direction.SOUTH,
                new AABB(10, 20, 31, 12, 21, 32)));
        assertFalse(ContainerFaceGeometry.fullyCovered(face, Direction.SOUTH,
                new AABB(10.5, 20, 31, 11.5, 21, 32)));
        assertFalse(ContainerFaceGeometry.fullyCovered(face, Direction.SOUTH,
                new AABB(10, 20, 31.01, 12, 21, 32)));
    }

    @Test void doubleChestBorderSpansTheTwoHalvesWithoutAnInnerSeam() {
        var border = ContainerFaceGeometry.face(CHEST, Direction.SOUTH).border();
        assertEquals(4, border.size());
        assertTrue(border.stream().allMatch(p -> p.x < 10.1 || p.x > 11.9));
    }

    @Test void choosesAnExposedFaceAndRejectsCameraInside() {
        assertEquals(Direction.SOUTH, ContainerFaceGeometry.facing(CHEST, new Vec3(11, 21, 33)));
        assertEquals(Direction.WEST, ContainerFaceGeometry.facing(CHEST, new Vec3(8, 20.4, 30.5)));
        assertEquals(Direction.UP, ContainerFaceGeometry.facing(CHEST, new Vec3(11, 22, 30.5)));
        assertNull(ContainerFaceGeometry.facing(CHEST, new Vec3(11, 20.4, 30.5)));
    }
}

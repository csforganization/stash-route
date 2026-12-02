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

    @Test void centersBothHorizontalCrystalsOnSingleAndCombinedChestBounds() {
        // Use inset shape bounds and both possible double-chest orientations, not unit block centers.
        var single = new AABB(10.0625, 20, 30.0625, 10.9375, 20.875, 30.9375);
        var alongX = new AABB(10.0625, 20, 30.0625, 11, 20.875, 30.9375)
                .minmax(new AABB(11, 20, 30.0625, 11.9375, 20.875, 30.9375));
        var alongZ = new AABB(10.0625, 20, 30.0625, 10.9375, 20.875, 31)
                .minmax(new AABB(10.0625, 20, 31, 10.9375, 20.875, 31.9375));
        for (var bounds : List.of(single, alongX, alongZ)) {
            for (var side : List.of(Direction.UP, Direction.DOWN)) {
                var center = ContainerFaceGeometry.face(bounds, side).crystalCenter();
                assertEquals((bounds.minX + bounds.maxX) / 2, center.x, 1e-9, side + " X midpoint");
                assertEquals((bounds.minZ + bounds.maxZ) / 2, center.z, 1e-9, side + " Z midpoint");
                assertEquals(side == Direction.UP ? bounds.maxY + .011 : bounds.minY - .011,
                        center.y, 1e-9, side + " unchanged outward offset");
            }
        }
    }

    @Test void sideCrystalsKeepTheirRaisedPlacementAndOutwardOffset() {
        double y = CHEST.minY + CHEST.getYsize() * .67;
        assertCrystal(Direction.NORTH, 11, y, CHEST.minZ - .011);
        assertCrystal(Direction.SOUTH, 11, y, CHEST.maxZ + .011);
        assertCrystal(Direction.WEST, CHEST.minX - .011, y, 30.5);
        assertCrystal(Direction.EAST, CHEST.maxX + .011, y, 30.5);
    }

    private static void assertCrystal(Direction side, double x, double y, double z) {
        var center = ContainerFaceGeometry.face(CHEST, side).crystalCenter();
        assertEquals(x, center.x, 1e-9, side + " X");
        assertEquals(y, center.y, 1e-9, side + " Y");
        assertEquals(z, center.z, 1e-9, side + " Z");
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
        assertTrue(ContainerFaceGeometry.fullyCovered(face, Direction.UP,
                new AABB(10, 20.875, 30, 12, 21.875, 31)));
        assertTrue(ContainerFaceGeometry.fullyCovered(face, Direction.DOWN,
                new AABB(10, 19, 30, 12, 20, 31)));
        assertFalse(ContainerFaceGeometry.fullyCovered(face, Direction.UP,
                new AABB(10, 20.875, 30, 11, 21.875, 31)));
        assertFalse(ContainerFaceGeometry.fullyCovered(face, Direction.DOWN,
                new AABB(11, 19, 30, 12, 20, 31)));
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

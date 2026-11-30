package dev.stashroute.map;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MapProjectionTest {
    @Test void convertsScaledMouseToPixelThenUsesTheMapCamera() {
        // GUI y=51 becomes framebuffer y=204; the floor-centre is 200, so z=20+(204-200)/2.
        assertEquals(new RegionGeometry.Corner(-4, 22), MapProjection.pick(100, 51, 200, 100, 801, 401, -3.1, 20, 2));
        assertEquals(new RegionGeometry.Corner(8, 0), MapProjection.pick(102, 50, 200, 100, 800, 400, 0, 0, 1));
    }

    @Test void rejectsClippedOrInvalidProjectionsRatherThanUsingOldCursorData() {
        assertNull(MapProjection.pick(200, 50, 200, 100, 800, 400, 0, 0, 1));
        assertNull(MapProjection.pick(1, 50, 200, 100, 800, 400, 0, 0, 0));
        assertNull(MapProjection.pick(1, 50, 200, 100, 800, 400, Double.NaN, 0, 1));
        assertNull(MapProjection.pick(100, 50, 200, 100, 800, 400, 30_000_000, 0, 1));
    }
}

package dev.stashroute.map;

import dev.stashroute.storage.Region;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class RegionGeometryTest {
    @Test
    void acceptsSignedCoordinatesNormalizesEachAxisAndPreservesId() {
        Region region = RegionGeometry.parse("kept", "  库房 A  ", "12", " -36 ", "-5", "+20");
        assertEquals(new Region("kept", "库房 A", -5, -36, 12, 20), region);
        assertTrue(region.contains(new BlockPos(-5, 0, 20)));
        assertTrue(region.contains(new BlockPos(12, 200, -36)));
        assertFalse(region.contains(new BlockPos(13, 0, -36)));
    }

    @Test
    void rejectsMissingAndOutOfRangeCoordinatesAndInvalidNames() {
        assertThrows(IllegalArgumentException.class, () -> RegionGeometry.parse("a", " ", "0", "0", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> RegionGeometry.parse("a", "a\nb", "0", "0", "0", "0"));
        assertThrows(IllegalArgumentException.class, () -> RegionGeometry.parse("a", "x".repeat(65), "0", "0", "0", "0"));
        for (String value : List.of("", "-", "12.5", "-30000001", "30000000", "2147483648")) {
            assertThrows(IllegalArgumentException.class, () -> RegionGeometry.parse("a", "A", value, "0", "0", "0"), value);
        }
    }

    @Test
    void inclusiveOverlapRequiresSharingABlockOnBothAxes() {
        Region origin = new Region("a", "A", -9, -4, 5, 3);
        assertTrue(RegionGeometry.overlaps(origin, new Region("b", "B", 5, 3, 9, 6)));
        assertFalse(RegionGeometry.overlaps(origin, new Region("b", "B", 6, 3, 9, 6)));
        assertFalse(RegionGeometry.overlaps(origin, new Region("b", "B", 5, 4, 9, 6)));
    }

    @Test
    void outlinesTheWholeSingleBlockEvenAtTheWorldLimit() {
        int x = 29_999_999;
        int z = -30_000_000;
        Region block = new Region("a", "A", x, z, x, z);
        assertEquals(List.of(new RegionGeometry.Edge(x, z, x + 1, z),
            new RegionGeometry.Edge(x + 1, z, x + 1, z + 1),
            new RegionGeometry.Edge(x + 1, z + 1, x, z + 1),
            new RegionGeometry.Edge(x, z + 1, x, z)), RegionGeometry.border(block));
    }
}

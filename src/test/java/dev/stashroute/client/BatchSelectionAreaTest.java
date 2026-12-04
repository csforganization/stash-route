package dev.stashroute.client;

import dev.stashroute.storage.ContainerKey;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class BatchSelectionAreaTest {
    @Test void firstSecondAndThirdClicksAreDistinctAndCornersIncludeWholeBlocks() {
        var area = new BatchSelectionArea();
        var first = new BlockPos(4, 6, 8);
        var second = new BlockPos(1, 2, 3);
        var restart = new BlockPos(-1, -2, -3);
        assertNull(area.outline());
        area.place(first);
        assertNull(area.second());
        assertEquals(new AABB(first), area.outline());
        area.place(second);
        assertEquals(first, area.first());
        assertEquals(second, area.second());
        assertEquals(new AABB(1, 2, 3, 5, 7, 9), area.outline());
        area.place(restart);
        assertEquals(restart, area.first());
        assertNull(area.second());
        assertEquals(new AABB(restart), area.outline());
        assertTrue(area.scan((x,z) -> fail("incomplete selection must not scan"), pos -> null).keys().isEmpty());
    }

    @Test void scansLoadedColumnsWithInclusiveYAndDeduplicatesBothKindsOfPairedContainer() {
        var area = new BatchSelectionArea();
        area.place(new BlockPos(17, 7, 0));
        area.place(new BlockPos(-1, 6, 0));
        var chest = new ContainerKey(new BlockPos(0, 6, 0), new BlockPos(1, 6, 0), Identifier.withDefaultNamespace("chest"));
        var barrel = new ContainerKey(new BlockPos(-1, 7, 0), new BlockPos(-1, 8, 0), Identifier.withDefaultNamespace("barrel"));
        var high = new BlockPos(0, 8, 0);
        var result = area.scan((x, z) -> switch (x) {
            case -1 -> List.of(barrel.first(), barrel.second());
            case 0 -> List.of(chest.first(), chest.second(), high);
            default -> null;
        }, pos -> {
            if (pos.equals(barrel.first())) return barrel;
            if (pos.equals(chest.first()) || pos.equals(chest.second())) return chest;
            return fail("only resolve block entities whose position is inside the cuboid");
        });
        assertEquals(Set.of(barrel, chest), result.keys());
        assertEquals(1, result.unloadedChunks());
        assertFalse(result.tooLarge());
    }

    @Test void rejectsOversizeAreasBeforeAccessingAnyChunk() {
        var area = new BatchSelectionArea();
        area.place(BlockPos.ZERO);
        area.place(new BlockPos(16 * BatchSelectionArea.MAX_CHUNK_COLUMNS, 0, 0));
        var result = area.scan((x, z) -> fail("oversized selection must not scan"), pos -> null);
        assertTrue(result.tooLarge());
        assertTrue(result.keys().isEmpty());
    }
}

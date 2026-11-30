package dev.stashroute.panel;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Region;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WarehouseScopeTest {
    private static final Region WEST = new Region("a", "West", -20, -20, 0, 0);
    private static final Region EAST = new Region("b", "East", 0, 0, 20, 20);
    private static final Identifier CHEST = Identifier.fromNamespaceAndPath("minecraft", "chest");

    @Test
    void onlyUsesLoadedPredicateWhenThereAreNoConfiguredRegions() {
        ContainerKey key = chest(-1, -1);
        WarehouseScope scope = WarehouseScope.resolve(BlockPos.ZERO, List.of(), null);
        assertEquals(WarehouseScope.Mode.LOADED, scope.mode());
        assertTrue(scope.allows(key, ignored -> true));
        assertFalse(scope.allows(key, ignored -> false));
    }

    @Test
    void outsideAllowsOnlyLoadedContainersWhollyOutsideEveryRegion() {
        List<Region> regions = List.of(WEST, EAST);
        WarehouseScope outside = WarehouseScope.resolve(new BlockPos(21, 0, 21), regions, "a");
        assertTrue(outside.active());
        assertEquals(WarehouseScope.Mode.LOADED, outside.mode());
        assertTrue(outside.allows(chest(21, 21), ignored -> true));
        assertFalse(outside.allows(chest(21, 21), ignored -> false));
        assertFalse(outside.allows(chest(-1, -1), ignored -> fail("West is excluded")));
        assertFalse(outside.allows(chest(1, 1), ignored -> fail("East is excluded")));
        ContainerKey spanning = new ContainerKey(new BlockPos(-21, 1, -1), new BlockPos(-20, 1, -1), CHEST);
        assertFalse(outside.allows(spanning, ignored -> fail("second half belongs to West")));
        assertFalse(WarehouseScope.resolve(new BlockPos(20, 0, 20), regions, "a")
                .allows(chest(21, 21), ignored -> true));
    }

    @Test
    void overlapWithoutChoiceCannotReadAnyContainer() {
        List<Region> regions = List.of(WEST, EAST);
        WarehouseScope ambiguous = WarehouseScope.resolve(BlockPos.ZERO, regions, "old");
        assertEquals(WarehouseScope.Mode.CHOOSE, ambiguous.mode());
        assertEquals(List.of(WEST, EAST), ambiguous.choices());
        assertFalse(ambiguous.allows(chest(0, 0), ignored -> fail("must choose first")));
    }

    @Test
    void choosesOnlyCurrentOverlapAndIncludesUnloadedDoubleChestByEitherHalf() {
        WarehouseScope overlap = WarehouseScope.resolve(BlockPos.ZERO, List.of(WEST, EAST), "b");
        assertEquals(EAST, overlap.region());
        assertFalse(overlap.allows(chest(-1, -1), ignored -> fail("region never checks loading")));
        ContainerKey spanning = new ContainerKey(new BlockPos(-1, 1, 0), new BlockPos(0, 1, 0), CHEST);
        assertTrue(overlap.allows(spanning, ignored -> fail("unloaded cache must be included")));

        WarehouseScope one = WarehouseScope.resolve(new BlockPos(-2, 0, -2), List.of(WEST, EAST), "b");
        assertEquals(WEST, one.region());
        assertFalse(one.allows(chest(1, 1), ignored -> true));
    }

    @Test
    void disconnectedNeverFallsBackToLoadedContainers() {
        assertEquals(WarehouseScope.Mode.INACTIVE, WarehouseScope.resolve(null, List.of(), null).mode());
    }

    private static ContainerKey chest(int x, int z) {
        return new ContainerKey(new BlockPos(x, 1, z), null, CHEST);
    }
}

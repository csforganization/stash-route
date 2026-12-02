package dev.stashroute.transfer;

import dev.stashroute.panel.WarehouseScope;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RegionScanTest {
    @Test void missingAndRefreshDifferOnlyForAlreadyScannedContainers() {
        var region = new Region("a", "A", 0, 0, 10, 10);
        var chest = Identifier.withDefaultNamespace("chest");
        var boundary = new ContainerKey(new BlockPos(-1, 64, 1), new BlockPos(0, 64, 1), chest);
        var reverse = new ContainerKey(boundary.second(), boundary.first(), chest);
        var empty = new ContainerKey(new BlockPos(10, 64, 10), null, chest);
        var outside = new ContainerKey(new BlockPos(11, 64, 10), null, chest);
        var rule = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
        var unscanned = new StoredContainer(rule, null, 0);
        var entries = new HashMap<ContainerKey, StoredContainer>();
        entries.put(boundary, unscanned);
        entries.put(reverse, unscanned);
        entries.put(empty, new StoredContainer(rule, List.of(), 123));
        entries.put(outside, unscanned);

        var selected = WarehouseScope.resolve(new BlockPos(1, 64, 1), List.of(region), null);
        var included = selected.included(entries, ignored -> false);
        assertEquals(Set.of(boundary), RegionScan.targets(included, RegionScan.Mode.MISSING));
        assertEquals(Set.of(boundary, empty), RegionScan.targets(included, RegionScan.Mode.ALL));
        var loaded = WarehouseScope.resolve(new BlockPos(20, 64, 1), List.of(region), null);
        assertEquals(Set.of(outside), RegionScan.targets(loaded.included(entries, ignored -> true), RegionScan.Mode.ALL));
        assertTrue(RegionScan.targets(loaded.included(entries, ignored -> false), RegionScan.Mode.ALL).isEmpty());
        assertTrue(RegionScan.targets(WarehouseScope.resolve(null, List.of(region), null).included(entries, ignored -> true),
                RegionScan.Mode.ALL).isEmpty());
        assertEquals(3, entries.size());
    }
}

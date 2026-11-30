package dev.stashroute.marker;

import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MarkerStatusTest {
    private static final Rule RULE = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);

    @BeforeAll
    static void initializeVanilla() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void distinguishesAnUnscannedContainerFromAScannedEmptyContainer() {
        assertEquals(MarkerStatus.UNKNOWN, MarkerStatus.from(null));
        assertEquals(MarkerStatus.UNKNOWN, MarkerStatus.from(new StoredContainer(RULE, null, 0)));
        assertEquals(MarkerStatus.EMPTY, MarkerStatus.from(scanned(ItemStack.EMPTY, ItemStack.EMPTY)));
        assertEquals(MarkerStatus.EMPTY, MarkerStatus.from(scanned()));
    }

    @Test
    void fullnessCountsOccupiedSlotsNotItemCountsOrStackCapacity() {
        assertEquals(MarkerStatus.STOCKED,
                MarkerStatus.from(scanned(new ItemStack(Items.STONE, 64), ItemStack.EMPTY)));
        assertEquals(MarkerStatus.FULL,
                MarkerStatus.from(scanned(new ItemStack(Items.STONE, 1), new ItemStack(Items.STONE, 2))));
    }

    @Test
    void statusesHaveDistinctOpaqueColors() {
        assertEquals(4, Arrays.stream(MarkerStatus.values()).mapToInt(MarkerStatus::color).distinct().count());
        for (var status : MarkerStatus.values()) assertEquals(0xff, status.color() >>> 24);
    }

    private static StoredContainer scanned(ItemStack... slots) {
        return new StoredContainer(RULE, List.of(slots), 1L);
    }
}

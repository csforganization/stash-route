package dev.stashroute.client;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class PreparationTrackerTest {
    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @Test void checklistUsesExactItemsAndDropsOnlyFulfilledRowsInRequestOrder() {
        var plain = ItemIdentity.of(new ItemStack(Items.DIAMOND));
        var custom = new ItemStack(Items.DIAMOND);
        custom.set(DataComponents.CUSTOM_NAME, Component.literal("Saved exact variant"));
        var named = ItemIdentity.of(custom);
        var emerald = ItemIdentity.of(new ItemStack(Items.EMERALD));
        var counts = new LinkedHashMap<ItemIdentity, Long>();
        counts.put(plain, 48L);
        counts.put(named, 2L);
        counts.put(emerald, 10L);
        var request = new ProjectionRequest("Checklist", counts, false, false, "bound-id");
        var rows = PreparationTracker.missing(request, Map.of(plain, 21L, emerald, 9L), Map.of(plain, 24L, emerald, 1L));
        assertEquals(List.of(new PreparationTracker.Row(plain, 48, 21, 24, 3),
                new PreparationTracker.Row(named, 2, 0, 0, 2)), rows);
    }

    @Test void countedBoxContentsArePhysicalItemsAndUnscannedIsNotEmpty() {
        var diamond = ItemIdentity.of(new ItemStack(Items.DIAMOND));
        var wanted = new ProjectionRequest("Checklist", Map.of(diamond, 10L), false, false, "bound-id");
        var box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 4))));
        var rule = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
        var unscanned = new StoredContainer(rule, null, 0);
        var scanned = new StoredContainer(rule, List.of(box, new ItemStack(Items.DIAMOND, 3)), 1);
        assertEquals(PreparationTracker.State.NOT_SCANNED, PreparationTracker.warehouseStock(wanted, List.of(unscanned)).state());
        var stock = PreparationTracker.warehouseStock(wanted, List.of(scanned, unscanned));
        assertEquals(PreparationTracker.State.PARTIAL_CACHE, stock.state());
        assertEquals(Map.of(diamond, 7L), stock.counts());
        assertEquals(PreparationTracker.State.CACHED, PreparationTracker.warehouseStock(wanted,
                List.of(new StoredContainer(rule, List.of(), 1))).state());
    }

    @Test void hudPagesLongListsAndRemainsVisibleWithNoDeficits() {
        var noDeficits = PreparationHud.fit(320, 180, 0, 0);
        assertNotNull(noDeficits);
        assertEquals(1, noDeficits.pages());
        assertEquals(128, noDeficits.y() + noDeficits.height());
        var multiple = PreparationHud.fit(320, 180, 27, 0);
        assertTrue(multiple.pages() > 1);
        assertTrue(multiple.x() > 320 / 2 && multiple.y() >= 0);
        assertEquals(314, multiple.x() + multiple.width());
        assertEquals(5, multiple.columns());
        assertEquals(10, multiple.capacity());
        assertEquals(3, multiple.pages());
        assertTrue(multiple.height() <= 75);
        assertTrue(noDeficits.height() <= 26);
        assertEquals(128, multiple.y() + multiple.height());
        assertNull(PreparationHud.fit(320, 180, 27, 260), "no room beside the slots");
        var besideMenu = PreparationHud.fit(427, 240, 27, 300);
        assertTrue(besideMenu.x() >= 300 && besideMenu.y() >= 0);
        assertEquals(232, besideMenu.y() + besideMenu.height());
    }
}

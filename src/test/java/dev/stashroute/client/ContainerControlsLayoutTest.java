package dev.stashroute.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class ContainerControlsLayoutTest {
    @Test void staysInsideTheContainerColumnEvenWhenRecipeBookMovesTheInventory() {
        var centered = ContainerControlsLayout.place(480, 270, 152, 52, 176, 82);
        var shifted = ContainerControlsLayout.place(480, 270, 229, 52, 176, 82);
        assertTrue(centered.x() >= 152 && centered.x() + centered.width() <= 328);
        assertTrue(shifted.x() >= 229 && shifted.x() + shifted.width() <= 405);
        assertEquals(77, shifted.x() - centered.x());
        assertTrue(shifted.y() + shifted.height() <= 52);
        assertEquals(20, shifted.height());
    }

    @Test void preparationHasASeparateButtonAboveTheInventoryBesideWarehouse() {
        for (int left : new int[]{76, 150}) {
            var row = ContainerControlsLayout.inventory(370, 238, left, 36, 176);
            assertTrue(row.prepare().x() >= left);
            assertTrue(row.prepare().x() + row.prepare().width() < row.warehouse().x());
            assertTrue(row.warehouse().x() + row.warehouse().width() <= left + 176);
            assertEquals(row.prepare().y(), row.warehouse().y());
            assertTrue(row.prepare().y() + row.prepare().height() < 36);
        }
    }

    @Test void compactSixRowControlDoesNotCoverACustomTitleOrClickSlots() {
        int top = 7;
        var bounds = ContainerControlsLayout.place(360, 236, 92, top, 176, 82, 128);
        assertTrue(bounds.x() >= 92 && bounds.x() + bounds.width() <= 268);
        assertTrue(bounds.y() >= top + 125, "control overlaps the title or final storage row");
        assertTrue(bounds.y() + bounds.height() <= top + 138, "control overlaps the first player slot");
    }
}

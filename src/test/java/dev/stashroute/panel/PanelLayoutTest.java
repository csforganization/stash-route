package dev.stashroute.panel;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PanelLayoutTest {
    @Test
    void stockInventoryQueueAndFooterFitMinimumGui() {
        PanelLayout layout = PanelLayout.atSize(320, 240);
        assertEquals(2, layout.stockRows());
        assertTrue(layout.queueRows() >= 3);
        assertTrue(layout.left() >= 4);
        assertTrue(layout.left() + layout.body() + 4 <= 320);
        assertTrue(layout.top() >= 4);
        assertTrue(layout.footerY() + PanelLayout.FOOTER_HEIGHT <= 240);
        assertTrue(layout.queueY() + layout.queueRows() * PanelLayout.QUEUE_ROW <= layout.queueNavY());
        assertTrue(layout.queueNavY() + 44 + 18 <= layout.footerY());
        assertTrue(layout.hotbarY() + layout.cell() < layout.footerY());
    }

    @Test
    void searchFitsAboveStockWithoutCreatingSlotHitsOnSmallScreens() {
        for (int[] size : new int[][] {{320, 240}, {240, 210}}) {
            PanelLayout layout = PanelLayout.atSize(size[0], size[1]);
            int fieldBottom = layout.searchY() + PanelLayout.SEARCH_HEIGHT;
            assertTrue(layout.searchY() >= layout.top() + 40);
            assertTrue(fieldBottom <= layout.stockY());
            assertTrue(layout.searchWidth() > 0);
            assertTrue(layout.left() + layout.searchWidth() < layout.right());
            assertTrue(layout.right() + layout.side() + 4 <= size[0]);
            assertTrue(layout.footerY() + PanelLayout.FOOTER_HEIGHT <= size[1]);
            assertTrue(layout.queueY() + layout.queueRows() * PanelLayout.QUEUE_ROW <= layout.queueNavY());
            assertEquals(-1, layout.slotAt(layout.left(), fieldBottom - 1));
            assertEquals(List.of(), layout.dragSlots(layout.left(), fieldBottom - 1,
                    layout.left() + layout.searchWidth() - 1, fieldBottom - 1));
            assertEquals(0, layout.slotAt(layout.left(), layout.stockY()));
        }
    }

    @Test
    void moreVerticalSpaceRestoresThirdStockRow() {
        PanelLayout layout = PanelLayout.atSize(480, 300);
        assertEquals(3, layout.stockRows());
        assertTrue(layout.footerY() + PanelLayout.FOOTER_HEIGHT <= 300);
    }

    @Test
    void diagonalVisitsEvenTheCellOnlyBrieflyCrossedBetweenSamples() {
        PanelLayout layout = PanelLayout.atSize(320, 240);
        int x = layout.left(), y = layout.stockY();
        assertEquals(List.of(0, 1, 10), layout.dragSlots(x + 11, y + 8, x + 25, y + 22));
        assertEquals(List.of(10, 1, 0), layout.dragSlots(x + 25, y + 22, x + 11, y + 8));
    }

    @Test
    void cornerTouchesDoNotToggleNeighborSlotsAndBoundaryLinesHaveOneSide() {
        PanelLayout layout = PanelLayout.atSize(320, 240);
        int x = layout.left(), y = layout.stockY();
        assertEquals(List.of(0, 10), layout.dragSlots(x + 10, y + 10, x + 30, y + 30));
        assertEquals(List.of(9, 10), layout.dragSlots(x + 10, y + 20, x + 30, y + 20));
        assertEquals(List.of(), layout.dragSlots(x + 10, y + 10, x + 10, y + 10));
    }

    @Test
    void fastDragCrossesTheLiveGridsAndGapsInOrder() {
        PanelLayout layout = PanelLayout.atSize(320, 240);
        int x = layout.left() + 10;
        assertEquals(List.of(0, 9, 27, 36, 45, 18), layout.dragSlots(x, 0, x, 240));
        assertEquals(18, layout.slotAt(x, layout.hotbarY()));
        assertEquals(-1, layout.slotAt(x, layout.hotbarY() - 1));
        assertEquals(-1, layout.slotAt(x, layout.stockNavY() + 1));
    }
}

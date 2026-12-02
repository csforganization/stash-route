package dev.stashroute.marker;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContainerHudLayoutTest {
    @Test
    void fitsAllDoubleChestTypesInWideViewBesideCrosshair() {
        var layout = ContainerHudLayout.fit(854, 480, 54).orElseThrow();
        assertEquals(54, layout.visible());
        assertTrue(layout.x() > 854 / 2 + 8);
        assertTrue(layout.x() + layout.width() <= 854 - 8);
        assertTrue(layout.y() + layout.height() <= 480 - 60);
    }

    @Test
    void tallStockGridKeepsOutOfCrosshairAndStatusBarsAtSmallGuiSize() {
        var layout = ContainerHudLayout.fit(320, 180, 54).orElseThrow();
        assertTrue(layout.visible() > 0 && layout.visible() < 54);
        assertTrue(layout.y() + layout.height() <= 180 - 60);
        assertTrue(layout.x() >= 170 || layout.y() + layout.height() <= 80);
    }

    @Test
    void checklistMovesContainerPreviewToOppositeSide() {
        var normal = ContainerHudLayout.fit(427, 240, 5).orElseThrow();
        var mirrored = ContainerHudLayout.fit(427, 240, 5, 223).orElseThrow();
        assertTrue(Math.abs(normal.width() - mirrored.width()) <= 1);
        assertEquals(normal.visible(), mirrored.visible());
        assertTrue(mirrored.x() + mirrored.width() < 427 / 2);
        var narrow = ContainerHudLayout.fit(320, 180, 5, 164).orElseThrow();
        assertTrue(narrow.x() + narrow.width() <= 164);
        assertTrue(ContainerHudLayout.fit(240, 180, 5, 124).isEmpty());
    }

    @Test
    void emptyOrUnknownCacheStillFitsHeader() {
        var layout = ContainerHudLayout.fit(320, 180, 0).orElseThrow();
        assertEquals(0, layout.visible());
        assertTrue(layout.height() >= ContainerHudLayout.HEADER);
        assertTrue(ContainerHudLayout.fit(100, 100, 54).isEmpty());
    }
}

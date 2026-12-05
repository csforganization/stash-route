package dev.stashroute.map;

import java.util.HashMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MapSafetyTest {
    @Test
    void allThreeAddOnsMustBePresentButTheirVersionsAreNotPinned() {
        var installed = new HashMap<String, String>();
        XaeroCompatibility.REQUIRED.forEach(id -> installed.put(id, "arbitrary-version"));
        assertTrue(XaeroCompatibility.matches(installed::get));
        for (var id : XaeroCompatibility.REQUIRED) {
            installed.put(id, "different-version");
            assertTrue(XaeroCompatibility.matches(installed::get), id);
            installed.remove(id);
            assertFalse(XaeroCompatibility.matches(installed::get), id);
            installed.put(id, "arbitrary-version");
        }
    }

    private interface Width { float getFloat(); }
    private interface ChangedWidth { double getFloat(); }
    private interface ExpandedWidth extends Width { float getFloat(int layer); }

    @Test void rejectChangedOrAdditionalProxyCallbacksBeforeRegistration() throws Exception {
        XaeroView.requireCallbacks(Width.class, XaeroView.callback(Width.class, "getFloat", float.class));
        assertThrows(NoSuchMethodException.class, () -> XaeroView.callback(ChangedWidth.class, "getFloat", float.class));
        assertThrows(NoSuchMethodException.class, () -> XaeroView.requireCallbacks(ExpandedWidth.class,
                XaeroView.callback(ExpandedWidth.class, "getFloat", float.class)));
    }

    @Test
    void picksTwoCornersInOrderAndFinishesWithoutReusingThem() {
        var selection = new MapSelection<String>();
        assertEquals(MapSelection.Phase.INACTIVE, selection.phase());
        selection.begin("overworld/current map");
        assertEquals(MapSelection.Phase.FIRST, selection.phase());
        assertNull(selection.pick("overworld/current map", -17, 2));
        assertEquals(MapSelection.Phase.SECOND, selection.phase());
        assertNull(selection.pick("overworld/current map", 30_000_000, 99));
        assertEquals(MapSelection.Phase.SECOND, selection.phase());
        assertEquals(new MapSelection.Corners(new RegionGeometry.Corner(-17, 2), new RegionGeometry.Corner(-22, -35)),
            selection.pick("overworld/current map", -22, -35));
        assertEquals(MapSelection.Phase.INACTIVE, selection.phase());
        assertNull(selection.pick("overworld/current map", 1, 2));
    }

    @Test
    void aDifferentOrUnverifiedViewCannotCompleteAnArmedSelection() {
        for (String otherView : new String[] { "nether/session A/map A", "overworld/session B/map A", "overworld/session A/map B", null }) {
            var selection = new MapSelection<String>();
            String openingView = "overworld/session A/map A";
            selection.begin(openingView);
            selection.pick(openingView, 20, 30);
            assertNull(selection.pick(otherView, 100, 200));
            assertEquals(MapSelection.Phase.INACTIVE, selection.phase());
            assertNull(selection.pick(openingView, 100, 200));
        }
    }
}

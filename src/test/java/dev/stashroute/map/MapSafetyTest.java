package dev.stashroute.map;

import java.util.HashMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MapSafetyTest {
    @Test
    void gameAndAllThreeModVersionsMustMatchExactly() {
        var installed = new HashMap<>(XaeroCompatibility.REQUIRED);
        assertTrue(XaeroCompatibility.matches(installed::get));
        for (var pin : XaeroCompatibility.REQUIRED.entrySet()) {
            installed.put(pin.getKey(), pin.getValue() + "-test");
            assertFalse(XaeroCompatibility.matches(installed::get), pin.getKey());
            installed.remove(pin.getKey());
            assertFalse(XaeroCompatibility.matches(installed::get), pin.getKey());
            installed.put(pin.getKey(), pin.getValue());
        }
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

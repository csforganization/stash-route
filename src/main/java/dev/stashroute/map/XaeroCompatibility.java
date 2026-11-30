package dev.stashroute.map;

import java.util.Map;
import java.util.function.Function;

/** Only the pinned game and three matching Fabric add-ons may activate this private-API bridge. */
final class XaeroCompatibility {
    static final Map<String, String> REQUIRED = Map.of(
        "minecraft", "26.2",
        "xaeroworldmap", "1.47.2",
        "xaerominimap", "26.6.2",
        "xaeroplus", "2.37.2"
    );

    private XaeroCompatibility() {}

    static boolean matches(Function<String, String> installed) {
        return REQUIRED.entrySet().stream().allMatch(pin -> pin.getValue().equals(installed.apply(pin.getKey())));
    }
}

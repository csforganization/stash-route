package dev.stashroute.map;

import java.util.Set;
import java.util.function.Function;

/** Optional Xaero bridge is enabled whenever all required add-ons are present, regardless of version. */
final class XaeroCompatibility {
    static final Set<String> REQUIRED = Set.of("xaeroworldmap", "xaerominimap", "xaeroplus");

    private XaeroCompatibility() {}

    static boolean matches(Function<String, String> installed) {
        return REQUIRED.stream().allMatch(id -> installed.apply(id) != null);
    }
}

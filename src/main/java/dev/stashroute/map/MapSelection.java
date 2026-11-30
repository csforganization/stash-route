package dev.stashroute.map;

import java.util.Objects;

/** Deliberate two-click selection. A changed or unknown view invalidates both corners. */
final class MapSelection<S> {
    enum Phase { INACTIVE, FIRST, SECOND }
    record Corners(RegionGeometry.Corner first, RegionGeometry.Corner second) {}

    private S scope;
    private RegionGeometry.Corner first;

    Phase phase() {
        if (scope == null) return Phase.INACTIVE;
        return first == null ? Phase.FIRST : Phase.SECOND;
    }

    void begin(S verifiedScope) {
        scope = Objects.requireNonNull(verifiedScope);
        first = null;
    }

    boolean validIn(S verifiedScope) {
        if (scope == null) return false;
        if (!scope.equals(verifiedScope)) {
            cancel();
            return false;
        }
        return true;
    }

    Corners pick(S verifiedScope, int x, int z) {
        if (!validIn(verifiedScope) || !RegionGeometry.isBlockCoordinate(x) || !RegionGeometry.isBlockCoordinate(z)) {
            return null;
        }
        RegionGeometry.Corner point = new RegionGeometry.Corner(x, z);
        if (first == null) {
            first = point;
            return null;
        }
        Corners corners = new Corners(first, point);
        cancel();
        return corners;
    }

    void cancel() {
        scope = null;
        first = null;
    }
}

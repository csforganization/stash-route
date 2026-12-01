package dev.stashroute.map;

import dev.stashroute.storage.Region;

import java.util.List;

/** Conversions between inclusive block-coordinate regions and line-renderer endpoints. */
final class RegionGeometry {
    // Vanilla's horizontal hard limit. An east/south edge can reach +30,000,000.
    static final int MIN_COORDINATE = -30_000_000;
    static final int MAX_COORDINATE = 29_999_999;
    static final int MAX_NAME_LENGTH = 64;

    private RegionGeometry() {}

    record Corner(int x, int z) {}
    record Edge(int x1, int z1, int x2, int z2) {}

    static boolean isBlockCoordinate(int value) {
        return value >= MIN_COORDINATE && value <= MAX_COORDINATE;
    }

    static Corner clampCorner(int x, int z) {
        return new Corner(Math.clamp(x, MIN_COORDINATE, MAX_COORDINATE),
            Math.clamp(z, MIN_COORDINATE, MAX_COORDINATE));
    }

    static Region parse(String id, String name, String x1, String z1, String x2, String z2) {
        String cleanName = name.strip();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME_LENGTH
                || cleanName.codePoints().anyMatch(Character::isISOControl)) {
            throw new InvalidRegion("invalid_name", MAX_NAME_LENGTH);
        }
        int aX = parseCoordinate("X1", x1);
        int aZ = parseCoordinate("Z1", z1);
        int bX = parseCoordinate("X2", x2);
        int bZ = parseCoordinate("Z2", z2);
        return new Region(id, cleanName, Math.min(aX, bX), Math.min(aZ, bZ),
            Math.max(aX, bX), Math.max(aZ, bZ));
    }

    private static int parseCoordinate(String field, String value) {
        int coordinate;
        try {
            coordinate = Integer.parseInt(value.strip());
        } catch (NumberFormatException ignored) {
            throw new InvalidRegion("invalid_coordinate", field);
        }
        if (!isBlockCoordinate(coordinate)) {
            throw new InvalidRegion("coordinate_range", field, MIN_COORDINATE, MAX_COORDINATE);
        }
        return coordinate;
    }

    static final class InvalidRegion extends IllegalArgumentException {
        final String key;
        final Object[] args;

        InvalidRegion(String key, Object... args) {
            super(key);
            this.key = key;
            this.args = args;
        }
    }

    static boolean overlaps(Region a, Region b) {
        return a.minX() <= b.maxX() && b.minX() <= a.maxX()
            && a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ();
    }

    /** Use outer edges of the selected block cells, not lines between block centers. */
    static List<Edge> border(Region region) {
        int west = region.minX();
        int north = region.minZ();
        int maxX = region.maxX();
        int maxZ = region.maxZ();
        if (!isBlockCoordinate(west) || !isBlockCoordinate(north)
                || !isBlockCoordinate(maxX) || !isBlockCoordinate(maxZ)
                || west > maxX || north > maxZ) {
            return List.of();
        }
        int east = maxX + 1;
        int south = maxZ + 1;
        return List.of(new Edge(west, north, east, north), new Edge(east, north, east, south),
            new Edge(east, south, west, south), new Edge(west, south, west, north));
    }
}

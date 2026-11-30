package dev.stashroute.map;

/** World Map 1.47.2 uses framebuffer pixels about an integer screen centre. */
final class MapProjection {
    private MapProjection() {}

    static RegionGeometry.Corner pick(double x, double y, int guiWidth, int guiHeight, int pixelWidth,
                                      int pixelHeight, double cameraX, double cameraZ, double scale) {
        if (guiWidth <= 0 || guiHeight <= 0 || pixelWidth <= 0 || pixelHeight <= 0
                || !(x >= 0 && x < guiWidth && y >= 0 && y < guiHeight)
                || !(scale > 0 && Double.isFinite(scale))) return null;
        int px = (int)(x * pixelWidth / guiWidth);
        int py = (int)(y * pixelHeight / guiHeight);
        double blockX = Math.floor(cameraX + (px - pixelWidth / 2) / scale);
        double blockZ = Math.floor(cameraZ + (py - pixelHeight / 2) / scale);
        if (!(blockX >= RegionGeometry.MIN_COORDINATE && blockX <= RegionGeometry.MAX_COORDINATE
                && blockZ >= RegionGeometry.MIN_COORDINATE && blockZ <= RegionGeometry.MAX_COORDINATE)) return null;
        return new RegionGeometry.Corner((int)blockX, (int)blockZ);
    }
}

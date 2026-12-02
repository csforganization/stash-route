package dev.stashroute.marker;

import java.util.Optional;

/** Bounds in scaled GUI pixels, kept to one side of the crosshair whenever possible. */
record ContainerHudLayout(int x, int y, int width, int height, int columns, int visible) {
    static final int CELL = 21;
    static final int HEADER = 53;
    static final int MARGIN = 8;
    private static final int MAX_COLUMNS = 9;
    private static final int MIN_WIDTH = 112;
    private static final int FOOTER = 13;

    static Optional<ContainerHudLayout> fit(int screenWidth, int screenHeight, int entries) {
        return fit(screenWidth, screenHeight, entries, screenWidth);
    }

    static Optional<ContainerHudLayout> fit(int screenWidth, int screenHeight, int entries, int reservedRight) {
        boolean mirror = reservedRight < screenWidth;
        int preferredX = screenWidth / 2 + 12;
        int sideSpace = mirror ? Math.min(screenWidth / 2 - 12, reservedRight) - MARGIN : screenWidth - MARGIN - preferredX;
        boolean beside = sideSpace >= MIN_WIDTH;
        if (mirror && !beside) return Optional.empty();
        int maxWidth = beside ? sideSpace : screenWidth - 2 * MARGIN;
        int width = Math.min(maxWidth, MAX_COLUMNS * CELL + 2 * MARGIN);
        int bottom = beside ? screenHeight - 60 : Math.min(screenHeight - 60, screenHeight / 2 - 12);
        int available = bottom - MARGIN;
        if (width < MIN_WIDTH || available < HEADER || entries > 0 && available < HEADER + FOOTER) {
            return Optional.empty();
        }
        int columns = Math.min(MAX_COLUMNS, (width - 2 * MARGIN) / CELL);
        int fullRows = (entries + columns - 1) / columns;
        int rows = (available - HEADER) / CELL;
        if (rows < fullRows) rows = (available - HEADER - FOOTER) / CELL;
        int usedRows = Math.min(fullRows, rows);
        int visible = Math.min(entries, usedRows * columns);
        int height = HEADER + usedRows * CELL + (visible < entries ? FOOTER : 0);
        int x = beside ? preferredX : (screenWidth - width) / 2;
        if (mirror) x = MARGIN;
        int y = beside ? Math.clamp(screenHeight / 2 - 24, MARGIN, bottom - height) : bottom - height;
        return Optional.of(new ContainerHudLayout(x, y, width, height, columns, visible));
    }
}

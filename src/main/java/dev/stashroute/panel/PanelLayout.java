package dev.stashroute.panel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Geometry of the warehouse board in scaled GUI pixels; independent of client state. */
record PanelLayout(int left, int top, int body, int right, int side, int cell, int stockRows,
                   int stockY, int stockNavY, int inventoryY, int hotbarY, int footerY,
                   int queueY, int queueRows, int queueNavY) {
    static final int COLUMNS = 9;
    static final int QUEUE_ROW = 20;
    static final int FOOTER_HEIGHT = 12;
    static final int SEARCH_HEIGHT = 18;
    private static final int SEARCH_OFFSET = 41;
    private static final int STOCK_OFFSET = SEARCH_OFFSET + SEARCH_HEIGHT + 3;
    private static final int MIN_MARGIN = 4;

    static PanelLayout atSize(int width, int height) {
        int body = Math.min(352, width - 12);
        int left = (width - body) / 2;
        int cell = Math.clamp((body - 104) / COLUMNS, 18, 20);
        // Stock navigation, inventory label, hotbar separation and footer gap total 38 pixels.
        int footerWithoutStock = STOCK_OFFSET + 38 + 4 * cell;
        int stockRows = Math.clamp((height - 2 * MIN_MARGIN - footerWithoutStock - FOOTER_HEIGHT) / cell, 1, 3);
        int boardHeight = footerWithoutStock + stockRows * cell + FOOTER_HEIGHT;
        int top = Math.max(MIN_MARGIN, (height - boardHeight) / 2);
        int right = left + COLUMNS * cell + 8;
        int side = Math.max(36, left + body - right);
        int stockY = top + STOCK_OFFSET;
        int stockNavY = stockY + stockRows * cell + 2;
        int inventoryY = stockNavY + 31;
        int hotbarY = inventoryY + 3 * cell + 3;
        int footerY = hotbarY + cell + 2;
        int queueY = top + 51;
        int queueNavY = footerY - 68;
        int queueRows = Math.max(1, (queueNavY - queueY - 2) / QUEUE_ROW);
        return new PanelLayout(left, top, body, right, side, cell, stockRows, stockY, stockNavY,
                inventoryY, hotbarY, footerY, queueY, queueRows, queueNavY);
    }

    int searchY() { return top + SEARCH_OFFSET; }

    int searchWidth() { return COLUMNS * cell; }

    int stockSlots() { return stockRows * COLUMNS; }

    /** Stock slots in display order, then live slots in their original inventory index order. */
    int slotAt(double x, double y) {
        if (!(x >= left && x < left + COLUMNS * cell)) return -1;
        int column = (int) ((x - left) / cell);
        int row = rowAt(y, stockY, stockRows);
        if (row >= 0) return row * COLUMNS + column;
        if (rowAt(y, hotbarY, 1) >= 0) return stockSlots() + column;
        row = rowAt(y, inventoryY, 3);
        return row < 0 ? -1 : stockSlots() + (row + 1) * COLUMNS + column;
    }

    private int rowAt(double y, int gridTop, int rows) {
        return y >= gridTop && y < gridTop + rows * cell ? (int) ((y - gridTop) / cell) : -1;
    }

    /** Every cell crossed by a positive-length part of the segment, in pointer travel order. */
    List<Integer> dragSlots(double x0, double y0, double x1, double y1) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || (dx == 0 && dy == 0)) return List.of();

        int stock = stockSlots();
        List<Hit> hits = new ArrayList<>();
        for (int slot = 0; slot < stock + 4 * COLUMNS; slot++) {
            int row = slot / COLUMNS;
            int x = left + (slot % COLUMNS) * cell;
            int y = row < stockRows ? stockY + row * cell
                    : row == stockRows ? hotbarY : inventoryY + (row - stockRows - 1) * cell;
            double entry = entryTime(x, y, x0, y0, dx, dy);
            if (!Double.isNaN(entry)) hits.add(new Hit(slot, entry));
        }
        hits.sort(Comparator.comparingDouble(Hit::time));
        return hits.stream().map(Hit::slot).toList();
    }

    /** Intersect the segment parameter [0, 1] with the rectangle's X and Y slab intervals. */
    private double entryTime(int x, int y, double x0, double y0, double dx, double dy) {
        double enter = 0, exit = 1;
        if (dx == 0) {
            if (x0 < x || x0 >= x + cell) return Double.NaN; // Same half-open edges as click hit testing.
        } else {
            double t0 = (x - x0) / dx;
            double t1 = (x + cell - x0) / dx;
            enter = Math.max(enter, Math.min(t0, t1));
            exit = Math.min(exit, Math.max(t0, t1));
        }
        if (dy == 0) {
            if (y0 < y || y0 >= y + cell) return Double.NaN;
        } else {
            double t0 = (y - y0) / dy;
            double t1 = (y + cell - y0) / dy;
            enter = Math.max(enter, Math.min(t0, t1));
            exit = Math.min(exit, Math.max(t0, t1));
        }
        return enter < exit ? enter : Double.NaN; // A single-point corner touch is not a visit.
    }

    private record Hit(int slot, double time) {}
}

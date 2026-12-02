package dev.stashroute.client;

import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Small read-only deficit grid, independent of the automatic transfer HUD. */
final class PreparationHud {
    private static final int CELL = 20, PAD = 4, HEADER = 24, GUTTER = 6, FOOTER = 11;
    private PreparationHud() {}

    static void draw(GuiGraphicsExtractor g, Font font, PreparationTracker.Snapshot snapshot, int requestedPage,
                     Component pageKey, int reservedLeft) {
        var rows = snapshot.rows();
        var box = fit(g.guiWidth(), g.guiHeight(), rows.size(), reservedLeft);
        if (box == null) return;
        int left = box.x(), top = box.y(), textWidth = box.width() - 2 * PAD;
        g.fill(left, top, left + box.width(), top + box.height(), 0xa9151c26);
        line(g, font, text(rows.isEmpty() ? "hud_ready" : "hud_title"), left + PAD, top + 3, textWidth,
                rows.isEmpty() ? 0xff8ddfc2 : 0xffd9e4f0);
        var state = snapshot.state();
        boolean unknown = state == PreparationTracker.State.NOT_SCANNED || state == PreparationTracker.State.PARTIAL_CACHE
                || state == PreparationTracker.State.WAREHOUSE_MISSING;
        Component scope = unknown ? text("hud_state." + state.name().toLowerCase(Locale.ROOT))
                : snapshot.warehouse().isBlank() ? text("hud_backpack") : Component.literal(snapshot.warehouse());
        line(g, font, scope, left + PAD, top + 13, textWidth, unknown ? 0xffffce82 : 0xffa9bacc);
        if (rows.isEmpty()) return;
        int page = Math.floorMod(requestedPage, box.pages());
        int first = page * box.capacity(), last = Math.min(first + box.capacity(), rows.size());
        for (int i = first; i < last; i++) {
            var row = rows.get(i);
            int position = i - first, x = left + PAD + position % box.columns() * CELL;
            int y = top + HEADER + position / box.columns() * CELL;
            g.fill(x, y, x + CELL - 1, y + CELL - 1, 0x99344355);
            g.item(row.item().stack(), x + 1, y + 1);
            ItemTileRenderer.amount(g, font, row.missing(), x + CELL - 1, y + CELL - 1, 0xffffce82);
        }
        if (box.pages() > 1) line(g, font, text("hud_pages", page + 1, box.pages(), pageKey), left + PAD,
                top + box.height() - FOOTER + 1, textWidth, 0xffa9bacc);
    }

    record Layout(int x, int y, int width, int height, int columns, int capacity, int pages) {}

    static Layout fit(int width, int height, int items, int reservedLeft) {
        boolean world = reservedLeft == 0;
        int right = width - GUTTER;
        int available = right - (world ? width / 2 + 8 : reservedLeft);
        int bottom = height - (world ? 52 : 8);
        if (available < 72 || bottom < HEADER + (items == 0 ? 0 : CELL + FOOTER) + 4) return null;
        int maxColumns = Math.min(5, (available - 2 * PAD) / CELL);
        int columns = Math.clamp(items, 1, maxColumns);
        int rowCount = items == 0 ? 0 : Math.min(2, 1 + (items - 1) / columns);
        if (bottom < HEADER + 2 * CELL + FOOTER + 4) rowCount = Math.min(rowCount, 1);
        int capacity = Math.max(1, rowCount * columns);
        int pages = items == 0 ? 1 : 1 + (items - 1) / capacity;
        int paneHeight = HEADER + rowCount * CELL + (pages > 1 ? FOOTER : 2);
        int pane = Math.max(72, columns * CELL + 2 * PAD);
        return new Layout(right - pane, bottom - paneHeight, pane, paneHeight, columns, capacity, pages);
    }

    private static void line(GuiGraphicsExtractor g, Font font, Component value, int x, int y, int width, int color) {
        String s = value.getString();
        g.text(font, font.width(s) <= width ? s : font.plainSubstrByWidth(s, width - font.width("…")) + "…", x, y, color, false);
    }

    private static Component text(String key, Object... args) { return Component.translatable("stashroute.prepare." + key, args); }
}

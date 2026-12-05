package dev.stashroute.panel;

/** Coordinates and pagination in scaled GUI pixels. The footer never scrolls with the report. */
record PreparationReportLayout(int left, int top, int width, int headerLines, int rows) {
    static final int PAD = 6, TEXT_HEIGHT = 11, ROW_HEIGHT = 18, BUTTON_HEIGHT = 18;

    static PreparationReportLayout at(int screenWidth, int screenHeight, int progressLines) {
        int width = Math.clamp(screenWidth - 8, 1, 390);
        int room = Math.max(1, screenHeight - 8);
        int headerLines = Math.clamp(progressLines, 1, Math.max(1, (room - 54 - ROW_HEIGHT) / TEXT_HEIGHT));
        int rows = Math.clamp((room - 54 - headerLines * TEXT_HEIGHT) / ROW_HEIGHT, 1, 13);
        int height = 54 + headerLines * TEXT_HEIGHT + rows * ROW_HEIGHT;
        return new PreparationReportLayout((screenWidth - width) / 2, Math.max(0, (screenHeight - height) / 2), width, headerLines, rows);
    }

    int innerWidth() { return Math.max(1, width - 2 * PAD); }
    int barY() { return top + 20 + headerLines * TEXT_HEIGHT; }
    int listY() { return barY() + 10; }
    int footerY() { return listY() + rows * ROW_HEIGHT + 2; }
    int bottom() { return footerY() + BUTTON_HEIGHT + 4; }
    int pages(int lineCount) { return lineCount == 0 ? 1 : 1 + (lineCount - 1) / rows; }
    int firstLine(int page, int lineCount) { return Math.clamp(page, 0, pages(lineCount) - 1) * rows; }
}

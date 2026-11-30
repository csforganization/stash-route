package dev.stashroute.client;

/** Keep controls in the vanilla panel column, outside both side overlays. */
final class ContainerControlsLayout {
    record Bounds(int x, int y, int width, int height) {}

    static Bounds place(int screenWidth, int screenHeight, int left, int top, int panelWidth,
                        int buttonWidth) {
        return place(screenWidth, screenHeight, left, top, panelWidth, buttonWidth, -1);
    }

    static Bounds place(int screenWidth, int screenHeight, int left, int top, int panelWidth,
                        int buttonWidth, int playerLabelY) {
        int minX = Math.clamp(left + 3, 0, screenWidth - 1);
        int maxX = Math.clamp(left + panelWidth - 3, minX + 1, screenWidth);
        int width = Math.clamp(buttonWidth, 1, maxX - minX);
        boolean above = top >= 22;
        boolean betweenRows = !above && playerLabelY >= 0;
        int height = Math.min(screenHeight, above ? 20 : betweenRows ? 12 : 14);
        // In compact chests/shulkers, the player label precedes the first player slot by
        // 11 px. Stay in that strip (to its right), not over the custom container title.
        int preferredY = above ? top - height - 2 : betweenRows ? top + playerLabelY - 2 : top + 2;
        int y = Math.clamp(preferredY, 0, screenHeight - height);
        return new Bounds(maxX - width, y, width, height);
    }

    private ContainerControlsLayout() {}
}

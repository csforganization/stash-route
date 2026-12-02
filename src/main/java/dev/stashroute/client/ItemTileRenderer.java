package dev.stashroute.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

/** Shared 16-pixel item tile decorations; the stock-only badge does not replace the primary icon. */
public final class ItemTileRenderer {
    private ItemTileRenderer() {}

    public static void stockIcon(GuiGraphicsExtractor g, ItemStack stack, ItemStack badge, int x, int y) {
        g.item(stack, x, y);
        if (badge.isEmpty()) return;
        g.nextStratum();
        g.fill(x + 9, y, x + 18, y + 9, 0xe51c2530);
        var pose = g.pose().pushMatrix();
        try {
            pose.translate(x + 10, y + 1).scale(.5f);
            g.item(badge, 0, 0);
        } finally {
            pose.popMatrix();
        }
    }

    public static void amount(GuiGraphicsExtractor g, Font font, long amount, int right, int bottom, int color) {
        if (amount <= 0) return;
        String text = Long.toString(amount);
        String[] units = {"", "k", "M", "B", "T", "P", "E"};
        for (int i = 1; font.width(text) > 19 && i < units.length; i++) {
            amount /= 1000;
            text = amount + units[i];
        }
        int width = font.width(text);
        var pose = g.pose().pushMatrix();
        try {
            pose.translate(right - 1, bottom - 8).scale(.8f);
            g.fill(-width - 2, 0, 1, 10, 0xde101820);
            g.text(font, text, -width, 0, color);
        } finally {
            pose.popMatrix();
        }
    }
}

package dev.stashroute.panel;

import dev.stashroute.storage.Region;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/** Warehouse panel translation keys and width-aware drawing helpers. */
final class PanelText {
    private PanelText() {}

    static Component text(String key, Object... args) {
        return Component.translatable("stashroute.panel." + key, args);
    }

    static String bounds(Region region) {
        return "[" + region.minX() + ", " + region.minZ() + "] – [" + region.maxX() + ", " + region.maxZ() + "]";
    }

    /** Reserve space for both corners even when two warehouses have the same long name. */
    static Component regionRow(Font font, Region region, boolean selected, int width) {
        String mark = selected ? "✓ " : "";
        String coords = bounds(region);
        if (font.width(mark + "…  " + coords) > width) coords = coords.replace(" ", "");
        int remaining = width - font.width(mark + "  " + coords);
        String name = remaining < font.width("…") ? "" : fit(font, Component.literal(region.name()), remaining) + "  ";
        return Component.literal(fit(font, Component.literal(mark + name + coords), width));
    }

    static String fit(Font font, Component component, int maximumWidth) {
        String content = component.getString();
        if (font.width(content) <= maximumWidth) return content;
        return font.plainSubstrByWidth(content, Math.max(0, maximumWidth - font.width("…"))) + "…";
    }
}

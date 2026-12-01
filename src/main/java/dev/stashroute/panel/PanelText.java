package dev.stashroute.panel;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/** Warehouse panel translation keys and width-aware drawing helpers. */
final class PanelText {
    private PanelText() {}

    static Component text(String key, Object... args) {
        return Component.translatable("stashroute.panel." + key, args);
    }

    static String fit(Font font, Component component, int maximumWidth) {
        String content = component.getString();
        if (font.width(content) <= maximumWidth) return content;
        return font.plainSubstrByWidth(content, Math.max(0, maximumWidth - font.width("…"))) + "…";
    }
}

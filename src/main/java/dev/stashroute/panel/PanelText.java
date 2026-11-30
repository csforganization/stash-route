package dev.stashroute.panel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/** Language resources can override these keys; both English and Chinese have built-in fallbacks. */
final class PanelText {
    private PanelText() {}

    static Component text(String key, String english, String chinese, Object... args) {
        var client = Minecraft.getInstance();
        String language = client == null ? "en_us" : client.getLanguageManager().getSelected();
        return Component.translatableWithFallback("stashroute.panel." + key,
                language.startsWith("zh_") ? chinese : english, args);
    }

    static String fit(Font font, Component component, int maximumWidth) {
        String content = component.getString();
        if (font.width(content) <= maximumWidth) return content;
        return font.plainSubstrByWidth(content, Math.max(0, maximumWidth - font.width("…"))) + "…";
    }
}

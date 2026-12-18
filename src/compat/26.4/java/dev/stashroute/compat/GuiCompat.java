package dev.stashroute.compat;

import dev.stashroute.mixin.RecipeScreenLayoutAccessor;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Preserve the shared screens' draw order while 26.4 carries input on the extractor. */
public final class GuiCompat {
    private GuiCompat() {}

    public abstract static class BaseScreen extends Screen {
        protected BaseScreen(Component title) { super(title); }

        @Override public final void extractRenderState(GuiGraphicsExtractor g) {
            extractRenderState(g, g.mouseX(), g.mouseY(), g.partialTicks());
        }
        public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
            super.extractRenderState(g);
        }
    }

    public abstract static class BaseButton extends Button {
        protected BaseButton(int x, int y, int size, Component title, OnPress click) {
            super(x, y, size, size, title, click, DEFAULT_NARRATION);
        }
        @Override protected final void extractContents(GuiGraphicsExtractor g) { drawIcon(g); }
        protected abstract void drawIcon(GuiGraphicsExtractor g);
    }

    public static boolean visible(AbstractWidget widget) { return widget.isVisible(); }
    public static void setVisible(AbstractWidget widget, boolean value) { widget.setVisible(value); }

    public static boolean recipeBookCoversPanel(RecipeScreenLayoutAccessor screen) {
        var book = screen.stashroute$recipeBook();
        return book.isVisible() && book.isWidthTooNarrow();
    }

    public static void hud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, id, draw::accept);
    }
    public static void beforeExtract(Screen screen, Runnable update) {
        ScreenEvents.beforeExtract(screen).register((s, g) -> update.run());
    }
    public static void afterExtract(Screen screen, Consumer<GuiGraphicsExtractor> draw) {
        ScreenEvents.afterExtract(screen).register((s, g) -> draw.accept(g));
    }
}

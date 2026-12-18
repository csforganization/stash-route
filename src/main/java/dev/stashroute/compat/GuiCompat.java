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

/** Minecraft 26.1–26.3 passes mouse coordinates and partial ticks separately. */
public final class GuiCompat {
    private GuiCompat() {}

    public abstract static class BaseScreen extends Screen {
        protected BaseScreen(Component title) { super(title); }
    }

    public abstract static class BaseButton extends Button {
        protected BaseButton(int x, int y, int size, Component title, OnPress click) {
            super(x, y, size, size, title, click, DEFAULT_NARRATION);
        }
        @Override protected final void extractContents(GuiGraphicsExtractor g, int x, int y, float delta) {
            drawIcon(g);
        }
        protected abstract void drawIcon(GuiGraphicsExtractor g);
    }

    public static boolean visible(AbstractWidget widget) { return widget.visible; }
    public static void setVisible(AbstractWidget widget, boolean value) { widget.visible = value; }

    public static boolean recipeBookCoversPanel(RecipeScreenLayoutAccessor screen) {
        return screen.stashroute$recipeBookCoversPanel() && screen.stashroute$recipeBook().isVisible();
    }

    public static void hud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, id, (g, delta) -> draw.accept(g));
    }
    public static void beforeExtract(Screen screen, Runnable update) {
        ScreenEvents.beforeExtract(screen).register((s, g, x, y, delta) -> update.run());
    }
    public static void afterExtract(Screen screen, Consumer<GuiGraphicsExtractor> draw) {
        ScreenEvents.afterExtract(screen).register((s, g, x, y, delta) -> draw.accept(g));
    }
}

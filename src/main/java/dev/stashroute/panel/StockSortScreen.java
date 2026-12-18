package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import static dev.stashroute.panel.PanelText.text;

/** Keyboard-accessible sorting choices, returning to the same warehouse view. */
final class StockSortScreen extends GuiCompat.BaseScreen {
    private static final int MAX_ROW = 20;
    private final WarehouseScreen owner;
    private final StockSort current;
    private int left, top, body, bottom;

    StockSortScreen(WarehouseScreen owner, StockSort current) {
        super(text("sort_title"));
        this.owner = owner;
        this.current = current;
    }

    @Override protected void init() {
        var modes = StockSort.values();
        body = Math.min(232, width - 20);
        left = (width - body) / 2;
        int row = Math.clamp((height - 50) / modes.length, 12, MAX_ROW);
        int panelHeight = 42 + modes.length * row;
        top = Math.max(4, (height - panelHeight) / 2);
        bottom = top + panelHeight;
        for (int i = 0; i < modes.length; i++) {
            StockSort mode = modes[i];
            var label = mode == current ? text("sort_selected", mode.label()) : mode.label();
            var choice = addRenderableWidget(Button.builder(label, button -> {
                if (owner.originalSession()) owner.changeStockSort(mode);
                onClose();
            }).bounds(left + 8, top + 21 + i * row, body - 16, row - 2).build());
            if (mode == current) setInitialFocus(choice);
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds((width - 72) / 2, bottom - 22, 72, 18).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left, top, left + body, bottom, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 8, WarehouseScreen.INK);
        super.extractRenderState(g, x, y, delta);
    }

    @Override public void tick() { if (!owner.originalSession()) onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, owner.originalSession() ? owner : null); }
}

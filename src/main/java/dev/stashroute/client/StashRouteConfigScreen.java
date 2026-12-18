package dev.stashroute.client;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;

/** Vanilla preferences screen; changes take effect only after Save succeeds. */
public final class StashRouteConfigScreen extends GuiCompat.BaseScreen {
    private final Screen parent;
    private boolean fastTransfers, fastCrafting, returnCraftSurplus;
    private int batchLimit;
    private boolean saveFailed;
    private int top;
    private BatchSlider batchSlider;

    public StashRouteConfigScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
        copyFrom(StashRouteConfig.get());
    }

    @Override protected void init() {
        int body = Math.clamp(width - 24, 1, 305);
        int x = (width - body) / 2;
        top = Math.max(3, (height - 166) / 2);
        var fast = toggle("fast_transfers", fastTransfers, x, top + 18, body, selected -> {
            fastTransfers = selected;
            batchSlider.active = fastTransfers || fastCrafting;
        });
        batchSlider = addRenderableWidget(new BatchSlider(x, top + 41, body));
        batchSlider.active = fastTransfers || fastCrafting;
        batchSlider.setTooltip(Tooltip.create(text("batch_limit_hint")));
        toggle("fast_crafting", fastCrafting, x, top + 64, body, selected -> {
            fastCrafting = selected;
            batchSlider.active = fastTransfers || fastCrafting;
        });
        toggle("return_craft_surplus", returnCraftSurplus, x, top + 87, body, selected -> returnCraftSurplus = selected);
        addRenderableWidget(Button.builder(text("keybindings"), b ->
                ClientUi.setScreen(minecraft, new StashRouteKeyBindingsScreen(this)))
                .bounds(x, top + 113, body, 20).build());
        int small = Math.max(1, (body - 8) / 3);
        addRenderableWidget(Button.builder(text("defaults"), b -> {
            copyFrom(StashRouteConfig.DEFAULTS);
            saveFailed = false;
            rebuildWidgets();
        }).bounds(x, top + 138, small, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(x + small + 4, top + 138, small, 20).build());
        addRenderableWidget(Button.builder(text("save"), b -> {
            if (StashRouteConfig.save(new StashRouteConfig(fastTransfers, fastCrafting, returnCraftSurplus, batchLimit))) onClose();
            else saveFailed = true;
        }).bounds(x + 2 * (small + 4), top + 138, small, 20).build());
        setInitialFocus(fast);
    }

    private CycleButton<Boolean> toggle(String key, boolean value, int x, int y, int width, Consumer<Boolean> change) {
        return addRenderableWidget(CycleButton.onOffBuilder(value).withTooltip(v -> Tooltip.create(text(key + "_hint")))
                .create(x, y, width, 20, text(key), (b, selected) -> change.accept(selected)));
    }

    private void copyFrom(StashRouteConfig config) {
        fastTransfers = config.fastTransfers();
        fastCrafting = config.fastCrafting();
        returnCraftSurplus = config.returnCraftSurplus();
        batchLimit = config.batchLimit();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        super.extractRenderState(g, x, y, delta);
        g.centeredText(font, title, width / 2, top + 3, 0xFFFFFFFF);
        if (saveFailed) g.centeredText(font, text("save_failed"), width / 2, top + 162, 0xFFFFA0A0);
    }

    @Override public void onClose() { ClientUi.setScreen(minecraft, parent); }

    private static Component text(String key, Object... args) { return Component.translatable("stashroute.config." + key, args); }

    private final class BatchSlider extends AbstractSliderButton {
        private static final int RANGE = StashRouteConfig.MAX_BATCH - StashRouteConfig.MIN_BATCH;
        BatchSlider(int x, int y, int width) {
            super(x, y, width, 20, text("batch_limit", batchLimit), (double) (batchLimit - StashRouteConfig.MIN_BATCH) / RANGE);
        }
        @Override protected void updateMessage() { setMessage(text("batch_limit", encodedValue())); }
        @Override protected void applyValue() { batchLimit = encodedValue(); }
        private int encodedValue() { return StashRouteConfig.MIN_BATCH + (int) Math.round(value * RANGE); }
    }
}

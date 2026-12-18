package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** A keyboard-accessible child menu, bound to the warehouse view that opened it. */
final class PanelActionScreen extends GuiCompat.BaseScreen {
    record Option(Supplier<Component> label, BooleanSupplier enabled, Runnable action) {}

    private final WarehouseScreen owner;
    private final Component subtitle;
    private final BooleanSupplier valid;
    private final List<Option> options;
    private final List<Button> choices = new ArrayList<>();
    private int left, top, body, bottom;

    PanelActionScreen(WarehouseScreen owner, Component title, Component subtitle, BooleanSupplier valid, List<Option> options) {
        super(title);
        this.owner = owner;
        this.subtitle = subtitle;
        this.valid = valid;
        this.options = List.copyOf(options);
    }

    @Override protected void init() {
        choices.clear();
        body = Math.min(232, width - 20);
        left = (width - body) / 2;
        int panelHeight = 58 + options.size() * 22;
        top = Math.max(4, (height - panelHeight) / 2);
        bottom = top + panelHeight;
        Button first = null;
        for (int i = 0; i < options.size(); i++) {
            Option option = options.get(i);
            Button choice = addRenderableWidget(Button.builder(option.label().get(), ignored -> select(option))
                    .bounds(left + 8, top + 32 + i * 22, body - 16, 18).build());
            choice.active = option.enabled().getAsBoolean();
            choices.add(choice);
            if (first == null && choice.active) first = choice;
        }
        Button back = addRenderableWidget(Button.builder(Component.translatable("gui.back"), ignored -> onClose())
                .bounds((width - 72) / 2, bottom - 22, 72, 18).build());
        setInitialFocus(first != null ? first : back);
    }

    private void select(Option option) {
        if (!valid.getAsBoolean()) {
            onClose();
        } else if (option.enabled().getAsBoolean()) {
            option.action().run();
            if (ClientUi.screen(minecraft) == this) onClose();
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left, top, left + body, bottom, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 7, WarehouseScreen.INK);
        g.text(font, PanelText.fit(font, subtitle, body - 16), left + 8, top + 20, WarehouseScreen.MUTED, false);
        super.extractRenderState(g, x, y, delta);
    }

    @Override public void tick() {
        if (!valid.getAsBoolean()) {
            onClose();
            return;
        }
        for (int i = 0; i < choices.size(); i++) {
            Option option = options.get(i);
            Button choice = choices.get(i);
            choice.setMessage(option.label().get());
            choice.active = option.enabled().getAsBoolean();
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, owner.originalSession() ? owner : null); }
}

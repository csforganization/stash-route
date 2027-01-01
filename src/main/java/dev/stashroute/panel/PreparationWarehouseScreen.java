package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.storage.Region;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import static dev.stashroute.panel.PreparationScreen.label;

/** Chooses an existing same-dimension warehouse by stable ID; never edits its definition. */
final class PreparationWarehouseScreen extends GuiCompat.BaseScreen {
    private final PreparationScreen parent;
    private final List<Region> choices;
    private final String selected;
    private final Predicate<String> apply;
    private Component status;
    private int left, top, body, rows, page, navY;

    PreparationWarehouseScreen(PreparationScreen parent, List<Region> choices, String selected, Predicate<String> apply) {
        super(label("bind_title"));
        this.parent = parent;
        this.choices = List.copyOf(choices);
        this.selected = selected;
        this.apply = apply;
    }

    @Override protected void init() {
        body = Math.min(300, width - 24);
        left = (width - body) / 2;
        rows = Math.clamp((height - 86) / 22, 1, 8);
        top = Math.max(5, (height - rows * 22 - 78) / 2);
        navY = top + 37 + rows * 22;
        page = Math.clamp(page, 0, pages() - 1);
        // The first row clears the binding. The remaining rows use stable region IDs.
        for (int i = 0; i < rows && page * rows + i <= choices.size(); i++) {
            int index = page * rows + i;
            Region region = index == 0 ? null : choices.get(index - 1);
            String id = region == null ? "" : region.id();
            Component tooltip = region == null ? label("bind_none")
                    : Component.literal(region.name() + "\n" + PanelText.bounds(region));
            Component name = region == null ? Component.literal(selected.isEmpty() ? "✓ " : "").append(tooltip)
                    : PanelText.regionRow(font, region, id.equals(selected), body - 20);
            var row = button(name, left, top + 32 + i * 22, body,
                    () -> {
                        if (ClientUi.screen(minecraft) != this || !parent.originalSession()) return;
                        if (apply.test(id)) onClose();
                        else status = label("save_failed");
                    });
            row.setTooltip(Tooltip.create(tooltip));
        }
        button(label("prev"), left, navY, 44, () -> turn(-1)).active = page > 0;
        button(label("next"), left + body - 44, navY, 44, () -> turn(1)).active = page + 1 < pages();
        setInitialFocus(button(Component.translatable("gui.back"), Math.max(left, width / 2 - 40), navY + 20, 80, this::onClose));
    }

    private int pages() { return choices.size() / rows + 1; }
    private void turn(int delta) { page += delta; rebuildWidgets(); }
    private Button button(Component message, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(message, b -> action.run()).bounds(x, y, width, 18).build());
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, parent.originalSession() ? parent : null); }
    @Override public void tick() { if (!parent.originalSession()) onClose(); }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left - 4, top - 4, left + body + 4, navY + 40, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 4, WarehouseScreen.INK);
        g.text(font, PanelText.fit(font, status == null ? label("bind_hint") : status, body), left, top + 18,
                status == null ? WarehouseScreen.MUTED : WarehouseScreen.AMBER, false);
        g.centeredText(font, (page + 1) + "/" + pages(), width / 2, navY + 5, WarehouseScreen.MUTED);
        super.extractRenderState(g, x, y, delta);
    }
}

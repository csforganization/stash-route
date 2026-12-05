package dev.stashroute.panel;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.transfer.PreparationResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** The last task can be reopened without repeating or recovering any transaction. */
public final class PreparationReportScreen extends Screen {
    private final Screen parent;
    private final PreparationResult result;
    private final List<Component> lines;
    private List<FormattedCharSequence> wrapped = List.of();
    private int page, rows, body, left, top;
    private Button previous, next;

    public PreparationReportScreen(Screen parent, PreparationResult result) {
        super(PreparationScreen.label("report"));
        this.parent = parent;
        this.result = result;
        var list = new ArrayList<Component>();
        list.add(summary(result));
        switch (result.issue()) {
            case RETURN_FAILED, STOPPED -> list.add(Component.translatable("stashroute.reason."
                    + result.cause().name().toLowerCase(Locale.ROOT)));
            case STOCK, EMPTY_BOXES -> list.add(PreparationScreen.label("cache_hint"));
            default -> { }
        }
        if (result.recovery()) list.add(Component.translatable("stashroute.recovery"));
        list.add(PreparationScreen.label("outstanding"));
        if (result.outstanding().isEmpty()) list.add(PreparationScreen.label("none"));
        result.outstanding().forEach((key, amount) -> list.add(itemLine(key, amount)));
        if (!result.surplusStored().isEmpty()) {
            list.add(PreparationScreen.label("surplus_stored"));
            result.surplusStored().forEach((key, amount) -> list.add(itemLine(key, amount)));
        }
        if (!result.surplusCarried().isEmpty()) {
            list.add(PreparationScreen.label("surplus_carried"));
            result.surplusCarried().forEach((key, amount) -> list.add(itemLine(key, amount)));
        }
        if (result.surplusUncertain()) list.add(PreparationScreen.label("surplus_uncertain"));
        if (result.surplusCause() != dev.stashroute.transfer.TransferController.Reason.NONE) {
            list.add(PreparationScreen.label("surplus_reason", Component.translatable("stashroute.reason."
                    + result.surplusCause().name().toLowerCase(Locale.ROOT))));
        }
        if (!result.carried().isEmpty()) {
            list.add(PreparationScreen.label("carried"));
            result.carried().forEach((key, amount) -> list.add(itemLine(key, amount)));
        }
        if (result.request().craft()) {
            list.add(PreparationScreen.label("raw"));
            if (result.missingRaw().isEmpty()) list.add(PreparationScreen.label("no_raw_confirmed"));
            result.missingRaw().forEach((key, amount) -> list.add(itemLine(key, amount)));
            list.add(PreparationScreen.label("stack"));
            if (result.crafting().isEmpty()) list.add(PreparationScreen.label("none"));
            for (int i = 0; i < result.crafting().size(); i++) {
                var step = result.crafting().get(i);
                var deps = step.requires().stream().map(id -> "#" + (id + 1)).collect(Collectors.joining(", "));
                var status = PreparationScreen.label("step." + step.state().name().toLowerCase(Locale.ROOT));
                list.add(PreparationScreen.label("step_detail", i + 1, step.output().stack().getHoverName(),
                        step.yield() * step.runs(), status, step.confirmed(), step.runs()));
                if (!deps.isEmpty()) list.add(PreparationScreen.label("requires", deps));
            }
        }
        lines = List.copyOf(list);
    }

    public static Component summary(PreparationResult value) {
        return PreparationScreen.label("result." + value.issue().name().toLowerCase(Locale.ROOT),
                value.stored().values().stream().mapToLong(Long::longValue).sum(),
                value.request().targets().values().stream().mapToLong(Long::longValue).sum());
    }

    private static Component itemLine(ItemIdentity item, long count) {
        return Component.literal("  ").append(item.stack().getHoverName()).append(" ×" + count);
    }

    @Override protected void init() {
        body = Math.min(width - 16, 360);
        left = (width - body) / 2;
        wrapped = lines.stream().flatMap(line -> font.split(line, Math.max(1, body - 16)).stream()).toList();
        rows = Math.clamp((height - 86) / 14, 1, 13);
        top = Math.max(4, (height - 72 - rows * 14) / 2);
        int footer = top + 38 + rows * 14;
        previous = button(PreparationScreen.label("prev"), left + 8, footer, 46, () -> page(-1));
        next = button(PreparationScreen.label("next"), left + body - 54, footer, 46, () -> page(1));
        var back = button(Component.translatable("gui.back"), width / 2 - 38, footer + 22, 76, this::onClose);
        page(0);
        setInitialFocus(back);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, parent); }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        int footer = top + 38 + rows * 14;
        g.fill(left, top, left + body, footer + 44, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 7, WarehouseScreen.INK);
        line(g, Component.literal(result.request().name()), top + 22, WarehouseScreen.MUTED);
        for (int row = 0; row < rows && page * rows + row < wrapped.size(); row++) {
            var value = wrapped.get(page * rows + row);
            g.text(font, value, left + 8, top + 37 + row * 14, WarehouseScreen.INK, false);
        }
        g.centeredText(font, (page + 1) + " / " + pages(), width / 2, footer + 5, WarehouseScreen.MUTED);
        super.extractRenderState(g, x, y, delta);
    }

    private void line(GuiGraphicsExtractor g, Component value, int y, int color) {
        g.text(font, PanelText.fit(font, value, body - 16), left + 8, y, color, false);
    }
    private Button button(Component message, int x, int y, int w, Runnable onPress) {
        return addRenderableWidget(Button.builder(message, b -> onPress.run()).bounds(x, y, w, 18).build());
    }
    private int pages() { return Math.max(1, (wrapped.size() + rows - 1) / rows); }
    private void page(int shift) {
        page = Math.clamp(page + shift, 0, pages() - 1);
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }
}

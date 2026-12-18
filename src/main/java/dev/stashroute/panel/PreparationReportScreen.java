package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.transfer.PreparationResult;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** A read-only receipt. Opening it never retries the job or touches an inventory. */
public final class PreparationReportScreen extends GuiCompat.BaseScreen {
    private static final int WELL = 0xff151d27, SECTION = 0xff304556, RED = 0xffffa39d, BLUE = 0xffaad9ff;
    private final Screen parent;
    private final PreparationResult result;
    private final PreparationReportModel model;
    private record Line(FormattedCharSequence text, PreparationReportModel.Tone tone, ItemStack icon, int indent) {}
    private List<Line> lines = List.of();
    private List<FormattedCharSequence> progress = List.of();
    private PreparationReportLayout layout;
    private int page;
    private Button previous, next;

    public PreparationReportScreen(Screen parent, PreparationResult result) {
        super(PreparationScreen.label("report"));
        this.parent = parent;
        this.result = result;
        this.model = PreparationReportModel.from(result);
    }

    /** Also used by existing notifications and callers. */
    public static Component summary(PreparationResult value) { return PreparationMessages.summary(value); }

    @Override protected void init() {
        int textWidth = PreparationReportLayout.at(width, height, 1).innerWidth();
        var progressLabel = PreparationScreen.label("report_progress", model.returned().toString(), model.requested().toString());
        progress = font.split(progressLabel, textWidth);
        layout = PreparationReportLayout.at(width, height, progress.size());
        var wrapped = new ArrayList<Line>();
        for (var entry : model.entries()) {
            int indent = entry.icon().isEmpty() ? 6 : 24;
            var parts = font.split(entry.text(), Math.max(1, textWidth - indent - 4));
            for (int i = 0; i < parts.size(); i++) {
                wrapped.add(new Line(parts.get(i), entry.tone(), i == 0 ? entry.icon() : ItemStack.EMPTY, indent));
            }
        }
        // If the progress caption alone would starve the pager on a tiny window, continue it here.
        for (int i = progress.size() - 1; i >= layout.headerLines(); i--) {
            wrapped.add(0, new Line(progress.get(i), PreparationReportModel.Tone.NOTE, ItemStack.EMPTY, 0));
        }
        lines = List.copyOf(wrapped);
        int x = layout.left() + PreparationReportLayout.PAD, y = layout.footerY();
        int gap = 3, side = Math.max(1, Math.min(80, (textWidth - gap * 2) / 3));
        previous = button(PreparationScreen.label("prev"), x, y, side, () -> page(-1));
        next = button(PreparationScreen.label("next"), x + textWidth - side, y, side, () -> page(1));
        var back = button(Component.translatable("gui.back"), x + side + gap, y,
                Math.max(1, textWidth - 2 * (side + gap)), this::onClose);
        page(0);
        setInitialFocus(back);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, parent); }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int left = layout.left(), top = layout.top(), x = left + PreparationReportLayout.PAD, w = layout.innerWidth();
        int color = result.issue() == PreparationResult.Issue.COMPLETE ? WarehouseScreen.WITHDRAW : WarehouseScreen.AMBER;
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left, top, left + layout.width(), layout.bottom(), WarehouseScreen.SURFACE);
        g.fill(left, top, left + layout.width(), top + 2, color);
        String pageNumber = (page + 1) + " / " + layout.pages(lines.size());
        int pw = font.width(pageNumber);
        g.text(font, PanelText.fit(font, title, Math.max(1, w - pw - 6)), x, top + 6, WarehouseScreen.INK, false);
        g.text(font, pageNumber, x + w - pw, top + 6, WarehouseScreen.MUTED, false);
        for (int i = 0; i < Math.min(progress.size(), layout.headerLines()); i++) {
            g.text(font, progress.get(i), x, top + 18 + i * PreparationReportLayout.TEXT_HEIGHT, WarehouseScreen.INK, false);
        }
        int barY = layout.barY();
        g.fill(x, barY, x + w, barY + 4, WELL);
        int filled = model.filledPixels(w);
        if (filled > 0) g.fill(x, barY, x + filled, barY + 4, color);
        int first = layout.firstLine(page, lines.size());
        for (int i = 0; i < layout.rows() && first + i < lines.size(); i++) {
            drawLine(g, lines.get(first + i), x, layout.listY() + i * PreparationReportLayout.ROW_HEIGHT, w);
        }
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void drawLine(GuiGraphicsExtractor g, Line line, int x, int y, int w) {
        int foreground = switch (line.tone()) {
            case SUCCESS -> WarehouseScreen.WITHDRAW;
            case FAILURE -> RED;
            case WARNING -> WarehouseScreen.AMBER;
            case ADVICE -> BLUE;
            case NOTE -> WarehouseScreen.MUTED;
            default -> WarehouseScreen.INK;
        };
        int background = switch (line.tone()) {
            case SECTION -> SECTION;
            case FAILURE -> 0xff402a30;
            case ADVICE -> 0xff263b49;
            default -> WELL;
        };
        g.fill(x, y, x + w, y + PreparationReportLayout.ROW_HEIGHT - 1, background);
        if (line.indent() != 0) g.fill(x, y, x + 2, y + PreparationReportLayout.ROW_HEIGHT - 1, foreground);
        if (!line.icon().isEmpty()) g.item(line.icon(), x + 4, y + 1);
        g.text(font, line.text(), x + line.indent(), y + 5, foreground, false);
    }

    private Button button(Component message, int x, int y, int w, Runnable onPress) {
        return addRenderableWidget(Button.builder(message, b -> onPress.run())
                .bounds(x, y, w, PreparationReportLayout.BUTTON_HEIGHT).build());
    }
    private void page(int shift) {
        page = Math.clamp(page + shift, 0, layout.pages(lines.size()) - 1);
        previous.active = page > 0;
        next.active = page + 1 < layout.pages(lines.size());
    }
}

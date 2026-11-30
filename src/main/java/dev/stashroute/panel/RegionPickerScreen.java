package dev.stashroute.panel;

import dev.stashroute.storage.Region;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static dev.stashroute.panel.PanelText.text;

/** A paged, keyboard-operable choice when multiple configured regions contain the player. */
final class RegionPickerScreen extends Screen {
    private final WarehouseScreen owner;
    private final List<Region> choices;
    private final Region selected;
    private final Predicate<String> pick;
    private int left, top, body, size, page, pageCount, navY;
    private boolean stale;

    RegionPickerScreen(WarehouseScreen owner, List<Region> choices, Region selected, Predicate<String> pick) {
        super(text("pick_title", "Choose the active warehouse", "选择当前仓库"));
        this.owner = owner;
        this.choices = choices.stream().sorted(Comparator.comparing(Region::name)
                .thenComparing(Region::id)).toList();
        this.selected = selected;
        this.pick = pick;
    }

    @Override protected void init() {
        body = Math.min(304, width - 24);
        left = (width - body) / 2;
        size = Math.clamp((height - 81) / 23, 1, 6);
        pageCount = Math.max(1, (choices.size() - 1) / size + 1);
        page = Math.clamp(page, 0, pageCount - 1);
        top = Math.max(4, (height - 70 - size * 23) / 2);
        navY = top + 35 + size * 23;
        for (int i = 0; i < size && page * size + i < choices.size(); i++) {
            Region region = choices.get(page * size + i);
            String coords = "[" + region.minX() + ", " + region.minZ() + "] – [" + region.maxX() + ", " + region.maxZ() + "]";
            String name = (region.equals(selected) ? "✓ " : "") + region.name();
            String summary = font.plainSubstrByWidth(name, Math.max(0, body - font.width(coords) - 18)) + "   " + coords;
            Button row = button(Component.literal(summary), left, top + 29 + i * 23, body, () -> {
                if (pick.test(region.id())) onClose();
                else stale = true;
            });
            row.setTooltip(Tooltip.create(Component.literal(region.name() + "\n" + coords)));
        }
        button(Component.literal("‹"), left, navY, 24, () -> changePage(-1)).active = page > 0;
        button(Component.literal("›"), left + body - 24, navY, 24, () -> changePage(1)).active = page + 1 < pageCount;
        button(Component.translatable("gui.back"), left + (body - 76) / 2, navY + 24, 76, this::onClose);
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void changePage(int delta) {
        page += delta;
        rebuildWidgets();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left - 7, top - 4, left + body + 7, navY + 50, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 2, WarehouseScreen.INK);
        g.centeredText(font, PanelText.fit(font, stale
                        ? text("pick_stale", "Regions changed; return and choose again.", "仓库范围已变化，请返回并重新选择。")
                        : text("pick_containing", "Only regions containing the player are shown.", "只显示玩家当前所在的仓库区域。"), body),
                width / 2, top + 15, stale ? WarehouseScreen.AMBER : WarehouseScreen.MUTED);
        g.centeredText(font, (page + 1) + " / " + pageCount, width / 2, navY + 6, WarehouseScreen.MUTED);
        super.extractRenderState(g, x, y, delta);
    }

    @Override public void tick() { if (!owner.originalSession()) onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.gui.setScreen(owner.originalSession() ? owner : null); }
}

package dev.stashroute.client;

import dev.stashroute.compat.GuiCompat;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** A client-only rule editor. It never writes to the open menu or the world. */
final class ClassificationScreen extends GuiCompat.BaseScreen {
    private final Screen parent;
    private final ContainerKey key;
    private final BooleanSupplier isCurrent;
    private final BooleanSupplier canRemove;
    private final Runnable onRemove;
    private final BiConsumer<Rule, Boolean> onSave;
    private final Supplier<StoredContainer> currentEntry;
    private final RuleItemCatalog catalog;
    private final Map<Identifier, CreativeCategoryCatalog.Entry> categoryEntries = new LinkedHashMap<>();
    private final Set<Identifier> selectedCategoryIds = new HashSet<>();
    private final PickerState itemPicker = new PickerState();
    private final PickerState categoryPicker = new PickerState();
    private Rule.Mode mode = Rule.Mode.BLACKLIST;
    private int size = 64;
    private boolean confirmRemove;
    private Component notice;
    private int left, top, body;
    private ItemGrid grid;
    private List<PickerEntry> results = List.of();
    // Click the same ID that was actually drawn, not an entry that moved after a search/page change.
    private List<PickerEntry> painted = List.of();
    private Button previous, next, showSelection;

    ClassificationScreen(AbstractContainerScreen<?> parent, WarehouseStore.Bucket bucket, ContainerKey key,
                          BooleanSupplier isCurrent, Runnable saveCurrentSnapshot, CreativeCategoryCatalog categories) {
        this(parent, key, () -> bucket.entry(key), isCurrent, categories, (rule, area) -> {
            bucket.classify(key, rule);
            saveCurrentSnapshot.run();
        }, () -> bucket.unclassify(key), () -> bucket.entry(key) != null);
    }

    ClassificationScreen(Screen parent, BooleanSupplier isCurrent, CreativeCategoryCatalog categories, BiConsumer<Rule, Boolean> onSave) {
        this(parent, null, () -> null, isCurrent, categories, onSave, () -> {}, () -> false);
    }

    private ClassificationScreen(Screen parent, ContainerKey key, Supplier<StoredContainer> currentEntry, BooleanSupplier isCurrent,
                                 CreativeCategoryCatalog categories, BiConsumer<Rule, Boolean> onSave, Runnable onRemove,
                                 BooleanSupplier canRemove) {
        super(Component.translatable(key == null ? "stashroute.batch.rule_title" : "stashroute.classify.title"));
        this.parent = parent;
        this.key = key;
        this.isCurrent = isCurrent;
        this.onSave = onSave;
        this.onRemove = onRemove;
        this.canRemove = canRemove;
        this.currentEntry = currentEntry;
        StoredContainer entry = currentEntry.get();
        categories.entries().forEach(category -> categoryEntries.putIfAbsent(category.id(), category));
        if (entry != null) {
            mode = entry.rule().mode();
            size = entry.rule().maxStackSize() > 0 ? entry.rule().maxStackSize() : 64;
            if (pickingCategories()) selectedCategoryIds.addAll(entry.rule().ids());
        }
        catalog = new RuleItemCatalog(entry != null && (mode == Rule.Mode.WHITELIST || mode == Rule.Mode.BLACKLIST)
                ? entry.rule().ids() : Set.of());
    }

    @Override protected void init() {
        grid = !confirmRemove && mode != Rule.Mode.STACK_SIZE ? ItemGrid.fit(width, height, pickingCategories()) : null;
        body = grid == null ? Math.clamp(width - 16, 72, 316) : grid.body();
        left = grid == null ? (width - body) / 2 : grid.left();
        top = grid == null ? Math.max(4, (height - 143) / 2) : grid.top();
        painted = List.of();
        int half = (body - 5) / 2;
        if (confirmRemove) {
            addRenderableWidget(Button.builder(Component.translatable("stashroute.classify.remove"), b -> remove())
                    .bounds(left, top + 75, half, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> cancelRemoval())
                    .bounds(left + half + 5, top + 75, half, 20).build());
            return;
        }
        addRenderableWidget(Button.builder(Component.translatable("stashroute.rule." + mode.name().toLowerCase(Locale.ROOT)), b -> {
            mode = Rule.Mode.values()[(mode.ordinal() + 1) % Rule.Mode.values().length];
            notice = null;
            rebuildWidgets();
        }).bounds(left, top + 28, body, 20).build());
        if (grid == null) {
            int third = (body - 10) / 3;
            int[] sizes = {64, 16, 1};
            for (int i = 0; i < sizes.length; i++) {
                int candidate = sizes[i];
                Button button = Button.builder(Component.literal((size == candidate ? "✓ " : "") + candidate), b -> {
                    size = candidate;
                    rebuildWidgets();
                }).bounds(left + i * (third + 5), top + 55, third, 20).build();
                addRenderableWidget(button);
            }
        } else {
            initPicker();
        }
        int third = (body - 10) / 3;
        int actionY = grid == null ? top + 114 : grid.actionY();
        if (key == null) {
            addRenderableWidget(Button.builder(Component.translatable("stashroute.batch.begin"), b -> save(false))
                    .bounds(left, actionY, third, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("stashroute.batch.begin_area"), b -> save(true))
                    .bounds(left + third + 5, actionY, third, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                    .bounds(left + (third + 5) * 2, actionY, third, 20).build());
            return;
        }
        addRenderableWidget(Button.builder(Component.translatable("stashroute.classify.save"), b -> save(false))
                .bounds(left, actionY, third, 20).build());
        Button unclassify = Button.builder(Component.translatable("stashroute.classify.unclassify"), b -> {
            confirmRemove = true;
            notice = null;
            rebuildWidgets();
        }).bounds(left + third + 5, actionY, third, 20).build();
        unclassify.active = canRemove.getAsBoolean();
        unclassify.setTooltip(Tooltip.create(Component.translatable("stashroute.classify.unclassify_tip")));
        addRenderableWidget(unclassify);
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(left + (third + 5) * 2, actionY, third, 20).build());
    }

    private boolean pickingCategories() { return mode == Rule.Mode.CATEGORY; }
    private PickerState picker() { return pickingCategories() ? categoryPicker : itemPicker; }

    private void initPicker() {
        boolean category = pickingCategories();
        if (!category) {
            // The item registry is authoritative. Component variants share one ID.
            catalog.index(BuiltInRegistries.ITEM.listElements().map(holder -> new ItemStack(holder.value())));
        }
        PickerState state = picker();
        int toggleWidth = Math.min(122, body / 2);
        Component searchLabel = Component.translatable(category ? "stashroute.classify.category_search" : "stashroute.classify.search");
        EditBox search = new EditBox(font, left, top + 53, body - toggleWidth - 4, 20, searchLabel);
        search.setMaxLength(256);
        search.setHint(searchLabel);
        search.setValue(state.query);
        addRenderableWidget(search);
        setInitialFocus(search);
        search.setResponder(text -> {
            state.query = text;
            filterFromStart();
        });
        showSelection = addRenderableWidget(Button.builder(Component.empty(), b -> {
            state.selectedOnly = !state.selectedOnly;
            filterFromStart();
        }).bounds(left + body - toggleWidth, top + 53, toggleWidth, 20).build());
        previous = addRenderableWidget(Button.builder(Component.literal("‹"), b -> turnPage(-1))
                .bounds(left, grid.navigationY(), 22, 18).build());
        next = addRenderableWidget(Button.builder(Component.literal("›"), b -> turnPage(1))
                .bounds(left + body - 22, grid.navigationY(), 22, 18).build());
        refreshResults();
    }

    private void filterFromStart() {
        picker().page = 0;
        notice = null;
        refreshResults();
    }

    private void refreshResults() {
        PickerState state = picker();
        results = pickingCategories() ? searchCategories(state) : catalog.search(state.query, state.selectedOnly).stream()
                .map(entry -> new PickerEntry(entry.id(), entry.icon(), Component.empty(), -1)).toList();
        painted = List.of();
        syncPage();
    }

    private List<PickerEntry> searchCategories(PickerState state) {
        var search = new SearchQuery(state.query);
        List<PickerEntry> matches = new ArrayList<>();
        // Missing saved categories are shown first in both views. They can be removed, not added back.
        selectedCategoryIds.stream().filter(id -> !categoryEntries.containsKey(id)).sorted().forEach(id -> {
            var label = Component.translatable("stashroute.classify.unavailable_category", id.toString());
            if (search.matches(id.toString(), label.getString())) matches.add(new PickerEntry(id, ItemStack.EMPTY, label, -1));
        });
        for (var category : categoryEntries.values()) {
            if ((!state.selectedOnly || selectedCategoryIds.contains(category.id())) &&
                    search.matches(category.id().toString(), category.name().getString())) {
                matches.add(new PickerEntry(category.id(), category.icon(), category.name(), category.itemCount()));
            }
        }
        return matches;
    }

    private int pageCount() {
        return results.isEmpty() ? 1 : (results.size() - 1) / grid.slots() + 1;
    }

    private void syncPage() {
        PickerState state = picker();
        int lastPage = pageCount() - 1;
        state.page = Math.clamp(state.page, 0, lastPage);
        previous.active = state.page > 0;
        next.active = state.page < lastPage;
        boolean category = pickingCategories();
        showSelection.setMessage(state.selectedOnly ? Component.translatable("stashroute.classify.show_all")
                : Component.translatable(category ? "stashroute.classify.category_selected" : "stashroute.classify.show_selected",
                        category ? selectedCategoryIds.size() : catalog.selectionSize()));
    }

    private void turnPage(int direction) {
        PickerState state = picker();
        int before = state.page;
        state.page += direction;
        syncPage();
        if (state.page != before) painted = List.of();
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int slot = grid == null ? -1 : grid.slotAt(event.x(), event.y());
        if (slot >= 0 && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (slot < painted.size() && canEdit()) {
                Identifier id = painted.get(slot).id();
                notice = null;
                if (pickingCategories()) {
                    if (!selectedCategoryIds.remove(id) && categoryEntries.containsKey(id)) selectedCategoryIds.add(id);
                    refreshResults();
                } else {
                    catalog.toggle(id);
                    if (itemPicker.selectedOnly) refreshResults();
                    else syncPage();
                }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (grid != null && grid.slotAt(x, y) >= 0 && vertical != 0) {
            turnPage(vertical > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float ticks) {
        g.fill(0, 0, width, height, 0xD0141921);
        g.fill(left - 4, top - 3, left + body + 4, grid == null ? top + 140 : grid.panelBottom(), 0xFF1F2834);
        g.centeredText(font, title, width / 2, top + 4, 0xFFF2F6FB);
        PickerEntry hovered = null;
        if (confirmRemove) {
            g.centeredText(font, Component.translatable("stashroute.classify.remove_prompt"), width / 2, top + 32, 0xFFFFC384);
        } else {
            Component subtitle = key == null ? Component.translatable("stashroute.batch.rule_hint")
                    : Component.translatable("stashroute.classify.location", key.first().getX(), key.first().getY(), key.first().getZ());
            g.centeredText(font, subtitle, width / 2, top + 16, 0xFFAFBBCB);
            Component hint = Component.translatable("stashroute.classify.max_tip");
            if (grid != null) {
                hovered = drawPicker(g, x, y);
                hint = Component.translatable("stashroute.classify.pick_tip");
                if (!pickingCategories()) {
                    long unavailable = catalog.unavailableCount();
                    if (hovered != null && hovered.icon().isEmpty()) hint = unavailableItem(hovered.id());
                    else if (unavailable > 0) hint = Component.translatable("stashroute.classify.unavailable_count", unavailable);
                }
            }
            g.text(font, font.plainSubstrByWidth((notice == null ? hint : notice).getString(), body), left,
                    grid == null ? top + 81 : grid.gridBottom() + 23, notice == null ? 0xFFAFBBCB : 0xFFFFAB94);
            var status = currentEntry.get();
            Component scan = Component.translatable(key == null ? "stashroute.batch.editor_tip"
                    : status != null && status.scanned() ? "stashroute.classify.scanned" : "stashroute.classify.awaiting");
            g.text(font, font.plainSubstrByWidth(scan.getString(), body), left,
                    grid == null ? top + 97 : grid.gridBottom() + 34, 0xFFD1DEEC);
        }
        super.extractRenderState(g, x, y, ticks);
        if (hovered != null) {
            if (pickingCategories()) {
                Component tooltip = hovered.categoryItemCount() < 0 ? hovered.label()
                        : hovered.label().copy().append(" · ").append(categoryCount(hovered));
                g.setTooltipForNextFrame(font, tooltip, x, y);
            } else if (!hovered.icon().isEmpty()) {
                g.setTooltipForNextFrame(font, hovered.icon(), x, y);
            } else {
                g.setTooltipForNextFrame(font, unavailableItem(hovered.id()), x, y);
            }
        }
    }

    private static Component unavailableItem(Identifier id) {
        return Component.translatable("stashroute.classify.unavailable_item", id.toString());
    }

    private static Component categoryCount(PickerEntry entry) {
        return Component.translatable("stashroute.classify.category_count", entry.categoryItemCount());
    }

    private PickerEntry drawPicker(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        int page = picker().page;
        int first = page * grid.slots();
        painted = results.subList(first, Math.min(first + grid.slots(), results.size()));
        int hoverSlot = grid.slotAt(mouseX, mouseY);
        int cellWidth = grid.cellWidth();
        boolean category = pickingCategories();
        for (int i = 0; i < grid.slots(); i++) {
            int x = grid.x(i), y = grid.y(i);
            PickerEntry entry = i < painted.size() ? painted.get(i) : null;
            boolean selected = entry != null && (category ? selectedCategoryIds.contains(entry.id()) : catalog.isSelected(entry.id()));
            g.fill(x, y, x + cellWidth - 1, y + 19, selected ? 0xFF84DEAE : 0xFF374557);
            g.fill(x + 1, y + 1, x + cellWidth - 2, y + 18, i == hoverSlot && entry != null ? 0xFF3D5068
                    : selected ? 0xFF28463E : 0xFF121821);
            if (entry != null) {
                if (!entry.icon().isEmpty()) g.item(entry.icon(), x + 2, y + 2);
                else if (!category || entry.categoryItemCount() < 0) g.centeredText(font, "?", x + 9, y + 5, 0xFFFFC384);
                if (category) drawCategoryLabel(g, entry, x, y, cellWidth, selected);
            }
        }
        if (painted.isEmpty()) {
            g.centeredText(font, Component.translatable(category ? "stashroute.classify.no_categories" : "stashroute.classify.no_items"),
                    width / 2, grid.y(0) + 5, 0xFFD1DEEC);
        }
        g.centeredText(font, (page + 1) + " / " + pageCount(), width / 2, grid.navigationY() + 5, 0xFFAFBBCB);
        return hoverSlot >= 0 && hoverSlot < painted.size() ? painted.get(hoverSlot) : null;
    }

    private void drawCategoryLabel(GuiGraphicsExtractor g, PickerEntry entry, int x, int y, int cellWidth, boolean selected) {
        int labelX = x + 22;
        int right = x + cellWidth - 5;
        if (selected) {
            right -= font.width("✓");
            g.text(font, "✓", right, y + 5, 0xFF84DEAE);
            right -= 5;
        }
        if (entry.categoryItemCount() >= 0) {
            String count = categoryCount(entry).getString();
            int countWidth = font.width(count);
            if (right - labelX >= countWidth + 42) {
                right -= countWidth;
                g.text(font, count, right, y + 5, 0xFFAFBBCB);
                right -= 6;
            }
        }
        g.text(font, font.plainSubstrByWidth(entry.label().getString(), Math.max(0, right - labelX)), labelX, y + 5,
                entry.categoryItemCount() < 0 ? 0xFFFFC384 : 0xFFF2F6FB);
    }

    private boolean canEdit() {
        return ClientUi.screen(minecraft) == this && isCurrent.getAsBoolean()
                && (!(parent instanceof AbstractContainerScreen<?> container) || container.getMenu().getCarried().isEmpty());
    }

    private void save(boolean area) {
        if (!canEdit()) { onClose(); return; }
        Rule rule;
        if (pickingCategories()) {
            if (selectedCategoryIds.isEmpty()) {
                notice = Component.translatable("stashroute.classify.empty_category");
                return;
            }
            rule = new Rule(Rule.Mode.CATEGORY, selectedCategoryIds, 0);
        } else {
            var itemOrSizeRule = catalog.rule(mode, size);
            if (itemOrSizeRule.isEmpty()) {
                notice = Component.translatable("stashroute.classify.empty_whitelist");
                return;
            }
            rule = itemOrSizeRule.get();
        }
        onSave.accept(rule, area);
        onClose();
    }

    private void remove() {
        if (canEdit()) onRemove.run();
        onClose();
    }

    private void cancelRemoval() {
        confirmRemove = false;
        notice = null;
        rebuildWidgets();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        if (ClientUi.screen(minecraft) != this) return;
        if (confirmRemove && canEdit() && canRemove.getAsBoolean()) {
            cancelRemoval();
            return;
        }
        ClientUi.setScreen(minecraft, isCurrent.getAsBoolean() ? parent : null);
    }

    @Override public void tick() {
        if (!canEdit()) onClose();
    }

    private record PickerEntry(Identifier id, ItemStack icon, Component label, int categoryItemCount) {}

    private static final class PickerState {
        String query = "";
        boolean selectedOnly;
        int page;
    }

    record ItemGrid(int left, int top, int body, int columns, int rows) {
        private static final int CELL = 20;
        private static final int HEADER = 77;
        private static final int FOOTER = 69;

        static ItemGrid fit(int width, int height) { return fit(width, height, false); }

        static ItemGrid fit(int width, int height, boolean fullWidthRows) {
            int body = Math.clamp(width - 16, 72, 316);
            int rows = Math.clamp((height - 8 - HEADER - FOOTER) / CELL, 1, 8);
            int top = Math.max(4, (height - HEADER - rows * CELL - FOOTER) / 2);
            return new ItemGrid((width - body) / 2, top, body, fullWidthRows ? 1 : body / CELL, rows);
        }

        int slots() { return columns * rows; }
        int cellWidth() { return columns == 1 ? body : CELL; }
        private int gridLeft() { return left + (body - columns * cellWidth()) / 2; }
        int x(int slot) { return gridLeft() + slot % columns * cellWidth(); }
        int y(int slot) { return top + HEADER + slot / columns * CELL; }
        int gridBottom() { return y(slots()); }
        int navigationY() { return gridBottom() + 2; }
        int actionY() { return gridBottom() + 46; }
        int panelBottom() { return gridBottom() + FOOTER; }

        int slotAt(double x, double y) {
            int gridLeft = gridLeft(), gridTop = y(0), cellWidth = cellWidth();
            if (x < gridLeft || x >= gridLeft + columns * cellWidth || y < gridTop || y >= gridBottom()) return -1;
            return (int) ((y - gridTop) / CELL) * columns + (int) ((x - gridLeft) / cellWidth);
        }
    }
}

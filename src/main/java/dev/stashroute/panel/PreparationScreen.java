package dev.stashroute.panel;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.storage.PreparationDraftStore;
import dev.stashroute.storage.Region;
import dev.stashroute.client.ItemTileRenderer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Editable preparation draft, independent of whether portable server menus are currently available. */
public final class PreparationScreen extends Screen {
    private static final int CELL = 19;
    public record ImportResult(ProjectionRequest materials, Component failure) {}

    private final Screen parent;
    private final PreparationDraftStore.Draft draft;
    private final PreparationCatalog catalog;
    private final Path directory;
    private final Function<Path, ImportResult> loadFile;
    private final BooleanSupplier valid;
    private final Supplier<Component> unavailable;
    private final Supplier<List<Region>> warehouses;
    private final Function<ProjectionRequest, Component> start;
    private final Runnable lastReport;
    private final List<ItemButton> cells = new ArrayList<>();
    private final List<QueueButton> listRows = new ArrayList<>();
    private int category, tabPage, stockPage, queuePage, stockPageCount;
    private int left, top, body, gridWidth, right, side, columns, stockRows, queueSize, navY, bottom;
    private String query = "";
    private Component notice;
    private Button stockPrev, stockNext, listPrev, listNext, go, clear, bind;

    public PreparationScreen(Screen parent, PreparationDraftStore.Draft draft, PreparationCatalog catalog,
                             Path directory, Function<Path, ImportResult> loadFile, BooleanSupplier valid,
                             Supplier<Component> unavailable, Supplier<List<Region>> warehouses,
                             Function<ProjectionRequest, Component> start, Runnable lastReport) {
        super(label("title"));
        this.parent = parent;
        this.draft = draft;
        this.catalog = catalog;
        this.directory = directory;
        this.loadFile = loadFile;
        this.valid = valid;
        this.unavailable = unavailable;
        this.warehouses = warehouses;
        this.start = start;
        this.lastReport = lastReport;
    }

    @Override protected void init() {
        body = Math.min(398, width - 12);
        left = (width - body) / 2;
        int inner = body - 12;
        int maxCatalog = Math.max(CELL, inner - Math.min(128, inner * 2 / 5) - 8);
        columns = Math.clamp(maxCatalog / CELL, 1, 11);
        gridWidth = columns * CELL;
        right = left + 14 + gridWidth;
        side = Math.max(1, left + body - 6 - right);
        top = 4;
        bottom = Math.min(height - 4, 296);
        navY = bottom - 95;
        stockRows = Math.max(1, (bottom - top - 90) / CELL);
        int queueColumns = Math.max(1, side / CELL);
        int queueY = top + 55;
        queueSize = queueColumns * Math.max(1, (navY - queueY - 2) / CELL);
        cells.clear();
        listRows.clear();

        int backWidth = 48;
        int loadWidth = Math.min(112, Math.max(66, body / 3));
        button(Component.translatable("gui.back"), left + body - backWidth - 6, top + 4, backWidth, this::onClose);
        var load = button(label("load_file"), left + body - backWidth - loadWidth - 10, top + 4, loadWidth,
                () -> { if (originalSession()) ClientUi.setScreen(minecraft, new PreparationFileScreen(this, directory, loadFile)); });
        load.active = !draft.readOnly();
        load.setTooltip(Tooltip.create(draft.readOnly() ? label("read_only") : label("file_folder_hint", directory.toString())));
        addTabs();
        var search = new EditBox(font, left + 6, top + 51, gridWidth, 17, label("search"));
        search.setHint(label("search"));
        search.setMaxLength(256);
        search.setValue(query);
        search.setResponder(value -> { query = value; stockPage = 0; sync(); });
        addRenderableWidget(search);
        setInitialFocus(search);
        for (int n = 0; n < columns * stockRows; n++) {
            cells.add(addRenderableWidget(new ItemButton(left + 6 + n % columns * CELL,
                    top + 73 + n / columns * CELL, CELL - 1, () -> originalSession() && !draft.readOnly(), this::editAmount)));
        }
        int stockNavY = top + 74 + stockRows * CELL;
        stockPrev = button(label("prev"), left + 6, stockNavY, 39, () -> { stockPage--; sync(); });
        stockNext = button(label("next"), left + 6 + gridWidth - 39, stockNavY, 39, () -> { stockPage++; sync(); });

        bind = button(label("bind"), right, top + 24, side, this::chooseWarehouse);
        for (int n = 0; n < queueSize; n++) {
            final int row = n;
            var rowButton = new QueueButton(right + n % queueColumns * CELL, queueY + n / queueColumns * CELL, () -> editRow(row));
            listRows.add(addRenderableWidget(rowButton));
        }
        listPrev = button(label("prev"), right, navY, 39, () -> { queuePage--; sync(); });
        listNext = button(label("next"), right + side - 39, navY, 39, () -> { queuePage++; sync(); });
        var current = draft.request();
        check("single", "single_hint", navY + 20, current.singleItem(), selected -> {
            var old = draft.request();
            save(new ProjectionRequest(old.name(), old.targets(), selected, old.craft(), old.warehouseId()));
        });
        check("craft", "craft_hint", navY + 39, current.craft(), selected -> {
            var old = draft.request();
            save(new ProjectionRequest(old.name(), old.targets(), old.singleItem(), selected, old.warehouseId()));
        });
        int half = Math.max(1, (side - 4) / 2);
        clear = button(label("clear"), right, navY + 58, half, this::clearDraft);
        var history = button(label("last"), right + half + 4, navY + 58, side - half - 4, () -> {
            if (originalSession() && lastReport != null) lastReport.run();
        });
        history.active = lastReport != null;
        go = button(label("start"), right, navY + 77, side, this::startDraft);
        sync();
    }

    private void addTabs() {
        int shown = Math.max(1, (gridWidth - 38) / 20);
        int max = catalog.categories().size();
        tabPage = Math.clamp(tabPage, 0, max / shown);
        button(Component.literal("‹"), left + 6, top + 29, 17, () -> turnTabs(-1)).active = tabPage > 0;
        button(Component.literal("›"), left + 6 + gridWidth - 17, top + 29, 17, () -> turnTabs(1)).active = (tabPage + 1) * shown <= max;
        for (int n = 0; n < shown && tabPage * shown + n <= max; n++) {
            int index = tabPage * shown + n;
            var tab = index == 0 ? null : catalog.categories().get(index - 1);
            var button = addRenderableWidget(new IconButton(left + 25 + n * 20, top + 29, 19,
                    tab == null ? label("all") : tab.title(), tab == null ? Items.COMPASS.getDefaultInstance() : tab.icon(),
                    () -> { category = index; stockPage = 0; rebuildWidgets(); }));
            button.selected = category == index;
        }
    }

    private void turnTabs(int change) { tabPage += change; rebuildWidgets(); }

    private void sync() {
        var hits = catalog.search(category == 0 ? null : catalog.categories().get(category - 1), query);
        stockPageCount = pages(hits.size(), cells.size());
        stockPage = Math.clamp(stockPage, 0, stockPageCount - 1);
        for (int i = 0; i < cells.size(); i++) {
            int index = stockPage * cells.size() + i;
            cells.get(i).show(index < hits.size() ? hits.get(index) : null);
        }
        stockPrev.active = stockPage > 0;
        stockNext.active = stockPage + 1 < stockPageCount;
        var request = draft.request();
        var rows = request.targets().entrySet().stream().toList();
        queuePage = Math.clamp(queuePage, 0, pages(rows.size(), queueSize) - 1);
        for (int i = 0; i < listRows.size(); i++) {
            var button = listRows.get(i);
            int index = queuePage * queueSize + i;
            button.visible = index < rows.size();
            button.active = button.visible && !draft.readOnly();
            if (button.visible) {
                var row = rows.get(index);
                var title = row.getKey().stack().getHoverName().copy().append(" ×" + row.getValue());
                button.icon = row.getKey().stack();
                button.setMessage(title);
                button.count = row.getValue();
                button.setTooltip(Tooltip.create(title));
            }
        }
        listPrev.active = queuePage > 0;
        listNext.active = queuePage + 1 < pages(rows.size(), queueSize);
        clear.active = !rows.isEmpty() && !draft.readOnly();
        bind.active = !draft.readOnly();
        Component binding = label("bind_value", warehouseName(request.warehouseId()));
        bind.setMessage(font.width(binding) <= side - 10 ? binding : Component.literal(PanelText.fit(font, binding, side - 10)));
        bind.setTooltip(Tooltip.create(binding));
        refreshStart();
    }

    private Component warehouseName(String id) {
        if (id.isEmpty()) return label("bind_none");
        return warehouses.get().stream().filter(region -> region.id().equals(id)).map(region -> Component.literal(region.name()))
                .findFirst().map(Component.class::cast).orElseGet(() -> label("bind_missing"));
    }

    private void refreshStart() {
        Component reason = draft.readOnly() ? label("read_only") : unavailable.get();
        go.active = !draft.request().targets().isEmpty() && reason == null;
        go.setTooltip(Tooltip.create(reason != null ? reason : label("start")));
    }

    private void chooseWarehouse() {
        if (!originalSession() || draft.readOnly()) return;
        var choices = new ArrayList<PreparationWarehouseScreen.Choice>();
        choices.add(new PreparationWarehouseScreen.Choice("", label("bind_none")));
        warehouses.get().stream().sorted(java.util.Comparator.comparing(Region::name).thenComparing(Region::id))
                .forEach(region -> choices.add(new PreparationWarehouseScreen.Choice(region.id(), Component.literal(region.name()))));
        ClientUi.setScreen(minecraft, new PreparationWarehouseScreen(this, choices, draft.request().warehouseId(), id -> {
            if (!originalSession() || !id.isEmpty() && warehouses.get().stream().noneMatch(region -> region.id().equals(id))) return false;
            var old = draft.request();
            return save(new ProjectionRequest(old.name(), old.targets(), old.singleItem(), old.craft(), id));
        }));
    }

    private void editRow(int index) {
        int i = queuePage * queueSize + index;
        var targets = draft.request().targets().keySet().stream().toList();
        if (i >= 0 && i < targets.size()) editAmount(targets.get(i));
    }

    private void editAmount(ItemIdentity item) {
        if (!originalSession() || draft.readOnly()) return;
        var current = draft.request();
        long before = current.targets().getOrDefault(item, 0L);
        long max = Long.MAX_VALUE - current.targets().values().stream().mapToLong(Long::longValue).sum() + before;
        if (max == 0) { notice = label("quantity_full"); return; }
        ClientUi.setScreen(minecraft, new AmountScreen(this, label("amount_title"), item, max, before, false,
                this::originalSession, count -> setAmount(item, count), () -> setAmount(item, 0),
                () -> label(draft.readOnly() ? "read_only" : "save_failed")));
    }

    private boolean setAmount(ItemIdentity item, long count) {
        var current = draft.request();
        var targets = new LinkedHashMap<>(current.targets());
        if (count == 0) targets.remove(item);
        else targets.put(item, count);
        return save(new ProjectionRequest(current.name(), targets, current.singleItem(), current.craft(), current.warehouseId()));
    }

    void applyImport(ImportResult result) {
        if (ClientUi.screen(minecraft) != this || !originalSession()) return;
        if (result.failure() != null || result.materials() == null || result.materials().targets().isEmpty()) {
            notice = result.failure() == null ? label("import_empty") : result.failure();
            return;
        }
        var imported = result.materials();
        Runnable apply = () -> {
            var old = draft.request();
            if (save(new ProjectionRequest(imported.name(), imported.targets(), old.singleItem(), old.craft(), old.warehouseId()))) {
                queuePage = 0;
                notice = label("file_loaded", imported.name(), imported.targets().size());
            }
        };
        if (draft.request().targets().isEmpty()) { apply.run(); sync(); }
        else confirm("file_confirm", label("file_replace", imported.name()), "file_apply", apply);
    }

    private void clearDraft() {
        var old = draft.request();
        confirm("clear", label("clear_confirm"), "clear", () -> save(new ProjectionRequest("", java.util.Map.of(),
                old.singleItem(), old.craft(), old.warehouseId())));
    }

    private void confirm(String title, Component message, String accept, Runnable onYes) {
        ClientUi.setScreen(minecraft, new ConfirmScreen(yes -> {
            if (!originalSession()) { ClientUi.setScreen(minecraft, null); return; }
            if (yes) onYes.run();
            ClientUi.setScreen(minecraft, this);
        }, label(title), message, label(accept), Component.translatable("gui.cancel")));
    }

    private boolean save(ProjectionRequest request) {
        boolean saved = originalSession() && draft.save(request);
        notice = saved ? null : label(draft.readOnly() ? "read_only" : "save_failed");
        return saved;
    }

    private void startDraft() {
        if (originalSession() && !draft.readOnly() && !draft.request().targets().isEmpty()) notice = start.apply(draft.request());
    }

    @Override public void tick() { if (!originalSession()) onClose(); else refreshStart(); }
    boolean originalSession() { return valid.getAsBoolean(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, originalSession() ? parent : null); }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left, top, left + body, bottom, WarehouseScreen.SURFACE);
        g.fill(right - 4, top + 25, right - 3, bottom - 3, 0xff425064);
        g.text(font, PanelText.fit(font, title, Math.max(0, body - 178)), left + 6, top + 9, WarehouseScreen.INK, false);
        var current = draft.request();
        g.text(font, PanelText.fit(font, label("list", current.targets().size()), side), right, top + 43, WarehouseScreen.INK, false);
        // The list title sits below the binding control; full text is available even at narrow GUI scales.
        var source = current.name().isBlank() ? label("manual") : Component.literal(current.name());
        if (!current.name().isBlank()) {
            var part = PanelText.fit(font, source, Math.max(0, body - 178));
            if (font.width(part) <= Math.max(0, body - 178)) g.text(font, part, left + 6, top + 19, WarehouseScreen.MUTED, false);
        }
        if (current.targets().isEmpty()) g.text(font, PanelText.fit(font, label("empty_list"), side), right,
                top + 54, WarehouseScreen.MUTED, false);
        if (cells.stream().noneMatch(cell -> cell.visible)) g.text(font, PanelText.fit(font, label("no_matches"), gridWidth),
                left + 7, top + 78, WarehouseScreen.MUTED, false);
        int sw = left + 6 + gridWidth / 2;
        g.centeredText(font, (stockPage + 1) + "/" + stockPageCount, sw, stockPrev.getY() + 5, WarehouseScreen.MUTED);
        g.centeredText(font, (queuePage + 1) + "/" + pages(current.targets().size(), queueSize), right + side / 2, navY + 5, WarehouseScreen.MUTED);
        var status = notice != null ? notice : draft.readOnly() ? label("read_only") : unavailable.get();
        if (status != null) {
            g.text(font, PanelText.fit(font, status, gridWidth), left + 6, bottom - 11, WarehouseScreen.AMBER, false);
            if (x >= left + 6 && x <= left + 6 + gridWidth && y >= bottom - 13) g.setTooltipForNextFrame(font, status, x, y);
        }
        super.extractRenderState(g, x, y, delta);
    }

    private void check(String key, String tooltip, int y, boolean selected, java.util.function.Consumer<Boolean> onChange) {
        var check = Checkbox.builder(label(key), font).pos(right, y).maxWidth(side).selected(selected)
                .onValueChange((box, value) -> { onChange.accept(value); rebuildWidgets(); })
                .tooltip(Tooltip.create(label(tooltip))).build();
        check.active = !draft.readOnly();
        addRenderableWidget(check);
    }

    private Button button(Component name, int x, int y, int w, Runnable onPress) {
        return addRenderableWidget(Button.builder(name, b -> onPress.run()).bounds(x, y, Math.max(1, w), 17).build());
    }
    private static int pages(int size, int perPage) { return Math.max(1, (size + perPage - 1) / perPage); }
    static Component label(String key, Object... args) { return Component.translatable("stashroute.prepare." + key, args); }

    private static class IconButton extends Button {
        ItemStack icon;
        boolean selected;
        IconButton(int x, int y, int size, Component title, ItemStack icon, Runnable click) {
            super(x, y, size, size, title, ignored -> click.run(), DEFAULT_NARRATION);
            this.icon = icon;
            setTooltip(Tooltip.create(title));
        }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
            int bg = isHoveredOrFocused() ? 0xff47627d : selected ? 0xff416473 : 0xff344151;
            g.fill(getX(), getY(), getRight(), getBottom(), bg);
            g.fill(getX() + 1, getY() + 1, getRight() - 1, getBottom() - 1, 0xff283543);
            if (!icon.isEmpty()) g.item(icon, getX() + 1, getY() + 1);
        }
    }

    private final class ItemButton extends IconButton {
        private ItemIdentity identity;
        private final BooleanSupplier canEdit;
        private final java.util.function.Consumer<ItemIdentity> edit;
        private long quantity;
        ItemButton(int x, int y, int size, BooleanSupplier canEdit, java.util.function.Consumer<ItemIdentity> edit) {
            super(x, y, size, Component.empty(), ItemStack.EMPTY, () -> {});
            this.canEdit = canEdit;
            this.edit = edit;
        }
        void show(ItemIdentity item) {
            identity = item;
            visible = item != null;
            active = visible && canEdit.getAsBoolean();
            if (visible) {
                var stack = item.stack();
                icon = stack;
                quantity = draft.request().targets().getOrDefault(item, 0L);
                setMessage(stack.getHoverName());
                setTooltip(Tooltip.create(quantity > 0 ? getMessage().copy().append(" ×" + quantity) : getMessage()));
            }
        }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.extractContents(g, mx, my, delta);
            if (quantity > 0) ItemTileRenderer.amount(g, font, quantity, getRight(), getBottom(), 0xffffce82);
        }
        @Override public void onPress(net.minecraft.client.input.InputWithModifiers event) {
            if (identity != null && canEdit.getAsBoolean()) edit.accept(identity);
        }
    }

    private final class QueueButton extends IconButton {
        long count;
        QueueButton(int x, int y, Runnable edit) {
            super(x, y, CELL - 1, Component.empty(), ItemStack.EMPTY, edit);
        }
        @Override protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            super.extractContents(g, mx, my, delta);
            ItemTileRenderer.amount(g, font, count, getRight(), getBottom(), 0xffffce82);
        }
    }
}

package dev.stashroute.panel;

import dev.stashroute.contract.PanelService;
import dev.stashroute.panel.SelectionQueue.Target;
import dev.stashroute.panel.TransferOrder.Direction;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import dev.stashroute.transfer.RegionScan;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import static dev.stashroute.panel.PanelText.text;

/** Warehouse browser; transfer starts and region cache scans are dispatched to the client controller. */
public final class WarehouseScreen extends Screen implements PanelService {
    static final int INK = 0xFFF0F4FA;
    static final int MUTED = 0xFFB3C0D1;
    static final int AMBER = 0xFFFFCE82;
    static final int DEPOSIT = 0xFFFFBD80;
    static final int WITHDRAW = 0xFF8DDFC2;
    static final int BACKDROP = 0xD0141921;
    static final int SURFACE = 0xFF1F2834;
    private static final int WELL = 0xFF121821;
    private static final int ROW = PanelLayout.QUEUE_ROW;
    private static final int COLUMNS = PanelLayout.COLUMNS;
    private static final int PLAYER_SLOTS = 36;

    private final Screen parent;
    private final PanelContext context;
    private final BiConsumer<List<TransferOrder>, Set<ContainerKey>> onStart;
    private final Consumer<WarehouseScreen> onBatch;
    private final BiConsumer<RegionScan.Mode, Region> onScan;
    private final BooleanSupplier portableInstalled;
    private final BooleanSupplier portableAvailable;
    private final java.util.function.Supplier<Component> portableUnavailable;
    private final BiConsumer<PackRequest, Set<ContainerKey>> onPack;
    private final ClientLevel openingLevel;
    private final LocalPlayer openingPlayer;
    private final Object openingScope;
    private final SelectionQueue normalQueue = new SelectionQueue();
    private final SelectionQueue packQueue = new SelectionQueue();
    private final SelectionQueue unpackQueue = new SelectionQueue();
    private final Map<Integer, PackRequest.Box> packBoxes = new LinkedHashMap<>();
    private final Map<Integer, PackRequest.Box> unpackBoxes = new LinkedHashMap<>();
    private TransferMode mode = TransferMode.NORMAL;
    private ViewToken token;
    private BlockPos lastPosition;
    private String lastRegionChoice;
    private WarehouseScope scope = WarehouseScope.resolve(null, List.of(), null);
    private Map<ContainerKey, StoredContainer> included = Map.of();
    private WarehouseCatalog catalog = WarehouseCatalog.fromSlots(List.of());
    private List<WarehouseCatalog.Entry> stockResults = List.of();
    private static StockSort lastStockSort = StockSort.CREATIVE;
    private StockSort stockSort = lastStockSort;
    private Map<Identifier, Integer> creativeRanks;
    private String stockQuery = "";
    private int invalidations;
    private Component notice;
    private Frame painted;
    private SelectionQueue.Gesture gesture;
    private double dragX;
    private double dragY;

    private PanelLayout layout;
    private int left, top, body, right, side, cell, stockRows, stockY, stockNavY, inventoryY, hotbarY, footerY;
    private int queueY, queueRows, queueNavY;
    private int stockPage, queuePage;
    private Button stockPrev, stockNext, queuePrev, queueNext, choose, clear, start, scan, transferMode, batchButton;
    private boolean portableSupported;

    public WarehouseScreen(Screen parent, PanelContext context,
                           BiConsumer<List<TransferOrder>, Set<ContainerKey>> onStart, Consumer<WarehouseScreen> onBatch,
                           BiConsumer<RegionScan.Mode, Region> onScan, BooleanSupplier portableInstalled,
                           BooleanSupplier portableAvailable, java.util.function.Supplier<Component> portableUnavailable,
                           BiConsumer<PackRequest, Set<ContainerKey>> onPack) {
        super(text("title", "Warehouse", "仓库"));
        this.parent = parent;
        this.context = Objects.requireNonNull(context, "context");
        this.onStart = Objects.requireNonNull(onStart, "onStart");
        this.onBatch = Objects.requireNonNull(onBatch, "onBatch");
        this.onScan = Objects.requireNonNull(onScan, "onScan");
        this.portableInstalled = Objects.requireNonNull(portableInstalled, "portableInstalled");
        this.portableAvailable = Objects.requireNonNull(portableAvailable, "portableAvailable");
        this.portableUnavailable = Objects.requireNonNull(portableUnavailable, "portableUnavailable");
        this.onPack = Objects.requireNonNull(onPack, "onPack");
        Minecraft client = Minecraft.getInstance();
        openingLevel = client.level;
        openingPlayer = client.player;
        openingScope = context.scope().get();
    }

    @Override
    protected void init() {
        layout = PanelLayout.atSize(width, height);
        left = layout.left();
        top = layout.top();
        body = layout.body();
        right = layout.right();
        side = layout.side();
        cell = layout.cell();
        stockRows = layout.stockRows();
        stockY = layout.stockY();
        stockNavY = layout.stockNavY();
        inventoryY = layout.inventoryY();
        hotbarY = layout.hotbarY();
        footerY = layout.footerY();
        boolean hasModeControl = portableInstalled.getAsBoolean();
        queueY = layout.queueY() + (hasModeControl ? 20 : 0);
        queueNavY = layout.queueNavY();
        queueRows = Math.max(1, (queueNavY - queueY - 2) / ROW);
        painted = null;
        gesture = null;

        button(Component.translatable("gui.back"), left + body - 53, top, 53, this::onClose);
        int sortWidth = 112;
        var sort = button(text("sort", "Sort: %s", "排序：%s", stockSort.label()),
                left + body - 57 - sortWidth, top, sortWidth, this::openSort);
        sort.setTooltip(Tooltip.create(stockSort.label()));
        choose = button(text("choose", "Choose region", "选择仓库"), right, top + 20, side, this::openPicker);
        scan = button(text("cache_menu", "Region cache", "仓库缓存"), right, top + 20, side, this::openCache);
        transferMode = button(mode.menuLabel(), right, top + 40, side, this::openMode);
        portableSupported = portableReady();
        transferMode.setTooltip(Tooltip.create(portableSupported ? TransferMode.menuTitle() : portableUnavailable.get()));
        stockPrev = button(Component.literal("‹"), left, stockNavY, 22, () -> turnStock(-1));
        stockNext = button(Component.literal("›"), left + COLUMNS * cell - 22, stockNavY, 22, () -> turnStock(1));
        queuePrev = button(Component.literal("‹"), right, queueNavY, 22, () -> turnQueue(-1));
        queueNext = button(Component.literal("›"), right + side - 22, queueNavY, 22, () -> turnQueue(1));
        clear = button(mode.clearLabel(), right, queueNavY + 22, side, () -> {
            queue().clear();
            if (mode.portable()) boxes(mode).clear();
            queuePage = 0;
            notice = null;
            painted = null;
            syncControls();
        });
        start = button(mode.startLabel(), right, queueNavY + 44, side, this::start);
        Component searchLabel = text("search", "Search stock", "搜索库存");
        int batchWidth = 86;
        int searchWidth = layout.searchWidth() - batchWidth - 4;
        batchButton = button(Component.translatable("stashroute.batch.open"), left + searchWidth + 4, layout.searchY(), batchWidth,
                () -> { if (mode == TransferMode.NORMAL && originalSession()) onBatch.accept(this); });
        EditBox search = new EditBox(font, left, layout.searchY(), searchWidth,
                PanelLayout.SEARCH_HEIGHT, searchLabel);
        search.setMaxLength(256);
        search.setHint(searchLabel);
        search.setValue(stockQuery);
        search.setResponder(this::searchStock);
        addRenderableWidget(search);
        updateStockResults();
        refresh(true);
    }

    private void searchStock(String query) {
        if (query.equals(stockQuery)) return;
        stockQuery = query;
        updateStockResults();
        stockPage = 0;
        painted = null;
        gesture = null;
        syncControls();
    }

    private void updateStockResults() {
        var locale = Locale.forLanguageTag(minecraft.getLanguageManager().getSelected().replace('_', '-'));
        if (stockSort == StockSort.CREATIVE && creativeRanks == null) {
            creativeRanks = CreativeStockOrder.capture(minecraft.getConnection());
        }
        stockResults = catalog.view(stockQuery, stockSort, locale, creativeRanks == null ? Map.of() : creativeRanks);
    }

    private void openSort() {
        if (originalSession()) minecraft.gui.setScreen(new StockSortScreen(this, stockSort));
    }

    void changeStockSort(StockSort order) {
        if (stockSort == order) return;
        lastStockSort = stockSort = order;
        stockPage = 0;
        painted = null;
        gesture = null;
        updateStockResults();
        syncControls();
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, ignored -> action.run()).bounds(x, y, w, 18).build());
    }

    boolean originalSession() {
        return openingScope != null && openingLevel != null && openingPlayer != null
                && openingLevel == minecraft.level && openingPlayer == minecraft.player
                && Objects.equals(openingScope, context.scope().get());
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(originalSession() ? parent : null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (!originalSession()) {
            minecraft.gui.setScreen(null);
            return;
        }
        refresh(true);
    }

    /** Update cached catalog at client tick/input rate; each frame still checks scope and live slots. */
    private void refresh(boolean full) {
        boolean connected = originalSession();
        WarehouseStore.Bucket bucket = connected ? context.bucket().get() : null;
        BlockPos position = bucket == null ? null : minecraft.player.blockPosition();
        String chosen = bucket == null ? null : context.activeRegionId().get();
        if (full || token == null || bucket != token.bucket() || !Objects.equals(position, lastPosition)
                || !Objects.equals(chosen, lastRegionChoice)) {
            lastPosition = position;
            lastRegionChoice = chosen;
            scope = WarehouseScope.resolve(position, bucket == null ? List.of() : bucket.regions(), chosen);
            ViewToken next = new ViewToken(bucket, scope.mode(), scope.region());
            if (!next.equals(token)) {
                if (!normalQueue.isEmpty() || !packQueue.isEmpty() || !packBoxes.isEmpty() || !unpackBoxes.isEmpty()) {
                    normalQueue.clear();
                    packQueue.clear();
                    packBoxes.clear();
                    unpackBoxes.clear();
                    invalidations++;
                    notice = text("scope_changed", "Warehouse changed; queue cleared.", "仓库范围已变化，待执行列表已清空。");
                }
                token = next;
                stockPage = queuePage = 0;
                painted = null;
                gesture = null;
            }
            Map<ContainerKey, StoredContainer> visible = new LinkedHashMap<>();
            if (scope.active() && bucket != null) {
                bucket.entries().forEach((key, container) -> {
                    if (scope.allows(key, context.loaded())) visible.put(key, container);
                });
            }
            if (!included.equals(visible)) {
                included = visible;
                catalog = WarehouseCatalog.fromSlots(visible.values().stream().map(StoredContainer::slots).toList());
                updateStockResults();
            }
        }
        if (mode.portable() && !portableReady()) {
            setMode(TransferMode.NORMAL);
            notice = TransferMode.unsupported();
        }
        int removed = queue().revalidate(this::available);
        if (mode.portable()) {
            Map<Integer, PackRequest.Box> selected = boxes(mode);
            int previousSize = selected.size();
            selected.values().removeIf(box -> !liveBoxMatches(box));
            removed += previousSize - selected.size();
        }
        if (removed > 0) {
            invalidations++;
            notice = text("source_changed", "%s selection(s) removed: source changed.", "%s 项选择已移除：来源已变化。", removed);
        }
        syncControls();
    }

    private SelectionQueue queue() {
        return switch (mode) {
            case NORMAL -> normalQueue;
            case PACK -> packQueue;
            case UNPACK -> unpackQueue; // No queue entries are accepted in unpack mode.
        };
    }

    private Map<Integer, PackRequest.Box> boxes(TransferMode draft) {
        return switch (draft) {
            case PACK -> packBoxes;
            case UNPACK -> unpackBoxes;
            case NORMAL -> throw new IllegalArgumentException("Normal transfers have no selected shulker boxes");
        };
    }

    private boolean portableReady() {
        return originalSession() && portableInstalled.getAsBoolean() && portableAvailable.getAsBoolean();
    }

    private boolean eligible(Target target, ItemIdentity item) {
        return mode.acceptsOrder(target.direction(), item.itemType());
    }

    private long available(Target target, ItemIdentity item) {
        if (!scope.active() || !originalSession() || !eligible(target, item)) return 0;
        return target.direction() == Direction.WITHDRAW ? catalog.amount(item)
                : item.availableIn(liveStack(target.inventorySlot()));
    }

    private boolean liveBoxMatches(PackRequest.Box box) {
        ItemStack live = liveStack(box.slot());
        return PackRequest.isBox(live) && StackEquivalence.matches(box.expected(), live);
    }

    private ItemStack liveStack(int slot) {
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(slot);
    }

    private static int pages(int size, int pageSize) {
        return size == 0 ? 1 : (size - 1) / pageSize + 1;
    }

    private int stockPages() { return pages(stockResults.size(), stockRows * COLUMNS); }
    private int queuePages() { return pages(queue().size(), queueRows); }

    private void syncControls() {
        stockPage = Math.clamp(stockPage, 0, stockPages() - 1);
        queuePage = Math.clamp(queuePage, 0, queuePages() - 1);
        stockPrev.active = stockPage > 0;
        stockNext.active = stockPage < stockPages() - 1;
        queuePrev.active = queuePage > 0;
        queueNext.active = queuePage < queuePages() - 1;
        choose.visible = scope.choices().size() > 1;
        choose.active = choose.visible;
        scan.visible = scope.mode() == WarehouseScope.Mode.REGION;
        scan.active = scan.visible;
        choose.setRectangle(scan.visible ? 86 : side, 18, scan.visible ? right - 90 : right, top + 20);
        transferMode.visible = portableInstalled.getAsBoolean();
        transferMode.active = portableReady();
        if (portableSupported != transferMode.active) {
            portableSupported = transferMode.active;
            transferMode.setTooltip(Tooltip.create(portableSupported ? TransferMode.menuTitle() : portableUnavailable.get()));
        }
        batchButton.active = mode == TransferMode.NORMAL;
        boolean hasBoxes = mode.portable() && !boxes(mode).isEmpty();
        clear.active = !queue().isEmpty() || hasBoxes;
        start.active = scope.active() && !included.isEmpty() && switch (mode) {
            case NORMAL -> !normalQueue.isEmpty();
            case PACK -> portableSupported && hasBoxes && !packQueue.isEmpty();
            case UNPACK -> portableSupported && hasBoxes;
        };
    }

    private void setMode(TransferMode next) {
        if (mode == next) return;
        mode = next;
        queuePage = 0;
        painted = null;
        gesture = null;
        notice = null;
        transferMode.setMessage(mode.menuLabel());
        start.setMessage(mode.startLabel());
        clear.setMessage(mode.clearLabel());
    }

    private void openMode() {
        refresh(true);
        if (!portableReady()) return;
        List<PanelActionScreen.Option> choices = java.util.Arrays.stream(TransferMode.values())
                .map(next -> new PanelActionScreen.Option(
                        () -> next == mode ? text("mode_selected", "✓ %s", "✓ %s", next.label()) : next.label(),
                        this::portableReady, () -> {
                            if (portableReady()) {
                                setMode(next);
                                refresh(true);
                            }
                        })).toList();
        minecraft.gui.setScreen(new PanelActionScreen(this, TransferMode.menuTitle(), Component.empty(),
                this::portableReady, choices));
    }

    private void openCache() {
        refresh(true);
        if (!originalSession() || scope.mode() != WarehouseScope.Mode.REGION) return;
        ViewToken locked = token;
        Region region = scope.region();
        BooleanSupplier stillCurrent = () -> {
            refresh(true);
            return originalSession() && locked.equals(token) && scope.mode() == WarehouseScope.Mode.REGION;
        };
        List<PanelActionScreen.Option> options = List.of(
                scanOption(RegionScan.Mode.MISSING, region, stillCurrent),
                scanOption(RegionScan.Mode.ALL, region, stillCurrent));
        minecraft.gui.setScreen(new PanelActionScreen(this, text("cache_menu", "Region cache", "仓库缓存"),
                text("region", "Region: %s", "当前仓库：%s", region.name()), stillCurrent, options));
    }

    private PanelActionScreen.Option scanOption(RegionScan.Mode scanMode, Region region, BooleanSupplier stillCurrent) {
        return new PanelActionScreen.Option(() -> {
            int count = RegionScan.targets(region, included, scanMode).size();
            return scanMode == RegionScan.Mode.MISSING
                    ? text("scan_missing", "Scan unscanned (%s)", "扫描未扫描容器（%s）", count)
                    : text("scan_all", "Rescan all (%s)", "重新扫描全部容器（%s）", count);
        }, () -> !RegionScan.targets(region, included, scanMode).isEmpty(), () -> {
            if (stillCurrent.getAsBoolean() && !RegionScan.targets(region, included, scanMode).isEmpty()) {
                onScan.accept(scanMode, region);
            }
        });
    }

    private void turnStock(int delta) {
        stockPage += delta;
        painted = null;
        syncControls();
    }

    private void turnQueue(int delta) {
        queuePage += delta;
        painted = null;
        syncControls();
    }

    private void openPicker() {
        refresh(true);
        if (scope.choices().size() < 2) return;
        ViewToken displayed = token;
        minecraft.gui.setScreen(new RegionPickerScreen(this, scope.choices(), scope.region(), id -> {
            refresh(true);
            if (!displayed.equals(token) || scope.choices().stream().noneMatch(region -> region.id().equals(id))) {
                return false;
            }
            context.chooseRegion().accept(id);
            refresh(true);
            return true;
        }));
    }

    private void start() {
        Frame displayed = painted;
        refresh(true);
        if (!originalSession() || displayed == null || !displayed.token().equals(token) || displayed.mode() != mode
                || displayed.invalidations() != invalidations || !start.active) return;
        Set<ContainerKey> keys = Set.copyOf(included.keySet());
        switch (mode) {
            case NORMAL -> onStart.accept(normalQueue.orders(), keys);
            case PACK, UNPACK -> {
                List<PackRequest.Box> selected = List.copyOf(boxes(mode).values());
                if (!portableReady() || selected.isEmpty() || selected.stream().anyMatch(box -> !liveBoxMatches(box))) return;
                boolean intoBox = mode == TransferMode.PACK;
                onPack.accept(new PackRequest(intoBox, intoBox ? packQueue.orders() : List.of(), selected), keys);
            }
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        refresh(false);
        g.fill(0, 0, width, height, BACKDROP);
        g.fill(left - 4, top - 4, left + body + 4, footerY + PanelLayout.FOOTER_HEIGHT, SURFACE);
        g.fill(right - 5, top + 39, right - 4, footerY - 3, 0xFF425064);
        label(g, title, left, top + 4, Math.max(0, body - 175), INK);
        int scopeWidth = choose.visible && scan.visible ? right - 94 - left
                : choose.visible || scan.visible ? right - left - 5 : body;
        int cacheStatusWidth = choose.visible && scan.visible ? right - 94 - left : right - left - 5;
        label(g, scopeLabel(), left, top + 17, scopeWidth, MUTED);
        label(g, text("catalog_status", "Cache: %s scanned · %s unscanned", "库存缓存：已扫描 %s · 未扫描 %s",
                catalog.scanned(), catalog.unscanned()), left, top + 30, cacheStatusWidth, MUTED);
        Component queueLabel = switch (mode) {
            case NORMAL -> text("queue_count", "Queue (%s)", "待执行 (%s)", normalQueue.size());
            case PACK -> text("pack_queue", "Stock queue (%s)", "待装库存 (%s)", packQueue.size());
            case UNPACK -> text("unpack_queue", "Unpack contents", "拆盒内容");
        };
        label(g, queueLabel, right, queueY - 11, side, INK);
        Component inventoryLabel = mode.portable()
                ? text("selected_boxes", "Inventory · Boxes selected: %s", "背包 · 已选潜影盒：%s", boxes(mode).size())
                : text("inventory", "Inventory / Hotbar", "背包 / 快捷栏");
        label(g, inventoryLabel, left, inventoryY - 11, right - left - 5, MUTED);
        g.centeredText(font, pageText(stockPage, stockPages()), left + COLUMNS * cell / 2, stockNavY + 5, MUTED);
        g.centeredText(font, pageText(queuePage, queuePages()), right + side / 2, queueNavY + 5, MUTED);

        List<WarehouseCatalog.Entry> stock = pageSlice(stockResults, stockPage, stockRows * COLUMNS);
        List<SelectionQueue.Entry> queued = pageSlice(queue().entries(), queuePage, queueRows);
        ItemIdentity[] visibleInventory = new ItemIdentity[PLAYER_SLOTS];
        ItemStack[] visibleBoxes = new ItemStack[PLAYER_SLOTS];
        ItemStack tooltip = ItemStack.EMPTY;
        Component hoveredInfo = null;
        if (scope.active()) {
            for (int i = 0; i < stockRows * COLUMNS; i++) {
                int x = left + (i % COLUMNS) * cell;
                int y = stockY + (i / COLUMNS) * cell;
                WarehouseCatalog.Entry entry = i < stock.size() ? stock.get(i) : null;
                boolean hovered = within(mouseX, mouseY, x, y, cell, cell);
                boolean selectable = entry != null && eligible(Target.withdraw(entry.item()), entry.item());
                boolean selected = selectable && queue().contains(Target.withdraw(entry.item()));
                slot(g, x, y, hovered && selectable, selected ? WITHDRAW : 0);
                if (entry != null) {
                    ItemStack item = entry.item().stack();
                    g.item(item, x + 1, y + 1);
                    badge(g, compact(entry.amount()), x + cell - 1, y + cell - 9);
                    if (hovered) {
                        tooltip = item;
                        hoveredInfo = text("total", "Cached total: %s", "缓存总量：%s", entry.amount());
                    }
                }
            }
            if (stock.isEmpty()) {
                Component empty = !catalog.entries().isEmpty()
                        ? text("search_no_matches", "No matching stock", "没有匹配的库存")
                        : included.isEmpty()
                        ? text("no_containers", "No classified containers", "没有已分类容器")
                        : catalog.unscanned() > 0
                        ? text("cache_unknown", "No scanned stock shown", "没有可显示的已扫描库存")
                        : text("cache_empty", "No cached stock", "无缓存库存");
                label(g, empty, left + 4, stockY + 4, right - left - 10, MUTED);
            }
        } else {
            label(g, switch (scope.mode()) {
                case CHOOSE -> text("pick_first", "Choose an overlapping region first.", "请先选择重叠范围中的一个仓库。");
                default -> text("unavailable", "Warehouse unavailable.", "仓库暂不可用。");
            }, left + 3, stockY + 4, right - left - 12, AMBER);
        }
        for (int index = 0; index < PLAYER_SLOTS; index++) {
            int x = left + (index % COLUMNS) * cell;
            int y = index < COLUMNS ? hotbarY : inventoryY + (index / COLUMNS - 1) * cell;
            ItemStack item = liveStack(index);
            boolean hovered = within(mouseX, mouseY, x, y, cell, cell);
            boolean selectable = mode == TransferMode.NORMAL ? !item.isEmpty() : mode.acceptsBox(item);
            int selectedOutline = mode.portable() ? (boxes(mode).containsKey(index) ? AMBER : 0)
                    : (normalQueue.contains(Target.deposit(index)) ? DEPOSIT : 0);
            slot(g, x, y, hovered && selectable, selectedOutline);
            if (!item.isEmpty()) {
                if (selectable && mode.portable()) visibleBoxes[index] = item.copy();
                if (mode == TransferMode.NORMAL) visibleInventory[index] = ItemIdentity.of(item);
                g.item(item, x + 1, y + 1);
                g.itemDecorations(font, item, x + 1, y + 1);
                if (hovered) tooltip = item;
            }
        }
        for (int i = 0; i < queued.size(); i++) {
            SelectionQueue.Entry entry = queued.get(i);
            int y = queueY + i * ROW;
            boolean deposit = entry.target().direction() == Direction.DEPOSIT;
            boolean hovered = within(mouseX, mouseY, right, y, side, ROW - 1);
            int tint = deposit ? DEPOSIT : WITHDRAW;
            g.fill(right, y, right + side, y + ROW - 1, hovered ? 0xFF344559 : WELL);
            g.fill(right, y, right + 2, y + ROW - 1, tint);
            ItemStack item = entry.item().stack();
            g.item(item, right + 4, y + 1);
            Component direction = deposit ? text("deposit", "Deposit", "存入") : text("withdraw", "Withdraw", "取出");
            label(g, direction.copy().append(" ×" + compact(entry.amount())), right + 24, y + 1, side - 27, tint);
            label(g, item.getHoverName(), right + 24, y + 10, side - 27, INK);
            if (hovered) {
                tooltip = item;
                hoveredInfo = direction.copy().append(" ×" + entry.amount());
            }
        }
        if (queued.isEmpty()) {
            Component emptyQueue = mode == TransferMode.UNPACK
                    ? text("unpack_all", "All selected box contents", "处理所选盒子的全部物品")
                    : text("queue_empty", "No selections", "尚未选择");
            label(g, emptyQueue, right + 2, queueY + 4, side - 4, MUTED);
        }
        Component message = hoveredInfo != null ? hoveredInfo : notice != null ? notice : mode.hint();
        label(g, message, left, footerY, body, notice != null && hoveredInfo == null ? AMBER : MUTED);
        painted = new Frame(token, mode, stockPage, queuePage, stock, queued, visibleInventory, visibleBoxes, invalidations);

        super.extractRenderState(g, mouseX, mouseY, partialTick);
        if (!tooltip.isEmpty()) g.setTooltipForNextFrame(font, tooltip, mouseX, mouseY);
    }

    private Component scopeLabel() {
        return switch (scope.mode()) {
            case REGION -> text("region", "Region: %s", "当前仓库：%s", scope.region().name());
            case LOADED -> scope.excludedRegions().isEmpty()
                    ? text("loaded", "Loaded containers only", "仅显示当前已加载容器")
                    : text("local_loaded", "Local · loaded containers outside warehouses", "本地 · 已加载的非仓库容器");
            case CHOOSE -> text("overlap", "Overlapping regions", "仓库区域重叠");
            case INACTIVE -> text("inactive", "No active session", "当前没有可用会话");
        };
    }

    private static String pageText(int page, int pageCount) { return (page + 1) + " / " + pageCount; }

    private static <T> List<T> pageSlice(List<T> entries, int page, int size) {
        int first = Math.min(page * size, entries.size());
        return entries.subList(first, Math.min(first + size, entries.size()));
    }

    private void slot(GuiGraphicsExtractor g, int x, int y, boolean hover, int outline) {
        g.fill(x, y, x + cell - 1, y + cell - 1, outline == 0 ? 0xFF374557 : outline);
        g.fill(x + 1, y + 1, x + cell - 2, y + cell - 2, hover ? 0xFF3D5068 : WELL);
    }

    private void badge(GuiGraphicsExtractor g, String value, int x, int y) {
        int textWidth = font.width(value);
        g.fill(x - textWidth - 2, y, x, y + 8, 0xDD10151B);
        g.text(font, value, x - textWidth - 1, y, INK, false);
    }

    private static String compact(long amount) {
        if (amount < 1_000) return Long.toString(amount);
        String[] units = {"k", "M", "B", "T", "P", "E"};
        int unit = -1;
        do { amount /= 1_000; unit++; } while (amount >= 1_000 && unit + 1 < units.length);
        return (amount >= 100 ? "99+" : Long.toString(amount)) + units[unit];
    }

    private void label(GuiGraphicsExtractor g, Component value, int x, int y, int maxWidth, int color) {
        g.text(font, PanelText.fit(font, value, maxWidth), x, y, color, false);
    }

    private static boolean within(double x, double y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }

    private static boolean shift(MouseButtonEvent event) {
        return (event.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        gesture = null;
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        refresh(true);
        double x = event.x();
        double y = event.y();
        if (currentFrame(painted) && within(x, y, right, queueY, side, queueRows * ROW)) {
            int index = (int) ((y - queueY) / ROW);
            if (queuePage == painted.queuePage() && index < painted.queue().size()) {
                SelectionQueue.Entry displayed = painted.queue().get(index);
                if (queue().entries().contains(displayed)) editAmount(displayed.target(), displayed.item(), displayed.amount());
            }
            return true;
        }
        int slot = layout.slotAt(x, y);
        if (scope.active() && slot >= 0) {
            if (painted == null) return true; // Do not start a gesture before the new view is painted.
            if (shift(event)) {
                gesture = new SelectionQueue.Gesture();
                dragX = x;
                dragY = y;
            }
            pick(slot, gesture);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (gesture == null || event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseDragged(event, deltaX, deltaY);
        refresh(true);
        if (gesture == null) return true; // Scope changed mid-gesture.
        double x = event.x();
        double y = event.y();
        if (shift(event)) {
            for (int slot : layout.dragSlots(dragX, dragY, x, y)) pick(slot, gesture);
        }
        dragX = x;
        dragY = y;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && gesture != null) {
            gesture = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    private boolean currentFrame(Frame frame) {
        return frame != null && token.equals(frame.token()) && mode == frame.mode();
    }

    private void pick(int visibleSlot, SelectionQueue.Gesture drag) {
        Frame frame = painted;
        if (!scope.active() || !currentFrame(frame)) return;
        if (drag != null && !drag.visitSlot(visibleSlot)) return;
        Target target;
        ItemIdentity item;
        int stockSlots = layout.stockSlots();
        if (visibleSlot < stockSlots) {
            if (frame.stockPage() != stockPage || visibleSlot >= frame.stock().size()) return;
            item = frame.stock().get(visibleSlot).item();
            target = Target.withdraw(item);
        } else {
            int index = visibleSlot - stockSlots;
            if (mode.portable()) {
                pickBox(index, frame.boxes()[index]);
                return;
            }
            item = frame.inventory()[index];
            if (item == null) return;
            target = Target.deposit(index);
        }
        if (!eligible(target, item) || (drag != null && !drag.visitTarget(target))) return;
        long max = available(target, item);
        if (max <= 0) {
            notice = text("source_gone", "Source changed; select again.", "来源已变化，请重新选择。");
        } else if (queue().remove(target)) {
            notice = null;
        } else if (drag != null) {
            queue().put(target, item, max);
            notice = null;
        } else {
            editAmount(target, item, 0);
        }
        syncControls();
    }

    private void pickBox(int index, ItemStack displayed) {
        if (!mode.acceptsBox(displayed) || !portableReady()) return;
        PackRequest.Box box = new PackRequest.Box(index, displayed);
        if (!liveBoxMatches(box)) {
            notice = text("source_gone", "Source changed; select again.", "来源已变化，请重新选择。");
            return;
        }
        Map<Integer, PackRequest.Box> selection = boxes(mode);
        if (selection.remove(index) == null) selection.put(index, box);
        notice = null;
        syncControls();
    }

    private void editAmount(Target target, ItemIdentity item, long amount) {
        long maximum = available(target, item);
        if (maximum <= 0) return;
        ViewToken displayed = token;
        TransferMode displayedMode = mode;
        minecraft.gui.setScreen(new AmountScreen(this, target, item, maximum, amount, value -> {
            refresh(true);
            if (!displayed.equals(token) || displayedMode != mode || value > available(target, item)) return false;
            queue().put(target, item, value);
            notice = null;
            return true;
        }, () -> {
            refresh(true);
            if (displayed.equals(token) && displayedMode == mode && eligible(target, item)) queue().remove(target);
        }));
    }

    private record ViewToken(WarehouseStore.Bucket bucket, WarehouseScope.Mode mode, Region region) {}
    private record Frame(ViewToken token, TransferMode mode, int stockPage, int queuePage,
                         List<WarehouseCatalog.Entry> stock, List<SelectionQueue.Entry> queue,
                         ItemIdentity[] inventory, ItemStack[] boxes, int invalidations) {}
}

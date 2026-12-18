package dev.stashroute.map;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.WarehouseStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Shared region list and rectangle editor; it never chooses a storage scope itself. */
public final class RegionScreen extends GuiCompat.BaseScreen {
    private static final System.Logger LOGGER = System.getLogger("StashRoute/regions");
    private static final int TEXT = 0xFFE2E8F0;
    private static final int MUTED = 0xFFADB9CE;
    private static final int ERROR = 0xFFFFAB94;
    private static final int ROW = 23;
    private static final int BUTTON_HEIGHT = 20;
    private static final Comparator<Region> ORDER = Comparator.comparing(Region::name,
        String.CASE_INSENSITIVE_ORDER).thenComparing(Region::id);

    private final Screen parent;
    private final WarehouseStore.Bucket bucket;
    private final RegionGeometry.Corner initial;
    private final BooleanSupplier inScope;
    private final ClientLevel openingLevel;
    private final ClientPacketListener openingConnection;
    private Mode mode = Mode.LIST;
    private Region editing;
    private Draft draft;
    private Component error;
    private int page;
    private int pageCount;
    private int left;
    private int bodyWidth;
    private int top;

    public RegionScreen(Screen parent, WarehouseStore.Bucket bucket, BlockPos initial) {
        this(parent, bucket, initial, () -> true);
    }

    /** The caller can also guard bucket identity when a storage session may change in place. */
    public RegionScreen(Screen parent, WarehouseStore.Bucket bucket, BlockPos initial, BooleanSupplier inScope) {
        this(parent, bucket, RegionGeometry.clampCorner(initial.getX(), initial.getZ()), inScope);
    }

    private RegionScreen(Screen parent, WarehouseStore.Bucket bucket, RegionGeometry.Corner initial,
                         BooleanSupplier inScope) {
        super(text("title"));
        this.parent = parent;
        this.bucket = Objects.requireNonNull(bucket, "bucket");
        this.initial = initial;
        this.inScope = Objects.requireNonNull(inScope, "inScope");
        Minecraft client = Minecraft.getInstance();
        this.openingLevel = client.level;
        this.openingConnection = client.getConnection();
    }

    static RegionScreen fromMap(Screen parent, WarehouseStore.Bucket bucket, RegionGeometry.Corner first,
                                RegionGeometry.Corner second, BooleanSupplier inScope) {
        RegionScreen screen = new RegionScreen(parent, bucket, first, inScope);
        if (second != null) {
            screen.mode = Mode.EDIT;
            screen.draft = new Draft("", first.x(), first.z(), second.x(), second.z());
        }
        return screen;
    }

    @Override
    protected void init() {
        bodyWidth = Math.max(32, Math.min(width - 16, 312));
        left = (width - bodyWidth) / 2;
        switch (mode) {
            case LIST -> initList();
            case EDIT -> initEditor();
            case DELETE -> initDelete();
        }
    }

    private void initList() {
        List<Region> regions = bucket.regions().stream().sorted(ORDER).toList();
        int pageSize = Math.max(1, Math.min(8, (height - 92) / ROW));
        pageCount = Math.max(1, (regions.size() + pageSize - 1) / pageSize);
        page = Math.clamp(page, 0, pageCount - 1);
        top = Math.max(6, (height - (90 + pageSize * ROW)) / 2);
        int first = page * pageSize;
        int end = Math.min(regions.size(), first + pageSize);
        for (int i = first; i < end; i++) {
            Region region = regions.get(i);
            Button row = button(Component.literal(region.name() + "  ·  " + coordinates(region)), left,
                top + 48 + (i - first) * ROW, bodyWidth, () -> edit(region));
            row.setTooltip(Tooltip.create(Component.literal(region.name() + "\n" + coordinates(region))));
        }
        int navY = top + 23;
        int navWidth = Math.min(44, bodyWidth / 4);
        button(Component.literal("‹"), left, navY, navWidth, () -> changePage(-1)).active = page > 0;
        button(Component.literal("›"), left + bodyWidth - navWidth, navY, navWidth, () -> changePage(1)).active = page + 1 < pageCount;
        int footer = top + 53 + pageSize * ROW;
        pair(text("new"), this::create, Component.translatable("gui.back"), this::onClose, footer);
    }

    private void initEditor() {
        top = Math.max(6, (height - 172) / 2);
        EditBox name = input(0, text("name"), left, top + 40, bodyWidth, RegionGeometry.MAX_NAME_LENGTH);
        int labelWidth = Math.min(22, bodyWidth / 9);
        int half = (bodyWidth - 6) / 2;
        input(1, Component.literal("X1"), left + labelWidth, top + 69, half - labelWidth, 16);
        input(2, Component.literal("Z1"), left + half + 6 + labelWidth, top + 69, half - labelWidth, 16);
        input(3, Component.literal("X2"), left + labelWidth, top + 96, half - labelWidth, 16);
        input(4, Component.literal("Z2"), left + half + 6 + labelWidth, top + 96, half - labelWidth, 16);
        if (editing == null) {
            pair(text("save"), this::save, text("back_to_list"), this::list, top + 141);
        } else {
            int third = (bodyWidth - 12) / 3;
            button(text("save"), left, top + 141, third, this::save);
            button(text("delete"), left + third + 6, top + 141, third, this::confirmDelete);
            button(text("back_to_list"), left + 2 * (third + 6), top + 141, third, this::list);
        }
        setInitialFocus(name);
    }

    private void initDelete() {
        top = Math.max(6, (height - 94) / 2);
        pair(text("confirm_delete"), this::delete, Component.translatable("gui.cancel"), () -> {
            mode = Mode.EDIT;
            error = null;
            refresh();
        }, top + 66);
    }

    private EditBox input(int index, Component label, int x, int y, int boxWidth, int maxLength) {
        EditBox input = new EditBox(font, x, y, boxWidth, BUTTON_HEIGHT, label);
        input.setMaxLength(maxLength);
        input.setValue(draft.values[index]);
        input.setResponder(value -> draft.values[index] = value);
        return addRenderableWidget(input);
    }

    private Button button(Component label, int x, int y, int buttonWidth, Runnable action) {
        return addRenderableWidget(Button.builder(label, ignored -> action.run())
            .bounds(x, y, buttonWidth, BUTTON_HEIGHT).build());
    }

    private void pair(Component first, Runnable firstAction, Component second, Runnable secondAction, int y) {
        int half = (bodyWidth - 6) / 2;
        button(first, left, y, half, firstAction);
        button(second, left + half + 6, y, half, secondAction);
    }

    private void refresh() {
        rebuildWidgets();
    }

    private void changePage(int delta) {
        page += delta;
        refresh();
    }

    private void create() {
        editing = null;
        draft = new Draft("", initial.x(), initial.z(), initial.x(), initial.z());
        mode = Mode.EDIT;
        error = null;
        refresh();
    }

    private void edit(Region region) {
        editing = region;
        draft = new Draft(region.id(), region.name(), region.minX(), region.minZ(), region.maxX(), region.maxZ());
        mode = Mode.EDIT;
        error = null;
        refresh();
    }

    private void list() {
        mode = Mode.LIST;
        editing = null;
        draft = null;
        error = null;
        refresh();
    }

    private void confirmDelete() {
        mode = Mode.DELETE;
        error = null;
        refresh();
    }

    private boolean sessionValid() {
        return openingLevel != null && openingConnection != null && minecraft.level == openingLevel
            && minecraft.getConnection() == openingConnection && inScope.getAsBoolean();
    }

    private boolean canChange() {
        if (!sessionValid()) {
            error = text("session_changed");
            return false;
        }
        if (editing != null && bucket.regions().stream().noneMatch(editing::equals)) {
            error = text("region_changed");
            return false;
        }
        return true;
    }

    private void save() {
        if (!canChange()) return;
        String[] value = draft.values;
        Region region;
        try {
            region = RegionGeometry.parse(draft.id, value[0], value[1], value[2], value[3], value[4]);
        } catch (RegionGeometry.InvalidRegion invalid) {
            error = text(invalid.key, invalid.args);
            return;
        }
        bucket.putRegion(region);
        list();
        requestSave();
    }

    private void delete() {
        if (!canChange()) return;
        bucket.removeRegion(editing.id());
        list();
        requestSave();
    }

    private void requestSave() {
        try {
            bucket.requestFlush();
        } catch (RuntimeException ex) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not queue warehouse region save", ex);
            error = text("save_failed");
        }
    }

    @Override
    public void tick() {
        if (!sessionValid() && ClientUi.screen(minecraft) == this) ClientUi.setScreen(minecraft, null);
    }

    @Override
    public void onClose() {
        if (!sessionValid()) {
            if (ClientUi.screen(minecraft) == this) ClientUi.setScreen(minecraft, null);
        } else if (mode == Mode.DELETE) {
            mode = Mode.EDIT;
            error = null;
            refresh();
        } else if (mode == Mode.EDIT) {
            list();
        } else {
            ClientUi.setScreen(minecraft, parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xD0141921);
        graphics.fill(left - 4, top - 4, left + bodyWidth + 4, height - top + 4, 0xFF1F2834);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        Component heading = switch (mode) {
            case LIST -> text("current_dimension");
            case EDIT -> editing == null ? text("create_title") : text("edit_title");
            case DELETE -> text("delete_title");
        };
        graphics.centeredText(font, heading, width / 2, top, TEXT);
        switch (mode) {
            case LIST -> {
                graphics.centeredText(font, (page + 1) + " / " + pageCount, width / 2, top + 29, MUTED);
                if (bucket.regions().isEmpty()) {
                    graphics.centeredText(font, text("empty"), width / 2, top + 52, MUTED);
                }
            }
            case EDIT -> {
                centeredWrapped(graphics, text("bounds_hint"), top + 11, 2, MUTED);
                graphics.text(font, text("name"), left, top + 29, MUTED, false);
                int right = left + (bodyWidth - 6) / 2 + 6;
                graphics.text(font, "X1", left, top + 75, TEXT, false);
                graphics.text(font, "Z1", right, top + 75, TEXT, false);
                graphics.text(font, "X2", left, top + 102, TEXT, false);
                graphics.text(font, "Z2", right, top + 102, TEXT, false);
            }
            case DELETE -> {
                graphics.centeredText(font, editing.name(), width / 2, top + 18, TEXT);
                centeredWrapped(graphics, text("delete_hint"), top + 30, 2, MUTED);
            }
        }
        if (error != null) {
            int errorY = switch (mode) {
                case LIST -> Math.max(top + 8, height - 22);
                case EDIT -> top + 122;
                case DELETE -> top + 48;
            };
            centeredWrapped(graphics, error, errorY, 2, ERROR);
        }
    }

    private void centeredWrapped(GuiGraphicsExtractor graphics, Component label, int y, int maxLines, int color) {
        for (var line : font.split(label, bodyWidth).stream().limit(maxLines).toList()) {
            graphics.centeredText(font, line, width / 2, y, color);
            y += font.lineHeight;
        }
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("stashroute.region." + key, args);
    }

    private static String coordinates(Region region) {
        return "(" + region.minX() + ", " + region.minZ() + ") → (" + region.maxX() + ", " + region.maxZ() + ")";
    }

    private enum Mode { LIST, EDIT, DELETE }

    private static final class Draft {
        final String id;
        final String[] values;

        Draft(String name, int x1, int z1, int x2, int z2) {
            this(UUID.randomUUID().toString(), name, x1, z1, x2, z2);
        }

        Draft(String id, String name, int x1, int z1, int x2, int z2) {
            this.id = id;
            this.values = new String[] { name, Integer.toString(x1), Integer.toString(z1),
                Integer.toString(x2), Integer.toString(z2) };
        }
    }
}

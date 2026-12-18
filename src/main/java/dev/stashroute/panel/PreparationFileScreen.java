package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import static dev.stashroute.panel.PreparationScreen.label;

/** A read-only browser rooted at this instance's projection directory. */
final class PreparationFileScreen extends GuiCompat.BaseScreen {
    private static final int ROW_HEIGHT = 20, MAX_ENTRIES = 1024, MAX_SCANNED = 4096, MAX_DEPTH = 24;
    private static final LinkOption NOFOLLOW = LinkOption.NOFOLLOW_LINKS;
    private static final AtomicBoolean FILE_JOB = new AtomicBoolean();

    private record Entry(Path path, boolean directory) {
        String name() { return path.getFileName().toString(); }
    }
    private record Listing(List<Entry> entries, Component status) {}

    private final PreparationScreen parent;
    private final Path root;
    private final Function<Path, PreparationScreen.ImportResult> parser;
    private Path current;
    private List<Entry> entries = List.of();
    private Component status;
    private boolean opened;
    private int page, rows, body, left, top, navY;
    private CompletableFuture<Listing> listing;
    private CompletableFuture<PreparationScreen.ImportResult> importing;

    PreparationFileScreen(PreparationScreen parent, Path directory,
                          Function<Path, PreparationScreen.ImportResult> parser) {
        super(label("file_title"));
        this.parent = Objects.requireNonNull(parent);
        this.root = Objects.requireNonNull(directory).toAbsolutePath().normalize();
        this.current = root;
        this.parser = Objects.requireNonNull(parser);
    }

    @Override protected void init() {
        if (!opened) {
            opened = true;
            browse(root);
        }
        body = Math.min(352, width - 16);
        left = (width - body) / 2;
        rows = Math.clamp((height - 96) / ROW_HEIGHT, 1, 8);
        top = Math.max(4, (height - (92 + rows * ROW_HEIGHT)) / 2);
        navY = top + 45 + rows * ROW_HEIGHT;
        page = Math.clamp(page, 0, pages() - 1);
        boolean working = listing != null || importing != null;
        Button first = null;
        for (int i = 0; i < rows && page * rows + i < entries.size(); i++) {
            Entry entry = entries.get(page * rows + i);
            Component name = Component.literal(entry.name());
            Component display = entry.directory() ? Component.literal("[" + entry.name() + "]") : name;
            Component message = font.width(display) <= body - 28 ? display
                    : Component.literal(PanelText.fit(font, display, body - 28));
            Button row = button(message, left + 8, top + 44 + i * ROW_HEIGHT, body - 16, () -> pick(entry));
            if (!message.equals(display) || entry.directory()) row.setTooltip(Tooltip.create(name));
            row.active = !working;
            if (first == null && row.active) first = row;
        }
        button(label("prev"), left + 8, navY, 46, () -> turn(-1)).active = !working && page > 0;
        button(label("next"), left + body - 54, navY, 46, () -> turn(1)).active = !working && page + 1 < pages();
        int footerWidth = (body - 24) / 3;
        Button reset = button(label("file_root"), left + 8, navY + 22, footerWidth, () -> navigate(root));
        reset.setTooltip(Tooltip.create(label("file_folder_hint", root.toString())));
        reset.active = !working;
        button(label("file_up"), left + 12 + footerWidth, navY + 22, footerWidth,
                () -> navigate(current.getParent())).active = !working && !current.equals(root);
        Button back = button(Component.translatable("gui.back"), left + 16 + footerWidth * 2, navY + 22,
                footerWidth, this::onClose);
        setInitialFocus(first != null ? first : back);
    }

    private Button button(Component message, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(message, ignored -> action.run()).bounds(x, y, w, 18).build());
    }

    private int pages() { return Math.max(1, (entries.size() + rows - 1) / rows); }
    private void turn(int delta) { page = Math.clamp(page + delta, 0, pages() - 1); rebuildWidgets(); }

    private boolean currentSession() { return ClientUi.screen(minecraft) == this && parent.originalSession(); }

    private void navigate(Path directory) {
        if (!currentSession() || listing != null || importing != null) return;
        browse(directory);
        rebuildWidgets();
    }

    private void browse(Path directory) {
        current = directory;
        entries = List.of();
        page = 0;
        listing = launch(() -> list(root, directory), new Listing(List.of(), label("file_browse_error")));
        status = label(listing == null ? "file_busy" : "file_loading_directory");
    }

    private void pick(Entry entry) {
        if (!currentSession() || listing != null || importing != null) return;
        if (entry.directory()) {
            navigate(entry.path());
            return;
        }
        importing = launch(() -> read(entry.path()), failure("import.unreadable"));
        status = importing == null ? label("file_busy") : label("file_reading", entry.name());
        rebuildWidgets();
    }

    @Override public void tick() {
        if (!currentSession()) {
            if (ClientUi.screen(minecraft) == this) ClientUi.setScreen(minecraft, null);
            return;
        }
        if (listing != null && listing.isDone()) {
            Listing result = listing.join();
            listing = null;
            entries = result.entries();
            status = result.status();
            rebuildWidgets();
        } else if (importing != null && importing.isDone()) {
            PreparationScreen.ImportResult result = importing.join();
            importing = null;
            ClientUi.setScreen(minecraft, parent);
            if (ClientUi.screen(minecraft) == parent && parent.originalSession()) parent.applyImport(result);
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left, top, left + body, navY + 43, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 5, WarehouseScreen.INK);
        Component fullPath = Component.literal(current.toString());
        Component folder = fullPath;
        if (font.width(fullPath) > body - 16) {
            folder = label("file_root");
            if (!current.equals(root)) folder = folder.copy().append(" / " + root.relativize(current));
        }
        g.text(font, PanelText.fit(font, folder, body - 16), left + 8, top + 18, WarehouseScreen.MUTED, false);
        if (status != null) {
            g.text(font, PanelText.fit(font, status, body - 16), left + 8, top + 31, WarehouseScreen.MUTED, false);
        }
        g.centeredText(font, (page + 1) + " / " + pages(), width / 2, navY + 5, WarehouseScreen.MUTED);
        super.extractRenderState(g, x, y, tick);
        if (x >= left + 8 && x < left + body - 8) {
            if (y >= top + 18 && y < top + 29) {
                g.setTooltipForNextFrame(font, fullPath.copy().append("\n").append(label("file_folder_hint", root.toString())), x, y);
            } else if (y >= top + 31 && y < top + 42 && status != null && font.width(status) > body - 16) {
                g.setTooltipForNextFrame(font, status, x, y);
            }
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { ClientUi.setScreen(minecraft, parent.originalSession() ? parent : null); }
    @Override public void removed() { listing = null; importing = null; }

    private static <T> CompletableFuture<T> launch(Supplier<T> work, T failure) {
        // Do not queue repeated imports after cancellation. The single in-flight worker retains its
        // reservation until it actually exits, and never reads screen/world state to deliver a result.
        if (!FILE_JOB.compareAndSet(false, true)) return null;
        var done = new CompletableFuture<T>();
        try {
            Thread.startVirtualThread(() -> {
                T result = failure;
                try {
                    result = Objects.requireNonNull(work.get());
                } catch (RuntimeException | LinkageError failed) {
                    // Native filesystem and parser failures never modify or replace the draft.
                } finally {
                    FILE_JOB.set(false);
                    done.complete(result);
                }
            });
            return done;
        } catch (RuntimeException failed) {
            FILE_JOB.set(false);
            return CompletableFuture.completedFuture(failure);
        }
    }

    private static Listing list(Path root, Path directory) {
        try {
            boolean created = false;
            if (root.equals(directory)) {
                try {
                    attributes(root);
                } catch (NoSuchFileException missing) {
                    // User explicitly opened the browser. Create only the fixed root, not parents.
                    try {
                        Files.createDirectory(root);
                        created = true;
                    } catch (FileAlreadyExistsException raced) { /* validate below */ }
                }
            }
            checkedDirectory(root, directory);
            var entries = new ArrayList<Entry>();
            int scanned = 0;
            boolean limited = false;
            try (var stream = Files.newDirectoryStream(directory)) {
                for (Path file : stream) {
                    if (++scanned > MAX_SCANNED || entries.size() >= MAX_ENTRIES) { limited = true; break; }
                    if (Files.isDirectory(file, NOFOLLOW)) entries.add(new Entry(file, true));
                    else if (projectionFile(file) && Files.isRegularFile(file, NOFOLLOW)) entries.add(new Entry(file, false));
                }
            }
            checkedDirectory(root, directory);
            entries.sort(Comparator.<Entry, Boolean>comparing(entry -> !entry.directory())
                    .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::name));
            Component notice = limited ? label("file_browse_limited") : entries.isEmpty()
                    ? created ? label("file_folder_hint", root.toString()) : label("file_empty") : null;
            return new Listing(List.copyOf(entries), notice);
        } catch (IOException | DirectoryIteratorException | SecurityException unreadable) {
            return new Listing(List.of(), label("file_browse_error"));
        }
    }

    private PreparationScreen.ImportResult read(Path file) {
        try {
            var before = checkedFile(root, file);
            var result = parser.apply(file);
            var after = checkedFile(root, file);
            if (before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime())
                    || !Objects.equals(before.fileKey(), after.fileKey())) return failure("file_unavailable");
            return result;
        } catch (IOException | SecurityException unavailable) {
            return failure("file_unavailable");
        }
    }

    private static BasicFileAttributes checkedFile(Path root, Path file) throws IOException {
        if (!projectionFile(file)) throw new IOException("Not a projection file");
        Path actualParent = checkedDirectory(root, file.getParent());
        var attrs = attributes(file);
        if (!attrs.isRegularFile() || !file.toRealPath().equals(actualParent.resolve(file.getFileName()))) {
            throw new IOException("Not a regular file in the projection directory");
        }
        return attrs;
    }

    private static Path checkedDirectory(Path root, Path directory) throws IOException {
        if (!directory.startsWith(root) || !directory.equals(directory.normalize())
                || directory.getNameCount() - root.getNameCount() > MAX_DEPTH || !attributes(root).isDirectory()) {
            throw new IOException("Invalid projection directory");
        }
        Path base = root.toRealPath();
        Path cursor = root;
        if (!directory.equals(root)) {
            for (Path component : root.relativize(directory)) {
                cursor = cursor.resolve(component);
                if (!attributes(cursor).isDirectory()) throw new IOException("Linked or invalid projection directory");
            }
        }
        Path actual = directory.toRealPath();
        if (!actual.equals(base.resolve(root.relativize(directory)))) throw new IOException("Projection directory escaped root");
        return actual;
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW);
    }

    private static boolean projectionFile(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".litematic") || name.endsWith(".nbt");
    }

    private static PreparationScreen.ImportResult failure(String key) {
        return new PreparationScreen.ImportResult(null, label(key));
    }
}

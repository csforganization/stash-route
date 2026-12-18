package dev.stashroute.map;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.compat.GuiCompat;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.contract.MapService;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.WarehouseStore;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Optional Xaero integration; link no add-on classes unless all three mods are installed. */
public final class XaeroBridge implements MapService {
    static final String FEATURE_ID = "stashroute_regions";
    private static final System.Logger LOGGER = System.getLogger("StashRoute/Xaero");
    private final Supplier<WarehouseStore.Bucket> currentBucket;
    private final Supplier<ResourceKey<Level>> currentDimension;
    private final MapSelection<View> selection = new MapSelection<>();
    private boolean checked;
    private XaeroView api;
    private Screen attached;
    private Button pickButton, manageButton;
    private Object registry, feature;
    private volatile Frame frame = Frame.EMPTY;
    private volatile Throwable renderFailure;

    public XaeroBridge(Supplier<WarehouseStore.Bucket> currentBucket, Supplier<ResourceKey<Level>> currentDimension) {
        this.currentBucket = Objects.requireNonNull(currentBucket);
        this.currentDimension = Objects.requireNonNull(currentDimension);
    }

    public boolean afterInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight) {
        verifyInstallation();
        if (api == null || !api.guiMap.isInstance(screen)) return false;
        try {
            if (attached != screen) selection.cancel();
            attached = screen;
            int right = Math.floorDiv(scaledWidth, 2) + 2;
            int y = toolbarY(screen, right - 94, right + 92, scaledHeight);
            if (scaledWidth < 192 || y < 0) return false;
            pickButton = Button.builder(label("pick"), b -> togglePick(client, screen))
                    .bounds(right - 94, y, 90, 20).build();
            manageButton = Button.builder(label("manage"), b -> openEditor(client, screen))
                    .bounds(right, y, 92, 20).build();
            api.addWidget.invoke(screen, pickButton);
            api.addWidget.invoke(screen, manageButton);
            buttons(client);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
            return false;
        }
    }

    public boolean allowMouseClick(Screen screen, double x, double y, int button) {
        if (api == null || attached != screen || button != InputConstants.MOUSE_BUTTON_LEFT || selection.phase() == MapSelection.Phase.INACTIVE) return true;
        var client = Minecraft.getInstance();
        try {
            View scope = view(client, screen, true);
            if (!selection.validIn(scope) || api.popup.get(screen) != null || api.hiddenUi.getBoolean(null)) return true;
            for (GuiEventListener child : screen.children()) {
                if (child instanceof AbstractWidget widget && GuiCompat.visible(widget) && child.isMouseOver(x, y)) return true;
            }
            var window = client.getWindow();
            var corner = MapProjection.pick(x, y, window.getGuiScaledWidth(), window.getGuiScaledHeight(),
                    window.getWidth(), window.getHeight(), api.cameraX.getDouble(screen), api.cameraZ.getDouble(screen),
                    api.scale.getDouble(screen));
            if (corner == null) return true;
            var corners = selection.pick(scope, corner.x(), corner.z());
            if (corners != null) ClientUi.setScreen(client, RegionScreen.fromMap(screen, scope.bucket(), corners.first(),
                    corners.second(), () -> stillInView(client, screen, scope)));
            else buttons(client);
            return false;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
            return true;
        }
    }

    public void tick() {
        verifyInstallation();
        if (api == null) return;
        if (renderFailure != null) {
            unavailable(renderFailure);
            renderFailure = null;
            return;
        }
        var client = Minecraft.getInstance();
        try {
            if (attached != ClientUi.screen(client)) {
                selection.cancel();
                attached = null;
                pickButton = manageButton = null;
            } else if (attached != null) buttons(client);
            var bucket = currentBucket.get();
            ResourceKey<Level> dimension = currentDimension.get();
            if (!live(client, bucket, dimension)) {
                close();
                return;
            }
            var regions = List.copyOf(bucket.regions());
            var old = frame;
            if (old.bucket() != bucket || !old.regions().equals(regions)) {
                List<Object> lines = new ArrayList<>(regions.size() * 4);
                for (Region region : regions) for (var edge : RegionGeometry.border(region)) {
                    lines.add(api.line.newInstance(edge.x1(), edge.z1(), edge.x2(), edge.z2()));
                }
                frame = new Frame(bucket, dimension, regions, List.copyOf(lines));
                if (feature != null) api.invalidate.invoke(feature);
            }
            if (feature == null) registerLines();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
        }
    }

    public void close() {
        frame = Frame.EMPTY;
        if (feature != null) {
            try {
                if (api.getFeature.invoke(registry, FEATURE_ID) == feature) api.unregister.invoke(registry, FEATURE_ID);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "Could not unregister the StashRoute map overlay", failure);
            } finally {
                feature = registry = null;
            }
        }
    }

    private static int toolbarY(Screen screen, int left, int right, int height) {
        for (int y = 6; y + 20 <= Math.min(116, height - 8); y += 22) {
            final int row = y;
            if (screen.children().stream().noneMatch(c -> c instanceof AbstractWidget w && GuiCompat.visible(w)
                    && w.getX() < right && left < w.getX() + w.getWidth()
                    && w.getY() < row + 20 && row < w.getY() + w.getHeight())) return y;
        }
        return -1;
    }

    private void buttons(Minecraft client) throws ReflectiveOperationException {
        if (pickButton == null || manageButton == null) return;
        View scope = view(client, attached, true);
        selection.validIn(scope);
        pickButton.active = manageButton.active = scope != null;
        var tip = scope == null ? Tooltip.create(label("unavailable")) : null;
        pickButton.setTooltip(tip);
        manageButton.setTooltip(tip);
        pickButton.setMessage(label(switch (selection.phase()) {
            case INACTIVE -> "pick";
            case FIRST -> "first";
            case SECOND -> "second";
        }));
    }

    private void togglePick(Minecraft client, Screen screen) {
        try {
            View scope = view(client, screen, true);
            if (scope != null && selection.phase() == MapSelection.Phase.INACTIVE) selection.begin(scope);
            else selection.cancel();
            buttons(client);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
        }
    }

    private void openEditor(Minecraft client, Screen screen) {
        try {
            View scope = view(client, screen, true);
            if (scope == null || client.player == null) return;
            selection.cancel();
            var pos = client.player.blockPosition();
            ClientUi.setScreen(client, RegionScreen.fromMap(screen, scope.bucket(),
                    RegionGeometry.clampCorner(pos.getX(), pos.getZ()), null, () -> stillInView(client, screen, scope)));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
        }
    }

    private boolean stillInView(Minecraft client, Screen screen, View expected) {
        try { return api != null && expected.equals(view(client, screen, false)); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException failure) { unavailable(failure); return false; }
    }

    private View view(Minecraft client, Screen screen, boolean checkRendered) throws ReflectiveOperationException {
        var bucket = currentBucket.get();
        var dimension = currentDimension.get();
        if (!live(client, bucket, dimension) || screen == null || !api.guiMap.isInstance(screen)
                || (checkRendered && ClientUi.screen(client) != screen)) return null;
        Object session = api.worldMapSession.invoke(null, client.player);
        if (session == null || !(boolean)api.sessionUsable.invoke(session)) return null;
        Object processor = api.sessionProcessor.invoke(session);
        if (processor == null || processor != api.guiProcessor.invoke(screen) || !(boolean)api.processorUsable.invoke(processor)) return null;
        Object world = api.processorWorld.invoke(processor);
        // Xaero's mainWorld is the concrete ClientLevel; getMapWorld() is its map-data wrapper.
        if (world == null || api.mainWorld.get(processor) != client.level || (boolean)api.cacheOnly.invoke(world)
                || !dimension.equals(api.mapCurrentDim.invoke(world)) || !dimension.equals(api.mapFutureDim.invoke(world))) return null;
        Object dim = api.mapDimension.invoke(world);
        if (dim == null || !dimension.equals(api.dimensionId.invoke(dim))) return null;
        Object profile = api.currentProfile.invoke(dim);
        // Xaero uses the empty string for the root map profile. It still must match the selected and drawn view.
        if (!(profile instanceof String id)) return null;
        Object selectedMap = api.selectedMapKey.invoke(dim);
        if (selectedMap == null || !id.equals(api.mapKeyProfile.invoke(selectedMap))) return null;
        if (!Objects.equals(api.playerMapKey.invoke(dim), selectedMap)) {
            boolean multiplayer = (boolean)api.isMultiplayer.invoke(world);
            if (multiplayer ? !api.isLiveSingleProfile(world, dim, id) : !(boolean)api.autoSelected.invoke(dim)) {
                return null;
            }
        }
        if (checkRendered && (!dimension.equals(api.renderedDim.get(screen)) || !id.equals(api.renderedProfile.get(screen)))) return null;
        return new View(bucket, client.level, client.player, world, dimension, id);
    }

    private void registerLines() throws ReflectiveOperationException {
        Object manager = api.drawManager.get(null);
        if (manager == null) return;
        Object candidate = api.registry.invoke(manager);
        if (candidate == null || api.getFeature.invoke(candidate, FEATURE_ID) != null) return;
        XaeroView resolved = api;
        Object supplier = proxy(resolved.lineSupplier, (p, m, args) -> {
            Frame current = frame;
            return m.getName().equals("getLines") && current.dimension() != null
                    && current.dimension().equals(args[3]) ? current.lines() : List.of();
        });
        // XaeroPlus scales this value by the framebuffer scale and 16; it isn't in screen pixels.
        Object width = proxy(resolved.floatSupplier, (p, m, args) -> 0.10f);
        Object delegate = resolved.createLines.invoke(null, FEATURE_ID, supplier, (IntSupplier)() -> 0xE95FFFCB, width, 750);
        Object wrapper = proxy(resolved.drawFeature, (p, m, args) -> {
            boolean rendering = m.getName().equals("render");
            if (rendering && (renderFailure != null || !visible(resolved, args[0]))) return null;
            try { return m.invoke(delegate, args); }
            catch (InvocationTargetException failure) {
                Throwable cause = failure.getCause();
                if (!rendering || !(cause instanceof RuntimeException || cause instanceof LinkageError)) throw cause;
                renderFailure = cause;
                return null;
            }
        });
        api.register.invoke(candidate, wrapper);
        registry = candidate;
        feature = wrapper;
    }

    private boolean visible(XaeroView resolved, Object drawContext) {
        var client = Minecraft.getInstance();
        var current = frame;
        if (api != resolved || current.lines().isEmpty() || !live(client, current.bucket(), current.dimension())
                || currentBucket.get() != current.bucket()) return false;
        try {
            if ((boolean)resolved.worldmapContext.invoke(drawContext)) {
                return view(client, ClientUi.screen(client), true) != null;
            }
            Object session = resolved.minimapSession.invoke(null, client.player);
            if (session == null) return false;
            Object processor = resolved.minimapProcessor.invoke(session);
            if (processor == null || !current.dimension().equals(resolved.minimapLastDim.invoke(processor))) return false;
            Object modSession = resolved.minimapModule.invoke(processor);
            Object state = modSession == null ? null : resolved.minimapWorldState.invoke(modSession);
            if (state == null) return false;
            Object path = resolved.minimapAutoPath.invoke(state);
            return path != null && path.equals(resolved.minimapCurrentPath.invoke(state));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            // The registry is iterating; disable and unregister at the next client tick.
            renderFailure = failure;
            return false;
        }
    }

    private static boolean live(Minecraft client, WarehouseStore.Bucket bucket, ResourceKey<Level> dimension) {
        return bucket != null && dimension != null && client.isSameThread() && client.getConnection() != null
                && client.player != null && client.level != null && dimension.equals(client.level.dimension());
    }

    private void verifyInstallation() {
        if (checked) return;
        checked = true;
        try {
            var loader = FabricLoader.getInstance();
            if (XaeroCompatibility.matches(id -> loader.getModContainer(id)
                    .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null))) api = new XaeroView();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            unavailable(failure);
        }
    }

    private void unavailable(Throwable failure) {
        close();
        selection.cancel();
        if (pickButton != null) pickButton.active = false;
        if (manageButton != null) manageButton.active = false;
        api = null;
        LOGGER.log(System.Logger.Level.WARNING, "Optional Xaero integration is unavailable; use the coordinate editor", failure);
    }

    private static Component label(String key) { return Component.translatable("stashroute.map." + key); }

    private static Object proxy(Class<?> type, InvocationHandler hook) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return switch (m.getName()) {
                case "hashCode" -> System.identityHashCode(p);
                case "equals" -> p == a[0];
                case "toString" -> FEATURE_ID + ":" + type.getSimpleName();
                default -> throw new UnsupportedOperationException(m.toString());
            };
            return hook.invoke(p, m, a);
        });
    }

    private record View(WarehouseStore.Bucket bucket, ClientLevel level, LocalPlayer player, Object mapWorld,
                        ResourceKey<Level> dimension, String profile) {}
    private record Frame(WarehouseStore.Bucket bucket, ResourceKey<Level> dimension, List<Region> regions, List<Object> lines) {
        static final Frame EMPTY = new Frame(null, null, List.of(), List.of());
    }
}

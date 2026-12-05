package dev.stashroute.map;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;

/** Resolve the optional bridge by its actual binary contract, before installing any callbacks. */
final class XaeroView {
    final Class<?> guiMap, drawFeature, lineSupplier, floatSupplier;
    final Field mainWorld, renderedDim, renderedProfile, popup, hiddenUi, cameraX, cameraZ, scale, drawManager,
            currentWritable, futureWritable;
    final Method worldMapSession, sessionUsable, sessionProcessor, guiProcessor, addWidget, processorWorld,
            processorUsable, cacheOnly, mapCurrentDim, mapFutureDim, mapDimension, dimensionId, currentProfile,
            playerMapKey, selectedMapKey, mapKeyProfile, isMultiplayer, autoSelected, currentMode, futureMode, registry, register,
            getFeature, unregister, createLines, invalidate, worldmapContext, minimapSession, minimapProcessor,
            minimapModule, minimapLastDim, minimapWorldState, minimapAutoPath, minimapCurrentPath;
    final Constructor<?> line;

    XaeroView() throws ReflectiveOperationException {
        guiMap = type("xaero.map.gui.GuiMap");
        var worldMap = type("xaero.map.WorldMapSession");
        var processor = type("xaero.map.MapProcessor");
        var world = type("xaero.map.world.MapWorld");
        var dimension = type("xaero.map.world.MapDimension");
        var node = type("xaero.map.world.MapConnectionNode");
        worldMapSession = worldMap.getMethod("getForPlayer", LocalPlayer.class);
        sessionUsable = worldMap.getMethod("isUsable");
        sessionProcessor = worldMap.getMethod("getMapProcessor");
        guiProcessor = guiMap.getMethod("getMapProcessor");
        addWidget = guiMap.getMethod("addRenderableWidget", GuiEventListener.class);
        processorWorld = processor.getMethod("getMapWorld");
        processorUsable = processor.getMethod("isMapWorldUsable");
        mainWorld = field(processor, "mainWorld");
        cacheOnly = world.getMethod("isCacheOnlyMode");
        mapCurrentDim = world.getMethod("getCurrentDimensionId");
        mapFutureDim = world.getMethod("getFutureDimensionId");
        mapDimension = world.getMethod("getCurrentDimension");
        dimensionId = dimension.getMethod("getDimId");
        currentProfile = dimension.getMethod("getCurrentMultiworld");
        playerMapKey = dimension.getMethod("getPlayerMapKey");
        selectedMapKey = dimension.getMethod("getSelectedMapKeyUnsynced");
        mapKeyProfile = node.getMethod("getMw");
        isMultiplayer = world.getMethod("isMultiplayer");
        autoSelected = dimension.getMethod("isAutoSelected");
        currentMode = world.getMethod("getCurrentMultiworldType");
        futureMode = world.getMethod("getFutureMultiworldType", dimension);
        currentWritable = dimension.getField("currentMultiworldWritable");
        futureWritable = dimension.getField("futureMultiworldWritable");
        renderedDim = field(guiMap, "lastViewedDimensionId");
        renderedProfile = field(guiMap, "lastViewedMultiworldId");
        popup = field(guiMap, "rightClickMenu");
        hiddenUi = guiMap.getField("hiddenUI");
        cameraX = field(guiMap, "cameraX");
        cameraZ = field(guiMap, "cameraZ");
        scale = field(guiMap, "scale");

        String rendering = "xaeroplus.feature.render.";
        drawFeature = type(rendering + "DrawFeature");
        lineSupplier = type(rendering + "line.LineSupplier");
        floatSupplier = type("xaeroplus.util.FloatSupplier");
        drawManager = type("xaeroplus.Globals").getField("drawManager");
        registry = type(rendering + "DrawManager").getMethod("registry");
        var featureRegistry = type(rendering + "DrawFeatureRegistry");
        register = featureRegistry.getMethod("register", drawFeature);
        getFeature = featureRegistry.getMethod("get", String.class);
        unregister = featureRegistry.getMethod("unregister", String.class);
        createLines = type(rendering + "DrawFeatureFactory").getMethod("lines", String.class, lineSupplier,
                IntSupplier.class, floatSupplier, int.class);
        invalidate = drawFeature.getMethod("invalidateCache");
        var context = type(rendering + "DrawContext");
        worldmapContext = context.getMethod("worldmap");
        // The proxies index the getLines/render arguments and supply specific return types.
        // Refuse changed or additional callbacks here, not while the renderer is iterating.
        requireCallbacks(lineSupplier, callback(lineSupplier, "getLines", List.class,
                int.class, int.class, int.class, ResourceKey.class));
        requireCallbacks(floatSupplier, callback(floatSupplier, "getFloat", float.class));
        requireCallbacks(drawFeature, callback(drawFeature, "id", String.class), callback(drawFeature, "render", void.class, context),
                callback(drawFeature, "invalidateCache", void.class), callback(drawFeature, "close", void.class));
        line = type(rendering + "line.Line").getConstructor(int.class, int.class, int.class, int.class);

        var minimap = type("xaero.common.XaeroMinimapSession");
        var minimapProcessorClass = type("xaero.common.minimap.MinimapProcessor");
        var minimapModuleClass = type("xaero.hud.minimap.module.MinimapSession");
        var minimapStateClass = type("xaero.hud.minimap.world.state.MinimapWorldState");
        minimapSession = minimap.getMethod("getForPlayer", LocalPlayer.class);
        minimapProcessor = minimap.getMethod("getMinimapProcessor");
        minimapModule = minimapProcessorClass.getMethod("getSession");
        minimapLastDim = minimapProcessorClass.getMethod("getLastMapDimension");
        minimapWorldState = minimapModuleClass.getMethod("getWorldState");
        minimapAutoPath = minimapStateClass.getMethod("getAutoWorldPath");
        minimapCurrentPath = minimapStateClass.getMethod("getCurrentWorldPath");
    }

    boolean isLiveSingleProfile(Object world, Object dimension, String profile) throws ReflectiveOperationException {
        // In Xaero's Single mode the live map is the writable default, even if getPlayerMapKey returns a spawn key.
        // Both current and future views must agree; a manually selected or read-only profile is not the live map.
        return "mw$default".equals(profile)
                && (int)currentMode.invoke(world) == 0 && (int)futureMode.invoke(world, dimension) == 0
                && currentWritable.getBoolean(dimension) && futureWritable.getBoolean(dimension);
    }

    static Method callback(Class<?> owner, String name, Class<?> result, Class<?>... args) throws NoSuchMethodException {
        Method method = owner.getMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers())) throw new NoSuchMethodException(method.toString());
        return method;
    }

    static void requireCallbacks(Class<?> owner, Method... supported) throws NoSuchMethodException {
        if (!owner.isInterface()) throw new NoSuchMethodException("Expected interface: " + owner.getName());
        var known = List.of(supported);
        for (Method method : owner.getMethods()) {
            if (!Modifier.isStatic(method.getModifiers()) && !known.contains(method)) throw new NoSuchMethodException(method.toString());
        }
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, XaeroView.class.getClassLoader());
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        if (!field.trySetAccessible()) throw new IllegalAccessException(type.getName() + "." + name);
        return field;
    }
}

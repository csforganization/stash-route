package dev.stashroute.qa;

import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;

/** Optional interactive smoke against the three exact, supplied client add-ons. */
final class XaeroSmoke {
    private static final String MAP = "xaero.map.gui.GuiMap";
    private static final String EDITOR = "dev.stashroute.map.RegionScreen";
    private static final String REGION = "QA rectangle";

    static void exercise(ClientGameTestContext ctx) {
        Map.of("xaeroworldmap", "1.47.2", "xaerominimap", "26.6.2", "xaeroplus", "2.37.2")
                .forEach((id, version) -> {
                    String actual = FabricLoader.getInstance().getModContainer(id)
                            .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("missing");
                    if (!version.equals(actual)) throw new AssertionError(id + ": expected " + version + ", got " + actual);
                });
        // Fresh options: M is the default World Map key. Wait for the live view to initialize.
        ctx.getInput().pressKey(GLFW.GLFW_KEY_M);
        ctx.waitFor(mc -> screenIs(mc.gui.screen(), MAP), 200);
        try {
            ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "gui.xaero_confirm")
                    || VanillaSmoke.labelIs(b, "stashroute.map.pick")) != null, 160);
        } catch (AssertionError failure) {
            throw new AssertionError(ctx.computeOnClient(XaeroSmoke::describeMap), failure);
        }
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "gui.xaero_confirm")) != null)) {
            // First visit to a server in Xaero's manual mode: use its actual confirmation button.
            if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.map.pick")) != null)) {
                throw new AssertionError("warehouse picking enabled before confirming the live Xaero map");
            }
            VanillaSmoke.clickButton(ctx, "gui.xaero_confirm");
            System.out.println("STASHROUTE_QA_XAERO_PROFILE_CONFIRMED");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.map.pick");
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.map.first")) != null, 100);
        pick(ctx, false);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.map.second")) != null, 100);
        pick(ctx, true);
        ctx.waitFor(mc -> screenIs(mc.gui.screen(), EDITOR), 100);
        List<String> picked = coordinates(ctx);
        if (Integer.parseInt(picked.get(0)) >= Integer.parseInt(picked.get(2))
                || Integer.parseInt(picked.get(1)) >= Integer.parseInt(picked.get(3))) {
            throw new AssertionError("two map clicks should pick distinct NW and SE block corners: " + picked);
        }
        ctx.getInput().typeChars(REGION);
        literal(ctx, "保存");
        row(ctx);
        if (!picked.equals(coordinates(ctx))) throw new AssertionError("map-picked corners did not round-trip through the region list");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        ctx.waitTick();
        literal(ctx, "返回");
        ctx.waitFor(mc -> screenIs(mc.gui.screen(), MAP), 100);
        ctx.waitFor(mc -> overlayRegistered(), 160);
        ctx.waitTicks(20); // Actual rendered map frames while a region is registered.
        VanillaSmoke.clickButton(ctx, "stashroute.map.manage");
        row(ctx);
        literal(ctx, "删除…");
        literal(ctx, "确认删除");
        ctx.waitFor(mc -> screenIs(mc.gui.screen(), EDITOR) && VanillaSmoke.findButton(mc,
                b -> b.getMessage().getString().startsWith(REGION + "  ·  ")) == null, 100);
        literal(ctx, "返回");
        VanillaSmoke.closeToWorld(ctx);
        System.out.println("STASHROUTE_QA_XAERO_PASS pins=1.47.2/26.6.2/2.37.2 corners=" + picked + " registry=true deleted=true");
    }

    private static String describeMap(net.minecraft.client.Minecraft mc) {
        var screen = mc.gui.screen();
        if (!screenIs(screen, MAP)) return "Xaero map was replaced: " + screen;
        var widgets = screen.children().stream().filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast).map(w -> w.getMessage().getString() + ':' + w.active + '/' + w.visible).toList();
        String layout = "map=" + screen.width + 'x' + screen.height + " widgets=" + widgets;
        try {
            Object processor = call(screen, "getMapProcessor");
            Object world = call(processor, "getMapWorld");
            Object dimension = call(world, "getCurrentDimension");
            Object player = call(dimension, "getPlayerMapKey"), selected = call(dimension, "getSelectedMapKeyUnsynced");
            return layout + " playerLevel=" + mc.level.dimension() + " sameLiveLevel="
                    + (field(processor, "mainWorld") == mc.level) + " current=" + call(world, "getCurrentDimensionId")
                    + " future=" + call(world, "getFutureDimensionId") + " cacheOnly=" + call(world, "isCacheOnlyMode")
                    + " processorUsable=" + call(processor, "isMapWorldUsable") + " auto=" + call(dimension, "isAutoSelected")
                    + " rendered=" + field(screen, "lastViewedDimensionId") + ":'" + field(screen, "lastViewedMultiworldId")
                    + "' profile='" + call(dimension, "getCurrentMultiworld") + "' selected='"
                    + (selected == null ? null : call(selected, "getMw")) + "' player='" + (player == null ? null : call(player, "getMw"))
                    + "' sameProfileKey=" + java.util.Objects.equals(player, selected);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return layout + " (could not read Xaero view: " + failure + ')';
        }
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        var field = target.getClass().getDeclaredField(name);
        if (!field.trySetAccessible()) throw new IllegalAccessException(name);
        return field.get(target);
    }

    private static boolean screenIs(Object screen, String className) {
        return screen != null && screen.getClass().getName().equals(className);
    }

    private static void pick(ClientGameTestContext ctx, boolean far) {
        double[] xy = ctx.computeOnClient(mc -> {
            int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();
            var children = mc.gui.screen().children();
            for (double ratio : new double[] {.23, .28, .33, .38}) {
                double x = width * (far ? 1 - ratio : ratio), y = height * (far ? 1 - ratio : ratio);
                if (children.stream().noneMatch(c -> c instanceof AbstractWidget w && w.visible && c.isMouseOver(x, y))) {
                    return new double[] {x, y};
                }
            }
            throw new AssertionError("no unobstructed map pick point");
        });
        VanillaSmoke.clickGui(ctx, xy[0], xy[1]);
    }

    private static List<String> coordinates(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            var inputs = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            if (inputs.size() != 5) throw new AssertionError("expected name and four coordinate fields");
            return inputs.subList(1, 5).stream().map(EditBox::getValue).toList();
        });
    }

    private static void literal(ClientGameTestContext ctx, String label) {
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().equals(label), label);
    }

    private static void row(ClientGameTestContext ctx) {
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().startsWith(REGION + "  ·  "), REGION);
    }

    private static boolean overlayRegistered() {
        try {
            Object manager = Class.forName("xaeroplus.Globals").getField("drawManager").get(null);
            if (manager == null) return false;
            Object registry = manager.getClass().getMethod("registry").invoke(manager);
            return registry != null && registry.getClass().getMethod("get", String.class)
                    .invoke(registry, "stashroute_regions") != null;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("pinned XaeroPlus renderer signature changed", failure);
        }
    }
}

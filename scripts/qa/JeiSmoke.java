package dev.stashroute.qa;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Exercises both StashRoute controls alongside the pinned Fabric JEI ingredient list. */
final class JeiSmoke {
    private static final String VERSION = "30.48.0.244";
    private static final String CLASSIFICATION = "dev.stashroute.client.ClassificationScreen";
    static final String LONG_TITLE = "QA Warehouse With A Long Custom Name";

    static void exercise(ClientGameTestContext ctx) {
        requireVersion("minecraft", "26.2");
        requireVersion("jei", VERSION);
        int moved = ctx.computeOnClient(mc -> {
            check(mc.gui.screen() == null && mc.player != null && mc.getSingleplayerServer() == null
                            && mc.getConnection() != null && !mc.getConnection().getConnection().isMemoryConnection(),
                    "JEI probe must start in the TCP guest world with no screen open");
            return VanillaSmoke.chestIron(mc.player.getInventory());
        });
        check(moved == 18 || moved == 24, "expected one withdrawn fixture stack, got " + moved);

        ctx.getInput().pressKey(opts -> opts.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        var jei = ctx.computeOnClient(mc -> JeiAccess.resolve());
        checkAndClick(ctx, jei, InventoryScreen.class, "stashroute.open", VanillaSmoke.WAREHOUSE, false);
        VanillaSmoke.closeToWorld(ctx);

        // Force a six-row fixture into the compact strip and verify the actual custom title is long.
        ctx.runOnClient(mc -> {
            mc.options.guiScale().set(2);
            mc.getWindow().setWindowed(840, 490);
        });
        ctx.waitFor(mc -> mc.getWindow().getGuiScaledHeight() >= 222 && mc.getWindow().getGuiScaledHeight() < 264, 100);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.LEFT, 6, 42 - moved);
        ctx.runOnClient(mc -> {
            check(LONG_TITLE.equals(mc.gui.screen().getTitle().getString()), "fixture is missing its custom chest name");
            check(mc.font.width(LONG_TITLE) > 83, "fixture title would not exercise the old overlap");
        });
        checkAndClick(ctx, jei, ContainerScreen.class, "stashroute.classify.button", CLASSIFICATION, true);
        check(ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc,
                b -> VanillaSmoke.labelIs(b, "stashroute.classify.unclassify")) != null),
                "fixture chest should already be classified");
        exerciseItemPicker(ctx);
        VanillaSmoke.closeToWorld(ctx);
        System.out.println("STASHROUTE_QA_JEI_PASS version=" + VERSION + " compactTitle=true itemTooltip=true");
    }

    private static void exerciseItemPicker(ClientGameTestContext ctx) {
        var iron = new ItemStack(Items.IRON_INGOT);
        double[] cell = ctx.computeOnClient(mc -> {
            Screen screen = mc.gui.screen();
            var search = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow(() -> new AssertionError("item rule did not expose a search field"));
            int body = Math.clamp(screen.width - 16, 72, 316);
            int columns = body / 20;
            int gridLeft = (screen.width - body) / 2 + (body - columns * 20) / 2;
            // The first item is immediately below the search row. Compute from what is actually displayed.
            return new double[] {gridLeft + 10, search.getY() + 34};
        });
        // Search by ID so the localized tooltip name cannot be mistaken for text in the search field.
        ctx.getInput().typeChars("iron_ingot");
        ctx.waitTick();
        VanillaSmoke.moveGui(ctx, cell);
        ctx.runOnClient(mc -> {
            Screen screen = mc.gui.screen();
            var off = extractedText(mc, screen, 0, 0);
            var on = extractedText(mc, screen, (int) cell[0], (int) cell[1]);
            String name = Screen.getTooltipFromItem(mc, iron).getFirst().getString();
            check(on.contains(name) && !off.contains(name), "hovered search result did not extract the vanilla item tooltip: " + on);
        });
        VanillaSmoke.clickGui(ctx, cell);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.show_selected");
        ctx.runOnClient(mc -> {
            String name = Screen.getTooltipFromItem(mc, iron).getFirst().getString();
            var text = extractedText(mc, mc.gui.screen(), (int) cell[0], (int) cell[1]);
            check(text.contains(name), "clicked item was not shown in the selected-only list: " + text);
        });
    }

    private static List<String> extractedText(Minecraft mc, Screen screen, int x, int y) {
        var state = new GuiRenderState();
        var graphics = new GuiGraphicsExtractor(mc, state, x, y);
        screen.extractRenderState(graphics, x, y, 0);
        graphics.extractDeferredElements(x, y, 0);
        var result = new ArrayList<String>();
        state.forEachText(entry -> {
            var text = new StringBuilder();
            try {
                var field = entry.getClass().getDeclaredField("text");
                if (!field.trySetAccessible()) throw new IllegalAccessException("text");
                ((FormattedCharSequence) field.get(entry)).accept((index, style, codepoint) -> {
                    text.appendCodePoint(codepoint);
                    return true;
                });
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Couldn't inspect vanilla GUI text extraction", e);
            }
            result.add(text.toString());
        });
        return result;
    }

    private static void checkAndClick(ClientGameTestContext ctx, JeiAccess jei,
                                      Class<? extends AbstractContainerScreen<?>> screenType,
                                      String key, String expectedScreen, boolean compact) {
        try {
            ctx.waitFor(mc -> screenType.isInstance(mc.gui.screen()) && jei.isListDisplayed()
                    && VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, key)) != null, 300);
        } catch (AssertionError failure) {
            throw new AssertionError("JEI ingredient list and " + key + " did not become visible on "
                    + screenType.getSimpleName(), failure);
        }
        double[] center = ctx.computeOnClient(mc -> {
            var screen = screenType.cast(mc.gui.screen());
            var button = VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, key));
            check(button != null, "button disappeared: " + key);
            var bounds = new Bounds(button.getX(), button.getY(), button.getWidth(), button.getHeight());
            int left = vanillaInt(screen, "leftPos");
            int right = left + vanillaInt(screen, "imageWidth");
            int top = vanillaInt(screen, "topPos");
            check(bounds.width() > 0 && bounds.height() > 0 && bounds.x() >= 0 && bounds.y() >= 0
                            && bounds.right() <= screen.width && bounds.bottom() <= screen.height,
                    key + " is clipped by the " + screen.width + 'x' + screen.height + " screen: " + bounds);
            check(bounds.x() >= left && bounds.right() <= right, key + " leaves the vanilla panel column: " + bounds);
            if (compact) {
                check(top < 22 && bounds.y() >= top + 18, "compact button overlaps the custom title: " + bounds);
                var menu = ((ContainerScreen) screen).getMenu();
                for (var slot : menu.slots) {
                    var slotHit = new Bounds(left + slot.x - 1, top + slot.y - 1, 18, 18);
                    check(!bounds.intersects(slotHit), "compact button hits a live item slot: " + bounds + " vs. " + slotHit);
                }
            } else {
                check(bounds.y() >= top - bounds.height() - 4 && bounds.bottom() <= top + 18,
                        key + " " + bounds + " is outside the vanilla header: top=" + top);
            }

            var overlay = jei.overlay();
            check(overlay != null && overlay.isListDisplayed(), "JEI ingredient list disappeared on " + key);
            // Positive control: verify there is a live right-side hit region before testing for overlap.
            boolean rightHit = false;
            for (int x = right; x < screen.width && !rightHit; x += 4) {
                for (int y = 0; y < screen.height && !rightHit; y += 4) {
                    rightHit = overlay.isMouseOver(x + .5, y + .5);
                }
            }
            check(rightHit, "no JEI ingredient-list hit region right of the vanilla panel on " + key);
            for (int y = bounds.y(); y < bounds.bottom(); y++) {
                for (int x = bounds.x(); x < bounds.right(); x++) {
                    if (overlay.isMouseOver(x + .5, y + .5)) {
                        throw new AssertionError(key + " overlaps JEI at GUI (" + x + ',' + y + "): " + bounds);
                    }
                }
            }
            return new double[] {bounds.x() + bounds.width() / 2.0, bounds.y() + bounds.height() / 2.0};
        });
        VanillaSmoke.clickGui(ctx, center);
        ctx.waitFor(mc -> mc.gui.screen() != null && expectedScreen.equals(mc.gui.screen().getClass().getName()), 100);
    }

    private record Bounds(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean intersects(Bounds other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    private record JeiAccess(Method runtime, Method ingredientList) {
        static JeiAccess resolve() {
            return new JeiAccess(method(jeiClass("mezz.jei.common.Internal"), "getOptionalJeiRuntime"),
                    method(jeiClass("mezz.jei.api.runtime.IJeiRuntime"), "getIngredientListOverlay"));
        }

        Overlay overlay() {
            var liveRuntime = (Optional<?>) invoke(runtime, null);
            if (liveRuntime.isEmpty()) return null;
            var actual = invoke(ingredientList, liveRuntime.get());
            check(actual != null, "JEI runtime has no ingredient list overlay");
            return new Overlay(actual, method(actual.getClass(), "isListDisplayed"),
                    method(actual.getClass(), "isMouseOver", double.class, double.class));
        }

        boolean isListDisplayed() {
            var list = overlay();
            return list != null && list.isListDisplayed();
        }
    }

    private record Overlay(Object actual, Method displayed, Method hover) {
        boolean isListDisplayed() { return (boolean) invoke(displayed, actual); }
        boolean isMouseOver(double x, double y) { return (boolean) invoke(hover, actual, x, y); }
    }

    private static Class<?> jeiClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("JEI " + VERSION + " is missing " + name, e);
        }
    }

    private static Method method(Class<?> owner, String name, Class<?>... args) {
        try {
            return owner.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("JEI " + VERSION + " method not found: " + owner.getName() + '#' + name, e);
        }
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("JEI " + VERSION + " invocation failed: " + method, e);
        }
    }

    private static int vanillaInt(AbstractContainerScreen<?> screen, String name) {
        try {
            var field = AbstractContainerScreen.class.getDeclaredField(name);
            if (!field.trySetAccessible()) throw new IllegalAccessException(name);
            return field.getInt(screen);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Couldn't read Minecraft 26.2 container geometry: " + name, e);
        }
    }

    private static void requireVersion(String modId, String expected) {
        var actual = FabricLoader.getInstance().getModContainer(modId)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("missing");
        check(expected.equals(actual), modId + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

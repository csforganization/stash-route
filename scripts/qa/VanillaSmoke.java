package dev.stashroute.qa;

import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** Uses actual Minecraft client/input/menu synchronization with a throwaway server. */
public final class VanillaSmoke implements FabricClientGameTest {
    static final BlockPos LEFT = new BlockPos(1, -59, -2);
    static final BlockPos RIGHT = new BlockPos(0, -59, -2);
    static final BlockPos SPAWN = new BlockPos(0, -59, 0);
    static final String WAREHOUSE = "dev.stashroute.panel.WarehouseScreen";

    @Override
    public void runTest(ClientGameTestContext context) {
        boolean withMod = Boolean.parseBoolean(System.getenv("QA_EXPECT_STASHROUTE"));
        check(FabricLoader.getInstance().isModLoaded("stashroute") == withMod, "unexpected mod loading state");
        String role = System.getenv("QA_LOOPBACK_ROLE");
        if ("restart".equals(role)) {
            check(withMod, "restart probe needs the subject JAR");
            HeldActionsSmoke.checkRestoredBindings(context);
            return;
        }
        if ("host".equals(role)) {
            check(!withMod, "the loopback host must not load StashRoute");
            LoopbackSmoke.host(context);
            return;
        }
        if ("guest".equals(role)) {
            LoopbackSmoke.guest(context, withMod);
            return;
        }
        try (var world = context.worldBuilder().setUseConsistentSettings(true)
                .adjustSettings(ui -> ui.setSeed("2620262")).create()) {
            var server = world.getServer();
            fixture(server);
            server.runCommand("clear @a");
            server.runCommand("gamemode survival @a");
            server.runCommand("tp @a 0.5 -59 0.5 180 0");
            int withdrawn = exercise(context, withMod);
            server.waitFor(s -> chestIron(s.getPlayerList().getPlayers().getFirst().getInventory()) == withdrawn
                    && stock(s) == 42 - withdrawn, 100);
            System.out.println("STASHROUTE_QA_VANILLA_SMOKE_PASS rows=6 total=42 serverConfirmed=" + withdrawn);
        }
    }

    static int exercise(ClientGameTestContext context, boolean withMod) {
        context.waitFor(mc -> mc.player != null && mc.player.blockPosition().equals(SPAWN)
                && mc.gui.screen() == null, 200);
        if (withMod) {
            assertDedup(context);
        }
        openChest(context, LEFT, 42);
        int withdrawn = context.computeOnClient(mc -> {
            var menu = ((ContainerScreen) mc.gui.screen()).getMenu();
            for (int slot = 0; slot < 54; slot++) {
                ItemStack stack = menu.getSlot(slot).getItem();
                if (stack.is(Items.IRON_INGOT)) {
                    int count = stack.getCount();
                    mc.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.QUICK_MOVE, mc.player);
                    return count;
                }
            }
            throw new AssertionError("fixture did not have an iron stack");
        });
        context.waitFor(mc -> menuIron(mc) == 42 - withdrawn, 100);
        return withdrawn;
    }

    private static void assertDedup(ClientGameTestContext context) {
        // Classify both entrances using the actual UI, not the store API.
        classify(context, LEFT, 6, 42);
        classify(context, RIGHT, 6, 42);
        check("42".equals(selectStockMaximum(context)), "classifying both halves must display 42");
        closeToWorld(context);
        // Opening the same menu once more with all 42 iron verifies no side effect.
        System.out.println("STASHROUTE_QA_MOD_DEDUP_PASS iron=42");
    }

    static void classify(ClientGameTestContext context, BlockPos pos, int rows, int expected) {
        openStorage(context, pos, rows, expected);
        clickButton(context, "stashroute.classify.button");
        clickButton(context, "stashroute.classify.save");
        context.waitForScreen(ContainerScreen.class);
        closeToWorld(context);
    }

    static void openWarehouse(ClientGameTestContext context) {
        context.getInput().pressKey(opts -> opts.keyInventory);
        context.waitForScreen(InventoryScreen.class);
        clickButton(context, "stashroute.open");
        context.waitFor(mc -> screenIs(mc, WAREHOUSE), 100);
    }

    static String selectStockMaximum(ClientGameTestContext context) {
        openWarehouse(context);
        clickGui(context, board(context).stock(0));
        clickButton(context, "stashroute.panel.maximum");
        return amountValue(context);
    }

    static String amountValue(ClientGameTestContext context) {
        return context.computeOnClient(mc -> mc.gui.screen().children().stream()
                .filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .findFirst().orElseThrow(() -> new AssertionError("expected warehouse amount editor")).getValue());
    }

    /** Visible panel geometry in GUI pixels, mirroring PanelLayout.atSize in the tested version. */
    record Board(int left, int top, int cell, int rows) {
        double[] stock(int index) {
            return new double[] {column(index), top + 62 + (index / 9 + .5) * cell};
        }
        double[] inventory(int index) {
            int y = top + 95 + rows * cell;
            return new double[] {column(index), (index < 9 ? y + 3 * cell + 3 : y + (index / 9 - 1) * cell) + cell / 2.0};
        }
        double[] queue(int index) {
            return new double[] {left + 9 * cell + 16, top + 51 + index * 20 + 9};
        }
        private double column(int index) { return left + (index % 9 + .5) * cell; }
    }

    static Board board(ClientGameTestContext context) {
        return context.computeOnClient(mc -> {
            int w = mc.getWindow().getGuiScaledWidth();
            int h = mc.getWindow().getGuiScaledHeight();
            int body = Math.min(352, w - 12);
            int cell = Math.clamp((body - 104) / 9, 18, 20);
            int rows = Math.clamp((h - 120 - 4 * cell) / cell, 1, 3);
            int top = Math.max(4, (h - 112 - (4 + rows) * cell) / 2);
            return new Board((w - body) / 2, top, cell, rows);
        });
    }

    static int stock(MinecraftServer s) {
        return chestIron((Container) s.overworld().getBlockEntity(LEFT))
                + chestIron((Container) s.overworld().getBlockEntity(RIGHT));
    }

    static void fixture(TestServerContext server) {
        server.runCommand("fill -4 -60 -4 4 -60 4 minecraft:stone");
        server.runCommand("fill -4 -59 -4 4 -56 4 minecraft:air");
        if (System.getenv("QA_LOOPBACK_DIR") != null && LoopbackSmoke.signalled("large-barrel")) {
            server.runCommand("carpet largeBarrel true");
            server.runCommand("setblock 1 -59 -2 minecraft:barrel[facing=east]");
            server.runCommand("setblock 0 -59 -2 minecraft:barrel[facing=west]");
            server.runCommand("setblock 0 -59 2 minecraft:barrel[facing=west]");
            server.runCommand("setblock 1 -59 2 minecraft:barrel[facing=east]");
            server.runCommand("setblock -2 -59 -2 minecraft:barrel[facing=west]");
            server.runCommand("setblock -1 -59 -2 minecraft:barrel[facing=east]");
        } else {
            server.runCommand("setblock 1 -59 -2 minecraft:chest[facing=south,type=left,waterlogged=false]");
            server.runCommand("setblock 0 -59 -2 minecraft:chest[facing=south,type=right,waterlogged=false]");
        }
        server.runCommand("item replace block 1 -59 -2 container.0 with minecraft:iron_ingot 18");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:iron_ingot 24");
    }

    private static void openChest(ClientGameTestContext context, BlockPos half, int expected) {
        openStorage(context, half, 6, expected);
    }

    static void openStorage(ClientGameTestContext context, BlockPos pos, int rows, int expected) {
        context.getInput().lookAt(pos);
        context.waitTick();
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        context.waitFor(mc -> menuIron(mc, rows) == expected, 100);
    }

    private static int menuIron(Minecraft mc) { return menuIron(mc, 6); }

    private static int menuIron(Minecraft mc, int rows) {
        if (!(mc.gui.screen() instanceof ContainerScreen s) || s.getMenu().getRowCount() != rows) return -1;
        return s.getMenu().slots.stream().limit(rows * 9L).map(slot -> slot.getItem()).filter(stack -> stack.is(Items.IRON_INGOT))
                .mapToInt(ItemStack::getCount).sum();
    }

    static int chestIron(Container container) {
        int count = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.is(Items.IRON_INGOT)) count += stack.getCount();
        }
        return count;
    }

    static void closeToWorld(ClientGameTestContext context) {
        for (int i = 0; i < 4 && !context.computeOnClient(mc -> mc.gui.screen() == null); i++) {
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            context.waitTick();
        }
        check(context.computeOnClient(mc -> mc.gui.screen() == null), "expected the world with no GUI");
    }

    private static boolean screenIs(Minecraft mc, String className) {
        return mc.gui.screen() != null && mc.gui.screen().getClass().getName().equals(className);
    }

    static void clickButton(ClientGameTestContext context, String translationKey) {
        clickButtonMatching(context, b -> labelIs(b, translationKey), translationKey);
    }

    static boolean labelIs(Button button, String key) {
        return button.getMessage().getContents() instanceof TranslatableContents label && key.equals(label.getKey());
    }

    static void clickButtonMatching(ClientGameTestContext context, Predicate<Button> match, String description) {
        context.waitFor(mc -> findButton(mc, match) != null, 160);
        double[] xy = context.computeOnClient(mc -> {
            Button button = findButton(mc, match);
            if (button == null) throw new AssertionError("button disappeared: " + description);
            return new double[] { button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0 };
        });
        clickGui(context, xy[0], xy[1]);
    }

    static Button findButton(Minecraft mc, Predicate<Button> match) {
        if (mc.gui.screen() == null) return null;
        return mc.gui.screen().children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.active && b.visible).filter(match).findFirst().orElse(null);
    }

    static void clickGui(ClientGameTestContext context, double[] guiXY) {
        clickGui(context, guiXY[0], guiXY[1]);
    }

    static void clickGui(ClientGameTestContext context, double guiX, double guiY) {
        moveGui(context, new double[] {guiX, guiY});
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    static void moveGui(ClientGameTestContext context, double[] xy) {
        double[] windowXY = context.computeOnClient(mc -> {
            var w = mc.getWindow();
            return new double[] { xy[0] * w.getScreenWidth() / w.getGuiScaledWidth(),
                    xy[1] * w.getScreenHeight() / w.getGuiScaledHeight() };
        });
        context.getInput().setCursorPos(windowXY[0], windowXY[1]);
        context.waitTick();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package dev.stashroute.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

/** Real Category rule editing and transfers against a private integrated server over TCP. */
final class CategorySmoke {
    private static final String EDITOR = "dev.stashroute.client.ClassificationScreen";
    private static final BlockPos BARREL = new BlockPos(0, 80, 3);
    private static final BlockPos PLAYER = new BlockPos(0, 80, 0);
    private static final Identifier BUILDING = Identifier.withDefaultNamespace("building_blocks");
    private static final Identifier FUNCTIONAL = Identifier.withDefaultNamespace("functional_blocks");
    private static final Identifier TOOLS = Identifier.withDefaultNamespace("tools_and_utilities");
    private static final Identifier COMBAT = Identifier.withDefaultNamespace("combat");
    private static final String UBE_MOD = "ubesdelight";
    private static final Identifier UBE_TAB = Identifier.fromNamespaceAndPath(UBE_MOD, UBE_MOD);

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        await(ctx, "previous-menu-closed");
        // Do not leave a permissive destination from any preceding smoke phase in this dimension.
        for (BlockPos prior : List.of(VanillaSmoke.LEFT, VanillaSmoke.RIGHT, new BlockPos(0, -59, 2), new BlockPos(5, 80, 9))) {
            if (server.computeOnServer(s -> s.overworld().getBlockEntity(prior) instanceof Container)) {
                server.runCommand("setblock %d %d %d minecraft:air".formatted(prior.getX(), prior.getY(), prior.getZ()));
            }
        }
        server.runCommand("fill -2 79 -2 2 79 5 minecraft:stone");
        server.runCommand("fill -2 80 -2 2 83 5 minecraft:air");
        server.runCommand("setblock 0 80 3 minecraft:barrel[facing=north,open=false]");
        server.runCommand("clear " + guest);
        server.runCommand("execute in minecraft:overworld run tp " + guest + " 0.5 80 0.5 0 0");
        server.runOnServer(s -> {
            var barrel = (Container) s.overworld().getBlockEntity(BARREL);
            barrel.setItem(0, arrows(5));
            barrel.setItem(1, namedArrows());
            barrel.setChanged();
            var inv = s.getPlayerList().getPlayerByName(guest).getInventory();
            inv.setItem(9, planks());
            inv.setItem(10, tables());
            inv.setItem(11, arrows(4));
        });
        signal("ready");

        await(ctx, "saved");
        check(hasUbe() == Files.isRegularFile(ubeSelection()), "Ube's Delight must be loaded in both private JVMs or neither");
        ItemStack modItem = ItemStack.EMPTY;
        if (hasUbe()) {
            Identifier id = Identifier.fromNamespaceAndPath(UBE_MOD, Files.readString(ubeSelection()));
            var item = BuiltInRegistries.ITEM.getValue(id);
            check(item != null && item != Items.AIR, "guest selected an unregistered Ube's Delight item: " + id);
            modItem = new ItemStack(item, 2);
            ItemStack input = modItem.copy();
            server.runOnServer(s -> s.getPlayerList().getPlayerByName(guest).getInventory().setItem(12, input));
        }
        assertServer(server, guest, "after Save", List.of(arrows(5), namedArrows()), List.of(planks(), tables(), arrows(4), modItem));
        signal("input-ready");

        await(ctx, "deposited");
        assertServer(server, guest, "after deposits", List.of(arrows(5), namedArrows(), planks(), tables(), modItem), List.of(arrows(4)));
        signal("deposits-verified");

        await(ctx, "withdrawn");
        assertServer(server, guest, "after withdrawal", List.of(arrows(5), planks(), tables(), modItem), List.of(arrows(4), namedArrows()));
        System.out.println("STASHROUTE_QA_CATEGORY_SERVER_PASS deposited=7_named_oak_planks+3_crafting_tables"
                + " denied=4_arrows withdrawn=2_named_arrows retained=5_plain_arrows ube=" + modSummary(modItem));
        signal("verified");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        VanillaSmoke.closeToWorld(ctx);
        signal("previous-menu-closed");
        await(ctx, "ready");
        ctx.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD) && idle(mc)
                && mc.player.blockPosition().equals(PLAYER) && mc.player.onGround()
                && mc.level.getBlockState(BARREL).is(Blocks.BARREL)
                && ItemStack.matches(mc.player.getInventory().getItem(9), planks())
                && ItemStack.matches(mc.player.getInventory().getItem(10), tables())
                && ItemStack.matches(mc.player.getInventory().getItem(11), arrows(4)), 200);
        ctx.getInput().lookAt(BARREL);
        ctx.waitTick();
        ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof ContainerScreen s && s.getMenu().getRowCount() == 3
                && ItemStack.matches(s.getMenu().getSlot(0).getItem(), arrows(5))
                && ItemStack.matches(s.getMenu().getSlot(1).getItem(), namedArrows()), 100);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.button");
        VanillaSmoke.clickButton(ctx, "stashroute.rule.blacklist");
        VanillaSmoke.clickButton(ctx, "stashroute.rule.stack_size");
        awaitCategoryEditor(ctx);
        ctx.runOnClient(mc -> {
            for (Identifier id : List.of(BUILDING, FUNCTIONAL, TOOLS, COMBAT)) assertTab(mc, id);
            var entries = (Map<?, ?>) field(mc.gui.screen(), "categoryEntries");
            for (String name : List.of("search", "hotbar", "inventory")) {
                check(!entries.containsKey(Identifier.withDefaultNamespace(name)), "utility tab appeared as a category: " + name);
            }
            check(isMember(BUILDING, planks()) && !isMember(FUNCTIONAL, planks())
                    && isMember(FUNCTIONAL, tables()) && !isMember(BUILDING, tables())
                    && !isMember(BUILDING, arrows(4)) && !isMember(FUNCTIONAL, arrows(4)),
                    "fixture needs items unique to each chosen category plus an item in neither");
        });
        VanillaSmoke.clickButton(ctx, "stashroute.classify.save");
        ctx.waitFor(mc -> screenIs(mc, EDITOR) && field(mc.gui.screen(), "notice") instanceof Component notice
                && notice.getContents() instanceof TranslatableContents key
                && key.getKey().equals("stashroute.classify.empty_category"), 100);

        select(ctx, BUILDING);
        select(ctx, FUNCTIONAL);
        ItemStack modItem = ItemStack.EMPTY;
        Set<Identifier> selected = Set.of(BUILDING, FUNCTIONAL);
        if (hasUbe()) {
            modItem = ctx.computeOnClient(mc -> {
                assertTab(mc, UBE_TAB);
                check(!isMember(UBE_TAB, arrows(4)), "fixture needs arrows excluded from the Ube's Delight tab");
                return ubeInput();
            });
            Files.writeString(ubeSelection(), BuiltInRegistries.ITEM.getKey(modItem.getItem()).getPath());
            select(ctx, UBE_TAB);
            selected = Set.of(BUILDING, FUNCTIONAL, UBE_TAB);
        }
        assertSelected(ctx, selected);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.save");
        ctx.waitForScreen(ContainerScreen.class);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.button");
        awaitCategoryEditor(ctx);
        assertSelected(ctx, selected); // A new editor must read the rule saved by the previous one.
        VanillaSmoke.clickButton(ctx, "gui.cancel");
        VanillaSmoke.closeToWorld(ctx);
        signal("saved");
        await(ctx, "input-ready");
        if (!modItem.isEmpty()) {
            ItemStack expected = modItem;
            ctx.waitFor(mc -> ItemStack.matches(mc.player.getInventory().getItem(12), expected), 100);
        }

        VanillaSmoke.openWarehouse(ctx);
        enqueueMax(ctx, VanillaSmoke.board(ctx).inventory(9), planks());
        enqueueMax(ctx, VanillaSmoke.board(ctx).inventory(10), tables());
        if (!modItem.isEmpty()) enqueueMax(ctx, VanillaSmoke.board(ctx).inventory(12), modItem);
        enqueueMax(ctx, VanillaSmoke.board(ctx).inventory(11), arrows(4));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        Outcome denied = new Outcome(arrows(4), "DEPOSIT", "NO_MATCHING_CONTAINER", 0);
        List<Outcome> deposits = modItem.isEmpty()
                ? List.of(moved(planks(), "DEPOSIT"), moved(tables(), "DEPOSIT"), denied)
                : List.of(moved(planks(), "DEPOSIT"), moved(tables(), "DEPOSIT"), moved(modItem, "DEPOSIT"), denied);
        assertOutcomes(ctx, deposits);
        signal("deposited");
        await(ctx, "deposits-verified");

        // The same excluded type appears as two component-exact entries. Withdraw only the named stack.
        VanillaSmoke.openWarehouse(ctx);
        ctx.waitFor(mc -> stockIndex(mc, arrows(5)) >= 0 && stockIndex(mc, namedArrows()) >= 0, 100);
        int index = ctx.computeOnClient(mc -> stockIndex(mc, namedArrows()));
        enqueueMax(ctx, VanillaSmoke.board(ctx).stock(index), namedArrows());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        assertOutcomes(ctx, List.of(moved(namedArrows(), "WITHDRAW")));
        signal("withdrawn");
        await(ctx, "verified");
        System.out.println("STASHROUTE_QA_CATEGORY_PASS vanillaTabs=4 emptySave=rejected restored=" + selected
                + " deposits=OR excluded=NO_MATCHING_CONTAINER exactWithdrawal=2_named_arrows ube=" + modSummary(modItem));
    }

    private static void awaitCategoryEditor(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> screenIs(mc, EDITOR) && VanillaSmoke.findButton(mc,
                b -> VanillaSmoke.labelIs(b, "stashroute.rule.category")) != null, 100);
    }

    private static void assertTab(Minecraft mc, Identifier id) {
        var tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValue(id);
        Object entry = ((Map<?, ?>) field(mc.gui.screen(), "categoryEntries")).get(id);
        check(tab != null && tab.getType() == CreativeModeTab.Type.CATEGORY && entry != null, "missing real creative category " + id);
        String label = ((Component) call(entry, "name")).getString();
        check(!label.isBlank() && label.equals(tab.getDisplayName().getString())
                && (Integer) call(entry, "itemCount") > 0
                && ItemStack.matches((ItemStack) call(entry, "icon"), tab.getIconItem()),
                "category picker did not use the live name, icon and item population for " + id);
    }

    private static boolean isMember(Identifier id, ItemStack item) {
        return BuiltInRegistries.CREATIVE_MODE_TAB.getValue(id).getDisplayItems().stream().anyMatch(stack -> stack.is(item.getItem()));
    }

    private static ItemStack ubeInput() {
        // Choose a registered stack unique to the real Ube tab, not one admitted by either selected vanilla tab.
        return BuiltInRegistries.CREATIVE_MODE_TAB.getValue(UBE_TAB).getDisplayItems().stream()
                .filter(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(UBE_MOD))
                .map(stack -> new ItemStack(stack.getItem(), 2))
                .filter(stack -> stack.getMaxStackSize() >= 2 && !isMember(BUILDING, stack) && !isMember(FUNCTIONAL, stack))
                .min(Comparator.comparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()))
                .orElseThrow(() -> new AssertionError("no stackable Ube's Delight item unique to its category in this fixture"));
    }

    private static void select(ClientGameTestContext ctx, Identifier id) {
        double[] search = ctx.computeOnClient(mc -> mc.gui.screen().children().stream()
                .filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst()
                .map(box -> new double[] {box.getX() + box.getWidth() / 2.0, box.getY() + box.getHeight() / 2.0})
                .orElseThrow(() -> new AssertionError("category search field missing")));
        VanillaSmoke.clickGui(ctx, search);
        int length = VanillaSmoke.amountValue(ctx).length();
        if (length > 0) {
            ctx.getInput().pressKey(GLFW.GLFW_KEY_END);
            for (int i = 0; i < length; i++) ctx.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
        }
        ctx.getInput().typeChars(id.toString());
        ctx.waitFor(mc -> screenIs(mc, EDITOR) && categoryRow(mc, id) >= 0, 100);
        double[] row = ctx.computeOnClient(mc -> {
            int index = categoryRow(mc, id);
            Object grid = field(mc.gui.screen(), "grid");
            check(index >= 0, "category row disappeared: " + id);
            return new double[] {(Integer) call(grid, "x", index) + (Integer) call(grid, "cellWidth") / 2.0,
                    (Integer) call(grid, "y", index) + 9.0};
        });
        VanillaSmoke.clickGui(ctx, row);
    }

    private static int categoryRow(Minecraft mc, Identifier id) {
        List<?> painted = (List<?>) field(mc.gui.screen(), "painted");
        for (int i = 0; i < painted.size(); i++) if (id.equals(call(painted.get(i), "id"))) return i;
        return -1;
    }

    private static void assertSelected(ClientGameTestContext ctx, Set<Identifier> ids) {
        var actual = ctx.computeOnClient(mc -> Set.copyOf((Set<?>) field(mc.gui.screen(), "selectedCategoryIds")));
        check(ids.equals(actual), "expected selected categories " + ids + ", got " + actual);
    }

    private static int stockIndex(Minecraft mc, ItemStack wanted) {
        if (!screenIs(mc, VanillaSmoke.WAREHOUSE)) return -1;
        Object frame = field(mc.gui.screen(), "painted");
        if (frame == null) return -1;
        List<?> stock = (List<?>) call(frame, "stock");
        for (int i = 0; i < stock.size(); i++) {
            Object entry = stock.get(i);
            if (ItemStack.isSameItemSameComponents(wanted, (ItemStack) call(call(entry, "item"), "stack"))
                    && ((Number) call(entry, "amount")).longValue() == wanted.getCount()) return i;
        }
        return -1;
    }

    private static void enqueueMax(ClientGameTestContext ctx, double[] point, ItemStack expected) {
        VanillaSmoke.clickGui(ctx, point);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        check(ctx.computeOnClient(mc -> ItemStack.isSameItemSameComponents(expected, (ItemStack) field(mc.gui.screen(), "item")))
                && Integer.toString(expected.getCount()).equals(VanillaSmoke.amountValue(ctx)),
                "wrong item/components or Max after warehouse click: " + expected);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private record Outcome(ItemStack stack, String direction, String reason, int confirmed) {}

    private static Outcome moved(ItemStack stack, String direction) {
        return new Outcome(stack, direction, "COMPLETED", stack.getCount());
    }

    private static void assertOutcomes(ClientGameTestContext ctx, List<Outcome> expected) {
        Object transfer = ctx.computeOnClient(mc -> {
            try {
                return field(field(Class.forName("dev.stashroute.client.StashRouteClient"), "instance"), "transfer");
            } catch (ClassNotFoundException e) {
                throw new AssertionError("StashRoute isn't loaded on the TCP guest", e);
            }
        });
        ctx.waitFor(mc -> idle(mc) && Boolean.FALSE.equals(call(call(transfer, "status"), "active")), 380);
        ctx.runOnClient(mc -> {
            List<?> results = (List<?>) call(transfer, "results");
            check(results.size() == expected.size(), "wrong number of real transfer outcomes: " + results);
            for (int i = 0; i < results.size(); i++) {
                Object result = results.get(i);
                Object order = call(result, "order");
                Outcome wanted = expected.get(i);
                check(wanted.direction().equals(((Enum<?>) call(order, "direction")).name())
                        && wanted.reason().equals(((Enum<?>) call(result, "reason")).name())
                        && wanted.confirmed() == ((Number) call(result, "confirmed")).longValue()
                        && wanted.stack().getCount() == ((Number) call(order, "amount")).longValue()
                        && ItemStack.isSameItemSameComponents(wanted.stack(), (ItemStack) call(order, "item")),
                        "unexpected transfer outcome for " + wanted + ": " + result);
            }
        });
    }

    private static void assertServer(TestServerContext server, String guest, String stage,
                                     List<ItemStack> stock, List<ItemStack> inventory) {
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player != null && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        }, 80);
        server.runOnServer(s -> {
            assertContents((Container) s.overworld().getBlockEntity(BARREL), stock, "server barrel " + stage);
            assertContents(s.getPlayerList().getPlayerByName(guest).getInventory(), inventory, "server guest inventory " + stage);
        });
    }

    private static void assertContents(Container actual, List<ItemStack> expected, String where) {
        List<ItemStack> present = IntStream.range(0, actual.getContainerSize()).mapToObj(actual::getItem)
                .filter(stack -> !stack.isEmpty()).toList();
        int count = 0;
        for (ItemStack item : expected) {
            if (item.isEmpty()) continue;
            int total = present.stream().filter(stack -> ItemStack.isSameItemSameComponents(stack, item))
                    .mapToInt(ItemStack::getCount).sum();
            check(total == item.getCount(), where + ": wanted " + item + ", found matching count " + total + " in " + present);
            count += total;
        }
        check(count == present.stream().mapToInt(ItemStack::getCount).sum(), where + ": unexpected extra items " + present);
    }

    private static ItemStack planks() { return named(new ItemStack(Items.OAK_PLANKS, 7), "QA building deposit"); }
    private static ItemStack tables() { return new ItemStack(Items.CRAFTING_TABLE, 3); }
    private static ItemStack arrows(int count) { return new ItemStack(Items.ARROW, count); }
    private static ItemStack namedArrows() { return named(arrows(2), "QA warehouse arrows"); }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static boolean hasUbe() { return FabricLoader.getInstance().isModLoaded(UBE_MOD); }
    private static Path ubeSelection() { return Path.of(System.getenv("QA_LOOPBACK_DIR"), "category-ube-item"); }
    private static String modSummary(ItemStack stack) {
        return stack.isEmpty() ? "not-loaded" : BuiltInRegistries.ITEM.getKey(stack.getItem()) + "*" + stack.getCount();
    }

    private static boolean idle(Minecraft mc) {
        return mc.gui.screen() == null && mc.player != null && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty();
    }

    private static boolean screenIs(Minecraft mc, String type) {
        return mc.gui.screen() != null && mc.gui.screen().getClass().getName().equals(type);
    }

    private static void signal(String state) throws IOException { LoopbackSmoke.signal("category-" + state); }
    private static void await(ClientGameTestContext ctx, String state) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("category-" + state), "category handshake timed out: " + state);
    }

    // The QA jar is built without the subject. Reflection reads painted rows and outcomes; it never writes mod state.
    private static Object field(Object target, String name) {
        Class<?> type = target instanceof Class<?> c ? c : target.getClass();
        try {
            var field = type.getDeclaredField(name);
            if (!field.trySetAccessible()) throw new IllegalAccessException(name);
            return field.get(target instanceof Class<?> ? null : target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(type.getName() + '.' + name, e);
        }
    }

    private static Object call(Object target, String name, int... index) {
        try {
            var method = index.length == 0 ? target.getClass().getDeclaredMethod(name)
                    : target.getClass().getDeclaredMethod(name, int.class);
            if (!method.trySetAccessible()) throw new IllegalAccessException(name);
            return index.length == 0 ? method.invoke(target) : method.invoke(target, index[0]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(target.getClass().getName() + '.' + name, e);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

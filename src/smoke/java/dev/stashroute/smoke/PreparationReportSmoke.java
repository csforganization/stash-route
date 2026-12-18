package dev.stashroute.smoke;

import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.compat.GuiCompat;
import dev.stashroute.panel.AmountScreen;
import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.PreparationReportScreen;
import dev.stashroute.panel.PreparationScreen;
import dev.stashroute.transfer.PreparationResult;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.LoggerFactory;

/** Exercise the real GUI, recipe discovery, physical packing and last-report navigation in a disposable world. */
final class PreparationReportSmoke {
    private static final BlockPos BARREL = new BlockPos(0, -59, -2);
    private static final String PREFIX = "stashroute.prepare.";

    private PreparationReportSmoke() {}

    static void checkUnavailable(ClientGameTestContext ctx, boolean jei) {
        require(!buttonActive(ctx, "stashroute.prepare.open"), "preparation enabled without Quick Shulker");
        if (jei) {
            // Loading JEI alone is not proof that it invoked our recipe entrypoint.
            try {
                var current = Class.forName("dev.stashroute.transfer.ExtraCraftRecipes").getDeclaredField("current");
                current.setAccessible(true);
                var source = current.get(null);
                require(source != null && ctx.computeOnClient(c -> value(source, "connection") == c.getConnection()),
                        "JEI lookup not bound to the joined connection");
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        }
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_DISABLED_PASS jei={}", jei);
    }

    static void run(ClientGameTestContext ctx, TestServerContext server, boolean jei) {
        // No recipe give, no emulated plugin, no injected stock or simulated menu. Only world fixture commands.
        server.runCommand("fill -3 -60 -3 3 -60 3 minecraft:stone");
        server.runCommand("setblock 0 -59 -2 minecraft:barrel[facing=south]");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:oak_log 64");
        server.runCommand("item replace block 0 -59 -2 container.1 with minecraft:shulker_box");
        server.runCommand("item replace entity @a inventory.10 with minecraft:crafting_table");
        server.runCommand("tp @a 0.5 -59 0.5 180 29");
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos()));
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(ContainerScreen.class);
        ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.getSlot(0).getItem().is(Items.OAK_LOG)
                && menu.getSlot(0).getItem().getCount() == 64 && menu.getSlot(1).getItem().is(Items.SHULKER_BOX));
        ctx.clickScreenButton("stashroute.classify.button");
        ctx.clickScreenButton("stashroute.classify.save");
        ctx.waitForScreen(ContainerScreen.class);
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        openPreparation(ctx);
        ctx.runOnClient(c -> edit(ClientUi.screen(c), PREFIX + "search").setValue("minecraft:oak_slab"));
        ctx.waitTick();
        ctx.clickScreenButton("block.minecraft.oak_slab");
        ctx.waitForScreen(AmountScreen.class);
        ctx.runOnClient(c -> edit(ClientUi.screen(c), "stashroute.panel.amount").setValue("5"));
        ctx.clickScreenButton("stashroute.panel.apply");
        ctx.waitForScreen(PreparationScreen.class);
        ctx.runOnClient(c -> {
            var craft = ClientUi.screen(c).children().stream().filter(Checkbox.class::isInstance).map(Checkbox.class::cast)
                    .filter(b -> b.getMessage().getString().equals(Component.translatable(PREFIX + "craft").getString()))
                    .findFirst().orElseThrow();
            if (!craft.selected()) craft.onPress(new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0));
            require(craft.selected(), "auto-crafting was not enabled");
        });
        if (jei) {
            // The synchronized server rule must win over JEI, even in a singleplayer fixture.
            server.runCommand("gamerule minecraft:limited_crafting true");
            ctx.waitFor(c -> c.player.getDoLimitedCrafting());
            var denied = runJob(ctx);
            assertMissingRecipe(denied);
            assertStock(ctx, server, false);
            LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_LIMITED_PASS unchangedLogs=64 stored=0");
            server.runCommand("gamerule minecraft:limited_crafting false");
            ctx.waitFor(c -> !c.player.getDoLimitedCrafting());
            openPreparation(ctx); // the draft and craft checkbox persist; don't re-grant recipes.
        }
        var r = runJob(ctx);
        require(r.request().craft() && r.request().targets().equals(Map.of(item(Items.OAK_SLAB), 5L)), "wrong job: " + r);
        if (jei) {
            require(r.issue() == PreparationResult.Issue.COMPLETE && r.stored().equals(Map.of(item(Items.OAK_SLAB), 5L))
                    && r.outstanding().isEmpty() && !r.recovery()
                    && r.surplusStored().equals(Map.of(item(Items.OAK_PLANKS), 1L, item(Items.OAK_SLAB), 1L)),
                    "JEI recipe did not produce/return 5 oak slabs with correct surplus: " + r);
            require(r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_PLANKS && s.confirmed() == 1 && s.yield() == 4)
                    && r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_SLAB && s.confirmed() == 1 && s.yield() == 6),
                    "missing confirmed oak crafting steps: " + r);
        } else {
            assertMissingRecipe(r);
        }
        assertStock(ctx, server, jei);
        inspectReport(ctx, jei);
        // Reopening, paging and closing the report must not mutate stock or restart the job.
        assertStock(ctx, server, jei);
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_REPORT_PASS jei={} returned={} lockedAtStart=true", jei, jei ? 5 : 0);
    }

    private static PreparationResult runJob(ClientGameTestContext ctx) {
        var previous = ctx.computeOnClient(c -> lastReport());
        ctx.waitTick();
        ctx.runOnClient(c -> {
            // Check both entries just before every capture, not only before the first comparator run.
            var context = SlotDisplayContext.fromLevel(c.level);
            require(c.player.getRecipeBook().getCollections().stream().flatMap(col -> col.getRecipes().stream())
                    .flatMap(rec -> rec.resultItems(context).stream()).noneMatch(s -> s.is(Items.OAK_PLANKS) || s.is(Items.OAK_SLAB)),
                    "fixture unexpectedly unlocked oak recipes before the job");
        });
        ctx.clickScreenButton(PREFIX + "start");
        ctx.waitForScreen(null);
        ctx.waitFor(c -> lastReport() != null && lastReport() != previous, 800);
        return ctx.computeOnClient(c -> lastReport());
    }

    private static void assertMissingRecipe(PreparationResult r) {
        require(r.stored().isEmpty() && r.outstanding().equals(Map.of(item(Items.OAK_SLAB), 5L)) && r.missingRaw().isEmpty()
                && r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_SLAB && s.state() == PreparationResult.StepState.NO_RECIPE),
                "expected missing slab recipe, not missing raw logs: " + r);
        String actual = PreparationReportScreen.summary(r).getString();
        require(actual.contains(Items.OAK_SLAB.getDefaultInstance().getHoverName().getString())
                && actual.equals(Component.translatable(PREFIX + "result.no_recipe", 0, 5,
                Items.OAK_SLAB.getDefaultInstance().getHoverName()).getString()), "failure feedback did not explain no recipe");
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_TOAST_EXPECT={}", actual);
    }

    private static ItemIdentity item(net.minecraft.world.item.Item i) { return ItemIdentity.of(new ItemStack(i)); }

    private static EditBox edit(Screen s, String key) {
        return s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(b -> b.getMessage().getString().equals(Component.translatable(key).getString())).findFirst().orElseThrow();
    }

    private static void openPreparation(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(o -> o.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        ctx.clickScreenButton(PREFIX + "open");
        ctx.waitForScreen(PreparationScreen.class);
    }

    private static void assertStock(ClientGameTestContext ctx, TestServerContext server, boolean done) {
        // A local menu close is not server evidence; read the barrel and player only on the server thread.
        for (int tick = 0; tick < 100; tick++) {
            if (server.computeOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                        || !p.getInventory().getNonEquipmentItems().stream().filter(stack -> !stack.isEmpty()).allMatch(stack -> stack.is(Items.CRAFTING_TABLE))
                        || p.getInventory().countItem(Items.CRAFTING_TABLE) != 1) return false;
                if (!(s.overworld().getBlockEntity(BARREL) instanceof Container barrel)) return false;
                if (barrel.countItem(Items.OAK_LOG) != (done ? 63 : 64) || barrel.countItem(Items.OAK_SLAB) != (done ? 1 : 0)
                        || barrel.countItem(Items.OAK_PLANKS) != (done ? 1 : 0) || barrel.countItem(Items.SHULKER_BOX) != 1) return false;
                for (int i = 0; i < barrel.getContainerSize(); i++) {
                    var stack = barrel.getItem(i);
                    if (stack.is(Items.SHULKER_BOX)) {
                        var inner = stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemCopyStream().toList();
                        return done ? inner.size() == 1 && inner.getFirst().is(Items.OAK_SLAB) && inner.getFirst().getCount() == 5 : inner.isEmpty();
                    }
                }
                return false;
            })) return;
            ctx.waitTick();
        }
        throw new AssertionError("Incorrect actual barrel/player/packed-box stock for jei=" + done);
    }

    private static void inspectReport(ClientGameTestContext ctx, boolean done) {
        openPreparation(ctx);
        ctx.clickScreenButton(PREFIX + "last");
        ctx.waitForScreen(PreparationReportScreen.class);
        ctx.runOnClient(c -> ClientUi.toastManager(c).clear());
        ctx.waitTicks(3);
        String name = done ? "preparation-report-success" : "preparation-report-no-recipe";
        if (Boolean.getBoolean("stashroute.smoke.screenshot")) {
            Path screenshot = ctx.takeScreenshot(name);
            try { Files.copy(screenshot, Path.of(name + ".png")); }
            catch (IOException e) { throw new AssertionError("Could not export game screenshot " + screenshot, e); }
        }
        String nextKey = PREFIX + "next", prevKey = PREFIX + "prev";
        require(!buttonActive(ctx, prevKey), "Previous enabled on the first report page");
        if (buttonActive(ctx, nextKey)) {
            ctx.clickScreenButton(nextKey);
            require(ctx.computeOnClient(c -> (int) value(ClientUi.screen(c), "page")) == 1 && buttonActive(ctx, prevKey),
                    "Next did not open the second report page");
            ctx.clickScreenButton(prevKey);
            require(ctx.computeOnClient(c -> (int) value(ClientUi.screen(c), "page")) == 0 && !buttonActive(ctx, prevKey),
                    "Previous did not restore the first page");
        } else {
            // A compact no-recipe report may fit on a single page. The successful craft has surplus and two steps.
            require(!done, "expected a pageable success report with crafting and surplus details");
        }
        ctx.clickScreenButton("gui.back");
        ctx.waitForScreen(PreparationScreen.class);
        ctx.clickScreenButton("gui.back");
        ctx.waitForScreen(InventoryScreen.class);
        ctx.getInput().pressKey(o -> o.keyInventory);
        ctx.waitForScreen(null);
    }

    private static boolean buttonActive(ClientGameTestContext ctx, String key) {
        return ctx.computeOnClient(c -> ClientUi.screen(c).children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> GuiCompat.visible(b) && b.getMessage().getString().equals(Component.translatable(key).getString()))
                .findFirst().orElseThrow().active);
    }

    private static PreparationResult lastReport() {
        try {
            var type = Class.forName("dev.stashroute.client.StashRouteClient");
            Field instance = type.getDeclaredField("instance"); instance.setAccessible(true);
            return (PreparationResult) value(instance.get(null), "lastPreparation");
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static Object value(Object receiver, String field) {
        try { Field f = receiver.getClass().getDeclaredField(field); f.setAccessible(true); return f.get(receiver); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
}

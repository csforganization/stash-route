package dev.stashroute.smoke;

import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.compat.GuiCompat;
import dev.stashroute.map.RegionScreen;
import dev.stashroute.panel.AmountScreen;
import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.PreparationReportScreen;
import dev.stashroute.panel.PreparationScreen;
import dev.stashroute.transfer.PreparationResult;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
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

    static void checkAvailableWithoutQuickShulker(ClientGameTestContext ctx, boolean jei) {
        require(buttonActive(ctx, "stashroute.prepare.open"), "preparation unavailable without Quick Shulker");
        ctx.clickScreenButton(PREFIX + "open");
        ctx.waitForScreen(PreparationScreen.class);
        ctx.clickScreenButton("gui.back");
        ctx.waitForScreen(InventoryScreen.class);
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
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_NO_QS_PANEL_PASS jei={}", jei);
    }

    static void runWithoutQuickShulker(ClientGameTestContext ctx, TestServerContext server) {
        // The earlier round-trip used this same barrel. Reset only the isolated fixture.
        server.runCommand("clear @a");
        server.runCommand("kill @e[type=minecraft:chest_minecart]");
        server.runCommand("kill @e[type=minecraft:item]");
        ctx.waitTicks(6);
        setupOak(ctx, server);
        var result = runJob(ctx);
        checkOak(result);
        assertStock(ctx, server, true);
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayers().getFirst();
            require(p.getStats().getValue(Stats.BLOCK_MINED, Blocks.CRAFTING_TABLE) > 0
                    && p.getStats().getValue(Stats.BLOCK_MINED, Blocks.SHULKER_BOX) > 0,
                    "expected survival mining of the temporary crafting table and box");
            require(p.getInventory().getItem(19).is(Items.CRAFTING_TABLE)
                    && p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty(), "table or hands not restored");
            require(s.overworld().getEntitiesOfClass(ItemEntity.class, new AABB(-5, -61, -5, 6, -54, 6)).isEmpty(),
                    "loose items remain at the work site");
            for (var pos : BlockPos.betweenClosed(-4, -59, -4, 4, -58, 4)) {
                if (!BARREL.equals(pos)) require(s.overworld().getBlockState(pos).isAir(), "left a block at " + pos);
            }
        });
        LoggerFactory.getLogger("stashroute-release-smoke").info(
                "STASHROUTE_PREP_NO_QS_PASS returned=5 placedCraftingTable=true placedShulkerBox=true residue=0");
    }

    private static void setupOak(ClientGameTestContext ctx, TestServerContext server) {
        // No recipe give, no emulated plugin, no injected stock or simulated menu. Only world fixture commands.
        server.runCommand("fill -3 -60 -3 3 -60 3 minecraft:stone");
        server.runCommand("setblock 0 -59 -2 minecraft:barrel[facing=south]");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:oak_log 64");
        server.runCommand("item replace block 0 -59 -2 container.1 with minecraft:shulker_box");
        server.runCommand("item replace entity @a inventory.10 with minecraft:crafting_table");
        server.runCommand("tp @a 0.5 -59 0.5 180 29");
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos())
                && c.player.getInventory().getItem(19).is(Items.CRAFTING_TABLE));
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
    }

    static void run(ClientGameTestContext ctx, TestServerContext server, boolean jei) {
        setupOak(ctx, server);
        // Test both rule states on the same unopened inventory, with and without JEI.
        server.runCommand("gamerule minecraft:limited_crafting true");
        ctx.waitFor(c -> c.player.getDoLimitedCrafting());
        var denied = runJob(ctx);
        ctx.runOnClient(c -> assertLimited(denied));
        assertStock(ctx, server, false);
        if (!jei) inspectReport(ctx, false);
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_LIMITED_PASS unchangedLogs=64 stored=0");
        server.runCommand("gamerule minecraft:limited_crafting false");
        ctx.waitFor(c -> !c.player.getDoLimitedCrafting());
        dev.stashroute.transfer.RecipeCoverageProbe.check(ctx, server, jei);
        openPreparation(ctx);
        var r = runJob(ctx);
        checkOak(r);
        assertStock(ctx, server, true);
        if (jei) inspectReport(ctx, true);
        assertStock(ctx, server, true);
        if (jei && "26.2".equals(System.getProperty("stashroute.smoke.mc"))) checkLecterns(ctx, server);
        if (!jei) checkContainers(ctx, server);
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_PREP_REPORT_PASS jei={} returned={} lockedAtStart=true", jei, 5);
    }

    private static void checkOak(PreparationResult r) {
        require(r.request().craft() && r.request().targets().equals(Map.of(item(Items.OAK_SLAB), 5L)), "wrong job: " + r);
        require(r.issue() == PreparationResult.Issue.COMPLETE && r.stored().equals(Map.of(item(Items.OAK_SLAB), 5L))
                && r.outstanding().isEmpty() && !r.recovery()
                && r.surplusStored().equals(Map.of(item(Items.OAK_PLANKS), 1L, item(Items.OAK_SLAB), 1L)),
                "Could not return 5 oak slabs with correct surplus: " + r);
        require(r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_PLANKS && s.confirmed() == 1 && s.yield() == 4)
                && r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_SLAB && s.confirmed() == 1 && s.yield() == 6),
                "missing confirmed oak crafting steps: " + r);
    }

    /** Two locked targets plus a shapeless intermediate, including all vanilla fixed container returns. */
    private static void checkContainers(ClientGameTestContext ctx, TestServerContext server) {
        server.runOnServer(s -> {
            var barrel = (Container) s.overworld().getBlockEntity(BARREL);
            barrel.clearContent();
            barrel.setItem(0, new ItemStack(Items.SHULKER_BOX));
            barrel.setItem(1, new ItemStack(Items.HONEY_BOTTLE, 5));
            for (int i = 2; i <= 4; i++) barrel.setItem(i, new ItemStack(Items.MILK_BUCKET));
            barrel.setItem(5, new ItemStack(Items.WHEAT, 3));
            barrel.setItem(6, new ItemStack(Items.EGG));
            barrel.setChanged();
        });
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos()));
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.getSlot(1).getItem().is(Items.HONEY_BOTTLE)
                && menu.getSlot(6).getItem().is(Items.EGG));
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        openPreparation(ctx);
        ctx.clickScreenButton(PREFIX + "clear");
        ctx.waitForScreen(net.minecraft.client.gui.screens.ConfirmScreen.class);
        ctx.clickScreenButton(PREFIX + "clear");
        ctx.waitForScreen(PreparationScreen.class);
        for (var target : List.of(Items.CAKE, Items.HONEY_BLOCK)) {
            var id = BuiltInRegistries.ITEM.getKey(target);
            ctx.runOnClient(c -> edit(ClientUi.screen(c), PREFIX + "search").setValue(id.toString()));
            ctx.waitTick();
            ctx.clickScreenButton(target.getDescriptionId());
            ctx.waitForScreen(AmountScreen.class);
            ctx.runOnClient(c -> edit(ClientUi.screen(c), "stashroute.panel.amount").setValue("1"));
            ctx.clickScreenButton("stashroute.panel.apply");
            ctx.waitForScreen(PreparationScreen.class);
        }
        var previous = ctx.computeOnClient(c -> lastReport());
        ctx.waitTick();
        ctx.runOnClient(c -> {
            var context = SlotDisplayContext.fromLevel(c.level);
            require(c.player.getRecipeBook().getCollections().stream().flatMap(col -> col.getRecipes().stream())
                    .flatMap(rec -> rec.resultItems(context).stream())
                    .noneMatch(s -> s.is(Items.CAKE) || s.is(Items.HONEY_BLOCK) || s.is(Items.SUGAR)),
                    "the fixture already knew a container recipe");
        });
        ctx.clickScreenButton(PREFIX + "start");
        ctx.waitForScreen(null);
        ctx.waitFor(c -> lastReport() != null && lastReport() != previous, 1200);
        var report = ctx.computeOnClient(c -> lastReport());
        require(report.issue() == PreparationResult.Issue.COMPLETE && !report.recovery()
                && report.stored().equals(Map.of(item(Items.CAKE), 1L, item(Items.HONEY_BLOCK), 1L))
                && report.surplusStored().equals(Map.of(item(Items.GLASS_BOTTLE), 5L, item(Items.BUCKET), 3L, item(Items.SUGAR), 1L)),
                "container crafting failed: " + report);
        for (int tick = 0; tick < 100; tick++) {
            if (server.computeOnServer(PreparationReportSmoke::containersReturned)) {
                LoggerFactory.getLogger("stashroute-release-smoke").info(
                        "STASHROUTE_CONTAINERS_PASS cake=1 honeyBlock=1 bottles=5 buckets=3 sugar=1");
                return;
            }
            ctx.waitTick();
        }
        throw new AssertionError("The server did not confirm packed products, surplus and untouched player slots");
    }

    private static boolean containersReturned(MinecraftServer s) {
        var barrel = (Container) s.overworld().getBlockEntity(BARREL);
        var p = s.getPlayerList().getPlayers().getFirst();
        if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || p.getInventory().countItem(Items.CRAFTING_TABLE) != 1
                || p.getInventory().getNonEquipmentItems().stream().anyMatch(stack -> !stack.isEmpty() && !stack.is(Items.CRAFTING_TABLE))
                || barrel.countItem(Items.GLASS_BOTTLE) != 5 || barrel.countItem(Items.BUCKET) != 3
                || barrel.countItem(Items.SUGAR) != 1 || barrel.countItem(Items.SHULKER_BOX) != 1) return false;
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var box = barrel.getItem(i);
            if (!box.is(Items.SHULKER_BOX)) continue;
            var contents = box.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemCopyStream().toList();
            return contents.size() == 2 && contents.stream().allMatch(stack -> stack.getCount() == 1)
                    && contents.stream().anyMatch(stack -> stack.is(Items.CAKE))
                    && contents.stream().anyMatch(stack -> stack.is(Items.HONEY_BLOCK));
        }
        return false;
    }

    /** Only the second empty box can be returned. The lectern chain has only spruce logs in stock. */
    private static void checkLecterns(ClientGameTestContext ctx, TestServerContext server) {
        server.runOnServer(s -> ((Container) s.overworld().getBlockEntity(BARREL)).clearContent());
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:spruce_log 6");
        server.runCommand("item replace block 0 -59 -2 container.1 with minecraft:red_shulker_box");
        server.runCommand("item replace block 0 -59 -2 container.2 with minecraft:book 9");
        server.runCommand("item replace block 0 -59 -2 container.3 with minecraft:blue_shulker_box");
        var red = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("red_shulker_box"));
        var blue = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("blue_shulker_box"));
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos()));
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.getSlot(0).getItem().is(Items.SPRUCE_LOG)
                && menu.getSlot(2).getItem().getCount() == 9 && menu.getSlot(3).getItem().is(blue));
        blacklistRedBox(ctx);
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        bindSameNameWarehouse(ctx);
        ctx.clickScreenButton(PREFIX + "clear");
        ctx.waitForScreen(net.minecraft.client.gui.screens.ConfirmScreen.class);
        ctx.clickScreenButton(PREFIX + "clear");
        ctx.waitForScreen(PreparationScreen.class);
        ctx.runOnClient(c -> edit(ClientUi.screen(c), PREFIX + "search").setValue("minecraft:lectern"));
        ctx.waitTick();
        ctx.clickScreenButton("block.minecraft.lectern");
        ctx.waitForScreen(AmountScreen.class);
        ctx.runOnClient(c -> edit(ClientUi.screen(c), "stashroute.panel.amount").setValue("3"));
        ctx.clickScreenButton("stashroute.panel.apply");
        ctx.waitForScreen(PreparationScreen.class);
        var previous = ctx.computeOnClient(c -> lastReport());
        ctx.waitTick();
        ctx.runOnClient(c -> {
            var context = SlotDisplayContext.fromLevel(c.level);
            require(c.player.getRecipeBook().getCollections().stream().flatMap(col -> col.getRecipes().stream())
                    .flatMap(rec -> rec.resultItems(context).stream()).noneMatch(s -> s.is(Items.LECTERN)),
                    "lectern unexpectedly unlocked before JEI lookup");
        });
        ctx.clickScreenButton(PREFIX + "start");
        ctx.waitForScreen(null);
        ctx.waitFor(c -> lastReport() != null && lastReport() != previous, 1200);
        var result = ctx.computeOnClient(c -> lastReport());
        require(result.issue() == PreparationResult.Issue.COMPLETE && !result.recovery()
                && result.stored().equals(Map.of(item(Items.LECTERN), 3L)), "Lectern job failed: " + result);
        for (int tick = 0; tick < 100; tick++) {
            if (server.computeOnServer(s -> {
                var p = s.getPlayerList().getPlayers().getFirst();
                var barrel = (Container) s.overworld().getBlockEntity(BARREL);
                if (p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                        || barrel.countItem(blue) != 1 || barrel.countItem(red) != 1
                        || !barrel.getItem(1).is(red) || barrel.countItem(Items.SPRUCE_LOG) != 0
                        || barrel.countItem(Items.BOOK) != 0) return false;
                for (int i = 0; i < barrel.getContainerSize(); i++) {
                    var stack = barrel.getItem(i);
                    if (!stack.is(blue)) continue;
                    var contents = stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemCopyStream().toList();
                    return contents.size() == 1 && contents.getFirst().is(Items.LECTERN) && contents.getFirst().getCount() == 3;
                }
                return false;
            })) {
                LoggerFactory.getLogger("stashroute-release-smoke")
                        .info("STASHROUTE_LECTERN_PASS stored=3 spruceLogs=6 books=9 returned=blue retained=red");
                return;
            }
            ctx.waitTick();
        }
        throw new AssertionError("Expected three lecterns packed and returned on the server");
    }

    private static void blacklistRedBox(ClientGameTestContext ctx) {
        ctx.clickScreenButton("stashroute.classify.button");
        ctx.runOnClient(c -> edit(ClientUi.screen(c), "stashroute.classify.search").setValue("minecraft:red_shulker_box"));
        ctx.waitFor(c -> ((List<?>) value(ClientUi.screen(c), "painted")).size() == 1);
        double[] xy = ctx.computeOnClient(c -> {
            var w = c.getWindow();
            var grid = value(ClientUi.screen(c), "grid");
            int body = (int) value(grid, "body");
            int x = (int) value(grid, "left") + body % 20 / 2 + 10;
            int y = (int) value(grid, "top") + 77 + 10;
            return new double[]{(double) x * w.getScreenWidth() / w.getGuiScaledWidth(),
                    (double) y * w.getScreenHeight() / w.getGuiScaledHeight()};
        });
        ctx.getInput().setCursorPos(xy[0], xy[1]);
        ctx.waitTick();
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitFor(c -> ClientUi.screen(c).children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .anyMatch(b -> b.getMessage().getString().equals(Component.translatable("stashroute.classify.show_selected", 1).getString())));
        ctx.clickScreenButton("stashroute.classify.save");
        ctx.waitForScreen(ContainerScreen.class);
    }

    private static void bindSameNameWarehouse(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(InputConstants.KEY_F9);
        ctx.waitForScreen(RegionScreen.class);
        String name = "Warehouse with a deliberately long duplicated name";
        for (var values : List.of(List.of(name, "100", "100", "120", "120"), List.of(name, "0", "-2", "1", "1"))) {
            ctx.clickScreenButton("stashroute.region.new");
            ctx.runOnClient(c -> {
                var fields = ClientUi.screen(c).children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
                for (int i = 0; i < values.size(); i++) fields.get(i).setValue(values.get(i));
            });
            ctx.clickScreenButton("stashroute.region.save");
        }
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        openPreparation(ctx);
        var click = new net.minecraft.client.input.MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
        ctx.runOnClient(c -> ((Button) value(ClientUi.screen(c), "bind")).onPress(click));
        ctx.waitTick();
        ctx.runOnClient(c -> {
            var rows = ClientUi.screen(c).children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(b -> b.getMessage().getString().startsWith("Warehouse")).toList();
            require(rows.size() == 2 && rows.stream().anyMatch(b -> b.getMessage().getString().endsWith("[100, 100] – [120, 120]")),
                    "missing bounds for duplicate warehouse names");
            rows.stream().filter(b -> b.getMessage().getString().endsWith("[0, -2] – [1, 1]")).findFirst().orElseThrow().onPress(click);
        });
        ctx.waitForScreen(PreparationScreen.class);
        require(ctx.computeOnClient(c -> ((Button) value(ClientUi.screen(c), "go")).active), "wrong warehouse selected");
        LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_WAREHOUSE_PICK_PASS duplicates=2");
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

    private static void assertLimited(PreparationResult r) {
        require(r.stored().isEmpty() && r.outstanding().equals(Map.of(item(Items.OAK_SLAB), 5L)) && r.missingRaw().isEmpty()
                && r.crafting().stream().anyMatch(s -> s.output().itemType() == Items.OAK_SLAB && s.state() == PreparationResult.StepState.RESTRICTED),
                "expected server restriction: " + r);
        String actual = PreparationReportScreen.summary(r).getString();
        require(actual.contains(Items.OAK_SLAB.getDefaultInstance().getHoverName().getString())
                && actual.equals(Component.translatable(PREFIX + "result.limited_crafting", 0, 5,
                Items.OAK_SLAB.getDefaultInstance().getHoverName()).getString()), "failure feedback did not explain server restriction");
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
        throw new AssertionError("Incorrect actual barrel/player/packed-box stock for completed=" + done);
    }

    private static void inspectReport(ClientGameTestContext ctx, boolean done) {
        openPreparation(ctx);
        ctx.clickScreenButton(PREFIX + "last");
        ctx.waitForScreen(PreparationReportScreen.class);
        ctx.runOnClient(c -> ClientUi.toastManager(c).clear());
        ctx.waitTicks(3);
        String name = done ? "preparation-report-success" : "preparation-report-limited";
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
            // A compact restricted report may fit on a single page. The successful craft has surplus and two steps.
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
    static Object value(Object receiver, String field) {
        try { Field f = receiver.getClass().getDeclaredField(field); f.setAccessible(true); return f.get(receiver); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
}

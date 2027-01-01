package dev.stashroute.qa;

import java.io.IOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import org.lwjgl.glfw.GLFW;
import net.minecraft.world.level.block.Blocks;

/** Framebuffer regression for a live classification, a real occluder, and removal. */
final class MarkerSmoke {
    private static final BlockPos WALL = new BlockPos(0, -58, -1);
    private static final BlockPos LOOSE = new BlockPos(2, -59, 0);

    static void host(ClientGameTestContext context, TestServerContext server, int expectedStock) throws IOException {
        server.runCommand("setblock 2 -59 0 minecraft:barrel[facing=west]");
        server.runCommand("item replace block 2 -59 0 container.0 with minecraft:iron_ingot 7");
        LoopbackSmoke.signal("local-ready");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("local-done"), "guest did not finish its local transfer");
        if (!server.computeOnServer(s -> VanillaSmoke.stock(s) == expectedStock
                && VanillaSmoke.chestIron((net.minecraft.world.Container) s.overworld().getBlockEntity(LOOSE)) == 0)) {
            throw new AssertionError("local transfer touched the region chest or left iron in the loose barrel");
        }
        System.out.println("STASHROUTE_QA_LOCAL_SCOPE_SERVER_PASS localIron=0 warehouseIron=" + expectedStock);
        LoopbackSmoke.signal("local-verified");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("marker-showing"), "guest did not see its marker");
        server.runCommand("fill 0 -59 -1 1 -57 -1 minecraft:stone");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("marker-occluded"), "guest did not test the wall");
        server.runCommand("fill 0 -59 -1 1 -57 -1 minecraft:air");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("marker-removed"), "guest did not remove the classification");
        if (server.computeOnServer(VanillaSmoke::stock) != expectedStock) {
            throw new AssertionError("rendering or removing the marker changed server stock");
        }
        System.out.println("STASHROUTE_QA_MARKER_SERVER_PASS unchangedStock=" + expectedStock);
        LoopbackSmoke.signal("marker-verified");
        var before = server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName("StashRouteQA")));
        LoopbackSmoke.signal("batch-ready");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("batch-done"), "guest did not finish batch classification");
        if (!server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName("StashRouteQA")) == before
                && VanillaSmoke.stock(s) == expectedStock
                && VanillaSmoke.chestIron((net.minecraft.world.Container) s.overworld().getBlockEntity(LOOSE)) == 0)) {
            throw new AssertionError("batch classification opened a container or changed server stock");
        }
        System.out.println("STASHROUTE_QA_BATCH_SERVER_PASS noOpens=true unchangedStock=" + expectedStock);
        LoopbackSmoke.signal("batch-verified");
        highHost(context, server, 4, new BlockPos(3, -55, 2), .9);
        highHost(context, server, 5, new BlockPos(2, -54, 1), .5);
        cacheHost(context, server, expectedStock);
        elevatedScanHost(context, server);
    }

    private static void elevatedScanHost(ClientGameTestContext ctx, TestServerContext server) throws IOException {
        server.runCommand("setblock 0 -59 -2 minecraft:air");
        server.runCommand("setblock 1 -59 -2 minecraft:air");
        server.runCommand("fill 3 -60 -2 13 -60 2 minecraft:stone");
        server.runCommand("fill 3 -59 -2 13 -54 2 minecraft:air");
        server.runCommand("setblock 12 -54 0 minecraft:barrel");
        server.runCommand("item replace block 12 -54 0 container.0 with minecraft:iron_ingot 9");
        server.runCommand("tp StashRouteQA 12.5 -59 0.5");
        LoopbackSmoke.signal("elevated-bind");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("elevated-bound"), "high barrel was not bound");
        server.runCommand("tp StashRouteQA 6.5 -59 0.5");
        int before = server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName("StashRouteQA")));
        LoopbackSmoke.signal("elevated-scan");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("elevated-done"), "high scan did not complete");
        if (!server.computeOnServer(s -> {
            var player = s.getPlayerList().getPlayerByName("StashRouteQA");
            var barrel = (net.minecraft.world.Container) s.overworld().getBlockEntity(new BlockPos(12, -54, 0));
            return opens(player) - before == 1 && VanillaSmoke.chestIron(barrel) == 9
                    && player.getX() > 8.0 && player.getY() == -59;
        })) throw new AssertionError("elevated scan must walk on the lower floor and read the barrel once");
        System.out.println("STASHROUTE_QA_ELEVATED_SCAN_PASS height=5 opens=1 lowerFloor=true");
        LoopbackSmoke.signal("elevated-verified");
    }

    private static void cacheHost(ClientGameTestContext ctx, TestServerContext server, int stock) throws IOException {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-ready"), "cache fixture not ready");
        var player = "StashRouteQA";
        int before = server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName(player)));
        LoopbackSmoke.signal("cache-scan-start");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-missing-done"), "missing scan did not complete");
        if (!server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName(player)) - before == 1
                && VanillaSmoke.stock(s) == stock)) throw new AssertionError("missing scan must open the double chest once, read-only");
        server.runCommand("item replace block 0 -59 -2 container.3 with minecraft:iron_ingot 5");
        LoopbackSmoke.signal("cache-scan-refresh-start");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-refresh-done"), "refresh did not complete");
        if (!server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName(player)) - before == 2
                && VanillaSmoke.stock(s) == stock + 5)) throw new AssertionError("refresh must reopen the same double chest once, read-only");
        LoopbackSmoke.signal("cache-scan-verified");
        System.out.println("STASHROUTE_QA_REGION_SCAN_SERVER_PASS opens=2 unchangedDuringScans=true");
    }

    private static void highHost(ClientGameTestContext ctx, TestServerContext server, int height, BlockPos pos, double z)
            throws IOException {
        String location = "%d %d %d".formatted(pos.getX(), pos.getY(), pos.getZ());
        server.runCommand("setblock " + location + " minecraft:barrel");
        server.runCommand("item replace block " + location + " container.0 with minecraft:iron_ingot " + height);
        server.runCommand("tp StashRouteQA 0.5 -59 " + z);
        int beforeStock = server.computeOnServer(s -> VanillaSmoke.chestIron(s.getPlayerList().getPlayerByName("StashRouteQA").getInventory()));
        LoopbackSmoke.signal("high-ready-" + height);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("high-selected-" + height), "high container not queued: " + height);
        int beforeOpens = server.computeOnServer(s -> opens(s.getPlayerList().getPlayerByName("StashRouteQA")));
        LoopbackSmoke.signal("high-start-" + height);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("high-done-" + height), "high container withdrawal did not finish: " + height);
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName("StashRouteQA");
            var barrel = (net.minecraft.world.Container) s.overworld().getBlockEntity(pos);
            return opens(p) - beforeOpens == 1 && VanillaSmoke.chestIron(barrel) == 0
                    && VanillaSmoke.chestIron(p.getInventory()) == beforeStock + height
                    && p.position().distanceToSqr(new net.minecraft.world.phys.Vec3(.5, -59, z)) < .0001;
        })) throw new AssertionError("expected one normal open without walking for height " + height);
        System.out.println("STASHROUTE_QA_HIGH_CONTAINER_PASS height=" + height + " opens=1 walked=false");
        LoopbackSmoke.signal("high-verified-" + height);
        server.runCommand("setblock " + location + " minecraft:air");
    }

    private static int opens(net.minecraft.server.level.ServerPlayer player) {
        return player.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.OPEN_CHEST))
                + player.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.OPEN_BARREL));
    }

    static void guest(ClientGameTestContext context, int expectedStock) throws IOException {
        exerciseSearch(context, expectedStock);
        exerciseLocalScope(context);
        VanillaSmoke.closeToWorld(context);
        context.getInput().lookAt(VanillaSmoke.RIGHT);
        context.waitTicks(6);
        context.runOnClient(mc -> mc.gui.toastManager().clear());
        context.waitTick();
        var aimed = context.takeScreenshot("marker-visible");
        int visible = markerPixels(aimed);
        int preview = previewAccent(aimed);
        if (visible < 90) throw new AssertionError("no stocked outline along the chest itself: colored pixels=" + visible);
        var frame = ImageIO.read(aimed.toFile());
        int w = frame.getWidth(), h = frame.getHeight();
        int floating = stockedPixels(frame, w / 4, h / 10, w * 3 / 4, h * 3 / 10);
        if (floating > 2) throw new AssertionError("status glyph is still floating above the chest: pixels=" + floating);
        if (preview < 30) throw new AssertionError("aimed classified chest had no cached inventory card: pixels=" + preview);
        context.getInput().pressKey(opts -> opts.keyToggleGui);
        context.waitTick();
        var hidden = context.takeScreenshot("marker-hud-hidden");
        if (markerPixels(hidden) > 2 || previewAccent(hidden) > 2) throw new AssertionError("F1 did not hide the container HUD");
        context.getInput().pressKey(opts -> opts.keyToggleGui);
        context.waitTick();
        LoopbackSmoke.signal("marker-showing");

        context.waitFor(mc -> mc.level.getBlockState(WALL).is(Blocks.STONE), 200);
        context.waitTicks(12);
        var behindWall = context.takeScreenshot("marker-occluded");
        int occluded = markerPixels(behindWall);
        if (previewAccent(behindWall) > 2) throw new AssertionError("the wall did not hide the aimed inventory card");
        if (occluded > Math.max(2, visible / 20)) {
            throw new AssertionError("marker should be hidden by the wall: visible=" + visible + " occluded=" + occluded);
        }
        LoopbackSmoke.signal("marker-occluded");

        context.waitFor(mc -> mc.level.getBlockState(WALL).isAir(), 200);
        context.waitTicks(12);
        int restored = markerPixels(context.takeScreenshot("marker-restored"));
        if (restored < visible / 2) throw new AssertionError("marker did not return after removing the wall: " + restored);
        VanillaSmoke.openStorage(context, VanillaSmoke.RIGHT, 6, expectedStock);
        VanillaSmoke.clickButton(context, "stashroute.classify.button");
        VanillaSmoke.clickButton(context, "stashroute.classify.unclassify");
        VanillaSmoke.clickButton(context, "stashroute.classify.remove");
        VanillaSmoke.closeToWorld(context);
        context.getInput().lookAt(VanillaSmoke.RIGHT);
        context.waitTicks(6);
        var unclassified = context.takeScreenshot("marker-unclassified");
        int removed = markerPixels(unclassified);
        if (previewAccent(unclassified) > 2) throw new AssertionError("the aimed card remained after unclassifying");
        if (removed > Math.max(2, visible / 20)) {
            throw new AssertionError("marker remained after removing the classification: " + removed);
        }
        System.out.println("STASHROUTE_QA_MARKER_PASS visible=" + visible + " behindWall=" + occluded
                + " restored=" + restored + " unclassified=" + removed);
        LoopbackSmoke.signal("marker-removed");
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("marker-verified"), "host did not verify marker stock");
        exerciseBatch(context);
        highGuest(context, 4, new BlockPos(3, -55, 2));
        highGuest(context, 5, new BlockPos(2, -54, 1));
        cacheGuest(context, expectedStock);
        elevatedScanGuest(context);
    }

    private static void elevatedScanGuest(ClientGameTestContext ctx) throws IOException {
        var barrel = new BlockPos(12, -54, 0);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("elevated-bind"), "elevated fixture missing");
        ctx.waitFor(mc -> mc.player.getX() > 12 && mc.level.getBlockState(barrel).is(Blocks.BARREL), 120);
        VanillaSmoke.classify(ctx, barrel, 3, 9);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(ctx, "stashroute.region.new");
        ctx.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            var values = java.util.List.of("QA elevated cache", "6", "0", "12", "0");
            for (int i = 0; i < values.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(ctx, "stashroute.region.save");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("elevated-bound");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("elevated-scan"), "host did not start the elevated run");
        ctx.waitFor(mc -> Math.abs(mc.player.getX() - 6.5) < .1, 120);
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.cache_menu");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.scan_all");
        waitScanReport(ctx, 3);
        LoopbackSmoke.signal("elevated-done");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("elevated-verified"), "host did not verify the elevated run");
    }

    private static void cacheGuest(ClientGameTestContext ctx, int stock) throws IOException {
        beginBatch(ctx, false);
        toggle(ctx, VanillaSmoke.RIGHT);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(ctx, "stashroute.region.new");
        ctx.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            var values = java.util.List.of("QA cache region", "0", "-2", "0", "0");
            for (int i = 0; i < values.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(ctx, "stashroute.region.save");
        VanillaSmoke.closeToWorld(ctx);
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 9; i++) if (mc.player.getInventory().getItem(i).isEmpty()) {
                mc.player.getInventory().setSelectedSlot(i);
                return;
            }
            throw new AssertionError("fixture has no empty main hand");
        });
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.cache_menu");
        LoopbackSmoke.signal("cache-scan-ready");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-start"), "host did not permit scan");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.scan_missing");
        waitScanReport(ctx, 1);
        assertCachedStock(ctx, stock);
        LoopbackSmoke.signal("cache-scan-missing-done");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-refresh-start"), "host did not change stock");
        assertCachedStock(ctx, stock); // no manual open; old cache must still be visible
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.cache_menu");
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.panel.scan_missing"))) != null) {
            throw new AssertionError("missing scan remained enabled after a successful scan");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.panel.scan_all");
        waitScanReport(ctx, 2);
        assertCachedStock(ctx, stock + 5);
        LoopbackSmoke.signal("cache-scan-refresh-done");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cache-scan-verified"), "host did not verify scan");
        System.out.println("STASHROUTE_QA_REGION_SCAN_CLIENT_PASS refreshed=true");
    }

    private static void assertCachedStock(ClientGameTestContext ctx, int expected) {
        if (!Integer.toString(expected).equals(VanillaSmoke.selectStockMaximum(ctx))) {
            throw new AssertionError("wrong cached stock: expected " + expected);
        }
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void waitScanReport(ClientGameTestContext ctx, int expected) {
        LoopbackSmoke.until(ctx, () -> {
            try (var lines = java.nio.file.Files.lines(Path.of("logs/latest.log"))) {
                return lines.filter(line -> line.contains("Cache scan: 1 scanned, 0 failed, 0 unfinished")).count() >= expected;
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, "did not finish cache scan " + expected);
    }

    private static void highGuest(ClientGameTestContext ctx, int height, BlockPos pos) throws IOException {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("high-ready-" + height), "high container not prepared: " + height);
        double z = height == 4 ? .9 : .5;
        ctx.waitFor(mc -> mc.player.position().distanceToSqr(new net.minecraft.world.phys.Vec3(.5, -59, z)) < .0001
                && mc.level.getBlockState(pos).is(Blocks.BARREL), 160);
        VanillaSmoke.classify(ctx, pos, 3, height);
        int initial = ctx.computeOnClient(mc -> VanillaSmoke.chestIron(mc.player.getInventory()));
        if (!Integer.toString(height).equals(VanillaSmoke.selectStockMaximum(ctx))) {
            throw new AssertionError("wrong stock at height " + height);
        }
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        LoopbackSmoke.signal("high-selected-" + height);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("high-start-" + height), "host did not allow the transfer");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == initial + height
                && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 240);
        LoopbackSmoke.signal("high-done-" + height);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("high-verified-" + height), "host did not verify height " + height);
    }

    static void exerciseBatchResume(ClientGameTestContext ctx, int expectedStock) {
        beginBatch(ctx, false);
        // Releasing sneak while Use is held must not replay the selection as a vanilla open.
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.getInput().holdKey(opts -> opts.keyShift);
        ctx.waitTick();
        ctx.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(2);
        ctx.getInput().releaseKey(opts -> opts.keyShift);
        ctx.waitTicks(12);
        ctx.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitTick();
        if (ctx.computeOnClient(mc -> mc.gui.screen() != null)) throw new AssertionError("held selection reopened a menu");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1); // Confirm the selection existed before any interruption.
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");

        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, expectedStock);
        ctx.waitTicks(4);
        VanillaSmoke.closeToWorld(ctx);
        checkResumedPreview(ctx, "opening a chest");

        ctx.getInput().lookAt(LOOSE); // Crafting table: a real menu but not a selectable container.
        ctx.waitTick();
        ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(net.minecraft.client.gui.screens.inventory.CraftingScreen.class);
        ctx.waitTicks(4);
        VanillaSmoke.closeToWorld(ctx);
        checkResumedPreview(ctx, "opening a crafting table");

        ctx.getInput().pressKey(opts -> opts.keyInventory);
        ctx.waitForScreen(net.minecraft.client.gui.screens.inventory.InventoryScreen.class);
        ctx.waitTicks(4);
        VanillaSmoke.closeToWorld(ctx);
        checkResumedPreview(ctx, "opening the inventory");

        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, expectedStock);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.button");
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.classify.save")) != null, 80);
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.classify.unclassify")) != null)) {
            throw new AssertionError("the restored draft did not unclassify the selected chest");
        }
        VanillaSmoke.closeToWorld(ctx);

        beginBatch(ctx, false);
        toggle(ctx, VanillaSmoke.RIGHT);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10);
        ctx.waitTick();
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        ctx.waitTicks(4);
        if (ctx.computeOnClient(mc -> mc.gui.screen() != null)) {
            throw new AssertionError("the explicit cancel key did not discard the draft");
        }
        System.out.println("STASHROUTE_QA_BATCH_RESUME_PASS chest=true crafting=true inventory=true cancel=true apply=true");
    }

    static void exerciseBatchArea(ClientGameTestContext ctx, int expectedStock) {
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.open");
        VanillaSmoke.clickButton(ctx, "stashroute.batch.begin_area");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        toggle(ctx, VanillaSmoke.LEFT);
        toggle(ctx, VanillaSmoke.RIGHT);
        ctx.runOnClient(mc -> mc.gui.toastManager().clear());
        ctx.waitTick();
        ctx.takeScreenshot("batch-area-selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");

        toggle(ctx, LOOSE); // A crafting table can be a corner, without opening it.
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b,
                "stashroute.batch.back_to_selection")) != null, 80);
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply")) != null)) {
            throw new AssertionError("the third corner should discard the old selection");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        toggle(ctx, VanillaSmoke.RIGHT); // The new cuboid clips one half of the same double chest.
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.LEFT, 6, expectedStock);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.button");
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.classify.unclassify")) != null, 80);
        VanillaSmoke.closeToWorld(ctx);
        System.out.println("STASHROUTE_QA_BATCH_AREA_PASS corners=4 dedup=true reset=true applied=true");
    }

    private static void checkResumedPreview(ClientGameTestContext ctx, String interruption) {
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        try {
            applyCount(ctx, 1);
        } catch (AssertionError e) {
            throw new AssertionError("Batch selection was not retained after " + interruption, e);
        }
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
    }

    private static void exerciseBatch(ClientGameTestContext ctx) throws IOException {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("batch-ready"), "host did not arm batch probe");
        beginBatch(ctx, false);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b,
                "stashroute.batch.back_to_selection")) != null, 60);
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply")) != null)) {
            throw new AssertionError("an empty preview must not allow applying changes");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.open");
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        toggle(ctx, VanillaSmoke.RIGHT);
        toggle(ctx, VanillaSmoke.LEFT); // both halves are the same toggle
        toggle(ctx, VanillaSmoke.RIGHT);
        toggle(ctx, LOOSE); // already classified with the same empty blacklist
        ctx.takeScreenshot("batch-selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 2); // add the chest and remove the barrel, even with the same rule
        ctx.takeScreenshot("batch-preview");
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);

        // The now-unclassified barrel would be added, rather than kept, in explicit overwrite mode.
        beginBatch(ctx, false);
        toggle(ctx, LOOSE);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.mode_toggle");
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10); // cancel draft
        ctx.waitTick();
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10); // undo first batch
        ctx.waitTicks(4);

        beginBatch(ctx, false);
        toggle(ctx, LOOSE);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1); // default removal of the restored classification
        VanillaSmoke.clickButton(ctx, "stashroute.batch.mode_toggle");
        ctx.waitTick();
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply")) != null)) {
            throw new AssertionError("undo did not restore the original identical barrel rule");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10);
        ctx.waitTick();

        beginBatch(ctx, true);
        toggle(ctx, LOOSE);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.mode_toggle");
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        beginBatch(ctx, true);
        toggle(ctx, LOOSE);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.mode_toggle");
        ctx.waitTick();
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply")) != null)) {
            throw new AssertionError("overwrite did not retain the barrel with the new rule");
        }
        VanillaSmoke.clickButton(ctx, "stashroute.batch.back_to_selection");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10);
        ctx.waitTick();
        System.out.println("STASHROUTE_QA_BATCH_CLIENT_PASS addRemove=true overwrite=true undo=true");
        LoopbackSmoke.signal("batch-done");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("batch-verified"), "host did not verify batch classification");
    }

    static void verifyRecoveredUndo(ClientGameTestContext ctx) {
        beginBatch(ctx, false);
        toggle(ctx, VanillaSmoke.RIGHT);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_H);
        applyCount(ctx, 1);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.apply");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
        assertRecoveredStock(ctx, "7");

        beginBatch(ctx, false);
        ctx.getInput().holdKey(GLFW.GLFW_KEY_F10);
        try {
            ctx.waitTicks(2);
            // A second click from the platform's key-repeat queue while the key remains down.
            ctx.runOnClient(mc -> net.minecraft.client.KeyMapping.click(
                    com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.f10")));
            ctx.waitTicks(2);
        } finally {
            ctx.getInput().releaseKey(GLFW.GLFW_KEY_F10);
        }
        ctx.waitTick();
        assertRecoveredStock(ctx, "7");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F10);
        ctx.waitTicks(2);
        assertRecoveredStock(ctx, "20");
        System.out.println("STASHROUTE_QA_RECOVERED_UNDO_PASS removed=7 held=7 restored=20");
    }

    private static void assertRecoveredStock(ClientGameTestContext ctx, String expected) {
        var actual = VanillaSmoke.selectStockMaximum(ctx);
        if (!expected.equals(actual)) throw new AssertionError("Recovered stock expected " + expected + ", got " + actual);
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void applyCount(ClientGameTestContext ctx, int expected) {
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply")) != null, 100);
        var count = ctx.computeOnClient(mc -> {
            var button = VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.batch.apply"));
            return ((net.minecraft.network.chat.contents.TranslatableContents) button.getMessage().getContents()).getArgs()[0];
        });
        if (!Integer.valueOf(expected).equals(count)) throw new AssertionError("expected applying to " + expected + ", got " + count);
    }

    private static void beginBatch(ClientGameTestContext ctx, boolean sizeRule) {
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.batch.open");
        if (sizeRule) VanillaSmoke.clickButton(ctx, "stashroute.rule.blacklist");
        VanillaSmoke.clickButton(ctx, "stashroute.batch.begin");
        ctx.waitFor(mc -> mc.gui.screen() == null, 80);
    }

    private static void toggle(ClientGameTestContext ctx, BlockPos pos) {
        ctx.getInput().lookAt(pos);
        ctx.waitTick();
        ctx.getInput().holdKey(opts -> opts.keyShift);
        try {
            ctx.waitTick();
            ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
            ctx.waitTick();
        } finally {
            ctx.getInput().releaseKey(opts -> opts.keyShift);
        }
        ctx.waitTick();
    }

    private static void exerciseLocalScope(ClientGameTestContext context) {
        VanillaSmoke.closeToWorld(context);
        context.waitFor(mc -> mc.level.getBlockState(LOOSE).is(Blocks.BARREL), 200);
        VanillaSmoke.classify(context, LOOSE, 3, 7);
        context.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(context, "stashroute.region.new");
        context.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            var values = java.util.List.of("QA chest-only region", "1", "-2", "1", "-2");
            for (int i = 0; i < values.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(context, "stashroute.region.save");
        VanillaSmoke.closeToWorld(context);
        int playerIron = context.computeOnClient(mc -> VanillaSmoke.chestIron(mc.player.getInventory()));
        if (!"7".equals(VanillaSmoke.selectStockMaximum(context))) {
            throw new AssertionError("local catalog did not exclude the chest with only one half inside a warehouse");
        }
        VanillaSmoke.clickButton(context, "stashroute.panel.apply");
        VanillaSmoke.clickButton(context, "stashroute.panel.start");
        context.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == playerIron + 7, 240);
        context.waitFor(mc -> mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 100);
        try {
            LoopbackSmoke.signal("local-done");
        } catch (IOException e) {
            throw new AssertionError("could not report verified local transfer", e);
        }
        LoopbackSmoke.until(context, () -> LoopbackSmoke.signalled("local-verified"), "host did not verify local transfer");
    }

    private static void exerciseSearch(ClientGameTestContext context, int expectedStock) {
        VanillaSmoke.closeToWorld(context);
        VanillaSmoke.openWarehouse(context);
        double[] stock = VanillaSmoke.board(context).stock(0);
        double[] search = context.computeOnClient(mc -> {
            var field = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow(() -> new AssertionError("warehouse search input missing"));
            return new double[] {field.getX() + 6, field.getY() + field.getHeight() / 2.0};
        });
        VanillaSmoke.clickGui(context, search);
        context.getInput().typeChars("nonexistent_fixture_id");
        context.waitTick();
        VanillaSmoke.clickGui(context, stock);
        if (!context.computeOnClient(mc -> mc.gui.screen().getClass().getName().equals(VanillaSmoke.WAREHOUSE))) {
            throw new AssertionError("nonmatching search left a selectable result");
        }
        replaceSearch(context, search, "minecraft:iron_ingot");
        VanillaSmoke.clickGui(context, stock);
        VanillaSmoke.clickButton(context, "stashroute.panel.maximum");
        if (!Integer.toString(expectedStock).equals(VanillaSmoke.amountValue(context))) {
            throw new AssertionError("registry ID search did not preserve the full cached amount");
        }
        VanillaSmoke.clickButton(context, "stashroute.panel.apply");
        replaceSearch(context, search, "nonexistent_fixture_id");
        if (!context.computeOnClient(mc -> VanillaSmoke.findButton(mc,
                button -> VanillaSmoke.labelIs(button, "stashroute.panel.clear")) != null)) {
            throw new AssertionError("filtering out selected stock cleared the queue");
        }
        System.out.println("STASHROUTE_QA_SEARCH_PASS noMatch=true registryId=true cachedTotal=" + expectedStock + " retainedQueue=true");
    }

    private static void replaceSearch(ClientGameTestContext context, double[] search, String query) {
        VanillaSmoke.clickGui(context, search);
        context.getInput().holdKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        context.getInput().pressKey(GLFW.GLFW_KEY_A);
        context.getInput().releaseKey(GLFW.GLFW_KEY_LEFT_CONTROL);
        context.getInput().typeChars(query);
        context.waitTick();
    }

    private static int markerPixels(Path file) throws IOException {
        var image = ImageIO.read(file.toFile());
        int w = image.getWidth(), h = image.getHeight();
        // Left portion of the visible chest, before the HUD card on the right.
        return stockedPixels(image, w * 37 / 100, h * 34 / 100, w * 52 / 100, h * 72 / 100);
    }

    private static int previewAccent(Path file) throws IOException {
        var image = ImageIO.read(file.toFile());
        int w = image.getWidth(), h = image.getHeight();
        return stockedPixels(image, w / 2 + 12, h / 5, w * 3 / 4, h * 4 / 5);
    }

    private static int stockedPixels(java.awt.image.BufferedImage image, int x0, int y0, int x1, int y1) {
        int count = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = image.getRGB(x, y), r = (rgb >>> 16) & 255, g = (rgb >>> 8) & 255, b = rgb & 255;
                if (r >= 95 && r <= 135 && g >= 212 && b >= 140 && b <= 175) count++;
            }
        }
        return count;
    }
}

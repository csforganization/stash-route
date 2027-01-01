package dev.stashroute.qa;

import java.io.IOException;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Exercise the actual Quick Shulker client/server path as an ordinary survival player. */
final class PackSmoke {
    private PackSmoke() {}

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest, int stock) throws IOException {
        server.runCommand("clear " + guest);
        server.runCommand("item replace block 0 -59 -2 container.4 with minecraft:iron_ingot 64");
        server.runCommand("item replace block 0 -59 -2 container.5 with minecraft:iron_ingot 64");
        int before = server.computeOnServer(serverInstance -> serverInstance.getPlayerList().getPlayerByName(guest).getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST));
        server.runCommand("item replace entity " + guest + " hotbar.2 with minecraft:shulker_box");
        LoopbackSmoke.signal("pack-ready");
        await(ctx, "packed");
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == stock + 128 - 70 && ironInBox(p.getInventory().getItem(2)) == 70
                    && p.getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST) - before == 2
                    && VanillaSmoke.chestIron(p.getInventory()) == 0 && p.containerMenu == p.inventoryMenu;
        })) throw new AssertionError("packing did not move 70 iron from the chest into the portable box");
        LoopbackSmoke.signal("pack-verified");
        await(ctx, "unpacked");
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == stock + 128 && p.getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST) - before == 3 && p.getInventory().getItem(2).is(Items.SHULKER_BOX)
                    && ironInBox(p.getInventory().getItem(2)) == 0 && VanillaSmoke.chestIron(p.getInventory()) == 0
                    && p.containerMenu == p.inventoryMenu && p.containerMenu.getCarried().isEmpty();
        })) throw new AssertionError("unpacking did not restore the chest with no residue");
        LoopbackSmoke.signal("unpack-verified");
        // Occupy the spare inventory slots so the same work has to cross multiple batches.
        for (int i = 0; i < 27; i++) {
            if (i != 0) server.runCommand("item replace entity " + guest + " inventory." + i + " with minecraft:cobblestone 64");
        }
        for (int i = 1; i < 9; i++) {
            if (i != 2) server.runCommand("item replace entity " + guest + " hotbar." + i + " with minecraft:cobblestone 64");
        }
        server.runCommand("item replace entity " + guest + " hotbar.2 with minecraft:shulker_box[minecraft:container=[{slot:0,item:{id:'minecraft:iron_ingot',count:64}},{slot:1,item:{id:'minecraft:iron_ingot',count:6}}]]");
        LoopbackSmoke.signal("multi-unpack-ready");
        await(ctx, "multi-unpacked");
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == stock + 198 && ironInBox(p.getInventory().getItem(2)) == 0
                    && VanillaSmoke.chestIron(p.getInventory()) == 0 && p.containerMenu == p.inventoryMenu;
        })) throw new AssertionError("multi-batch unpack did not finish without residue");
        LoopbackSmoke.signal("multi-unpack-verified");

        server.runCommand("item replace entity " + guest + " hotbar.2 with minecraft:shulker_box[minecraft:container=[{slot:0,item:{id:'minecraft:iron_ingot',count:10}},{slot:8,item:{id:'minecraft:iron_ingot',count:20}}]]");
        int beforeGrouped = chestOpens(server, guest);
        LoopbackSmoke.signal("grouped-unpack-ready");
        await(ctx, "grouped-unpacked");
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == stock + 228 && ironInBox(p.getInventory().getItem(2)) == 0
                    && p.getInventory().countItem(Items.COBBLESTONE) == 33 * 64
                    && VanillaSmoke.chestIron(p.getInventory()) == 0 && p.containerMenu == p.inventoryMenu
                    && p.containerMenu.getCarried().isEmpty();
        }) || chestOpens(server, guest) - beforeGrouped != 2) {
            throw new AssertionError("30 split iron must use one reserved staging slot and one warehouse visit after cache refresh");
        }
        LoopbackSmoke.signal("grouped-unpack-verified");

        server.runCommand("clear " + guest);
        server.runCommand("item replace entity " + guest + " hotbar.2 with minecraft:shulker_box[minecraft:container=[{slot:0,item:{id:'minecraft:iron_ingot',count:34}}]]");
        server.runOnServer(s -> {
            var left = (Container) s.overworld().getBlockEntity(VanillaSmoke.LEFT);
            var right = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            left.clearContent();
            right.clearContent();
            for (int i = 0; i < 20; i++) right.setItem(i, new ItemStack(Items.IRON_INGOT, 64));
            left.setChanged();
            right.setChanged();
        });
        LoopbackSmoke.signal("bulk-pack-ready");
        await(ctx, "bulk-packed");
        assertBulk(server, guest, 0, 1314);
        LoopbackSmoke.signal("bulk-pack-verified");
        await(ctx, "bulk-unpacked");
        assertBulk(server, guest, 1314, 0);
        LoopbackSmoke.signal("bulk-unpack-verified");
        // A full cache is a hint. First leave the chest full, then free five spaces without a client visit.
        server.runOnServer(s -> {
            for (var pos : java.util.List.of(VanillaSmoke.LEFT, VanillaSmoke.RIGHT)) {
                var part = (Container) s.overworld().getBlockEntity(pos);
                for (int i = 0; i < part.getContainerSize(); i++) part.setItem(i, new ItemStack(Items.IRON_INGOT, 64));
                part.setChanged();
            }
        });
        server.runCommand("item replace entity " + guest + " hotbar.2 with minecraft:shulker_box[minecraft:container=[{slot:0,item:{id:'minecraft:iron_ingot',count:10}}]]");
        int visits = chestOpens(server, guest);
        LoopbackSmoke.signal("full-chest-ready");
        await(ctx, "full-chest-checked");
        assertBulk(server, guest, 54 * 64, 10);
        if (chestOpens(server, guest) != visits + 2) throw new AssertionError("expected manual visit and one read-only check");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:iron_ingot 59");
        LoopbackSmoke.signal("space-freed");
        await(ctx, "freed-space-used");
        assertBulk(server, guest, 54 * 64, 5);
        if (chestOpens(server, guest) != visits + 4) throw new AssertionError("expected a capacity check and a deposit");
        LoopbackSmoke.signal("space-verified");
        System.out.println("STASHROUTE_QA_UNPACK_SPACE_PASS fullRetained=10 deposited=5 boxRetained=5 loose=0");
        System.out.println("STASHROUTE_QA_PORTABLE_SERVER_PASS pack=70 unpack=70 multiBatchUnpack=70 grouped=30 bulkPack=1280 bulkUnpack=1314");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        VanillaSmoke.closeToWorld(ctx);
        await(ctx, "pack-ready");
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen screen
                && screen.getMenu().slots.stream().limit(54).filter(slot -> slot.getItem().is(Items.IRON_INGOT)
                        && slot.getItem().getCount() == 64).count() == 2
                && mc.player.getInventory().getItem(2).is(Items.SHULKER_BOX), 160);
        VanillaSmoke.closeToWorld(ctx);
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_menu");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_pack");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(2));
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        ctx.runOnClient(mc -> mc.gui.screen().children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                .map(net.minecraft.client.gui.components.EditBox.class::cast).findFirst().orElseThrow().setValue("70"));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_pack");
        attemptBlockedContainerClick(ctx);
        ctx.waitFor(mc -> ironInBox(mc.player.getInventory().getItem(2)) == 70 && mc.gui.screen() == null, 320);
        awaitReportCount(ctx, "Packed 70/70 items · Completed", 1);
        ctx.runOnClient(mc -> { TransferClickProbe.end(); TransferClickProbe.reportBurst("pack-stock", false);
            TransferClickProbe.reportBurst("pack-box", true); });
        LoopbackSmoke.signal("packed");
        await(ctx, "pack-verified");
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_menu");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_unpack");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(2));
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        attemptBlockedContainerClick(ctx);
        ctx.waitFor(mc -> ironInBox(mc.player.getInventory().getItem(2)) == 0 && mc.gui.screen() == null, 320);
        awaitReportCount(ctx, "Unpacked 70/70 items · Completed", 1);
        ctx.runOnClient(mc -> { TransferClickProbe.end(); TransferClickProbe.reportBurst("unpack-box", true);
            TransferClickProbe.reportBurst("unpack-stock", false); });
        LoopbackSmoke.signal("unpacked");
        await(ctx, "unpack-verified");
        await(ctx, "multi-unpack-ready");
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen screen
                && screen.getMenu().getRowCount() == 6
                && ironInBox(mc.player.getInventory().getItem(2)) == 70
                && mc.player.getInventory().countItem(Items.COBBLESTONE) == 33 * 64, 160);
        VanillaSmoke.closeToWorld(ctx);
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_menu");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_unpack");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(2));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitReportCount(ctx, "Unpacked 70/70 items · Completed", 2);
        LoopbackSmoke.signal("multi-unpacked");
        await(ctx, "multi-unpack-verified");

        await(ctx, "grouped-unpack-ready");
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen screen
                && screen.getMenu().getRowCount() == 6 && ironInBox(mc.player.getInventory().getItem(2)) == 30, 160);
        VanillaSmoke.closeToWorld(ctx);
        selectBox(ctx, false);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitReportCount(ctx, "Unpacked 30/30 items · Completed", 1);
        ctx.runOnClient(mc -> reportPortable("grouped-unpack", 4, 0));
        LoopbackSmoke.signal("grouped-unpacked");
        await(ctx, "grouped-unpack-verified");

        await(ctx, "bulk-pack-ready");
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 1280);
        ctx.waitFor(mc -> ironInBox(mc.player.getInventory().getItem(2)) == 34, 160);
        VanillaSmoke.closeToWorld(ctx);
        selectBox(ctx, true);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        ctx.runOnClient(mc -> mc.gui.screen().children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                .map(net.minecraft.client.gui.components.EditBox.class::cast).findFirst().orElseThrow().setValue("1280"));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_pack");
        awaitReportCount(ctx, "Packed 1280/1280 items · Completed", 1);
        ctx.runOnClient(mc -> reportPortable("bulk-pack", 21, 21));
        LoopbackSmoke.signal("bulk-packed");
        await(ctx, "bulk-pack-verified");

        selectBox(ctx, false);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitReportCount(ctx, "Unpacked 1314/1314 items · Completed", 1);
        ctx.runOnClient(mc -> reportPortable("bulk-unpack", 38, 4));
        LoopbackSmoke.signal("bulk-unpacked");
        await(ctx, "bulk-unpack-verified");
        await(ctx, "full-chest-ready");
        ctx.waitFor(mc -> ironInBox(mc.player.getInventory().getItem(2)) == 10, 160);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 54 * 64);
        VanillaSmoke.closeToWorld(ctx);
        selectBox(ctx, false);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitReportCount(ctx, "Unpacked 0/10 items · No compatible space in the container", 1);
        if (!new TransferClickProbe.Counts(0, 0, 0).equals(ctx.computeOnClient(mc -> TransferClickProbe.end()))) {
            throw new AssertionError("capacity-only recheck sent a slot click");
        }
        LoopbackSmoke.signal("full-chest-checked");
        await(ctx, "space-freed");
        selectBox(ctx, false);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitReportCount(ctx, "Unpacked 5/10 items · No compatible space in the container", 1);
        ctx.waitFor(mc -> ironInBox(mc.player.getInventory().getItem(2)) == 5 && mc.gui.screen() == null, 160);
        LoopbackSmoke.signal("freed-space-used");
        await(ctx, "space-verified");
        System.out.println("STASHROUTE_QA_PORTABLE_CLIENT_PASS");
    }

    private static void selectBox(ClientGameTestContext ctx, boolean into) {
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_menu");
        VanillaSmoke.clickButton(ctx, into ? "stashroute.panel.mode_pack" : "stashroute.panel.mode_unpack");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(2));
    }

    private static void reportPortable(String label, int limit, int minQuickMoves) {
        TransferClickProbe.end();
        var sample = TransferClickProbe.largest(true);
        int quickMoves = TransferClickProbe.portableQuickMoves();
        if (TransferClickProbe.portableMenus() != 1 || sample.count() > limit || quickMoves < minQuickMoves) {
            throw new AssertionError(label + " missed its portable batch target: " + sample + " quickMoves=" + quickMoves);
        }
        System.out.println("STASHROUTE_QA_PORTABLE_THROUGHPUT_PASS task=" + label + " clicks=" + sample.count()
                + " quickMoves=" + quickMoves + " menuCount=1 dispatchMs=" + sample.spanMs());
    }

    private static void assertBulk(TestServerContext server, String guest, int chest, int box) {
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == chest && ironInBox(p.getInventory().getItem(2)) == box
                    && VanillaSmoke.chestIron(p.getInventory()) == 0 && p.getInventory().getItem(0).isEmpty()
                    && p.containerMenu == p.inventoryMenu && p.containerMenu.getCarried().isEmpty();
        })) throw new AssertionError("bulk pack/unpack did not preserve the exact box/chest quantities and selected slot");
    }

    private static int chestOpens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST));
    }

    private static void attemptBlockedContainerClick(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>
                && mc.player.containerMenu != mc.player.inventoryMenu, 160);
        ctx.runOnClient(mc -> mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, 0, 0,
                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player));
    }

    private static void awaitReportCount(ClientGameTestContext ctx, String message, long count) {
        LoopbackSmoke.until(ctx, () -> {
            try (var lines = java.nio.file.Files.lines(java.nio.file.Path.of("logs/latest.log"))) {
                return lines.filter(line -> line.contains(message)).count() >= count;
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, "portable workflow did not report " + count + "× " + message);
    }

    private static void await(ClientGameTestContext ctx, String phase) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(phase), "portable handshake missing: " + phase);
    }

    private static int ironInBox(ItemStack stack) {
        if (!stack.is(Items.SHULKER_BOX)) return -1;
        return stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).allItemsCopyStream()
                .filter(item -> item.is(Items.IRON_INGOT)).mapToInt(ItemStack::getCount).sum();
    }
}

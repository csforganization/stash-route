package dev.stashroute.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.stats.Stat;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Physical keys in the guest, independent stock, menu and position checks on the TCP host. */
final class HeldActionsSmoke {
    private static final String AMOUNT = "dev.stashroute.panel.AmountScreen";
    private static final int HAND = 3;
    private static final BlockPos DECOY = new BlockPos(-2, -59, 31);
    private static final String START = " 0.5 -59 31.5 180 0";

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest, int stock) throws IOException {
        await(ctx, "held-closed");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.containerMenu == p.inventoryMenu;
        }, 100);
        server.runCommand("clear " + guest);
        server.runCommand("item replace entity " + guest + " hotbar.0 with minecraft:iron_ingot 9");
        server.runCommand("item replace entity " + guest + " hotbar.3 with minecraft:iron_ingot 5");
        LoopbackSmoke.signal("held-deposit-ready");
        await(ctx, "held-deposited");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
                    && VanillaSmoke.stock(s) == stock + 5 && VanillaSmoke.chestIron(p.getInventory()) == 9
                    && p.getInventory().getItem(HAND).isEmpty() && p.getInventory().getItem(0).getCount() == 9;
        }, 100);

        server.runCommand("item replace entity " + guest + " hotbar.3 with minecraft:iron_ingot 60");
        LoopbackSmoke.signal("held-withdraw-ready");
        await(ctx, "held-withdrawn");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
                    && p.getMainHandItem().is(Items.IRON_INGOT) && p.getMainHandItem().getCount() == 64
                    && VanillaSmoke.stock(s) == stock - 5 && VanillaSmoke.chestIron(p.getInventory()) == 79;
        }, 100);

        server.runCommand("fill -4 -60 2 3 -60 33 minecraft:stone");
        server.runCommand("fill -4 -59 2 3 -57 33 minecraft:air");
        server.runCommand("setblock -2 -59 31 minecraft:barrel");
        server.runCommand("item replace block -2 -59 31 container.0 with minecraft:iron_ingot 23");
        server.runCommand("tp " + guest + START);
        LoopbackSmoke.signal("held-decoy-ready");
        await(ctx, "held-region-ready");
        server.waitFor(s -> s.getPlayerList().getPlayerByName(guest).containerMenu == s.getPlayerList().getPlayerByName(guest).inventoryMenu, 100);
        int opens = stat(server, guest, Stats.CUSTOM.get(Stats.OPEN_CHEST));
        int barrels = stat(server, guest, Stats.CUSTOM.get(Stats.OPEN_BARREL));
        LoopbackSmoke.signal("held-find-ready");
        await(ctx, "held-stopped");
        if (!server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.getZ() < 30.5 && p.getZ() > 10 && p.containerMenu == p.inventoryMenu
                    && VanillaSmoke.stock(s) == stock - 5 && VanillaSmoke.chestIron(p.getInventory()) == 79;
        }) || stat(server, guest, Stats.CUSTOM.get(Stats.OPEN_CHEST)) != opens
                || stat(server, guest, Stats.CUSTOM.get(Stats.OPEN_BARREL)) != barrels) {
            throw new AssertionError("cancelled find must have moved but opened neither candidate");
        }
        server.runCommand("tp " + guest + START);
        LoopbackSmoke.signal("held-retry");
        await(ctx, "held-found");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.containerMenu != p.inventoryMenu && p.containerMenu.getCarried().isEmpty()
                    && p.position().distanceTo(Vec3.atCenterOf(VanillaSmoke.RIGHT)) < 6
                    && p.getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST) == opens + 1
                    && p.getStats().getValue(Stats.CUSTOM, Stats.OPEN_BARREL) == barrels
                    && s.overworld().getBlockEntity(DECOY) instanceof net.minecraft.world.Container barrel
                    && VanillaSmoke.chestIron(barrel) == 23
                    && VanillaSmoke.stock(s) == stock - 5 && VanillaSmoke.chestIron(p.getInventory()) == 79;
        }, 100);
        LoopbackSmoke.signal("held-verified");
        await(ctx, "held-closed-after-success");
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player.containerMenu == player.inventoryMenu;
        }, 100);
        for (BlockPos pos : List.of(VanillaSmoke.LEFT, VanillaSmoke.RIGHT)) {
            server.runCommand("data remove block " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " Items");
        }
        LoopbackSmoke.signal("held-stale-ready");
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player.getStats().getValue(Stats.CUSTOM, Stats.OPEN_CHEST) == opens + 2
                    && player.getStats().getValue(Stats.CUSTOM, Stats.OPEN_BARREL) == barrels
                    && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty()
                    && VanillaSmoke.stock(s) == 0 && VanillaSmoke.chestIron(player.getInventory()) == 79;
        }, 100);
        LoopbackSmoke.signal("held-stale-verified");
        System.out.println("STASHROUTE_QA_HELD_SERVER_PASS deposit=5 decoyStackUntouched=true withdraw=10 hand=64 overflow=6 cancelOpens=0 retainedChestOpens=1 outsideBarrelOpens=0 staleChestClosed=true");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        LoopbackSmoke.signal("held-closed");
        await(ctx, "held-deposit-ready");
        configureHeldBindings(ctx);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_4);
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().getCount() == 5
                && mc.player.getInventory().getItem(0).getCount() == 9, 100);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F13);
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().isEmpty()
                && VanillaSmoke.chestIron(mc.player.getInventory()) == 9, 300);
        LoopbackSmoke.signal("held-deposited");
        await(ctx, "held-withdraw-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().getCount() == 60, 100);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F14);
        ctx.waitFor(HeldActionsSmoke::amount, 100);
        if (!"1".equals(VanillaSmoke.amountValue(ctx))) throw new AssertionError("expected default withdrawal of one");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        ctx.waitFor(HeldActionsSmoke::idle, 100);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F14);
        ctx.waitFor(HeldActionsSmoke::amount, 100);
        ctx.runOnClient(mc -> mc.gui.screen().children().stream().filter(EditBox.class::isInstance)
                .map(EditBox.class::cast).findFirst().orElseThrow().setValue("10"));
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        ctx.getInput().pressKey(GLFW.GLFW_KEY_ENTER);
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().getCount() == 64
                && VanillaSmoke.chestIron(mc.player.getInventory()) == 79, 300);
        var transferClicks = ctx.computeOnClient(mc -> TransferClickProbe.end());
        if (transferClicks.pickup() + transferClicks.quickMove() + transferClicks.other() == 0) {
            throw new AssertionError("click observer did not see the withdrawal");
        }
        LoopbackSmoke.signal("held-withdrawn");
        await(ctx, "held-decoy-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.onGround() && mc.player.getZ() >= 31, 120);
        VanillaSmoke.classify(ctx, DECOY, 3, 23);
        int allStock = Integer.parseInt(VanillaSmoke.selectStockMaximum(ctx));
        VanillaSmoke.closeToWorld(ctx);
        createRegion(ctx);
        int scopedStock = Integer.parseInt(VanillaSmoke.selectStockMaximum(ctx));
        VanillaSmoke.closeToWorld(ctx);
        if (scopedStock <= 0 || allStock != scopedStock + 23) {
            throw new AssertionError("warehouse should exclude exactly the 23 iron in the nearer barrel");
        }
        LoopbackSmoke.signal("held-region-ready");
        await(ctx, "held-find-ready");
        var probe = ctx.computeOnClient(mc -> BaritoneSmoke.BaritoneProbe.open());
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F16);
        ctx.waitFor(mc -> idle(mc) && probe.pathing() && mc.player.getZ() < 29.5 && mc.player.getZ() > 15, 160);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F8);
        ctx.waitFor(mc -> idle(mc) && !probe.pathing(), 100);
        ctx.waitTicks(10);
        var stopped = ctx.computeOnClient(mc -> mc.player.position());
        for (int i = 0; i < 30; i++) {
            ctx.waitTick();
            if (!ctx.computeOnClient(mc -> idle(mc) && !probe.pathing() && mc.player.position().distanceToSqr(stopped) < .04)) {
                throw new AssertionError("F8 left a resumed path, movement, or an open container");
            }
        }
        var cancelled = ctx.computeOnClient(mc -> TransferClickProbe.end());
        if (cancelled.pickup() + cancelled.quickMove() + cancelled.other() != 0) throw new AssertionError("F8 find sent slot clicks");
        LoopbackSmoke.signal("held-stopped");
        await(ctx, "held-retry");
        ctx.waitFor(mc -> idle(mc) && mc.player.onGround() && mc.player.getZ() >= 31, 120);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F16);
        ctx.waitFor(mc -> mc.gui.screen() instanceof ContainerScreen screen && screen.getMenu().getRowCount() == 6
                && screen.getMenu().slots.stream().limit(54).anyMatch(slot -> slot.getItem().is(Items.IRON_INGOT)), 480);
        int id = ctx.computeOnClient(mc -> mc.player.containerMenu.containerId);
        ctx.waitTicks(65);
        var clicks = ctx.computeOnClient(mc -> TransferClickProbe.end());
        if (clicks.pickup() + clicks.quickMove() + clicks.other() != 0 || !ctx.computeOnClient(mc ->
                mc.gui.screen() instanceof ContainerScreen screen && screen.getMenu().containerId == id)) {
            throw new AssertionError("find must leave the same synchronized chest menu open without a container click");
        }
        LoopbackSmoke.signal("held-found");
        await(ctx, "held-verified");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("held-closed-after-success");
        await(ctx, "held-stale-ready");
        if (Integer.parseInt(VanillaSmoke.selectStockMaximum(ctx)) != scopedStock) {
            throw new AssertionError("the stale chest must still be present in the client cache before Find");
        }
        VanillaSmoke.closeToWorld(ctx);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F16);
        await(ctx, "held-stale-verified");
        var staleClicks = ctx.computeOnClient(mc -> TransferClickProbe.end());
        if (staleClicks.pickup() + staleClicks.quickMove() + staleClicks.other() != 0 || !ctx.computeOnClient(HeldActionsSmoke::idle)) {
            throw new AssertionError("a stale last candidate must close with no inventory clicks");
        }
        System.out.println("STASHROUTE_QA_HELD_CLIENT_PASS boundInput=true configRebind=F15-to-F16 returnedToConfig=true amountCancelled=true cancelledPathStopped=true heldMenuTicks=65 clicks=0 staleChestClosed=true keySaveFailureReported=true");
    }

    private static int stat(TestServerContext server, String guest, Stat<?> stat) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats().getValue(stat));
    }

    private static void createRegion(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(ctx, "stashroute.region.new");
        ctx.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            var values = List.of("Held actions", "0", "-3", "2", "33");
            if (fields.size() != values.size()) throw new AssertionError("unexpected region form");
            for (int i = 0; i < fields.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(ctx, "stashroute.region.save");
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().startsWith("Held actions"), "saved warehouse region");
        VanillaSmoke.closeToWorld(ctx);
    }

    private static Screen openBindingEditor(ClientGameTestContext ctx) {
        // The QA source set does not link the subject or require the optional Mod Menu mod.
        Screen config = ctx.computeOnClient(mc -> {
            try {
                var screen = (Screen) Class.forName("dev.stashroute.client.StashRouteConfigScreen")
                        .getConstructor(Screen.class).newInstance(mc.gui.screen());
                mc.gui.setScreen(screen);
                return screen;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not open the subject's config screen", e);
            }
        });
        VanillaSmoke.clickButton(ctx, "stashroute.config.keybindings");
        ctx.waitFor(mc -> mc.gui.screen() != null && mc.gui.screen().getClass().getName()
                .equals("dev.stashroute.client.StashRouteKeyBindingsScreen"), 100);
        var editor = ctx.computeOnClient(mc -> mc.gui.screen());
        if (ctx.computeOnClient(mc -> editor.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> VanillaSmoke.labelIs(b, "stashroute.config.shortcut_binding")).count()) != 8L) {
            throw new AssertionError("expected eight StashRoute binding rows");
        }
        return config;
    }

    static void checkRestoredBindings(ClientGameTestContext ctx) {
        var title = ctx.computeOnClient(mc -> mc.gui.screen());
        var config = openBindingEditor(ctx);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> bindingRow(b, "held_deposit", "key.keyboard.f13")) != null
                && VanillaSmoke.findButton(mc, b -> bindingRow(b, "held_withdraw", "key.keyboard.f14")) != null
                && VanillaSmoke.findButton(mc, b -> bindingRow(b, "held_find", "key.keyboard.f16")) != null, 100);
        VanillaSmoke.clickButton(ctx, "gui.done");
        ctx.waitFor(mc -> mc.gui.screen() == config, 100);
        VanillaSmoke.clickButton(ctx, "gui.cancel");
        ctx.waitFor(mc -> mc.gui.screen() == title, 100);
        System.out.println("STASHROUTE_QA_HELD_RESTART_PASS deposit=F13 withdraw=F14 find=F16");
    }

    private static void configureHeldBindings(ClientGameTestContext ctx) throws IOException {
        var config = openBindingEditor(ctx);
        var editor = ctx.computeOnClient(mc -> mc.gui.screen());
        for (var action : List.of("held_deposit", "held_withdraw", "held_find")) {
            ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> bindingRow(b, action, "key.keyboard.unknown")) != null, 100);
        }
        assign(ctx, "held_deposit", GLFW.GLFW_KEY_F13, "key.keyboard.f13");
        assign(ctx, "held_withdraw", GLFW.GLFW_KEY_F14, "key.keyboard.f14");
        assign(ctx, "held_find", GLFW.GLFW_KEY_F15, "key.keyboard.f15");
        var options = ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("options.txt"));
        assign(ctx, "held_find", GLFW.GLFW_KEY_BACKSPACE, "key.keyboard.unknown");
        if (!Files.readAllLines(options).contains("key_key.stashroute.held_find:key.keyboard.unknown")) {
            throw new AssertionError("Backspace did not clear the find binding");
        }
        checkBindingSaveFailure(ctx, options);
        assign(ctx, "held_find", GLFW.GLFW_KEY_F16, "key.keyboard.f16");
        capture(ctx, "held_find");
        ctx.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        ctx.waitFor(mc -> mc.gui.screen() == editor && VanillaSmoke.findButton(mc,
                b -> bindingRow(b, "held_find", "key.keyboard.f16")) != null, 100);
        VanillaSmoke.clickButton(ctx, "gui.done");
        ctx.waitFor(mc -> mc.gui.screen() == config, 100);
        VanillaSmoke.clickButton(ctx, "gui.cancel");
        ctx.waitFor(HeldActionsSmoke::idle, 100);
        var saved = Files.readAllLines(options);
        if (!saved.containsAll(List.of("key_key.stashroute.held_deposit:key.keyboard.f13",
                "key_key.stashroute.held_withdraw:key.keyboard.f14", "key_key.stashroute.held_find:key.keyboard.f16"))) {
            throw new AssertionError("held bindings did not survive capture cancellation and closing config");
        }
    }

    private static void checkBindingSaveFailure(ClientGameTestContext ctx, java.nio.file.Path options) throws IOException {
        var backup = Files.createTempFile(options.getParent(), "qa-options-", ".txt");
        Files.copy(options, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.delete(options);
        try {
            Files.createDirectory(options);
            assign(ctx, "held_find", GLFW.GLFW_KEY_F15, "key.keyboard.f15");
            if (!ctx.computeOnClient(mc -> {
                var editor = mc.gui.screen();
                try {
                    var flag = editor.getClass().getDeclaredField("saveFailed");
                    flag.setAccessible(true);
                    return flag.getBoolean(editor);
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError("could not verify the binding editor's save feedback", failure);
                }
            })) throw new AssertionError("the binding editor did not report the failed write");
        } finally {
            Files.deleteIfExists(options);
            Files.move(backup, options);
        }
    }

    private static void assign(ClientGameTestContext ctx, String action, int code, String key) {
        capture(ctx, action);
        ctx.getInput().pressKey(code);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> bindingRow(b, action, key)) != null, 100);
    }

    private static void capture(ClientGameTestContext ctx, String action) {
        var name = Component.translatable("stashroute.config.shortcut_name." + action);
        VanillaSmoke.clickButtonMatching(ctx, b -> VanillaSmoke.labelIs(b, "stashroute.config.shortcut_binding")
                && b.getMessage().getString().contains(name.getString()), action);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> b.getMessage().getString().equals(
                Component.translatable("stashroute.config.shortcut_waiting", name).getString())) != null, 100);
    }

    private static boolean bindingRow(Button button, String action, String key) {
        var expected = Component.translatable("stashroute.config.shortcut_binding",
                Component.translatable("stashroute.config.shortcut_name." + action), Component.translatable(key));
        return VanillaSmoke.labelIs(button, "stashroute.config.shortcut_binding")
                && button.getMessage().getString().equals(expected.getString());
    }

    private static boolean idle(Minecraft mc) {
        return mc.player != null && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu;
    }

    private static boolean amount(Minecraft mc) {
        return mc.gui.screen() != null && mc.gui.screen().getClass().getName().equals(AMOUNT);
    }

    private static void await(ClientGameTestContext ctx, String marker) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(marker), "held-actions timed out waiting for " + marker);
    }
}

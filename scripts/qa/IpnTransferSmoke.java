package dev.stashroute.qa;

import java.io.IOException;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;

/** Same two ordinary orders, with and without IPN; server independently verifies conservation. */
final class IpnTransferSmoke {
    private IpnTransferSmoke() {}

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        server.runCommand("clear " + guest);
        server.runCommand("data remove block 0 -59 -2 Items");
        server.runCommand("data remove block 1 -59 -2 Items");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:bricks 64");
        LoopbackSmoke.signal("ipn-withdraw-ready");
        await(ctx, "ipn-scan-finished");
        expect(server, guest, 64, 0);
        LoopbackSmoke.signal("ipn-scan-verified");
        await(ctx, "ipn-withdraw-finished");
        expect(server, guest, 34, 30);

        server.runCommand("clear " + guest);
        server.runCommand("data remove block 0 -59 -2 Items");
        server.runCommand("item replace entity " + guest + " inventory.0 with minecraft:bricks 64");
        LoopbackSmoke.signal("ipn-deposit-ready");
        await(ctx, "ipn-deposit-finished");
        expect(server, guest, 30, 34);
        LoopbackSmoke.signal("ipn-deposit-verified");
        batchHost(ctx, server, guest);
        for (int size : new int[]{18, 35}) largeHost(ctx, server, guest, size, true);
        if (LoopbackSmoke.signalled("preparation-modmenu")) largeHost(ctx, server, guest, 35, false);
        System.out.println("STASHROUTE_QA_IPN_TRANSFER_SERVER_PASS loadedScanUnchanged=true removed=30 left=34 deposited=30 remainder=34 cursor=empty");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        await(ctx, "ipn-withdraw-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().countItem(Items.BRICKS) == 0, 160);
        // No region was set in this fixture. Refresh deliberately stale storage through the restored entry.
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.cache_menu");
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.scan_all");
        // The world UI is already closed while a scan is selecting/walking. Wait for a real
        // completion before pressing the inventory key, which otherwise cancels an active scan.
        LoopbackSmoke.until(ctx, () -> {
            try (var lines = java.nio.file.Files.lines(java.nio.file.Path.of("logs/latest.log"))) {
                return lines.anyMatch(line -> line.contains("Cache scan: 1 scanned, 0 failed, 0 unfinished · Completed"));
            } catch (IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }, "loaded-scope cache scan did not complete");
        ctx.waitFor(IpnTransferSmoke::idle, 160);
        int scanClicks = pickupOnly(ctx);
        if (scanClicks != 0) throw new AssertionError("A loaded-scope scan must not send slot clicks: " + scanClicks);
        LoopbackSmoke.signal("ipn-scan-finished");
        await(ctx, "ipn-scan-verified");

        VanillaSmoke.openWarehouse(ctx);
        ctx.runOnClient(mc -> edit(mc).setValue("minecraft:bricks"));
        ctx.waitTick();
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        if (!VanillaSmoke.amountValue(ctx).equals("64")) throw new AssertionError("Loaded-scope scan did not refresh the cached stack");
        enqueue30(ctx);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().countItem(Items.BRICKS) == 30, 340);
        int withdraw = pickupOnly(ctx);
        ctx.runOnClient(mc -> TransferClickProbe.reportBurst("withdraw-30-of-64", false));
        LoopbackSmoke.signal("ipn-withdraw-finished");

        await(ctx, "ipn-deposit-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().getItem(9).is(Items.BRICKS)
                && mc.player.getInventory().getItem(9).getCount() == 64, 160);
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(9));
        enqueue30(ctx);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().getItem(9).getCount() == 34, 340);
        int deposit = pickupOnly(ctx);
        int expected = FabricLoader.getInstance().isModLoaded("inventoryprofilesnext") ? 4 : 32;
        if (withdraw != expected || deposit != expected) throw new AssertionError("Ordinary PICKUP count: withdraw=" + withdraw
                + ", deposit=" + deposit + ", expected=" + expected);
        LoopbackSmoke.signal("ipn-deposit-finished");
        await(ctx, "ipn-deposit-verified");
        batchGuest(ctx);
        for (int size : new int[]{18, 35}) largeGuest(ctx, size, true);
        if (LoopbackSmoke.signalled("preparation-modmenu")) {
            setFastTransfers(ctx, false);
            largeGuest(ctx, 35, false);
            setFastTransfers(ctx, true);
        }
        System.out.println("STASHROUTE_QA_IPN_TRANSFER_CLIENT_PASS scanClicks=" + scanClicks + " withdrawClicks=" + withdraw
                + " depositClicks=" + deposit + " requested=30");
    }

    private static int pickupOnly(ClientGameTestContext ctx) {
        var counts = ctx.computeOnClient(mc -> TransferClickProbe.end());
        require(counts.quickMove() == 0 && counts.other() == 0, "expected only PICKUP: " + counts);
        return counts.pickup();
    }

    private static void batchHost(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        server.runCommand("clear " + guest);
        for (int slot = 0; slot < 3; slot++) server.runCommand("item replace block 0 -59 -2 container." + slot + " with minecraft:bricks 64");
        LoopbackSmoke.signal("whole-refresh");
        await(ctx, "whole-cached");
        int before = opens(server, guest);
        LoopbackSmoke.signal("whole-withdraw");
        await(ctx, "whole-withdrawn");
        expect(server, guest, 0, 192);
        require(opens(server, guest) == before + 1, "whole withdrawal must reuse one menu");
        LoopbackSmoke.signal("whole-deposit");
        await(ctx, "whole-deposited");
        expect(server, guest, 192, 0);
        require(opens(server, guest) == before + 2, "whole deposit must reuse one menu");
        LoopbackSmoke.signal("whole-lock");
        await(ctx, "whole-lock-done");
        expect(server, guest, 128, 64);
        require(opens(server, guest) == before + 3, "fallback must use one menu");
        require(!LoopbackSmoke.signalled("preparation-ipn") || server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getInventory().getItem(8).isEmpty()),
                "the protected destination must remain empty");
        server.runCommand("clear " + guest);
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:bricks 64");
        server.runCommand("item replace block 0 -59 -2 container.1 with minecraft:bricks 10");
        server.runCommand("item replace block 0 -59 -2 container.2 with minecraft:air");
        LoopbackSmoke.signal("mixed-stock-ready");
        await(ctx, "mixed-stock-cached");
        require(opens(server, guest) == before + 4, "unexpected extra visit during mixed-stock cache refresh");
        LoopbackSmoke.signal("mixed-stock-start");
        await(ctx, "mixed-stock-done");
        expect(server, guest, 42, 32);
        require(opens(server, guest) == before + 5, "mixed-stock exact withdrawal must use one menu");
        LoopbackSmoke.signal("whole-verified");
        System.out.println("STASHROUTE_QA_WHOLE_SERVER_PASS stock=128 player=64 eachVisit=1 protectedSlot=empty cursor=empty mixedStock=42+32");
    }

    private static void batchGuest(ClientGameTestContext ctx) throws IOException {
        boolean ipn = FabricLoader.getInstance().isModLoaded("inventoryprofilesnext");
        await(ctx, "whole-refresh");
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 0);
        ctx.waitFor(mc -> mc.player.containerMenu.slots.stream().limit(54).map(slot -> slot.getItem())
                .filter(stack -> stack.is(Items.BRICKS)).mapToInt(stack -> stack.getCount()).sum() == 192, 100);
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("whole-cached");
        await(ctx, "whole-withdraw");
        enqueueWithdrawal(ctx, 192);
        var withdrawn = executeBatch(ctx, 192);
        LoopbackSmoke.signal("whole-withdrawn");
        await(ctx, "whole-deposit");
        var slots = ctx.computeOnClient(mc -> java.util.stream.IntStream.range(0, 36)
                .filter(i -> mc.player.getInventory().getItem(i).is(Items.BRICKS)).boxed().toList());
        require(slots.size() == 3, "expected three full stacks");
        VanillaSmoke.openWarehouse(ctx);
        for (int slot : slots) {
            VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(slot));
            VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
            VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        }
        var deposited = executeBatch(ctx, 0);
        var expected = new TransferClickProbe.Counts(0, 3, 0);
        require(expected.equals(withdrawn) && expected.equals(deposited),
                "whole transfer packet counts: withdraw=" + withdrawn + " deposit=" + deposited + " expected=" + expected);
        LoopbackSmoke.signal("whole-deposited");
        await(ctx, "whole-lock");
        if (ipn) ctx.runOnClient(mc -> setLock(true));
        enqueueWithdrawal(ctx, 64);
        var fallback = executeBatch(ctx, 64);
        require(fallback.equals(ipn ? new TransferClickProbe.Counts(2, 0, 0) : new TransferClickProbe.Counts(0, 1, 0)), "protected destination must use PICKUP: " + fallback);
        if (ipn) ctx.runOnClient(mc -> setLock(false));
        LoopbackSmoke.signal("whole-lock-done");
        await(ctx, "mixed-stock-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().countItem(Items.BRICKS) == 0, 100);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 0);
        ctx.waitFor(mc -> mc.player.containerMenu.slots.stream().limit(54).map(slot -> slot.getItem())
                .filter(stack -> stack.is(Items.BRICKS)).mapToInt(stack -> stack.getCount()).sum() == 74, 100);
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("mixed-stock-cached");
        await(ctx, "mixed-stock-start");
        enqueueWithdrawal(ctx, 32);
        var mixed = executeBatch(ctx, 32);
        require(mixed.equals(new TransferClickProbe.Counts(2, 0, 0)), "half of 64 should beat whole 10 plus remainder: " + mixed);
        LoopbackSmoke.signal("mixed-stock-done");
        await(ctx, "whole-verified");
        System.out.println("STASHROUTE_QA_WHOLE_CLIENT_PASS ipn=" + ipn + " withdrawal=" + withdrawn + " deposit=" + deposited
                + " fallback=" + fallback + " mixed=" + mixed);
    }

    private static void largeHost(ClientGameTestContext ctx, TestServerContext server, String guest, int size, boolean fast) throws IOException {
        String key = size + "-" + fast;
        server.runOnServer(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            var inventory = player.getInventory();
            inventory.clearContent();
            inventory.setItem(0, new net.minecraft.world.item.ItemStack(Items.DIAMOND, 7));
            player.inventoryMenu.broadcastChanges();
            var left = (Container) s.overworld().getBlockEntity(VanillaSmoke.LEFT);
            var right = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            left.clearContent();
            right.clearContent();
            for (int i = 0; i < size; i++) {
                var box = i < 27 ? left : right;
                box.setItem(i % 27, new net.minecraft.world.item.ItemStack(Items.BRICKS, 64));
            }
            right.setItem(26, new net.minecraft.world.item.ItemStack(Items.DIAMOND, 5));
            left.setChanged();
            right.setChanged();
        });
        LoopbackSmoke.signal("large-ready-" + key);
        await(ctx, "large-cached-" + key);
        int before = opens(server, guest);
        LoopbackSmoke.signal("large-withdraw-" + key);
        await(ctx, "large-withdrawn-" + key);
        expect(server, guest, 0, size * 64);
        require(opens(server, guest) == before + 1, "large withdrawal must be one visit");
        LoopbackSmoke.signal("large-deposit-" + key);
        await(ctx, "large-deposited-" + key);
        expect(server, guest, size * 64, 0);
        require(opens(server, guest) == before + 2, "large deposit must be one visit");
        require(server.computeOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            var chest = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            return p.getInventory().getItem(0).is(Items.DIAMOND) && p.getInventory().getItem(0).getCount() == 7
                    && chest.getItem(26).is(Items.DIAMOND) && chest.getItem(26).getCount() == 5;
        }), "large transfers must leave unselected stacks untouched");
        LoopbackSmoke.signal("large-verified-" + key);
        System.out.println("STASHROUTE_QA_LARGE_SERVER_PASS slots=" + size + " items=" + size * 64 + " visits=1+1 unchangedDiamonds=true");
    }

    private static void largeGuest(ClientGameTestContext ctx, int size, boolean fast) throws IOException {
        String key = size + "-" + fast;
        await(ctx, "large-ready-" + key);
        ctx.getInput().pressKey(opts -> opts.keyHotbarSlots[0]);
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().getItem(0).is(Items.DIAMOND)
                && mc.player.getInventory().countItem(Items.BRICKS) == 0, 120);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 0);
        ctx.waitFor(mc -> mc.player.containerMenu.slots.stream().limit(54).map(slot -> slot.getItem())
                .filter(stack -> stack.is(Items.BRICKS)).mapToInt(stack -> stack.getCount()).sum() == size * 64, 100);
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("large-cached-" + key);
        await(ctx, "large-withdraw-" + key);
        enqueueWithdrawal(ctx, size * 64);
        var withdrawn = executeBatch(ctx, size * 64);
        long withdrawMs = ctx.computeOnClient(mc -> TransferClickProbe.dispatchSpanMs());
        LoopbackSmoke.signal("large-withdrawn-" + key);
        await(ctx, "large-deposit-" + key);
        var slots = ctx.computeOnClient(mc -> java.util.stream.IntStream.range(0, 36)
                .filter(i -> mc.player.getInventory().getItem(i).is(Items.BRICKS)).boxed().toList());
        require(slots.size() == size, "expected every full stack, protected hand omitted");
        VanillaSmoke.openWarehouse(ctx);
        var board = VanillaSmoke.board(ctx);
        ctx.runOnClient(mc -> {
            // Drive the actual warehouse widget with Shift. No private queue mutation or server input.
            for (int slot : slots) {
                var point = board.inventory(slot);
                var button = new net.minecraft.client.input.MouseButtonInfo(org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT,
                        org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT);
                var event = new net.minecraft.client.input.MouseButtonEvent(point[0], point[1], button);
                mc.gui.screen().mouseClicked(event, false);
                mc.gui.screen().mouseReleased(event);
            }
        });
        var deposited = executeBatch(ctx, 0);
        long depositMs = ctx.computeOnClient(mc -> TransferClickProbe.dispatchSpanMs());
        var expected = new TransferClickProbe.Counts(0, size, 0);
        require(expected.equals(withdrawn) && expected.equals(deposited), "large quick move counts " + withdrawn + " / " + deposited);
        require(fast ? Math.max(withdrawMs, depositMs) < 50 : Math.min(withdrawMs, depositMs) >= 300,
                "unexpected " + (fast ? "burst" : "confirmed") + " dispatch interval: " + withdrawMs + " / " + depositMs);
        LoopbackSmoke.signal("large-deposited-" + key);
        await(ctx, "large-verified-" + key);
        System.out.println("STASHROUTE_QA_LARGE_CLIENT_PASS slots=" + size + " fast=" + fast + " quickMoves=" + size + "+" + size
                + " withdrawDispatchMs=" + withdrawMs + " depositDispatchMs=" + depositMs);
    }

    private static void setFastTransfers(ClientGameTestContext ctx, boolean fast) throws IOException {
        double[] button = ctx.computeOnClient(mc -> {
            try {
                var api = Class.forName("com.terraformersmc.modmenu.ModMenu");
                var factory = api.getMethod("getConfigScreen", String.class, net.minecraft.client.gui.screens.Screen.class);
                var screen = (net.minecraft.client.gui.screens.Screen) factory.invoke(null, "stashroute", null);
                require(screen != null, "Mod Menu did not expose a StashRoute configuration screen");
                mc.gui.setScreen(screen);
                var toggles = screen.children().stream().filter(net.minecraft.client.gui.components.CycleButton.class::isInstance)
                        .map(net.minecraft.client.gui.components.CycleButton.class::cast).toList();
                require(toggles.size() == 3 && Boolean.TRUE.equals(toggles.get(1).getValue())
                        && Boolean.TRUE.equals(toggles.get(2).getValue()), "expected independent default-on crafting and surplus switches");
                var toggle = toggles.getFirst();
                require(Boolean.valueOf(!fast).equals(toggle.getValue()), "unexpected initial fast transfer setting");
                return new double[]{toggle.getX() + toggle.getWidth() / 2.0, toggle.getY() + toggle.getHeight() / 2.0};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not resolve registered Mod Menu config factory", e);
            }
        });
        if (!fast) ctx.takeScreenshot("stashroute-064-modmenu-config");
        VanillaSmoke.clickGui(ctx, button);
        require(ctx.computeOnClient(mc -> mc.gui.screen().children().stream()
                .filter(net.minecraft.client.gui.components.AbstractSliderButton.class::isInstance)
                .map(net.minecraft.client.gui.components.AbstractSliderButton.class::cast)
                .anyMatch(slider -> slider.active)), "crafting is on, so its batch limit must remain editable");
        VanillaSmoke.clickButton(ctx, "stashroute.config.save");
        ctx.waitFor(IpnTransferSmoke::idle, 80);
        var saved = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
                FabricLoader.getInstance().getConfigDir().resolve("stashroute.json"))).getAsJsonObject();
        require(saved.get("fastTransfers").getAsBoolean() == fast && saved.get("fastCrafting").getAsBoolean()
                && saved.get("returnCraftSurplus").getAsBoolean(), "configuration was not saved or changed an independent switch");
        System.out.println("STASHROUTE_QA_MODMENU_CONFIG_PASS fastTransfers=" + fast + " fastCrafting=true surplus=true");
    }

    private static void setLock(boolean locked) {
        try {
            var features = Class.forName("org.anti_ad.mc.ipnext.config.Features");
            var setting = features.getMethod("getENABLE_LOCK_SLOTS").invoke(features.getField("INSTANCE").get(null));
            setting.getClass().getMethod("setValue", boolean.class).invoke(setting, locked);
            var handler = Class.forName("org.anti_ad.mc.ipnext.event.LockSlotsHandler");
            @SuppressWarnings("unchecked")
            var slots = (java.util.Set<Integer>) handler.getMethod("getLockedInvSlotsStoredValue").invoke(handler.getField("INSTANCE").get(null));
            if (locked) slots.add(8); else slots.remove(8);
            var ipn = Class.forName("org.anti_ad.mc.ipn.api.access.IPN");
            var observed = (java.util.List<?>) ipn.getMethod("getLockedSlots").invoke(ipn.getMethod("getInstance").invoke(null));
            require(observed.contains(8) == locked, "lock must be observable on the official IPN facade: " + observed);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("could not configure isolated IPN lock", failure);
        }
    }

    private static void enqueueWithdrawal(ClientGameTestContext ctx, int amount) {
        VanillaSmoke.openWarehouse(ctx);
        ctx.runOnClient(mc -> edit(mc).setValue("minecraft:bricks"));
        ctx.waitTick();
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        ctx.runOnClient(mc -> edit(mc).setValue(Integer.toString(amount)));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private static TransferClickProbe.Counts executeBatch(ClientGameTestContext ctx, int expected) {
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().countItem(Items.BRICKS) == expected, 340);
        return ctx.computeOnClient(mc -> TransferClickProbe.end());
    }

    private static int opens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats().getValue(
                net.minecraft.stats.Stats.CUSTOM, net.minecraft.stats.Stats.OPEN_CHEST));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static boolean idle(Minecraft mc) {
        return mc.player != null && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty();
    }
    private static void expect(TestServerContext server, String guest, int chestCount, int playerCount) {
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player != null && stock(s) == chestCount && player.getInventory().countItem(Items.BRICKS) == playerCount
                    && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty();
        }, 100);
    }
    private static int stock(MinecraftServer server) {
        return ((Container) server.overworld().getBlockEntity(VanillaSmoke.LEFT)).countItem(Items.BRICKS)
                + ((Container) server.overworld().getBlockEntity(VanillaSmoke.RIGHT)).countItem(Items.BRICKS);
    }
    private static EditBox edit(Minecraft mc) {
        return mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
    }
    private static void enqueue30(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> edit(mc).setValue("30"));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }
    private static void await(ClientGameTestContext ctx, String state) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(state), "ordinary transfer handshake missing: " + state);
    }
}

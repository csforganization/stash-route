package dev.stashroute.qa;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.mixin.client.gametest.input.MouseHandlerAccessor;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** A real auto-transfer and cancellation on the unmodified TCP menu protocol. */
final class TransferSmoke {
    private static final BlockPos BARREL = new BlockPos(0, -59, 2);

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        await(ctx, "base-menu-closed");
        server.runCommand("setblock 0 -59 2 minecraft:barrel[facing=north,open=false]");
        refill(server, guest, 18);
        LoopbackSmoke.signal("transfer-fixture");

        await(ctx, "stock-cached");
        server.runCommand("item replace block 1 -59 -2 container.0 with minecraft:air");
        LoopbackSmoke.signal("stock-changed");
        await(ctx, "order-selected");
        assertCounts(server, guest, 24, 17, 0);
        // Delay just the first automatic use past the manual 750 ms correlation window.
        // The real server still opens the menu and sends all acknowledgments itself.
        var delayed = new AtomicBoolean();
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer && player.getName().getString().equals(guest)
                    && delayed.compareAndSet(false, true)) {
                long start = System.nanoTime();
                try { Thread.sleep(1000); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
                long elapsed = (System.nanoTime() - start) / 1_000_000;
                if (elapsed < 900) throw new AssertionError("Expected a delayed server open");
                System.out.println("STASHROUTE_QA_OPEN_DELAY_MS=" + elapsed);
            }
            return InteractionResult.PASS;
        });
        LoopbackSmoke.signal("start-allowed");
        await(ctx, "order-finished");
        if (!delayed.get()) throw new AssertionError("No delayed use");
        assertCounts(server, guest, 0, 0, 41);
        System.out.println("STASHROUTE_QA_TRANSFER_SERVER_PASS chest=0 barrel=0 guest=41");

        refill(server, guest, 0);
        LoopbackSmoke.signal("cancel-fixture");
        await(ctx, "order-cancelled");
        assertCounts(server, guest, 0, 17, 24);
        LoopbackSmoke.signal("cancel-verified");
        System.out.println("STASHROUTE_QA_CANCEL_SERVER_PASS chest=0 barrel=17 guest=24");

        await(ctx, "cancel-menu-closed");
        capacityFixture(server, guest);
        LoopbackSmoke.signal("capacity-fixture");
        await(ctx, "deposit-selected");
        assertCapacity(server, guest, 59, 12, true);
        LoopbackSmoke.signal("deposit-allowed");
        await(ctx, "deposit-finished");
        assertCapacity(server, guest, 64, 7, false);
        System.out.println("STASHROUTE_QA_CAPACITY_SERVER_PASS requested=12 chest=0 barrel=64 guest=7");
        LoopbackSmoke.signal("deposit-verified");

        server.runCommand("clear " + guest);
        server.runCommand("item replace entity " + guest + " inventory.0 with minecraft:iron_ingot 12");
        server.runCommand("item replace entity " + guest + " inventory.1 with minecraft:gold_ingot 3");
        server.runCommand("data remove block 0 -59 2 Items");
        LoopbackSmoke.signal("same-container-fixture");
        await(ctx, "same-container-selected");
        int before = barrelOpens(server, guest);
        LoopbackSmoke.signal("same-container-start");
        await(ctx, "same-container-finished");
        assertCounts(server, guest, 0, 12, 0);
        // The guest's local close can precede the host processing the close packet.
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            var barrel = (Container) s.overworld().getBlockEntity(BARREL);
            return barrel.countItem(Items.GOLD_INGOT) == 3 && player.getInventory().countItem(Items.GOLD_INGOT) == 0
                    && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        }, 100);
        int opens = barrelOpens(server, guest) - before;
        if (opens != 1) throw new AssertionError("two eligible deposits should open the same barrel once, got " + opens);
        System.out.println("STASHROUTE_QA_SINGLE_MENU_BATCH_SERVER_PASS opens=" + opens + " iron=12 gold=3");
        LoopbackSmoke.signal("same-container-verified");
        await(ctx, "same-container-withdraw-selected");
        int beforeWithdraw = barrelOpens(server, guest);
        LoopbackSmoke.signal("same-container-withdraw-start");
        await(ctx, "same-container-withdraw-finished");
        assertCounts(server, guest, 0, 0, 12);
        // Local close precedes delivery of the close packet over the test TCP connection.
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            var barrel = (Container) s.overworld().getBlockEntity(BARREL);
            return barrel.countItem(Items.GOLD_INGOT) == 0 && player.getInventory().countItem(Items.GOLD_INGOT) == 3
                    && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        }, 100);
        int withdrawOpens = barrelOpens(server, guest) - beforeWithdraw;
        if (withdrawOpens != 1) throw new AssertionError("withdrawing two different items reopened the same barrel: " + withdrawOpens + " opens");
        System.out.println("STASHROUTE_QA_SINGLE_MENU_WITHDRAW_SERVER_PASS opens=" + withdrawOpens + " iron=12 gold=3");
        LoopbackSmoke.signal("same-container-withdraw-verified");

        server.runCommand("clear " + guest);
        server.runCommand("data remove block 0 -59 2 Items");
        server.runCommand("data remove block 0 -59 -2 Items");
        server.runCommand("data remove block 1 -59 -2 Items");
        server.runCommand("item replace block 0 -59 2 container.0 with minecraft:iron_ingot 4");
        server.runCommand("item replace block 0 -59 2 container.1 with minecraft:gold_ingot 5");
        server.runCommand("item replace block 0 -59 2 container.2 with minecraft:emerald 7");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:diamond 6");
        LoopbackSmoke.signal("return-fixture");
        await(ctx, "return-queued");
        int barrelBeforeReturn = barrelOpens(server, guest);
        int chestBeforeReturn = chestOpens(server, guest);
        LoopbackSmoke.signal("return-start");
        await(ctx, "return-done");
        int a = barrelOpens(server, guest) - barrelBeforeReturn;
        int b = chestOpens(server, guest) - chestBeforeReturn;
        if (a != 2 || b != 1) throw new AssertionError("A → A → B → A must open A twice and B once, got " + a + "/" + b);
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            var barrel = (Container) s.overworld().getBlockEntity(BARREL);
            var chest = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            var inventory = p.getInventory();
            return barrel.isEmpty() && chest.isEmpty() && inventory.countItem(Items.IRON_INGOT) == 4
                    && inventory.countItem(Items.GOLD_INGOT) == 5 && inventory.countItem(Items.DIAMOND) == 6
                    && inventory.countItem(Items.EMERALD) == 7 && p.containerMenu == p.inventoryMenu
                    && p.containerMenu.getCarried().isEmpty();
        }, 100);
        System.out.println("STASHROUTE_QA_MENU_RETURN_PASS sequence=A,A,B,A opensA=2 opensB=1");
        LoopbackSmoke.signal("return-verified");

        server.runCommand("clear " + guest);
        server.runCommand("setblock 0 -59 -2 minecraft:air");
        server.runCommand("setblock 1 -59 -2 minecraft:air");
        fillStorage(server, BARREL, true);
        server.runCommand("item replace block 0 -59 2 container.0 with minecraft:iron_ingot 63");
        for (int i = 0; i < 3; i++) server.runCommand("item replace entity " + guest + " inventory." + i + " with minecraft:iron_ingot");
        LoopbackSmoke.signal("full-cache-ready");
        await(ctx, "full-cache-queued");
        int beforeFull = barrelOpens(server, guest);
        LoopbackSmoke.signal("full-cache-start");
        await(ctx, "full-cache-done");
        if (barrelOpens(server, guest) - beforeFull != 1) throw new AssertionError("same verified full barrel reopened");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.chestIron((Container) s.overworld().getBlockEntity(BARREL)) == 64
                    && VanillaSmoke.chestIron(p.getInventory()) == 2 && p.containerMenu == p.inventoryMenu
                    && p.containerMenu.getCarried().isEmpty();
        }, 100);
        System.out.println("STASHROUTE_QA_FULL_BARREL_PASS opens=1 moved=1 left=2");
        LoopbackSmoke.signal("full-cache-verified");
    }

    private static int barrelOpens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats()
                .getValue(Stats.CUSTOM, Stats.OPEN_BARREL));
    }

    private static int chestOpens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats()
                .getValue(Stats.CUSTOM, Stats.OPEN_CHEST));
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("base-menu-closed");
        await(ctx, "transfer-fixture");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 0, 200);
        refresh(ctx, VanillaSmoke.LEFT, 6, 42);
        VanillaSmoke.classify(ctx, BARREL, 3, 17);
        expectMax(ctx, "59");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("stock-cached");
        await(ctx, "stock-changed");
        expectMax(ctx, "59");
        VanillaSmoke.closeToWorld(ctx);
        refresh(ctx, VanillaSmoke.LEFT, 6, 24);
        expectMax(ctx, "41");
        System.out.println("STASHROUTE_QA_CACHE_REFRESH_PASS cached=59 stale=59 reopened=41");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        LoopbackSmoke.signal("order-selected");
        await(ctx, "start-allowed");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 41, 320);
        ctx.waitFor(mc -> mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 80);
        LoopbackSmoke.signal("order-finished");
        await(ctx, "cancel-fixture");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 0, 200);
        refresh(ctx, VanillaSmoke.LEFT, 6, 24);
        refresh(ctx, BARREL, 3, 17);
        expectMax(ctx, "41");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        // The double chest is nearest. Stop after its first confirmed transfer, before opening the barrel.
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 24, 250);
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F8);
        ctx.waitTicks(30);
        if (ctx.computeOnClient(mc -> VanillaSmoke.chestIron(mc.player.getInventory())) != 24) {
            throw new AssertionError("withdrawal continued after F8");
        }
        LoopbackSmoke.signal("order-cancelled");
        await(ctx, "cancel-verified");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("cancel-menu-closed");
        await(ctx, "capacity-fixture");
        ctx.waitFor(mc -> mc.player.getInventory().getItem(9).getCount() == 12
                && mc.player.getInventory().getItem(10).getCount() == 3, 160);
        refresh(ctx, VanillaSmoke.LEFT, 6, 0);
        refresh(ctx, BARREL, 3, 59);
        selectDeposit(ctx);
        LoopbackSmoke.signal("deposit-selected");
        await(ctx, "deposit-allowed");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 7, 350);
        ctx.waitFor(mc -> mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 160);
        ctx.waitTicks(20); // The occupied fallback chest must not absorb the remainder or leave items on the cursor.
        if (ctx.computeOnClient(mc -> VanillaSmoke.chestIron(mc.player.getInventory())) != 7) {
            throw new AssertionError("expected exactly five iron to fit in the server's remaining space");
        }
        LoopbackSmoke.signal("deposit-finished");
        await(ctx, "deposit-verified");

        await(ctx, "same-container-fixture");
        ctx.waitFor(mc -> mc.player.getInventory().getItem(9).getCount() == 12
                && mc.player.getInventory().getItem(10).getCount() == 3, 160);
        refresh(ctx, BARREL, 3, 0);
        VanillaSmoke.openWarehouse(ctx);
        enqueueEntireSlot(ctx, 9);
        enqueueEntireSlot(ctx, 10);
        LoopbackSmoke.signal("same-container-selected");
        await(ctx, "same-container-start");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> mc.player.getInventory().getItem(9).isEmpty()
                && mc.player.getInventory().getItem(10).isEmpty()
                && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 320);
        LoopbackSmoke.signal("same-container-finished");
        await(ctx, "same-container-verified");
        VanillaSmoke.openWarehouse(ctx);
        enqueueStock(ctx, "minecraft:iron_ingot", "12");
        setStockSearch(ctx, "_ingot");
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.panel.sort")
                && b.getMessage().getString().contains("Creative tab order")) != null, 80);
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.panel.clear"))) == null) {
            throw new AssertionError("creative tab sorting cleared the queued iron withdrawal");
        }
        System.out.println("STASHROUTE_QA_CREATIVE_SORT_PASS survival=true retainedQueue=true");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.sort");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.sort_count_asc");
        ctx.waitTick();
        if (ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.panel.clear"))) == null) {
            throw new AssertionError("sorting cleared the queued iron withdrawal");
        }
        enqueueFirstVisibleStock(ctx, "gold first after sorting by quantity", "3");
        System.out.println("STASHROUTE_QA_STOCK_SORT_PASS sorted=true retainedQueue=true");
        LoopbackSmoke.signal("same-container-withdraw-selected");
        await(ctx, "same-container-withdraw-start");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> mc.player.getInventory().countItem(Items.IRON_INGOT) == 12
                && mc.player.getInventory().countItem(Items.GOLD_INGOT) == 3
                && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 320);
        LoopbackSmoke.signal("same-container-withdraw-finished");
        await(ctx, "same-container-withdraw-verified");
        await(ctx, "return-fixture");
        refresh(ctx, BARREL, 3, 4);
        refresh(ctx, VanillaSmoke.RIGHT, 6, 0);
        VanillaSmoke.openWarehouse(ctx);
        enqueueStock(ctx, "minecraft:iron_ingot", "4");
        enqueueStock(ctx, "minecraft:gold_ingot", "5");
        enqueueStock(ctx, "minecraft:diamond", "6");
        enqueueStock(ctx, "minecraft:emerald", "7");
        LoopbackSmoke.signal("return-queued");
        await(ctx, "return-start");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> {
            var inventory = mc.player.getInventory();
            return inventory.countItem(Items.IRON_INGOT) == 4 && inventory.countItem(Items.GOLD_INGOT) == 5
                    && inventory.countItem(Items.DIAMOND) == 6 && inventory.countItem(Items.EMERALD) == 7
                    && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu;
        }, 320);
        LoopbackSmoke.signal("return-done");
        await(ctx, "return-verified");
        await(ctx, "full-cache-ready");
        ctx.waitFor(mc -> mc.level.getBlockState(VanillaSmoke.LEFT).isAir()
                && mc.level.getBlockState(VanillaSmoke.RIGHT).isAir(), 160);
        refresh(ctx, BARREL, 3, 63);
        VanillaSmoke.openWarehouse(ctx);
        for (int i = 9; i < 12; i++) enqueueEntireSlot(ctx, i);
        LoopbackSmoke.signal("full-cache-queued");
        await(ctx, "full-cache-start");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        LoopbackSmoke.until(ctx, () -> {
            try (var lines = java.nio.file.Files.lines(java.nio.file.Path.of("logs/latest.log"))) {
                return lines.filter(line -> line.contains("Deposit Iron Ingot: 0/1 confirmed · No compatible space in the container")).count() >= 2;
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, "full barrel queue did not report both unfilled orders");
        LoopbackSmoke.signal("full-cache-done");
        await(ctx, "full-cache-verified");
    }

    private static void enqueueStock(ClientGameTestContext ctx, String id, String amount) {
        setStockSearch(ctx, id);
        enqueueFirstVisibleStock(ctx, id, amount);
    }

    private static void setStockSearch(ClientGameTestContext ctx, String query) {
        ctx.runOnClient(mc -> mc.gui.screen().children().stream()
                .filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                .map(net.minecraft.client.gui.components.EditBox.class::cast).findFirst().orElseThrow().setValue(query));
        ctx.waitTick();
    }

    private static void enqueueFirstVisibleStock(ClientGameTestContext ctx, String item, String amount) {
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        String actual = VanillaSmoke.amountValue(ctx);
        if (!amount.equals(actual)) throw new AssertionError("wrong stock for " + item + ": " + actual);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private static void enqueueEntireSlot(ClientGameTestContext ctx, int slot) {
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(slot));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private static void selectDeposit(ClientGameTestContext ctx) {
        VanillaSmoke.openWarehouse(ctx);
        var board = VanillaSmoke.board(ctx);
        VanillaSmoke.moveGui(ctx, board.inventory(9));
        // Fabric 0.161.0 TestInput.holdMouse synthesizes a MouseButtonInfo with no modifiers.
        // Drive the same Minecraft mouse handler with the explicit GLFW Shift bit instead.
        shiftMouse(ctx, GLFW.GLFW_PRESS);
        try {
            // Traverse the middle slot without stopping there, then revisit both selected slots.
            VanillaSmoke.moveGui(ctx, board.inventory(11));
            VanillaSmoke.moveGui(ctx, board.inventory(9));
        } finally {
            shiftMouse(ctx, GLFW.GLFW_RELEASE);
        }
        ctx.waitTick();
        for (int i = 0; i < 2; i++) {
            VanillaSmoke.clickGui(ctx, board.queue(i));
            String amount = VanillaSmoke.amountValue(ctx);
            String expected = i == 0 ? "12" : "3";
            if (!expected.equals(amount)) throw new AssertionError("Shift drag order " + i + " must select " + expected + ", got " + amount);
            VanillaSmoke.clickButton(ctx, "gui.cancel");
        }
        System.out.println("STASHROUTE_QA_SHIFT_BATCH_PASS crossedSlots=2 revisited=true selected=12/3");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.clear");
        VanillaSmoke.clickGui(ctx, board.inventory(9));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        if (!"12".equals(VanillaSmoke.amountValue(ctx))) throw new AssertionError("deposit maximum must be twelve");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private static void shiftMouse(ClientGameTestContext ctx, int action) {
        ctx.runOnClient(mc -> ((MouseHandlerAccessor) mc.mouseHandler).invokeOnButton(
                mc.getWindow().handle(), new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, GLFW.GLFW_MOD_SHIFT), action));
        ctx.waitTick();
    }

    private static void capacityFixture(TestServerContext server, String guest) {
        server.runCommand("clear " + guest);
        server.runCommand("item replace entity " + guest + " inventory.0 with minecraft:iron_ingot 12");
        server.runCommand("item replace entity " + guest + " inventory.1 with minecraft:gold_ingot 3");
        fillStorage(server, VanillaSmoke.LEFT, false);
        fillStorage(server, VanillaSmoke.RIGHT, false);
        fillStorage(server, BARREL, true);
    }

    private static void fillStorage(TestServerContext server, BlockPos pos, boolean onePartialStack) {
        String slots = IntStream.range(0, 27).mapToObj(i -> String.format("{Slot:%db,id:\"minecraft:%s\",count:%d}",
                i, i == 0 && onePartialStack ? "iron_ingot" : "cobblestone", i == 0 && onePartialStack ? 59 : 64))
                .collect(Collectors.joining(",", "[", "]"));
        server.runCommand("data merge block %d %d %d {Items:%s}".formatted(pos.getX(), pos.getY(), pos.getZ(), slots));
    }

    private static void assertCapacity(TestServerContext server, String guest, int barrel, int inventory, boolean before) {
        assertCounts(server, guest, 0, barrel, inventory);
        boolean intact = server.computeOnServer(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            var left = (Container) s.overworld().getBlockEntity(VanillaSmoke.LEFT);
            var right = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            var storage = (Container) s.overworld().getBlockEntity(BARREL);
            return left.countItem(net.minecraft.world.item.Items.COBBLESTONE) == 27 * 64
                    && right.countItem(net.minecraft.world.item.Items.COBBLESTONE) == 27 * 64
                    && storage.countItem(net.minecraft.world.item.Items.COBBLESTONE) == 26 * 64
                    && player.getInventory().getItem(9).getCount() == inventory
                    && player.getInventory().countItem(net.minecraft.world.item.Items.GOLD_INGOT) == 3
                    && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        });
        if (!intact) throw new AssertionError("capacity fixture filler/inventory/cursor changed unexpectedly " + (before ? "before" : "after") + " Start");
    }

    private static void refresh(ClientGameTestContext ctx, BlockPos pos, int rows, int expected) {
        VanillaSmoke.openStorage(ctx, pos, rows, expected);
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void expectMax(ClientGameTestContext ctx, String expected) {
        String actual = VanillaSmoke.selectStockMaximum(ctx);
        if (!expected.equals(actual)) throw new AssertionError("expected cached Max " + expected + ", got " + actual);
    }

    private static void await(ClientGameTestContext ctx, String state) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(state), "transfer handshake timed out: " + state);
    }

    private static void refill(TestServerContext server, String guest, int left) {
        // The guest signals after its *local* menu closes. Clearing before the TCP close
        // reaches the host can sync the empty slots to the retired container menu instead.
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        }, 100);
        server.runCommand("clear " + guest);
        server.runCommand("item replace block 1 -59 -2 container.0 with " + (left == 0 ? "minecraft:air" : "minecraft:iron_ingot " + left));
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:iron_ingot 24");
        server.runCommand("item replace block 0 -59 2 container.0 with minecraft:iron_ingot 17");
    }

    private static void assertCounts(TestServerContext server, String guest, int chest, int barrel, int inventory) {
        String expected = chest + "/" + barrel + "/" + inventory;
        String actual = server.computeOnServer(s -> counts(s, guest));
        if (!expected.equals(actual)) throw new AssertionError("server chest/barrel/inventory: expected " + expected + ", got " + actual);
    }

    private static String counts(MinecraftServer server, String guest) {
        return VanillaSmoke.stock(server) + "/" + VanillaSmoke.chestIron((Container) server.overworld().getBlockEntity(BARREL))
                + "/" + VanillaSmoke.chestIron(server.getPlayerList().getPlayerByName(guest).getInventory());
    }
}

package dev.stashroute.smoke;

import baritone.api.BaritoneAPI;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.panel.AmountScreen;
import dev.stashroute.panel.WarehouseScreen;
import dev.stashroute.storage.StoredContainer;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;

/** Classify and use a barrel through the installed mod's screens, not its store/controller APIs. */
final class WarehouseRoundTrip {
    private static final BlockPos BARREL = new BlockPos(0, -59, -2);

    private WarehouseRoundTrip() {}

    static void run(ClientGameTestContext ctx, TestServerContext server) {
        server.runCommand("fill -3 -60 -3 3 -60 3 minecraft:stone");
        server.runCommand("fill -3 -59 -3 3 -56 3 minecraft:air");
        server.runCommand("setblock 0 -59 -2 minecraft:barrel[facing=south]");
        server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:iron_ingot 1");
        server.runCommand("clear @a");
        server.runCommand("tp @a 0.5 -59 0.5 180 29");
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos()));
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(ContainerScreen.class);
        ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.getRowCount() == 3
                && menu.getSlot(0).getItem().is(Items.IRON_INGOT) && menu.getSlot(0).getItem().getCount() == 1);
        boolean check26_2 = "26.2".equals(System.getProperty("stashroute.smoke.mc"));
        if (check26_2) {
            // Vanilla predicts a correct shift-click. The server need not echo the removed item.
            ctx.runOnClient(c -> c.gameMode.handleContainerInput(c.player.containerMenu.containerId, 0, 0,
                    ContainerInput.QUICK_MOVE, c.player));
            ctx.waitFor(c -> c.player.containerMenu.getSlot(0).getItem().isEmpty()
                    && c.player.getInventory().countItem(Items.IRON_INGOT) == 1);
        }
        ctx.clickScreenButton("stashroute.classify.button");
        ctx.clickScreenButton("stashroute.classify.save");
        ctx.waitForScreen(ContainerScreen.class);
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        if (check26_2) verifyFirstClassification(ctx, server);
        assertServerCounts(ctx, server, 1, 0);

        // An entity use has no block prediction sequence. A manual block open must not be
        // necessary to make the first automatic transfer work after closing the entity menu.
        if (check26_2) {
            server.runCommand("summon minecraft:chest_minecart 0.5 -59 -0.8");
            server.runCommand("tp @a 0.5 -59 0.5 180 44");
            ctx.waitFor(c -> c.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                    && hit.getEntity() instanceof net.minecraft.world.entity.vehicle.minecart.MinecartChest);
            ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitForScreen(ContainerScreen.class);
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitForScreen(null);
            server.runCommand("tp @e[type=minecraft:chest_minecart] 3 -59 3");
            assertServerCounts(ctx, server, 1, 0);
        }
        boolean testPort = Boolean.getBoolean("stashroute.smoke.port");
        if (testPort) cancelWalk(ctx, server);
        transferOne(ctx, -1); // First (and only) cached stock cell.
        assertServerCounts(ctx, server, 0, 1);
        if (testPort) {
            if (!server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getZ() < 4)) {
                throw new AssertionError("Server did not see the player walk back to the barrel");
            }
            org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_RELEASE_WALK_PASS cancelled=true reached=true");
        }
        int slot = ctx.computeOnClient(c -> {
            for (int i = 0; i < 36; i++) if (c.player.getInventory().getItem(i).is(Items.IRON_INGOT)) return i;
            throw new AssertionError("Missing synchronized iron for the return deposit");
        });
        if (check26_2) repeatOpeningSnapshot(false);
        transferOne(ctx, slot);
        assertServerCounts(ctx, server, 1, 0);
        if (check26_2) {
            // A real change in any other slot must still interrupt the next withdrawal.
            repeatOpeningSnapshot(true);
            start(ctx, -1);
            ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.getSlot(1).getItem().is(Items.TORCH));
            ctx.waitTicks(5);
            ctx.waitForScreen(ContainerScreen.class);
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitForScreen(null);
            assertServerCounts(ctx, server, 1, 0);
            org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke")
                    .info("STASHROUTE_MINECART_PASS withdrawn=1 deposited=1 changedSlotStopped=true");
        }
        org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_RELEASE_ROUND_TRIP_PASS withdrawn=1 deposited=1");
    }

    // A server extension can resend the same contents before the first transfer click.
    private static void repeatOpeningSnapshot(boolean changeSlot) {
        var refresh = new AtomicBoolean(true);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer server) || !BARREL.equals(hit.getBlockPos())
                    || !(level.getBlockEntity(BARREL) instanceof MenuProvider provider)
                    || !refresh.compareAndSet(true, false)) return InteractionResult.PASS;
            if (server.openMenu(provider).isEmpty()) throw new AssertionError("Cannot open barrel");
            var menu = server.containerMenu;
            if (changeSlot) menu.getSlot(1).set(new ItemStack(Items.TORCH));
            menu.sendAllDataToRemote();
            server.connection.send(new ClientboundContainerSetSlotPacket(menu.containerId,
                    menu.incrementStateId(), 0, menu.getSlot(0).getItem()));
            server.connection.send(new ClientboundSetCursorItemPacket(menu.getCarried()));
            org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke")
                    .info("STASHROUTE_OPEN_REFRESH changed={}", changeSlot);
            return InteractionResult.SUCCESS;
        });
    }

    private static void verifyFirstClassification(ClientGameTestContext ctx, TestServerContext server) {
        assertServerCounts(ctx, server, 0, 1);
        ctx.getInput().pressKey(options -> options.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        ctx.clickScreenButton("stashroute.open");
        ctx.waitForScreen(WarehouseScreen.class);
        ctx.waitTick();
        ctx.runOnClient(c -> {
            var visible = (Map<?, ?>) PreparationReportSmoke.value(ClientUi.screen(c), "included");
            if (visible.size() != 1 || !(visible.values().iterator().next() instanceof StoredContainer stored)
                    || stored.hasStock(new ItemStack(Items.IRON_INGOT))) {
                throw new AssertionError("First classification saved stale stock after a predicted withdrawal: " + visible);
            }
        });
        ctx.clickScreenButton("gui.back");
        ctx.waitForScreen(InventoryScreen.class);
        ctx.getInput().pressKey(options -> options.keyInventory);
        ctx.waitForScreen(null);
        ctx.waitFor(c -> c.hitResult instanceof BlockHitResult hit && BARREL.equals(hit.getBlockPos()));
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(ContainerScreen.class);
        ctx.waitFor(c -> c.player.containerMenu instanceof ChestMenu menu && menu.slots.getLast().getItem().is(Items.IRON_INGOT));
        ctx.runOnClient(c -> c.gameMode.handleContainerInput(c.player.containerMenu.containerId, c.player.containerMenu.slots.size() - 1, 0,
                ContainerInput.QUICK_MOVE, c.player));
        ctx.waitFor(c -> c.player.containerMenu.getSlot(0).getItem().is(Items.IRON_INGOT)
                && c.player.getInventory().countItem(Items.IRON_INGOT) == 0);
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitForScreen(null);
        assertServerCounts(ctx, server, 1, 0);
        org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke")
                .info("STASHROUTE_FIRST_CLASSIFICATION_PASS stale=0 reopened=1");
    }

    private static void cancelWalk(ClientGameTestContext ctx, TestServerContext server) {
        server.runCommand("fill -3 -60 4 3 -60 16 minecraft:stone");
        server.runCommand("fill -3 -59 4 3 -56 16 minecraft:air");
        server.runCommand("tp @a 0.5 -59 14.5 180 0");
        ctx.waitFor(c -> c.player.getZ() > 14);
        start(ctx, -1);
        ctx.waitFor(c -> c.player.getZ() < 13 && c.player.getZ() > 8 && pathing(), 200);
        ctx.getInput().pressKey(InputConstants.KEY_F8);
        ctx.waitFor(c -> !pathing(), 100);
        ctx.waitTicks(15);
        double stopped = server.computeOnServer(s -> s.getPlayerList().getPlayers().getFirst().getZ());
        if (stopped <= 6 || stopped >= 14) throw new AssertionError("F8 did not stop the player out of reach: " + stopped);
        assertServerCounts(ctx, server, 1, 0);
    }

    private static boolean pathing() {
        return BaritoneAPI.getProvider().getPrimaryBaritone().getPathingBehavior().isPathing();
    }

    private static void start(ClientGameTestContext ctx, int slot) {
        ctx.getInput().pressKey(options -> options.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        ctx.clickScreenButton("stashroute.open");
        ctx.waitForScreen(WarehouseScreen.class);
        ctx.waitTick();
        // Visible board layout, in scaled GUI pixels (also used by the detailed 26.2 client fixture).
        double[] xy = ctx.computeOnClient(c -> {
            var w = c.getWindow();
            int width = w.getGuiScaledWidth(), height = w.getGuiScaledHeight();
            int body = Math.min(352, width - 12), cell = Math.clamp((body - 104) / 9, 18, 20);
            int rows = Math.clamp((height - 120 - 4 * cell) / cell, 1, 3);
            int top = Math.max(4, (height - 112 - (4 + rows) * cell) / 2);
            int inventoryY = top + 95 + rows * cell;
            double x = (width - body) / 2 + (Math.max(0, slot) % 9 + .5) * cell;
            double y = (slot < 0 ? top + 62 : slot < 9 ? inventoryY + 3 * cell + 3 : inventoryY + (slot / 9 - 1) * cell) + cell * .5;
            return new double[] {x * w.getScreenWidth() / width, y * w.getScreenHeight() / height};
        });
        ctx.getInput().setCursorPos(xy[0], xy[1]);
        ctx.waitTick();
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitForScreen(AmountScreen.class);
        ctx.clickScreenButton("stashroute.panel.apply"); // The quantity dialog defaults to one.
        ctx.waitForScreen(WarehouseScreen.class);
        // Applying the amount re-initializes the board. Start deliberately refuses unseen orders:
        // wait for its next rendered frame before pressing, as a player must when clicking the control.
        ctx.waitTick();
        ctx.clickScreenButton("stashroute.panel.start");
        ctx.waitForScreen(null); // A refused Start leaves the board open; distinguish it from a transfer failure.
    }

    private static void transferOne(ClientGameTestContext ctx, int slot) {
        start(ctx, slot);
        ctx.waitFor(c -> c.player.getInventory().countItem(Items.IRON_INGOT) == (slot < 0 ? 1 : 0)
                && c.player.containerMenu == c.player.inventoryMenu && c.player.containerMenu.getCarried().isEmpty(), 320);
        ctx.waitForScreen(null);
    }

    private static void assertServerCounts(ClientGameTestContext ctx, TestServerContext server, int stock, int inventory) {
        // The server can receive the final menu close after the client already displays the world.
        // This keeps server reads on its own thread even with early 26.1 Fabric API (no server.waitFor).
        for (int tick = 0; tick < 100; tick++) {
            if (server.computeOnServer(s -> {
                var player = s.getPlayerList().getPlayers().getFirst();
                return s.overworld().getBlockEntity(BARREL) instanceof Container barrel
                        && barrel.countItem(Items.IRON_INGOT) == stock && player.getInventory().countItem(Items.IRON_INGOT) == inventory
                        && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
            })) return;
            ctx.waitTick();
        }
        throw new AssertionError("Server did not confirm barrel/player iron " + stock + "/" + inventory + " and closed menu with empty cursor");
    }
}

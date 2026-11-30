package dev.stashroute.qa;

import java.io.IOException;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/** Dimension transition and ordinary client movement against the same private server. */
final class TravelSmoke {
    private static final BlockPos BARREL = new BlockPos(5, 80, 9);
    private static final BlockPos NEAR = new BlockPos(5, 80, 6);
    private static final BlockPos FAR = new BlockPos(5, 80, 2);

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        server.runCommand("clear " + guest);
        server.runCommand("setblock 1 -59 -2 minecraft:air");
        server.runCommand("setblock 0 -59 -2 minecraft:air");
        server.runCommand("setblock 0 -59 2 minecraft:air");
        server.runCommand("execute in minecraft:the_nether run forceload add 5 9");
        server.runOnServer(s -> { s.getLevel(Level.NETHER).getChunk(0, 0); });
        platform(server, "overworld", 11);
        platform(server, "the_nether", 9);
        teleport(server, guest, "overworld", NEAR);
        LoopbackSmoke.signal("travel-overworld");
        await(ctx, "travel-overworld-cached");
        teleport(server, guest, "the_nether", NEAR);
        LoopbackSmoke.signal("travel-nether");
        await(ctx, "travel-nether-cached");
        teleport(server, guest, "overworld", NEAR);
        LoopbackSmoke.signal("travel-back");
        await(ctx, "travel-overworld-retained");
        boolean isolated = server.computeOnServer(s -> iron(s.overworld()) == 11 && iron(s.getLevel(Level.NETHER)) == 9
                && VanillaSmoke.chestIron(s.getPlayerList().getPlayerByName(guest).getInventory()) == 0);
        if (!isolated) throw new AssertionError("dimension selections unexpectedly changed authoritative stock");
        teleport(server, guest, "overworld", FAR);
        LoopbackSmoke.signal("walk-ready");
        await(ctx, "walk-done");
        boolean movedNormally = server.computeOnServer(s -> {
            var overworld = s.overworld();
            var player = s.getPlayerList().getPlayerByName(guest);
            if (player.getZ() <= FAR.getZ() + 2 || player.getY() != 80 || iron(overworld) != 0
                    || iron(s.getLevel(Level.NETHER)) != 9 || VanillaSmoke.chestIron(player.getInventory()) != 11
                    || player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return false;
            for (int z = FAR.getZ(); z < BARREL.getZ(); z++) {
                var p = new BlockPos(BARREL.getX(), 80, z);
                if (!overworld.getBlockState(p).isAir() || !overworld.getBlockState(p.above()).isAir()
                        || !overworld.getBlockState(p.below()).is(Blocks.STONE)) return false;
            }
            return overworld.getBlockState(BARREL).is(Blocks.BARREL);
        });
        if (!movedNormally) throw new AssertionError("server did not confirm movement, 11 iron, and intact aisle");
        System.out.println("STASHROUTE_QA_WALK_SERVER_PASS startZ=2.5 moved=true intactAisle=true overworld=0 nether=9 guest=11");
        LoopbackSmoke.signal("walk-verified");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        await(ctx, "travel-overworld");
        at(ctx, Level.OVERWORLD, NEAR);
        VanillaSmoke.classify(ctx, BARREL, 3, 11);
        maximum(ctx, "11");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("travel-overworld-cached");
        await(ctx, "travel-nether");
        at(ctx, Level.NETHER, NEAR);
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        if (!ctx.computeOnClient(mc -> mc.gui.screen().getClass().getName().equals(VanillaSmoke.WAREHOUSE))) {
            throw new AssertionError("an Overworld stock entry leaked to an unclassified Nether bucket");
        }
        VanillaSmoke.closeToWorld(ctx);
        VanillaSmoke.classify(ctx, BARREL, 3, 9);
        maximum(ctx, "9");
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("travel-nether-cached");
        await(ctx, "travel-back");
        at(ctx, Level.OVERWORLD, NEAR);
        maximum(ctx, "11"); // Do not reopen the barrel: this is the retained Overworld cache.
        VanillaSmoke.closeToWorld(ctx);
        System.out.println("STASHROUTE_QA_DIMENSION_PASS samePos=5,80,9 overworld=11 netherBeforeScan=empty nether=9 returned=11");
        LoopbackSmoke.signal("travel-overworld-retained");
        await(ctx, "walk-ready");
        at(ctx, Level.OVERWORLD, FAR);
        if (!ctx.computeOnClient(mc -> mc.player.getEyePosition().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(BARREL)) > 6.0)) {
            throw new AssertionError("walking fixture started within interaction range");
        }
        maximum(ctx, "11");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == 11, 480);
        ctx.waitFor(mc -> mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu, 160);
        LoopbackSmoke.signal("walk-done");
        await(ctx, "walk-verified");
    }

    private static void at(ClientGameTestContext ctx, net.minecraft.resources.ResourceKey<Level> dimension, BlockPos pos) {
        ctx.waitFor(mc -> mc.level != null && mc.level.dimension().equals(dimension) && mc.player != null
                && mc.player.blockPosition().equals(pos) && mc.player.onGround() && mc.gui.screen() == null
                && mc.level.getBlockState(BARREL).is(Blocks.BARREL)
                && VanillaSmoke.chestIron(mc.player.getInventory()) == 0, 400);
    }

    private static void maximum(ClientGameTestContext ctx, String expected) {
        String actual = VanillaSmoke.selectStockMaximum(ctx);
        if (!expected.equals(actual)) throw new AssertionError("expected dimension-scoped Max " + expected + ", got " + actual);
    }

    private static void await(ClientGameTestContext ctx, String state) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(state), "travel handshake timed out: " + state);
    }

    private static void teleport(TestServerContext server, String player, String dim, BlockPos pos) {
        server.runCommand(("execute in minecraft:%s run tp %s %s %d %s 0 0").formatted(
                dim, player, pos.getX() + .5, pos.getY(), pos.getZ() + .5));
    }

    private static void platform(TestServerContext server, String dim, int iron) {
        String exec = "execute in minecraft:" + dim + " run ";
        server.runCommand(exec + "fill 0 79 0 12 79 12 minecraft:stone");
        server.runCommand(exec + "fill 0 80 0 12 83 12 minecraft:air");
        server.runCommand(exec + "setblock 5 80 9 minecraft:barrel[facing=north,open=false]");
        server.runCommand(exec + "item replace block 5 80 9 container.0 with minecraft:iron_ingot " + iron);
    }

    private static int iron(Level level) {
        return VanillaSmoke.chestIron((Container) level.getBlockEntity(BARREL));
    }
}

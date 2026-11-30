package dev.stashroute.qa;

import java.io.IOException;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Tests the installed Cookery bag through an actual TCP inventory, including its nested item data. */
final class CookerySmoke {
    private static final Identifier BAG = Identifier.fromNamespaceAndPath("kaleidoscope_cookery", "transmutation_lunch_bag");
    private static final BlockPos BOX = new BlockPos(2, -59, 0);
    private static final String FILLED = BAG + "[kaleidoscope_cookery:transmutation_lunch_bag_items=[{id:\"minecraft:apple\",count:2}]]";

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        server.runCommand("setblock 0 -59 -2 air");
        server.runCommand("setblock 1 -59 -2 air");
        server.runCommand("setblock 2 -59 0 minecraft:barrel[facing=west]");
        server.runCommand("item replace entity " + guest + " inventory.0 with " + FILLED);
        server.runCommand("item replace block 2 -59 0 container.0 with " + BAG);
        LoopbackSmoke.signal("cookery-ready");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-deposited"), "bag deposit failed");
        if (!server.computeOnServer(s -> count((Container) s.overworld().getBlockEntity(BOX), CookerySmoke::filled) == 1
                && count(s.getPlayerList().getPlayerByName(guest).getInventory(), CookerySmoke::isBag) == 0)) {
            throw new AssertionError("server did not receive the filled bag intact");
        }
        LoopbackSmoke.signal("cookery-deposit-verified");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-withdrawn"), "bag withdrawal failed");
        if (!server.computeOnServer(s -> count(s.getPlayerList().getPlayerByName(guest).getInventory(), CookerySmoke::filled) == 1
                && count((Container) s.overworld().getBlockEntity(BOX), CookerySmoke::isBag) == 1
                && count((Container) s.overworld().getBlockEntity(BOX), CookerySmoke::filled) == 0)) {
            throw new AssertionError("server did not keep the empty bag and return the filled bag intact");
        }
        System.out.println("STASHROUTE_QA_COOKERY_SERVER_PASS filledBagRoundTrip=true emptyBagUntouched=true");
        int before = server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats()
                .getValue(net.minecraft.stats.Stats.CUSTOM, net.minecraft.stats.Stats.OPEN_BARREL));
        LoopbackSmoke.signal("cookery-withdraw-verified");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-mixed"), "mixed bag queue did not finish");
        var counts = server.computeOnServer(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            var box = (Container) s.overworld().getBlockEntity(BOX);
            if (count(box, CookerySmoke::filled) != 1 || count(box, CookerySmoke::isBag) != 1
                    || count(player.getInventory(), CookerySmoke::isBag) != 1 || count(player.getInventory(), CookerySmoke::filled) != 0
                    || player.containerMenu != player.inventoryMenu) throw new AssertionError("mixed queue moved the wrong bags");
            return player.getStats().getValue(net.minecraft.stats.Stats.CUSTOM, net.minecraft.stats.Stats.OPEN_BARREL) - before;
        });
        if (counts != 1) throw new AssertionError("deposit followed by withdrawal reopened the same barrel: " + counts + " opens");
        System.out.println("STASHROUTE_QA_COOKERY_MIXED_PASS opens=" + counts);
        LoopbackSmoke.signal("cookery-mixed-verified");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-ready"), "host did not prepare a filled bag");
        VanillaSmoke.closeToWorld(ctx);
        VanillaSmoke.classify(ctx, BOX, 3, 0);
        int source = ctx.computeOnClient(mc -> {
            for (int slot = 0; slot < 36; slot++) {
                if (filled(mc.player.getInventory().getItem(slot))) return slot;
            }
            throw new AssertionError("client did not receive the filled lunch bag after opening the barrel");
        });
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(source));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> mc.gui.screen() == null && count(mc.player.getInventory(), CookerySmoke::isBag) == 0, 200);
        LoopbackSmoke.signal("cookery-deposited");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-deposit-verified"), "host did not verify bag deposit");
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(1));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        if (!"1".equals(VanillaSmoke.amountValue(ctx))) throw new AssertionError("bag variants were merged");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> mc.gui.screen() == null && count(mc.player.getInventory(), CookerySmoke::filled) == 1, 200);
        LoopbackSmoke.signal("cookery-withdrawn");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-withdraw-verified"), "host did not verify bag withdrawal");
        int filledSlot = ctx.computeOnClient(mc -> {
            for (int slot = 0; slot < 36; slot++) if (filled(mc.player.getInventory().getItem(slot))) return slot;
            throw new AssertionError("the returned filled bag is missing");
        });
        VanillaSmoke.openWarehouse(ctx);
        enqueue(ctx, VanillaSmoke.board(ctx).inventory(filledSlot));
        enqueue(ctx, VanillaSmoke.board(ctx).stock(0));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
        ctx.waitFor(mc -> mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu
                && count(mc.player.getInventory(), CookerySmoke::isBag) == 1
                && count(mc.player.getInventory(), CookerySmoke::filled) == 0, 240);
        LoopbackSmoke.signal("cookery-mixed");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("cookery-mixed-verified"), "host did not verify mixed queue opens");
        System.out.println("STASHROUTE_QA_COOKERY_CLIENT_PASS");
    }

    private static void enqueue(ClientGameTestContext ctx, double[] slot) {
        VanillaSmoke.clickGui(ctx, slot);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
    }

    private static boolean isBag(ItemStack stack) { return !stack.isEmpty() && BAG.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())); }

    private static boolean filled(ItemStack stack) {
        if (!isBag(stack)) return false;
        try {
            var itemClass = stack.getItem().getClass();
            var items = itemClass.getMethod("getItems", ItemStack.class).invoke(null, stack);
            var first = (ItemStack) items.getClass().getMethod("getStackInSlot", int.class).invoke(items, 0);
            return first.is(net.minecraft.world.item.Items.APPLE) && first.getCount() == 2;
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("could not inspect the actual Cookery bag", failure);
        }
    }

    private static int count(Container inventory, Predicate<ItemStack> matches) {
        int total = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) if (matches.test(inventory.getItem(i))) total++;
        return total;
    }
}

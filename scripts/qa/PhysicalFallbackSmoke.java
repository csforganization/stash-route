package dev.stashroute.qa;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.lwjgl.glfw.GLFW;

/** Representative no-QS survival regression over the existing two-client TCP connection. */
final class PhysicalFallbackSmoke {
    private static final int BOX = 2, PICK = 10, STATION = 11, PERSONAL = 27;
    private static final BlockPos SENTINEL = new BlockPos(1, -59, 0);
    private static final AABB BOUNDS = new AABB(-8, -61, -8, 9, -52, 9);
    private static final int WAIT_TICKS = 1800;

    private PhysicalFallbackSmoke() {}

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        check(!FabricLoader.getInstance().isModLoaded("stashroute"), "host must not load StashRoute");
        await(ctx, "base-closed");
        // Feet at -59, solid support at -60 and generous two-high air beside the player.
        server.runCommand("fill -8 -60 -8 8 -60 8 minecraft:stone");
        server.runCommand("fill -8 -59 -1 8 -53 8 minecraft:air");
        server.runCommand("fill -8 -59 -8 8 -53 -3 minecraft:air");
        server.runCommand("fill -8 -58 -2 8 -53 -2 minecraft:air");
        server.runCommand("fill -8 -59 -2 -1 -59 -2 minecraft:air");
        server.runCommand("fill 2 -59 -2 8 -59 -2 minecraft:air");
        server.runCommand("tp @a[name=!" + guest + "] -6.5 -59 0.5");
        server.runCommand("gamemode survival " + guest);
        fixture(server, guest, null, List.of(new ItemStack(Items.IRON_INGOT, 42)), true);
        // Reproduce a real roll just beyond the old search box. Move only the first survival
        // drop, keeping its server-generated contents, pickup delay and entity identity.
        var rolled = new java.util.concurrent.atomic.AtomicBoolean();
        var rolledHigh = new java.util.concurrent.atomic.AtomicBoolean();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item && item.getItem().is(Items.SHULKER_BOX)
                    && rolled.compareAndSet(false, true)) {
                item.setPos(1.81, -59.0, -0.9375);
                item.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            } else if (entity instanceof ItemEntity item && item.getItem().is(Items.SHULKER_BOX)
                    && rolledHigh.compareAndSet(false, true)) {
                // The second box can roll over the edge onto the next chest in the row.
                item.setPos(.875, -58.125, -1.18);
                item.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            }
        });
        var packed = PreparationSmoke.packed(Items.SHULKER_BOX, new ItemStack(Items.IRON_INGOT, 30));
        phase(ctx, server, guest, "PACK", null, () -> {
            assertItems(server, guest, List.of(new ItemStack(Items.IRON_INGOT, 12)), List.of(personal(), pick(), packed));
            checkBoxSlot(server, guest, packed);
            check(rolled.get() && server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest)
                    .position().distanceToSqr(0.5, -59, 0.5) > .01), "rolled box should require an actual step");
        });
        // Make the top of a chest the only remaining position. Neighbouring stone
        // walls block all foot-level sites and the other seven raised sites.
        server.runCommand("tp " + guest + " 0.5 -59 0.5 180 0");
        server.runCommand("fill -1 -59 -1 1 -57 1 minecraft:stone outline");
        server.runCommand("fill 0 -59 0 0 -57 0 minecraft:air");
        server.runCommand("fill 0 -59 -1 0 -57 -1 minecraft:air");
        server.runCommand("setblock 0 -59 -1 minecraft:chest[facing=east,type=single]");
        server.runCommand("item replace block 0 -59 -1 container.0 with minecraft:emerald 5");
        // Deny one genuine placement and re-send the untouched inventory. A rejected
        // prediction must return the full box to its original slot without mining anything.
        var chestAttempts = new java.util.concurrent.atomic.AtomicInteger();
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer p && p.getItemInHand(hand).is(Items.SHULKER_BOX)
                    && chestAttempts.get() < 2) {
                check(p.isShiftKeyDown() && hit.getBlockPos().equals(new BlockPos(0, -59, -1))
                        && hit.getDirection() == net.minecraft.core.Direction.UP, "expected sneaking onto the only chest top");
                if (chestAttempts.incrementAndGet() == 1) {
                    p.inventoryMenu.sendAllDataToRemote();
                    return net.minecraft.world.InteractionResult.FAIL;
                }
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        phase(ctx, server, guest, "REFUSED", null, () -> {
            check(chestAttempts.get() == 1, "a refused placement must not retry automatically");
            assertItems(server, guest, List.of(new ItemStack(Items.IRON_INGOT, 12)), List.of(personal(), pick(), packed));
            checkBoxSlot(server, guest, packed);
        });
        // The explicit retry must place and recover the box on that very same chest.
        phase(ctx, server, guest, "UNPACK", null, () -> {
            check(chestAttempts.get() == 2, "missing successful sneaking retry");
            check(rolledHigh.get(), "missing drop on the rear chest");
            assertItems(server, guest, List.of(new ItemStack(Items.IRON_INGOT, 42)),
                    List.of(personal(), pick(), new ItemStack(Items.SHULKER_BOX)));
            checkBoxSlot(server, guest, new ItemStack(Items.SHULKER_BOX));
        });
        server.runOnServer(s -> {
            var chest = (Container) s.overworld().getBlockEntity(new BlockPos(0, -59, -1));
            check(chest != null && PreparationSmoke.matchesStacks(items(chest), List.of(new ItemStack(Items.EMERALD, 5))),
                    "raised placement disturbed the original chest");
            chest.clearContent();
        });
        server.runCommand("fill -1 -59 -1 1 -57 1 minecraft:air");

        fixture(server, guest, Items.STONECUTTER,
                List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICKS, 2)), false);
        phase(ctx, server, guest, "STONECUTTER", Items.STONECUTTER, () ->
                assertItems(server, guest, List.of(PreparationSmoke.packed(Items.SHULKER_BOX,
                        new ItemStack(Items.STONE_BRICK_STAIRS, 2))), List.of(personal(), pick(), new ItemStack(Items.STONECUTTER))));

        // Keep a stonecutter, but remove the pickaxe. A usable table in stock must win.
        fixture(server, guest, Items.STONECUTTER, List.of(new ItemStack(Items.SHULKER_BOX),
                new ItemStack(Items.STONE_BRICKS, 6), new ItemStack(Items.CRAFTING_TABLE)), false);
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            p.getInventory().setItem(PICK, ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
        });
        phase(ctx, server, guest, "NO_PICK", Items.CRAFTING_TABLE, () -> {
            assertItems(server, guest, List.of(PreparationSmoke.packed(Items.SHULKER_BOX,
                    new ItemStack(Items.STONE_BRICK_STAIRS, 4))), List.of(personal(), new ItemStack(Items.STONECUTTER),
                    new ItemStack(Items.CRAFTING_TABLE)));
        });

        // Only interactive supports are available. Observe the guest's actual input bit on
        // the host, leaving menu dispatch, inventory and all block changes to the game.
        server.runCommand("fill -4 -60 -4 4 -60 4 minecraft:barrel");
        var sneaking = new java.util.concurrent.atomic.AtomicInteger();
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (player instanceof ServerPlayer p && p.getGameProfile().name().equals(guest)) {
                var held = p.getItemInHand(hand);
                if (held.is(Items.CRAFTING_TABLE) || held.is(Items.SHULKER_BOX)) {
                    check(p.isShiftKeyDown() && level.getBlockState(hit.getBlockPos()).is(Blocks.BARREL),
                            "fallback must sneak on the interactive support");
                    sneaking.getAndUpdate(v -> v | (held.is(Items.CRAFTING_TABLE) ? 1 : 2));
                } else if (held.isEmpty()) check(!p.isShiftKeyDown(), "sneak leaked into opening");
            }
            return net.minecraft.world.InteractionResult.PASS;
        });
        fixture(server, guest, Items.CRAFTING_TABLE,
                List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 2)), false);
        phase(ctx, server, guest, "TABLE", Items.CRAFTING_TABLE, () ->
                assertItems(server, guest, List.of(PreparationSmoke.packed(Items.SHULKER_BOX,
                        new ItemStack(Items.OAK_FENCE, 3)), new ItemStack(Items.OAK_PLANKS, 2), new ItemStack(Items.STICK, 2)),
                        List.of(personal(), pick(), new ItemStack(Items.CRAFTING_TABLE, 3))));

        check(sneaking.get() == 3, "missing sneak placement for table or shulker");
        System.out.println("STASHROUTE_QA_PHYSICAL_SNEAK_SERVER_PASS table=true box=true released=true");
        fixture(server, guest, null, List.of(new ItemStack(Items.IRON_INGOT, 42)), true);
        var blockedBox = PreparationSmoke.packed(Items.SHULKER_BOX, new ItemStack(Items.IRON_INGOT));
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            p.getInventory().setItem(BOX, blockedBox.copy());
            p.inventoryMenu.broadcastChanges();
        });
        signal("blocked-cache-ready");
        await(ctx, "blocked-cached");
        // Occupy every nearby placement position, including the ceiling. Keep the two original
        // chest blocks and the player's two-high cell. This tests refusal with existing blocks.
        server.runCommand("fill -8 -59 -8 8 -53 8 minecraft:stone replace minecraft:air");
        server.runCommand("fill 0 -59 0 0 -58 0 minecraft:air");
        server.runCommand("setblock -1 -59 0 minecraft:crafting_table");
        server.runCommand("setblock 0 -59 1 minecraft:stonecutter");
        server.runCommand("setblock 1 -59 0 minecraft:shulker_box");
        server.runCommand("item replace block 1 -59 0 container.0 with minecraft:emerald 5");
        phase(ctx, server, guest, "BLOCKED", null, () -> {
            assertItems(server, guest, List.of(new ItemStack(Items.IRON_INGOT, 42)),
                    List.of(personal(), pick(), blockedBox));
            checkBoxSlot(server, guest, blockedBox);
            server.runOnServer(s -> {
                var box = (Container) s.overworld().getBlockEntity(SENTINEL);
                check(box != null && PreparationSmoke.matchesStacks(items(box), List.of(new ItemStack(Items.EMERALD, 5))),
                        "blocked placement changed the pre-existing shulker contents");
            });
        });
        System.out.println("STASHROUTE_QA_PREPARATION_ABSENT_SERVER_PASS physical=true survival=true hostHasStashRoute=false");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        VanillaSmoke.closeToWorld(ctx);
        signal("base-closed");
        await(ctx, "PACK-ready");
        prepareClient(ctx, List.of(new ItemStack(Items.IRON_INGOT, 42)), null, true);
        selectBox(ctx, true);
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        ctx.runOnClient(mc -> mc.gui.screen().children().stream()
                .filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                .map(net.minecraft.client.gui.components.EditBox.class::cast).findFirst().orElseThrow().setValue("30"));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_pack");
        awaitMessage(ctx, 0, "Packed 30/30 items · Completed");
        finishClient(ctx, "PACK");

        await(ctx, "REFUSED-ready");
        ctx.waitFor(mc -> mc.player.blockPosition().equals(VanillaSmoke.SPAWN)
                && mc.level.getBlockState(new BlockPos(0, -59, -1)).is(Blocks.CHEST)
                && mc.level.getBlockState(SENTINEL).is(Blocks.STONE), 100);
        selectBox(ctx, false);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitMessage(ctx, 0, "Unpacked 0/30 items · The server refused placement");
        finishClient(ctx, "REFUSED");

        await(ctx, "UNPACK-ready");
        selectBox(ctx, false);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitMessage(ctx, 1, "Unpacked 30/30 items · Completed");
        finishClient(ctx, "UNPACK");

        await(ctx, "STONECUTTER-ready");
        prepareClient(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICKS, 2)), Items.STONECUTTER, false);
        var stairs = Map.of(Items.STONE_BRICK_STAIRS, 2L);
        PreparationSmoke.assertResult(PreparationSmoke.runPhysical(ctx, "physical stonecutter",
                new Block[] {Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_STAIRS}, stairs, false),
                "COMPLETE", "COMPLETED", stairs, Map.of(), Map.of());
        finishClient(ctx, "STONECUTTER");

        await(ctx, "NO_PICK-ready");
        prepareClient(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICKS, 6),
                new ItemStack(Items.CRAFTING_TABLE)), Items.STONECUTTER, false, false);
        var four = Map.of(Items.STONE_BRICK_STAIRS, 4L);
        PreparationSmoke.assertResult(PreparationSmoke.runPhysical(ctx, "physical table alternative",
                new Block[] {Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_STAIRS,
                        Blocks.STONE_BRICK_STAIRS}, four, true), "COMPLETE", "COMPLETED", four, Map.of(), Map.of(Items.CRAFTING_TABLE, 1L));
        finishClient(ctx, "NO_PICK");

        await(ctx, "TABLE-ready");
        prepareClient(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 2)), Items.CRAFTING_TABLE, false);
        var fences = Map.of(Items.OAK_FENCE, 3L);
        var result = PreparationSmoke.runPhysical(ctx, "physical workbench",
                new Block[] {Blocks.OAK_FENCE, Blocks.OAK_FENCE, Blocks.OAK_FENCE}, fences, true);
        PreparationSmoke.assertResult(result, "COMPLETE", "COMPLETED", fences, Map.of(), Map.of());
        check(PreparationSmoke.counts(result, "surplusStored").equals(Map.of(Items.OAK_PLANKS, 2L, Items.STICK, 2L))
                && PreparationSmoke.counts(result, "surplusCarried").isEmpty(), "workbench surplus must return loose");
        finishClient(ctx, "TABLE");

        await(ctx, "blocked-cache-ready");
        prepareClient(ctx, List.of(new ItemStack(Items.IRON_INGOT, 42)), null, true);
        signal("blocked-cached");
        await(ctx, "BLOCKED-ready");
        // Wait for the surrounding blocks to reach this client before starting the task.
        ctx.waitFor(mc -> mc.level.getBlockState(SENTINEL).is(Blocks.SHULKER_BOX)
                && mc.level.getBlockState(new BlockPos(-1, -59, 0)).is(Blocks.CRAFTING_TABLE)
                && mc.level.getBlockState(new BlockPos(0, -59, 1)).is(Blocks.STONECUTTER)
                && mc.level.getBlockState(new BlockPos(0, -57, 0)).is(Blocks.STONE), 160);
        ctx.waitFor(mc -> PreparationSmoke.matchesStacks(List.of(mc.player.getInventory().getItem(BOX)),
                List.of(PreparationSmoke.packed(Items.SHULKER_BOX, new ItemStack(Items.IRON_INGOT)))), 160);
        selectBox(ctx, false);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start_unpack");
        awaitMessage(ctx, 2, "Unpacked 0/1 items · Stand on level ground");
        finishClient(ctx, "BLOCKED");
        System.out.println("STASHROUTE_QA_PREPARATION_ABSENT_CLIENT_PASS physical=true pack=30 unpack=30 stonecutter=2 fences=3 blocked=unchanged refused=restored rolled=true chestTop=true noPickTable=true");
    }

    private static void fixture(TestServerContext server, String guest, Item station, List<ItemStack> stock, boolean box) {
        server.runCommand("tp " + guest + " 0.5 -59 0.5 180 0");
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            check(p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty(), "fixture would erase an open menu");
            p.getInventory().clearContent();
            p.getInventory().setItem(PERSONAL, personal());
            p.getInventory().setItem(PICK, pick());
            if (station != null) p.getInventory().setItem(STATION, new ItemStack(station, station == Items.CRAFTING_TABLE ? 3 : 1));
            if (box) p.getInventory().setItem(BOX, new ItemStack(Items.SHULKER_BOX));
            p.getInventory().setChanged();
            p.inventoryMenu.broadcastChanges();
            var left = (Container) s.overworld().getBlockEntity(VanillaSmoke.LEFT);
            var right = (Container) s.overworld().getBlockEntity(VanillaSmoke.RIGHT);
            left.clearContent();
            right.clearContent();
            for (int i = 0; i < stock.size(); i++) right.setItem(i, stock.get(i).copy());
            left.setChanged();
            right.setChanged();
        });
    }

    private static void phase(ClientGameTestContext ctx, TestServerContext server, String guest, String name,
                              Item station, Runnable verify) throws IOException {
        var before = server.computeOnServer(s -> snapshot(s.overworld()));
        int[] mined = server.computeOnServer(s -> mined(s.getPlayerList().getPlayerByName(guest)));
        // The host samples authoritative menus and newly placed blocks while the guest works.
        boolean[] seen = new boolean[4]; // box block, box menu, station block, station menu
        signal(name + "-ready");
        waitFor(ctx, () -> {
            server.runOnServer(s -> {
                var p = s.getPlayerList().getPlayerByName(guest);
                check(p.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL, name + " left survival mode");
                seen[1] |= p.containerMenu instanceof ShulkerBoxMenu;
                seen[3] |= station == Items.STONECUTTER ? p.containerMenu instanceof StonecutterMenu
                        : station == Items.CRAFTING_TABLE && p.containerMenu instanceof CraftingMenu;
                before.forEach((pos, state) -> {
                    if (!state.isAir()) return;
                    var now = s.overworld().getBlockState(pos);
                    seen[0] |= now.is(Blocks.SHULKER_BOX);
                    seen[2] |= station != null && now.is(Block.byItem(station));
                });
            });
            return signalled(name + "-done");
        }, "host waiting for " + name);
        verify.run();
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            check(before.equals(snapshot(s.overworld())), name + " did not restore every original block position");
            check(s.overworld().getEntitiesOfClass(ItemEntity.class, BOUNDS).isEmpty(), name + " left dropped items");
            var after = mined(p);
            if (name.equals("BLOCKED") || name.equals("REFUSED")) {
                check(java.util.Arrays.equals(mined, after) && !seen[0] && !seen[1]
                        && p.getInventory().getItem(PICK).getDamageValue() == 0, "blocked placement mined or opened an existing box");
            } else {
                check(seen[0] && seen[1] && after[0] > mined[0], name + " needs an actual placed, opened and mined box");
                if (station != null) {
                    int index = station == Items.STONECUTTER ? 1 : 2;
                    check(seen[2] && seen[3] && after[index] > mined[index], name + " needs physical station use and recovery");
                    if (name.equals("NO_PICK")) {
                        check(after[1] == mined[1] && p.getInventory().getItem(STATION).is(Items.STONECUTTER),
                                "no-pickaxe case touched the cutter");
                    } else check(p.getInventory().getItem(STATION).is(station), name + " did not restore the station slot");
                    if (station == Items.STONECUTTER) check(p.getInventory().getItem(PICK).getDamageValue() > 0,
                            "stonecutter must be recovered using the unlocked main-inventory iron pickaxe");
                }
            }
        });
        System.out.println("STASHROUTE_QA_PHYSICAL_" + name + "_SERVER_PASS blocks=restored drops=0 inventory=exact cursor=empty");
        signal(name + "-verified");
    }

    private static Map<BlockPos, BlockState> snapshot(net.minecraft.server.level.ServerLevel level) {
        var result = new LinkedHashMap<BlockPos, BlockState>();
        for (var pos : BlockPos.betweenClosed(-8, -60, -8, 8, -53, 8)) result.put(pos.immutable(), level.getBlockState(pos));
        return result;
    }

    private static int[] mined(ServerPlayer p) {
        return new int[] {p.getStats().getValue(Stats.BLOCK_MINED, Blocks.SHULKER_BOX),
                p.getStats().getValue(Stats.BLOCK_MINED, Blocks.STONECUTTER),
                p.getStats().getValue(Stats.BLOCK_MINED, Blocks.CRAFTING_TABLE),
                p.getStats().getValue(Stats.BLOCK_MINED, Blocks.STONE)};
    }

    private static void assertItems(TestServerContext server, String guest, List<ItemStack> stock, List<ItemStack> inventory) {
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            check(PreparationSmoke.matchesStacks(PreparationSmoke.stock(s), stock), "wrong warehouse stock or box contents");
            var actual = items(p.getInventory());
            // Survival mining may wear the pickaxe. All other components and counts remain exact.
            for (var stack : actual) if (stack.is(Items.IRON_PICKAXE)) stack.set(DataComponents.DAMAGE, 0);
            check(PreparationSmoke.matchesStacks(actual, inventory), "wrong player inventory " + actual);
            check(ItemStack.matches(p.getInventory().getItem(PERSONAL), personal()) && p.getInventory().getItem(PICK).is(Items.IRON_PICKAXE)
                    == inventory.stream().anyMatch(i -> i.is(Items.IRON_PICKAXE)), "personal stack or main-inventory tool moved");
            check(!p.isShiftKeyDown() && p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty()
                    && p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty(), "hands, menu or cursor not restored");
        });
    }

    private static void checkBoxSlot(TestServerContext server, String guest, ItemStack expected) {
        server.runOnServer(s -> check(PreparationSmoke.matchesStacks(
                List.of(s.getPlayerList().getPlayerByName(guest).getInventory().getItem(BOX)), List.of(expected)), "box slot not restored"));
    }

    private static void prepareClient(ClientGameTestContext ctx, List<ItemStack> stock, Item station, boolean box) {
        prepareClient(ctx, stock, station, box, true);
    }

    private static void prepareClient(ClientGameTestContext ctx, List<ItemStack> stock, Item station, boolean box, boolean hasPick) {
        ctx.getInput().pressKey(opts -> opts.keyHotbarSlots[0]);
        ctx.waitFor(mc -> idle(mc) && mc.player.onGround() && mc.player.blockPosition().equals(VanillaSmoke.SPAWN)
                && mc.player.getInventory().getItem(PICK).is(Items.IRON_PICKAXE) == hasPick
                && (!hasPick || mc.player.getInventory().getItem(PICK).getDamageValue() == 0)
                && mc.player.getInventory().getItem(STATION).isEmpty() == (station == null)
                && (station == null || mc.player.getInventory().getItem(STATION).is(station))
                && mc.player.getInventory().getItem(BOX).is(Items.SHULKER_BOX) == box
                && mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty(), 160);
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen screen
                && PreparationSmoke.matchesStacks(screen.getMenu().slots.stream().limit(54)
                        .map(slot -> slot.getItem()).filter(item -> !item.isEmpty()).toList(), stock), 160);
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void selectBox(ClientGameTestContext ctx, boolean into) {
        VanillaSmoke.openWarehouse(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.mode_menu");
        VanillaSmoke.clickButton(ctx, into ? "stashroute.panel.mode_pack" : "stashroute.panel.mode_unpack");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).inventory(BOX));
    }

    private static void awaitMessage(ClientGameTestContext ctx, int previous, String message) {
        String prefix = message.substring(0, message.indexOf(' '));
        waitFor(ctx, () -> {
            if (!ctx.computeOnClient(PhysicalFallbackSmoke::idle)) return false;
            try (var lines = Files.lines(Path.of("logs/latest.log"))) {
                var terminal = lines.filter(line -> line.contains("(StashRoute/tasks) " + prefix + " ")
                        && line.contains(" items · ")).skip(previous).findFirst();
                if (terminal.isEmpty()) return false;
                check(terminal.get().contains(message), "unexpected transfer result " + terminal.get());
                return true;
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }, "physical task did not report " + message);
    }

    private static void finishClient(ClientGameTestContext ctx, String phase) throws IOException {
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty(), WAIT_TICKS);
        signal(phase + "-done");
        await(ctx, phase + "-verified");
        System.out.println("STASHROUTE_QA_PHYSICAL_" + phase + "_CLIENT_PASS");
    }

    private static boolean idle(net.minecraft.client.Minecraft mc) {
        return mc.player != null && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty();
    }

    private static List<ItemStack> items(Container container) {
        var result = new ArrayList<ItemStack>();
        for (int i = 0; i < container.getContainerSize(); i++) if (!container.getItem(i).isEmpty()) result.add(container.getItem(i).copy());
        return result;
    }

    private static ItemStack pick() { return new ItemStack(Items.IRON_PICKAXE); }
    private static ItemStack personal() { return new ItemStack(Items.DIAMOND, 7); }
    private static void signal(String phase) throws IOException { LoopbackSmoke.signal("physical-" + phase); }
    private static boolean signalled(String phase) { return LoopbackSmoke.signalled("physical-" + phase); }
    private static void await(ClientGameTestContext ctx, String phase) { waitFor(ctx, () -> signalled(phase), "missing physical handshake " + phase); }
    private static void waitFor(ClientGameTestContext ctx, BooleanSupplier predicate, String failure) {
        long deadline = System.nanoTime() + Duration.ofSeconds(120).toNanos();
        while (!predicate.getAsBoolean()) {
            check(System.nanoTime() < deadline, failure);
            ctx.waitTick();
            try { Thread.sleep(10); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(failure, interrupted); }
        }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

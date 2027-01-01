package dev.stashroute.qa;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/** A TCP guest must craft four locked targets without a server recipe-sync mod. */
final class UnlockedCraftingSmoke {
    private static final BlockPos LEFT = VanillaSmoke.LEFT;
    private static final BlockPos RIGHT = VanillaSmoke.RIGHT;
    private static final Item GREEN_WOOL = itemType("minecraft:green_wool");
    private static final Item LIGHT_BLUE_DYE = itemType("minecraft:light_blue_dye");
    private UnlockedCraftingSmoke() {}

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        assertMods(false, false);
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("base-closed"), "guest did not close the base menu");
        server.runCommand("gamerule minecraft:limited_crafting false");
        boolean physical = LoopbackSmoke.signalled("guest-only-quick");
        if (physical) {
            server.runCommand("tp @a[name=!" + guest + "] -6.5 -59 0.5");
            server.runCommand("fill -6 -60 -6 6 -60 6 minecraft:stone");
        }
        server.runOnServer(s -> {
            ServerPlayer player = s.getPlayerList().getPlayerByName(guest);
            player.getInventory().clearContent();
            player.getInventory().setItem(27, new ItemStack(Items.DIAMOND, 7));
            player.getInventory().setItem(8, new ItemStack(Items.CRAFTING_TABLE));
            player.inventoryMenu.broadcastChanges();
            Container left = container(s, LEFT);
            Container right = container(s, RIGHT);
            left.clearContent();
            right.clearContent();
            put(right, 0, Items.SHULKER_BOX, 1);
            put(right, 1, Items.DARK_OAK_LOG, 2);
            put(right, 2, Items.DARK_OAK_PLANKS, 1);
            put(right, 3, Items.STICK, 1);
            put(right, 4, Items.BIRCH_PLANKS, 2);
            put(right, 5, GREEN_WOOL, 3);
            put(right, 6, Items.GOLD_INGOT, 1);
            put(right, 7, LIGHT_BLUE_DYE, 1);
            put(right, 8, Items.OAK_LOG, 1);
            put(right, 9, Items.LEATHER, 1);
            put(right, 10, Items.SUGAR_CANE, 3);
            left.setChanged();
            right.setChanged();
        });
        LoopbackSmoke.signal("unlocked-crafting-ready");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("unlocked-crafting-done"),
                "guest did not finish unlocked crafting", physical ? 180 : 55);
        server.waitFor(s -> {
            var stock = PreparationSmoke.stock(s);
            var expected = List.of(new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_SLAB),
                    PreparationSmoke.packed(Items.SHULKER_BOX,
                            item("ballsports:billiards_cue"), item("ballsports:billiards_table"),
                            new ItemStack(Items.BOOK), new ItemStack(Items.OAK_SLAB, 5)));
            return PreparationSmoke.matchesStacks(stock, expected)
                    && playerMatches(s.getPlayerList().getPlayerByName(guest), List.of(new ItemStack(Items.DIAMOND, 7),
                    new ItemStack(Items.CRAFTING_TABLE)));
        }, 160);
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            var stats = p.getStats();
            var mined = net.minecraft.stats.Stats.BLOCK_MINED;
            var tables = stats.getValue(mined, net.minecraft.world.level.block.Blocks.CRAFTING_TABLE);
            var boxes = stats.getValue(mined, net.minecraft.world.level.block.Blocks.SHULKER_BOX);
            check(physical ? tables > 0 && boxes > 0 : tables == 0 && boxes == 0, "unexpected menu backend");
            check(p.getInventory().getItem(8).is(Items.CRAFTING_TABLE), "table slot moved");
            System.out.println("STASHROUTE_QA_UNLOCKED_BACKEND_PASS physical=" + physical + " tables=" + tables + " boxes=" + boxes);
        });
        System.out.println("STASHROUTE_QA_UNLOCKED_CRAFTING_SERVER_PASS cue=1 table=1 book=1 oakSlabs=5 surplusOakPlanks=1 surplusOakSlab=1 limitedCrafting=false");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        assertMods(true, LoopbackSmoke.signalled("guest-jei"));
        VanillaSmoke.closeToWorld(ctx);
        LoopbackSmoke.signal("base-closed");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("unlocked-crafting-ready"),
                "host did not prepare unlocked crafting stock");
        PreparationSmoke.refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX),
                new ItemStack(Items.DARK_OAK_LOG, 2), new ItemStack(Items.DARK_OAK_PLANKS),
                new ItemStack(Items.STICK), new ItemStack(Items.BIRCH_PLANKS, 2),
                new ItemStack(GREEN_WOOL, 3), new ItemStack(Items.GOLD_INGOT),
                new ItemStack(LIGHT_BLUE_DYE), new ItemStack(Items.OAK_LOG),
                new ItemStack(Items.LEATHER), new ItemStack(Items.SUGAR_CANE, 3)), true);

        var cue = item("ballsports:billiards_cue");
        var table = item("ballsports:billiards_table");
        var targets = new LinkedHashMap<Item, Long>();
        targets.put(cue.getItem(), 1L);
        targets.put(table.getItem(), 1L);
        targets.put(Items.BOOK, 1L);
        targets.put(Items.OAK_SLAB, 5L);

        ctx.getInput().pressKey(opts -> opts.keyHotbarSlots[0]);
        ctx.waitFor(mc -> mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty(), 80);
        PreparationSmoke.openPreparation(ctx);
        add(ctx, cue.getItem(), "ballsports:billiards_cue", 1);
        add(ctx, table.getItem(), "ballsports:billiards_table", 1);
        add(ctx, Items.BOOK, "minecraft:book", 1);
        add(ctx, Items.OAK_SLAB, "minecraft:oak_slab", 5);
        checkInitialRecipeState(ctx);
        Object result = PreparationSmoke.runUnlockedCraftingDraft(ctx, targets);
        PreparationSmoke.assertResult(result, "COMPLETE", "COMPLETED", targets, Map.of(), Map.of());
        check(PreparationSmoke.counts(result, "surplusStored").equals(Map.of(Items.OAK_PLANKS, 1L, Items.OAK_SLAB, 1L)),
                "unexpected recursive crafting surplus: " + result);
        check(PreparationSmoke.counts(result, "surplusCarried").isEmpty(),
                "crafted surplus remained in the player inventory: " + result);
        LoopbackSmoke.signal("unlocked-crafting-done");
        System.out.println("STASHROUTE_QA_UNLOCKED_CRAFTING_CLIENT_PASS cue=1 table=1 book=1 oakSlabs=5 surplusOakPlanks=1 surplusOakSlab=1");
    }

    private static void add(ClientGameTestContext ctx, Item item, String query, int count) {
        PreparationSmoke.typeInto(ctx, "stashroute.prepare.search", query);
        VanillaSmoke.clickButtonMatching(ctx,
                button -> button.getClass().getSimpleName().equals("ItemButton")
                        && button.getMessage().getString().equals(item.getDefaultInstance().getHoverName().getString()),
                query);
        PreparationSmoke.editAmount(ctx, 1, count);
    }

    private static void checkInitialRecipeState(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> mc.player != null && mc.player.containerMenu == mc.player.inventoryMenu, 120);
        ctx.runOnClient(mc -> {
            check(!mc.player.getDoLimitedCrafting(), "limited_crafting must be false at the start");
            var ids = List.of("ballsports:billiards_cue", "ballsports:billiards_table", "minecraft:book",
                    "minecraft:oak_slab");
            var context = SlotDisplayContext.fromLevel(mc.level);
            var unlocked = mc.player.getRecipeBook().getCollections().stream().flatMap(c -> c.getRecipes().stream())
                    .flatMap(r -> r.resultItems(context).stream())
                    .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).toList();
            for (String id : ids) check(!unlocked.contains(id), "recipe was already unlocked at start: " + id);
        });
    }

    private static void assertMods(boolean guest, boolean jei) {
        var loader = FabricLoader.getInstance();
        check(loader.isModLoaded("quickshulker") == (guest || !LoopbackSmoke.signalled("guest-only-quick")),
                "Quick Shulker installation does not match the requested process");
        check(loader.isModLoaded("ballsports-liequan"), "Rhythm of the Racket must be installed in this process");
        check(loader.isModLoaded("stashroute") == guest, "StashRoute installation does not match the process role");
        check(loader.isModLoaded("jei") == jei, "JEI installation does not match the requested guest option");
    }

    private static ItemStack item(String id) {
        return itemType(id).getDefaultInstance();
    }

    private static Item itemType(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
    }

    private static Container container(MinecraftServer server, BlockPos pos) {
        return (Container) server.overworld().getBlockEntity(pos);
    }

    private static void put(Container container, int slot, Item item, int amount) {
        container.setItem(slot, new ItemStack(item, amount));
    }

    private static boolean playerMatches(ServerPlayer player, List<ItemStack> expected) {
        var actual = new ArrayList<ItemStack>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (!player.getInventory().getItem(i).isEmpty()) actual.add(player.getInventory().getItem(i));
        }
        return PreparationSmoke.matchesStacks(actual, expected) && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

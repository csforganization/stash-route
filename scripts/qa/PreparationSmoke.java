package dev.stashroute.qa;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

/** Native schematic import and normal survival menus in two isolated TCP clients. */
final class PreparationSmoke {
    private static final String PREP = "dev.stashroute.panel.PreparationScreen";
    private static final String REPORT = "dev.stashroute.panel.PreparationReportScreen";
    private static final String AMOUNT = "dev.stashroute.panel.AmountScreen";
    private static final String SEARCH = "stashroute.prepare.search", AMOUNT_FIELD = "stashroute.panel.amount";
    private static final String SINGLE = "stashroute.prepare.single", CRAFT = "stashroute.prepare.craft";
    private static final BlockPos HUD_START = new BlockPos(0, -59, 12);
    private static final int PERSONAL_SLOT = 27, TABLE_SLOT = 8;
    private static final int BULK_PLANKS = 300;
    private static final String BULK_CRAFT = "craft throughput";
    private static final Map<Item, Long> DIRECT = Map.of(Items.BRICKS, 2L, Items.QUARTZ_BLOCK, 2L);
    private static final Map<Item, Long> FENCES = Map.of(Items.OAK_FENCE, 6L);
    private static final Block[] DIRECT_BLOCKS = {Blocks.BRICKS, Blocks.BRICKS, Blocks.QUARTZ_BLOCK, Blocks.QUARTZ_BLOCK};
    private static final Set<Item> OAK_INPUTS = Set.of(Items.OAK_LOG, Items.OAK_WOOD,
            Items.STRIPPED_OAK_LOG, Items.STRIPPED_OAK_WOOD);

    private PreparationSmoke() {}

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        assertMods(true, false);
        await(ctx, "base-closed");

        fixture(server, guest, false, directStock(1));
        signal("mixed-ready");
        await(ctx, "mixed-done");
        assertServer(server, guest, "mixed", List.of(unrelatedBox(), packed(Items.SHULKER_BOX, bricks(), quartz())),
                List.of(personal()));

        fixture(server, guest, false, directStock(2));
        signal("single-ready");
        await(ctx, "single-done");
        server.runOnServer(s -> {
            var stock = stock(s);
            check(stock.size() == 3 && stock.stream().anyMatch(item -> ItemStack.matches(item, unrelatedBox()))
                    && stock.stream().filter(item -> emptyShell(item) && matchesStacks(contents(item), List.of(bricks()))).count() == 1
                    && stock.stream().filter(item -> emptyShell(item) && matchesStacks(contents(item), List.of(quartz()))).count() == 1,
                    "single-item mode must return two separate boxes, not a mixed box: " + stock);
            assertPlayer(s, guest, "single-item", List.of(personal()));
        });

        fixture(server, guest, false, directStock(1));
        signal("cutoff-ready");
        await(ctx, "cutoff-done");
        server.runOnServer(s -> {
            var stock = stock(s);
            check(matchesStacks(stock, List.of(unrelatedBox(), packed(Items.SHULKER_BOX, bricks()), quartz()))
                            || matchesStacks(stock, List.of(unrelatedBox(), packed(Items.SHULKER_BOX, quartz()), bricks())),
                    "empty-box cutoff must leave the unboxed target in storage and exactly one returned box: " + stock);
            assertPlayer(s, guest, "empty-box cutoff", List.of(personal()));
        });

        fixture(server, guest, false, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.BRICKS, 64)));
        signal("compact-ready");
        await(ctx, "compact-done");
        assertServer(server, guest, "exact 30 of 64", List.of(new ItemStack(Items.BRICKS, 34),
                packed(Items.SHULKER_BOX, new ItemStack(Items.BRICKS, 30))), List.of(personal()));

        shortageHost(ctx, server, guest);

        var split = splitStock();
        fixture(server, guest, false, split);
        signal("split-ready");
        await(ctx, "split-cached");
        // Capture the world HUD during a genuine, in-range-after-approach job. Keep the chest and
        // its cache in the same loaded warehouse; change only the guest's starting position.
        server.runCommand("fill -1 -60 4 2 -60 13 minecraft:stone");
        server.runCommand("fill -1 -59 4 2 -56 13 minecraft:air");
        server.runCommand("tp " + guest + " 0.5 -59 12.5 180 0");
        signal("split-route");
        await(ctx, "split-done");
        assertServer(server, guest, "one material split across boxes", List.of(packed(Items.SHULKER_BOX,
                java.util.Collections.nCopies(27, new ItemStack(Items.CAKE)).toArray(ItemStack[]::new)),
                packed(Items.SHULKER_BOX, new ItemStack(Items.CAKE))), List.of(personal()));
        check(server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getZ()) < HUD_START.getZ() - 5,
                "split task did not approach the physical warehouse");
        server.runCommand("tp " + guest + " 0.5 -59 0.5 180 0");

        var wood = List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 2));
        fixture(server, guest, true, wood);
        for (String recipe : List.of("oak_planks", "stick", "oak_fence")) {
            server.runCommand("recipe give " + guest + " minecraft:" + recipe);
        }
        signal("craft-off-ready");
        await(ctx, "craft-cache-ready");
        int beforeOff = opens(server, guest);
        signal("craft-off-start");
        await(ctx, "craft-off-done");
        assertServer(server, guest, "craft disabled", wood, List.of(personal(), table()));
        check(opens(server, guest) == beforeOff, "craft disabled should not even withdraw the empty box or raw log");
        signal("craft-on-ready");
        await(ctx, "craft-on-done");
        assertServer(server, guest, "craft enabled (partial)",
                List.of(packed(Items.SHULKER_BOX, new ItemStack(Items.OAK_FENCE, 3)),
                        new ItemStack(Items.OAK_PLANKS, 2), new ItemStack(Items.STICK, 2)),
                List.of(personal(), table()));

        server.runCommand("recipe give " + guest + " minecraft:oak_planks");
        fixture(server, guest, true, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 8)));
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            p.getInventory().setItem(TABLE_SLOT, ItemStack.EMPTY);
            p.getInventory().setItem(10, table());
            p.inventoryMenu.broadcastChanges();
        });
        signal("craft-batch-ready");
        await(ctx, "craft-batch-done");
        assertServer(server, guest, "eight recipes by one result quick move", List.of(packed(Items.SHULKER_BOX,
                new ItemStack(Items.OAK_PLANKS, 30)), new ItemStack(Items.OAK_PLANKS, 2)), List.of(personal(), table()), 10);
        signal("craft-batch-verified");
        System.out.println("STASHROUTE_QA_CRAFT_BATCH_SERVER_PASS runs=8 produced=32 returned=30 excess=2 cursor=empty");

        var bulkWood = List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 64),
                new ItemStack(Items.OAK_LOG, 11));
        fixture(server, guest, true, bulkWood);
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            p.getInventory().setItem(TABLE_SLOT, ItemStack.EMPTY);
            p.getInventory().setItem(10, table());
            p.inventoryMenu.broadcastChanges();
        });
        signal("craft-bulk-ready");
        await(ctx, "craft-bulk-done");
        assertServer(server, guest, "75 recipes with an empty protected hotbar slot", List.of(packed(Items.SHULKER_BOX,
                new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.OAK_PLANKS, 64),
                new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.OAK_PLANKS, 44))), List.of(personal(), table()), 10);
        signal("craft-bulk-verified");
        System.out.println("STASHROUTE_QA_CRAFT_BULK_SERVER_PASS runs=75 packed=300 protectedSlot=empty cursor=empty");

        var exactStock = List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 16));
        var protectedPlanks = new ItemStack(Items.OAK_PLANKS, 5);
        fixture(server, guest, true, exactStock);
        server.runOnServer(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            p.getInventory().setItem(7, protectedPlanks.copy());
            p.inventoryMenu.broadcastChanges();
        });
        signal("craft-targeted-ready");
        await(ctx, "craft-targeted-done");
        assertServer(server, guest, "exact craft beside a protected matching stack", List.of(packed(Items.SHULKER_BOX,
                new ItemStack(Items.OAK_PLANKS, 64))), List.of(personal(), table(), protectedPlanks));
        signal("craft-targeted-verified");

        stationHost(ctx, server, guest);
        fixture(server, guest, false, directStock(1));
        signal("return-ready");
        await(ctx, "return-done");
        assertServer(server, guest, "rejected box return", List.of(unrelatedBox()),
                List.of(personal(), packed(Items.SHULKER_BOX, bricks(), quartz())));
        signal("return-verified");
        IpnTransferSmoke.host(ctx, server, guest);
        System.out.println("STASHROUTE_QA_PREPARATION_SERVER_PASS mixed=4 singleBoxes=2 cutoff=2/4 compact=30/64 split=27+1"
                + " craftOffLogs=2 craftOnFences=3/6 failedReturnInGuest=4 cursor=empty");
    }

    private static void shortageHost(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        var box = new ItemStack(Items.SHULKER_BOX);
        fixture(server, guest, true, List.of(box));
        // A server-provided recipe display intentionally names the only packing box as its ingredient.
        // No craft is expected or executable on the host; only planning and box traffic are under test.
        var ingredient = new SlotDisplay.ItemSlotDisplay(Items.SHULKER_BOX);
        var recipe = new ShapelessCraftingRecipeDisplay(List.of(ingredient),
                new SlotDisplay.ItemSlotDisplay(Items.CRYING_OBSIDIAN), new SlotDisplay.ItemSlotDisplay(Items.CRAFTING_TABLE));
        var entry = new RecipeDisplayEntry(new RecipeDisplayId(100_000), recipe, java.util.OptionalInt.empty(),
                RecipeBookCategories.CRAFTING_MISC, java.util.Optional.of(List.of(Ingredient.of(Items.SHULKER_BOX))));
        server.runOnServer(s -> s.getPlayerList().getPlayerByName(guest).connection.send(
                new ClientboundRecipeBookAddPacket(List.of(new ClientboundRecipeBookAddPacket.Entry(entry, false, false)), false)));
        signal("box-ingredient-ready");
        await(ctx, "box-ingredient-cached");
        int before = opens(server, guest);
        signal("box-ingredient-start");
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("preparation-box-ingredient-done") || opens(server, guest) >= before + 4,
                "missing ingredient did not stop the preparation job");
        check(opens(server, guest) == before, "the only packing box was repeatedly borrowed for its own recipe (opened "
                + (opens(server, guest) - before) + " times)");
        assertServer(server, guest, "box also needed as ingredient", List.of(box), List.of(personal(), table()));

        fixture(server, guest, false, List.of(box, bricks()));
        signal("stale-material-ready");
        await(ctx, "stale-material-cached");
        server.waitFor(s -> {
            var p = s.getPlayerList().getPlayerByName(guest);
            return p.containerMenu == p.inventoryMenu;
        }, 100);
        server.runOnServer(s -> chest(s, VanillaSmoke.RIGHT).setItem(1, ItemStack.EMPTY));
        int beforeStale = opens(server, guest);
        signal("stale-material-start");
        await(ctx, "stale-material-done");
        assertServer(server, guest, "stale material with borrowed empty box", List.of(box), List.of(personal()));
        check(opens(server, guest) == beforeStale + 2, "only the borrow and one return may open the chest");
        System.out.println("STASHROUTE_QA_PREPARATION_SHORTAGE_SERVER_PASS predictedOpens=0 staleOpens=2 stockUnchanged=true");
    }

    private static void shortageGuest(ClientGameTestContext ctx) throws IOException {
        var box = new ItemStack(Items.SHULKER_BOX);
        await(ctx, "box-ingredient-ready");
        refreshStock(ctx, List.of(box), true);
        signal("box-ingredient-cached");
        await(ctx, "box-ingredient-start");
        var target = Map.of(Items.CRYING_OBSIDIAN, 1L);
        var missing = run(ctx, "reserved box shortage", new Block[] {Blocks.CRYING_OBSIDIAN}, target, true, true, true);
        assertResult(missing, "STOCK", "NO_STOCK", Map.of(), target, Map.of());
        // The ordinary box and chest recipes are available even before either is unlocked.
        // The packing box remains reserved, so the report must price an entire second box.
        var raw = counts(missing, "missingRaw");
        check(raw.size() == 2 && raw.getOrDefault(Items.SHULKER_SHELL, 0L) == 2
                        && raw.entrySet().stream().anyMatch(e -> e.getValue() == 2 && OAK_INPUTS.contains(e.getKey()))
                        && ((List<?>) call(missing, "crafting")).stream().anyMatch(step ->
                                identityItem(call(step, "output")) == Items.SHULKER_BOX
                                        && call(step, "state").toString().equals("BLOCKED_MATERIAL")),
                "the already reserved packing box cannot also fund the recipe: " + missing);
        signal("box-ingredient-done");

        await(ctx, "stale-material-ready");
        refreshStock(ctx, List.of(box, bricks()), false);
        signal("stale-material-cached");
        await(ctx, "stale-material-start");
        var stale = run(ctx, "stale material", repeated(Blocks.BRICKS, 2), Map.of(Items.BRICKS, 2L), true, false, true);
        assertResult(stale, "STOCK", "NO_STOCK", Map.of(), Map.of(Items.BRICKS, 2L), Map.of());
        signal("stale-material-done");
        System.out.println("STASHROUTE_QA_PREPARATION_SHORTAGE_CLIENT_PASS reservedIngredient=1 staleMaterial=2");
    }

    private static List<ItemStack> stationStock(int scenario) {
        return switch (scenario) {
            case 0 -> List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICK_STAIRS, 2),
                    table(), new ItemStack(Items.STONECUTTER));
            case 1 -> List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICKS, 2), new ItemStack(Items.STONECUTTER));
            case 2 -> List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG), table());
            case 3 -> List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.STONE_BRICKS, 6), new ItemStack(Items.STONECUTTER));
            default -> throw new AssertionError(scenario);
        };
    }

    private static void stationHost(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        server.runCommand("recipe give " + guest + " minecraft:oak_planks");
        server.runCommand("recipe give " + guest + " minecraft:stone_brick_stairs");
        for (int i = 0; i < 4; i++) {
            fixture(server, guest, i == 3, stationStock(i));
            signal("station-ready-" + i);
            await(ctx, "station-done-" + i);
            var product = new ItemStack(i == 2 ? Items.OAK_PLANKS : Items.STONE_BRICK_STAIRS, stationAmount(i));
            var box = packed(Items.SHULKER_BOX, product);
            var stock = i == 0 ? List.of(box, table(), new ItemStack(Items.STONECUTTER))
                    : i == 3 ? List.of(box, new ItemStack(Items.STONECUTTER)) : List.of(box);
            var held = i == 0 ? List.of(personal()) : i == 1 ? List.of(personal(), new ItemStack(Items.STONECUTTER))
                    : List.of(personal(), table());
            assertServer(server, guest, "workstation scenario " + i, stock, held, i == 3 ? TABLE_SLOT : -1);
        }
        System.out.println("STASHROUTE_QA_STATIONS_SERVER_PASS direct=untouched stonecutter=used table=used held=preferred");
    }

    private static int stationAmount(int scenario) { return scenario < 2 ? 2 : 4; }

    private static void stationGuest(ClientGameTestContext ctx) throws IOException {
        for (int i = 0; i < 4; i++) {
            await(ctx, "station-ready-" + i);
            refreshStock(ctx, stationStock(i), i == 3);
            var product = i == 2 ? Blocks.OAK_PLANKS : Blocks.STONE_BRICK_STAIRS;
            int count = stationAmount(i);
            var target = Map.of(product.asItem(), (long) count);
            if (i == 1) ctx.runOnClient(mc -> TransferClickProbe.begin());
            var result = run(ctx, "workstation " + i, repeated(product, count), target, false, true, false);
            if (i == 1) {
                int wave = ctx.computeOnClient(mc -> {
                    TransferClickProbe.end();
                    check(TransferClickProbe.craftingMenus() == 1, "fast cutting should reuse one stonecutter menu");
                    return TransferClickProbe.largestResultWave();
                });
                check(wave == count, "fast cutting should dispatch both output pickups in one wave, got " + wave);
                System.out.println("STASHROUTE_QA_STONE_FAST_PASS wave=" + wave);
            }
            var carried = i == 0 || i == 3 ? Map.<Item, Long>of() : Map.of(i == 1 ? Items.STONECUTTER : Items.CRAFTING_TABLE, 1L);
            assertResult(result, "COMPLETE", "COMPLETED", target, Map.of(), carried);
            signal("station-done-" + i);
        }
        System.out.println("STASHROUTE_QA_STATIONS_CLIENT_PASS direct=untouched stonecutter=used table=used");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        assertMods(true, true);
        VanillaSmoke.closeToWorld(ctx);
        signal("base-closed");
        await(ctx, "mixed-ready");
        refreshStock(ctx, directStock(1), false);
        assertNestedSearch(ctx);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        Object mixed = run(ctx, "mixed", DIRECT_BLOCKS, DIRECT, false, false, false);
        assertResult(mixed, "COMPLETE", "COMPLETED", DIRECT, Map.of(), Map.of());
        ctx.runOnClient(mc -> { TransferClickProbe.end(); TransferClickProbe.reportBurst("prepare-stock", false);
            TransferClickProbe.reportBurst("prepare-box", true); });
        signal("mixed-done");

        await(ctx, "single-ready");
        refreshStock(ctx, directStock(2), false);
        Object single = run(ctx, "single", DIRECT_BLOCKS, DIRECT, true, false, false);
        assertResult(single, "COMPLETE", "COMPLETED", DIRECT, Map.of(), Map.of());
        signal("single-done");

        await(ctx, "cutoff-ready");
        refreshStock(ctx, directStock(1), false);
        Object cutoff = run(ctx, "cutoff", DIRECT_BLOCKS, DIRECT, true, false, false);
        Map<Item, Long> stored = counts(cutoff, "stored");
        check(stored.equals(Map.of(Items.BRICKS, 2L)) || stored.equals(Map.of(Items.QUARTZ_BLOCK, 2L)),
                "cutoff must credit only the one returned box: " + cutoff);
        Item left = stored.containsKey(Items.BRICKS) ? Items.QUARTZ_BLOCK : Items.BRICKS;
        assertResult(cutoff, "EMPTY_BOXES", "NONE", stored, Map.of(left, 2L), Map.of());
        signal("cutoff-done");

        await(ctx, "compact-ready");
        refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.BRICKS, 64)), false);
        var exact = Map.of(Items.BRICKS, 30L);
        assertResult(run(ctx, "exact 30", repeated(Blocks.BRICKS, 30), exact, false, false, false),
                "COMPLETE", "COMPLETED", exact, Map.of(), Map.of());
        signal("compact-done");

        shortageGuest(ctx);

        await(ctx, "split-ready");
        refreshStock(ctx, splitStock(), false);
        signal("split-cached");
        await(ctx, "split-route");
        ctx.waitFor(mc -> idle(mc) && mc.player.blockPosition().equals(HUD_START) && mc.player.onGround(), 160);
        var slices = Map.of(Items.CAKE, 28L);
        assertResult(run(ctx, "split", repeated(Blocks.CAKE, 28), slices, true, false, false),
                "COMPLETE", "COMPLETED", slices, Map.of(), Map.of());
        signal("split-done");

        await(ctx, "craft-off-ready");
        refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 2)), true);
        awaitRecipes(ctx);
        signal("craft-cache-ready");
        await(ctx, "craft-off-start");
        Block[] fences = {Blocks.OAK_FENCE, Blocks.OAK_FENCE, Blocks.OAK_FENCE,
                Blocks.OAK_FENCE, Blocks.OAK_FENCE, Blocks.OAK_FENCE};
        Object off = run(ctx, "craft off", fences, FENCES, false, false, false);
        assertResult(off, "STOCK", "NO_STOCK", Map.of(), FENCES, Map.of());
        check(counts(off, "missingRaw").isEmpty() && ((List<?>) call(off, "crafting")).isEmpty(),
                "the disabled run should not report a crafting plan: " + off);
        signal("craft-off-done");
        await(ctx, "craft-on-ready");
        Object on = run(ctx, "craft on", fences, FENCES, false, true, true);
        assertResult(on, "STOCK", "NO_STOCK", Map.of(Items.OAK_FENCE, 3L), Map.of(Items.OAK_FENCE, 3L),
                Map.of());
        check(counts(on, "surplusStored").equals(Map.of(Items.OAK_PLANKS, 2L, Items.STICK, 2L))
                && counts(on, "surplusCarried").isEmpty(), "recursive craft surplus must return separately: " + on);
        Map<Item, Long> missing = counts(on, "missingRaw");
        check(missing.size() == 1 && OAK_INPUTS.contains(missing.keySet().iterator().next())
                && missing.values().iterator().next() == 1,
                "report must separate one missing oak input from three unreturned fences: " + on);
        var made = new LinkedHashMap<Item, Long>();
        for (Object step : (List<?>) call(on, "crafting")) {
            if (call(step, "state").toString().equals("DONE")) {
                made.merge(identityItem(call(step, "output")), (long) call(step, "confirmed"), Long::sum);
            }
        }
        check(made.equals(Map.of(Items.OAK_PLANKS, 2L, Items.STICK, 1L, Items.OAK_FENCE, 1L)),
                "crafting report did not confirm log -> planks -> sticks -> fence: " + on);
        signal("craft-on-done");

        await(ctx, "craft-batch-ready");
        ctx.waitFor(mc -> idle(mc) && mc.player.getInventory().getItem(TABLE_SLOT).isEmpty()
                && mc.player.getInventory().getItem(10).is(Items.CRAFTING_TABLE), 160);
        refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 8)), true);
        var planks = Map.of(Items.OAK_PLANKS, 30L);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        var batch = run(ctx, "craft batch", repeated(Blocks.OAK_PLANKS, 30), planks, false, true, false);
        int resultClicks = ctx.computeOnClient(mc -> {
            TransferClickProbe.end();
            return TransferClickProbe.craftingResultQuickMoves();
        });
        assertResult(batch, "COMPLETE", "COMPLETED", planks, Map.of(), Map.of());
        check(counts(batch, "surplusStored").equals(Map.of(Items.OAK_PLANKS, 2L))
                && counts(batch, "surplusCarried").isEmpty(), "2 extra planks must be returned loose: " + batch);
        check(resultClicks == 1, "eight repeats must use a single workbench result QUICK_MOVE, got " + resultClicks);
        signal("craft-batch-done");
        await(ctx, "craft-batch-verified");
        System.out.println("STASHROUTE_QA_CRAFT_BATCH_CLIENT_PASS runs=8 resultQuickMoves=" + resultClicks);

        await(ctx, "craft-bulk-ready");
        refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 64),
                new ItemStack(Items.OAK_LOG, 11)), true);
        var bulk = Map.of(Items.OAK_PLANKS, (long) BULK_PLANKS);
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        assertResult(run(ctx, BULK_CRAFT, repeated(Blocks.OAK_PLANKS, BULK_PLANKS), bulk, false, true, false),
                "COMPLETE", "COMPLETED", bulk, Map.of(), Map.of());
        var metrics = ctx.computeOnClient(mc -> {
            TransferClickProbe.end();
            check(mc.player.getInventory().getSelectedSlot() == TABLE_SLOT && mc.player.getMainHandItem().isEmpty(),
                    "bulk fixture must leave the highest-priority hotbar slot protected and empty");
            int quickMoves = TransferClickProbe.craftingResultQuickMoves();
            int pickups = TransferClickProbe.craftingResultPickups();
            check(quickMoves > 0 && quickMoves <= 2 && pickups <= 5 && TransferClickProbe.craftingMenus() == 1,
                    "75 runs must take at most two bulk result moves on one workbench: " + quickMoves + "/" + pickups);
            check(TransferClickProbe.portableMenus() == 1, "all 300 planks must enter the box in one menu");
            return "runs=75 quickMoves=" + quickMoves + " pickups=" + pickups
                    + " workbenchClicks=" + TransferClickProbe.craftingClicks() + " workbenchSpanMs=" + TransferClickProbe.craftingSpanMs()
                    + " workbenchMenus=1 boxMenus=1";
        });
        signal("craft-bulk-done");
        await(ctx, "craft-bulk-verified");
        System.out.println("STASHROUTE_QA_CRAFT_BULK_CLIENT_PASS " + metrics);

        await(ctx, "craft-targeted-ready");
        refreshStock(ctx, List.of(new ItemStack(Items.SHULKER_BOX), new ItemStack(Items.OAK_LOG, 16)),
                List.of(personal(), table(), new ItemStack(Items.OAK_PLANKS, 5)));
        ctx.runOnClient(mc -> TransferClickProbe.begin());
        var targeted = Map.of(Items.OAK_PLANKS, 64L);
        assertResult(run(ctx, "craft targeted", repeated(Blocks.OAK_PLANKS, 64), targeted, false, true, false),
                "COMPLETE", "COMPLETED", targeted, Map.of(), Map.of());
        int wave = ctx.computeOnClient(mc -> {
            TransferClickProbe.end();
            check(mc.player.getInventory().getItem(7).getCount() == 5, "protected matching stack was modified");
            return TransferClickProbe.largestResultWave();
        });
        check(wave == 16, "protected output route should dispatch 16 exact result clicks together: " + wave);
        signal("craft-targeted-done");
        await(ctx, "craft-targeted-verified");
        System.out.println("STASHROUTE_QA_CRAFT_TARGETED_PASS wave=" + wave + " protected=5 packed=64");

        stationGuest(ctx);
        await(ctx, "return-ready");
        refreshStock(ctx, directStock(1), false);
        setStackLimitRule(ctx);
        Object rejected = run(ctx, "rejected return", DIRECT_BLOCKS, DIRECT, false, false, true);
        assertResult(rejected, "RETURN_FAILED", "NO_MATCHING_CONTAINER", Map.of(), DIRECT,
                Map.of(Items.SHULKER_BOX, 1L));
        signal("return-done");
        await(ctx, "return-verified");
        IpnTransferSmoke.guest(ctx);
        System.out.println("STASHROUTE_QA_PREPARATION_CLIENT_PASS mixed=4 single=4 cutoff=2/4 compact=30/64 split=27+1 nestedSecondItem=true"
                + " craftOff=0/6 craftOn=3/6 rawShortage=1 failedReturn=0/4 lastReport=true nativeImport=true"
                + " draftReopen=true invalidKeptDraft=true activeHud=true ipn=" + LoopbackSmoke.signalled("preparation-ipn"));
    }

    static void hostAbsent(ClientGameTestContext ctx, TestServerContext server, String guest, int moved) throws IOException {
        assertMods(false, false);
        int before = opens(server, guest);
        signal("absent-ready");
        await(ctx, "absent-done");
        check(opens(server, guest) == before, "unavailable preparation unexpectedly opened storage");
        assertServer(server, guest, "optional mods absent", List.of(new ItemStack(Items.IRON_INGOT, 42 - moved)),
                List.of(new ItemStack(Items.IRON_INGOT, moved)));
        System.out.println("STASHROUTE_QA_PREPARATION_ABSENT_SERVER_PASS unchangedStock=" + (42 - moved));
        signal("absent-verified");
        await(ctx, "bound-hud-ready");
        server.runCommand("item replace entity " + guest + " weapon.offhand with minecraft:iron_ingot 3");
        await(ctx, "bound-hud-collected");
        await(ctx, "bound-hud-manual-move");
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == 0 && player.getInventory().countItem(Items.IRON_INGOT) == 45
                    && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty();
        }, 100);
        server.runCommand("item replace block 0 -59 -2 container.5 with minecraft:iron_ingot 3");
        signal("bound-hud-stock-changed");
        await(ctx, "bound-hud-done");
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return VanillaSmoke.stock(s) == 3 && player.getInventory().countItem(Items.IRON_INGOT) == 45
                    && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty();
        }, 100);
        check(opens(server, guest) == before + 2, "HUD looked up the warehouse without a player visit");
        System.out.println("STASHROUTE_QA_BOUND_HUD_SERVER_PASS twoManualOpens=true passiveHud=true heldExtra=3 stockExtra=3 conservedMove=true");
        signal("bound-hud-verified");
    }

    static void guestAbsent(ClientGameTestContext ctx, int moved) throws IOException {
        assertMods(false, true);
        await(ctx, "absent-ready");
        VanillaSmoke.closeToWorld(ctx);
        ctx.getInput().pressKey(opts -> opts.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        double[] lockedButton = ctx.computeOnClient(mc -> {
            var button = mc.gui.screen().children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(b -> VanillaSmoke.labelIs(b, "stashroute.prepare.open")).findFirst().orElseThrow();
            check(button.visible && !button.active, "preparation entry must be visible but disabled without Quick Shulker");
            try {
                var holderField = net.minecraft.client.gui.components.AbstractWidget.class.getDeclaredField("tooltip");
                holderField.setAccessible(true);
                var tooltip = call(holderField.get(button), "get");
                check(tooltip != null && keyIs((Component) field(tooltip, "message"), "stashroute.reason.quick_shulker_required"),
                        "disabled preparation entry must explain its missing dependency");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not read the preparation button tooltip", e);
            }
            return new double[] {button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
        });
        VanillaSmoke.clickGui(ctx, lockedButton);
        check(ctx.computeOnClient(mc -> mc.gui.screen() instanceof InventoryScreen), "disabled entry opened preparation");
        VanillaSmoke.closeToWorld(ctx);
        check(Integer.toString(42 - moved).equals(VanillaSmoke.selectStockMaximum(ctx)),
                "ordinary warehouse UI no longer works without preparation mods");
        VanillaSmoke.closeToWorld(ctx);
        signal("absent-done");
        await(ctx, "absent-verified");
        assertBoundHud(ctx, moved);
        System.out.println("STASHROUTE_QA_PREPARATION_ABSENT_CLIENT_PASS entryDisabled=true missingDependencyTooltip=true normalStock=" + (42 - moved));
    }

    private static void assertBoundHud(ClientGameTestContext ctx, int moved) throws IOException {
        String warehouse = "QA depot";
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(ctx, "stashroute.region.new");
        ctx.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).toList();
            var values = List.of(warehouse, "0", "-2", "1", "-2");
            for (int i = 0; i < values.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(ctx, "stashroute.region.save");
        VanillaSmoke.closeToWorld(ctx);
        // Simulate a saved list from a previous installation with the required mod.
        ctx.runOnClient(mc -> saveHudFixture(warehouse, true));
        awaitBound(ctx, warehouse, 6, moved, 42L - moved);
        saveScreenshot(ctx, "stashroute-062-bound-materials-grid");
        signal("bound-hud-ready");
        awaitBound(ctx, warehouse, 3, moved + 3L, 42L - moved);
        signal("bound-hud-collected");
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 42 - moved);
        ctx.runOnClient(mc -> {
            var menu = ((ContainerScreen) mc.gui.screen()).getMenu();
            for (int slot = 0; slot < 54; slot++) {
                if (menu.getSlot(slot).getItem().is(Items.IRON_INGOT)) {
                    mc.gameMode.handleContainerInput(menu.containerId, slot, 0,
                            net.minecraft.world.inventory.ContainerInput.QUICK_MOVE, mc.player);
                    return;
                }
            }
            throw new AssertionError("No synchronized source for manual move");
        });
        ctx.waitFor(mc -> mc.player.getInventory().countItem(Items.IRON_INGOT) == 45, 100);
        VanillaSmoke.closeToWorld(ctx);
        awaitBound(ctx, warehouse, 3, 45, 0);
        signal("bound-hud-manual-move");
        await(ctx, "bound-hud-stock-changed");
        awaitBound(ctx, warehouse, 3, 45, 0);
        VanillaSmoke.openStorage(ctx, VanillaSmoke.RIGHT, 6, 3);
        VanillaSmoke.closeToWorld(ctx);
        awaitBound(ctx, warehouse, 0, 0, 0);
        ctx.runOnClient(mc -> saveHudFixture(warehouse, false));
        ctx.waitFor(mc -> idle(mc) && savedHud() == null, 80);
        signal("bound-hud-done");
        await(ctx, "bound-hud-verified");
        System.out.println("STASHROUTE_QA_BOUND_HUD_CLIENT_PASS noTask=true outsideBoundRegion=true missing=6->3->3->0 clearHides=true conservedMove=true");
    }

    private static void saveHudFixture(String warehouse, boolean populated) {
        var client = clientController();
        var session = field(client, "session");
        var draft = call(session, "preparationDraft");
        var region = ((List<?>) call(field(session, "bucket"), "regions")).stream()
                .filter(r -> warehouse.equals(call(r, "name"))).findFirst().orElseThrow();
        try {
            var type = Class.forName("dev.stashroute.panel.ProjectionRequest");
            var identity = Class.forName("dev.stashroute.panel.ItemIdentity").getMethod("of", ItemStack.class);
            var iron = identity.invoke(null, new ItemStack(Items.IRON_INGOT));
            var bricks = identity.invoke(null, new ItemStack(Items.BRICKS));
            var request = type.getConstructor(String.class, Map.class, boolean.class, boolean.class, String.class)
                    .newInstance("QA saved list", populated ? Map.of(iron, 48L, bricks, 1L) : Map.of(), false, false, call(region, "id"));
            check(draft.getClass().getMethod("save", type).invoke(draft, request).equals(true), "could not seed test draft");
            var owner = field(client, "preparation");
            check(owner.getClass().getMethod("start", type).invoke(owner, request).toString().equals("QUICK_SHULKER_REQUIRED"),
                    "direct preparation start bypassed the missing dependency gate");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not seed a saved draft in the absence fixture", e);
        }
    }

    private static void awaitBound(ClientGameTestContext ctx, String warehouse, long missing, long carried, long cached) {
        ctx.waitFor(mc -> {
            Object snapshot = savedHud();
            if (!idle(mc) || snapshot == null || !warehouse.equals(call(snapshot, "warehouse")) || currentProgress() != null
                    || !call(snapshot, "state").toString().equals("CACHED")) return false;
            var rows = (List<?>) call(snapshot, "rows");
            for (Object row : rows) {
                if (identityItem(call(row, "item")) == Items.IRON_INGOT) {
                    return missing > 0 && call(row, "missing").equals(missing) && call(row, "carried").equals(carried)
                            && call(row, "cached").equals(cached);
                }
            }
            return missing == 0 && hudMissing(snapshot).equals(Map.of(Items.BRICKS, 1L));
        }, 120);
    }

    private static void fixture(TestServerContext server, String guest, boolean craft, List<ItemStack> items) {
        server.runOnServer(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            check(player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty(),
                    "test must not reset an open server menu");
            var inventory = player.getInventory();
            inventory.clearContent();
            inventory.setItem(PERSONAL_SLOT, personal());
            if (craft) inventory.setItem(TABLE_SLOT, table());
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
            var left = chest(s, VanillaSmoke.LEFT);
            var right = chest(s, VanillaSmoke.RIGHT);
            left.clearContent();
            right.clearContent();
            for (int i = 0; i < items.size(); i++) {
                int size = right.getContainerSize();
                (i < size ? right : left).setItem(i % size, items.get(i).copy());
            }
            left.setChanged();
            right.setChanged();
        });
    }

    static void refreshStock(ClientGameTestContext ctx, List<ItemStack> stock, boolean craft) {
        refreshStock(ctx, stock, craft ? List.of(personal(), table()) : List.of(personal()));
    }

    private static void refreshStock(ClientGameTestContext ctx, List<ItemStack> stock, List<ItemStack> inventory) {
        ctx.waitFor(mc -> idle(mc) && matchesStacks(nonEmpty(mc.player.getInventory()), inventory), 160);
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitFor(mc -> mc.gui.screen() instanceof ContainerScreen screen && screen.getMenu().getRowCount() == 6
                && matchesStacks(screen.getMenu().slots.stream().limit(54).map(slot -> slot.getItem())
                        .filter(item -> !item.isEmpty()).toList(), stock), 160);
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void setStackLimitRule(ClientGameTestContext ctx) {
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTick();
        ctx.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        ctx.waitForScreen(ContainerScreen.class);
        VanillaSmoke.clickButton(ctx, "stashroute.classify.button");
        VanillaSmoke.clickButton(ctx, "stashroute.rule.blacklist");
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.rule.stack_size")) != null, 80);
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().endsWith("64"), "64-stack rule limit");
        VanillaSmoke.clickButton(ctx, "stashroute.classify.save");
        ctx.waitForScreen(ContainerScreen.class);
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void assertNestedSearch(ClientGameTestContext ctx) throws IOException {
        VanillaSmoke.openWarehouse(ctx);
        double[] search = ctx.computeOnClient(mc -> {
            var edit = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            return new double[] {edit.getX() + edit.getWidth() / 2.0, edit.getY() + edit.getHeight() / 2.0};
        });
        VanillaSmoke.clickGui(ctx, search);
        ctx.getInput().typeChars("minecraft:amethyst_shard");
        ctx.waitTick();
        ctx.runOnClient(mc -> {
            var results = (List<?>) field(mc.gui.screen(), "stockResults");
            check(results.size() == 1, "search for a second box item must return just its box: " + results);
            Object entry = results.getFirst();
            check(ItemStack.matches((ItemStack) call(entry, "stack"), unrelatedBox())
                            && ((ItemStack) call(entry, "contentBadge")).is(Items.APPLE),
                    "red box must retain its identity with an independent apple badge");
        });
        saveScreenshot(ctx, "stashroute-062-warehouse-shulker-badge");
        VanillaSmoke.clickGui(ctx, VanillaSmoke.board(ctx).stock(0));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.maximum");
        check("1".equals(VanillaSmoke.amountValue(ctx)) && ctx.computeOnClient(mc ->
                        ItemStack.matches((ItemStack) field(mc.gui.screen(), "item"), unrelatedBox())),
                "search selection must use the actual box identity, not one of its contents");
        VanillaSmoke.closeToWorld(ctx); // no Apply: the unrelated box is never moved
        ctx.getInput().lookAt(VanillaSmoke.RIGHT);
        ctx.waitTicks(4);
        saveScreenshot(ctx, "stashroute-062-aimed-shulker-badge");
    }

    private static Object run(ClientGameTestContext ctx, String name, Block[] blocks, Map<Item, Long> targets,
                              boolean single, boolean craft, boolean reopenReport) throws IOException {
        String title = "QA " + name;
        PreparationFileFixture.writePlan(ctx, title, blocks);
        int selected = BULK_CRAFT.equals(name) ? TABLE_SLOT : 0;
        ctx.getInput().pressKey(opts -> opts.keyHotbarSlots[selected]);
        ctx.waitFor(mc -> idle(mc) && mc.player.getMainHandItem().isEmpty() && mc.player.getOffhandItem().isEmpty(), 80);
        Object previous = ctx.computeOnClient(mc -> lastReport());
        openPreparation(ctx);
        boolean first = "mixed".equals(name);
        if (first) assertDefaultDraft(ctx);
        importFile(ctx, PreparationFileFixture.PLAN, !first);
        assertDraft(ctx, title, targets);
        if (first) assertDraftEditing(ctx, title);
        setCheckbox(ctx, SINGLE, single);
        setCheckbox(ctx, CRAFT, craft);
        if (craft) saveScreenshot(ctx, "stashroute-061-preparation-options");
        VanillaSmoke.clickButton(ctx, "stashroute.prepare.start");
        if ("split".equals(name)) assertActiveHud(ctx);
        try {
            ctx.waitFor(mc -> {
                var latest = lastReport();
                return latest != null && latest != previous && idle(mc);
            }, 700);
        } catch (AssertionError failure) {
            throw new AssertionError("preparation did not finish with closed menus and an empty cursor: " + name
                    + "; last report: " + ctx.computeOnClient(mc -> lastReport()), failure);
        }
        Object result = ctx.computeOnClient(mc -> lastReport());
        Object request = call(result, "request");
        check(counts(request, "targets").equals(targets) && call(request, "singleItem").equals(single)
                        && call(request, "craft").equals(craft), "report options disagreed with preparation controls: " + result);
        check(ctx.computeOnClient(mc -> currentProgress() == null), "finished task must clear its execution progress");
        if ("split".equals(name)) {
            assertSavedHud(ctx, title, targets, targets);
            saveScreenshot(ctx, "stashroute-061-preparation-saved-hud");
        } else if ("rejected return".equals(name)) {
            // The filled shulker stayed in the backpack: no warehouse credit, but no passive deficit.
            assertSavedHud(ctx, title, targets, Map.of());
        }
        if (reopenReport) {
            openPreparation(ctx);
            VanillaSmoke.clickButton(ctx, "stashroute.prepare.last");
            check(ctx.computeOnClient(mc -> screenIs(mc, REPORT) && field(mc.gui.screen(), "result") == result),
                    "Last report did not show the just-completed preparation");
            if (craft) saveScreenshot(ctx, "stashroute-061-preparation-report");
            VanillaSmoke.closeToWorld(ctx);
        }
        return result;
    }

    static Object runUnlockedCraftingDraft(ClientGameTestContext ctx, Map<Item, Long> targets) {
        Object previous = ctx.computeOnClient(mc -> lastReport());
        setCheckbox(ctx, SINGLE, false);
        setCheckbox(ctx, CRAFT, true);
        VanillaSmoke.clickButton(ctx, "stashroute.prepare.start");
        try {
            ctx.waitFor(mc -> {
                var latest = lastReport();
                return latest != null && latest != previous && idle(mc);
            }, 700);
        } catch (AssertionError failure) {
            throw new AssertionError("unlocked crafting did not finish with closed menus and an empty cursor: " + ctx.computeOnClient(mc -> lastReport()), failure);
        }
        Object result = ctx.computeOnClient(mc -> lastReport());
        Object request = call(result, "request");
        check(counts(request, "targets").equals(targets) && call(request, "craft").equals(true),
                "unlocked crafting report disagreed with the target draft: " + result);
        check(ctx.computeOnClient(mc -> currentProgress() == null), "finished unlocked crafting task kept progress");
        return result;
    }

    static void openPreparation(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(opts -> opts.keyInventory);
        ctx.waitForScreen(InventoryScreen.class);
        VanillaSmoke.clickButton(ctx, "stashroute.prepare.open");
        ctx.waitFor(mc -> screenIs(mc, PREP), 100);
    }

    private static void assertDefaultDraft(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> check(counts(draftRequest(mc), "targets").isEmpty()
                        && !checkbox(mc, SINGLE).selected() && !checkbox(mc, CRAFT).selected(),
                "a fresh draft must start empty with both options off"));
    }

    private static void importFile(ClientGameTestContext ctx, String filename, boolean confirm) {
        Object draft = ctx.computeOnClient(mc -> field(mc.gui.screen(), "draft"));
        Object old = call(draft, "request");
        VanillaSmoke.clickButton(ctx, "stashroute.prepare.load_file");
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().equals(filename), filename);
        if (confirm) {
            ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.prepare.file_apply")) != null, 160);
            check(ctx.computeOnClient(mc -> old.equals(call(draft, "request"))), "replacement changed the draft before confirmation");
            VanillaSmoke.clickButton(ctx, "stashroute.prepare.file_apply");
        }
        ctx.waitFor(mc -> screenIs(mc, PREP), 160);
        check(ctx.computeOnClient(mc -> !old.equals(draftRequest(mc))), "selected file did not replace the old draft: " + filename);
    }

    private static void assertDraftEditing(ClientGameTestContext ctx, String title) throws IOException {
        var changed = Map.of(Items.BRICKS, 3L, Items.QUARTZ_BLOCK, 2L);
        findCatalogItem(ctx, Items.BRICKS, "minecraft:bricks");
        selectDraftItem(ctx, Items.BRICKS, 2);
        editAmount(ctx, 2, 3);
        findCatalogItem(ctx, Items.BRICKS, "minecraft:bricks");
        saveScreenshot(ctx, "stashroute-062-preparation-grid");
        setCheckbox(ctx, SINGLE, true);
        check(ctx.computeOnClient(mc -> !checkbox(mc, CRAFT).selected()), "single-item option modified automatic crafting");
        setCheckbox(ctx, CRAFT, true);
        VanillaSmoke.closeToWorld(ctx);
        openPreparation(ctx);
        assertDraft(ctx, title, changed);
        check(ctx.computeOnClient(mc -> checkbox(mc, SINGLE).selected() && checkbox(mc, CRAFT).selected()),
                "reopening discarded saved options");
        findCatalogItem(ctx, Items.BRICKS, "minecraft:bricks");

        PreparationFileFixture.writeInvalid(ctx);
        VanillaSmoke.clickButton(ctx, "stashroute.prepare.load_file");
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().equals(PreparationFileFixture.INVALID), "malformed native file");
        ctx.waitFor(mc -> screenIs(mc, PREP)
                && keyIs((Component) field(mc.gui.screen(), "notice"), "stashroute.prepare.import.unreadable"), 160);
        assertDraft(ctx, title, changed);
        check(ctx.computeOnClient(mc -> checkbox(mc, SINGLE).selected() && checkbox(mc, CRAFT).selected()),
                "invalid file changed saved options");
        VanillaSmoke.closeToWorld(ctx);
        openPreparation(ctx);
        assertDraft(ctx, title, changed);

        selectDraftItem(ctx, Items.BRICKS, 3);
        editAmount(ctx, 3, 2);
        assertDraft(ctx, title, DIRECT);
    }

    private static void assertDraft(ClientGameTestContext ctx, String title, Map<Item, Long> targets) {
        ctx.runOnClient(mc -> {
            Object request = draftRequest(mc);
            check(title.equals(call(request, "name")) && counts(request, "targets").equals(targets),
                    "unexpected native draft " + request + "; expected " + title + " " + targets);
        });
    }

    private static Object draftRequest(Minecraft mc) { return call(field(mc.gui.screen(), "draft"), "request"); }

    private static void findCatalogItem(ClientGameTestContext ctx, Item item, String query) {
        typeInto(ctx, SEARCH, query);
        ctx.waitFor(mc -> VanillaSmoke.findButton(mc, b -> catalogItem(b, item)) != null, 80);
        ctx.runOnClient(mc -> check(mc.gui.screen().children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b -> b.visible && b.getClass().getSimpleName().equals("ItemButton")).count() == 1,
                "catalog search must reveal just " + query));
    }

    private static boolean catalogItem(Button button, Item item) {
        return button.getClass().getSimpleName().equals("ItemButton") && button.getMessage().getString().equals(itemName(item));
    }

    private static void selectDraftItem(ClientGameTestContext ctx, Item item, long count) {
        String label = itemName(item) + " ×" + count;
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().contains(label), label);
    }

    private static String itemName(Item item) { return item.getDefaultInstance().getHoverName().getString(); }

    static void editAmount(ClientGameTestContext ctx, int original, int updated) {
        ctx.waitFor(mc -> screenIs(mc, AMOUNT) && editBox(mc, AMOUNT_FIELD) != null, 80);
        check(ctx.computeOnClient(mc -> VanillaSmoke.findButton(mc, b -> VanillaSmoke.labelIs(b, "stashroute.panel.maximum")) == null),
                "preparation quantity must not offer the maximum button");
        check(ctx.computeOnClient(mc -> editBox(mc, AMOUNT_FIELD).getValue()).equals(Integer.toString(original)),
                "the quantity input did not start with " + original);
        typeInto(ctx, AMOUNT_FIELD, Integer.toString(updated));
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        ctx.waitFor(mc -> screenIs(mc, PREP), 80);
    }

    static void typeInto(ClientGameTestContext ctx, String key, String value) {
        double[] xy = ctx.computeOnClient(mc -> {
            var box = editBox(mc, key);
            if (box == null) throw new AssertionError("Missing editable field " + key);
            return new double[] {box.getX() + box.getWidth() / 2.0, box.getY() + box.getHeight() / 2.0};
        });
        VanillaSmoke.clickGui(ctx, xy);
        // TestInput can synthesize a key without the held modifier in this runtime. Deliver the same
        // screen KeyEvent with its explicit Ctrl bit, then type through normal test input.
        ctx.runOnClient(mc -> {
            var box = editBox(mc, key);
            check(box != null && box.isFocused(), "Input field did not get focus: " + key);
            mc.gui.screen().keyPressed(new net.minecraft.client.input.KeyEvent(GLFW.GLFW_KEY_A, 0, GLFW.GLFW_MOD_CONTROL));
            check(box.getHighlighted().equals(box.getValue()), "Select All did not select the existing text: " + key);
        });
        ctx.getInput().typeChars(value);
        ctx.waitFor(mc -> editBox(mc, key) != null && editBox(mc, key).getValue().equals(value), 80);
    }

    private static EditBox editBox(Minecraft mc, String key) {
        if (mc.gui.screen() == null) return null;
        return mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(box -> keyIs(box.getMessage(), key)).findFirst().orElse(null);
    }

    private static void setCheckbox(ClientGameTestContext ctx, String key, boolean selected) {
        var xy = ctx.computeOnClient(mc -> {
            var box = checkbox(mc, key);
            return box.selected() == selected ? null : new double[] {box.getX() + 6, box.getY() + box.getHeight() / 2.0};
        });
        if (xy != null) VanillaSmoke.clickGui(ctx, xy);
        check(ctx.computeOnClient(mc -> checkbox(mc, key).selected()) == selected, "checkbox did not change: " + key);
    }

    private static Checkbox checkbox(Minecraft mc, String key) {
        return mc.gui.screen().children().stream().filter(Checkbox.class::isInstance).map(Checkbox.class::cast)
                .filter(box -> keyIs(box.getMessage(), key)).findFirst().orElseThrow(() -> new AssertionError(key));
    }

    private static Object currentProgress() { return call(field(clientController(), "preparation"), "progress"); }

    private static Object savedHud() { return call(field(clientController(), "preparationTracker"), "view"); }

    private static void assertSavedHud(ClientGameTestContext ctx, String title, Map<Item, Long> targets, Map<Item, Long> missing) {
        ctx.waitFor(mc -> {
            Object snapshot = savedHud();
            if (!idle(mc) || snapshot == null) return false;
            Object request = call(snapshot, "request");
            return title.equals(call(request, "name")) && counts(request, "targets").equals(targets)
                    && hudMissing(snapshot).equals(missing);
        }, 80);
        ctx.runOnClient(mc -> {
            Object snapshot = savedHud();
            check(call(snapshot, "state").toString().equals("INVENTORY_ONLY"),
                    "unbound draft should not use warehouse stock: " + snapshot);
            for (Object row : (List<?>) call(snapshot, "rows")) {
                Item item = identityItem(call(row, "item"));
                check(targets.get(item).equals(call(row, "requested")) && (long) call(row, "cached") == 0,
                        "saved HUD lost the requested amount or attributed unbound warehouse stock: " + snapshot);
            }
        });
    }

    private static Map<Item, Long> hudMissing(Object snapshot) {
        var result = new LinkedHashMap<Item, Long>();
        for (Object row : (List<?>) call(snapshot, "rows")) {
            result.merge(identityItem(call(row, "item")), (long) call(row, "missing"), Long::sum);
        }
        return result;
    }

    private static void assertActiveHud(ClientGameTestContext ctx) throws IOException {
        ctx.waitFor(mc -> {
            Object progress = currentProgress();
            return idle(mc) && progress != null && (long) call(progress, "stored") == 0
                    && mc.player.getZ() > HUD_START.getZ() - 3;
        }, 100);
        ctx.runOnClient(mc -> {
            Object progress = currentProgress();
            check(idle(mc) && progress != null && (long) call(progress, "requested") == 28
                    && (long) call(progress, "stored") == 0, "active job credited the split before any return");
            var rows = (List<?>) call(progress, "items");
            check(rows.size() == 1 && identityItem(call(rows.getFirst(), "item")) == Items.CAKE
                            && (long) call(rows.getFirst(), "requested") == 28 && (long) call(rows.getFirst(), "stored") == 0,
                    "active job did not report the imported split plan");
            check(hudMissing(savedHud()).equals(Map.of(Items.CAKE, 28L)), "world HUD did not show the saved deficit during approach");
        });
        saveScreenshot(ctx, "stashroute-061-preparation-live-hud");
        check(ctx.computeOnClient(mc -> currentProgress() != null), "task ended before the active HUD screenshot returned");
    }

    private static void saveScreenshot(ClientGameTestContext ctx, String name) throws IOException {
        ctx.runOnClient(mc -> mc.gui.toastManager().clear());
        var image = ctx.takeScreenshot(name);
        check(Files.isRegularFile(image) && Files.size(image) > 0, "screenshot was not saved: " + name);
    }

    private static void awaitRecipes(ClientGameTestContext ctx) {
        var expected = Set.of(Items.OAK_PLANKS, Items.STICK, Items.OAK_FENCE);
        ctx.waitFor(mc -> {
            var displayContext = SlotDisplayContext.fromLevel(mc.level);
            var synced = mc.player.getRecipeBook().getCollections().stream().flatMap(collection -> collection.getRecipes().stream())
                    .flatMap(recipe -> recipe.resultItems(displayContext).stream()).map(ItemStack::getItem).toList();
            return synced.containsAll(expected);
        }, 160);
    }

    static void assertResult(Object result, String issue, String cause, Map<Item, Long> stored,
                                     Map<Item, Long> outstanding, Map<Item, Long> carried) {
        check(call(result, "issue").toString().equals(issue) && call(result, "cause").toString().equals(cause)
                && counts(result, "stored").equals(stored) && counts(result, "outstanding").equals(outstanding)
                && counts(result, "carried").equals(carried) && call(result, "recovery").equals(false),
                "unexpected preparation report; expected " + issue + "/" + cause + " stored=" + stored
                        + " outstanding=" + outstanding + " carried=" + carried + "; actual=" + result);
    }

    private static Object lastReport() { return field(clientController(), "lastPreparation"); }

    private static Object clientController() {
        try {
            var owner = Class.forName("dev.stashroute.client.StashRouteClient");
            var instance = owner.getDeclaredField("instance");
            instance.setAccessible(true);
            return instance.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read StashRoute client controller", e);
        }
    }

    static Map<Item, Long> counts(Object owner, String accessor) {
        var result = new LinkedHashMap<Item, Long>();
        ((Map<?, ?>) call(owner, accessor)).forEach((key, value) -> result.merge(identityItem(key), (long) value, Long::sum));
        return result;
    }

    private static Item identityItem(Object identity) { return ((ItemStack) call(identity, "stack")).getItem(); }

    private static Object field(Object target, String name) {
        try {
            var handle = target.getClass().getDeclaredField(name);
            handle.setAccessible(true);
            return handle.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read " + name, e);
        }
    }

    private static Object call(Object owner, String method) {
        try {
            var accessor = owner.getClass().getDeclaredMethod(method);
            accessor.setAccessible(true);
            return accessor.invoke(owner);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not inspect " + method, e);
        }
    }

    private static boolean screenIs(Minecraft mc, String name) {
        return mc.gui.screen() != null && mc.gui.screen().getClass().getName().equals(name);
    }

    private static boolean keyIs(Component message, String key) {
        return message != null && message.getContents() instanceof TranslatableContents text && text.getKey().equals(key);
    }

    private static boolean idle(Minecraft mc) {
        return mc.player != null && mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty();
    }

    private static void assertMods(boolean installed, boolean guest) {
        var loader = FabricLoader.getInstance();
        assertMod(loader, "quickshulker", installed ? "3.1.0-26.2" : null);
        assertMod(loader, "litematica", null);
        assertMod(loader, "malilib", null);
        boolean ipn = installed && guest && LoopbackSmoke.signalled("preparation-ipn");
        assertMod(loader, "inventoryprofilesnext", ipn ? "2.3.8" : null);
        assertMod(loader, "libipn", ipn ? "6.9.0" : null);
        if (guest) {
            try {
                var type = Class.forName("dev.stashroute.transfer.InventoryProfilesSlots");
                var available = type.getDeclaredMethod("optimizationAvailable");
                available.setAccessible(true);
                check((boolean) available.invoke(null) == ipn, "StashRoute did not detect the expected IPN capability");
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("Could not inspect StashRoute's IPN bridge", failure);
            }
        }
    }

    private static void assertMod(FabricLoader loader, String id, String version) {
        var actual = loader.getModContainer(id).map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null);
        check(java.util.Objects.equals(actual, version), "expected " + id + "=" + version + ", found " + actual);
    }

    private static void assertServer(TestServerContext server, String guest, String phase,
                                     List<ItemStack> expectedStock, List<ItemStack> expectedInventory) {
        assertServer(server, guest, phase, expectedStock, expectedInventory, TABLE_SLOT);
    }

    private static void assertServer(TestServerContext server, String guest, String phase,
                                     List<ItemStack> expectedStock, List<ItemStack> expectedInventory, int tableSlot) {
        server.runOnServer(s -> {
            var actual = stock(s);
            check(matchesStacks(actual, expectedStock), phase + ": wrong server stock " + actual + " vs " + expectedStock
                    + "; box contents=" + actual.stream().map(PreparationSmoke::contents).toList());
            assertPlayer(s, guest, phase, expectedInventory, tableSlot);
        });
    }

    private static void assertPlayer(MinecraftServer server, String name, String phase, List<ItemStack> expected) {
        assertPlayer(server, name, phase, expected, TABLE_SLOT);
    }

    private static void assertPlayer(MinecraftServer server, String name, String phase, List<ItemStack> expected, int tableSlot) {
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        var inventory = player.getInventory();
        var actual = nonEmpty(inventory);
        check(player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty(),
                phase + ": server must be back on the player menu with an empty cursor");
        check(matchesStacks(actual, expected), phase + ": wrong server player inventory " + actual + " vs " + expected
                + "; box contents=" + actual.stream().map(PreparationSmoke::contents).toList());
        if (expected.stream().anyMatch(item -> item.is(Items.DIAMOND))) {
            check(ItemStack.matches(inventory.getItem(PERSONAL_SLOT), personal()), phase + ": personal stack moved");
        }
        if (tableSlot >= 0 && expected.stream().anyMatch(item -> item.is(Items.CRAFTING_TABLE))) {
            check(ItemStack.matches(inventory.getItem(tableSlot), table()), phase + ": personal workbench moved");
        }
    }

    private static int opens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats()
                .getValue(Stats.CUSTOM, Stats.OPEN_CHEST));
    }

    static List<ItemStack> stock(MinecraftServer server) {
        var result = new ArrayList<>(nonEmpty(chest(server, VanillaSmoke.LEFT)));
        result.addAll(nonEmpty(chest(server, VanillaSmoke.RIGHT)));
        return result;
    }

    private static Container chest(MinecraftServer server, BlockPos pos) {
        return (Container) server.overworld().getBlockEntity(pos);
    }

    private static List<ItemStack> nonEmpty(Container inventory) {
        var result = new ArrayList<ItemStack>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack item = inventory.getItem(i);
            if (!item.isEmpty()) result.add(item);
        }
        return result;
    }

    static boolean matchesStacks(List<ItemStack> actual, List<ItemStack> expected) {
        if (actual.size() != expected.size()) return false;
        var remaining = new ArrayList<>(actual);
        for (var want : expected) {
            Predicate<ItemStack> matches = want.is(Items.SHULKER_BOX) && !contents(want).isEmpty()
                    ? got -> emptyShell(got) && matchesStacks(contents(got), contents(want))
                    : got -> ItemStack.matches(got, want);
            int i = 0;
            while (i < remaining.size() && !matches.test(remaining.get(i))) i++;
            if (i == remaining.size()) return false;
            remaining.remove(i);
        }
        return true;
    }

    private static List<ItemStack> contents(ItemStack box) {
        return box.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).allItemsCopyStream()
                .filter(item -> !item.isEmpty()).toList();
    }

    // "Shell" refers to the originally empty warehouse box, not to its current contents.
    private static boolean emptyShell(ItemStack item) { return item.is(Items.SHULKER_BOX) && item.getCount() == 1; }
    static ItemStack packed(Item box, ItemStack... contents) {
        var stack = new ItemStack(box);
        stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(contents)));
        return stack;
    }
    private static ItemStack unrelatedBox() {
        return packed(Items.DYED_SHULKER_BOX.red(), new ItemStack(Items.APPLE), new ItemStack(Items.AMETHYST_SHARD));
    }
    private static ItemStack bricks() { return new ItemStack(Items.BRICKS, 2); }
    private static ItemStack quartz() { return new ItemStack(Items.QUARTZ_BLOCK, 2); }
    private static ItemStack personal() { return new ItemStack(Items.DIAMOND, 7); }
    private static ItemStack table() { return new ItemStack(Items.CRAFTING_TABLE); }
    private static Block[] repeated(Block block, int count) {
        var blocks = new Block[count];
        java.util.Arrays.fill(blocks, block);
        return blocks;
    }

    private static List<ItemStack> splitStock() {
        var items = new ArrayList<ItemStack>();
        items.add(new ItemStack(Items.SHULKER_BOX));
        items.add(new ItemStack(Items.SHULKER_BOX));
        items.addAll(java.util.Collections.nCopies(28, new ItemStack(Items.CAKE)));
        return items;
    }

    private static List<ItemStack> directStock(int boxes) {
        var stock = new ArrayList<>(List.of(bricks(), quartz(), unrelatedBox()));
        for (int i = 0; i < boxes; i++) stock.add(new ItemStack(Items.SHULKER_BOX));
        return stock;
    }

    private static void signal(String phase) throws IOException { LoopbackSmoke.signal("preparation-" + phase); }
    private static void await(ClientGameTestContext ctx, String phase) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled("preparation-" + phase), "preparation handshake missing: " + phase);
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}

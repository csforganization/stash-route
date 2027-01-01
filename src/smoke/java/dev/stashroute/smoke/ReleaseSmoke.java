package dev.stashroute.smoke;

import baritone.api.BaritoneAPI;
import dev.stashroute.client.SearchQuery;
import dev.stashroute.client.StashRouteConfigScreen;
import dev.stashroute.panel.WarehouseScreen;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/** Black-box client gate against the staged binary: no production sources or hooks. */
public final class ReleaseSmoke implements FabricClientGameTest {
    private static final Set<String> INTEGRATIONS = Set.of("modmenu", "jecharacters", "jei", "quickshulker",
            "inventoryprofilesnext", "xaeroworldmap", "xaerominimap", "xaeroplus", "carpet", "carpet-tis-addition");

    @Override public void runTest(ClientGameTestContext ctx) {
        String mc = System.getProperty("stashroute.smoke.mc");
        String loader = System.getProperty("stashroute.smoke.loader");
        String optional = System.getProperty("stashroute.smoke.optional");
        Set<String> installed = optional.isEmpty() ? Set.of() : Set.of(optional.split(","));
        require(version("minecraft").equals(mc), "wrong Minecraft version");
        require(version("fabricloader").equals(loader), "wrong Fabric Loader version");
        require(version("fabric-api").equals(System.getProperty("stashroute.smoke.fabricApi")), "wrong Fabric API version");
        assertBinary("stashroute");
        assertBinary("baritone");
        installed.forEach(ReleaseSmoke::assertBinary);
        for (String id : INTEGRATIONS) require(FabricLoader.getInstance().isModLoaded(id) == installed.contains(id),
                "unexpected installation state: " + id);

        try (var world = ctx.worldBuilder().setUseConsistentSettings(true).create()) {
            ctx.waitFor(client -> client.player != null && client.level != null && client.getConnection() != null);
            world.getServer().runOnServer(s -> require(!s.getPlayerList().getPlayers().isEmpty(), "no joined server player"));
            world.getServer().runCommand("gamemode survival @a");
            ctx.waitForScreen(null);
            ctx.runOnClient(client -> {
                var primary = BaritoneAPI.getProvider().getPrimaryBaritone();
                require(primary != null && primary.getPlayerContext().player() == client.player
                                && primary.getPlayerContext().world() == client.level,
                        "Baritone primary instance not bound to the joined world/player");
                require(primary.getCustomGoalProcess() != null && primary.getPathingBehavior() != null,
                        "missing Baritone goal process/pathing behavior");
            });
            ctx.getInput().pressKey(opts -> opts.keyInventory);
            ctx.waitForScreen(InventoryScreen.class);
            if (!installed.contains("quickshulker")) {
                PreparationReportSmoke.checkAvailableWithoutQuickShulker(ctx, installed.contains("jei"));
            }
            ctx.clickScreenButton("stashroute.open");
            // StashRoute opens this screen only after binding a real WarehouseStore bucket for the player's world.
            ctx.waitForScreen(WarehouseScreen.class);
            ctx.waitTick();
            ctx.clickScreenButton("gui.back");
            ctx.waitForScreen(InventoryScreen.class);
            ctx.getInput().pressKey(opts -> opts.keyInventory);
            ctx.waitForScreen(null);
            ctx.runOnClient(client -> checkSearch(installed.contains("jecharacters")));
            if (Boolean.getBoolean("stashroute.smoke.report")) {
                require(installed.contains("quickshulker"), "report fixture requires real Quick Shulker");
                PreparationReportSmoke.run(ctx, world.getServer(), installed.contains("jei"));
            }
            if (installed.isEmpty()) {
                WarehouseRoundTrip.run(ctx, world.getServer());
                PreparationReportSmoke.runWithoutQuickShulker(ctx, world.getServer());
            }
            if (installed.contains("modmenu")) {
                ctx.setScreen(ReleaseSmoke::modMenuConfig);
                ctx.waitForScreen(StashRouteConfigScreen.class);
                ctx.clickScreenButton("gui.cancel");
                ctx.waitForScreen(null);
            }
        }
        // Baritone caches use non-daemon workers in official API builds. Stop only after world close.
        // The wrapper still requires the actual JVM exit status; a marker alone can never pass this gate.
        stopTestWorkers();
        org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke").info(
                "STASHROUTE_RELEASE_SMOKE_PASS mc={} loader={} optional={} mod={} baritone={}",
                mc, loader, optional.isEmpty() ? "none" : optional, version("stashroute"), version("baritone"));
    }

    private static void checkSearch(boolean pinyin) {
        require(new SearchQuery("铁锭").matches("minecraft:iron_ingot", "铁锭"), "literal search failed");
        for (String term : List.of("tieding", "minecraft: td")) {
            var query = new SearchQuery(term);
            require(query.matches("minecraft:iron_ingot", "铁锭") == pinyin
                    && !query.matches("minecraft:gold_ingot", "金锭"), "unexpected search result for " + term);
        }
        org.slf4j.LoggerFactory.getLogger("stashroute-release-smoke").info("STASHROUTE_RELEASE_SEARCH_PASS pinyin={}", pinyin);
    }

    private static Screen modMenuConfig() {
        try {
            // Ask Mod Menu for its registered StashRoute factory; directly constructing the screen is not a test.
            return (Screen) Class.forName("com.terraformersmc.modmenu.ModMenu")
                    .getMethod("getConfigScreen", String.class, Screen.class).invoke(null, "stashroute", null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Mod Menu could not open StashRoute's registered config screen", e);
        }
    }

    private static void stopTestWorkers() {
        try {
            var impl = BaritoneAPI.getProvider().getPrimaryBaritone().getClass();
            var accessors = Arrays.stream(impl.getDeclaredMethods()).filter(m -> Modifier.isStatic(m.getModifiers())
                    && m.getParameterCount() == 0 && m.getReturnType() == Executor.class).toList();
            require(accessors.size() == 1, "expected one Baritone API worker accessor in " + impl);
            var pool = (ExecutorService) accessors.getFirst().invoke(null);
            pool.shutdownNow();
            require(pool.awaitTermination(10, TimeUnit.SECONDS), "Baritone cache workers did not exit");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("failed to shut down isolated Baritone cache workers", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while stopping isolated Baritone cache workers", e);
        }
    }

    private static String version(String id) {
        return FabricLoader.getInstance().getModContainer(id).orElseThrow().getMetadata().getVersion().getFriendlyString();
    }

    private static void assertBinary(String id) {
        var loader = FabricLoader.getInstance();
        List<Path> origins = loader.getModContainer(id).orElseThrow().getOrigin().getPaths();
        Path expected = loader.getGameDir().resolve("mods/" + id + ".jar").toAbsolutePath().normalize();
        require(origins.size() == 1 && origins.getFirst().toAbsolutePath().normalize().equals(expected),
                "expected " + id + " from staged binary " + expected + ", got " + origins);
    }

    private static void require(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
    }
}

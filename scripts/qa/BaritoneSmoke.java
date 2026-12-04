package dev.stashroute.qa;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Live Baritone withdrawal and F8 during movement, against the private TCP host. */
final class BaritoneSmoke {
    private static final String UPSTREAM = "baritone";
    private static final String OVERWORLD = "execute in minecraft:overworld run ";
    private static final BlockPos FAR_START = new BlockPos(8, 110, -94);
    private static final BlockPos START = new BlockPos(8, 110, 2);
    private static final BlockPos BARREL = new BlockPos(8, 114, 27);
    private static final BlockPos NEAR = new BlockPos(8, 114, 24);
    private static final BlockPos OTHER_GOAL = new BlockPos(8, 110, 9);
    private static final int FIRST_RISE = 13;
    private static final int WITHDRAW = 13;
    private static final int LEFT_ALONE = 17;

    static void closeGuestExecutor() {
        var mod = FabricLoader.getInstance().getModContainer(UPSTREAM);
        if (mod.isEmpty()) return;
        String version = mod.get().getMetadata().getVersion().getFriendlyString();
        check(version.equals("1.19.0"), "QA executor cleanup requires Baritone 1.19.0, got " + version);
        try {
            // The official API binary obfuscates Baritone.getExecutor(), including its name.
            var implementation = Class.forName("baritone.a");
            var getters = Arrays.stream(implementation.getDeclaredMethods())
                    .filter(method -> Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 0
                            && method.getReturnType() == Executor.class).toList();
            check(getters.size() == 1, "expected one Baritone executor accessor");
            var executor = (ThreadPoolExecutor) getters.getFirst().invoke(null);
            int workers = executor.getPoolSize();
            check(workers > 0, "Baritone did not start any cache workers in the guest");
            // Only the disposable QA guest is shutting down. Vanilla disconnect has already closed its world.
            executor.shutdownNow();
            check(executor.awaitTermination(5, TimeUnit.SECONDS), "Baritone guest executor did not terminate");
            System.out.println("STASHROUTE_QA_BARITONE_EXECUTOR_STOPPED version=" + version + " workers=" + workers);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not stop the pinned Baritone QA executor", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while stopping the Baritone QA executor", e);
        }
    }

    static void host(ClientGameTestContext ctx, TestServerContext server, String guest) throws IOException {
        var loader = FabricLoader.getInstance();
        check(!loader.isModLoaded(UPSTREAM),
                "Baritone must only be loaded on the TCP guest");
        // Do not replace the old chest or teleport while its vanilla menu is still being closed.
        await(ctx, "baritone-base-menu-closed");
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player != null && player.containerMenu == player.inventoryMenu
                    && player.inventoryMenu.getCarried().isEmpty();
        }, 100);
        fixture(server);
        // The base loopback proof leaves 18 iron in a previously classified chest.
        server.runCommand("setblock 1 -59 -2 minecraft:air");
        server.runCommand("setblock 0 -59 -2 minecraft:air");
        refill(server, guest, WITHDRAW);
        teleport(server, guest, NEAR);
        LoopbackSmoke.signal("baritone-stock-ready");
        await(ctx, "baritone-stock-cached");
        assertLedger(server, guest, WITHDRAW, 0);
        int opens = barrelOpens(server, guest);
        var original = server.computeOnServer(s -> route(s.overworld()));
        ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
        server.waitFor(s -> s.getPlayerList().getViewDistance() == 3, 100);
        teleport(server, guest, FAR_START);
        LoopbackSmoke.signal("baritone-route-ready");

        await(ctx, "baritone-route-done");
        assertLedger(server, guest, 0, WITHDRAW);
        Vec3 arrived = position(server, guest);
        check(arrived.distanceTo(Vec3.atCenterOf(BARREL)) <= 5,
                "server did not see the guest reach the barrel after long-distance navigation: " + arrived);
        check(barrelOpens(server, guest) - opens == 1, "walking withdrawal did not open exactly one barrel");
        assertRoute(server, original);
        System.out.println("STASHROUTE_QA_BARITONE_SERVER_PASS barrel=0 guest=" + WITHDRAW
                + " opens=1 intactRoute=true arrived=" + arrived);
        LoopbackSmoke.signal("baritone-route-verified");

        refill(server, guest, LEFT_ALONE);
        teleport(server, guest, NEAR);
        LoopbackSmoke.signal("baritone-cancel-stock-ready");
        await(ctx, "baritone-cancel-stock-cached");
        assertLedger(server, guest, LEFT_ALONE, 0);
        opens = barrelOpens(server, guest);
        teleport(server, guest, START);
        LoopbackSmoke.signal("baritone-cancel-ready");

        await(ctx, "baritone-cancel-done");
        assertLedger(server, guest, LEFT_ALONE, 0);
        Vec3 stopped = position(server, guest);
        check(stopped.z > START.getZ() + 1.5 && stopped.z < FIRST_RISE && stopped.y == START.getY(),
                "server did not see movement followed by cancellation before the climb: " + stopped);
        check(barrelOpens(server, guest) == opens, "the cancelled path opened a barrel");
        assertRoute(server, original);
        System.out.println("STASHROUTE_QA_BARITONE_CANCEL_SERVER_PASS barrel=" + LEFT_ALONE
                + " guest=0 opens=0 intactRoute=true stopped=" + stopped);
        LoopbackSmoke.signal("baritone-cancel-verified");

        teleport(server, guest, START);
        LoopbackSmoke.signal("baritone-handoff-ready");
        await(ctx, "baritone-handoff-done");
        assertLedger(server, guest, LEFT_ALONE, 0);
        Vec3 handedOff = position(server, guest);
        check(BlockPos.containing(handedOff).equals(OTHER_GOAL),
                "the server did not see the guest complete the other route: " + handedOff);
        check(barrelOpens(server, guest) == opens, "taking over with another Baritone goal opened a barrel");
        assertRoute(server, original);
        System.out.println("STASHROUTE_QA_BARITONE_HANDOFF_SERVER_PASS barrel=" + LEFT_ALONE
                + " guest=0 opens=0 intactRoute=true arrived=" + handedOff);
        LoopbackSmoke.signal("baritone-handoff-verified");
    }

    static void guest(ClientGameTestContext ctx) throws IOException {
        var loader = FabricLoader.getInstance();
        var version = loader.getModContainer(UPSTREAM).orElseThrow().getMetadata().getVersion().getFriendlyString();
        check("1.19.0".equals(version), "expected official Fabric baritone 1.19.0, got " + version);
        await(ctx, "baritone-stock-ready");
        at(ctx, NEAR);
        VanillaSmoke.classify(ctx, BARREL, 3, WITHDRAW);
        createWarehouse(ctx);
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(2);
            mc.options.broadcastOptions();
        });
        LoopbackSmoke.signal("baritone-stock-cached");
        await(ctx, "baritone-route-ready");
        ctx.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD) && mc.player != null
                && mc.player.blockPosition().equals(FAR_START) && mc.player.onGround() && idleMenu(mc), 300);
        for (int tick = 0; tick < 120 && !ctx.computeOnClient(BaritoneSmoke::isolatedStart); tick++) ctx.waitTick();
        check(ctx.computeOnClient(BaritoneSmoke::isolatedStart), ctx.computeOnClient(mc ->
                "fixture expected a loaded start and unloaded target: feet=" + mc.player.position()
                        + " startLoaded=" + chunkLoaded(mc, FAR_START)
                        + " targetLoaded=" + barrelChunkLoaded(mc) + " clientView=" + mc.options.renderDistance().get()));
        check(ctx.computeOnClient(mc -> mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(BARREL)) > 100),
                "expected a cached target at least 100 blocks from the client's starting position");
        System.out.println("STASHROUTE_QA_BARITONE_FAR_FIXTURE targetLoaded=false start=" + FAR_START + " target=" + BARREL);

        var probe = ctx.computeOnClient(mc -> BaritoneProbe.open());
        var original = ctx.computeOnClient(mc -> probe.settings());
        boolean renderGoal = ctx.computeOnClient(mc -> probe.flag("renderGoal"));
        Path settingsFile = ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("baritone/settings.txt"));
        ctx.runOnClient(mc -> probe.save());
        var savedBeforeWalk = Files.readAllLines(settingsFile);
        var traffic = ctx.computeOnClient(mc -> Traffic.attach(mc.getConnection().getConnection(), mc.player.position()));
        try {
            start(ctx, WITHDRAW);
            check(ctx.computeOnClient(mc -> !barrelChunkLoaded(mc)),
                    "target chunk became loaded before the remote navigation had a chance to start");
            awaitNativeGoto(ctx, probe, traffic);
            LoopbackSmoke.until(ctx, () -> {
                check(traffic.invalidUses.get() == 0, "a remote or wrong block interaction was sent");
                return ctx.computeOnClient(mc -> VanillaSmoke.chestIron(mc.player.getInventory()) == WITHDRAW);
            }, "no confirmed withdrawal from the far cached barrel");
            ctx.waitFor(mc -> idleMenu(mc) && !probe.pathing() && probe.settings().equals(original), 100);
            check(traffic.uses.get() == 1 && traffic.clicks.get() > 0 && traffic.invalidUses.get() == 0,
                    "expected exactly one in-range block use at the barrel and real slot clicks");
            System.out.println("STASHROUTE_QA_BARITONE_PASS mod=" + UPSTREAM + "@" + version
                    + " nativeGoto=true targetWasUnloaded=true confirmed=" + WITHDRAW + " uses=1 remoteUses=0 settingsRestored=true");
            LoopbackSmoke.signal("baritone-route-done");
            await(ctx, "baritone-route-verified");

            await(ctx, "baritone-cancel-stock-ready");
            at(ctx, NEAR);
            VanillaSmoke.classify(ctx, BARREL, 3, LEFT_ALONE);
            LoopbackSmoke.signal("baritone-cancel-stock-cached");
            await(ctx, "baritone-cancel-ready");
            at(ctx, START);
            int uses = traffic.uses.get();
            int clicks = traffic.clicks.get();
            start(ctx, LEFT_ALONE);
            ctx.waitFor(mc -> mc.player.getZ() >= START.getZ() + 2.5 && mc.player.getZ() < FIRST_RISE - 1
                    && mc.player.getDeltaMovement().z > .025 && idleMenu(mc) && probe.pathing(), 160);
            check(ctx.computeOnClient(mc -> !probe.flag("allowBreak") && !probe.flag("allowPlace")),
                    "active StashRoute Baritone path did not disable breaking and placement");
            ctx.runOnClient(mc -> {
                check(probe.pathing() && !probe.flag("allowBreak"), "test save must happen during the owned walk");
                probe.setFlag("renderGoal", !renderGoal);
                probe.save();
            });
            check(withoutRenderGoal(Files.readAllLines(settingsFile)).equals(withoutRenderGoal(savedBeforeWalk)),
                    "saved Baritone settings were contaminated by walking-only overrides");
            ctx.getInput().pressKey(GLFW.GLFW_KEY_F8);
            ctx.waitFor(mc -> idleMenu(mc) && !probe.pathing() && probe.settings().equals(original), 100);
            ctx.waitTicks(10); // Let vanilla decelerate after Baritone releases input.
            var savedAfterWalk = Files.readAllLines(settingsFile);
            check(withoutRenderGoal(savedAfterWalk).equals(withoutRenderGoal(savedBeforeWalk))
                    && savedAfterWalk.stream().anyMatch(s -> s.equalsIgnoreCase("renderGoal " + !renderGoal)),
                    "user-requested Baritone save did not persist its unrelated change alone");
            System.out.println("STASHROUTE_QA_BARITONE_SETTINGS_PASS unrelatedChangeSaved=true walkingOverridesSaved=false");
            Vec3 stopped = ctx.computeOnClient(mc -> mc.player.position());
            for (int tick = 0; tick < 60; tick++) {
                ctx.waitTick();
                check(ctx.computeOnClient(mc -> idleMenu(mc) && !probe.pathing() && probe.settings().equals(original)
                        && mc.player.position().distanceToSqr(stopped) < .04
                        && VanillaSmoke.chestIron(mc.player.getInventory()) == 0),
                        "movement, menu, inventory, or Baritone settings changed after F8");
            }
            check(traffic.uses.get() == uses && traffic.clicks.get() == clicks,
                    "the cancelled route sent a block/item use or slot-click packet");
            System.out.println("STASHROUTE_QA_BARITONE_CANCEL_PASS movingAtF8=true uses=0 clicks=0 settingsRestored=true");
            LoopbackSmoke.signal("baritone-cancel-done");
            await(ctx, "baritone-cancel-verified");

            await(ctx, "baritone-handoff-ready");
            at(ctx, START);
            start(ctx, LEFT_ALONE);
            ctx.waitFor(mc -> mc.player.getZ() >= START.getZ() + 2.5 && mc.player.getZ() < FIRST_RISE - 1
                    && mc.player.getDeltaMovement().z > .025 && idleMenu(mc) && probe.pathing(), 160);
            ctx.runOnClient(mc -> probe.requestOtherGoal(OTHER_GOAL));
            ctx.waitFor(mc -> probe.settings().equals(original) && probe.pathing(), 100);
            ctx.waitFor(mc -> mc.player.blockPosition().equals(OTHER_GOAL) && !probe.pathing() && idleMenu(mc), 140);
            ctx.waitTicks(10);
            check(ctx.computeOnClient(mc -> mc.player.blockPosition().equals(OTHER_GOAL)
                            && VanillaSmoke.chestIron(mc.player.getInventory()) == 0 && probe.settings().equals(original))
                    && traffic.uses.get() == uses && traffic.clicks.get() == clicks,
                    "another Baritone goal was interrupted, inherited settings, or triggered StashRoute traffic");
            System.out.println("STASHROUTE_QA_BARITONE_HANDOFF_PASS otherGoalReached=true uses=0 clicks=0 settingsRestored=true");
            LoopbackSmoke.signal("baritone-handoff-done");
            await(ctx, "baritone-handoff-verified");
        } finally {
            traffic.channel.pipeline().remove(traffic);
        }
    }

    private static void fixture(TestServerContext server) {
        server.runCommand(OVERWORLD + "forceload add 8 -96 8 31");
        server.runOnServer(s -> {
            for (int chunkZ = -6; chunkZ <= 1; chunkZ++) s.overworld().getChunk(0, chunkZ);
        });
        server.runCommand(OVERWORLD + "fill 0 106 -96 15 122 15 minecraft:air");
        server.runCommand(OVERWORLD + "fill 0 106 16 15 122 31 minecraft:air");
        server.runCommand(OVERWORLD + "fill 5 109 -96 11 109 30 minecraft:stone");
        for (int i = 0; i < 4; i++) {
            int y = START.getY() + i;
            int z = FIRST_RISE + i * 2;
            server.runCommand(OVERWORLD + "fill 5 %d %d 11 %d 30 minecraft:stone".formatted(y, z, y));
        }
        server.runCommand(OVERWORLD + "setblock 8 114 27 minecraft:barrel[facing=north,open=false]");
    }

    private static List<BlockState> route(Level level) {
        check(level.getBlockState(BARREL).is(Blocks.BARREL), "the route barrel was replaced");
        var blocks = new ArrayList<BlockState>();
        for (int x = 4; x <= 12; x++) for (int y = 108; y <= 118; y++) for (int z = -96; z <= 31; z++) {
            BlockPos pos = new BlockPos(x, y, z);
            // The barrel's normal OPEN block state is not a modification to the route.
            if (!pos.equals(BARREL)) blocks.add(level.getBlockState(pos));
        }
        return blocks;
    }

    private static void assertRoute(TestServerContext server, List<BlockState> original) {
        check(original.equals(server.computeOnServer(s -> route(s.overworld()))),
                "the walking route's blocks changed (including floor, step, landing, or surrounding air)");
    }

    private static void refill(TestServerContext server, String guest, int count) {
        server.runCommand("clear " + guest);
        server.runCommand(OVERWORLD + "item replace block 8 114 27 container.0 with minecraft:iron_ingot " + count);
    }

    private static void teleport(TestServerContext server, String guest, BlockPos pos) {
        server.runCommand(OVERWORLD + "tp %s %s %d %s 0 0".formatted(guest,
                pos.getX() + .5, pos.getY(), pos.getZ() + .5));
    }

    private static void assertLedger(TestServerContext server, String guest, int stock, int inventory) {
        server.waitFor(s -> {
            var player = s.getPlayerList().getPlayerByName(guest);
            return player != null && s.overworld().getBlockEntity(BARREL) instanceof Container barrel
                    && VanillaSmoke.chestIron(barrel) == stock && VanillaSmoke.chestIron(player.getInventory()) == inventory
                    && player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty();
        }, 100);
    }

    private static Vec3 position(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).position());
    }

    private static int barrelOpens(TestServerContext server, String guest) {
        return server.computeOnServer(s -> s.getPlayerList().getPlayerByName(guest).getStats()
                .getValue(Stats.CUSTOM, Stats.OPEN_BARREL));
    }

    private static void at(ClientGameTestContext ctx, BlockPos pos) {
        ctx.waitFor(mc -> mc.level != null && mc.level.dimension().equals(Level.OVERWORLD) && mc.player != null
                && mc.player.blockPosition().equals(pos) && mc.player.onGround() && idleMenu(mc)
                && chunkLoaded(mc, pos) && barrelChunkLoaded(mc)
                && mc.level.getBlockState(BARREL).is(Blocks.BARREL)
                && VanillaSmoke.chestIron(mc.player.getInventory()) == 0, 300);
    }

    private static boolean isolatedStart(Minecraft mc) {
        return chunkLoaded(mc, FAR_START) && !barrelChunkLoaded(mc);
    }

    private static boolean barrelChunkLoaded(Minecraft mc) {
        return chunkLoaded(mc, BARREL);
    }

    private static boolean chunkLoaded(Minecraft mc, BlockPos pos) {
        // In 26.2 ClientLevel.hasChunk always returns true, even for an unloaded chunk.
        return mc.level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false) != null;
    }

    private static void createWarehouse(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(GLFW.GLFW_KEY_F9);
        VanillaSmoke.clickButton(ctx, "stashroute.region.new");
        ctx.runOnClient(mc -> {
            var fields = mc.gui.screen().children().stream().filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast).toList();
            check(fields.size() == 5, "expected warehouse name and four coordinate inputs");
            var values = List.of("QA long aisle", "0", "-96", "15", "31");
            for (int i = 0; i < fields.size(); i++) fields.get(i).setValue(values.get(i));
        });
        VanillaSmoke.clickButton(ctx, "stashroute.region.save");
        VanillaSmoke.clickButtonMatching(ctx, b -> b.getMessage().getString().startsWith("QA long aisle"), "saved QA warehouse region");
        VanillaSmoke.closeToWorld(ctx);
    }

    private static void awaitNativeGoto(ClientGameTestContext ctx, BaritoneProbe probe, Traffic traffic) {
        for (int tick = 0; tick < 100; tick++) {
            check(traffic.uses.get() == 0 && traffic.clicks.get() == 0,
                    "the queue sent a block/item use or slot click while still outside the target chunk");
            if (ctx.computeOnClient(mc -> !barrelChunkLoaded(mc) && probe.hasFarGoal(BARREL))) return;
            ctx.waitTick();
        }
        throw new AssertionError("cached barrel was visible in the selected warehouse, but the real Baritone CustomGoalProcess did not receive the far X/Z goal while its chunk was unloaded");
    }

    private static boolean idleMenu(Minecraft mc) {
        return mc.gui.screen() == null && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.containerMenu.getCarried().isEmpty();
    }

    private static void start(ClientGameTestContext ctx, int expected) {
        String max = VanillaSmoke.selectStockMaximum(ctx);
        check(Integer.toString(expected).equals(max), "expected warehouse maximum " + expected + ", got " + max);
        VanillaSmoke.clickButton(ctx, "stashroute.panel.apply");
        VanillaSmoke.clickButton(ctx, "stashroute.panel.start");
    }

    private static void await(ClientGameTestContext ctx, String state) {
        LoopbackSmoke.until(ctx, () -> LoopbackSmoke.signalled(state), "Baritone handshake timed out: " + state);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static List<String> withoutRenderGoal(List<String> lines) {
        return lines.stream().filter(s -> !s.regionMatches(true, 0, "renderGoal ", 0, "renderGoal ".length()))
                .sorted().toList();
    }

    // Optional at QA compile time; test save requests use Baritone's actual API.
    record BaritoneProbe(Object config, Object behavior, Method isPathing, Method saveSettings,
                                 Object customGoal, Method setGoalAndPath, Method getGoal, Method isInGoal,
                                 java.lang.reflect.Constructor<?> goalBlock) {
        static BaritoneProbe open() {
            try {
                Class<?> api = Class.forName("baritone.api.BaritoneAPI");
                Object provider = api.getMethod("getProvider").invoke(null);
                Object primary = Class.forName("baritone.api.IBaritoneProvider")
                        .getMethod("getPrimaryBaritone").invoke(provider);
                Class<?> baritone = Class.forName("baritone.api.IBaritone");
                Class<?> goal = Class.forName("baritone.api.pathing.goals.Goal");
                Object behavior = baritone.getMethod("getPathingBehavior").invoke(primary);
                Object customGoal = baritone.getMethod("getCustomGoalProcess").invoke(primary);
                Object config = api.getMethod("getSettings").invoke(null);
                Class<?> custom = Class.forName("baritone.api.process.ICustomGoalProcess");
                return new BaritoneProbe(config, behavior,
                        Class.forName("baritone.api.behavior.IPathingBehavior").getMethod("isPathing"),
                        Class.forName("baritone.api.utils.SettingsUtil").getMethod("save", config.getClass()),
                        customGoal, custom.getMethod("setGoalAndPath", goal), custom.getMethod("getGoal"),
                        goal.getMethod("isInGoal", int.class, int.class, int.class),
                        Class.forName("baritone.api.pathing.goals.GoalBlock").getConstructor(int.class, int.class, int.class));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the staged Baritone path diagnostic API is unavailable", e);
            }
        }

        boolean hasFarGoal(BlockPos pos) {
            try {
                Object goal = getGoal.invoke(customGoal);
                return goal != null && (boolean) isInGoal.invoke(goal, pos.getX(), pos.getY(), pos.getZ())
                        && (boolean) isInGoal.invoke(goal, pos.getX(), pos.getY() + 16, pos.getZ())
                        && !(boolean) isInGoal.invoke(goal, pos.getX() + 16, pos.getY(), pos.getZ());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not inspect the real Baritone custom goal", e);
            }
        }

        boolean pathing() {
            try {
                return (Boolean) isPathing.invoke(behavior);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not read Baritone path state", e);
            }
        }

        List<Boolean> settings() {
            return List.of(flag("allowBreak"), flag("allowPlace"), flag("allowSprint"), flag("allowInventory"),
                    flag("allowParkour"), flag("allowParkourPlace"));
        }

        void requestOtherGoal(BlockPos pos) {
            try {
                setGoalAndPath.invoke(customGoal, goalBlock.newInstance(pos.getX(), pos.getY(), pos.getZ()));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not start a separate Baritone goal", e);
            }
        }

        void save() {
            try {
                saveSettings.invoke(null, config);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not request a real Baritone settings save", e);
            }
        }

        void setFlag(String name, boolean value) {
            try {
                var field = config.getClass().getField(name);
                field.getType().getField("value").set(field.get(config), value);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not change Baritone setting " + name, e);
            }
        }

        boolean flag(String name) {
            try {
                var field = config.getClass().getField(name);
                return (Boolean) field.getType().getField("value").get(field.get(config));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not read Baritone setting " + name, e);
            }
        }
    }

    // Passive wire-side evidence: unlike unchanged stock, this also rules out rejected clicks.
    private static final class Traffic extends ChannelOutboundHandlerAdapter {
        private final Channel channel;
        private final AtomicInteger uses = new AtomicInteger();
        private final AtomicInteger clicks = new AtomicInteger();
        private final AtomicInteger invalidUses = new AtomicInteger();
        private Vec3 lastPosition; // Netty event-loop only once attached.

        private Traffic(Channel channel, Vec3 initialPosition) {
            this.channel = channel;
            this.lastPosition = initialPosition;
        }

        static Traffic attach(Connection connection, Vec3 initialPosition) {
            try {
                for (var field : Connection.class.getDeclaredFields()) {
                    if (field.getType() != Channel.class) continue;
                    field.setAccessible(true);
                    Channel channel = (Channel) field.get(connection);
                    check(channel != null && channel.isActive(), "missing active private TCP channel");
                    var traffic = new Traffic(channel, initialPosition);
                    channel.pipeline().addLast(traffic);
                    return traffic;
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not observe the private TCP channel", e);
            }
            throw new AssertionError("Minecraft Connection did not expose the expected Netty channel field");
        }

        @Override public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
            if (message instanceof ServerboundMovePlayerPacket move && move.hasPosition()) {
                lastPosition = new Vec3(move.getX(lastPosition.x), move.getY(lastPosition.y), move.getZ(lastPosition.z));
            }
            if (message instanceof ServerboundUseItemOnPacket block) {
                var hit = block.getHitResult();
                // Use movement already sent on the wire, with a small margin for client interpolation.
                if (!hit.getBlockPos().equals(BARREL) || lastPosition.add(0, 1.62, 0).distanceTo(hit.getLocation()) > 5) {
                    invalidUses.incrementAndGet();
                }
                uses.incrementAndGet();
            } else if (message instanceof ServerboundUseItemPacket) {
                invalidUses.incrementAndGet();
                uses.incrementAndGet();
            }
            if (message instanceof ServerboundContainerClickPacket) clicks.incrementAndGet();
            super.write(context, message, promise);
        }
    }
}

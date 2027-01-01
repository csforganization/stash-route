package dev.stashroute.qa;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Two client processes and a real TCP guest, without LAN advertisement or EULA mutation. */
final class LoopbackSmoke {
    private static final int PORT = 25569;
    private static final String ADDRESS = "127.0.0.1:" + PORT;
    private static final String GUEST = "StashRouteQA";
    private static final net.minecraft.core.BlockPos RECOVERY_BARREL = new net.minecraft.core.BlockPos(0, -59, 2);

    static void host(ClientGameTestContext context) {
        try (var world = context.worldBuilder().setUseConsistentSettings(true)
                .adjustSettings(ui -> ui.setSeed("2620262")).create()) {
            var server = world.getServer();
            context.runOnClient(mc -> mc.options.pauseOnLostFocus = false);
            VanillaSmoke.fixture(server);
            if (signalled("batch-resume")) {
                server.runCommand("setblock 2 -59 0 minecraft:crafting_table");
            }
            if (signalled("jei")) {
                for (int x : new int[] {0, 1}) {
                    server.runCommand("data merge block " + x + " -59 -2 {CustomName:{text:\"" + JeiSmoke.LONG_TITLE + "\"}}");
                }
            }
            server.runCommand("tp @a -2.5 -59 0.5 180 0");
            server.runOnServer(s -> {
                if (s.isDedicatedServer()) throw new AssertionError("expected the private integrated host");
                // Offline auth only for this owned, private test world; never publish to LAN.
                s.setUsesAuthentication(false);
                s.getConnection().startTcpServerListener(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), PORT);
            });
            Files.writeString(handshake("ready"), ADDRESS);
            until(context, () -> server.computeOnServer(s -> {
                var guest = s.getPlayerList().getPlayerByName(GUEST);
                return guest != null && guest.connection.getRemoteAddress() instanceof InetSocketAddress ip
                        && ip.getAddress() != null && ip.getAddress().isLoopbackAddress();
            }), "a real loopback TCP guest did not join");
            server.runCommand("clear " + GUEST);
            server.runCommand("gamemode survival " + GUEST);
            server.runCommand("tp " + GUEST + " 0.5 -59 0.5 180 0");
            until(context, () -> Files.isRegularFile(handshake("withdrawn")), "guest did not finish its GUI/menu assertions");
            int moved = Integer.parseInt(Files.readString(handshake("withdrawn")).strip());
            if (moved != 18 && moved != 24) throw new AssertionError("unexpected menu withdrawal: " + moved);
            server.waitFor(s -> {
                ServerPlayer guest = s.getPlayerList().getPlayerByName(GUEST);
                return guest != null && VanillaSmoke.chestIron(guest.getInventory()) == moved
                        && VanillaSmoke.stock(s) == 42 - moved;
            }, 100);
            System.out.println("STASHROUTE_QA_LOOPBACK_SERVER_PASS address=" + ADDRESS + " guest=" + GUEST
                    + " hostHasStashRoute=false serverConfirmed=" + moved);
            Files.writeString(handshake("verified"), "yes");
            if (signalled("large-barrel")) {
                until(context, () -> signalled("large-barrel-recovery"), "guest did not prepare the cached pair recovery probe");
                server.waitFor(s -> s.getPlayerList().getPlayerByName(GUEST) == null, 200);
                server.runCommand("item replace block 0 -59 -2 container.0 with minecraft:iron_ingot 13");
                server.runCommand("item replace block 1 -59 -2 container.0 with minecraft:air");
                server.runCommand("item replace block 0 -59 2 container.0 with minecraft:iron_ingot 7");
                signal("large-barrel-reconnect");
                server.waitFor(s -> s.getPlayerList().getPlayerByName(GUEST) != null, 200);
                server.runCommand("clear " + GUEST);
                server.runCommand("tp " + GUEST + " 0.5 -59 0.5 180 0");
                signal("large-barrel-start");
                until(context, () -> signalled("large-barrel-recovered"), "guest did not complete recovery and scan");
                if (!server.computeOnServer(s -> VanillaSmoke.stock(s) == 13
                        && VanillaSmoke.chestIron((net.minecraft.world.Container) s.overworld().getBlockEntity(RECOVERY_BARREL)) == 7
                        && VanillaSmoke.chestIron(s.getPlayerList().getPlayerByName(GUEST).getInventory()) == 0)) {
                    throw new AssertionError("a read-only scan changed server stock");
                }
                server.runCommand("carpet largeBarrel false");
                signal("large-barrel-off");
                until(context, () -> signalled("large-barrel-done"), "guest did not confirm the two single barrels");
                System.out.println("STASHROUTE_QA_LARGE_BARREL_SERVER_PASS recoveredScan=2 unchangedStock=20");
            } else if (signalled("xaero")) {
                until(context, () -> signalled("map-finished"), "guest did not finish the map probe");
                if (!server.computeOnServer(s -> {
                    ServerPlayer guest = s.getPlayerList().getPlayerByName(GUEST);
                    return guest != null && VanillaSmoke.chestIron(guest.getInventory()) == moved
                            && VanillaSmoke.stock(s) == 42 - moved;
                })) throw new AssertionError("map editing changed authoritative warehouse stock");
                System.out.println("STASHROUTE_QA_XAERO_SERVER_PASS unchangedStock=" + (42 - moved));
                signal("map-verified");
            } else if (signalled("held-actions")) {
                HeldActionsSmoke.host(context, server, GUEST, 42 - moved);
            } else if (signalled("baritone")) {
                BaritoneSmoke.host(context, server, GUEST);
            } else if (signalled("jei")) {
                until(context, () -> signalled("jei-finished"), "guest did not finish the JEI probe");
                if (!server.computeOnServer(s -> VanillaSmoke.stock(s) == 42 - moved)) {
                    throw new AssertionError("opening the JEI-compatible controls changed the stock");
                }
                signal("jei-verified");
            } else if (signalled("category")) {
                CategorySmoke.host(context, server, GUEST);
            } else if (signalled("markers")) {
                MarkerSmoke.host(context, server, 42 - moved);
            } else if (signalled("preparation")) {
                PreparationSmoke.host(context, server, GUEST);
            } else if (signalled("preparation-absent")) {
                PreparationSmoke.hostAbsent(context, server, GUEST, moved);
            } else if (signalled("unlocked-crafting")) {
                UnlockedCraftingSmoke.host(context, server, GUEST);
            } else if (signalled("pack")) {
                PackSmoke.host(context, server, GUEST, 42 - moved);
            } else if (signalled("cookery")) {
                CookerySmoke.host(context, server, GUEST);
            } else if (signalled("subject") && !signalled("jecharacters") && !signalled("batch-resume")) {
                TransferSmoke.host(context, server, GUEST);
                TravelSmoke.host(context, server, GUEST);
            }
            until(context, () -> server.computeOnServer(s -> s.getPlayerList().getPlayerByName(GUEST) == null),
                    "guest did not disconnect cleanly");
        } catch (IOException e) {
            throw new AssertionError("isolated loopback host failed", e);
        }
    }

    private static void connect(ClientGameTestContext context) {
        context.runOnClient(mc -> ConnectScreen.startConnecting(new TitleScreen(), mc,
                ServerAddress.parseString(ADDRESS), new ServerData("StashRoute QA", ADDRESS, ServerData.Type.OTHER),
                false, null));
    }

    static void guest(ClientGameTestContext context, boolean withMod) {
        connect(context);
        int moved = VanillaSmoke.exercise(context, withMod);
        if (!context.computeOnClient(mc -> mc.getSingleplayerServer() == null && mc.getConnection() != null
                && !mc.getConnection().getConnection().isMemoryConnection())) {
            throw new AssertionError("guest must use Minecraft's remote TCP connection path");
        }
        try {
            var result = handshake("withdrawn");
            var temporary = result.resolveSibling("withdrawn.tmp");
            Files.writeString(temporary, Integer.toString(moved));
            Files.move(temporary, result);
            until(context, () -> Files.isRegularFile(handshake("verified")), "host did not confirm the guest's transfer");
            if (signalled("large-barrel")) {
                VanillaSmoke.closeToWorld(context);
                VanillaSmoke.classify(context, RECOVERY_BARREL, 6, 0);
                signal("large-barrel-recovery");
                disconnect(context);
                until(context, () -> signalled("large-barrel-reconnect"), "host did not prepare the changed stock");
                connect(context);
                until(context, () -> signalled("large-barrel-start") && signalled("large-barrel-rule-omitted"),
                        "could not establish a login with a missing largeBarrel rule");
                context.waitFor(mc -> mc.player != null && mc.player.blockPosition().equals(VanillaSmoke.SPAWN)
                        && mc.gui.screen() == null, 200);
                VanillaSmoke.openStorage(context, VanillaSmoke.RIGHT, 6, 13);
                // Full contents establish the recovered binding. The button updates on the next screen tick.
                context.waitFor(mc -> VanillaSmoke.findButton(mc,
                        button -> VanillaSmoke.labelIs(button, "stashroute.classify.button")) != null, 40);
                VanillaSmoke.closeToWorld(context);
                if (!"13".equals(VanillaSmoke.selectStockMaximum(context))) {
                    throw new AssertionError("manual reopen did not refresh the stored pair without reclassifying it");
                }
                VanillaSmoke.closeToWorld(context);
                VanillaSmoke.openWarehouse(context);
                VanillaSmoke.clickButton(context, "stashroute.panel.cache_menu");
                context.runOnClient(mc -> TransferClickProbe.begin());
                VanillaSmoke.clickButton(context, "stashroute.panel.scan_all");
                until(context, () -> scanFinished(2), "the recovered warehouse did not scan both pairs");
                if (!new TransferClickProbe.Counts(0, 0, 0).equals(context.computeOnClient(mc -> TransferClickProbe.end()))) {
                    throw new AssertionError("read-only scanning sent a container click packet");
                }
                if (!"20".equals(VanillaSmoke.selectStockMaximum(context))) {
                    throw new AssertionError("scan did not refresh the second large barrel's stock");
                }
                VanillaSmoke.closeToWorld(context);
                MarkerSmoke.verifyRecoveredUndo(context);
                VanillaSmoke.openStorage(context, new net.minecraft.core.BlockPos(-1, -59, -2), 6, 0);
                context.waitTick();
                if (context.computeOnClient(mc -> VanillaSmoke.findButton(mc,
                        button -> VanillaSmoke.labelIs(button, "stashroute.classify.button")) != null)) {
                    throw new AssertionError("recovery accepted an unclassified six-row barrel as a new pair");
                }
                VanillaSmoke.closeToWorld(context);
                signal("large-barrel-recovered");
                until(context, () -> signalled("large-barrel-off"), "host did not disable largeBarrel");
                VanillaSmoke.classify(context, VanillaSmoke.LEFT, 3, 0);
                VanillaSmoke.classify(context, VanillaSmoke.RIGHT, 3, 13);
                if (!"13".equals(VanillaSmoke.selectStockMaximum(context))) {
                    throw new AssertionError("the former 54-slot snapshot remained after rule disable");
                }
                VanillaSmoke.closeToWorld(context);
                signal("large-barrel-done");
                System.out.println("STASHROUTE_QA_LARGE_BARREL_CLIENT_PASS paired=42 manualRecovery=13 scannedPairs=2 scannedStock=20 singles=13");
            } else if (signalled("xaero")) {
                VanillaSmoke.closeToWorld(context);
                XaeroSmoke.exercise(context);
                signal("map-finished");
                until(context, () -> signalled("map-verified"), "host did not verify map stock");
            } else if (signalled("held-actions")) {
                VanillaSmoke.closeToWorld(context);
                HeldActionsSmoke.guest(context);
            } else if (signalled("baritone")) {
                VanillaSmoke.closeToWorld(context);
                signal("baritone-base-menu-closed");
                BaritoneSmoke.guest(context);
            } else if (signalled("jei")) {
                VanillaSmoke.closeToWorld(context);
                JeiSmoke.exercise(context);
                signal("jei-finished");
                until(context, () -> signalled("jei-verified"), "host did not verify the JEI probe stock");
            } else if (signalled("category")) {
                CategorySmoke.guest(context);
            } else if (signalled("markers")) {
                MarkerSmoke.guest(context, 42 - moved);
            } else if (signalled("preparation")) {
                PreparationSmoke.guest(context);
            } else if (signalled("preparation-absent")) {
                PreparationSmoke.guestAbsent(context, moved);
            } else if (signalled("unlocked-crafting")) {
                UnlockedCraftingSmoke.guest(context);
            } else if (signalled("pack")) {
                PackSmoke.guest(context);
            } else if (signalled("cookery")) {
                CookerySmoke.guest(context);
            } else if (signalled("batch-resume")) {
                VanillaSmoke.closeToWorld(context);
                MarkerSmoke.exerciseBatchResume(context, 42 - moved);
                MarkerSmoke.exerciseBatchArea(context, 42 - moved);
            } else if (signalled("jecharacters")) {
                VanillaSmoke.closeToWorld(context);
                context.runOnClient(mc -> checkPinyin());
            } else if (withMod) {
                TransferSmoke.guest(context);
                TravelSmoke.guest(context);
            }
        } catch (IOException e) {
            throw new AssertionError("isolated loopback guest failed", e);
        }
        disconnect(context);
        BaritoneSmoke.closeGuestExecutor();
        System.out.println("STASHROUTE_QA_LOOPBACK_CLIENT_PASS address=" + ADDRESS + " rows=6 total=42 moved=" + moved);
    }

    private static void disconnect(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            mc.level.disconnect(Component.literal("StashRoute QA complete"));
            mc.disconnectWithSavingScreen();
        });
        context.waitFor(mc -> mc.level == null && mc.getConnection() == null, 100);
        context.setScreen(TitleScreen::new);
    }

    private static boolean scanFinished(int count) {
        try (var lines = Files.lines(Path.of("logs/latest.log"))) {
            return lines.anyMatch(line -> line.contains("Cache scan: " + count + " scanned, 0 failed, 0 unfinished"));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void checkPinyin() {
        var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
        String version = loader.getModContainer("jecharacters").orElseThrow().getMetadata().getVersion().getFriendlyString();
        if (!version.equals("4.6.9") || loader.isModLoaded("jei")) {
            throw new AssertionError("expected JECharacters 4.6.9 without JEI (got " + version + ")");
        }
        try {
            Class<?> type = Class.forName("dev.stashroute.client.SearchQuery");
            var constructor = type.getConstructor(String.class);
            var matches = type.getMethod("matches", String.class, String[].class);
            for (String term : new String[] {"tie ding", "tieding", "td", "铁锭", "minecraft: td"}) {
                var query = constructor.newInstance(term);
                if (!(boolean) matches.invoke(query, "minecraft:iron_ingot", new String[] {"铁锭"})
                        || (boolean) matches.invoke(query, "minecraft:gold_ingot", new String[] {"金锭"})) {
                    throw new AssertionError("Unexpected pinyin search result for " + term);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Could not call StashRoute's actual search matcher", e);
        }
        System.out.println("STASHROUTE_QA_JECHARACTERS_PASS version=" + version + " jei=false");
    }

    private static Path handshake(String filename) {
        return Path.of(System.getenv("QA_LOOPBACK_DIR"), filename);
    }

    static void signal(String state) throws IOException {
        Files.createFile(handshake(state));
    }

    static boolean signalled(String state) {
        return Files.isRegularFile(handshake(state));
    }

    static void until(ClientGameTestContext context, java.util.function.BooleanSupplier predicate, String failure) {
        until(context, predicate, failure, 55);
    }

    static void until(ClientGameTestContext context, java.util.function.BooleanSupplier predicate, String failure, int seconds) {
        long deadline = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        while (!predicate.getAsBoolean()) {
            if (System.nanoTime() - deadline >= 0) throw new AssertionError(failure);
            context.waitTick();
            // Fabric may advance ticks faster than wall time. Give the other JVM time to start.
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure, e);
            }
        }
    }
}

package dev.stashroute.client;

import dev.stashroute.map.RegionScreen;
import dev.stashroute.map.XaeroBridge;
import dev.stashroute.marker.ClassifiedMarkers;
import dev.stashroute.marker.ContainerHud;
import dev.stashroute.mixin.ContainerScreenLayoutAccessor;
import dev.stashroute.mixin.RecipeScreenLayoutAccessor;
import dev.stashroute.navigation.BaritoneWalker;
import dev.stashroute.panel.PanelContext;
import dev.stashroute.panel.PackRequest;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.panel.WarehouseScreen;
import dev.stashroute.panel.WarehouseScope;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.WarehouseStore;
import dev.stashroute.transfer.RegionScan;
import dev.stashroute.transfer.PackWorkflow;
import dev.stashroute.transfer.PortableShulker;
import dev.stashroute.transfer.TransferController;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.HashedStack;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.glfw.GLFW;

/** Wires live Fabric events to four client-only modules. The network remains vanilla. */
public final class StashRouteClient implements ClientModInitializer {
    private static final System.Logger LOGGER = System.getLogger("StashRoute/categories");
    private static StashRouteClient instance;
    private Minecraft client;
    private WarehouseSession session;
    private BatchClassificationClient batch;
    private BaritoneWalker baritone;
    private TransferController transfer;
    private PortableShulker portable;
    private PackWorkflow packing;
    private XaeroBridge maps;
    private KeyMapping cancelKey, regionKey;
    private Set<ContainerKey> startedKeys = Set.of();
    private Region startedRegion;
    private CreativeCategoryCatalog transferCategories = CreativeCategoryCatalog.EMPTY;
    private TransferController.Status displayed;
    private WarehouseStore.Bucket persistenceWarning;
    private long tick;

    @Override public void onInitializeClient() {
        client = Minecraft.getInstance();
        StackEquivalence.useRegistries(() -> client.level == null ? null : client.level.registryAccess());
        session = new WarehouseSession(client, new WarehouseStore(FabricLoader.getInstance().getConfigDir().resolve("stashroute")));
        baritone = new BaritoneWalker();
        transfer = new TransferController(client, new TransferController.Access() {
            @Override public TransferController.Scope scope() { return transferScope(); }
            @Override public Rule.CategoryMembership categoryMembership() { return transferCategories; }
            @Override public Optional<ContainerKey> menuKey(AbstractContainerMenu menu) { return session.menus.menuKey(menu); }
            @Override public boolean hasAuthoritativeSnapshot(AbstractContainerMenu menu) {
                return session.menus.authoritativeSlots(menu).isPresent();
            }
            @Override public boolean canOpenAutomatically() { return session.menus.canOpenAutomatically(); }
            // The packet send hook records the actual reach-checked vanilla use, including its sequence.
            @Override public void expectOpen(BlockPos clicked) { session.menus.forgetPendingOpen(); }
        }, baritone);
        portable = new PortableShulker(client);
        packing = new PackWorkflow(client, transfer, portable, this::transferScope, () -> transferCategories,
                () -> session.menus.canOpenAutomatically());
        maps = new XaeroBridge(() -> session.bucket, () -> session.level == null ? null : session.level.dimension());
        batch = new BatchClassificationClient(client, session, this::active, this::notify);
        ClassifiedMarkers.register(() -> session.bucket, () -> session.level, transfer::activeTarget, batch::selectedKeys);
        ContainerHud.register(() -> session.bucket, () -> session.level);
        cancelKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute.cancel", GLFW.GLFW_KEY_F8, KeyMapping.Category.INVENTORY));
        regionKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute.regions", GLFW.GLFW_KEY_F9, KeyMapping.Category.INVENTORY));
        instance = this;
        ScreenEvents.AFTER_INIT.register(this::afterInit);
        ClientTickEvents.START_CLIENT_TICK.register(game -> {
            while (cancelKey.consumeClick()) if (active()) cancelActive();
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(game -> {
            maps.close();
            cancelActive();
            transfer.disconnected();
            baritone.shutdown();
            if (session.bucket != null) session.bucket.flush();
        });
    }

    private void afterInit(Minecraft game, Screen screen, int w, int h) {
        if (maps.afterInit(game, screen, w, h)) {
            ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> maps.allowMouseClick(s, e.x(), e.y(), e.button()));
        }
        if (screen instanceof InventoryScreen inventory) {
            var open = Button.builder(text("stashroute.open"), b -> openWarehouse(inventory)).build();
            Runnable update = () -> {
                var recipes = (RecipeScreenLayoutAccessor) (Object) inventory;
                placeControl(inventory, open, w, h, 67);
                open.visible = !active() && (!recipes.stashroute$recipeBookCoversPanel()
                        || !recipes.stashroute$recipeBook().isVisible());
                open.active = open.visible && inventory.getMenu().getCarried().isEmpty();
            };
            update.run();
            Screens.getWidgets(screen).add(open);
            ScreenEvents.afterTick(screen).register(s -> update.run());
            ScreenEvents.beforeExtract(screen).register((s, g, x, y, delta) -> update.run());
        }
        if (screen instanceof ContainerScreen || screen instanceof ShulkerBoxScreen) {
            var vanilla = (AbstractContainerScreen<?>) screen;
            var classify = Button.builder(text("stashroute.classify.button"), b -> classify(vanilla)).build();
            var cancel = Button.builder(text("stashroute.cancel"), b -> cancelActive()).build();
            Runnable update = () -> {
                placeControl(vanilla, classify, w, h, 82);
                placeControl(vanilla, cancel, w, h, 82);
                cancel.visible = active();
                classify.visible = !cancel.visible && session.menus.menuKey(vanilla.getMenu()).isPresent();
                classify.active = classify.visible && vanilla.getMenu().getCarried().isEmpty();
            };
            update.run();
            Screens.getWidgets(screen).add(classify);
            Screens.getWidgets(screen).add(cancel);
            ScreenEvents.afterTick(screen).register(s -> update.run());
            ScreenEvents.beforeExtract(screen).register((s, g, x, y, delta) -> update.run());
            ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> !active() || cancel.isMouseOver(e.x(), e.y()));
            ScreenMouseEvents.allowMouseDrag(screen).register((s, e, dx, dy) -> !active());
            ScreenMouseEvents.allowMouseRelease(screen).register((s, e) -> !active() || cancel.isMouseOver(e.x(), e.y()));
        }
        ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> {
            if (!active()) return true;
            if (cancelKey.matches(e) || e.key() == GLFW.GLFW_KEY_ESCAPE || client.options.keyInventory.matches(e)) {
                cancelActive();
                return false;
            }
            // Do not allow swap/drop/hotbar clicks against an owned in-flight menu.
            return !(s instanceof AbstractContainerScreen<?>);
        });
    }

    private static void placeControl(AbstractContainerScreen<?> screen, Button button, int width, int height,
                                     int preferredWidth) {
        var panel = (ContainerScreenLayoutAccessor) screen;
        var bounds = ContainerControlsLayout.place(width, height, panel.stashroute$left(), panel.stashroute$top(),
                panel.stashroute$width(), preferredWidth,
                screen instanceof InventoryScreen ? -1 : panel.stashroute$playerLabelY());
        button.setRectangle(bounds.width(), bounds.height(), bounds.x(), bounds.y());
    }

    private void openWarehouse(InventoryScreen parent) {
        session.sync();
        var player = client.player;
        if (session.bucket == null || player == null || player.containerMenu != player.inventoryMenu || active()) return;
        if (!player.inventoryMenu.getCarried().isEmpty()) {
            notify(text("stashroute.clear_cursor"));
            return;
        }
        var data = new PanelContext(() -> session.bucket, () -> session.bucket, () -> session.activeRegion,
                id -> session.activeRegion = id, this::loaded);
        client.gui.setScreen(new WarehouseScreen(parent, data, this::start, panel -> batch.open(panel, activeCategories()),
                this::startScan, PortableShulker::installed, portable::available, this::portableUnavailable, this::startPack));
    }

    private void openRegions(Screen parent) {
        session.sync();
        var bucket = session.bucket;
        if (bucket != null && client.player != null && !active()) {
            client.gui.setScreen(new RegionScreen(parent, bucket, session.position(), () -> session.bucket == bucket));
        }
    }

    private void classify(AbstractContainerScreen<?> screen) {
        var menu = screen.getMenu();
        var bucket = session.bucket;
        ContainerKey key = session.menus.menuKey(menu).orElse(null);
        if (bucket == null || key == null || !menu.getCarried().isEmpty() || active()) return;
        client.gui.setScreen(new ClassificationScreen(screen, bucket, key,
                () -> session.bucket == bucket && client.player != null && client.player.containerMenu == menu
                        && client.level == session.level && session.menus.menuKey(menu).filter(key::equals).isPresent(),
                () -> {
                    batch.onManualRuleEdit(key);
                    session.menus.authoritativeSlots(menu).ifPresent(slots -> bucket.saveSnapshot(key, slots));
                },
                activeCategories()));
    }

    private CreativeCategoryCatalog activeCategories() {
        var listener = client.getConnection();
        if (!session.current(listener)) return CreativeCategoryCatalog.EMPTY;
        try {
            return CreativeCategoryCatalog.capture(listener);
        } catch (RuntimeException failure) {
            // Another mod can build creative tabs from data that is not available on this server.
            // Do not let a failed catalog admit items or prevent use of the existing rule modes.
            LOGGER.log(System.Logger.Level.WARNING, "Could not build the current creative categories", failure);
            return CreativeCategoryCatalog.EMPTY;
        }
    }

    private void start(List<TransferOrder> orders, Set<ContainerKey> keys) {
        if (active()) return;
        var bucket = session.bucket;
        if (bucket == null) return;
        var initial = WarehouseScope.resolve(session.position(), bucket.regions(), session.activeRegion);
        if (!initial.active()) return;
        startedKeys = Set.copyOf(keys);
        startedRegion = initial.region();
        transferCategories = bucket != null
                && orders.stream().anyMatch(order -> order.direction() == TransferOrder.Direction.DEPOSIT)
                && bucket.entries().entrySet().stream().anyMatch(e -> startedKeys.contains(e.getKey())
                        && e.getValue().rule().mode() == Rule.Mode.CATEGORY)
                ? activeCategories() : CreativeCategoryCatalog.EMPTY;
        if (transfer.start(orders)) {
            batch.suspendDraft();
            client.gui.setScreen(null);
        }
        else {
            startedKeys = Set.of();
            startedRegion = null;
            transferCategories = CreativeCategoryCatalog.EMPTY;
            notify(text("stashroute.start_refused"));
        }
    }

    private void startScan(RegionScan.Mode mode, Region region) {
        if (active()) return;
        var bucket = session.bucket;
        if (bucket == null || region == null || !region.equals(WarehouseScope.resolve(session.position(),
                bucket.regions(), session.activeRegion).region())) return;
        startedRegion = region;
        startedKeys = RegionScan.targets(region, bucket.entries(), mode);
        transferCategories = CreativeCategoryCatalog.EMPTY;
        if (transfer.startScan()) {
            batch.suspendDraft();
            client.gui.setScreen(null);
        } else {
            startedKeys = Set.of();
            startedRegion = null;
            notify(text("stashroute.scan.refused"));
        }
    }

    private Component portableUnavailable() {
        return text(portable.needsReconnect() ? "stashroute.reason.portable_reconnect" : "stashroute.pack.unsupported");
    }

    private void startPack(PackRequest request, Set<ContainerKey> keys) {
        if (active() || session.bucket == null) return;
        var selected = WarehouseScope.resolve(session.position(), session.bucket.regions(), session.activeRegion);
        if (!selected.active()) return;
        startedRegion = selected.region();
        startedKeys = Set.copyOf(keys);
        transferCategories = request.intoBox() ? CreativeCategoryCatalog.EMPTY : activeCategories();
        if (!packing.start(request)) {
            clearStarted();
            notify(text("stashroute.pack.refused"));
            return;
        }
        batch.suspendDraft();
        client.gui.setScreen(null);
    }

    private void clearStarted() {
        startedKeys = Set.of();
        startedRegion = null;
        transferCategories = CreativeCategoryCatalog.EMPTY;
    }

    private void cancelActive() {
        if (packing.active()) packing.cancel();
        else transfer.cancel();
    }

    private boolean loaded(ContainerKey key) {
        return session.level != null && ContainerResolver.allChunksLoaded(session.level, key);
    }

    private TransferController.Scope transferScope() {
        var bucket = session.bucket;
        if (bucket == null || session.level != client.level || client.player == null) return null;
        var regions = bucket.regions();
        if (startedRegion == null) {
            var current = WarehouseScope.resolve(session.position(), regions, session.activeRegion);
            if (current.mode() != WarehouseScope.Mode.LOADED) return null;
            Set<ContainerKey> eligible = new java.util.HashSet<>();
            for (var key : startedKeys) {
                if (current.allows(key, this::loaded)) eligible.add(key);
            }
            return new TransferController.Scope(bucket, WarehouseScope.Mode.LOADED, eligible);
        }
        if (!regions.contains(startedRegion)) return null;
        return new TransferController.Scope(bucket, startedRegion, startedKeys);
    }

    private void tick(Minecraft game) {
        tick++;
        session.sync();
        session.tick(tick);
        maps.tick();
        if (persistenceWarning != session.bucket && session.bucket != null && session.bucket.persistenceFailed()) {
            persistenceWarning = session.bucket;
            notify(text("stashroute.persistence_warning"));
        }
        while (regionKey.consumeClick()) if (client.gui.screen() == null) openRegions(null);
        transfer.tick();
        portable.tick();
        packing.tick();
        batch.tick();
        baritone.cleanup(game);
        report();
    }

    private boolean active() { return packing.active() || transfer.status().active(); }

    private void report() {
        var status = transfer.status();
        var packed = packing.takeSummary();
        if (packed != null) {
            clearStarted();
            displayed = status;
            notify(Component.translatable("stashroute.pack.result", packed.moved(), packed.requested(),
                    localized("reason", packed.reason())));
            if (packed.staged() > 0) notify(Component.translatable("stashroute.pack.staged", packed.staged()));
            if (status.manualRecovery() || portable.manualRecovery()) notify(text("stashroute.recovery"));
            return;
        }
        if (packing.active()) {
            if (tick % 10 == 0) client.gui.hud.setOverlayMessage(Component.translatable("stashroute.pack.progress",
                    packing.moved(), packing.requested(), cancelKey.getTranslatedKeyMessage()), false);
            return;
        }
        var scan = transfer.scanStatus().orElse(null);
        if (status.active()) {
            if (!status.equals(displayed) || tick % 20 == 0) {
                client.gui.hud.setOverlayMessage(scan == null
                        ? Component.translatable("stashroute.progress", status.orderIndex(), status.orderCount(), status.confirmed(),
                                status.requested(), localized("phase", status.phase()), cancelKey.getTranslatedKeyMessage())
                        : Component.translatable("stashroute.scan.progress", scan.scanned(), scan.total(), scan.failed(),
                                localized("phase", status.phase()), cancelKey.getTranslatedKeyMessage()), false);
            }
        } else if (status.phase() == TransferController.Phase.FINISHED && !status.equals(displayed)) {
            startedKeys = Set.of();
            startedRegion = null;
            transferCategories = CreativeCategoryCatalog.EMPTY;
            if (scan != null) {
                if (session.bucket != null && scan.scanned() > 0) session.bucket.requestFlush();
                for (var failure : scan.failures()) {
                    var pos = failure.key().first();
                    client.gui.hud.getChat().addClientSystemMessage(Component.translatable("stashroute.scan.failure",
                            pos.getX(), pos.getY(), pos.getZ(), localized("reason", failure.reason())));
                }
                notify(Component.translatable("stashroute.scan.result", scan.scanned(), scan.failed(), scan.remaining(),
                        localized("reason", status.reason())));
                displayed = status;
                return;
            }
            notify(Component.translatable("stashroute.result", localized("reason", status.reason())));
            for (var result : transfer.results()) {
                var order = result.order();
                notify(Component.translatable("stashroute.result_order", localized("direction", order.direction()), order.item().getHoverName(),
                        result.confirmed(), order.amount(), localized("reason", result.reason())));
            }
            if (status.manualRecovery()) notify(text("stashroute.recovery"));
        }
        displayed = status;
    }

    private void notify(Component line) {
        client.gui.hud.getChat().addClientSystemMessage(line);
        client.gui.hud.setOverlayMessage(line, false);
    }

    private static Component text(String key) { return Component.translatable(key); }
    private static Component localized(String group, Enum<?> value) {
        return text("stashroute." + group + "." + value.name().toLowerCase(Locale.ROOT));
    }

    // Mixins only call these with applied inbound packets or observed ordinary game actions.
    private static StashRouteClient on(ClientPacketListener listener) {
        var self = instance;
        if (self == null || !self.session.current(listener)) return null;
        self.session.sync();
        return self;
    }

    public static void opened(ClientPacketListener listener, int id) {
        var self = on(listener);
        if (self == null) return;
        var player = self.client.player;
        if (player == null || player.containerMenu.containerId != id || !(self.client.gui.screen() instanceof AbstractContainerScreen<?> screen)
                || screen.getMenu() != player.containerMenu) self.session.menus.closeMenu();
        else self.session.menus.onOpenScreen(self.session.level, player.containerMenu, player.position(), self.tick);
    }

    public static void fullContent(ClientPacketListener listener, ClientboundContainerSetContentPacket packet) {
        var self = on(listener);
        if (self == null || self.client.player == null) return;
        var menu = self.client.player.containerMenu;
        if (packet.containerId() > 0 && menu.containerId == packet.containerId()) {
            self.session.menus.onInitialContents(menu, packet.containerId(), packet.items());
        }
        if (self.portable.active()) {
            if (self.session.menus.menuKey(menu).isPresent()) self.portable.invalidate();
            else self.portable.onContent(packet.containerId(), packet.stateId(), packet.items(), packet.carriedItem());
        } else self.transfer.onContent(packet.containerId(), packet.stateId(), packet.items(), packet.carriedItem());
    }

    public static void slotContent(ClientPacketListener listener, ClientboundContainerSetSlotPacket packet) {
        var self = on(listener);
        if (self == null || self.client.player == null) return;
        var menu = self.client.player.containerMenu;
        int id = packet.getContainerId();
        if (id > 0 && menu.containerId == id) self.session.menus.onSlotUpdate(menu, id, packet.getSlot(), packet.getItem());
        if (self.portable.active()) self.portable.onSlot(id, packet.getStateId(), packet.getSlot(), packet.getItem());
        else self.transfer.onSlot(id, packet.getStateId(), packet.getSlot(), packet.getItem());
    }

    public static void cursorContent(ClientPacketListener listener, ClientboundSetCursorItemPacket packet) {
        var self = on(listener);
        if (self != null) {
            if (self.portable.active()) self.portable.onCursor(packet.contents());
            else self.transfer.onCursor(packet.contents());
        }
    }

    public static void inventoryContent(ClientPacketListener listener, ClientboundSetPlayerInventoryPacket packet) {
        var self = on(listener);
        if (self != null) {
            if (self.portable.active()) self.portable.onPlayerInventory(packet.slot(), packet.contents());
            else self.transfer.onPlayerInventory(packet.slot(), packet.contents());
        }
    }

    public static void closed(ClientPacketListener listener, int id) {
        var self = on(listener);
        if (self != null && id > 0) self.session.menus.closeMenu();
    }

    public static void blockChanged(ClientPacketListener listener, BlockPos pos, BlockState state) {
        var self = on(listener);
        if (self != null) {
            self.batch.onBlockUpdate(pos, state);
            self.session.menus.onBlockUpdate(self.session.level, pos, state);
        }
    }

    public static void chunkReceived(ClientPacketListener listener, int x, int z) {
        var self = on(listener);
        if (self != null) {
            self.batch.onChunkData(x, z);
            self.session.chunk(x, z);
        }
    }

    public static void interactionSent(ClientPacketListener listener, Packet<?> packet) {
        if (!(packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundInteractPacket)) return;
        var self = on(listener);
        if (self == null || self.client.player == null) return;
        if (!self.transfer.openingAutomatically() && !self.isRouteFacility(packet)) {
            if (self.packing.active()) self.packing.onManualInteraction();
            else self.transfer.onManualInteraction();
        }
        if (packet instanceof ServerboundUseItemOnPacket use) {
            var hit = use.getHitResult();
            if (!hit.isWorldBorderHit() && self.client.player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) {
                self.session.menus.onRightClick(self.session.level, hit, use.getSequence(), self.tick);
            } else {
                self.session.menus.onOtherInteraction(use.getSequence(), self.tick);
            }
        } else {
            int sequence = packet instanceof ServerboundUseItemPacket use ? use.getSequence() : -1;
            self.session.menus.onOtherInteraction(sequence, self.tick);
        }
    }

    private boolean isRouteFacility(Packet<?> packet) {
        if (!(packet instanceof ServerboundUseItemOnPacket use) || session.level == null) return false;
        var block = session.level.getBlockState(use.getHitResult().getBlockPos()).getBlock();
        return (block instanceof DoorBlock || block instanceof FenceGateBlock) && baritone.usingRouteFacility(client);
    }

    /** Invoked before vanilla dispatches either hand's use action. */
    public static boolean batchSneakUse() {
        var self = instance;
        return self != null && self.batch.selectWithSneakUse();
    }

    public static void useAcknowledged(ClientPacketListener listener, int sequence) {
        var self = on(listener);
        if (self != null) self.session.menus.onUseAcknowledged(sequence);
    }

    public static boolean manualClick(ClientPacketListener listener, Player player, int id, int slot, int button, ContainerInput type) {
        var self = on(listener);
        if (self == null || player != self.client.player) return false;
        // A blocked local click has no server effect; it is not a stop request.
        if (self.active()) return true;
        var menu = player.containerMenu;
        if (menu.containerId != id || !self.session.menus.classified(menu)) return false;
        // Same slot gesture and real state id as vanilla; let the server send any changes before showing them locally.
        listener.send(new ServerboundContainerClickPacket(id, menu.getStateId(), (short) slot, (byte) button, type,
                Int2ObjectMaps.emptyMap(), HashedStack.create(menu.getCarried(), listener.decoratedHashOpsGenenerator())));
        return true;
    }

}

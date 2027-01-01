package dev.stashroute.client;

import dev.stashroute.compat.ClientUi;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.GameDataAccess;
import dev.stashroute.compat.GuiCompat;
import dev.stashroute.map.RegionScreen;
import dev.stashroute.map.XaeroBridge;
import dev.stashroute.marker.ClassifiedMarkers;
import dev.stashroute.marker.ContainerHud;
import dev.stashroute.mixin.ContainerScreenLayoutAccessor;
import dev.stashroute.mixin.RecipeScreenLayoutAccessor;
import dev.stashroute.navigation.BaritoneWalker;
import dev.stashroute.panel.PanelContext;
import dev.stashroute.panel.PackRequest;
import dev.stashroute.panel.PreparationCatalog;
import dev.stashroute.panel.PreparationReportScreen;
import dev.stashroute.panel.PreparationScreen;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.panel.WarehouseScreen;
import dev.stashroute.panel.WarehouseScope;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.PreparationDraftStore;
import dev.stashroute.storage.Region;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StackEquivalence;
import dev.stashroute.storage.StorageScope;
import dev.stashroute.storage.WarehouseStore;
import dev.stashroute.transfer.CraftRecipes;
import dev.stashroute.transfer.RegionScan;
import dev.stashroute.transfer.PackWorkflow;
import dev.stashroute.transfer.PortableShulker;
import dev.stashroute.transfer.PlacedBlockUse;
import dev.stashroute.transfer.PortableCrafting;
import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.ProjectionPreparation;
import dev.stashroute.transfer.QuickOpen;
import dev.stashroute.transfer.TransferController;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.HashedStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Wires live Fabric events to four client-only modules. The network remains vanilla. */
public final class StashRouteClient implements ClientModInitializer {
    static final KeyMapping.Category KEY_CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("stashroute", "shortcuts"));
    private static final System.Logger LOGGER = System.getLogger("StashRoute/categories");
    private static final Logger TASK_LOG = LoggerFactory.getLogger("StashRoute/tasks");
    private static StashRouteClient instance;
    private SystemToast.SystemToastId notice = new SystemToast.SystemToastId(5500L);
    private Minecraft client;
    private WarehouseSession session;
    private BatchClassificationClient batch;
    private BaritoneWalker baritone;
    private TransferController transfer;
    private PlacedBlockUse placement;
    private PortableShulker portable;
    private PackWorkflow packing;
    private PortableCrafting craftMenu;
    private ProjectionPreparation preparation;
    private final PreparationTracker preparationTracker = new PreparationTracker();
    private int preparationHudPage;
    private PreparationResult lastPreparation;
    private StorageScope reportScope, preparationScope;
    private XaeroBridge maps;
    private KeyMapping cancelKey, regionKey, checklistKey, depositKey, withdrawKey, findKey;
    private boolean findingHeld, cancelPressedThisTick;
    private Set<ContainerKey> startedKeys = Set.of();
    private Region startedRegion;
    private CreativeCategoryCatalog transferCategories = CreativeCategoryCatalog.EMPTY;
    private TaskFeedback feedback;
    private WarehouseStore.Bucket persistenceWarning;
    private long tick;

    @Override public void onInitializeClient() {
        client = Minecraft.getInstance();
        CraftRecipes.registerSync();
        StackEquivalence.useRegistries(() -> client.level == null ? null : client.level.registryAccess());
        var config = FabricLoader.getInstance().getConfigDir().resolve("stashroute");
        session = new WarehouseSession(client, new WarehouseStore(config), new PreparationDraftStore(config.resolve("preparation")));
        baritone = new BaritoneWalker();
        transfer = new TransferController(client, new TransferController.Access() {
            @Override public TransferController.Scope scope() { return transferScope(); }
            @Override public Rule.CategoryMembership categoryMembership() { return transferCategories; }
            @Override public Optional<ContainerKey> menuKey(AbstractContainerMenu menu) { return session.menus.menuKey(menu); }
            @Override public boolean hasAuthoritativeSnapshot(AbstractContainerMenu menu) {
                return session.menus.authoritativeSlots(menu).isPresent();
            }
            @Override public boolean canOpenAutomatically() { return StashRouteClient.this.canOpenAutomatically(); }
            // The packet send hook records the actual reach-checked vanilla use, including its sequence.
            @Override public void expectOpen(BlockPos clicked) { session.menus.forgetPendingOpen(); }
        }, baritone);
        placement = new PlacedBlockUse(client, baritone);
        portable = new PortableShulker(client, placement);
        packing = new PackWorkflow(client, transfer, portable, this::transferScope, () -> transferCategories,
                this::canOpenAutomatically);
        craftMenu = new PortableCrafting(client, placement);
        preparation = new ProjectionPreparation(client, transfer, portable, craftMenu, this::transferScope,
                this::canOpenAutomatically);
        maps = new XaeroBridge(() -> session.bucket, () -> session.level == null ? null : session.level.dimension());
        feedback = new TaskFeedback(line -> SystemToast.addOrUpdate(ClientUi.toastManager(client), notice,
                Component.translatable("modmenu.nameTranslation.stashroute"), line), line -> TASK_LOG.info("{}", line.getString()));
        batch = new BatchClassificationClient(client, session, this::active, feedback::notify);
        ClassifiedMarkers.register(() -> session.bucket, () -> session.level, transfer::activeTarget,
                batch::selectedKeys, batch::selectionOutline);
        ContainerHud.register(() -> session.bucket, () -> session.level, this::containerHudRightBound);
        GuiCompat.hud(Identifier.fromNamespaceAndPath("stashroute", "task_progress"), graphics -> {
            if (ClientUi.screen(client) == null) drawTaskHud(graphics, 0);
        });
        cancelKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute.cancel", InputConstants.KEY_F8, KEY_CATEGORY));
        regionKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute.regions", InputConstants.KEY_F9, KEY_CATEGORY));
        checklistKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute.checklist", InputConstants.KEY_F7, KEY_CATEGORY));
        depositKey = unbound("held_deposit");
        withdrawKey = unbound("held_withdraw");
        findKey = unbound("held_find");
        instance = this;
        ScreenEvents.AFTER_INIT.register(this::afterInit);
        ClientTickEvents.START_CLIENT_TICK.register(game -> {
            cancelPressedThisTick = false;
            while (cancelKey.consumeClick()) {
                cancelPressedThisTick = true;
                if (active()) cancelActive();
            }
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
        if (screen instanceof InventoryScreen inventory) inventoryButtons(inventory, w, h);
        if (screen instanceof ContainerScreen || screen instanceof ShulkerBoxScreen
                || preparation.active() && (screen instanceof net.minecraft.client.gui.screens.inventory.CraftingScreen
                        || screen instanceof net.minecraft.client.gui.screens.inventory.StonecutterScreen)) {
            var vanilla = (AbstractContainerScreen<?>) screen;
            GuiCompat.afterExtract(screen, graphics -> drawTaskHud(graphics, vanillaPanelRight(vanilla)));
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> {
                var checklist = preparationTracker.view();
                if (checklist == null || ClientUi.hudHidden(client) || !checklistKey.matches(e) || cancelKey.matches(e)) return true;
                var layout = PreparationHud.fit(w, h, checklist.rows().size(), vanillaPanelRight(vanilla));
                if (layout == null || layout.pages() <= 1) return true;
                preparationHudPage++;
                return false;
            });
            var classify = Button.builder(text("stashroute.classify.button"), b -> classify(vanilla)).build();
            var cancel = Button.builder(text("stashroute.cancel"), b -> cancelActive()).build();
            Runnable update = () -> {
                placeControl(vanilla, classify, w, h, 82);
                placeControl(vanilla, cancel, w, h, 82);
                boolean busy = active();
                boolean showClassify = !busy && session.menus.menuKey(vanilla.getMenu()).isPresent();
                GuiCompat.setVisible(cancel, busy);
                GuiCompat.setVisible(classify, showClassify);
                classify.active = showClassify && vanilla.getMenu().getCarried().isEmpty();
            };
            update.run();
            Screens.getWidgets(screen).add(classify);
            Screens.getWidgets(screen).add(cancel);
            ScreenEvents.afterTick(screen).register(s -> update.run());
            GuiCompat.beforeExtract(screen, update);
            ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> !active() || cancel.isMouseOver(e.x(), e.y()));
            ScreenMouseEvents.allowMouseDrag(screen).register((s, e, dx, dy) -> !active());
            ScreenMouseEvents.allowMouseRelease(screen).register((s, e) -> !active() || cancel.isMouseOver(e.x(), e.y()));
        }
        ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> {
            if (!active()) return true;
            if (cancelKey.matches(e) || e.key() == InputConstants.KEY_ESCAPE || client.options.keyInventory.matches(e)) {
                cancelActive();
                return false;
            }
            // Do not allow swap/drop/hotbar clicks against an owned in-flight menu.
            return !(s instanceof AbstractContainerScreen<?>);
        });
    }

    private void inventoryButtons(InventoryScreen inventory, int w, int h) {
        var open = Button.builder(text("stashroute.open"), b -> openWarehouse(inventory)).build();
        var prepare = Button.builder(text("stashroute.prepare.open"), b -> openPreparation(inventory)).build();
        if (!QuickOpen.available()) prepare.setTooltip(Tooltip.create(text("stashroute.placement.hint")));
        Runnable update = () -> {
            var recipes = (RecipeScreenLayoutAccessor) (Object) inventory;
            var panel = (ContainerScreenLayoutAccessor) inventory;
            var row = ContainerControlsLayout.inventory(w, h, panel.stashroute$left(), panel.stashroute$top(), panel.stashroute$width());
            place(open, row.warehouse());
            place(prepare, row.prepare());
            boolean show = !active() && !GuiCompat.recipeBookCoversPanel(recipes);
            GuiCompat.setVisible(open, show);
            GuiCompat.setVisible(prepare, show);
            open.active = show && inventory.getMenu().getCarried().isEmpty();
            prepare.active = open.active;
        };
        update.run();
        Screens.getWidgets(inventory).add(open);
        Screens.getWidgets(inventory).add(prepare);
        ScreenEvents.afterTick(inventory).register(s -> update.run());
        GuiCompat.beforeExtract(inventory, update);
    }

    private static void place(Button button, ContainerControlsLayout.Bounds bounds) {
        button.setRectangle(bounds.width(), bounds.height(), bounds.x(), bounds.y());
    }

    private static void placeControl(AbstractContainerScreen<?> screen, Button button, int width, int height,
                                     int preferredWidth) {
        var panel = (ContainerScreenLayoutAccessor) screen;
        var bounds = ContainerControlsLayout.place(width, height, panel.stashroute$left(), panel.stashroute$top(),
                panel.stashroute$width(), preferredWidth,
                screen instanceof InventoryScreen ? -1 : panel.stashroute$playerLabelY());
        place(button, bounds);
    }

    private void openWarehouse(InventoryScreen parent) {
        session.sync();
        var player = client.player;
        if (session.bucket == null || player == null || player.containerMenu != player.inventoryMenu || active()) return;
        if (!player.inventoryMenu.getCarried().isEmpty()) {
            feedback.notify(text("stashroute.clear_cursor"));
            return;
        }
        var data = new PanelContext(() -> session.bucket, () -> session.bucket, () -> session.activeRegion,
                id -> session.activeRegion = id, this::loaded);
        ClientUi.setScreen(client, new WarehouseScreen(parent, data, this::start, panel -> batch.open(panel, activeCategories()),
                this::startScan, QuickOpen::available, () -> portable.available() && !craftMenu.needsReconnect(), this::portableUnavailable, this::startPack));
    }

    private static KeyMapping unbound(String action) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute." + action,
                InputConstants.UNKNOWN.getValue(), KEY_CATEGORY));
    }

    static KeyMapping[] shortcutMappings() {
        var self = instance;
        if (self == null || self.batch == null) return new KeyMapping[0];
        return new KeyMapping[] { self.depositKey, self.withdrawKey, self.findKey, self.checklistKey, self.cancelKey,
                self.regionKey, self.batch.reviewKey(), self.batch.cancelKey() };
    }

    private void heldShortcuts() {
        // Drain events even in menus or while busy; never replay one after the screen/task closes.
        boolean cancelled = cancelPressedThisTick;
        cancelPressedThisTick = false;
        boolean deposit = pressed(depositKey), withdraw = pressed(withdrawKey), find = pressed(findKey);
        if (cancelled || !deposit && !withdraw && !find || ClientUi.screen(client) != null || !client.isWindowActive() || active()) return;
        if ((deposit ? 1 : 0) + (withdraw ? 1 : 0) + (find ? 1 : 0) != 1) return;
        var player = client.player;
        var bucket = session.bucket;
        var world = client.level;
        var connection = client.getConnection();
        if (player == null || bucket == null || !session.current(connection) || player.containerMenu != player.inventoryMenu) return;
        if (!player.inventoryMenu.getCarried().isEmpty()) { feedback.notify(text("stashroute.clear_cursor")); return; }
        if (batch.hasActiveDraft()) { feedback.notify(text("stashroute.held.batch_active")); return; }
        var item = player.getMainHandItem().copy();
        if (item.isEmpty()) { feedback.notify(text("stashroute.held.empty")); return; }
        int slot = player.getInventory().getSelectedSlot();
        var scope = warehouseView(bucket);
        if (!scope.active()) { feedback.notify(text("stashroute.panel.pick_first")); return; }
        var keys = Set.copyOf(scope.included(bucket.entries(), this::loaded).keySet());
        if (keys.isEmpty()) { feedback.notify(reasonText(TransferController.Reason.NO_MATCHING_CONTAINER)); return; }
        if (deposit) {
            start(List.of(new TransferOrder(TransferOrder.Direction.DEPOSIT, slot, item, item.getCount())), keys);
        } else if (withdraw) {
            ClientUi.setScreen(client, dev.stashroute.panel.AmountScreen.heldWithdrawal(item,
                    () -> !active() && client.player == player && client.level == world && session.current(connection)
                            && session.bucket == bucket && player.containerMenu == player.inventoryMenu
                            && player.inventoryMenu.getCarried().isEmpty() && scope.equals(warehouseView(bucket))
                            && player.getInventory().getSelectedSlot() == slot && StackEquivalence.sameItem(item, player.getMainHandItem()),
                    count -> {
                        return start(List.of(TransferOrder.withdrawToHand(slot, item, count)),
                                scope.included(bucket.entries(), this::loaded).keySet());
                    }));
        } else if (readyToStart()) {
            startedRegion = scope.region();
            startedKeys = keys;
            if (transfer.startFind(item)) {
                findingHeld = true;
                beginFeedback();
            } else {
                clearStarted();
                feedback.notify(text("stashroute.start_refused"));
            }
        }
    }

    private static boolean pressed(KeyMapping key) {
        boolean pressed = false;
        while (key.consumeClick()) pressed = true;
        return pressed;
    }

    private void openRegions(Screen parent) {
        session.sync();
        var bucket = session.bucket;
        if (bucket != null && client.player != null && !active()) {
            ClientUi.setScreen(client, new RegionScreen(parent, bucket, session.position(), () -> session.bucket == bucket));
        }
    }

    private void classify(AbstractContainerScreen<?> screen) {
        var menu = screen.getMenu();
        var bucket = session.bucket;
        ContainerKey key = session.menus.menuKey(menu).orElse(null);
        if (bucket == null || key == null || !menu.getCarried().isEmpty() || active()) return;
        ClientUi.setScreen(client, new ClassificationScreen(screen, bucket, key,
                () -> session.bucket == bucket && client.player != null && client.player.containerMenu == menu
                        && client.level == session.level && session.menus.menuKey(menu).filter(key::equals).isPresent(),
                () -> {
                    batch.onManualRuleEdit(key);
                    session.menus.saveCurrentSnapshot(menu);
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

    private boolean start(List<TransferOrder> orders, Set<ContainerKey> keys) {
        if (!readyToStart()) return false;
        var bucket = session.bucket;
        if (bucket == null) return false;
        var initial = WarehouseScope.resolve(session.position(), bucket.regions(), session.activeRegion);
        if (!initial.active()) return false;
        startedKeys = Set.copyOf(keys);
        startedRegion = initial.region();
        transferCategories = bucket != null
                && orders.stream().anyMatch(order -> order.direction() == TransferOrder.Direction.DEPOSIT)
                && bucket.entries().entrySet().stream().anyMatch(e -> startedKeys.contains(e.getKey())
                        && e.getValue().rule().mode() == Rule.Mode.CATEGORY)
                ? activeCategories() : CreativeCategoryCatalog.EMPTY;
        if (transfer.start(orders)) {
            beginFeedback();
            return true;
        } else {
            clearStarted();
            feedback.notify(text("stashroute.start_refused"));
            return false;
        }
    }

    private void startScan(RegionScan.Mode mode, WarehouseScope selected) {
        if (!readyToStart() || session.bucket == null) return;
        var bucket = session.bucket;
        var now = warehouseView(bucket);
        if (!now.active() || now.mode() != selected.mode() || !Objects.equals(now.region(), selected.region())) return;
        startedRegion = now.region();
        startedKeys = RegionScan.targets(now.included(bucket.entries(), this::loaded), mode);
        transferCategories = CreativeCategoryCatalog.EMPTY;
        if (transfer.startScan()) beginFeedback();
        else {
            clearStarted();
            feedback.notify(text("stashroute.scan.refused"));
        }
    }

    private Component portableUnavailable() {
        return text(portable.needsReconnect() || craftMenu.needsReconnect() ? "stashroute.reason.portable_reconnect" : "stashroute.pack.unsupported");
    }

    private void startPack(PackRequest request, Set<ContainerKey> keys) {
        if (!readyToStart() || session.bucket == null) return;
        var selected = WarehouseScope.resolve(session.position(), session.bucket.regions(), session.activeRegion);
        if (!selected.active()) return;
        startedRegion = selected.region();
        startedKeys = Set.copyOf(keys);
        transferCategories = request.intoBox() ? CreativeCategoryCatalog.EMPTY : activeCategories();
        if (!packing.start(request)) {
            clearStarted();
            feedback.notify(text("stashroute.pack.refused"));
            return;
        }
        beginFeedback();
    }

    private void openPreparation(InventoryScreen parent) {
        session.sync();
        var bucket = session.bucket;
        var level = client.level;
        var player = client.player;
        var connection = client.getConnection();
        if (bucket == null || level == null || player == null || !session.current(connection) || active()
                || player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) return;
        var draft = session.openPreparationDraft();
        if (draft == null) return;
        var registries = level.registryAccess();
        var directory = client.gameDirectory.toPath().resolve("schematics").toAbsolutePath().normalize();
        var report = Objects.equals(reportScope, session.scope) ? lastPreparation : null;
        hideNotice();
        ClientUi.setScreen(client, new PreparationScreen(parent, draft, PreparationCatalog.capture(connection), directory,
                path -> schematicImport(path, registries),
                () -> client.getConnection() == connection && client.level == level && client.player == player
                        && session.bucket == bucket && player.containerMenu == player.inventoryMenu && !active(),
                () -> preparationUnavailable(bucket, draft.request()), bucket::regions, this::startPreparation, report == null ? null : () -> {
                    hideNotice();
                    ClientUi.setScreen(client, new PreparationReportScreen(ClientUi.screen(client), report));
                }));
    }

    private static PreparationScreen.ImportResult schematicImport(java.nio.file.Path file, net.minecraft.core.HolderLookup.Provider registries) {
        var selection = SchematicMaterials.read(file, registries);
        if (selection.state() == SchematicMaterials.State.READY) {
            return new PreparationScreen.ImportResult(new ProjectionRequest(selection.name(), selection.targets(), false, false), null);
        }
        var error = Component.translatable("stashroute.prepare.import." + selection.state().name().toLowerCase(Locale.ROOT));
        if (!selection.detail().isBlank()) error.append(": ").append(Component.literal(selection.detail()));
        return new PreparationScreen.ImportResult(null, error);
    }

    private WarehouseScope preparationWarehouse(WarehouseStore.Bucket bucket, String id) {
        if (id.isEmpty()) return warehouseView(bucket);
        var bound = bucket.regions().stream().filter(region -> region.id().equals(id)).findFirst().orElse(null);
        return bound != null && bound.contains(session.position())
                ? WarehouseScope.resolve(session.position(), List.of(bound), id) : WarehouseScope.resolve(null, List.of(), null);
    }

    private Component preparationUnavailable(WarehouseStore.Bucket bucket, ProjectionRequest draft) {
        if (session.bucket != bucket) return text("stashroute.reason.scope_changed");
        var dependency = preparation.startDependency();
        if (dependency != TransferController.Reason.NONE) return reasonText(dependency);
        var warehouse = preparationWarehouse(bucket, draft.warehouseId());
        if (!warehouse.active()) {
            if (draft.warehouseId().isEmpty()) return text("stashroute.panel.pick_first");
            boolean exists = bucket.regions().stream().anyMatch(region -> region.id().equals(draft.warehouseId()));
            return text(exists ? "stashroute.prepare.bind_enter" : "stashroute.prepare.bind_missing");
        }
        return bucket.entries().keySet().stream().anyMatch(key -> warehouse.allows(key, this::loaded))
                ? null : text("stashroute.prepare.no_warehouse");
    }

    private void hideNotice() {
        var toasts = ClientUi.toastManager(client);
        if (toasts.getToast(SystemToast.class, notice) == null) return;
        SystemToast.forceHide(toasts, notice);
        // A forced-hidden 26.2 toast cannot be reset to visible under the same token.
        notice = new SystemToast.SystemToastId(5500L);
    }

    private WarehouseScope warehouseView(WarehouseStore.Bucket bucket) {
        return WarehouseScope.resolve(session.position(), bucket.regions(), session.activeRegion);
    }

    private Component startPreparation(ProjectionRequest request) {
        var bucket = session.bucket;
        if (!readyToStart() || bucket == null) return text("stashroute.start_refused");
        var unavailable = preparationUnavailable(bucket, request);
        if (unavailable != null) return unavailable;
        var selected = preparationWarehouse(bucket, request.warehouseId());
        startedRegion = selected.region();
        var entries = selected.included(bucket.entries(), this::loaded);
        startedKeys = Set.copyOf(entries.keySet());
        transferCategories = entries.values().stream().anyMatch(entry -> entry.rule().mode() == Rule.Mode.CATEGORY)
                ? activeCategories() : CreativeCategoryCatalog.EMPTY;
        if (request.name().isBlank()) request = new ProjectionRequest(text("stashroute.prepare.manual").getString(),
                request.targets(), request.singleItem(), request.craft(), request.warehouseId());
        var refused = preparation.start(request);
        if (refused == TransferController.Reason.NONE) {
            preparationScope = session.scope;
            beginFeedback();
            return null;
        }
        clearStarted();
        return reasonText(refused);
    }

    private static Component reasonText(TransferController.Reason reason) {
        return text("stashroute.reason." + reason.name().toLowerCase(Locale.ROOT));
    }

    private boolean readyToStart() {
        if (active()) return false;
        // A packet callback can complete the previous task before the end-of-tick report.
        // Consume its result before a successful start resets the controller.
        report();
        return true;
    }

    private void beginFeedback() {
        feedback.begin();
        report();
        batch.suspendDraft();
        ClientUi.setScreen(client, null);
    }

    private void clearStarted() {
        startedKeys = Set.of();
        startedRegion = null;
        transferCategories = CreativeCategoryCatalog.EMPTY;
    }

    private void cancelActive() {
        if (preparation.active()) preparation.cancel();
        else if (packing.active()) packing.cancel();
        else transfer.cancel();
    }

    private boolean canOpenAutomatically() {
        if (session.menus.canOpenAutomatically()) return true;
        // Entity use has no block ACK. REQUEST_STATS is read-only and processed on the
        // server game thread, after earlier uses. Its reply never binds a menu or credits a click.
        var listener = client.getConnection();
        if (session.menus.needsStatsRequest(tick) && session.current(listener) && listener.isAcceptingMessages()) {
            listener.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS));
        }
        return false;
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
        if (session.syncLargeBarrel()) largeBarrelRuleChanged();
        session.tick(tick);
        heldShortcuts();
        maps.tick();
        if (persistenceWarning != session.bucket && session.bucket != null && session.bucket.persistenceFailed()) {
            persistenceWarning = session.bucket;
            feedback.notify(text("stashroute.persistence_warning"));
        }
        while (regionKey.consumeClick()) if (ClientUi.screen(client) == null) openRegions(null);
        preparation.tick();
        transfer.tick();
        portable.tick();
        craftMenu.tick();
        packing.tick();
        batch.tick();
        baritone.cleanup(game);
        report();
        var previous = preparationTracker.view();
        var draft = session.preparationDraft();
        preparationTracker.update(session.bucket, draft == null ? null : draft.request(), client.player, tick);
        var current = preparationTracker.view();
        if (current == null || previous == null || previous.request() != current.request()) preparationHudPage = 0;
        while (checklistKey.consumeClick()) if (current != null && ClientUi.screen(client) == null) preparationHudPage++;
    }

    private boolean active() { return preparation.active() || packing.active() || transfer.status().active(); }

    private void report() {
        if (!feedback.pending()) return;
        var status = transfer.status();
        var prepared = preparation.takeResult();
        if (prepared != null) {
            lastPreparation = prepared;
            reportScope = preparationScope;
            preparationScope = null;
            clearStarted();
            feedback.finishPreparation(prepared);
            return;
        }
        if (preparation.active()) {
            feedback.updatePreparation(preparation.stored(), preparation.requested(), status, cancelKey.getTranslatedKeyMessage());
            return;
        }
        var packed = packing.takeSummary();
        if (packed != null) {
            clearStarted();
            feedback.finishPack(packed, status.manualRecovery() || portable.manualRecovery());
            return;
        }
        if (findingHeld) {
            if (status.active()) {
                feedback.updateFind(status, cancelKey.getTranslatedKeyMessage());
                return;
            }
            if (status.phase() == TransferController.Phase.FINISHED) {
                findingHeld = false;
                clearStarted();
                feedback.finishFind(status);
                return;
            }
        }
        boolean packingActive = packing.active();
        var scan = packingActive ? null : transfer.scanStatus().orElse(null);
        if (packingActive || status.active()) {
            feedback.update(status, scan, packingActive, packing.moved(), packing.requested(), cancelKey.getTranslatedKeyMessage());
        } else if (status.phase() == TransferController.Phase.FINISHED) {
            clearStarted();
            if (scan != null && session.bucket != null && scan.scanned() > 0) session.bucket.requestFlush();
            feedback.finishTransfer(status, scan, scan == null ? transfer.results() : List.of());
        }
    }

    private static int vanillaPanelRight(AbstractContainerScreen<?> screen) {
        var panel = (ContainerScreenLayoutAccessor) screen;
        return panel.stashroute$left() + panel.stashroute$width() + 8;
    }

    private int containerHudRightBound(int width, int height) {
        var checklist = preparationTracker.view();
        if (checklist == null) return width;
        var layout = PreparationHud.fit(width, height, checklist.rows().size(), 0);
        return layout == null ? width : layout.x() - 4;
    }

    private void drawTaskHud(GuiGraphicsExtractor graphics, int reservedLeft) {
        if (client.player == null || ClientUi.hudHidden(client)) return;
        var checklist = preparationTracker.view();
        if (checklist != null && session.level == client.level && session.connection == client.getConnection()) {
            PreparationHud.draw(graphics, client.font, checklist, preparationHudPage, checklistKey.getTranslatedKeyMessage(), reservedLeft);
        }
        drawProgress(graphics);
    }

    private void drawProgress(GuiGraphicsExtractor graphics) {
        var progress = feedback.progress();
        if (progress == null || client.player == null || ClientUi.hudHidden(client)) return;
        int maxTextWidth = graphics.guiWidth() - 28;
        if (maxTextWidth <= 0 || graphics.guiHeight() < 42) return;
        var font = client.font;
        String headline = font.plainSubstrByWidth(progress.headline().getString(), maxTextWidth);
        String hint = font.plainSubstrByWidth(progress.hint().getString(), maxTextWidth);
        int width = Math.max(font.width(headline), font.width(hint)) + 14;
        int x = (graphics.guiWidth() - width) / 2;
        graphics.fill(x, 8, x + width, 34, 0xe51c2530);
        graphics.fill(x, 8, x + width, 9, 0xff84c8ff);
        graphics.centeredText(font, headline, graphics.guiWidth() / 2, 12, 0xfff2f6fb);
        graphics.centeredText(font, hint, graphics.guiWidth() / 2, 23, 0xffb5c5d8);
    }

    private static Component text(String key) { return Component.translatable(key); }

    // Mixins only call these with applied inbound packets or observed ordinary game actions.
    private static StashRouteClient on(ClientPacketListener listener) {
        var self = instance;
        if (self == null || !self.session.current(listener)) return null;
        self.session.sync();
        return self;
    }

    public static void carpetRules(ClientPacketListener listener, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        dev.stashroute.storage.CarpetLargeBarrel.remoteRule(payload).ifPresent(rule -> {
            var self = on(listener);
            if (self != null && self.session.receiveLargeBarrel(rule)) self.largeBarrelRuleChanged();
        });
    }

    private void largeBarrelRuleChanged() {
        batch.largeBarrelRuleChanged();
        if (active() && startedKeys.stream().anyMatch(ContainerResolver::isBarrel)) cancelActive();
    }

    public static void opened(ClientPacketListener listener, int id) {
        var self = on(listener);
        if (self == null) return;
        var player = self.client.player;
        if (player == null || player.containerMenu.containerId != id || !(ClientUi.screen(self.client) instanceof AbstractContainerScreen<?> screen)
                || screen.getMenu() != player.containerMenu) self.session.menus.closeMenu();
        else self.session.menus.onOpenScreen(self.session.level, player.containerMenu, player.position(), self.tick,
                self.transfer.status().phase() == TransferController.Phase.OPENING);
    }

    public static void fullContent(ClientPacketListener listener, ClientboundContainerSetContentPacket packet) {
        var self = on(listener);
        if (self == null || self.client.player == null) return;
        var menu = self.client.player.containerMenu;
        if (packet.containerId() > 0 && menu.containerId == packet.containerId()) {
            self.session.menus.onInitialContents(menu, packet.containerId(), packet.items(), () -> {
                if (self.active() || !self.session.recoverLargeBarrels()) return false;
                self.largeBarrelRuleChanged();
                return true;
            });
        }
        if (self.placement.handlingInventory()) {
            self.placement.menuContents(packet.containerId(), packet.items());
            return;
        }
        if (self.craftMenu.active()) self.craftMenu.onContent(packet.containerId(), packet.stateId(), packet.items(), packet.carriedItem());
        else if (self.portable.active()) {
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
        if (self.placement.handlingInventory()) {
            self.placement.menuSlot(id, packet.getSlot(), packet.getItem());
            return;
        }
        if (self.craftMenu.active()) self.craftMenu.onSlot(id, packet.getStateId(), packet.getSlot(), packet.getItem());
        else if (self.portable.active()) self.portable.onSlot(id, packet.getStateId(), packet.getSlot(), packet.getItem());
        else self.transfer.onSlot(id, packet.getStateId(), packet.getSlot(), packet.getItem());
    }

    public static void cursorContent(ClientPacketListener listener, ClientboundSetCursorItemPacket packet) {
        var self = on(listener);
        if (self != null) {
            if (self.placement.handlingInventory()) return;
            if (self.craftMenu.active()) self.craftMenu.onCursor(packet.contents());
            else if (self.portable.active()) self.portable.onCursor(packet.contents());
            else self.transfer.onCursor(packet.contents());
        }
    }

    public static void inventoryContent(ClientPacketListener listener, ClientboundSetPlayerInventoryPacket packet) {
        var self = on(listener);
        if (self != null) {
            if (self.placement.handlingInventory()) {
                self.placement.inventorySlot(packet.slot(), packet.contents());
                return;
            }
            if (self.craftMenu.active()) self.craftMenu.onPlayerInventory(packet.slot(), packet.contents());
            else if (self.portable.active()) self.portable.onPlayerInventory(packet.slot(), packet.contents());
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
            self.placement.blockChanged(pos, state);
            self.batch.onBlockUpdate(pos, state);
            self.session.menus.onBlockUpdate(self.session.level, pos, state);
        }
    }

    public static void chunkReceived(ClientPacketListener listener, int x, int z) {
        var self = on(listener);
        if (self != null) {
            self.placement.chunkReceived(x, z);
            self.batch.onChunkData(x, z);
            self.session.chunk(x, z);
        }
    }

    public static void interactionSent(ClientPacketListener listener, Packet<?> packet) {
        if (packet instanceof ServerboundClientCommandPacket command
                && command.getAction() == ServerboundClientCommandPacket.Action.REQUEST_STATS) {
            var self = on(listener);
            if (self != null) self.session.menus.onStatsRequested();
            return;
        }
        if (packet instanceof ServerboundPlayerActionPacket action) {
            switch (action.getAction()) {
                case START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> {
                    var self = on(listener);
                    if (self != null) {
                        self.placement.sentAction(action);
                        self.session.menus.onBlockAction(action.getSequence());
                    }
                }
                default -> { }
            }
            return;
        }
        if (packet instanceof ServerboundContainerClickPacket || packet instanceof ServerboundContainerClosePacket
                || packet instanceof ServerboundPlaceRecipePacket || packet instanceof ServerboundContainerButtonClickPacket || QuickOpen.externalRequest(packet)) {
            var self = on(listener);
            if (self != null && !self.placement.sending() && !self.craftMenu.sending() && !self.transfer.sendingMenuInput() && !self.portable.sendingMenuInput()) {
                if (self.preparation.active()) self.preparation.onManualInteraction();
                else if (self.packing.active()) self.packing.onManualInteraction();
                else self.transfer.onManualInteraction();
            }
            return;
        }
        if (!(packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundInteractPacket)) return;
        var self = on(listener);
        if (self == null || self.client.player == null) return;
        if (self.placement.sending() && packet instanceof ServerboundUseItemOnPacket use) {
            // Temporary boxes are not warehouse containers. Still fence the actual use sequence.
            self.placement.sentUse(GameDataAccess.hit(use).getBlockPos(), GameDataAccess.sequence(use));
            self.session.menus.onOtherInteraction(GameDataAccess.sequence(use), self.tick);
            return;
        }
        boolean manual = !self.transfer.openingAutomatically();
        if (manual && !self.isRouteFacility(packet)) {
            if (self.preparation.active()) self.preparation.onManualInteraction();
            else if (self.packing.active()) self.packing.onManualInteraction();
            else self.transfer.onManualInteraction();
        }
        if (packet instanceof ServerboundUseItemOnPacket use) {
            var hit = GameDataAccess.hit(use);
            if (!hit.isWorldBorderHit() && self.client.player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) {
                self.session.menus.onRightClick(self.session.level, hit, GameDataAccess.sequence(use), self.tick, manual);
            } else {
                self.session.menus.onOtherInteraction(GameDataAccess.sequence(use), self.tick);
            }
        } else {
            int sequence = packet instanceof ServerboundUseItemPacket use ? GameDataAccess.sequence(use) : -1;
            self.session.menus.onOtherInteraction(sequence, self.tick);
        }
    }

    private boolean isRouteFacility(Packet<?> packet) {
        if (!(packet instanceof ServerboundUseItemOnPacket use) || session.level == null) return false;
        var block = session.level.getBlockState(GameDataAccess.hit(use).getBlockPos()).getBlock();
        return (block instanceof DoorBlock || block instanceof FenceGateBlock) && baritone.usingRouteFacility(client);
    }

    public static boolean recoveringBlock() {
        return instance != null && instance.placement.mining();
    }

    /** Invoked before vanilla dispatches either hand's use action. */
    public static boolean batchSneakUse() {
        var self = instance;
        return self != null && self.batch.selectWithSneakUse();
    }

    public static void useAcknowledged(ClientPacketListener listener, int sequence) {
        var self = on(listener);
        if (self != null) {
            self.placement.acknowledge(sequence);
            self.session.menus.onUseAcknowledged(sequence);
        }
    }

    public static void statsReceived(ClientPacketListener listener) {
        var self = on(listener);
        if (self != null) self.session.menus.onStatsReceived();
    }

    public static boolean manualClick(ClientPacketListener listener, Player player, int id, int slot, int button, ContainerInput type) {
        var self = on(listener);
        if (self == null || player != self.client.player) return false;
        // A blocked local click has no server effect; it is not a stop request.
        if (self.active()) return true;
        var menu = player.containerMenu;
        if (menu.containerId != id) return false;
        if (!self.session.menus.classified(menu)) {
            self.session.menus.onPredictedClick(menu, id);
            return false;
        }
        // Same slot gesture and real state id as vanilla; let the server send any changes before showing them locally.
        listener.send(new ServerboundContainerClickPacket(id, menu.getStateId(), (short) slot, (byte) button, type,
                Int2ObjectMaps.emptyMap(), HashedStack.create(menu.getCarried(), listener.decoratedHashOpsGenenerator())));
        return true;
    }

}

package dev.stashroute.client;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.compat.GuiCompat;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.storage.CarpetLargeBarrel;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.WarehouseStore;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Owns the batch draft and input. No block interactions or menu clicks are sent. */
final class BatchClassificationClient {
    private final Minecraft client;
    private final WarehouseSession session;
    private final BooleanSupplier transferActive;
    private final Consumer<Component> notify;
    private final KeyMapping review = key("batch_review", InputConstants.KEY_H);
    private final KeyMapping cancel = key("batch_cancel_undo", InputConstants.KEY_F10);
    private BatchClassification draft;
    private Binding draftBinding;
    private BatchSelectionArea area;
    private BatchSelectionArea.Scan areaScan;
    private BatchClassification.Undo undo;
    private Binding undoBinding;
    private boolean selectHeld;
    private boolean migrateCancelBinding = true;
    private final BatchCancelPressGate cancelPressGate = new BatchCancelPressGate();

    private record Binding(WarehouseStore.Bucket bucket, ClientLevel level, ClientPacketListener connection,
                           LocalPlayer player) {}

    BatchClassificationClient(Minecraft client, WarehouseSession session, BooleanSupplier transferActive,
                              Consumer<Component> notify) {
        this.client = client;
        this.session = session;
        this.transferActive = transferActive;
        this.notify = notify;
        GuiCompat.hud(Identifier.fromNamespaceAndPath("stashroute", "batch_selection"), this::hud);
    }

    private static KeyMapping key(String name, int key) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute." + name, key, StashRouteClient.KEY_CATEGORY));
    }

    KeyMapping reviewKey() { return review; }
    KeyMapping cancelKey() { return cancel; }

    void open(Screen parent, CreativeCategoryCatalog categories) {
        if (ClientUi.screen(client) != parent || transferActive.getAsBoolean() || !idleInventory()) return;
        if (canUseDraft()) {
            ClientUi.setScreen(client, new PreviewScreen(draft));
            return;
        }
        Binding binding = new Binding(session.bucket, session.level, session.connection, client.player);
        if (!current(binding)) return;
        ClientUi.setScreen(client, new ClassificationScreen(parent,
                () -> current(binding) && !transferActive.getAsBoolean() && idleInventory(), categories, (rule, selectArea) -> {
                    draft = new BatchClassification(binding.bucket(), rule);
                    draftBinding = binding;
                    area = selectArea ? new BatchSelectionArea() : null;
                    areaScan = null;
                    ClientUi.setScreen(client, null);
                }));
    }

    private boolean eligiblePlayer() {
        var player = client.player;
        return player != null && player.isAlive() && !player.isSpectator();
    }

    private boolean idleInventory() {
        var player = client.player;
        return eligiblePlayer() && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty();
    }

    private boolean current(Binding binding) {
        return binding != null && binding.bucket() != null && binding.bucket() == session.bucket
                && binding.level() == session.level && binding.level() == client.level
                && binding.connection() == session.connection && binding.connection() == client.getConnection()
                && binding.player() == client.player;
    }

    // A menu or a carried stack only pauses selection; it does not invalidate the draft.
    private boolean validDraft() {
        return draft != null && current(draftBinding) && !transferActive.getAsBoolean() && eligiblePlayer();
    }

    private boolean canUseDraft() {
        return validDraft() && idleInventory();
    }

    boolean hasActiveDraft() { return canUseDraft(); }

    void suspendDraft() {
        draft = null;
        draftBinding = null;
        area = null;
        areaScan = null;
        selectHeld = false;
    }

    Set<ContainerKey> selectedKeys() {
        return canUseDraft() ? draft.selectedKeys() : Set.of();
    }

    AABB selectionOutline() {
        return canUseDraft() && area != null ? area.outline() : null;
    }

    void onManualRuleEdit(ContainerKey key) {
        if (current(undoBinding)) undo.invalidate(key::equals);
    }

    void onBlockUpdate(BlockPos pos, BlockState state) {
        invalidateTopology(key -> ContainerResolver.isBarrel(key)
                ? ContainerResolver.changedIdentity(session.level, key, pos, state)
                : ContainerResolver.changedAnchor(key, pos, state));
    }

    void onChunkData(int x, int z) {
        invalidateTopology(key -> ContainerResolver.isBarrel(key)
                ? ContainerResolver.changedInChunk(session.level, key, x, z)
                : ContainerResolver.changedAnchorInChunk(session.level, key, x, z));
    }

    void largeBarrelRuleChanged() {
        invalidateTopology(ContainerResolver::isBarrel);
    }

    private void invalidateTopology(java.util.function.Predicate<ContainerKey> changed) {
        if (current(undoBinding)) undo.invalidate(changed);
        if (current(draftBinding)) draft.invalidate(changed);
    }

    void tick() {
        if (migrateCancelBinding) {
            migrateCancelBinding = false;
            if (!StashRouteConfig.legacyBatchCancelBindingMigrationComplete()) {
                boolean saved = true;
                var legacyKey = InputConstants.getKey("key.keyboard.j");
                if (cancel.saveString().equals(legacyKey.getName())) {
                    cancel.setKey(cancel.getDefaultKey());
                    KeyMapping.resetMapping();
                    saved = ShortcutOptions.save(client, cancel);
                    if (!saved) {
                        cancel.setKey(legacyKey);
                        KeyMapping.resetMapping();
                        notify.accept(Component.translatable("stashroute.config.key_migration_failed"));
                    }
                }
                if (saved && !StashRouteConfig.markLegacyBatchCancelBindingMigrationComplete()) {
                    notify.accept(Component.translatable("stashroute.config.key_migration_marker_failed"));
                }
            }
        }
        if (!client.options.keyUse.isDown()) selectHeld = false;
        if (draft != null && !validDraft()) suspendDraft();
        if (undo != null && !current(undoBinding)) {
            undo = null;
            undoBinding = null;
        }
        // Consume even outside selection so a press in a menu cannot replay back in the world.
        boolean cancelPressed = cancelPressGate.accept(client.isWindowActive(), cancel.isDown(), consume(cancel));
        boolean reviewPressed = consume(review);
        if (ClientUi.screen(client) != null || transferActive.getAsBoolean() || !idleInventory()) return;
        if (cancelPressed) {
            if (draft != null) {
                suspendDraft();
                notify.accept(text("cancelled"));
            } else if (undo != null) {
                var result = undo.restore(this::availability,
                        key -> CarpetLargeBarrel.matchesRecoveredPair(session.level, key));
                if (result.changed() > 0) undoBinding.bucket().requestFlush();
                undo = null;
                undoBinding = null;
                notify.accept(text("undone", result.changed(), result.skipped()));
            }
            return;
        }
        if (canUseDraft() && reviewPressed) ClientUi.setScreen(client, new PreviewScreen(draft));
    }

    private static boolean consume(KeyMapping key) {
        boolean pressed = false;
        while (key.consumeClick()) pressed = true;
        return pressed;
    }

    boolean selectWithSneakUse() {
        if (!canUseDraft() || ClientUi.screen(client) != null) return false;
        if (selectHeld) return true;
        if (!client.options.keyShift.isDown()) return false;
        var pos = aimedBlock();
        if (pos == null) return false;
        if (area != null) {
            selectHeld = true;
            area.place(pos);
            if (area.second() == null) {
                areaScan = null;
                draft.replaceSelection(Set.of());
            } else {
                var level = draftBinding.level();
                areaScan = area.scan((x, z) -> {
                    var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                    return chunk == null ? null : chunk.getBlockEntitiesPos();
                }, point -> ContainerResolver.resolve(level, point).orElse(null));
                draft.replaceSelection(areaScan.keys());
            }
            return true;
        }
        var key = ContainerResolver.resolve(client.level, pos).orElse(null);
        if (key == null) return false;
        selectHeld = true;
        draft.toggle(key);
        return true;
    }

    private BlockPos aimedBlock() {
        var player = client.player;
        if (client.getCameraEntity() != player || !client.options.getCameraType().isFirstPerson()
                || !(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || hit.isWorldBorderHit() || !player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) return null;
        return hit.getBlockPos();
    }

    private BatchClassification.Availability availability(ContainerKey key) {
        var level = session.level;
        if (level == null || !ContainerResolver.allChunksLoaded(level, key)) return BatchClassification.Availability.UNLOADED;
        return ContainerResolver.resolve(level, key.first()).filter(key::equals).isPresent()
                ? BatchClassification.Availability.LIVE : BatchClassification.Availability.INVALID;
    }

    private void hud(GuiGraphicsExtractor g) {
        if (!canUseDraft() || ClientUi.screen(client) != null || ClientUi.hudHidden(client)) return;
        var shift = client.options.keyShift.getTranslatedKeyMessage();
        var use = client.options.keyUse.getTranslatedKeyMessage();
        var reviewKey = review.getTranslatedKeyMessage();
        var cancelKey = cancel.getTranslatedKeyMessage();
        if (area == null) {
            drawHud(g, text("hud", ruleLabel(draft.rule()), draft.size()), text("hud_keys", shift, use, reviewKey, cancelKey));
            return;
        }
        var status = area.first() == null ? text("area_first", shift, use)
                : area.second() == null ? text("area_second", shift, use) : text("area_restart", shift, use);
        var result = areaScan != null && areaScan.tooLarge() ? areaProblem()
                : areaScan != null && areaScan.unloadedChunks() > 0 ? text("area_skipped", areaScan.unloadedChunks()) : null;
        var actions = text("area_actions", reviewKey, cancelKey);
        var title = text("area_hud", ruleLabel(draft.rule()), draft.selectedKeys().size());
        var corners = text("area_corners", coordinates(area.first()), coordinates(area.second()));
        if (result == null) drawHud(g, title, corners, status, actions);
        else drawHud(g, title, corners, result, status, actions);
    }

    private Component areaProblem() {
        return text(areaScan == null ? "area_incomplete" : areaScan.tooLarge() ? "area_too_large" : "area_empty");
    }

    private static String coordinates(BlockPos pos) {
        return pos == null ? "-" : pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private void drawHud(GuiGraphicsExtractor g, Component... labels) {
        int limit = Math.max(0, g.guiWidth() - 22);
        if (limit == 0) return;
        var lines = java.util.Arrays.stream(labels).map(label -> client.font.plainSubstrByWidth(label.getString(), limit)).toList();
        int w = lines.stream().mapToInt(client.font::width).max().orElse(0) + 14;
        int x = (g.guiWidth() - w) / 2;
        g.fill(x, 8, x + w, 12 + lines.size() * 11, 0xe51c192a);
        g.fill(x, 8, x + w, 9, 0xffc6a6ff);
        for (int i = 0; i < lines.size(); i++) {
            g.centeredText(client.font, lines.get(i), g.guiWidth() / 2, 12 + i * 11, i == 0 ? 0xfff3eaff : 0xffd0c3e0);
        }
    }

    private static Component ruleLabel(Rule rule) {
        Component mode = Component.translatable("stashroute.rule." + rule.mode().name().toLowerCase(Locale.ROOT));
        if (rule.mode() == Rule.Mode.STACK_SIZE) return text("rule_size", mode, rule.maxStackSize());
        if (rule.mode() == Rule.Mode.BLACKLIST && rule.ids().isEmpty()) return text("rule_all");
        return text("rule_entries", mode, rule.ids().size());
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("stashroute.batch." + key, args);
    }

    private final class PreviewScreen extends GuiCompat.BaseScreen {
        private final BatchClassification batch;
        private BatchClassification.Preview shown, painted;
        private Button applyButton;
        private boolean overwrite;
        private boolean stale;
        private int x, y, body;

        PreviewScreen(BatchClassification batch) {
            super(text("preview"));
            this.batch = batch;
        }

        @Override protected void init() {
            painted = null;
            shown = batch.preview(overwrite, BatchClassificationClient.this::availability);
            body = Math.min(292, width - 16);
            x = (width - body) / 2;
            y = Math.max(5, (height - 156) / 2);
            int half = (body - 4) / 2;
            addRenderableWidget(Button.builder(text(overwrite ? "mode_overwrite" : "mode_toggle"), b -> {
                overwrite = !overwrite;
                stale = false;
                rebuildWidgets();
            }).bounds(x + 7, y + 93, body - 14, 20).build());
            addRenderableWidget(Button.builder(text("back_to_selection"), b -> onClose())
                    .bounds(x + 7, y + 123, half - 7, 20).build());
            applyButton = addRenderableWidget(Button.builder(text("apply", shown.changes()), b -> apply())
                    .bounds(x + half + 4, y + 123, half - 7, 20).build());
            applyButton.active = false;
        }

        private void apply() {
            if (batch != draft || !canUseDraft()) { onClose(); return; }
            if (painted != shown) return;
            var result = batch.apply(painted, BatchClassificationClient.this::availability);
            if (result.isEmpty()) {
                stale = true;
                rebuildWidgets();
                return;
            }
            undo = result.get();
            undoBinding = draftBinding;
            undoBinding.bucket().requestFlush();
            suspendDraft();
            ClientUi.setScreen(client, null);
            notify.accept(text("applied", shown.changes(), cancel.getTranslatedKeyMessage()));
        }

        @Override public void tick() {
            if (batch != draft || !canUseDraft()) onClose();
        }

        @Override public void onClose() { ClientUi.setScreen(client, null); }
        @Override public boolean isPauseScreen() { return false; }

        @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            g.fill(0, 0, width, height, 0xb7101119);
            g.fill(x, y, x + body, y + 152, 0xff1f2834);
            g.fill(x, y, x + body, y + 2, 0xffc6a6ff);
            centered(g, title, y + 9, 0xfff4f0ff);
            centered(g, ruleLabel(batch.rule()), y + 24, 0xffd7c6ff);
            if (shown.rows().isEmpty()) {
                centered(g, area != null ? areaProblem() : text("empty", client.options.keyShift.getTranslatedKeyMessage(),
                        client.options.keyUse.getTranslatedKeyMessage()), y + 49, 0xffffce82);
            } else {
                centered(g, text("summary", shown.rows().size(), shown.additions(), shown.same()), y + 41, 0xffe6edf3);
                centered(g, overwrite ? text("replace_count", shown.replacements()) : text("remove_count", shown.removals()),
                        y + 54, 0xffffce82);
                centered(g, text("unavailable", shown.unloaded(), shown.invalid()), y + 67, 0xffb3c0d1);
            }
            if (stale) centered(g, text("stale"), y + 80, 0xffffce82);
            else if (areaScan != null && areaScan.unloadedChunks() > 0) {
                centered(g, text("area_skipped", areaScan.unloadedChunks()), y + 80, 0xffffce82);
            }
            painted = shown;
            applyButton.active = shown.changes() > 0;
            super.extractRenderState(g, mx, my, delta);
        }

        private void centered(GuiGraphicsExtractor g, Component line, int at, int color) {
            g.centeredText(font, font.plainSubstrByWidth(line.getString(), body - 12), width / 2, at, color);
        }
    }
}

package dev.stashroute.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.WarehouseStore;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

/** Owns the batch draft and input. No block interactions or menu clicks are sent. */
final class BatchClassificationClient {
    private final Minecraft client;
    private final WarehouseSession session;
    private final BooleanSupplier transferActive;
    private final Consumer<Component> notify;
    private final KeyMapping review = key("batch_review", GLFW.GLFW_KEY_H);
    private final KeyMapping cancel = key("batch_cancel_undo", GLFW.GLFW_KEY_F10);
    private BatchClassification draft;
    private Binding draftBinding;
    private BatchClassification.Undo undo;
    private Binding undoBinding;
    private boolean selectHeld;
    private boolean migrateCancelBinding = true;

    private record Binding(WarehouseStore.Bucket bucket, ClientLevel level, ClientPacketListener connection,
                           LocalPlayer player) {}

    BatchClassificationClient(Minecraft client, WarehouseSession session, BooleanSupplier transferActive,
                              Consumer<Component> notify) {
        this.client = client;
        this.session = session;
        this.transferActive = transferActive;
        this.notify = notify;
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("stashroute", "batch_selection"), (graphics, delta) -> hud(graphics));
    }

    private static KeyMapping key(String name, int key) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.stashroute." + name, key, KeyMapping.Category.INVENTORY));
    }

    void open(Screen parent, CreativeCategoryCatalog categories) {
        if (client.gui.screen() != parent || transferActive.getAsBoolean() || !idleInventory()) return;
        if (canUseDraft()) {
            client.gui.setScreen(new PreviewScreen(draft));
            return;
        }
        Binding binding = new Binding(session.bucket, session.level, session.connection, client.player);
        if (!current(binding)) return;
        client.gui.setScreen(new ClassificationScreen(parent,
                () -> current(binding) && !transferActive.getAsBoolean() && idleInventory(), categories, rule -> {
                    draft = new BatchClassification(binding.bucket(), rule);
                    draftBinding = binding;
                    client.gui.setScreen(null);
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

    void suspendDraft() {
        draft = null;
        draftBinding = null;
        selectHeld = false;
    }

    Set<ContainerKey> selectedKeys() {
        return canUseDraft() ? draft.selectedKeys() : Set.of();
    }

    void onManualRuleEdit(ContainerKey key) {
        if (current(undoBinding)) undo.invalidate(key::equals);
    }

    void onBlockUpdate(BlockPos pos, BlockState state) {
        if (current(undoBinding)) undo.invalidate(key -> ContainerResolver.changedAnchor(key, pos, state));
        if (current(draftBinding)) {
            draft.invalidate(key -> ContainerResolver.changedAnchor(key, pos, state));
        }
    }

    void onChunkData(int x, int z) {
        if (current(undoBinding)) undo.invalidate(key -> ContainerResolver.changedAnchorInChunk(undoBinding.level(), key, x, z));
        if (current(draftBinding)) {
            draft.invalidate(key -> ContainerResolver.changedAnchorInChunk(draftBinding.level(), key, x, z));
        }
    }

    void tick() {
        if (migrateCancelBinding) {
            migrateCancelBinding = false;
            // options.txt can retain 0.4.0's J default on upgrade; leave any other custom mapping intact.
            if (cancel.matches(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J))) {
                cancel.setKey(cancel.getDefaultKey());
                KeyMapping.resetMapping();
            }
        }
        if (!client.options.keyUse.isDown()) selectHeld = false;
        if (draft != null && !validDraft()) suspendDraft();
        if (undo != null && !current(undoBinding)) {
            undo = null;
            undoBinding = null;
        }
        // Consume even outside selection so a press in a menu cannot replay back in the world.
        boolean cancelPressed = consume(cancel);
        boolean reviewPressed = consume(review);
        if (client.gui.screen() != null || transferActive.getAsBoolean() || !idleInventory()) return;
        if (cancelPressed) {
            if (draft != null) {
                suspendDraft();
                notify.accept(text("cancelled"));
            } else if (undo != null) {
                var result = undo.restore(this::availability);
                if (result.changed() > 0) undoBinding.bucket().requestFlush();
                undo = null;
                undoBinding = null;
                notify.accept(text("undone", result.changed(), result.skipped()));
            }
            return;
        }
        if (canUseDraft() && reviewPressed) client.gui.setScreen(new PreviewScreen(draft));
    }

    private static boolean consume(KeyMapping key) {
        boolean pressed = false;
        while (key.consumeClick()) pressed = true;
        return pressed;
    }

    boolean selectWithSneakUse() {
        if (!canUseDraft() || client.gui.screen() != null || !client.options.keyShift.isDown()) return false;
        if (selectHeld) return true;
        var key = aimed();
        if (key == null) return false;
        selectHeld = true;
        draft.toggle(key);
        return true;
    }

    private ContainerKey aimed() {
        var player = client.player;
        if (client.getCameraEntity() != player || !client.options.getCameraType().isFirstPerson()
                || !(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || hit.isWorldBorderHit() || !player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) return null;
        return ContainerResolver.resolve(client.level, hit.getBlockPos()).orElse(null);
    }

    private BatchClassification.Availability availability(ContainerKey key) {
        var level = session.level;
        if (level == null || !ContainerResolver.allChunksLoaded(level, key)) return BatchClassification.Availability.UNLOADED;
        return ContainerResolver.resolve(level, key.first()).filter(key::equals).isPresent()
                ? BatchClassification.Availability.LIVE : BatchClassification.Availability.INVALID;
    }

    private void hud(GuiGraphicsExtractor g) {
        if (!canUseDraft() || client.gui.screen() != null || client.gui.hud.isHidden()) return;
        var headline = text("hud", ruleLabel(draft.rule()), draft.size()).getString();
        var keys = text("hud_keys", client.options.keyShift.getTranslatedKeyMessage(), client.options.keyUse.getTranslatedKeyMessage(),
                review.getTranslatedKeyMessage(), cancel.getTranslatedKeyMessage()).getString();
        int limit = Math.max(0, g.guiWidth() - 22);
        headline = client.font.plainSubstrByWidth(headline, limit);
        keys = client.font.plainSubstrByWidth(keys, limit);
        int w = Math.max(client.font.width(headline), client.font.width(keys)) + 14;
        int x = (g.guiWidth() - w) / 2;
        g.fill(x, 8, x + w, 34, 0xe51c192a);
        g.fill(x, 8, x + w, 9, 0xffc6a6ff);
        g.centeredText(client.font, headline, g.guiWidth() / 2, 12, 0xfff3eaff);
        g.centeredText(client.font, keys, g.guiWidth() / 2, 23, 0xffd0c3e0);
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

    private final class PreviewScreen extends Screen {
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
            client.gui.setScreen(null);
            notify.accept(text("applied", shown.changes(), cancel.getTranslatedKeyMessage()));
        }

        @Override public void tick() {
            if (batch != draft || !canUseDraft()) onClose();
        }

        @Override public void onClose() { client.gui.setScreen(null); }
        @Override public boolean isPauseScreen() { return false; }

        @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
            g.fill(0, 0, width, height, 0xb7101119);
            g.fill(x, y, x + body, y + 152, 0xff1f2834);
            g.fill(x, y, x + body, y + 2, 0xffc6a6ff);
            centered(g, title, y + 9, 0xfff4f0ff);
            centered(g, ruleLabel(batch.rule()), y + 24, 0xffd7c6ff);
            if (shown.rows().isEmpty()) {
                centered(g, text("empty", client.options.keyShift.getTranslatedKeyMessage(),
                        client.options.keyUse.getTranslatedKeyMessage()), y + 49, 0xffffce82);
            } else {
                centered(g, text("summary", shown.rows().size(), shown.additions(), shown.same()), y + 41, 0xffe6edf3);
                centered(g, overwrite ? text("replace_count", shown.replacements()) : text("remove_count", shown.removals()),
                        y + 54, 0xffffce82);
                centered(g, text("unavailable", shown.unloaded(), shown.invalid()), y + 67, 0xffb3c0d1);
            }
            if (stale) centered(g, text("stale"), y + 80, 0xffffce82);
            painted = shown;
            applyButton.active = shown.changes() > 0;
            super.extractRenderState(g, mx, my, delta);
        }

        private void centered(GuiGraphicsExtractor g, Component line, int at, int color) {
            g.centeredText(font, font.plainSubstrByWidth(line.getString(), body - 12), width / 2, at, color);
        }
    }
}

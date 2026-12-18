package dev.stashroute.client;

import dev.stashroute.compat.GuiCompat;
import dev.stashroute.compat.ClientUi;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** Direct in-mod editor for every StashRoute key mapping. */
final class StashRouteKeyBindingsScreen extends GuiCompat.BaseScreen {
    private static final String[] ACTIONS = {
            "held_deposit", "held_withdraw", "held_find", "checklist", "cancel", "regions",
            "batch_review", "batch_cancel_undo"
    };

    private final Screen parent;
    private final Button[] rows = new Button[ACTIONS.length];
    private int listening = -1;
    private int left, top, body, column;
    private Component notice;
    private boolean saveFailed;

    StashRouteKeyBindingsScreen(Screen parent) {
        super(Component.translatable("stashroute.config.keybindings_title"));
        this.parent = parent;
    }

    @Override protected void init() {
        body = Math.clamp(width - 24, 1, 360);
        left = (width - body) / 2;
        top = Math.max(3, (height - 144) / 2);
        int gap = 8;
        column = (body - gap) / 2;
        for (int i = 0; i < rows.length; i++) {
            final int action = i;
            int x = left + (i % 2) * (column + gap);
            int y = top + 20 + (i / 2) * 21;
            rows[i] = addRenderableWidget(Button.builder(bindingText(i), button -> {
                listening = action;
                notice = null;
                saveFailed = false;
                refreshRows();
            }).bounds(x, y, column, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(left + (body - 100) / 2, top + 105, 100, 20).build());
        setInitialFocus(rows[0]);
    }

    private Component bindingText(int index) {
        Component action = Component.translatable("stashroute.config.shortcut_name." + ACTIONS[index]);
        if (listening == index) return Component.translatable("stashroute.config.shortcut_waiting", action);
        KeyMapping[] mappings = StashRouteClient.shortcutMappings();
        if (index >= mappings.length) return action;
        return Component.translatable("stashroute.config.shortcut_binding", action,
                mappings[index].getTranslatedKeyMessage());
    }

    private void refreshRows() {
        for (int i = 0; i < rows.length; i++) rows[i].setMessage(bindingText(i));
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (listening < 0) return super.keyPressed(event);
        if (event.key() == InputConstants.KEY_ESCAPE) {
            listening = -1;
            notice = null;
            refreshRows();
            return true;
        }
        KeyMapping[] mappings = StashRouteClient.shortcutMappings();
        if (listening >= mappings.length) {
            listening = -1;
            refreshRows();
            return true;
        }
        KeyMapping mapping = mappings[listening];
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (!mayChangeBatchCancelBinding()) return true;
            mapping.setKey(InputConstants.UNKNOWN);
        } else if (event.key() != InputConstants.UNKNOWN.getValue()) {
            InputConstants.Key key = InputConstants.getKey(event);
            if (conflictingMapping(mapping, event)) {
                notice = Component.translatable("stashroute.config.shortcut_conflict", actionName(listening));
                refreshRows();
                return true;
            }
            if (!mayChangeBatchCancelBinding()) return true;
            mapping.setKey(key);
        } else {
            return true;
        }
        KeyMapping.resetMapping();
        listening = -1;
        notice = null;
        refreshRows();
        saveFailed = !ShortcutOptions.save(minecraft, mapping);
        return true;
    }

    private boolean conflictingMapping(KeyMapping mapping, KeyEvent event) {
        for (KeyMapping existing : minecraft.options.keyMappings) {
            if (existing != mapping && existing.matches(event)) return true;
        }
        return false;
    }

    private boolean mayChangeBatchCancelBinding() {
        if (listening != ACTIONS.length - 1 || StashRouteConfig.markLegacyBatchCancelBindingMigrationComplete()) return true;
        notice = Component.translatable("stashroute.config.key_migration_marker_failed");
        refreshRows();
        return false;
    }

    private Component actionName(int index) {
        return Component.translatable("stashroute.config.shortcut_name." + ACTIONS[index]);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, top + 6, 0xFFFFFFFF);
        graphics.centeredText(font, Component.translatable("stashroute.config.shortcut_hint"), width / 2,
                top + 127, 0xFFB3C0D1);
        if (saveFailed) graphics.centeredText(font, Component.translatable("stashroute.config.key_save_failed"),
                width / 2, top + 138, 0xFFFFA0A0);
        else if (notice != null) graphics.centeredText(font, notice, width / 2, top + 138, 0xFFFFA0A0);
    }

    @Override public void onClose() { ClientUi.setScreen(minecraft, parent); }
    @Override public boolean isPauseScreen() { return false; }
}

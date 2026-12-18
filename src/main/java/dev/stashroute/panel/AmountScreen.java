package dev.stashroute.panel;

import dev.stashroute.compat.GuiCompat;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stashroute.compat.ClientUi;
import dev.stashroute.panel.SelectionQueue.Target;
import dev.stashroute.panel.TransferOrder.Direction;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import static dev.stashroute.panel.PanelText.text;

/** Edit a count without moving any items. The caller owns validation and persistence. */
public final class AmountScreen extends GuiCompat.BaseScreen {
    private static final int AMOUNT_TEXT_LIMIT = 19;

    static long parseAmountInput(String value, long maximum) {
        return value.length() <= AMOUNT_TEXT_LIMIT ? SelectionQueue.parseAmount(value, maximum) : 0;
    }

    /** Direct world shortcut; Escape or Cancel returns to play without submitting an order. */
    public static Screen heldWithdrawal(ItemStack stack, BooleanSupplier valid, LongPredicate start) {
        return new AmountScreen(null, text("withdraw_amount"), ItemIdentity.of(stack), Long.MAX_VALUE, 0,
                false, valid, start, () -> false, () -> text("amount_stale"));
    }

    private final Screen owner;
    private final ItemStack item;
    private final long maximum;
    private final boolean existing, offerMaximum;
    private final BooleanSupplier valid;
    private final LongPredicate apply;
    private final BooleanSupplier remove;
    private final Supplier<Component> refusal;
    private String value;
    private Component notice;
    private EditBox amount;
    private int left, top, body, inputY, noticeY, buttonsY, paneBottom;

    AmountScreen(WarehouseScreen owner, Target target, ItemIdentity item, long maximum, long initial,
                 LongPredicate apply, Runnable remove) {
        this(owner, target.direction() == Direction.DEPOSIT ? text("deposit_amount") : text("withdraw_amount"),
                item, maximum, initial, true, owner::originalSession, apply,
                () -> { remove.run(); return true; }, () -> text("amount_stale"));
    }

    AmountScreen(Screen owner, Component title, ItemIdentity item, long maximum, long initial, boolean offerMaximum,
                 BooleanSupplier valid, LongPredicate apply, BooleanSupplier remove, Supplier<Component> refusal) {
        super(title);
        this.owner = owner;
        this.item = item.stack();
        this.maximum = maximum;
        this.existing = initial > 0;
        this.offerMaximum = offerMaximum;
        this.valid = valid;
        this.value = Long.toString(existing ? initial : 1);
        this.apply = apply;
        this.remove = remove;
        this.refusal = refusal;
    }

    @Override protected void init() {
        body = Math.min(272, width - 24);
        left = (width - body) / 2;
        int compact = offerMaximum ? 0 : 14;
        top = Math.max(5, (height - 126 + compact) / 2);
        inputY = top + 57 - compact;
        noticeY = top + 84 - compact;
        buttonsY = top + 101 - compact;
        paneBottom = top + 128 - compact;
        amount = new EditBox(font, left, inputY, body - (offerMaximum ? 49 : 0), 20, text("amount"));
        amount.setMaxLength(AMOUNT_TEXT_LIMIT + 1);
        amount.setValue(value);
        amount.setHighlightPos(0);
        amount.setResponder(updated -> {
            value = updated;
            notice = null;
        });
        addRenderableWidget(amount);
        if (offerMaximum) {
            addRenderableWidget(Button.builder(text("maximum"), b -> amount.setValue(Long.toString(maximum)))
                    .bounds(left + body - 45, inputY, 45, 20).build());
        }
        int baseWidth = (body - (existing ? 8 : 4)) / (existing ? 3 : 2);
        addRenderableWidget(Button.builder(text("apply"), b -> submit())
                .bounds(left, buttonsY, baseWidth, 20).build());
        if (existing) {
            addRenderableWidget(Button.builder(text("remove"), b -> {
                if (!current()) return;
                if (remove.getAsBoolean()) onClose();
                else notice = refusal.get();
            }).bounds(left + baseWidth + 4, buttonsY, baseWidth, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(left + body - baseWidth, buttonsY, baseWidth, 20).build());
        setInitialFocus(amount);
    }

    private void submit() {
        if (!current()) return;
        long count = parseAmountInput(value, maximum);
        if (count == 0) {
            notice = offerMaximum ? text("invalid_amount", maximum) : text("invalid_quantity");
        } else if (apply.test(count)) {
            onClose();
        } else {
            notice = refusal.get();
        }
    }

    private boolean current() {
        if (ClientUi.screen(minecraft) != this) return false;
        if (!valid.getAsBoolean()) {
            onClose();
            return false;
        }
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (amount.isFocused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left - 7, top - 5, left + body + 7, paneBottom, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 5, WarehouseScreen.INK);
        g.item(item, left + 2, top + 21);
        g.text(font, PanelText.fit(font, item.getHoverName(), body - 22), left + 22, top + 25, WarehouseScreen.INK, false);
        if (offerMaximum) g.text(font, PanelText.fit(font, text("range", maximum), body), left, top + 43, WarehouseScreen.MUTED, false);
        if (notice != null) g.text(font, PanelText.fit(font, notice, body), left, noticeY, WarehouseScreen.AMBER, false);
        super.extractRenderState(g, mouseX, mouseY, delta);
        if (mouseX >= left + 2 && mouseX < left + 18 && mouseY >= top + 21 && mouseY < top + 37) {
            g.setTooltipForNextFrame(font, item, mouseX, mouseY);
        } else if (notice != null && mouseX >= left && mouseX < left + body && mouseY >= noticeY && mouseY < noticeY + 10) {
            g.setTooltipForNextFrame(font, notice, mouseX, mouseY);
        }
    }

    @Override public void tick() { if (!valid.getAsBoolean()) onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (ClientUi.screen(minecraft) == this) ClientUi.setScreen(minecraft, valid.getAsBoolean() ? owner : null);
    }
}

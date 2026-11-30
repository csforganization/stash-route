package dev.stashroute.panel;

import dev.stashroute.panel.SelectionQueue.Target;
import dev.stashroute.panel.TransferOrder.Direction;
import java.util.function.LongPredicate;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import static dev.stashroute.panel.PanelText.text;

/** Amount input edits the queue, not either inventory. Returning restores the warehouse screen. */
final class AmountScreen extends Screen {
    private final WarehouseScreen owner;
    private final ItemStack item;
    private final long maximum;
    private final boolean existing;
    private final LongPredicate apply;
    private final Runnable remove;
    private String value;
    private Component notice;
    private EditBox amount;
    private int left, top, body;

    AmountScreen(WarehouseScreen owner, Target target, ItemIdentity item, long maximum, long initial,
                 LongPredicate apply, Runnable remove) {
        super(target.direction() == Direction.DEPOSIT
                ? text("deposit_amount", "Deposit amount", "存入数量")
                : text("withdraw_amount", "Withdraw amount", "取出数量"));
        this.owner = owner;
        this.item = item.stack();
        this.maximum = maximum;
        this.existing = initial > 0;
        this.value = Long.toString(existing ? initial : 1);
        this.apply = apply;
        this.remove = remove;
    }

    @Override protected void init() {
        body = Math.min(272, width - 24);
        left = (width - body) / 2;
        top = Math.max(5, (height - 126) / 2);
        amount = new EditBox(font, left, top + 57, body - 49, 20, text("amount", "Amount", "数量"));
        amount.setMaxLength(19);
        amount.setValue(value);
        amount.setHighlightPos(0);
        amount.setResponder(updated -> {
            value = updated;
            notice = null;
        });
        addRenderableWidget(amount);
        addRenderableWidget(Button.builder(text("maximum", "Max", "最大"), b -> amount.setValue(Long.toString(maximum)))
                .bounds(left + body - 45, top + 57, 45, 20).build());
        int baseWidth = (body - (existing ? 8 : 4)) / (existing ? 3 : 2);
        addRenderableWidget(Button.builder(text("apply", "Confirm", "确定"), b -> submit())
                .bounds(left, top + 101, baseWidth, 20).build());
        if (existing) {
            addRenderableWidget(Button.builder(text("remove", "Remove", "移除"), b -> {
                remove.run();
                onClose();
            }).bounds(left + baseWidth + 4, top + 101, baseWidth, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(left + body - baseWidth, top + 101, baseWidth, 20).build());
        setInitialFocus(amount);
    }

    private void submit() {
        long count = SelectionQueue.parseAmount(value, maximum);
        if (count == 0) {
            notice = text("invalid_amount", "Enter a whole number from 1 to %s.", "请输入 1 至 %s 的整数。", maximum);
        } else if (apply.test(count)) {
            onClose();
        } else {
            notice = text("amount_stale", "Source changed; return and select again.", "来源已变化，请返回并重新选择。");
        }
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (amount.isFocused() && (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, WarehouseScreen.BACKDROP);
        g.fill(left - 7, top - 5, left + body + 7, top + 128, WarehouseScreen.SURFACE);
        g.centeredText(font, title, width / 2, top + 5, WarehouseScreen.INK);
        g.item(item, left + 2, top + 21);
        g.text(font, PanelText.fit(font, item.getHoverName(), body - 22), left + 22, top + 25, WarehouseScreen.INK, false);
        g.text(font, PanelText.fit(font, text("range", "Available: %s", "可选数量：%s", maximum), body),
                left, top + 43, WarehouseScreen.MUTED, false);
        if (notice != null) g.text(font, PanelText.fit(font, notice, body), left, top + 84, WarehouseScreen.AMBER, false);
        super.extractRenderState(g, mouseX, mouseY, delta);
        if (mouseX >= left + 2 && mouseX < left + 18 && mouseY >= top + 21 && mouseY < top + 37) {
            g.setTooltipForNextFrame(font, item, mouseX, mouseY);
        }
    }

    @Override public void tick() { if (!owner.originalSession()) onClose(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.gui.setScreen(owner.originalSession() ? owner : null); }
}

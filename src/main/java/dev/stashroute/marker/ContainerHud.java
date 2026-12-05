package dev.stashroute.marker;

import dev.stashroute.compat.ClientUi;
import dev.stashroute.panel.WarehouseCatalog;
import dev.stashroute.client.ItemTileRenderer;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntBinaryOperator;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static dev.stashroute.marker.ContainerHudLayout.CELL;
import static dev.stashroute.marker.ContainerHudLayout.HEADER;
import static dev.stashroute.marker.ContainerHudLayout.MARGIN;

/** Read-only cache preview for the physical classified container under the vanilla crosshair. */
public final class ContainerHud {
    private static final int TEXT = 0xfff2f6fb;
    private static final int MUTED = 0xffb5c5d8;
    private static final String MOD_CATEGORY = "mod_namespace/";
    private StoredContainer lastEntry;
    private Preview preview;

    private record Preview(MarkerStatus state, List<WarehouseCatalog.Entry> items, List<Identifier> ruleIds) {}

    private ContainerHud() {}

    public static void register(Supplier<WarehouseStore.Bucket> bucket, Supplier<ClientLevel> boundLevel,
                                IntBinaryOperator previewRightBound) {
        var hud = new ContainerHud();
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("stashroute", "container_preview"),
                (graphics, delta) -> hud.extract(graphics, bucket.get(), boundLevel.get(), previewRightBound.applyAsInt(graphics.guiWidth(), graphics.guiHeight())));
    }

    private void extract(GuiGraphicsExtractor g, WarehouseStore.Bucket bucket, ClientLevel level, int reservedRight) {
        var client = Minecraft.getInstance();
        var player = client.player;
        var connection = client.getConnection();
        if (bucket == null || level == null || level != client.level || player == null || player.level() != level
                || connection == null || connection.getLevel() != level || ClientUi.screen(client) != null || ClientUi.hudHidden(client)
                || client.getCameraEntity() != player || !client.options.getCameraType().isFirstPerson()
                || !(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || hit.isWorldBorderHit() || !player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) {
            return;
        }
        var key = ContainerResolver.resolve(level, hit.getBlockPos()).orElse(null);
        StoredContainer entry = key == null ? null : bucket.entry(key);
        if (entry == null) return;
        if (entry != lastEntry) {
            lastEntry = entry;
            var slots = entry.slots();
            preview = new Preview(MarkerStatus.fromSlots(slots), slots == null ? List.of()
                    : WarehouseCatalog.fromSlots(List.of(slots)).entries(),
                    entry.rule().ids().stream().sorted(Comparator.comparing(Identifier::toString)).limit(5).toList());
        }
        var layout = ContainerHudLayout.fit(g.guiWidth(), g.guiHeight(), preview.items().size(), reservedRight).orElse(null);
        if (layout == null) return;
        Component name = level.getBlockState(hit.getBlockPos()).getBlock().getName();
        if (key.second() != null) name = label("double", name);
        draw(g, client.font, layout, name, entry.rule(), preview);
    }

    private static void draw(GuiGraphicsExtractor g, Font font, ContainerHudLayout layout, Component name,
                             Rule rule, Preview preview) {
        int x = layout.x(), y = layout.y(), w = layout.width(), h = layout.height();
        int light = preview.state().color();
        g.fill(x + 2, y + 3, x + w + 2, y + h + 3, 0x90000000);
        g.fillGradient(x, y, x + w, y + h, 0xf5222e3c, 0xf1101720);
        g.fill(x, y, x + w, y + 1, 0xff40516a);
        g.fill(x, y, x + 2, y + h, light);
        g.fill(x + 2, y + 1, x + w, y + 17, 0x683e516a);
        line(g, font, name, x + MARGIN, y + 5, w - MARGIN * 2, TEXT);
        line(g, font, ruleTitle(rule), x + MARGIN, y + 21, w - MARGIN * 2, TEXT);
        line(g, font, ruleDetails(rule, preview.ruleIds()), x + MARGIN, y + 32, w - MARGIN * 2, MUTED);
        line(g, font, label("state." + preview.state().name().toLowerCase(Locale.ROOT)),
                x + MARGIN, y + 43, w - MARGIN * 2, light);

        for (int i = 0; i < layout.visible(); i++) {
            var item = preview.items().get(i);
            int left = x + MARGIN + i % layout.columns() * CELL;
            int top = y + HEADER + i / layout.columns() * CELL;
            g.fill(left, top, left + CELL - 1, top + CELL - 1, 0xff141e2b);
            g.fill(left, top, left + CELL - 1, top + 1, 0xff36455a);
            ItemTileRenderer.stockIcon(g, item.stack(), item.contentBadge(), left + 2, top + 1);
            String count = Long.toString(item.amount());
            g.pose().pushMatrix().translate(left + CELL - 2, top + 12).scale(.75f);
            g.fill(-font.width(count) - 2, 0, 1, 10, 0xe0101720);
            g.text(font, count, -font.width(count), 0, TEXT);
            g.pose().popMatrix();
        }
        int hidden = preview.items().size() - layout.visible();
        if (hidden > 0) line(g, font, label("more", hidden), x + MARGIN, y + h - 10, w - MARGIN * 2, MUTED);
    }

    private static Component ruleTitle(Rule rule) {
        var mode = Component.translatable("stashroute.rule." + rule.mode().name().toLowerCase(Locale.ROOT));
        return rule.mode() == Rule.Mode.STACK_SIZE ? label("stack_size", mode, rule.maxStackSize())
                : label("rule", mode, rule.ids().size());
    }

    private static Component ruleDetails(Rule rule, List<Identifier> ids) {
        if (rule.mode() == Rule.Mode.STACK_SIZE) return label("deposit_only");
        if (ids.isEmpty()) return label(rule.mode() == Rule.Mode.BLACKLIST ? "all_items" : "no_items");
        return Component.literal(ids.stream().map(id -> ruleName(rule.mode(), id)).collect(Collectors.joining(" · "))
                + (rule.ids().size() > 5 ? " …" : ""));
    }

    private static String ruleName(Rule.Mode mode, Identifier id) {
        if (mode != Rule.Mode.CATEGORY) {
            return BuiltInRegistries.ITEM.getOptional(id).map(item -> item.getDefaultInstance().getHoverName().getString())
                    .orElseGet(id::toString);
        }
        if (id.getNamespace().equals("stashroute") && id.getPath().startsWith(MOD_CATEGORY)) {
            String namespace = id.getPath().substring(MOD_CATEGORY.length());
            return FabricLoader.getInstance().getModContainer(namespace)
                    .map(mod -> mod.getMetadata().getName()).orElse(namespace);
        }
        return BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(id).map(CreativeModeTab::getDisplayName)
                .map(Component::getString).orElseGet(id::toString);
    }

    private static void line(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int w, int color) {
        String value = text.getString();
        if (font.width(value) > w) value = font.plainSubstrByWidth(value, w - font.width("…")) + "…";
        g.text(font, value, x, y, color);
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("stashroute.hud." + key, args);
    }
}

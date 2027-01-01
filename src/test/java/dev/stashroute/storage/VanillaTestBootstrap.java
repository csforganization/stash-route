package dev.stashroute.storage;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;

/** Headless registry fixture for the real 26.2 ItemStack and codec; not included in the mod. */
public final class VanillaTestBootstrap {
    private static final Set<String> FIXTURE_ITEMS = Set.of("diamond", "emerald", "ender_pearl", "iron_pickaxe", "stone", "shulker_box", "red_shulker_box", "blue_shulker_box", "bundle", "chest", "stonecutter", "crafting_table");
    private static boolean initialized;

    private VanillaTestBootstrap() {}

    public static synchronized void initialize() {
        if (initialized) {
            return;
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try {
            // Game startup binds item defaults after Bootstrap. Plain JUnit does not start the game.
            Field components = Arrays.stream(Holder.Reference.class.getDeclaredFields())
                    .filter(field -> !Modifier.isStatic(field.getModifiers()) && field.getType() == DataComponentMap.class)
                    .findFirst().orElseThrow(() -> new AssertionError("No component map field on the 26.2 holder"));
            components.setAccessible(true);
            for (var holder : BuiltInRegistries.ITEM.listElements().toList()) {
                var id = BuiltInRegistries.ITEM.getKey(holder.value());
                String path = id.getPath();
                if (!"minecraft".equals(id.getNamespace()) || !FIXTURE_ITEMS.contains(path) || components.get(holder) != null) {
                    continue;
                }
                int maxStackSize = switch (path) {
                    case "iron_pickaxe", "shulker_box", "red_shulker_box", "blue_shulker_box", "bundle" -> 1;
                    case "ender_pearl" -> 16;
                    default -> 64;
                };
                String translation = (path.equals("stone") ? "block.minecraft." : "item.minecraft.") + path;
                var defaults = DataComponentMap.builder()
                        .set(DataComponents.ITEM_NAME, Component.translatable(translation))
                        .set(DataComponents.MAX_STACK_SIZE, maxStackSize);
                if (path.equals("iron_pickaxe")) {
                    defaults.set(DataComponents.MAX_DAMAGE, 250).set(DataComponents.DAMAGE, 0);
                }
                components.set(holder, defaults.build());
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Cannot install item components into the 26.2 test registries", e);
        }
        initialized = true;
    }
}

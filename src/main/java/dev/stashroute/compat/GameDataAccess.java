package dev.stashroute.compat;

import com.mojang.serialization.Codec;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.phys.BlockHitResult;

/** Typed access to vanilla data whose accessors changed in Minecraft 26.3. */
public final class GameDataAccess {
    private GameDataAccess() {}

    public static void swingMainHand(LocalPlayer player) {
        player.swing(InteractionHand.MAIN_HAND);
    }

    public static Codec<Recipe<?>> recipeCodec() { return Recipe.CODEC; }

    public static boolean testCondition(ResourceCondition condition, HolderLookup.Provider registries) {
        return condition.test(new RegistryOps.RegistryInfoLookup() {
            @Override public <T> Optional<RegistryOps.RegistryInfo<T>> lookup(ResourceKey<? extends Registry<? extends T>> key) {
                return registries.lookup(key).map(RegistryOps.RegistryInfo::fromRegistryLookup);
            }
        });
    }

    public static int chunkX(ClientboundLevelChunkWithLightPacket packet) { return packet.getX(); }
    public static int chunkZ(ClientboundLevelChunkWithLightPacket packet) { return packet.getZ(); }
    public static BlockHitResult hit(ServerboundUseItemOnPacket packet) { return packet.getHitResult(); }
    public static int sequence(ServerboundUseItemOnPacket packet) { return packet.getSequence(); }
    public static int sequence(ServerboundUseItemPacket packet) { return packet.getSequence(); }
    /** Preserve empty slots and slot order; these copies are used for authoritative writeback checks. */
    public static Stream<ItemStack> indexedCopies(ItemContainerContents contents) { return contents.allItemsCopyStream(); }
}

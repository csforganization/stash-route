package dev.stashroute.compat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.phys.BlockHitResult;

/** Minecraft 26.3 record accessors and ordered container copies. */
public final class GameDataAccess {
    private GameDataAccess() {}

    public static void swingMainHand(LocalPlayer player) {
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
    }

    public static Codec<Recipe<?>> recipeCodec() { return Recipe.DIRECT_CODEC; }

    public static boolean testCondition(ResourceCondition condition, HolderLookup.Provider registries) {
        // Fabric asks for a RegistryInfoLookup on 26.3 and a HolderGetter.Provider on 26.4.
        // Both lookups are backed by the active connection's registry getters.
        return condition.test(registries.createSerializationContext(JsonOps.INSTANCE)::getter);
    }

    public static int chunkX(ClientboundLevelChunkWithLightPacket packet) { return packet.x(); }
    public static int chunkZ(ClientboundLevelChunkWithLightPacket packet) { return packet.z(); }
    public static BlockHitResult hit(ServerboundUseItemOnPacket packet) { return packet.hitResult(); }
    public static int sequence(ServerboundUseItemOnPacket packet) { return packet.sequence(); }
    public static int sequence(ServerboundUseItemPacket packet) { return packet.sequence(); }
    public static Stream<ItemStack> indexedCopies(ItemContainerContents contents) { return contents.itemCopies(); }
}

package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class OptionalInventoryBridgesTest {
    @Test void readableLocksEnableCompactionEvenWhenEmptyButUnreadableLocksProtectEverySlot() {
        assertFalse(InventoryProfilesSlots.Policy.VANILLA.compact());
        assertTrue(InventoryProfilesSlots.Policy.VANILLA.locked().isEmpty());
        assertTrue(InventoryProfilesSlots.fromLocks(List.of()).compact());
        assertEquals(Set.of(0, 8, 35), InventoryProfilesSlots.fromLocks(List.of(0, 8, 8, 35)).locked());
        for (Object invalid : Arrays.asList(null, Set.of(0), List.of(4, "8"), List.of(-1), List.of(36))) {
            var policy = InventoryProfilesSlots.fromLocks(invalid);
            assertFalse(policy.compact());
            for (int index = 0; index < TransferMenu.PLAYER_SLOTS; index++) assertTrue(policy.isLocked(index));
        }
    }

    @Test void portableOpenRequiresTheExpectedPayloadChannelAndSendSignature() throws Exception {
        assertNotNull(QuickOpen.opener(Matching.class));
        assertNull(QuickOpen.opener(OtherChannel.class));
        assertNull(QuickOpen.opener(InstanceSender.class));
        assertNull(QuickOpen.opener(Object.class));
    }

    public abstract static class Matching implements CustomPacketPayload {
        public static final Type<Matching> OPEN_SHULKER_PACKET_ID = new Type<>(Identifier.fromNamespaceAndPath("quickshulker", "open_shulker_packet"));
        public static void sendOpenPacket(int slot) { throw new AssertionError("A capability probe must not send"); }
    }

    public abstract static class OtherChannel extends Matching {
        public static final Type<OtherChannel> OPEN_SHULKER_PACKET_ID = new Type<>(Identifier.fromNamespaceAndPath("quickshulker", "other"));
    }

    public abstract static class InstanceSender implements CustomPacketPayload {
        public void sendOpenPacket(int slot) { throw new AssertionError(); }
    }
}

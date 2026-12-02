package dev.stashroute.qa;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ContainerInput;

/** Observes actual client packet dispatch without altering it. */
public final class TransferClickProbe {
    record Counts(int pickup, int quickMove, int other) {}
    private static boolean armed;
    private static int pickup, quickMove, other, craftingResultQuickMoves;
    private static long first, last;
    private static final java.util.Map<Integer, Sample> samples = new java.util.HashMap<>();
    record Sample(boolean portable, int count, long first, long last) {
        long spanMs() { return (last - first) / 1_000_000; }
    }
    private TransferClickProbe() {}

    static void begin() {
        pickup = quickMove = other = craftingResultQuickMoves = 0;
        first = last = 0;
        samples.clear();
        armed = true;
    }
    static Sample largest(boolean portable) {
        return samples.values().stream().filter(s -> s.portable() == portable)
                .max(java.util.Comparator.comparingInt(Sample::count)).orElseThrow();
    }
    static void reportBurst(String task, boolean portable) {
        var sample = largest(portable);
        if (sample.count() < 2 || sample.spanMs() >= 40) {
            throw new AssertionError(task + " did not batch on one menu: " + sample);
        }
        System.out.println("STASHROUTE_QA_EXACT_BURST_PASS task=" + task + " portable=" + portable
                + " clicks=" + sample.count() + " dispatchMs=" + sample.spanMs());
    }
    static long dispatchSpanMs() { return (last - first) / 1_000_000; }
    static Counts end() {
        armed = false;
        return new Counts(pickup, quickMove, other);
    }
    static int craftingResultQuickMoves() { return craftingResultQuickMoves; }
    public static void sent(ServerboundContainerClickPacket packet, boolean crafting, boolean portable) {
        if (!armed || packet.containerId() <= 0) return;
        if (crafting && packet.slotNum() == 0 && packet.containerInput() == ContainerInput.QUICK_MOVE) craftingResultQuickMoves++;
        last = System.nanoTime();
        if (!crafting) {
            var sample = samples.get(packet.containerId());
            samples.put(packet.containerId(), sample == null ? new Sample(portable, 1, last, last)
                    : new Sample(portable, sample.count() + 1, sample.first(), last));
        }
        if (first == 0) first = last;
        switch (packet.containerInput()) {
            case PICKUP -> pickup++;
            case QUICK_MOVE -> quickMove++;
            default -> other++;
        }
    }
}

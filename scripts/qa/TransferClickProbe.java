package dev.stashroute.qa;

import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ContainerInput;

/** Observes actual client packet dispatch without altering it. */
public final class TransferClickProbe {
    record Counts(int pickup, int quickMove, int other) {}
    private static boolean armed;
    private static int pickup, quickMove, other, craftingResultQuickMoves, craftingResultPickups;
    private static final java.util.Set<Integer> craftingMenus = new java.util.HashSet<>();
    private static long firstCraft, lastCraft, previousResultPickup;
    private static int craftingClicks, resultWave, largestResultWave, portableQuickMoves;
    private static final long WAVE_GAP_NANOS = 5_000_000L;
    private static long first, last;
    private static final java.util.Map<Integer, Sample> samples = new java.util.HashMap<>();
    record Sample(boolean portable, int count, long first, long last) {
        long spanMs() { return (last - first) / 1_000_000; }
    }
    private TransferClickProbe() {}

    static void begin() {
        pickup = quickMove = other = craftingResultQuickMoves = craftingResultPickups = craftingClicks = 0;
        first = last = firstCraft = lastCraft = previousResultPickup = 0;
        resultWave = largestResultWave = portableQuickMoves = 0;
        samples.clear();
        craftingMenus.clear();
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
    static int craftingResultPickups() { return craftingResultPickups; }
    static int largestResultWave() { return largestResultWave; }
    static int craftingMenus() { return craftingMenus.size(); }
    static int craftingClicks() { return craftingClicks; }
    static long craftingSpanMs() { return (lastCraft - firstCraft) / 1_000_000; }
    static long portableMenus() { return samples.values().stream().filter(Sample::portable).count(); }
    static int portableQuickMoves() { return portableQuickMoves; }

    public static void sent(ServerboundContainerClickPacket packet, int craftResult, boolean portable) {
        if (!armed || packet.containerId() <= 0) return;
        last = System.nanoTime();
        if (craftResult >= 0) {
            craftingClicks++;
            if (firstCraft == 0) firstCraft = last;
            lastCraft = last;
            craftingMenus.add(packet.containerId());
            if (packet.slotNum() == craftResult && packet.containerInput() == ContainerInput.QUICK_MOVE) craftingResultQuickMoves++;
            if (packet.slotNum() == craftResult && packet.containerInput() == ContainerInput.PICKUP) {
                craftingResultPickups++;
                resultWave = previousResultPickup != 0 && last - previousResultPickup < WAVE_GAP_NANOS ? resultWave + 1 : 1;
                largestResultWave = Math.max(largestResultWave, resultWave);
                previousResultPickup = last;
            } else previousResultPickup = 0;
        } else {
            if (portable && packet.containerInput() == ContainerInput.QUICK_MOVE) portableQuickMoves++;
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

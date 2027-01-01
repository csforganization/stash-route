package dev.stashroute.storage;

/**
 * Vanilla OpenScreen carries neither a use sequence nor a position. Accept one timely open only
 * when no other potentially menu-opening send precedes or overlaps it. The vanilla prediction
 * ACK is an ordering fence: the server processes uses and sends any synchronous opens before
 * sending the cumulative ACK. An ordered stats request/response can also settle a previous
 * interaction without opening a block. Wall-clock expiry alone never clears outstanding work.
 */
final class PendingMenuOpen<T> {
    private static final int MAX_OPEN_TICKS = 12;
    private static final long MAX_OPEN_NANOS = 750_000_000L;
    static final int AUTOMATIC_OPEN_TICKS = 100;
    private static final long AUTOMATIC_OPEN_NANOS = AUTOMATIC_OPEN_TICKS * 50_000_000L;
    private static final int ACK_GRACE_TICKS = 10;

    private boolean outstanding;
    private int firstSequence;
    private int latestSequence;
    private int requiredAck;
    private int retiredMin;
    private int retiredMax;
    // Vanilla replies once per REQUEST_STATS, in order on the server thread. Track older
    // requests too: a reply to a request made before the last use is not a barrier for it.
    private int pendingStats;
    private int repliesToFence;
    private long candidateTick;
    private long candidateNanos;
    private boolean automatic;
    private T candidate;

    /** Null records a competing action that is ineligible to bind an incoming screen. */
    void observe(T possible, int sequence, long tick, long now) {
        observe(possible, sequence, tick, now, false);
    }

    void observe(T possible, int sequence, long tick, long now, boolean automatic) {
        if (sequence <= 0) {
            observeUnsequenced();
            return;
        }
        repliesToFence = 0;
        if (sequence <= latestSequence) {
            // Unexpected reuse before an ACK is indistinguishable from a sequence-domain change.
            changeSequenceDomain();
        }
        candidate = outstanding ? null : possible;
        this.automatic = automatic;
        candidateTick = tick;
        candidateNanos = now;
        outstanding = true;
        if (firstSequence == 0) {
            firstSequence = sequence;
        }
        latestSequence = sequence;
        requiredAck = sequence;
    }

    void observeUnsequenced() {
        repliesToFence = 0;
        outstanding = true;
        requiredAck = 0; // An ACK for an earlier send cannot fence this later action.
        cancelCandidate();
    }

    void acknowledge(int sequence) {
        if (sequence <= 0 || sequence != requiredAck
                || (retiredMin != 0 && sequence >= retiredMin && sequence <= retiredMax)) {
            return;
        }
        settle();
        retiredMin = retiredMax = 0;
    }

    /** A block action can be the last sequence in a cumulative ACK, without opening a menu. */
    void observeBlockAction(int sequence) {
        if (!outstanding || sequence <= 0 || sequence <= latestSequence) return;
        if (firstSequence == 0) firstSequence = sequence;
        latestSequence = requiredAck = sequence;
    }

    boolean needsStatsRequest(long tick) {
        return outstanding && repliesToFence == 0 && (requiredAck == 0 || tick - candidateTick >= ACK_GRACE_TICKS);
    }

    void statsRequested() {
        pendingStats++;
        if (outstanding && repliesToFence == 0) repliesToFence = pendingStats;
    }

    void statsReceived() {
        if (pendingStats == 0) return;
        pendingStats--;
        // Keep the retired sequence range: the server can flush a queued block ACK
        // after the stats response, including after a client level change.
        if (repliesToFence > 0 && --repliesToFence == 0) settle();
    }

    boolean mayBeginUse() {
        return !outstanding;
    }

    T consume(long tick, long now) {
        expire(tick, now);
        T current = candidate;
        candidate = null;
        return current;
    }

    T candidate() {
        return candidate;
    }

    void cancelCandidate() {
        candidate = null;
    }

    void expire(long tick, long now) {
        if (candidate == null) return;
        // A queued use owns one exact target until the controller's open deadline.
        // A manual use only has the short correlation window, even when a job starts later.
        long ticks = tick - candidateTick, nanos = now - candidateNanos;
        if (automatic ? ticks < 0 || ticks >= AUTOMATIC_OPEN_TICKS || nanos < 0 || nanos > AUTOMATIC_OPEN_NANOS
                      : !fresh(candidateTick, tick, nanos)) {
            cancelCandidate();
        }
    }

    /**
     * A replacement ClientLevel can start its prediction sequences again at 1. Ignore ACKs in the
     * range of unresolved old sequences until an unambiguous later ACK fences the connection. The
     * retired bounds deliberately over-approximate potentially reused sequences across changes.
     */
    void changeSequenceDomain() {
        cancelCandidate();
        repliesToFence = 0;
        if (firstSequence != 0) {
            retiredMin = retiredMin == 0 ? firstSequence : Math.min(retiredMin, firstSequence);
            retiredMax = Math.max(retiredMax, latestSequence);
        }
        firstSequence = 0;
        latestSequence = 0;
        requiredAck = 0;
    }

    private void settle() {
        outstanding = false;
        firstSequence = 0;
        latestSequence = 0;
        requiredAck = 0;
        repliesToFence = 0;
        cancelCandidate();
    }

    /** Only a connection replacement can discard in-flight stats requests. */
    void clear() {
        settle();
        pendingStats = 0;
        retiredMin = retiredMax = 0;
    }

    static boolean fresh(long startedTick, long tick, long elapsedNanos) {
        long elapsedTicks = tick - startedTick;
        return elapsedTicks >= 0 && elapsedTicks <= MAX_OPEN_TICKS && elapsedNanos >= 0 && elapsedNanos <= MAX_OPEN_NANOS;
    }
}

package dev.stashroute.storage;

/**
 * Vanilla OpenScreen carries neither a use sequence nor a position. Accept one timely open only
 * when no other potentially menu-opening send precedes or overlaps it. The vanilla prediction
 * ACK is an ordering fence: the server processes uses and sends any synchronous opens before
 * sending the cumulative ACK. Wall-clock expiry only removes a candidate, never outstanding work.
 */
final class PendingMenuOpen<T> {
    private static final int MAX_OPEN_TICKS = 12;
    private static final long MAX_OPEN_NANOS = 750_000_000L;

    private boolean outstanding;
    private int firstSequence;
    private int latestSequence;
    private int requiredAck;
    private int retiredMin;
    private int retiredMax;
    private long candidateTick;
    private long candidateNanos;
    private T candidate;

    /** Null records a competing action that is ineligible to bind an incoming screen. */
    void observe(T possible, int sequence, long tick, long now) {
        if (sequence <= 0) {
            observeUnsequenced();
            return;
        }
        if (sequence <= latestSequence) {
            // Unexpected reuse before an ACK is indistinguishable from a sequence-domain change.
            changeSequenceDomain();
        }
        candidate = outstanding ? null : possible;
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
        outstanding = true;
        requiredAck = 0; // An ACK for an earlier send cannot fence this later action.
        cancelCandidate();
    }

    void acknowledge(int sequence) {
        if (sequence <= 0 || sequence != requiredAck
                || (retiredMin != 0 && sequence >= retiredMin && sequence <= retiredMax)) {
            return;
        }
        clear();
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
        if (candidate != null && !fresh(candidateTick, tick, now - candidateNanos)) {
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
        if (firstSequence != 0) {
            retiredMin = retiredMin == 0 ? firstSequence : Math.min(retiredMin, firstSequence);
            retiredMax = Math.max(retiredMax, latestSequence);
        }
        firstSequence = 0;
        latestSequence = 0;
        requiredAck = 0;
    }

    /** Only transport replacement or an unambiguous ordering fence clears outstanding work. */
    void clear() {
        outstanding = false;
        firstSequence = 0;
        latestSequence = 0;
        requiredAck = 0;
        retiredMin = 0;
        retiredMax = 0;
        cancelCandidate();
    }

    static boolean fresh(long startedTick, long tick, long elapsedNanos) {
        long elapsedTicks = tick - startedTick;
        return elapsedTicks >= 0 && elapsedTicks <= MAX_OPEN_TICKS && elapsedNanos >= 0 && elapsedNanos <= MAX_OPEN_NANOS;
    }
}

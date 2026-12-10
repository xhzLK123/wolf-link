package dev.wolflink.transport;

import java.util.concurrent.TimeUnit;

/** A bounded window for feedback from absolute commands already sent over the ordered socket. */
final class StrengthAcknowledgements {
    static final long TIMEOUT_NANOS = TimeUnit.MILLISECONDS.toNanos(350);
    private int targetA;
    private int targetB;
    private int outstandingA;
    private int outstandingB;
    private boolean sent;
    private boolean awaiting;
    private long deadline;

    void sent(int strengthA, int strengthB, long now) {
        AppProtocol.requireStrength(strengthA);
        AppProtocol.requireStrength(strengthB);
        if (!sent || targetA != strengthA || targetB != strengthB) {
            // Neither a new target nor repeated transmissions may extend an older unconfirmed window.
            if (!awaiting) deadline = now + TIMEOUT_NANOS;
            awaiting = true;
        }
        outstandingA = Math.max(outstandingA, strengthA);
        outstandingB = Math.max(outstandingB, strengthB);
        targetA = strengthA;
        targetB = strengthB;
        sent = true;
    }

    boolean accept(AppProtocol.Strength report) {
        if (report.actualA() > Math.min(outstandingA, Math.min(report.softA(), AppProtocol.MAX_STRENGTH))
                || report.actualB() > Math.min(outstandingB, Math.min(report.softB(), AppProtocol.MAX_STRENGTH))) {
            return false;
        }
        if (report.actualA() == targetA && report.actualB() == targetB) {
            // Acknowledging the latest pair invalidates every older/higher allowance, including after stop.
            outstandingA = targetA;
            outstandingB = targetB;
            awaiting = false;
        }
        return true;
    }

    boolean expired(long now) { return awaiting && now - deadline >= 0; }
}

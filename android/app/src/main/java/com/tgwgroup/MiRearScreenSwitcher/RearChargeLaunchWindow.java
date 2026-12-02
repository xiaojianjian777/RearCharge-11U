package com.tgwgroup.MiRearScreenSwitcher;

/** Service-owned retry budget: an Activity may disappear without ending this window. */
final class RearChargeLaunchWindow {
    private long session = -1, deadline, nextAttempt, queueDeadline;
    private long revision;
    private int attempts;
    private boolean recovery, inFlight, began;

    synchronized void start(long token, long now, boolean lockRecovery) {
        if (active(token, now)) return;
        revision++;
        session = token;
        deadline = now + 12000;
        nextAttempt = now;
        attempts = 0;
        inFlight = false;
        began = false;
        recovery = lockRecovery;
    }
    synchronized boolean active(long token, long now) {
        return session == token && now < (inFlight && !began ? queueDeadline : deadline);
    }
    synchronized long ticket() { return revision; }
    synchronized boolean active(long token, long ticket, long now) {
        return revision == ticket && active(token, now);
    }
    synchronized boolean isRecovery() { return recovery; }
    synchronized boolean claim(long token, long now, boolean plugged, boolean enabled,
            boolean keepOn, boolean locked, boolean visible) {
        if (!active(token, now) || inFlight || attempts >= 4 || now < nextAttempt || !plugged || !enabled
                || visible || (recovery && (!keepOn || !locked))) return false;
        attempts++;
        inFlight = true;
        queueDeadline = now + 45000;
        return true;
    }
    synchronized boolean enterWorker(long token, long ticket, long now) {
        if (!inFlight || !active(token, ticket, now)) return false;
        if (!began) {
            began = true;
            deadline = now + 12000;
        }
        return true;
    }
    synchronized void finished(long token, long ticket, long now) {
        if (session != token || revision != ticket) return;
        inFlight = false;
        nextAttempt = now + Math.min(2000, 500L * attempts);
    }
    synchronized void cancel() { revision++; session = -1; inFlight = false; }
}

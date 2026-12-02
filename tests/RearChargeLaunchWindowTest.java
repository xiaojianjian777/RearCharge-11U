package com.tgwgroup.MiRearScreenSwitcher;

public final class RearChargeLaunchWindowTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        RearChargeLaunchWindow window = new RearChargeLaunchWindow();
        window.start(1, 1000, false);
        check(window.claim(1, 1000, true, true, false, false, false), "plug launch does not require keep-on or a locked front");
        check(window.enterWorker(1, window.ticket(), 1000), "first worker starts confirmation");
        check(!window.claim(1, 1001, true, true, false, false, false), "an in-flight launch cannot be duplicated");
        window.finished(1, window.ticket(), 1100);
        check(!window.claim(1, 1200, true, true, false, false, false), "retry has a bounded backoff");
        check(window.claim(1, 1600, true, true, false, false, false), "a hidden page remains eligible for retry");
        window.finished(1, window.ticket(), 1600);
        check(!window.claim(1, 3000, true, true, true, true, true), "actually visible page is not relaunched");
        window.cancel();
        check(!window.claim(1, 4000, true, true, true, true, false), "unplug cancellation invalidates queued work");
        window.start(2, 5000, true);
        check(!window.claim(1, 5000, true, true, true, true, false), "old session cannot recover after replug");
        check(!window.claim(2, 5000, true, true, true, false, false), "lock recovery waits for a confirmed lock");
        check(!window.claim(2, 5000, true, true, false, true, false), "brief-display mode does not recover after lock");
        check(!window.claim(2, 5000, false, true, true, true, false), "disconnected power cannot recover");
        check(!window.claim(2, 5000, true, false, true, true, false), "disabled auto-display cannot recover");
        check(window.claim(2, 5000, true, true, true, true, false), "service can recover a missing or destroyed activity");
        check(window.enterWorker(2, window.ticket(), 5000), "recovery worker starts confirmation");
        for (int i = 1; i < 4; i++) {
            window.finished(2, window.ticket(), 5000 + (i - 1) * 2500);
            check(window.claim(2, 5000 + i * 2500, true, true, true, true, false), "bounded retry " + i);
        }
        window.finished(2, window.ticket(), 12500);
        check(!window.claim(2, 15000, true, true, true, true, false), "no endless relaunch loop");
        window.start(2, 15000, true);
        check(!window.claim(2, 15000, true, true, true, true, false), "duplicate lock event does not reset retry budget");
        check(!window.active(2, 18000), "lock recovery expires even if the keyguard never settles");
        window.start(3, 20000, false);
        window.finished(2, window.ticket(), 20000);
        check(window.claim(3, 20000, true, true, false, false, false), "stale completion cannot delay the new session");
        check(window.active(3, 40000), "waiting behind an old remote call must not exhaust replug confirmation time");
        check(window.enterWorker(3, window.ticket(), 40000), "queued replug starts its confirmation window when work actually begins");
        window.finished(3, window.ticket(), 40100);
        check(window.active(3, 51000) && !window.active(3, 53000), "actual launch has a bounded confirmation deadline");
        window.start(4, 60000, false);
        window.claim(4, 60000, true, true, false, false, false);
        window.cancel();
        check(!window.enterWorker(4, window.ticket(), 80000), "unplug prevents a queued task from starting");
        window.start(5, 90000, false);
        window.claim(5, 90000, true, true, false, false, false);
        check(!window.active(5, 136000), "even a blocked worker queue has a time limit");
        window.start(7, 200000, false);
        window.claim(7, 200000, true, true, true, true, false);
        long canceledTicket = window.ticket();
        window.cancel();
        window.start(7, 201000, true);
        window.claim(7, 201000, true, true, true, true, false);
        long newTicket = window.ticket();
        check(!window.enterWorker(7, canceledTicket, 201001), "old queued work cannot enter a later window of the SAME plug session");
        check(!window.active(7, canceledTicket, 201001), "old callback cannot close the later lock window");
        window.finished(7, canceledTicket, 201001);
        check(!window.claim(7, 202000, true, true, true, true, false), "old completion cannot release the new in-flight claim");
        check(window.enterWorker(7, newTicket, 202000), "new lock worker retains its own claim");
        System.out.println("PASS: " + assertions + " rear launch/recovery assertions");
    }
}

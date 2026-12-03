import java.io.IOException;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What the launcher last heard from GitHub: it answers, it can't be reached, or it is rate-limiting until a
 * time. Every request reports here (no request of its own), and the connection key on the lower bar shows it.
 */
final class Connection {
    enum State { UNKNOWN, ONLINE, OFFLINE, LIMIT }

    private static volatile State state = State.UNKNOWN;
    /** From GitHub's last answer: requests left this hour, of how many, and when the count starts again (epoch seconds); -1 unknown. */
    private static volatile long remaining = -1, limit = -1, reset = -1;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    /** Requests waiting for GitHub's answer right now. */
    private static final java.util.concurrent.atomic.AtomicInteger WAITING = new java.util.concurrent.atomic.AtomicInteger();

    private Connection() { }

    static State state() { return state; }
    static long remaining() { return remaining; }
    static long limit() { return limit; }
    static long reset() { return reset; }

    /** Whether a request is waiting for GitHub's answer (the bottom bar shows a running line beside the key). */
    static boolean connecting() { return WAITING.get() > 0; }

    /** A request starts (true) or stops (false) waiting for GitHub's answer. */
    static void waiting(boolean start) {
        if (start) WAITING.incrementAndGet(); else WAITING.updateAndGet(n -> Math.max(0, n - 1));
        for (Runnable r : LISTENERS) r.run();
    }

    /** Runs on every change, on any thread. */
    static void onChange(Runnable r) { LISTENERS.add(r); }

    /**
     * GitHub answered with this status. 429, or no requests left, is its hourly limit; any other answer, an
     * error included, means it can be reached. The limit holds until its reset time: an answer that doesn't
     * count requests (raw files, which aren't limited) doesn't end it, or the lamp would flicker between the two.
     */
    static void answered(HttpURLConnection c, int status) {
        long left = header(c, "X-RateLimit-Remaining"), of = header(c, "X-RateLimit-Limit"), at = header(c, "X-RateLimit-Reset");
        if (left >= 0) remaining = left;
        if (of >= 0) limit = of;
        if (at >= 0) reset = at;
        boolean limited = status == 429 || left == 0;
        boolean stillLimited = state == State.LIMIT && left < 0 && reset * 1000 > System.currentTimeMillis();
        set(limited || stillLimited ? State.LIMIT : State.ONLINE);
    }

    /** No answer at all: no network, no name lookup, a timeout. */
    static void unreachable() { set(State.OFFLINE); }

    /**
     * Asks GitHub how many requests are left (the rate_limit address doesn't count against the limit) and
     * reports the answer like any other. Blocks: call it off the event thread.
     */
    static void check() {
        try {
            HttpURLConnection c = PatchbayLauncher.open("https://api.github.com/rate_limit");
            try {
                int status;
                waiting(true);
                try { status = c.getResponseCode(); } catch (IOException none) { unreachable(); return; } finally { waiting(false); }
                answered(c, status);
            } finally { c.disconnect(); }
        } catch (IOException none) {
            unreachable();
        }
    }

    private static long header(HttpURLConnection c, String name) {
        try { return Long.parseLong(c.getHeaderField(name).trim()); } catch (RuntimeException none) { return -1; }
    }

    private static void set(State s) {
        state = s;
        for (Runnable r : LISTENERS) r.run();
    }
}

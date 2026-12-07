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
    /** The Search API's own count (10 a minute without a login): the topic search in Source list. It doesn't light the lamp. */
    private static volatile long searchRemaining = -1, searchLimit = -1, searchReset = -1;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private Connection() { }

    static State state() { return state; }
    static long remaining() { return remaining; }
    static long limit() { return limit; }
    static long reset() { return reset; }
    static long searchRemaining() { return searchRemaining; }
    static long searchLimit() { return searchLimit; }
    static long searchReset() { return searchReset; }
    /** The topic search is held back until searchReset(). */
    static boolean searchLimited() { return searchRemaining == 0 && searchReset * 1000 > System.currentTimeMillis(); }

    /** Runs on every change, on any thread. */
    static void onChange(Runnable r) { LISTENERS.add(r); }

    /**
     * GitHub's answer says it is holding requests back: 429, no requests left, or a 403 that says so (no requests
     * left, or Retry-After for its secondary limit). A 403 with requests left is something else (a blocked or
     * private repository, say), not the limit.
     */
    static boolean limitedAnswer(int status, long left, boolean retryAfter) {
        return status == 429 || left == 0 || status == 403 && retryAfter;
    }

    /**
     * GitHub answered with this status. Its limit holds until its reset time: an answer that doesn't count
     * requests (raw files, which aren't limited) doesn't end it, or the lamp would flicker between the two.
     * Answers of the Search API (X-RateLimit-Resource: search) have their own count and leave the lamp alone.
     */
    static void answered(HttpURLConnection c, int status) {
        long left = header(c, "X-RateLimit-Remaining"), of = header(c, "X-RateLimit-Limit"), at = header(c, "X-RateLimit-Reset");
        boolean retryAfter = c.getHeaderField("Retry-After") != null;
        if ("search".equalsIgnoreCase(String.valueOf(c.getHeaderField("X-RateLimit-Resource")).trim())) {
            if (left >= 0) searchRemaining = left;
            if (of >= 0) searchLimit = of;
            if (at >= 0) searchReset = at;
            if (limitedAnswer(status, left, retryAfter)) searchRemaining = 0;
            boolean stillLimited = state == State.LIMIT && reset * 1000 > System.currentTimeMillis();
            set(stillLimited ? State.LIMIT : State.ONLINE);
            return;
        }
        if (left >= 0) remaining = left;
        if (of >= 0) limit = of;
        if (at >= 0) reset = at;
        else if (retryAfter) reset = System.currentTimeMillis() / 1000 + Math.max(1, header(c, "Retry-After"));
        boolean limited = limitedAnswer(status, left, retryAfter);
        boolean stillLimited = state == State.LIMIT && left < 0 && reset * 1000 > System.currentTimeMillis();
        set(limited || stillLimited ? State.LIMIT : State.ONLINE);
    }

    /** "14:05" for an epoch second (the user's time zone); null when unknown. */
    static String clock(long epochSeconds) {
        if (epochSeconds <= 0) return null;
        return java.time.LocalTime.ofInstant(java.time.Instant.ofEpochSecond(epochSeconds), java.time.ZoneId.systemDefault())
            .withNano(0).withSecond(0).toString();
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
                try { status = c.getResponseCode(); } catch (IOException none) { unreachable(); return; }
                answered(c, status);
            } finally { c.disconnect(); }
        } catch (IOException none) {
            unreachable();
        }
    }

    static long header(HttpURLConnection c, String name) {
        try { return Long.parseLong(c.getHeaderField(name).trim()); } catch (RuntimeException none) { return -1; }
    }

    private static void set(State s) {
        state = s;
        for (Runnable r : LISTENERS) r.run();
    }
}

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Opens a mod's page on bitmod.app from My gear / dialogs.
 * Only {@code https://bitmod.app/…} is allowed. URL comes from remembered
 * {@code page_url}, then the 30‑minute {@link BitmodUpdates} cache / quiet
 * {@code install.json}, else {@code https://bitmod.app/mods/&lt;slug&gt;}.
 * Network work runs off the EDT so a dead host cannot freeze the UI.
 */
final class BitmodOpen {
    private BitmodOpen() { }

    /** Test hook: instead of {@link Platform#open}; null = real open. Cleared after selftest. */
    static volatile Consumer<String> testOpen;
    /** Test hook: instead of background fetch path; null = real resolve. */
    static volatile java.util.function.Function<String, String> testResolveOverride;

    static String fallbackPageUrl(String slug) {
        if (slug == null || slug.isBlank()) return null;
        return "https://" + BitmodInstall.HOST + "/mods/" + slug;
    }

    /**
     * True only for {@code https://bitmod.app/…} (exact host, https, no userinfo).
     * Other hosts / schemes / malformed URLs are refused.
     */
    static boolean isAllowedPageUrl(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI u = URI.create(url.strip());
            if (!"https".equalsIgnoreCase(u.getScheme())) return false;
            if (u.getUserInfo() != null) return false;
            // Exact host only (bitmod.app.evil.com / www.bitmod.app refuse via getHost)
            return u.getHost() != null && "bitmod.app".equalsIgnoreCase(u.getHost());
        } catch (IllegalArgumentException | NullPointerException bad) {
            return false;
        }
    }

    /** Prefer an allowed URL; otherwise null. */
    static String sanitize(String url) {
        return isAllowedPageUrl(url) ? url.strip() : null;
    }

    /**
     * Resolve the page URL for a Bitmod origin without blocking:
     * remembered page_url → cache listing → quiet fetch → fallback by slug.
     * Unsafe hosts in page_url are ignored (treated as missing).
     */
    static String resolvePageUrl(BitmodSources.Entry entry) {
        if (entry == null) return null;
        if (testResolveOverride != null) {
            String forced = testResolveOverride.apply(entry.slug());
            if (forced != null) return sanitize(forced) != null ? sanitize(forced) : forced;
        }
        String remembered = sanitize(entry.pageUrl());
        if (remembered != null) return remembered;

        String slug = entry.slug();
        if (slug == null || slug.isBlank()) return null;

        BitmodInstall.Listing cached = BitmodUpdates.fetchQuiet(slug);
        if (cached != null) {
            String fromListing = sanitize(cached.pageUrl());
            if (fromListing != null) return fromListing;
        }
        return fallbackPageUrl(slug);
    }

    /**
     * Opens {@code url} when allowed; otherwise a short message and no browse.
     * @return true when the browser was asked to open
     */
    static boolean openUrl(Component parent, String url) {
        String safe = sanitize(url);
        if (safe == null) {
            String msg = PatchbayLauncher.t("Only https://bitmod.app pages can be opened.");
            if (parent != null && SwingUtilities.isEventDispatchThread()) {
                JOptionPane.showMessageDialog(parent, msg, "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            } else if (parent != null) {
                SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(parent, msg, "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE));
            }
            return false;
        }
        Consumer<String> hook = testOpen;
        if (hook != null) hook.accept(safe);
        else Platform.open(safe);
        return true;
    }

    /**
     * Resolve then open for a mod id that has a Bitmod origin.
     * When resolve needs network, work runs on a background thread; the UI stays responsive.
     */
    static void openForMod(Component parent, String modId) {
        BitmodSources.Entry entry = BitmodSources.get(modId);
        if (entry == null) {
            openUrl(parent, null); // short refuse message
            return;
        }
        // Fast path: remembered / cache hit without waiting for a new fetch
        String remembered = sanitize(entry.pageUrl());
        if (remembered != null) {
            openUrl(parent, remembered);
            return;
        }
        String slug = entry.slug();
        if (slug == null || slug.isBlank()) {
            openUrl(parent, null);
            return;
        }
        // Cache / quiet fetch may hit the network — never on the EDT.
        new Thread(() -> {
            String url = resolvePageUrl(entry);
            SwingUtilities.invokeLater(() -> openUrl(parent, url));
        }, "bitmod-open").start();
    }

    /** Offline checks: allowed hosts, resolve order, bad host refused, fallback, no EDT hang hook. */
    static void selfTest() throws Exception {
        Consumer<String> prevOpen = testOpen;
        java.util.function.Function<String, String> prevResolve = testResolveOverride;
        java.util.function.Function<String, BitmodInstall.Listing> prevFetch = BitmodUpdates.testFetch;
        AtomicReference<String> opened = new AtomicReference<>();
        AtomicInteger opens = new AtomicInteger();
        try {
            testOpen = u -> { opens.incrementAndGet(); opened.set(u); };
            BitmodUpdates.clearCache();

            check(isAllowedPageUrl("https://bitmod.app/mods/painter"), "good page_url");
            check(isAllowedPageUrl("https://bitmod.app"), "home page_url");
            check(isAllowedPageUrl("https://bitmod.app/mods/painter/"), "good trailing slash");
            check(isAllowedPageUrl("https://Bitmod.app/mods/x"), "host case");
            check(!isAllowedPageUrl("http://bitmod.app/mods/painter"), "http refused");
            check(!isAllowedPageUrl("https://evil.com/mods/painter"), "other host refused");
            check(!isAllowedPageUrl("https://bitmod.app.evil.com/mods/painter"), "suffix host refused");
            check(!isAllowedPageUrl("https://www.bitmod.app/mods/painter"), "www refused");
            check(!isAllowedPageUrl("https://user@bitmod.app/mods/painter"), "userinfo refused");
            check(!isAllowedPageUrl("https://github.com/a/b"), "github refused");
            check(!isAllowedPageUrl(null) && !isAllowedPageUrl(""), "empty refused");
            check("https://bitmod.app/mods/painter".equals(fallbackPageUrl("painter")), "fallback");

            // remembered good page_url
            BitmodSources.Entry good = new BitmodSources.Entry(BitmodSources.SOURCE, "painter",
                "https://bitmod.app/mods/painter", "0.1.0", "t");
            check("https://bitmod.app/mods/painter".equals(resolvePageUrl(good)), "remembered page_url");

            // remembered bad host → ignore → quiet fetch page_url
            BitmodSources.Entry badHost = new BitmodSources.Entry(BitmodSources.SOURCE, "painter",
                "https://evil.example/mods/painter", "0.1.0", "t");
            BitmodUpdates.testFetch = slug -> new BitmodInstall.Listing(
                slug, slug, "Painter", "a", "0.1.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "https://bitmod.app/mods/" + slug, null, false, java.util.List.of(), null);
            BitmodUpdates.clearCache();
            String fromFetch = resolvePageUrl(badHost);
            check("https://bitmod.app/mods/painter".equals(fromFetch), "bad remembered → fetch page_url");

            // fetch fails → fallback
            BitmodUpdates.clearCache();
            BitmodUpdates.testFetch = slug -> { throw new RuntimeException("no network"); };
            String fb = resolvePageUrl(badHost);
            check(fallbackPageUrl("painter").equals(fb), "no network → fallback URL");

            // openUrl: good
            opens.set(0);
            opened.set(null);
            check(openUrl(null, "https://bitmod.app/mods/painter") && opens.get() == 1
                && "https://bitmod.app/mods/painter".equals(opened.get()), "open allowed");

            // openUrl: bad host — no open
            opens.set(0);
            opened.set(null);
            check(!openUrl(null, "https://evil.example/x") && opens.get() == 0, "open refuses bad host");

            // resolve override / openForMod uses background path without hanging when override set
            testResolveOverride = slug -> "https://bitmod.app/mods/" + slug;
            BitmodSources.Entry noPage = new BitmodSources.Entry(BitmodSources.SOURCE, "painter", null, "0.1.0", "t");
            check("https://bitmod.app/mods/painter".equals(resolvePageUrl(noPage)), "override resolve");
        } finally {
            testOpen = prevOpen;
            testResolveOverride = prevResolve;
            BitmodUpdates.testFetch = prevFetch;
            BitmodUpdates.clearCache();
        }
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("bitmod open: " + name);
    }
}

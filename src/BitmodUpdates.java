import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Background update checks for mods installed from bitmod.app ({@link BitmodSources}).
 * On My gear / Browse refresh: for each remembered Bitmod origin that GitHub does not already
 * offer, fetch {@code install.json} (cache 30 min, parallelism 2). Newer versions appear as
 * {@code update} like GitHub catalogue rows. Failures are silent. Settings can turn checks off.
 */
final class BitmodUpdates {
    private BitmodUpdates() { }

    static final String REPO = "bitmod.app";
    static final String SETTING = "bitmodCheckUpdates";
    static final long CACHE_TTL_MS = 30 * 60 * 1000L;
    static final int PARALLEL = 2;
    /** Short pause between starting each request so Bitmod is not hammered. */
    static final long REQUEST_GAP_MS = 120L;

    private static final Object LOCK = new Object();
    /** slug → last fetch (listing may be null = no usable answer). */
    private static final Map<String, Cached> CACHE = new LinkedHashMap<>();
    /** mod id → last listing used for an Available offer (for install / confirm). */
    private static final Map<String, BitmodInstall.Listing> LISTINGS = new ConcurrentHashMap<>();

    /**
     * Test hook: when set, {@link #fetchQuiet} uses it instead of the network.
     * Null means real {@link BitmodInstall#fetchListing}. Cleared after selftest.
     */
    static volatile Function<String, BitmodInstall.Listing> testFetch;

    record Cached(long atMillis, BitmodInstall.Listing listing) { }

    /** One Bitmod update the user may apply. */
    record Offer(String modId, String name, String installed, String newer, String author, String pageUrl,
                 BitmodInstall.Listing listing) { }

    /** Default on; only an explicit {@code false} turns checks off. */
    static boolean enabled() {
        String v = I18n.setting(SETTING);
        return v == null || !"false".equalsIgnoreCase(v.strip());
    }

    static void setEnabled(boolean on) {
        I18n.remember(SETTING, on ? "true" : "false");
    }

    static boolean isBitmod(Mods.Available a) {
        return a != null && REPO.equals(a.repo());
    }

    static BitmodInstall.Listing listingOf(Mods.Available a) {
        if (a == null) return null;
        BitmodInstall.Listing have = LISTINGS.get(a.id());
        if (have != null) return have;
        return null;
    }

    static void clearCache() {
        synchronized (LOCK) {
            CACHE.clear();
        }
    }

    /**
     * After uninstall: drop in-memory listing and install.json cache for this mod so a later
     * refresh cannot keep offering a ghost Bitmod row from the previous session.
     * Call while the Bitmod origin may still be readable, or pass the slug explicitly.
     */
    static void forgetMod(String modId) {
        forgetMod(modId, null);
    }

    static void forgetMod(String modId, String slugHint) {
        if (modId == null || modId.isBlank()) return;
        BitmodInstall.Listing listing = LISTINGS.remove(modId);
        String slug = slugHint;
        if (slug == null || slug.isBlank()) {
            BitmodSources.Entry origin = BitmodSources.get(modId);
            if (origin != null && origin.slug() != null && !origin.slug().isBlank()) slug = origin.slug();
            else if (listing != null && listing.slug() != null && !listing.slug().isBlank()) slug = listing.slug();
            else slug = modId;
        }
        synchronized (LOCK) {
            CACHE.remove(slug);
            if (!slug.equals(modId)) CACHE.remove(modId);
        }
    }

    /** How many cache entries exist (selftest). */
    static int cacheSize() {
        synchronized (LOCK) {
            return CACHE.size();
        }
    }

    /**
     * Fetches install.json for {@code slug} or returns a cached answer younger than
     * {@link #CACHE_TTL_MS}. Network / 404 / bad schema → null, no throw, no dialog.
     */
    static BitmodInstall.Listing fetchQuiet(String slug) {
        if (slug == null || slug.isBlank()) return null;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            Cached c = CACHE.get(slug);
            if (c != null && now - c.atMillis < CACHE_TTL_MS) return c.listing;
        }
        BitmodInstall.Listing listing = null;
        try {
            Function<String, BitmodInstall.Listing> hook = testFetch;
            if (hook != null) listing = hook.apply(slug);
            else listing = BitmodInstall.fetchListing(slug);
        } catch (Exception ignored) {
            listing = null;
        }
        synchronized (LOCK) {
            CACHE.put(slug, new Cached(System.currentTimeMillis(), listing));
        }
        return listing;
    }

    static Mods.Available toAvailable(BitmodInstall.Listing listing) {
        if (listing == null) return null;
        String id = listing.modId() != null && !listing.modId().isBlank() ? listing.modId() : listing.slug();
        if (id == null || id.isBlank()) return null;
        LISTINGS.put(id, listing);
        String published = listing.listedAt() == null ? "" : listing.listedAt();
        return new Mods.Available(
            id,
            listing.version() == null ? "" : listing.version(),
            listing.assetUrl(),
            listing.sha256(),
            REPO,
            listing.pageUrl(),
            published,
            listing.author());
    }

    /**
     * For each Bitmod origin not already in {@code githubCatalog}, quietly ask Bitmod and
     * put a newer {@link Mods.Available} into a copy of the catalogue. Same / older / incomparable
     * / failed fetch → leave the catalogue alone for that mod.
     */
    static Map<String, Mods.Available> merge(Map<String, Mods.Available> githubCatalog,
                                             Map<String, Mods.Installed> installed) {
        Map<String, Mods.Available> out = new TreeMap<>(githubCatalog == null ? Map.of() : githubCatalog);
        if (!enabled()) return out;
        Map<String, BitmodSources.Entry> origins = BitmodSources.load();
        if (origins.isEmpty()) return out;

        List<Map.Entry<String, BitmodSources.Entry>> todo = new ArrayList<>();
        for (Map.Entry<String, BitmodSources.Entry> e : origins.entrySet()) {
            String modId = e.getKey();
            if (modId == null || modId.isBlank()) continue;
            if (out.containsKey(modId)) continue; // GitHub already offers it — do not ask Bitmod
            BitmodSources.Entry origin = e.getValue();
            if (origin == null || origin.slug() == null || origin.slug().isBlank()) continue;
            todo.add(e);
        }
        if (todo.isEmpty()) return out;

        Map<String, BitmodInstall.Listing> fetched = fetchAll(todo);
        for (Map.Entry<String, BitmodSources.Entry> e : todo) {
            String modId = e.getKey();
            BitmodInstall.Listing listing = fetched.get(e.getValue().slug());
            if (listing == null) continue;
            Mods.Installed have = installed == null ? null : installed.get(modId);
            if (have == null) {
                // origin without folder: still remember listing if needed later; no row without install
                continue;
            }
            if (!BitmodInstall.canCompareVersions(listing.version(), have.version())) continue;
            if (PatchbayLauncher.compareVersions(listing.version(), have.version()) <= 0) continue;
            Mods.Available a = toAvailable(listing);
            if (a != null) out.put(a.id(), a);
        }
        return out;
    }

    private static Map<String, BitmodInstall.Listing> fetchAll(List<Map.Entry<String, BitmodSources.Entry>> todo) {
        Map<String, BitmodInstall.Listing> out = new ConcurrentHashMap<>();
        if (todo.size() == 1) {
            String slug = todo.get(0).getValue().slug();
            BitmodInstall.Listing l = fetchQuiet(slug);
            if (l != null) out.put(slug, l);
            return out;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(PARALLEL, todo.size()));
        try {
            List<Future<?>> jobs = new ArrayList<>();
            for (int i = 0; i < todo.size(); i++) {
                String slug = todo.get(i).getValue().slug();
                if (i > 0) {
                    try { Thread.sleep(REQUEST_GAP_MS); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                jobs.add(pool.submit(() -> {
                    BitmodInstall.Listing l = fetchQuiet(slug);
                    if (l != null) out.put(slug, l);
                }));
            }
            for (Future<?> f : jobs) {
                try { f.get(); } catch (Exception ignored) { }
            }
        } finally {
            pool.shutdownNow();
        }
        return out;
    }

    /** Builds confirm offers for Bitmod {@link Mods.Available} picks (needs installed versions). */
    static List<Offer> offersFor(List<Mods.Available> picks, Map<String, Mods.Installed> installed) {
        List<Offer> out = new ArrayList<>();
        if (picks == null) return out;
        for (Mods.Available a : picks) {
            if (!isBitmod(a)) continue;
            BitmodInstall.Listing listing = listingOf(a);
            if (listing == null) continue;
            Mods.Installed have = installed == null ? null : installed.get(a.id());
            String from = have == null || have.version() == null || have.version().isBlank() ? "—" : have.version();
            String to = a.version() == null || a.version().isBlank() ? "—" : a.version();
            String name = have != null && have.name() != null ? have.name()
                : (listing.name() != null ? listing.name() : a.id());
            String author = listing.author() != null ? listing.author() : (a.notes() == null ? "—" : a.notes());
            out.add(new Offer(a.id(), name, from, to, author, listing.pageUrl(), listing));
        }
        return out;
    }

    /**
     * One confirmation for one or more Bitmod updates. Returns true only when the user picks Update.
     * Lists name, old → new, author, page URL, and the SHA-256 note from install links.
     */
    static boolean confirmUpdates(Component parent, List<Offer> offers) {
        if (offers == null || offers.isEmpty()) return false;
        StringBuilder msg = new StringBuilder();
        if (offers.size() == 1) {
            Offer o = offers.get(0);
            msg.append(PatchbayLauncher.t("Update ")).append(o.installed()).append(" → ").append(o.newer()).append("?\n\n");
            msg.append(PatchbayLauncher.t("Name: ")).append(o.name()).append('\n')
                .append(PatchbayLauncher.t("Author: ")).append(o.author() == null ? "—" : o.author()).append('\n')
                .append(PatchbayLauncher.t("Source: ")).append(PatchbayLauncher.t("Bitmod")).append('\n');
            if (o.pageUrl() != null) msg.append(PatchbayLauncher.t("Page: ")).append(o.pageUrl()).append('\n');
        } else {
            msg.append(PatchbayLauncher.t("Update these mods from Bitmod?")).append("\n\n");
            for (Offer o : offers) {
                msg.append("• ").append(o.name()).append("  ")
                    .append(o.installed()).append(" → ").append(o.newer());
                if (o.author() != null && !o.author().isBlank())
                    msg.append("  (").append(o.author()).append(')');
                msg.append('\n');
                if (o.pageUrl() != null) msg.append("  ").append(o.pageUrl()).append('\n');
            }
        }
        msg.append('\n').append(PatchbayLauncher.t(
            "A matching SHA-256 only shows that the file is the one listed on Bitmod and hasn't changed since. It does not say what the mod does."));
        String go = PatchbayLauncher.t("Update"), cancel = PatchbayLauncher.t("Cancel");
        Object[] options = new Object[] { go, cancel };
        Icon bitmod = Theme.bitmodIcon(32);
        int pick = JOptionPane.showOptionDialog(parent, msg.toString(), "Patchbay Launcher",
            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, bitmod, options, cancel);
        return pick == 0;
    }

    /**
     * Installs Bitmod update offers through {@link BitmodInstall#install} (GitHub hosts + SHA-256 + remember).
     */
    static void installOffers(List<Offer> offers, Path modsDir, java.util.function.BiConsumer<Long, Long> progress)
        throws IOException {
        if (offers == null || modsDir == null) return;
        for (Offer o : offers) {
            if (o == null || o.listing() == null) continue;
            BitmodInstall.install(o.listing(), modsDir, progress);
        }
    }

    /** Offline checks with an atrapa install.json (no network). */
    static void selfTest() throws Exception {
        Path tmp = Files.createDirectories(PatchbayLauncher.data().resolve("bitmod-updates-selftest"));
        String prev = System.getProperty("launcher.data");
        Function<String, BitmodInstall.Listing> prevHook = testFetch;
        AtomicInteger fetches = new AtomicInteger();
        try {
            System.setProperty("launcher.data", tmp.toString());
            clearCache();
            LISTINGS.clear();
            setEnabled(true);

            Path mods = Files.createDirectories(tmp.resolve("mods"));
            Files.createDirectories(mods.resolve("painter"));
            Files.writeString(mods.resolve("painter/mod.json"),
                "{\"mod\":{\"id\":\"painter\",\"name\":\"Painter\",\"version\":\"0.1.0\"}}");

            BitmodInstall.Listing newer = listing("painter", "0.2.0",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            BitmodInstall.Listing same = listing("painter", "0.1.0",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            BitmodInstall.Listing older = listing("painter", "0.0.9",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
            BitmodSources.remember("painter", same);

            testFetch = slug -> {
                fetches.incrementAndGet();
                if ("missing".equals(slug)) throw new RuntimeException("404");
                if ("bad".equals(slug)) throw new RuntimeException("bad schema");
                if ("painter".equals(slug)) return newer;
                return null;
            };

            Map<String, Mods.Installed> have = Mods.installed(mods);
            Map<String, Mods.Available> emptyGh = Map.of();
            Map<String, Mods.Available> merged = merge(emptyGh, have);
            check(merged.containsKey("painter")
                && "0.2.0".equals(merged.get("painter").version())
                && isBitmod(merged.get("painter")), "newer → update Available");
            check(fetches.get() == 1, "one fetch for painter");

            // same / older: no Available
            clearCache();
            fetches.set(0);
            testFetch = slug -> { fetches.incrementAndGet(); return same; };
            check(merge(emptyGh, have).isEmpty(), "same version → no update");
            clearCache();
            fetches.set(0);
            testFetch = slug -> { fetches.incrementAndGet(); return older; };
            check(merge(emptyGh, have).isEmpty(), "older → no update");

            // 404 / bad schema → silence
            clearCache();
            fetches.set(0);
            BitmodSources.forget("painter");
            BitmodSources.remember("painter", listing("missing", "0.1.0",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
            // origin id painter but slug missing — use painter id with slug missing
            BitmodSources.forget("painter");
            Map<String, BitmodSources.Entry> force = new LinkedHashMap<>();
            force.put("painter", new BitmodSources.Entry(BitmodSources.SOURCE, "missing",
                "https://bitmod.app/mods/missing", "0.1.0", "t"));
            BitmodSources.save(force);
            testFetch = slug -> { fetches.incrementAndGet(); throw new RuntimeException("404"); };
            check(merge(emptyGh, have).isEmpty() && fetches.get() == 1, "404 → silence");
            int after404 = fetches.get();
            // cache: second merge must not fetch again
            check(merge(emptyGh, have).isEmpty() && fetches.get() == after404, "cache 30 min: no second fetch");

            clearCache();
            fetches.set(0);
            force.put("painter", new BitmodSources.Entry(BitmodSources.SOURCE, "bad",
                "https://bitmod.app/mods/bad", "0.1.0", "t"));
            BitmodSources.save(force);
            testFetch = slug -> { fetches.incrementAndGet(); throw new RuntimeException("bad schema"); };
            check(merge(emptyGh, have).isEmpty(), "bad schema → silence");

            // switch off = zero queries
            clearCache();
            fetches.set(0);
            setEnabled(false);
            force.put("painter", new BitmodSources.Entry(BitmodSources.SOURCE, "painter",
                "https://bitmod.app/mods/painter", "0.1.0", "t"));
            BitmodSources.save(force);
            testFetch = slug -> { fetches.incrementAndGet(); return newer; };
            check(merge(emptyGh, have).isEmpty() && fetches.get() == 0, "switch off = zero fetches");
            setEnabled(true);

            // GitHub has the mod → do not ask Bitmod
            clearCache();
            fetches.set(0);
            Map<String, Mods.Available> gh = Map.of("painter",
                new Mods.Available("painter", "0.3.0", "https://x", null, "owner/repo", "https://x", "", null));
            check(merge(gh, have).get("painter").repo().equals("owner/repo") && fetches.get() == 0,
                "GitHub wins: no Bitmod fetch");

            // wrong SHA → refuse (local zip, no network)
            clearCache();
            Path zip = tmp.resolve("painter-0.2.0.zip");
            try (java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(zip))) {
                zo.putNextEntry(new java.util.zip.ZipEntry("painter/mod.json"));
                zo.write("{\"mod\":{\"id\":\"painter\",\"name\":\"Painter\",\"version\":\"0.2.0\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zo.closeEntry();
            }
            String real = Mods.sha256(zip);
            BitmodInstall.Listing badSha = listing("painter", "0.2.0",
                "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
            check(!real.equalsIgnoreCase(badSha.sha256()), "fixture sha differs");
            boolean refused = false;
            try {
                BitmodInstall.installFromLocalZip(badSha, zip, mods);
            } catch (IOException ex) {
                refused = ex.getMessage() != null && ex.getMessage().toLowerCase(Locale.ROOT).contains("sha-256");
            }
            check(refused, "update with wrong SHA refused");
            // good sha installs and remembers
            BitmodInstall.Listing goodSha = listing("painter", "0.2.0", real);
            BitmodInstall.installFromLocalZip(goodSha, zip, mods);
            check(BitmodSources.has("painter") && "0.2.0".equals(BitmodSources.get("painter").version()),
                "good update remembers Bitmod origin");
            check("0.2.0".equals(Mods.installed(mods).get("painter").version()), "installed 0.2.0");

            // offers + confirm text builder (no UI click)
            Mods.Available av = toAvailable(newer);
            List<Offer> offers = offersFor(List.of(av), Map.of("painter",
                new Mods.Installed("painter", "Painter", "0.1.0")));
            check(offers.size() == 1 && "0.1.0".equals(offers.get(0).installed())
                && "0.2.0".equals(offers.get(0).newer()), "offer fields");
        } finally {
            testFetch = prevHook;
            clearCache();
            LISTINGS.clear();
            setEnabled(true);
            if (prev == null) System.clearProperty("launcher.data");
            else System.setProperty("launcher.data", prev);
            PatchbayLauncher.deleteTree(tmp);
        }
    }

    private static BitmodInstall.Listing listing(String slug, String version, String sha) {
        return new BitmodInstall.Listing(
            slug, slug, "Painter", "shaboogen", version, "t",
            "https://github.com/a/b/releases/download/t/" + slug + ".zip",
            slug + ".zip", sha,
            "https://bitmod.app/mods/" + slug, null, false, List.of(), null);
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("bitmod updates: " + name);
    }
}

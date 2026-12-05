import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

/**
 * Patchbay Launcher: installs, updates and starts Patchbay Mod Loader (BML) on macOS without a
 * Terminal window. Everything it manages lives in ~/Library/Application Support/PatchbayLauncher.
 * Runs on the Java inside Bitwig Studio.app (java.base + java.desktop only).
 * Not affiliated with Patchbay's author or with Bitwig GmbH.
 */
public final class PatchbayLauncher {
    static final String VERSION = "0.9.12";
    /** The release list of the Patchbay source in use (the built-in one unless the user picked another). */
    static String api() { return "https://api.github.com/repos/" + Sources.patchbay().repo() + "/releases?per_page=100"; }
    static String t(String en) { return I18n.t(en); }

    /** notes: the release's description on GitHub (Markdown), or null. */
    /**
     * A Patchbay download: digest is its file's SHA-256 as GitHub gives it, updated when the file was last uploaded
     * (both null when GitHub doesn't say). A release can be rebuilt under the same version: its file then changes.
     */
    record Release(String tag, String version, String url, String notes, String digest, java.time.Instant updated) { }

    // ---------- paths ----------

    static Path data() {
        String override = System.getProperty("launcher.data");
        return override != null ? Path.of(override) : Platform.data();
    }
    static Path installs() { return data().resolve("installs"); }
    static Path folderOf(String version) { return installs().resolve("BML-" + version + "-" + Platform.suffix()); }
    static Path currentFile() { return data().resolve("current.txt"); }
    static Path logFile() { return data().resolve("logs").resolve("patchbay.log"); }

    static final Pattern INSTALL_DIR = Pattern.compile("BML-(.+)-" + Platform.suffix());

    static List<String> installedVersions() {
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(installs())) return out;
        try (Stream<Path> s = Files.list(installs())) {
            for (Path p : s.toList()) {
                Matcher m = INSTALL_DIR.matcher(p.getFileName().toString());
                if (m.matches() && Files.isRegularFile(p.resolve(Platform.startScript()))) out.add(m.group(1));
            }
        } catch (IOException ignored) { }
        out.sort((a, b) -> compareVersions(b, a));
        return out;
    }

    /** The version Patchbay starts with: the one named in current.txt, else the newest installed. */
    static String currentVersion() {
        List<String> installed = installedVersions();
        try {
            if (Files.isRegularFile(currentFile())) {
                String v = Files.readString(currentFile()).strip();
                if (installed.contains(v)) return v;
            }
        } catch (IOException ignored) { }
        return installed.isEmpty() ? null : installed.get(0);
    }

    static void setCurrent(String version) throws IOException {
        Files.createDirectories(data());
        Files.writeString(currentFile(), version + "\n");
    }

    // ---------- versions ----------

    /** Orders versions such as 0.36.0-dev.9, 0.36.0-dev.14, 1.0.0; build metadata (+...) is ignored. */
    static int compareVersions(String a, String b) {
        String[] x = split(a), y = split(b);
        int c = compareNumbers(x[0], y[0]);
        if (c != 0) return c;
        boolean xp = !x[1].isEmpty(), yp = !y[1].isEmpty();
        if (xp != yp) return xp ? -1 : 1; // a pre-release is older than its release
        return compareNumbers(x[1], y[1]);
    }
    private static String[] split(String v) {
        int plus = v.indexOf('+');
        if (plus >= 0) v = v.substring(0, plus);
        int dash = v.indexOf('-');
        return dash < 0 ? new String[] { v, "" } : new String[] { v.substring(0, dash), v.substring(dash + 1) };
    }
    private static int compareNumbers(String a, String b) {
        List<Long> x = numbers(a), y = numbers(b);
        for (int i = 0; i < Math.max(x.size(), y.size()); i++) {
            long p = i < x.size() ? x.get(i) : 0, q = i < y.size() ? y.get(i) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }
    private static List<Long> numbers(String s) {
        List<Long> out = new ArrayList<>();
        Matcher m = Pattern.compile("\\d+").matcher(s);
        while (m.find()) out.add(Long.parseLong(m.group()));
        return out;
    }

    // ---------- releases ----------

    /** The macOS downloads in GitHub's release list, newest version first. */
    static List<Release> parseReleases(String json) {
        return parseReleases(json, Sources.glob(Platform.releasePattern()));
    }

    /** Assets whose name matches the pattern; the pattern's first * is the version (the tag when it has none). */
    static List<Release> parseReleases(String json, Pattern file) {
        List<Release> out = new ArrayList<>();
        if (file == null) return out;
        for (Object r : Mods.Json.array(Mods.Json.parse(json))) {
            Map<String, Object> release = Mods.Json.object(r);
            if (Boolean.TRUE.equals(release.get("draft"))) continue;
            String tag = Mods.Json.text(release, "tag_name"), notes = Mods.Json.text(release, "body");
            for (Object a : Mods.Json.array(release.get("assets"))) {
                Map<String, Object> asset = Mods.Json.object(a);
                String url = Mods.Json.text(asset, "browser_download_url");
                if (url == null || !url.startsWith("https://")) continue;
                String name = Mods.Json.text(asset, "name");
                if (name == null) name = java.net.URLDecoder.decode(url.substring(url.lastIndexOf('/') + 1), StandardCharsets.UTF_8);
                Matcher m = file.matcher(name);
                if (!m.matches()) continue;
                String version = m.groupCount() > 0 ? m.group(1) : tag;
                if (version == null) continue;
                String digest = Mods.Json.text(asset, "digest"), updated = Mods.Json.text(asset, "updated_at");
                out.add(new Release(tag, version, url, notes,
                    digest != null && digest.startsWith("sha256:") ? digest.substring(7) : null, instant(updated)));
            }
        }
        out.sort((a, b) -> compareVersions(b.version(), a.version()));
        return out;
    }

    private static java.time.Instant instant(String text) {
        try {
            return text == null ? null : java.time.Instant.parse(text);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** In an install folder: the SHA-256 of the ZIP it was unpacked from, so a rebuilt release can be told apart. */
    static final String ZIP_MARK = ".launcher-zip";

    /**
     * True when the release's file changed after this version was installed (the same version rebuilt, e.g. with
     * newer frameworks). Installs with the mark compare the file's SHA-256; older installs compare the folder's
     * creation time with the file's upload time.
     */
    static boolean rebuilt(Release r) {
        Path dir = folderOf(r.version());
        if (!Files.isRegularFile(dir.resolve(Platform.startScript()))) return false;
        try {
            Path mark = dir.resolve(ZIP_MARK);
            if (Files.isRegularFile(mark)) return r.digest() != null && !Files.readString(mark).strip().equalsIgnoreCase(r.digest());
            if (r.updated() == null) return false;
            java.time.Instant made = Files.readAttributes(dir, java.nio.file.attribute.BasicFileAttributes.class).creationTime().toInstant();
            return made.isBefore(r.updated().minus(java.time.Duration.ofMinutes(10)));
        } catch (IOException e) {
            return false;
        }
    }

    static List<Release> fetchReleases() throws IOException {
        Sources.Source src = Sources.patchbay();
        String offline = System.getProperty("launcher.fixtures"); // offline test: <owner>_<repo>.json in this folder
        Path kept = offline == null ? null : Path.of(offline, src.repo().replace('/', '_') + ".json");
        String json = kept != null && Files.isRegularFile(kept) ? Files.readString(kept) : httpText(api());
        List<Release> list = parseReleases(json, Sources.glob(src.filter()));
        if (list.isEmpty()) throw new IOException(t("No macOS download in the release list."));
        return list;
    }

    /** GitHub said no because of its request limit; retrying now will not help. */
    static final class RateLimited extends IOException {
        RateLimited() {
            super(t("GitHub is rate-limiting this address. Try again in an hour."));
        }
    }

    /** GitHub says the file or repository isn't there (HTTP 404): a kept copy must not stand in for it. */
    static final class Gone extends IOException {
        Gone(String url) { super("GitHub: HTTP 404 (" + url + ")"); }
    }

    /**
     * The body of a GitHub answer as text. Each answer is kept in the cache with its ETag: the next
     * request asks only whether it changed (a "not modified" answer does not count against GitHub's
     * hourly limit), and when GitHub can't be reached or is rate-limiting, the last good answer is used.
     * A failed request is tried once more before that, since a first failure often clears.
     */
    static String httpText(String url) throws IOException {
        Path dir = data().resolve("cache").resolve("http");
        String key = cacheKey(url);
        Path body = dir.resolve(key + ".txt"), tag = dir.resolve(key + ".etag");
        // the window built again for a new look or language: what this run already read is used as it is
        if (System.currentTimeMillis() < reuseUntil && answered.contains(url) && Files.isRegularFile(body)) return Files.readString(body);
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String text = fetchText(url, body, tag);
                answered.add(url);
                return text;
            } catch (RateLimited limited) {
                last = limited;
                break;
            } catch (Gone gone) {
                // GitHub says it's not there (any more): the kept copy is out of date, never shown again
                try { Files.deleteIfExists(body); Files.deleteIfExists(tag); } catch (IOException ignored) { }
                throw gone;
            } catch (IOException ex) {
                last = ex;
                try { Thread.sleep(1500); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); break; }
            }
        }
        if (Files.isRegularFile(body)) return Files.readString(body);
        throw last;
    }

    /** The addresses GitHub answered in this run, and until when a rebuilt window takes their answers without asking again. */
    private static final Set<String> answered = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile long reuseUntil;

    /** A Refresh click: GitHub is asked again, also right after the window was built again. */
    static void askAgain() { reuseUntil = 0; }

    private static String cacheKey(String url) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(d, 0, 12);
        } catch (java.security.NoSuchAlgorithmException never) {
            return Integer.toHexString(url.hashCode());
        }
    }

    private static String fetchText(String url, Path body, Path tag) throws IOException {
        HttpURLConnection c = open(url);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        if (Files.isRegularFile(body) && Files.isRegularFile(tag)) c.setRequestProperty("If-None-Match", Files.readString(tag).trim());
        try {
            int status;
            try { status = c.getResponseCode(); } catch (IOException none) { Connection.unreachable(); throw none; }
            Connection.answered(c, status);
            if (status == 304) return Files.readString(body);
            if (status == 403 || status == 429) throw new RateLimited();
            if (status == 404) throw new Gone(url);
            if (status != 200) throw new IOException("GitHub: HTTP " + status + " (" + url + ")");
            String text;
            try (InputStream in = c.getInputStream()) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            try {
                Files.createDirectories(body.getParent());
                Files.writeString(body, text);
                String etag = c.getHeaderField("ETag");
                if (etag != null) Files.writeString(tag, etag);
                else Files.deleteIfExists(tag);
            } catch (IOException cacheFull) { /* the answer is still good without the cache */ }
            return text;
        } finally { c.disconnect(); }
    }

    static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("only https: " + url);
        HttpURLConnection c = (HttpURLConnection) URI.create(url).toURL().openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20_000);
        c.setReadTimeout(60_000);
        c.setRequestProperty("User-Agent", "PatchbayLauncher/" + VERSION);
        return c;
    }

    /** Downloads url to target through target.part; progress gets (bytes so far, total or -1). */
    static void download(String url, Path target, BiConsumer<Long, Long> progress) throws IOException {
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        HttpURLConnection c = open(url);
        try {
            int status;
            try { status = c.getResponseCode(); } catch (IOException none) { Connection.unreachable(); throw none; }
            Connection.answered(c, status);
            if (status != 200) throw new IOException(t("Download failed: HTTP ") + status);
            long total = c.getContentLengthLong(), done = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) >= 0; ) {
                    out.write(buf, 0, n);
                    done += n;
                    if (progress != null) progress.accept(done, total);
                }
            }
            if (total > 0 && done != total)
                throw new IOException(t("The download is incomplete."));
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            c.disconnect();
            Files.deleteIfExists(part);
        }
    }

    // ---------- install ----------

    /**
     * Unpacks a Patchbay ZIP into installs/BML-<version>-<system>, copies the user's mods, themes and imported
     * map packs from the version in use, and makes the new one current. The old folder is kept.
     */
    static void installZip(Path zip, String version, Consumer<String> status) throws IOException, InterruptedException {
        Path target = folderOf(version);
        String previous = currentVersion();
        unpack(zip, version, status);
        if (previous != null && !previous.equals(version)) {
            status.accept(t("Carrying over mods, themes and maps…"));
            carryOver(folderOf(previous), target);
        }
        setCurrent(version);
    }

    /** Unpacks a Patchbay ZIP into its install folder, with the mark of the ZIP it came from; nothing when the folder is there. */
    private static void unpack(Path zip, String version, Consumer<String> status) throws IOException, InterruptedException {
        Path target = folderOf(version);
        Files.createDirectories(installs());
        if (Files.isRegularFile(target.resolve(Platform.startScript()))) return;
        status.accept(t("Unpacking…"));
        Path tmp = Files.createTempDirectory(installs(), ".unpack-");
        try {
            Platform.unzip(zip, tmp);
            Path unpacked = null;
            try (Stream<Path> s = Files.list(tmp)) {
                for (Path p : s.toList()) if (Files.isRegularFile(p.resolve(Platform.startScript()))) unpacked = p;
            }
            if (unpacked == null) throw new IOException(t("No Patchbay for this system in the archive (")
                + Platform.startScript() + t(" missing)."));
            if (Files.exists(target)) deleteTree(target);
            Files.writeString(unpacked.resolve(ZIP_MARK), Mods.sha256(zip) + "\n");
            Files.move(unpacked, target);
        } finally {
            deleteTree(tmp);
        }
    }

    /**
     * Installs a rebuilt release of a version that is already unpacked: the old folder goes to installs/.replaced,
     * the new one is unpacked in its place and gets the user's mods, themes and imported maps from the old one
     * first (the ones in use), then, as any install, from the version in use when that is another one. Nothing the
     * new one ships is replaced, so its newer frameworks stay. On failure the old folder comes back.
     */
    static void reinstallZip(Path zip, String version, Consumer<String> status) throws IOException, InterruptedException {
        Path target = folderOf(version);
        String previous = currentVersion(); // read while the folder is still in its place
        Path kept = installs().resolve(".replaced").resolve(target.getFileName().toString());
        if (Files.exists(kept)) deleteTree(kept); // an older replaced copy of the same version
        Files.createDirectories(kept.getParent());
        try {
            Files.move(target, kept);
        } catch (IOException held) { // Windows: a file in it is open somewhere
            throw new IOException(t("The installed version is in use and can't be replaced. Quit Bitwig Studio and the Patchbay window, then try again.")
                + " (" + held.getMessage() + ")");
        }
        try {
            unpack(zip, version, status);
            status.accept(t("Carrying over mods, themes and maps…"));
            carryOver(kept, target);
            if (previous != null && !previous.equals(version)) carryOver(folderOf(previous), target);
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (Files.exists(target)) deleteTree(target);
            Files.move(kept, target);
            throw e;
        }
        setCurrent(version);
    }

    /** The mods an install came with (its BUILD-INFO.json) whose folders are no longer in its mods folder. */
    static List<String> missingBundled(Path install) {
        return Mods.bundled(install).stream().filter(id -> !Files.isDirectory(install.resolve("mods").resolve(id))).sorted().toList();
    }

    /** Copies the missing mods of an install from a fresh copy of the same version; nothing there is replaced. */
    static List<String> copyMissingBundled(Path fresh, Path install) throws IOException {
        List<String> copied = new ArrayList<>();
        for (String id : missingBundled(install)) {
            Path from = fresh.resolve("mods").resolve(id);
            if (!Files.isDirectory(from)) continue;
            copyTree(from, install.resolve("mods").resolve(id));
            copied.add(id);
        }
        return copied;
    }

    /** Copies mods and themes the new install doesn't have yet; nothing in the new install is replaced. */
    static int carryOver(Path from, Path to) throws IOException {
        int copied = 0;
        for (String folder : new String[] { "mods", "components" }) {
            Path src = from.resolve(folder);
            if (!Files.isDirectory(src)) continue;
            Files.createDirectories(to.resolve(folder));
            try (Stream<Path> s = Files.list(src)) {
                for (Path item : s.toList()) {
                    String name = item.getFileName().toString();
                    if (name.startsWith(".")) continue;
                    Path dest = to.resolve(folder).resolve(name);
                    if (Files.exists(dest)) continue;
                    copyTree(item, dest);
                    copied++;
                }
            }
        }
        return copied + carryMaps(from.resolve("maps"), to.resolve("maps"));
    }

    /**
     * Copies the map packs (maps/<pack id>, imported in Patchbay) for the Bitwig builds the new install has no
     * pack for. Patchbay stops when two packs match the installed Bitwig, or when a pack is broken, so a pack is
     * copied only when its map.json names a target_jar_sha256 that no pack in the new install has.
     */
    static int carryMaps(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from)) return 0;
        Set<String> targets = new HashSet<>(mapTargets(to).values());
        int copied = 0;
        for (Map.Entry<Path, String> pack : mapTargets(from).entrySet()) {
            Path dest = to.resolve(pack.getKey().getFileName().toString());
            if (Files.exists(dest) || !targets.add(pack.getValue())) continue;
            copyTree(pack.getKey(), dest);
            copied++;
        }
        return copied;
    }

    /** The map packs in a maps folder with the Bitwig build each is for (its target_jar_sha256); broken ones are left out. */
    static Map<Path, String> mapTargets(Path maps) throws IOException {
        Map<Path, String> out = new LinkedHashMap<>();
        if (!Files.isDirectory(maps)) return out;
        try (Stream<Path> s = Files.list(maps)) {
            for (Path dir : s.filter(Files::isDirectory).sorted().toList()) {
                if (dir.getFileName().toString().startsWith(".")) continue;
                try {
                    String sha = Mods.Json.text(Mods.Json.object(Mods.Json.parse(Files.readString(dir.resolve("map.json")))), "target_jar_sha256");
                    if (sha != null && !sha.isBlank()) out.put(dir, sha);
                } catch (IOException | RuntimeException e) {
                    // no or no readable map.json: not a pack Patchbay could use, so not carried over
                }
            }
        }
        return out;
    }

    static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> s = Files.walk(from)) {
            for (Path p : s.toList()) {
                Path d = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(d);
                else Files.copy(p, d, StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
    }

    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        if (!root.toAbsolutePath().normalize().startsWith(data().toAbsolutePath().normalize()))
            throw new IOException("refusing to delete outside the launcher's folder: " + root);
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    // ---------- system (details in Platform) ----------

    static boolean bitwigRunning() { return Platform.bitwigRunning(); }
    static boolean patchbayRunning() { return Platform.patchbayRunning(); }
    static void notifyUser(String text) { Platform.notifyUser(text); }

    static void startPatchbay() throws IOException {
        String v = currentVersion();
        if (v == null) throw new IOException(t("Patchbay isn't installed."));
        Files.createDirectories(logFile().getParent());
        Platform.startPatchbay(folderOf(v), logFile());
    }

    // ---------- window ----------

    private final JFrame frame = new JFrame("Patchbay Launcher");
    private final JLabel installedLabel = Theme.label(" ", Theme.text(14f), Theme.MUTED);
    private final JLabel latestLabel = Theme.label(" ", Theme.bold(16f), Theme.TEXT);
    private final JLabel activeLabel = Theme.label(" ", Theme.mono(12f), Theme.MUTED);
    private final JComboBox<String> versionBox = new JComboBox<>();
    private final JButton installButton = Theme.button(" ", "primary");
    private final JButton restoreButton = Theme.button(t("Restore Patchbay's mods"), "secondary");
    private final JButton startButton = Theme.button(t("Start Patchbay"), "start");
    private final JProgressBar bar = new JProgressBar(0, 1000);
    private final JLabel statusLabel = Theme.label(" ", Theme.text(13f), Theme.MUTED);
    private final JComboBox<String> languageBox = new JComboBox<>();
    private final JButton dockButton = Theme.button(Platform.pinLabel(), "secondary");
    /** Opens the launcher's settings; it sits in the bottom bar, beside the dark / light switch. */
    private final JButton settingsButton = Theme.button(t("Settings"), "secondary");
    private final JButton guideButton = Theme.button(t("Guide"), "secondary");
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final Map<String, JButton> nav = new LinkedHashMap<>();
    private final Mods.Panel modsPanel = new Mods.Panel(this::modUpdatesFound);
    private final Devices.Panel devicesPanel = new Devices.Panel();
    private final Themes.Panel themesPanel = new Themes.Panel();
    /** On the bottom bar: the status line of the Mods, Devices or Themes panel in view, nothing on the other pages. */
    private final CardLayout barStatuses = new CardLayout();
    private final JPanel barStatus = new JPanel(barStatuses);
    private final Sources.Panel sourcesPanel = new Sources.Panel(this::sourcesChanged, this::newSourcesFound);
    private List<Release> releases = List.of();
    private boolean busy;

    private void modUpdatesFound(int updates) {
        JButton b = nav.get("gear");
        if (b == null) return;
        b.putClientProperty("badge", updates);
        b.getAccessibleContext().setAccessibleDescription(updates > 0 ? t("Updates: ") + updates : null);
        b.revalidate();
        b.repaint();
    }

    /** The red count on the Sources tab: recommended sources the user hasn't looked at in Recommended. */
    private void newSourcesFound(int count) {
        JButton b = nav.get("sources");
        if (b == null) return;
        b.putClientProperty("badge", count);
        b.getAccessibleContext().setAccessibleDescription(count > 0 ? t("New recommended sources: ") + count : null);
        b.revalidate();
        b.repaint();
    }

    /** After the user changed the sources: every section loads again from the new set. */
    private void sourcesChanged() {
        checkReleases();
        modsPanel.reload();
        devicesPanel.sourcesChanged();
        themesPanel.sourcesChanged();
    }

    /** My gear and Browse share one page: Mods, Devices or Themes under a row of keys, the same lists in two modes. */
    private final CardLayout kinds = new CardLayout();
    private final JPanel kindCards = new JPanel(kinds);
    private final Map<String, JButton> kindKeys = new LinkedHashMap<>();
    /** Mods, Devices or Themes: the list on screen under My gear or Browse. */
    private String shownKind = "mods";
    /** The page My gear and Browse share: the row of Mods / Devices / Themes keys over the chosen list. */
    private JPanel libraryPage() {
        JPanel strip = Theme.tabStrip(t("Kind"));
        String[][] items = { { "mods", t("Mods") }, { "devices", t("Devices") }, { "themes", t("Themes") } };
        for (String[] it : items) {
            JButton b = Theme.button(it[1], "nav");
            b.addActionListener(e -> showKind(it[0]));
            kindKeys.put(it[0], b);
            strip.add(b);
        }
        // each tab carries the count of its list, as it is filtered now
        modsPanel.countTo(n -> showCount("mods", n));
        devicesPanel.countTo(n -> showCount("devices", n));
        themesPanel.countTo(n -> showCount("themes", n));
        kindCards.setOpaque(false);
        modsPanel.browseLink(() -> select("browse:mods"));
        devicesPanel.browseLink(() -> select("browse:devices"));
        kindCards.add(modsPanel, "mods");
        kindCards.add(devicesPanel, "devices");
        kindCards.add(themesPanel, "themes");
        JPanel head = new JPanel(new BorderLayout(16, 0));
        head.setOpaque(false);
        head.setBorder(new javax.swing.border.EmptyBorder(14, 18, 0, 18));
        head.add(strip, BorderLayout.WEST);
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(false);
        page.add(head, BorderLayout.NORTH);
        page.add(kindCards, BorderLayout.CENTER);
        return page;
    }

    /** Shows Mods, Devices or Themes on the My gear / Browse page; each of the two tabs remembers its own. */
    private void showKind(String kind) {
        shownKind = kind;
        kinds.show(kindCards, kind);
        for (Map.Entry<String, JButton> e : kindKeys.entrySet()) {
            e.getValue().putClientProperty("current", e.getKey().equals(kind));
            e.getValue().repaint();
        }
        if (shownTab.equals("gear") || shownTab.equals("browse")) I18n.remember(shownTab + "Kind", kind);
        barStatuses.show(barStatus, kind);
        if (kind.equals("devices")) devicesPanel.shown();
        if (kind.equals("themes")) themesPanel.shown();
    }

    /** The count beside a Mods / Devices / Themes tab: how many its list shows. */
    private void showCount(String kind, int n) {
        JButton b = kindKeys.get(kind);
        b.putClientProperty("count", String.valueOf(n));
        b.revalidate();
        b.repaint();
    }

    private void select(String key) {
        String kind = null;
        if (key.contains(":")) { kind = key.substring(key.indexOf(':') + 1); key = key.substring(0, key.indexOf(':')); } // e.g. browse:devices
        if (key.equals("mods") || key.equals("devices") || key.equals("themes")) { kind = key; key = "gear"; } // the tabs before My gear and Browse
        shownTab = key;
        boolean library = key.equals("gear") || key.equals("browse");
        cards.show(content, library ? "library" : key);
        barStatuses.show(barStatus, library ? shownKind : "none");
        for (Map.Entry<String, JButton> e : nav.entrySet()) {
            e.getValue().putClientProperty("current", e.getKey().equals(key));
            e.getValue().repaint();
        }
        guideButton.putClientProperty("current", key.equals("guide"));
        guideButton.repaint();
        if (key.equals("patchbay")) refreshButtons(); // Restore Patchbay's mods shows when one was uninstalled in Mods
        if (library) {
            boolean browse = key.equals("browse");
            modsPanel.browseMode(browse);
            devicesPanel.browseMode(browse);
            themesPanel.browseMode(browse);
            if (kind == null) kind = String.valueOf(I18n.setting(key + "Kind"));
            showKind(kindKeys.containsKey(kind) ? kind : "mods");
        }
        if (key.equals("sources")) sourcesPanel.shown();
    }

    /** The mark beside the name: a socket with two jacks and a cable, drawn in the accent. */
    private static final class Logo extends JComponent {
        Logo() { setPreferredSize(new Dimension(28, 28)); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.ACCENT);
            g2.setStroke(new BasicStroke(2f));
            Theme.roundRect(g2, 2, 2, 24, 24, 12);
            g2.fillOval(8, 8, 5, 5);
            g2.fillOval(16, 16, 5, 5);
            g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            java.awt.geom.Path2D cable = new java.awt.geom.Path2D.Float();
            cable.moveTo(10.5, 13);
            cable.curveTo(10.5, 19, 18.5, 12, 18.5, 18);
            g2.draw(cable);
            g2.dispose();
        }
    }

    /** The picture at size x size, halved step by step so it stays smooth (the source is already loaded by ImageIcon). */
    private static java.awt.image.BufferedImage scaled(Image raw, int size) {
        Image cur = raw;
        int w = raw.getWidth(null);
        do {
            w = Math.max(size, w / 2);
            java.awt.image.BufferedImage next = new java.awt.image.BufferedImage(w, w, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = next.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.drawImage(cur, 0, 0, w, w, null);
            g2.dispose();
            cur = next;
        } while (w > size);
        return (java.awt.image.BufferedImage) cur;
    }

    /** The app's picture (the Patchbay character) at the given size; the drawn mark when the picture is missing. */
    static JComponent appIcon(int size) {
        java.net.URL url = PatchbayLauncher.class.getResource("/icon-128.png");
        if (url == null) return new Logo();
        Image raw = new ImageIcon(url).getImage();
        // a sharp picture on Retina screens too: the 2x version is picked there
        Image sharp = new java.awt.image.BaseMultiResolutionImage(scaled(raw, size), scaled(raw, size * 2));
        JLabel l = new JLabel(new ImageIcon(sharp));
        l.setPreferredSize(new Dimension(size, size));
        l.getAccessibleContext().setAccessibleName("Patchbay Launcher");
        return l;
    }

    /**
     * On a Mac the top bar stands in for the title bar: dragging its empty part moves the window and a double click
     * zooms it, as on a title bar.
     */
    private void moveWindowBy(JComponent bar) {
        java.awt.event.MouseAdapter drag = new java.awt.event.MouseAdapter() {
            private Point from;
            @Override public void mousePressed(java.awt.event.MouseEvent e) { from = e.getLocationOnScreen(); }
            @Override public void mouseDragged(java.awt.event.MouseEvent e) {
                if (from == null || (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) return;
                Point now = e.getLocationOnScreen();
                frame.setLocation(frame.getX() + now.x - from.x, frame.getY() + now.y - from.y);
                from = now;
            }
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) frame.setExtendedState(frame.getExtendedState() ^ Frame.MAXIMIZED_BOTH);
            }
        };
        bar.addMouseListener(drag);
        bar.addMouseMotionListener(drag);
    }

    /**
     * On a Mac the top of the window is the system's title bar under our own: it takes the mouse release, so a button
     * there would light up and never act. The buttons on the bar act on the press instead.
     */
    private static void clickOnPress(Container bar) {
        for (Component c : bar.getComponents()) {
            if (c instanceof AbstractButton b) {
                b.addMouseListener(new java.awt.event.MouseAdapter() {
                    @Override public void mousePressed(java.awt.event.MouseEvent e) {
                        if (javax.swing.SwingUtilities.isLeftMouseButton(e) && b.isEnabled()) b.doClick(0);
                    }
                });
            } else if (c instanceof Container inner) clickOnPress(inner);
        }
    }

    /** The bar across the top: the sections as tabs, Patchbay's tab, the active Patchbay and the button that starts it. */
    private JComponent topBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0)) {
            /** The sections sit in the middle of the window, moving left only when Patchbay's part needs the room. */
            @Override public void doLayout() {
                super.doLayout();
                Component middle = ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.CENTER);
                Component right = ((BorderLayout) getLayout()).getLayoutComponent(BorderLayout.EAST);
                if (middle == null) return;
                int w = middle.getPreferredSize().width, from = getInsets().left;
                int x = Math.max(from, Math.min((getWidth() - w) / 2, (right == null ? getWidth() - getInsets().right : right.getX() - 16) - w));
                middle.setBounds(x, middle.getY(), w, middle.getHeight());
            }
        };
        bar.setBackground(Theme.TITLE);
        // on a Mac the window's red, yellow and green buttons sit on this bar: room for them at the left
        bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.HAIR),
            new EmptyBorder(11, Platform.MAC ? 84 : 18, 11, 18)));
        if (Platform.MAC) moveWindowBy(bar);

        // in the middle: what you work with (My gear, Browse, Sources); right: everything about Patchbay (its tab, version, Start)
        JPanel tabs = Theme.tabStrip(t("Sections"));
        String[][] items = { { "gear", "My gear" }, { "browse", "Browse" }, { "sources", t("Sources") } };
        for (String[] it : items) {
            JButton b = Theme.button(it[1], "nav");
            b.addActionListener(e -> select(it[0]));
            nav.put(it[0], b);
            tabs.add(b);
        }
        JPanel middle = new JPanel(new GridBagLayout());
        middle.setOpaque(false);
        middle.add(tabs);
        bar.add(middle, BorderLayout.CENTER);
        JPanel patchbayTab = Theme.tabStrip("Patchbay");
        JButton patchbay = Theme.button("Patchbay", "nav");
        patchbay.addActionListener(e -> select("patchbay"));
        nav.put("patchbay", patchbay);
        patchbayTab.add(patchbay);

        activeLabel.setToolTipText(t("Active Patchbay"));
        bar.add(Theme.row(12, patchbayTab, activeLabel, startButton), BorderLayout.EAST);
        ((JPanel) bar.getComponent(bar.getComponentCount() - 1)).setLayout(new GridBagLayout());
        // narrow windows (and longer words in German or French) drop the extras first
        bar.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                int w = bar.getWidth();
                activeLabel.setVisible(w >= 1000);
            }
        });
        if (Platform.MAC) clickOnPress(bar);
        return bar;
    }

    /**
     * The thin bar along the bottom: the dark / light switch, a line, then Settings, Guide, Report a problem, Project page
     * and Discord as bare icons named in their tooltips; the launcher's version at the right.
     */
    private JComponent bottomBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(Theme.TITLE);
        bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.LINE), new EmptyBorder(6, 16, 6, 16)));
        Theme.ModeSwitch mode = new Theme.ModeSwitch(!Theme.look().dark(), t("Light appearance"),
            t("Dark appearance"), this::appearanceChosen);
        JPanel left = new JPanel();
        left.setOpaque(false);
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        left.add(mode);
        JSeparator line = new JSeparator(SwingConstants.VERTICAL);
        line.setForeground(Theme.LINE);
        line.setMaximumSize(new Dimension(1, 20));
        left.add(Box.createHorizontalStrut(8));
        left.add(line);
        left.add(Box.createHorizontalStrut(8));
        iconOnly(settingsButton, BarIcon.SETTINGS, t("Settings"), null);
        settingsButton.addActionListener(e -> showSettings());
        iconOnly(guideButton, BarIcon.GUIDE, t("Guide"), t("How to use the launcher"));
        guideButton.addActionListener(e -> select("guide"));
        JButton discord = Theme.button("", "bare");
        iconOnly(discord, BarIcon.DISCORD, "Discord", t("The launcher's channel on the Bitwig Discord"));
        discord.addActionListener(e -> browse(DISCORD));
        left.add(settingsButton);
        left.add(Box.createHorizontalStrut(6));
        left.add(guideButton);
        for (JComponent b : aboutButtons()) { left.add(Box.createHorizontalStrut(6)); left.add(b); }
        left.add(Box.createHorizontalStrut(6));
        left.add(discord);
        bar.add(left, BorderLayout.WEST);
        barStatus.removeAll();
        barStatus.setOpaque(false);
        barStatus.setBorder(new EmptyBorder(0, 16, 0, 16));
        barStatus.add(new JLabel(), "none");
        barStatus.add(modsPanel.status(), "mods");
        barStatus.add(devicesPanel.status(), "devices");
        barStatus.add(themesPanel.status(), "themes");
        bar.add(barStatus, BorderLayout.CENTER);
        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.X_AXIS));
        JButton connection = Theme.connectionKey(); // GitHub: online, offline or at its limit, for the whole launcher
        connection.putClientProperty("small", true);
        connection.setFont(Theme.text(12f));
        right.add(connection);
        right.add(Box.createHorizontalStrut(12));
        right.add(aboutLauncher());
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    /** A key on the bottom bar showing only its icon, without a frame; the tooltip gives its name and, below, what it does. */
    private static void iconOnly(JButton b, Icon icon, String name, String about) {
        b.putClientProperty("kind", "bare");
        b.updateUI();
        b.setBorder(new EmptyBorder(0, 8, 0, 8));
        b.putClientProperty("small", true);
        b.setText(null);
        b.setIcon(icon);
        b.setToolTipText(about == null ? name : "<html><div style='width:300px'><b>" + name + "</b><br>" + about + "</div></html>");
        b.getAccessibleContext().setAccessibleName(name);
        if (about != null) b.getAccessibleContext().setAccessibleDescription(about);
    }

    /** On the bottom bar: "Patchbay Launcher 0.9.11" (a click shows the version, what's new and the system) and, when there is one, the new version to install. */
    private JComponent aboutLauncher() {
        JLabel version = Theme.label("Patchbay Launcher " + VERSION, Theme.mono(11f), Theme.MUTED);
        version.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        version.setToolTipText(t("Version, what's new and system information"));
        version.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { showLauncherPage(); }
            @Override public void mouseEntered(java.awt.event.MouseEvent e) { version.setForeground(Theme.ACCENT_TEXT); }
            @Override public void mouseExited(java.awt.event.MouseEvent e) { version.setForeground(Theme.MUTED); }
        });
        JPanel about = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        about.setOpaque(false);
        about.setBorder(new EmptyBorder(0, 6, 0, 0));
        about.add(version);
        about.add(launcherLink);
        about.setLayout(new GridBagLayout()); // centred on the bar's height, like the buttons beside it
        return about;
    }

    /** The tab on screen, so a rebuilt window opens on the same one. */
    private String shownTab = "patchbay";
    /** The first size of the window: most of the screen's free space (without the menu bar and Dock), 1200×760 at least and 1600×1000 at most, never beyond the screen. */
    static Dimension startSize() {
        Rectangle free = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.max(1200, Math.min(1600, free.width * 8 / 10));
        int h = Math.max(760, Math.min(1000, free.height * 85 / 100));
        return new Dimension(Math.min(w, free.width), Math.min(h, free.height));
    }

    /** The window's place and size from the last time, if its top still lies on a screen; else null (the start size). */
    static Rectangle savedWindow() {
        String kept = I18n.setting("window");
        if (kept == null) return null;
        try {
            String[] n = kept.split(",");
            Rectangle r = new Rectangle(Integer.parseInt(n[0].strip()), Integer.parseInt(n[1].strip()), Integer.parseInt(n[2].strip()), Integer.parseInt(n[3].strip()));
            for (GraphicsDevice screen : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                Rectangle on = screen.getDefaultConfiguration().getBounds();
                if (on.contains(r.x + Math.min(r.width, 200) / 2, r.y + 10)) {
                    r.width = Math.max(980, Math.min(r.width, on.width));
                    r.height = Math.max(640, Math.min(r.height, on.height));
                    return r;
                }
            }
        } catch (RuntimeException unreadable) { }
        return null;
    }

    /** The window's last place and size while not maximized. */
    private Rectangle normalBounds;

    /** Keeps the window's place and size (as it is when not maximized) for the next start. */
    /**
     * The display scale changed with the launcher open (Windows: Settings › Display, or another screen): Java keeps
     * drawing through buffers made for the old scale and the window comes out in pieces until it is opened again.
     * Checked once a second while the window is open; on a change the window is drawn afresh at the new scale.
     */
    private static void followScale(JFrame window) {
        double[] last = { scaleOf(window) };
        javax.swing.Timer check = new javax.swing.Timer(1000, e -> {
            double now = scaleOf(window);
            if (now == last[0]) return;
            last[0] = now;
            redrawAtScale(window);
        });
        check.start();
        window.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { check.stop(); }
        });
    }

    private static double scaleOf(Window window) {
        GraphicsConfiguration gc = window.getGraphicsConfiguration();
        return gc == null ? 1 : gc.getDefaultTransform().getScaleX();
    }

    /** Swing's buffers made anew (the old ones keep the old scale), then the whole window laid out and drawn again. */
    private static void redrawAtScale(JFrame window) {
        RepaintManager.currentManager(window).setDoubleBufferingEnabled(false); // lets go of the old buffers
        RepaintManager.setCurrentManager(new RepaintManager());
        invalidateAll(window);
        window.validate();
        window.repaint();
    }

    private static void invalidateAll(Component c) {
        c.invalidate();
        if (c instanceof Container box) for (Component inside : box.getComponents()) invalidateAll(inside);
    }

    private void saveWindow() {
        boolean max = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
        Rectangle r = max && normalBounds != null ? normalBounds : frame.getBounds();
        I18n.remember("window", r.x + "," + r.y + "," + r.width + "," + r.height);
        I18n.remember("windowState", max ? "max" : "normal");
    }

    /** Where the previous window was, for a window rebuilt after a language or appearance change; null on start. */
    private Rectangle keptBounds;
    private int keptState = Frame.NORMAL;
    private String keptTab;

    /** Builds the window again (new language or colours) at the same place, size and tab as the old one. */
    private void rebuild() {
        reuseUntil = System.currentTimeMillis() + 60_000; // the new window shows the lists already read, without reading them again
        PatchbayLauncher next = new PatchbayLauncher();
        int state = frame.getExtendedState();
        frame.setExtendedState(Frame.NORMAL); // the size before maximizing, so un-maximizing still works
        next.keptBounds = frame.getBounds();
        next.keptState = state & ~Frame.ICONIFIED;
        next.keptTab = shownTab;
        boolean settingsOpen = settings != null && settings.isShowing(); // a look or language picked there: open again over the new window
        frame.dispose();
        next.show();
        if (settingsOpen) SwingUtilities.invokeLater(next::showSettings);
    }

    /** Dark or light from the switch on the bottom bar: Modern dark or light, or Classic's own dark mode. */
    private void appearanceChosen(boolean light) {
        if (Theme.look().classic()) classicChosen("classicDark", String.valueOf(!light));
        else lookChosen(light ? Theme.Look.MODERN_LIGHT : Theme.Look.MODERN_DARK);
    }

    /** Classic's style, colour or dark mode changed: kept in the settings; the window is built again in it. */
    private void classicChosen(String key, String value) {
        if (value.equals(String.valueOf(I18n.setting(key)))) return;
        if (busy) {
            JOptionPane.showMessageDialog(frame, t("Wait until the launcher finishes what it is doing."),
                "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        I18n.remember(key, value);
        Theme.choose(Theme.look());
        Theme.use(Theme.look());
        Theme.install();
        rebuild();
    }

    /** A look from Settings or the bottom bar: kept in the settings; the window is built again in it, like after a language change. */
    private void lookChosen(Theme.Look l) {
        if (l == Theme.look()) return;
        if (busy) {
            JOptionPane.showMessageDialog(frame, t("Wait until the launcher finishes what it is doing."),
                "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Theme.choose(l);
        Theme.use(l);
        Theme.install();
        rebuild();
    }

    /** The bottom bar's icons, drawn as thin lines in a quiet colour: Settings, Guide, Report a problem, Project page, Discord. */
    private enum BarIcon implements Icon {
        SETTINGS, GUIDE, REPORT, PROJECT, DISCORD;

        @Override public int getIconWidth() { return 16; }
        @Override public int getIconHeight() { return 16; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            g2.setColor(c instanceof AbstractButton b && b.getModel().isRollover() ? Theme.TEXT : Theme.SOFT);
            g2.setStroke(new BasicStroke(1.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            java.awt.geom.Path2D.Float p = new java.awt.geom.Path2D.Float();
            switch (this) {
                case SETTINGS -> { // a gear: eight teeth round a hole
                    for (int i = 0; i < 8; i++) {
                        double t = Math.toRadians(i * 45);
                        double[][] corners = { { 5.2, -15 }, { 7, -9 }, { 7, 9 }, { 5.2, 15 } };
                        for (int k = 0; k < corners.length; k++) {
                            double r = corners[k][0], u = t + Math.toRadians(corners[k][1]);
                            float gx = (float) (8 + r * Math.cos(u)), gy = (float) (8 + r * Math.sin(u));
                            if (i == 0 && k == 0) p.moveTo(gx, gy); else p.lineTo(gx, gy);
                        }
                    }
                    p.closePath();
                    p.append(new java.awt.geom.Ellipse2D.Float(5.8f, 5.8f, 4.4f, 4.4f), false);
                }
                case GUIDE -> { // an open book
                    p.moveTo(2, 3); p.lineTo(6.5f, 3); p.quadTo(8, 3, 8, 4.5f); p.lineTo(8, 13); p.quadTo(8, 11.5f, 6.5f, 11.5f); p.lineTo(2, 11.5f); p.closePath();
                    p.moveTo(14, 3); p.lineTo(9.5f, 3); p.quadTo(8, 3, 8, 4.5f); p.moveTo(8, 13); p.quadTo(8, 11.5f, 9.5f, 11.5f); p.lineTo(14, 11.5f); p.lineTo(14, 3);
                }
                case REPORT -> { // a warning triangle
                    p.moveTo(8, 2); p.lineTo(14.5f, 13.5f); p.lineTo(1.5f, 13.5f); p.closePath();
                    p.moveTo(8, 6.5f); p.lineTo(8, 9.7f); p.moveTo(8, 11.6f); p.lineTo(8, 11.7f);
                }
                case PROJECT -> { // </>
                    p.moveTo(5.5f, 4.5f); p.lineTo(2, 8); p.lineTo(5.5f, 11.5f);
                    p.moveTo(10.5f, 4.5f); p.lineTo(14, 8); p.lineTo(10.5f, 11.5f);
                }
                case DISCORD -> { // a speech bubble
                    p.moveTo(2.5f, 3); p.lineTo(13.5f, 3); p.lineTo(13.5f, 10.5f); p.lineTo(7, 10.5f); p.lineTo(4, 13); p.lineTo(4, 10.5f); p.lineTo(2.5f, 10.5f); p.closePath();
                }
            }
            g2.draw(p);
            g2.dispose();
        }
    }

    /** An arrow into a tray, for "New version" in the top bar. */
    private static final class DownloadIcon implements Icon {
        @Override public int getIconWidth() { return 12; }
        @Override public int getIconHeight() { return 12; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            g2.setColor(Theme.ACCENT);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(6, 1, 6, 8);
            g2.drawPolyline(new int[] { 3, 6, 9 }, new int[] { 5, 8, 5 }, 3);
            g2.drawPolyline(new int[] { 1, 1, 11, 11 }, new int[] { 8, 11, 11, 8 }, 4);
            g2.dispose();
        }
    }

    /** A framed part of the Patchbay page: an optional header line (title left, extra right) over the body. */
    private static JPanel section(JComponent title, JComponent right, JComponent body) {
        JPanel card = new Theme.Card(new BorderLayout(), Theme.FRAME);
        if (title != null) {
            JPanel head = new JPanel(new BorderLayout(12, 0));
            head.setOpaque(false);
            head.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.EDGE), new EmptyBorder(10, 14, 10, 14)));
            head.add(title, BorderLayout.CENTER);
            if (right != null) head.add(right, BorderLayout.EAST);
            card.add(head, BorderLayout.NORTH);
        }
        body.setBorder(new EmptyBorder(12, 14, 12, 14));
        card.add(body, BorderLayout.CENTER);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        return card;
    }

    /** Saving what the user set up into one file, and bringing it back. */
    private JPanel backupSection() {
        JButton save = Theme.button(t("Save a backup…"), "secondary");
        save.addActionListener(e -> saveBackup());
        JButton restore = Theme.button(t("Restore from a backup…"), "secondary");
        restore.addActionListener(e -> restoreBackup());
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.add(Theme.wrapped(t("A backup of your settings: the mods switched on, the chosen theme with the theme files, and the sources in one file, for example to move to another computer."),
            420, Theme.MUTED, 13f), BorderLayout.CENTER);
        row.add(Theme.row(8, save, restore), BorderLayout.EAST);
        return section(null, null, row);
    }

    private void saveBackup() {
        FileDialog pick = new FileDialog(frame, t("Save the settings backup"), FileDialog.SAVE);
        pick.setFile(Backup.defaultName());
        pick.setVisible(true);
        if (pick.getFile() == null) return;
        String name = pick.getFile().toLowerCase(java.util.Locale.ROOT).endsWith(".zip") ? pick.getFile() : pick.getFile() + ".zip";
        try {
            int files = Backup.save(Path.of(pick.getDirectory(), name), Devices.patchbaySettings(), Themes.components(), Sources.file());
            statusLabel.setText(files == 0 ? t("There is nothing to save yet: Patchbay hasn't been started and there are no sources of your own.")
                : t("Backup saved: ") + name);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(frame, t("Couldn't save the backup: ") + ex.getMessage(), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void restoreBackup() {
        if (bitwigRunning() || patchbayRunning()) {
            JOptionPane.showMessageDialog(frame, t("Close Patchbay and Bitwig, then restore the backup."),
                "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        FileDialog pick = new FileDialog(frame, t("Choose a settings backup"), FileDialog.LOAD);
        pick.setFilenameFilter((dir, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".zip"));
        if (Platform.WINDOWS) pick.setFile("*.zip");
        pick.setVisible(true);
        if (pick.getFile() == null) return;
        int answer = JOptionPane.showConfirmDialog(frame,
            t("Restoring replaces the current list of mods switched on, the chosen theme and the sources. Continue?"),
            "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) return;
        try {
            Backup.restore(Path.of(pick.getDirectory(), pick.getFile()), Devices.patchbaySettings(), Themes.components(), Sources.file());
            rebuild(); // the lists and sources are read again
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(frame, t("Couldn't restore the backup: ") + ex.getMessage(), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** A red count, as macOS marks updates. */
    private static final class Count extends JLabel {
        int value;
        Count() { setPreferredSize(new Dimension(24, 20)); setVisible(false); }
        void set(int n) {
            value = n;
            setVisible(n > 0);
            getAccessibleContext().setAccessibleName(n > 0 ? t("Updates: ") + n : null);
            repaint();
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            String n = String.valueOf(value);
            g2.setFont(Theme.bold(12f));
            FontMetrics fm = g2.getFontMetrics();
            int w = Math.max(20, fm.stringWidth(n) + 12), x = getWidth() - w, y = (getHeight() - 20) / 2;
            Theme.fillBadge(g2, x, y, w, 20);
            g2.setColor(Color.WHITE);
            g2.drawString(n, x + (w - fm.stringWidth(n)) / 2, y + (20 + fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }

    private final Count patchbayCount = new Count();
    /** Under the version picker: what the picked Patchbay version brings, from its release on GitHub. */
    /** "What's new" of the picked version, in its own frame under the fixed versions part; only it scrolls. */
    private final JPanel releaseNotes = new Theme.Column();
    private final JLabel notesHead = Theme.label(" ", Theme.bold(13f), Theme.TEXT);
    private final JScrollPane notesScroll = new JScrollPane(releaseNotes, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    private final JPanel notesCard = section(notesHead, null, notesScroll);
    private String notesShown;
    private final JLabel carryLabel = Theme.label(" ", Theme.text(13f), Theme.MUTED);

    private JComponent patchbayPage() {
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));

        // 1. versions: "Update available · 0.36.0-dev.14 → 0.36.0-dev.16" with a red count, then the picker
        JPanel v = new JPanel();
        v.setOpaque(false);
        v.setLayout(new BoxLayout(v, BoxLayout.Y_AXIS));
        versionBox.setPreferredSize(new Dimension(240, 32));
        versionBox.setFont(Theme.mono(12f));
        versionBox.getAccessibleContext().setAccessibleName(t("Patchbay version"));
        JPanel pick = Theme.row(10, Theme.label(t("Version"), Theme.text(13f), Theme.MUTED), versionBox, installButton, restoreButton, carryLabel);
        restoreButton.setToolTipText(t("Mods that came with this Patchbay version are missing. The button gets it again and adds only the missing ones; nothing is overwritten."));
        pick.setAlignmentX(Component.LEFT_ALIGNMENT);
        v.add(pick);
        bar.setPreferredSize(new Dimension(10, 4));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 4));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.setVisible(false);
        v.add(Box.createVerticalStrut(10));
        v.add(bar);
        v.add(Box.createVerticalStrut(4));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        // the line under the picker takes room only while it says something
        statusLabel.setVisible(false);
        statusLabel.addPropertyChangeListener("text", e -> statusLabel.setVisible(!statusLabel.getText().isBlank()));
        v.add(statusLabel);
        // the mods that came with Patchbay (its frameworks) are kept out of the Mods list unless this is on
        Theme.Switch showBundled = new Theme.Switch("true".equals(String.valueOf(I18n.setting("showPatchbayMods"))),
            t("Show Patchbay's mods in the Mods tab"), on -> {
                I18n.remember("showPatchbayMods", String.valueOf(on));
                modsPanel.patchbayChanged();
            });
        JPanel bundledRow = Theme.row(10, showBundled, Theme.label(t("Show Patchbay's mods in the Mods tab"), Theme.text(13f), Theme.TEXT),
            Theme.label(t("frameworks that came with Patchbay; other mods need them"), Theme.text(12f), Theme.MUTED));
        bundledRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        v.add(Box.createVerticalStrut(12));
        v.add(bundledRow);
        latestLabel.setFont(Theme.text(13f));
        col.add(section(latestLabel, patchbayCount, v));

        // 2. what's new in the picked version: under the fixed part above, scrolling on its own
        notesScroll.setBorder(BorderFactory.createEmptyBorder());
        notesScroll.getViewport().setOpaque(false);
        notesScroll.setOpaque(false);
        notesScroll.getVerticalScrollBar().setUnitIncrement(16);
        notesCard.setVisible(false);
        JPanel page = new JPanel(new BorderLayout(0, 12));
        page.setOpaque(false);
        page.add(col, BorderLayout.NORTH);
        page.add(notesCard, BorderLayout.CENTER);
        return Theme.page("Patchbay", installedLabel, null, page, null, null);
    }

    /** The languages in the Settings list, in this order: English first. */
    private static final String[] LANGUAGE_CODES = { "en", "de", "fr" }, LANGUAGE_NAMES = { "English", "Deutsch", "Français" };

    /** The launcher's own settings, opened from the bottom bar: language, the settings backup, the data folder, and whose project this is. */
    /** The Settings window, while it is open. */
    private JDialog settings;

    /**
     * Settings, in a window over the launcher: Look and Language first, then the other settings.
     */
    private void showSettings() {
        if (settings != null && settings.isShowing()) { settings.toFront(); return; }
        if (languageBox.getItemCount() == 0) { // filled once: filling fires events, so the listener comes after
            languageBox.addItem(t("System language"));
            for (String name : LANGUAGE_NAMES) languageBox.addItem(name);
            languageBox.setSelectedIndex(Arrays.asList(LANGUAGE_CODES).indexOf(I18n.choice()) + 1);
            languageBox.addActionListener(e -> languageChosen());
            languageBox.setPreferredSize(new Dimension(190, 32));
            languageBox.getAccessibleContext().setAccessibleName(t("Language"));
        }
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.add(settingsRow(t("Look"), looks()));
        col.add(Box.createVerticalStrut(22));
        col.add(settingsRow(t("Language"), languageBox));
        col.add(Box.createVerticalStrut(18));
        col.add(Theme.hairline());
        col.add(Box.createVerticalStrut(18));
        col.add(otherSettings());
        JPanel top = new Theme.Column();
        col.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(col);
        top.setBorder(new EmptyBorder(20, 20, 20, 20));
        JScrollPane scroll = new JScrollPane(top, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);

        settings = new JDialog(frame, t("Settings"), true);
        settings.setUndecorated(true);
        JButton close = Theme.button(t("Close"), "secondary");
        close.addActionListener(e -> settings.dispose());
        JButton cross = Theme.button("×", "bare");
        cross.getAccessibleContext().setAccessibleName(t("Close"));
        cross.addActionListener(e -> settings.dispose());
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.HAIR), new EmptyBorder(8, 20, 8, 12)));
        head.add(Theme.label(t("Settings"), Theme.bold(15f), Theme.ink(true, Theme.STRONG)), BorderLayout.WEST);
        head.add(cross, BorderLayout.EAST);
        if (Theme.look().classic()) { // Classic: a dark blue title bar with white words, the window raised
            head.setOpaque(true);
            head.setBackground(Theme.ACCENT_SEL);
            head.setBorder(new EmptyBorder(4, 8, 4, 4));
            cross.putClientProperty("kind", "secondary");
            cross.updateUI();
            cross.putClientProperty("small", true);
            cross.setPreferredSize(new Dimension(22, 20));
            cross.setBorder(new EmptyBorder(0, 0, 0, 0));
        }
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        foot.setOpaque(false);
        foot.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR), new EmptyBorder(14, 20, 14, 20)));
        foot.add(close);
        JPanel box = new JPanel(new BorderLayout());
        box.setBackground(Theme.FRAME);
        box.setBorder(Theme.look().classic() ? new ClassicLook.Edge(false, 1, 1, 1, 1)
            : BorderFactory.createLineBorder(Theme.LINE));
        box.add(head, BorderLayout.NORTH);
        box.add(scroll, BorderLayout.CENTER);
        box.add(foot, BorderLayout.SOUTH);
        settings.setContentPane(box);
        settings.getRootPane().registerKeyboardAction(e -> settings.dispose(), KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        settings.setSize(new Dimension(620, Math.min(frame.getHeight() - 80, 720)));
        settings.setLocationRelativeTo(frame);
        JPanel dim = new JPanel() { // the launcher darkened behind Settings
            @Override protected void paintComponent(Graphics g) {
                g.setColor(new Color(0, 0, 0, 140));
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        dim.setOpaque(false);
        frame.setGlassPane(dim);
        dim.setVisible(true);
        settings.setVisible(true); // waits here until Settings closes
        dim.setVisible(false);
    }

    /** A setting's name in a quiet column on the left, the control beside it. */
    private static JComponent settingsRow(String name, JComponent control) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        JLabel label = Theme.label(name, Theme.text(13f), Theme.MUTED);
        label.setPreferredSize(new Dimension(130, 30));
        label.setVerticalAlignment(SwingConstants.TOP);
        label.setBorder(new EmptyBorder(7, 0, 0, 0));
        row.add(label, BorderLayout.WEST);
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(control, BorderLayout.WEST);
        row.add(holder, BorderLayout.CENTER);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    /** The looks to pick from, each with three swatches of its colours; Classic's style and colour appear under it while it is on. */
    private JComponent looks() {
        JPanel list = new JPanel();
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.add(lookRow(Theme.Look.MODERN_DARK, t("Modern dark"), t("default"), new Color[] { new Color(0x121212), new Color(0x1C1C1C), new Color(0xFF6A1A) }));
        list.add(Box.createVerticalStrut(6));
        list.add(lookRow(Theme.Look.MODERN_LIGHT, t("Modern light"), "", new Color[] { new Color(0xFBFBF9), new Color(0xF4F4F1), new Color(0xF2600F) }));
        list.add(Box.createVerticalStrut(6));
        list.add(lookRow(Theme.Look.CLASSIC, t("Classic"), "", new Color[] { new Color(0xC0C0C0), Color.WHITE, new Color(0x000080) }));
        if (Theme.look().classic()) {
            list.add(Box.createVerticalStrut(8));
            list.add(classicChoice(t("Style"), "classicTheme", ClassicLook.themes(), Theme.classicTheme()));
            list.add(Box.createVerticalStrut(6));
            list.add(classicChoice(t("Colour"), "classicColour", ClassicLook.colours(), Theme.classicColour()));
        }
        list.add(Box.createVerticalStrut(6));
        list.add(Theme.wrapped(t("The switch on the bottom bar flips dark and light.") + " "
            + t("Classic Look by asanielofficial, used with his permission."), 330, Theme.MUTED, 12f));
        return list;
    }

    /** One of Classic's choices (style or colour) in a drop-down, kept under its key when picked. */
    private JComponent classicChoice(String name, String key, java.util.List<ClassicLook.Choice> choices, String current) {
        JComboBox<ClassicLook.Choice> box = new JComboBox<>(choices.toArray(new ClassicLook.Choice[0]));
        for (ClassicLook.Choice c : choices) if (c.id().equals(current)) box.setSelectedItem(c);
        box.addActionListener(e -> classicChosen(key, ((ClassicLook.Choice) box.getSelectedItem()).id()));
        box.setPreferredSize(new Dimension(220, 30));
        box.getAccessibleContext().setAccessibleName(name);
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.add(Theme.label(name, Theme.text(13f), Theme.TEXT), BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        right.setOpaque(false);
        right.add(box);
        row.add(right, BorderLayout.CENTER);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(330, 32));
        return row;
    }

    /** One look to pick: framed in the accent when it is the one in use. */
    private JComponent lookRow(Theme.Look look, String name, String note, Color[] swatches) {
        boolean on = look == Theme.look(), classic = Theme.look().classic();
        boolean lit = on && !classic; // Classic marks the choice with its radio button, not a highlighted row
        JButton row = new JButton() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (classic) {
                    if (Theme.ring(this)) ClassicLook.focus(g2, 4, 4, getWidth() - 8, getHeight() - 8);
                    g2.dispose();
                    super.paintComponent(g);
                    return;
                }
                g2.setColor(on ? Theme.ACCENT_SEL : getModel().isRollover() && isEnabled() ? Theme.HEAD : Theme.WELL);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
                g2.setColor(on ? Theme.ACCENT : Theme.ring(this) ? Theme.ACCENT : Theme.LINE);
                Theme.roundRect(g2, 0, 0, getWidth() - 1, getHeight() - 1, 6);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        row.putClientProperty("kind", "plain");
        row.updateUI();
        row.setContentAreaFilled(false);
        row.setOpaque(false);
        row.setLayout(new BorderLayout(12, 0));
        row.setBorder(new EmptyBorder(0, 12, 0, 12));
        row.setPreferredSize(new Dimension(330, 38));
        JPanel marks = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int y = (getHeight() - 8) / 2; // the radio mark: an orange dot in a ring when chosen
                if (classic) {
                    ClassicLook.radio(g2, 1, y - 2, on);
                    for (int i = 0; i < swatches.length; i++) {
                        int x = 24 + i * 17;
                        g2.setColor(swatches[i]);
                        g2.fillRect(x, y - 3, 14, 14);
                        ClassicLook.edge(g2, x, y - 3, 14, 14, true);
                    }
                    g2.dispose();
                    return;
                }
                g2.setColor(Theme.ink(on, on ? Theme.ACCENT : Theme.MUTED));
                g2.setStroke(new BasicStroke(1.4f));
                g2.drawOval(1, y - 2, 12, 12);
                if (on) g2.fillOval(4, y + 1, 6, 6);
                for (int i = 0; i < swatches.length; i++) {
                    int x = 24 + i * 17;
                    g2.setColor(swatches[i]);
                    g2.fillRoundRect(x, y - 3, 14, 14, 5, 5);
                    g2.setColor(Theme.LINE);
                    g2.setStroke(new BasicStroke(1f));
                    Theme.roundRect(g2, x, y - 3, 13, 13, 5);
                }
                g2.dispose();
            }
        };
        marks.setOpaque(false);
        marks.setPreferredSize(new Dimension(24 + swatches.length * 17, 20));
        row.add(marks, BorderLayout.WEST);
        row.add(Theme.label(name, Theme.text(13f), Theme.ink(lit, on ? Theme.STRONG : Theme.TEXT)), BorderLayout.CENTER);
        row.add(Theme.label(note, Theme.text(12f), Theme.ink(lit, Theme.MUTED)), BorderLayout.EAST);
        row.getAccessibleContext().setAccessibleName(name + (note.isEmpty() ? "" : " (" + note + ")"));
        row.addActionListener(e -> lookChosen(look));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(330, 38));
        return row;
    }

    /** Everything else in Settings, under Look and Language: backup, the data folder, the GitHub memory, who makes the launcher. */
    private JComponent otherSettings() {
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.add(backupSection());
        col.add(Box.createVerticalStrut(12));

        JButton folder = Theme.button(t("Show the data folder"), "secondary");
        folder.addActionListener(e -> {
            try { Files.createDirectories(data()); } catch (Exception ignored) { }
            Platform.open(data().toString());
        });
        JPanel files = new JPanel(new BorderLayout(12, 0));
        files.setOpaque(false);
        files.add(Theme.wrapped(t("The launcher's data folder: the installed Patchbay versions, settings and logs."), 420, Theme.MUTED, 13f), BorderLayout.CENTER);
        files.add(Theme.row(8, dockButton, folder), BorderLayout.EAST);
        col.add(section(null, null, files));
        col.add(Box.createVerticalStrut(12));

        JButton clear = Theme.button(t("Clear the GitHub memory"), "secondary");
        clear.addActionListener(e -> clearGitHubMemory(clear));
        JPanel memory = new JPanel(new BorderLayout(12, 0));
        memory.setOpaque(false);
        memory.add(Theme.wrapped(t("The launcher keeps the lists it got from GitHub to save requests. If it shows something its repository no longer has, clear this memory: everything is fetched again. Installed mods, devices and themes stay."),
            420, Theme.MUTED, 13f), BorderLayout.CENTER);
        memory.add(Theme.row(8, clear), BorderLayout.EAST);
        col.add(section(null, null, memory));
        col.add(Box.createVerticalStrut(12));

        JPanel about = new JPanel(new BorderLayout());
        about.setOpaque(false);
        about.add(Theme.wrapped(aboutText(), 620, Theme.MUTED, 13f), BorderLayout.CENTER);
        col.add(section(null, null, about));
        col.setAlignmentX(Component.LEFT_ALIGNMENT);
        return col;
    }

    /** Deletes what the launcher kept from GitHub (lists, ETags, mod details) and fetches everything again. */
    private void clearGitHubMemory(JButton button) {
        try {
            Path cache = data().resolve("cache");
            if (Files.exists(cache)) deleteTree(cache);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            return;
        }
        sourcesPanel.refreshOnline(); // reads the sources again, then Patchbay, Mods, Devices and Themes
        button.setText(t("Cleared"));
    }

    /** The launcher's own GitHub page, where its problems are reported (not Patchbay's). */
    static final String PROJECT = "https://github.com/arius77R/patchbay-launcher";
    /** The launcher's channel on the Bitwig Discord server. */
    static final String DISCORD = "https://discord.com/channels/121395249003233280/1571878415781466153";

    /** Who makes the launcher and where to report problems with it, so they don't go to Patchbay's authors. */
    /** Who makes the launcher and where to report its problems: shown on hovering the two buttons in the bottom bar. */
    static String aboutText() {
        return t("Patchbay Launcher is an unofficial project made and supported by Marius R. It is not part of Patchbay: please report problems with the launcher on its GitHub page, not to the authors of Patchbay.");
    }

    /** "Report a problem" and "Project page", small, for the bottom bar; hovering either explains whose project this is. */
    private JComponent[] aboutButtons() {
        JButton report = Theme.button("", "bare");
        report.addActionListener(e -> reportProblem());
        iconOnly(report, BarIcon.REPORT, t("Report a problem"), aboutText());
        JButton page = Theme.button("", "bare");
        page.addActionListener(e -> browse(PROJECT));
        iconOnly(page, BarIcon.PROJECT, t("Project page"), aboutText());
        return new JComponent[] { report, page };
    }

    /**
     * Opens a new issue on GitHub with the system information already in it, so the user only writes what
     * happened; they see all of it before sending. Worked out off the window, since finding Bitwig can take a moment.
     */
    private static void reportProblem() {
        new Thread(() -> {
            String body = "**What happened**\n\n\n**What should have happened**\n\n\n**System information**\n```\n" + SystemInfo.text() + "\n```\n";
            browse(PROJECT + "/issues/new?body=" + java.net.URLEncoder.encode(body, StandardCharsets.UTF_8).replace("+", "%20"));
        }, "report").start();
    }

    private static void browse(String url) {
        Platform.open(url);
    }

    private void show() {
        dockButton.addActionListener(e -> addToDockClicked());
        dockButton.setVisible(false);
        new Thread(() -> {
            Platform.refreshIcon(VERSION);
            boolean offer = (Platform.pinBlocked() == null || (Platform.MAC && Platform.appBundle() != null)) && !Platform.pinned();
            SwingUtilities.invokeLater(() -> dockButton.setVisible(offer));
        }, "dock-check").start();
        installButton.addActionListener(e -> installSelected());
        restoreButton.addActionListener(e -> restoreBundled());
        startButton.addActionListener(e -> start());
        versionBox.addActionListener(e -> refreshButtons());

        content.setBackground(Theme.WELL);
        content.add(patchbayPage(), "patchbay");
        content.add(libraryPage(), "library");
        content.add(sourcesPanel, "sources");
        content.add(Guide.page(), "guide");
        content.add(launcherPage, "launcher");
        fillLauncherPage();
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.WELL);
        root.add(topBar(), BorderLayout.NORTH);
        root.add(bottomBar(), BorderLayout.SOUTH);
        root.add(content, BorderLayout.CENTER);
        frame.setContentPane(root);
        // Cmd+F (Ctrl+F on Windows and Linux): to the search field of the list on screen
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
            KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()), "search");
        root.getActionMap().put("search", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!shownTab.equals("gear") && !shownTab.equals("browse")) return;
                if (shownKind.equals("mods")) modsPanel.focusSearch();
                if (shownKind.equals("devices")) devicesPanel.focusSearch();
            }
        });
        if (Platform.MAC) { // the top bar runs up under a see-through title bar: no grey strip over the launcher
            frame.getRootPane().putClientProperty("apple.awt.fullWindowContent", true);
            frame.getRootPane().putClientProperty("apple.awt.transparentTitleBar", true);
            frame.getRootPane().putClientProperty("apple.awt.windowTitleVisible", false);
        }
        java.net.URL iconUrl = PatchbayLauncher.class.getResource("/icon-128.png");
        if (iconUrl != null) frame.setIconImage(new ImageIcon(iconUrl).getImage());
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(980, 640));
        if (keptBounds != null) {
            frame.setBounds(keptBounds);
            if (keptState != Frame.NORMAL) frame.setExtendedState(keptState);
        } else if (savedWindow() != null) {
            frame.setBounds(savedWindow());
            if ("max".equals(I18n.setting("windowState"))) frame.setExtendedState(Frame.MAXIMIZED_BOTH);
        } else {
            frame.setSize(startSize());
            frame.setLocationRelativeTo(null);
        }
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { saveWindow(); }
        });
        frame.addComponentListener(new java.awt.event.ComponentAdapter() {
            private void note() { if (frame.getExtendedState() == Frame.NORMAL) normalBounds = frame.getBounds(); }
            @Override public void componentMoved(java.awt.event.ComponentEvent e) { note(); }
            @Override public void componentResized(java.awt.event.ComponentEvent e) { note(); }
        });
        followScale(frame);
        refreshLocal();
        String tab = keptTab != null ? keptTab : System.getProperty("launcher.tab", currentVersion() == null ? "patchbay" : "gear");
        String tabKey = tab.contains(":") ? tab.substring(0, tab.indexOf(':')) : tab;
        select(nav.containsKey(tabKey) || List.of("mods", "devices", "themes").contains(tabKey) ? tab : "patchbay");
        frame.setVisible(true);
        if (Theme.look().classic()) // Classic Look: the title bar in its own title colours (Windows 11; Windows 10 keeps its own)
            WindowsTitleBar.paint(frame, Theme.look().dark(), ClassicLook.c("title1"), ClassicLook.c("titleText"), Theme.LINE);
        else WindowsTitleBar.paint(frame, Theme.look().dark(), Theme.TITLE, Theme.TEXT, Theme.LINE); // Windows: no white frame around the launcher
        // the first tab would take the keyboard focus and look selected; the page takes it instead
        content.setFocusable(true);
        content.requestFocusInWindow();
        checkReleases();
        SwingUtilities.invokeLater(this::reportFailedUpdate);
        checkLauncher();
        modsPanel.reload();
    }

    private void addToDockClicked() {
        String blocked = Platform.pinBlocked();
        if (blocked != null) {
            if (!blocked.isEmpty())
                JOptionPane.showMessageDialog(frame, blocked, "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            if (!Platform.pinned()) Platform.pin();
            dockButton.setVisible(false);
            statusLabel.setText(Platform.pinnedMessage());
        } catch (IOException | InterruptedException ex) {
            JOptionPane.showMessageDialog(frame, Platform.pinFailedMessage(), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** After the first install: asks once whether the launcher should go in the Dock (macOS) or the Start menu (Windows). */
    private void offerDock() {
        if (Platform.pinBlocked() != null || "true".equals(I18n.setting("dockAsked")) || Platform.pinned()) return;
        I18n.remember("dockAsked", "true");
        int answer = JOptionPane.showConfirmDialog(frame, Platform.pinQuestion(),
            "Patchbay Launcher", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) addToDockClicked();
    }

    /** Saves the pick and rebuilds the window in the new language. */
    private void languageChosen() {
        int i = languageBox.getSelectedIndex();
        String code = i <= 0 ? I18n.AUTO : LANGUAGE_CODES[i - 1];
        if (busy || code.equals(I18n.choice())) return;
        try {
            I18n.choose(code);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            return;
        }
        rebuild();
    }

    private void refreshLocal() {
        String cur = currentVersion();
        installedLabel.setText((cur == null
            ? t("Patchbay isn't installed yet.")
            : t("Installed version: ") + cur)
            + " · " + t("Source: ") + Sources.patchbay().repo());
        activeLabel.setText(cur == null ? " " : "BML " + cur);
        refreshButtons();
    }

    private void refreshButtons() {
        String cur = currentVersion();
        String sel = (String) versionBox.getSelectedItem();
        startButton.setEnabled(!busy && cur != null);
        boolean fresh = sel != null && release(sel) != null && rebuilt(release(sel));
        installButton.setEnabled(!busy && sel != null && (!sel.equals(cur) || fresh));
        restoreButton.setVisible(cur != null && !missingBundled(folderOf(cur)).isEmpty());
        restoreButton.setEnabled(!busy);
        versionBox.setEnabled(!busy && versionBox.getItemCount() > 0);
        languageBox.setEnabled(!busy);
        if (sel == null || cur == null) installButton.setText(t("Install"));
        else if (sel.equals(cur)) installButton.setText(fresh ? t("Update") : t("Installed"));
        else if (compareVersions(sel, cur) > 0) installButton.setText(t("Update"));
        else installButton.setText(t("Switch to this version"));
        showReleaseNotes(sel);
    }

    /** The picked version's "What's new" under the picker; nothing when its release says nothing. */
    private void showReleaseNotes(String version) {
        if (java.util.Objects.equals(version, notesShown)) return;
        notesShown = version;
        releaseNotes.removeAll();
        Release r = releases.stream().filter(x -> x.version().equals(version)).findFirst().orElse(null);
        JComponent notes = r == null ? null : Theme.releaseNotes(r.notes());
        if (notes != null) {
            notesHead.setText(t("What's new in ") + version);
            releaseNotes.add(notes);
        }
        notesCard.setVisible(notes != null);
        notesCard.revalidate();
        notesCard.repaint();
        SwingUtilities.invokeLater(() -> notesScroll.getVerticalScrollBar().setValue(0)); // a new version's notes start at the top
    }

    private void setBusy(boolean b, String status) {
        busy = b;
        statusLabel.setText(status == null || status.isEmpty() ? " " : status);
        bar.setIndeterminate(false);
        bar.setVisible(b);
        if (!b) bar.setValue(0);
        refreshButtons();
    }

    private void checkReleases() {
        setBusy(true, t("Checking for updates…"));
        bar.setIndeterminate(true);
        new Thread(() -> {
            try {
                List<Release> list = fetchReleases();
                SwingUtilities.invokeLater(() -> releasesLoaded(list));
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    latestLabel.setText(t("Couldn't check for updates."));
                    versionBox.removeAllItems();
                    for (String v : installedVersions()) versionBox.addItem(v);
                    setBusy(false, ex.getMessage());
                });
            }
        }, "releases").start();
    }

    private void releasesLoaded(List<Release> list) {
        releases = list;
        refreshLocal();
        versionBox.removeAllItems();
        for (Release r : list) versionBox.addItem(r.version());
        String newest = list.get(0).version(), cur = currentVersion();
        versionBox.setSelectedItem(newest);
        if (showUpdate() && cur != null)
            notifyUser(newest.equals(cur) ? t("Patchbay was rebuilt, update it on the Patchbay page: ") + newest
                : t("A new Patchbay version is available: ") + newest);
        setBusy(false, "");
    }

    /** Gets the Patchbay in use again and puts back the mods it came with that were uninstalled, switched on. */
    private void restoreBundled() {
        String cur = currentVersion();
        if (cur == null) return;
        if (bitwigRunning() || patchbayRunning()) {
            JOptionPane.showMessageDialog(frame,
                t("Quit Bitwig Studio and the Patchbay window, then try again."),
                "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Release release = releases.stream().filter(r -> r.version().equals(cur)).findFirst().orElse(null);
        if (release == null) {
            JOptionPane.showMessageDialog(frame, t("Couldn't find version ") + cur
                + t(" on GitHub. Check the connection and click Refresh."),
                "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            return;
        }
        setBusy(true, "");
        new Thread(() -> {
            Path zip = data().resolve("downloads").resolve("BML-" + cur + "-" + Platform.suffix() + ".zip");
            Path tmp = null;
            try {
                download(release.url(), zip, (done, total) -> SwingUtilities.invokeLater(() -> {
                    if (total > 0) bar.setValue((int) (done * 1000 / total));
                    else bar.setIndeterminate(true);
                    statusLabel.setText(t("Downloading ") + cur + ": " + done / 1_000_000 + " MB"
                        + (total > 0 ? " / " + total / 1_000_000 + " MB" : ""));
                }));
                SwingUtilities.invokeLater(() -> bar.setIndeterminate(true));
                tmp = Files.createTempDirectory(installs(), ".restore-");
                Platform.unzip(zip, tmp);
                Path fresh = null;
                try (Stream<Path> s = Files.list(tmp)) {
                    for (Path p : s.toList()) if (Files.isDirectory(p.resolve("mods"))) fresh = p;
                }
                if (fresh == null) throw new IOException(t("The archive has no mods folder."));
                List<String> copied = copyMissingBundled(fresh, folderOf(cur));
                for (String id : copied) Mods.setEnabled(id, true);
                SwingUtilities.invokeLater(() -> {
                    setBusy(false, t("Patchbay's mods restored: ") + copied.size());
                    modsPanel.patchbayChanged();
                    themesPanel.patchbayChanged();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setBusy(false, "");
                    JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                });
            } finally {
                try {
                    if (tmp != null) deleteTree(tmp);
                    Files.deleteIfExists(zip);
                } catch (IOException ignored) {
                    // left in the launcher's folder; the next install or restore replaces it
                }
            }
        }, "restore").start();
    }

    private void installSelected() {
        String sel = (String) versionBox.getSelectedItem();
        if (sel == null) return;
        if (bitwigRunning() || patchbayRunning()) {
            JOptionPane.showMessageDialog(frame,
                t("Quit Bitwig Studio and the Patchbay window, then try again."),
                "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Release release = release(sel);
        boolean fresh = release != null && rebuilt(release); // the same version rebuilt: downloaded again, put in place of the old one
        boolean alreadyUnpacked = Files.isRegularFile(folderOf(sel).resolve(Platform.startScript())) && !fresh;
        if (release == null && !alreadyUnpacked) return;
        boolean inUse = sel.equals(currentVersion());
        setBusy(true, "");
        new Thread(() -> {
            Path zip = data().resolve("downloads").resolve("BML-" + sel + "-" + Platform.suffix() + ".zip");
            try {
                boolean replace = fresh;
                if (!alreadyUnpacked) {
                    try {
                        download(release.url(), zip, (done, total) -> SwingUtilities.invokeLater(() -> {
                            if (total > 0) bar.setValue((int) (done * 1000 / total));
                            else bar.setIndeterminate(true);
                            statusLabel.setText(t("Downloading ") + sel + ": " + done / 1_000_000 + " MB"
                                + (total > 0 ? " / " + total / 1_000_000 + " MB" : ""));
                        }));
                        // GitHub's own SHA-256 of the file: a damaged download is refused, and the install's mark stays true to it
                        if (release.digest() != null && !Mods.sha256(zip).equalsIgnoreCase(release.digest()))
                            throw new IOException("BML-" + sel + ": " + t("the SHA-256 doesn't match, the file was refused."));
                    } catch (IOException noFile) {
                        if (!fresh || inUse) throw noFile;
                        replace = false; // the rebuilt file can't be had now: switch to the copy on disk as it is
                    }
                }
                SwingUtilities.invokeLater(() -> bar.setIndeterminate(true));
                Consumer<String> say = s -> SwingUtilities.invokeLater(() -> statusLabel.setText(s));
                if (replace) reinstallZip(zip, sel, say);
                else installZip(zip, sel, say);
                SwingUtilities.invokeLater(() -> {
                    setBusy(false, t("Done. Active version: ") + sel);
                    refreshLocal();
                    releasesLoadedKeepStatus();
                    modsPanel.patchbayChanged();
                    themesPanel.patchbayChanged();
                    offerDock();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setBusy(false, "");
                    refreshLocal();
                    JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                });
            } finally {
                try { Files.deleteIfExists(zip); } catch (IOException ignored) { } // 400 MB not left behind, also after a failure
            }
        }, "install").start();
    }

    /** After an install: the head again and, when a newer version still waits, the picker on it, so its Update key is there. */
    private void releasesLoadedKeepStatus() {
        if (!releases.isEmpty() && showUpdate()) versionBox.setSelectedItem(releases.get(0).version());
    }

    /** The release of a version in the list from GitHub; null when it isn't there. */
    private Release release(String version) {
        return releases.stream().filter(r -> r.version().equals(version)).findFirst().orElse(null);
    }

    /** The head of the versions part, the red count beside it and on the Patchbay tab; true when an update is waiting. */
    private boolean showUpdate() {
        String newest = releases.get(0).version(), cur = currentVersion();
        boolean rebuiltCur = cur != null && newest.equals(cur) && rebuilt(releases.get(0));
        boolean update = cur != null && (compareVersions(newest, cur) > 0 || rebuiltCur);
        String muted = "<font color='" + Theme.hex(Theme.MUTED) + "'>· ";
        if (cur == null) latestLabel.setText(t("Latest version: ") + newest);
        else if (rebuiltCur) latestLabel.setText("<html>" + Theme.UpdateBar.title(1) + " " + muted + cur + " " + t(releases.get(0).updated() == null ? "was rebuilt" : "was rebuilt on ")
            + (releases.get(0).updated() == null ? "" : java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)
                .withZone(java.time.ZoneId.systemDefault()).format(releases.get(0).updated()))
            + "</font></html>");
        else if (update) latestLabel.setText("<html>" + Theme.UpdateBar.title(1) + " " + muted + cur + " → " + newest + "</font></html>");
        else latestLabel.setText(t("You have the latest version."));
        patchbayCount.set(update ? 1 : 0);
        carryLabel.setText(rebuiltCur ? t("The new build gets your mods, themes and maps.") : update ? t("Mods, themes and maps move to the new version.") : " ");
        patchbayUpdate = update;
        patchbayTabBadge();
        return update;
    }

    private boolean patchbayUpdate;

    /** The red count on the Patchbay tab: a new Patchbay (a new launcher is shown in the top bar instead). */
    private void patchbayTabBadge() {
        JButton tab = nav.get("patchbay");
        if (tab == null) return;
        tab.putClientProperty("badge", patchbayUpdate ? 1 : 0);
        tab.revalidate();
        tab.repaint();
    }

    // ---------- the launcher's own window: version and updates, what's new, system information ----------

    /** The newest launcher release on GitHub (this version or a newer one); null until checked or when GitHub can't be reached. */
    private SelfUpdate.Release launcherLatest;
    /** "New version 0.9.6" beside the launcher's version in the top bar: shown only while a newer launcher is out; a click opens the launcher's window. */
    private final JLabel launcherLink = new JLabel();
    {
        launcherLink.setIcon(new DownloadIcon());
        launcherLink.setIconTextGap(5);
        launcherLink.setFont(Theme.text(11f));
        launcherLink.setForeground(Theme.ACCENT_TEXT);
        launcherLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        launcherLink.setToolTipText(t("What's new, and updating the launcher"));
        launcherLink.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { showLauncherPage(); }
        });
        launcherLink.setVisible(false);
    }

    private void checkLauncher() {
        new Thread(() -> {
            try {
                SelfUpdate.Release r = SelfUpdate.latest();
                SwingUtilities.invokeLater(() -> launcherChecked(r));
            } catch (IOException | RuntimeException ignored) {
                // no network or GitHub busy: no launcher update shown, nothing else changes
            }
        }, "launcher-update").start();
        sourcesPanel.loadOnline();
    }

    private void launcherChecked(SelfUpdate.Release r) {
        launcherLatest = r;
        fillLauncherPage();
        if (!SelfUpdate.newer(r)) return;
        launcherLink.setText(t("New version ") + r.version());
        launcherLink.getAccessibleContext().setAccessibleName(t("New Patchbay Launcher version: ") + r.version());
        launcherLink.setVisible(true);
        launcherLink.getParent().revalidate();
        if (!r.version().equals(I18n.setting("launcherNotified"))) {
            I18n.remember("launcherNotified", r.version());
            notifyUser(t("A new Patchbay Launcher version is available: ") + r.version());
        }
    }

    /** The launcher's own page, opened from its name and version in the top bar (and from "New version"). */
    private final JPanel launcherPage = new JPanel(new BorderLayout());
    /** The update under way: the page is not rebuilt while it runs, so its progress stays on screen. */
    private boolean launcherUpdating;

    private void showLauncherPage() {
        select("launcher");
        fillLauncherPage();
    }

    /**
     * This version and whether a newer one is out, with Update and the release page; what's new; the
     * system information for a report, with Copy. Rebuilt when the release arrives and each time it is
     * opened (the system information).
     */
    private void fillLauncherPage() {
        if (launcherUpdating) return;
        SelfUpdate.Release r = launcherLatest;
        boolean newer = SelfUpdate.newer(r);
        JLabel state = newer ? Theme.label(VERSION + " · " + t("a new version is available: ") + r.version(), Theme.mono(12f), Theme.ACCENT_TEXT)
            : Theme.label(VERSION + " · " + (r != null ? t("you have the newest version")
                : t("couldn't check for a new version")), Theme.mono(12f), Theme.MUTED);

        JButton page = Theme.button(t("Release page"), "secondary");
        page.addActionListener(e -> browse(r != null && r.page() != null ? r.page() : PROJECT + "/releases"));
        JComponent actions = Theme.row(8, page);
        JLabel status = Theme.label(" ", Theme.text(12f), Theme.MUTED);
        if (newer) {
            JButton update = Theme.button(t("Update"), "primary");
            update.addActionListener(e -> updateLauncher(r, status, update));
            actions = Theme.row(8, page, update);
            status.setText(t("The launcher closes for a moment and starts again. Patchbay, mods and settings stay as they are."));
        }

        JPanel notes = new JPanel(new BorderLayout());
        notes.setOpaque(false);
        notes.add(whatsNew(r != null && (newer || r.version().equals(VERSION)) ? r.notes() : null), BorderLayout.CENTER);
        JPanel left = section(Theme.label(t("What's new in ") + (newer ? r.version() : VERSION), Theme.bold(13f), Theme.TEXT), null, notes);

        JTextArea info = new JTextArea("…");
        info.setFont(Theme.mono(11f));
        info.setEditable(false);
        info.setOpaque(false);
        info.setForeground(Theme.TEXT);
        info.setLineWrap(true);
        info.setWrapStyleWord(true);
        JButton copy = Theme.button(t("Copy"), "secondary");
        copy.setEnabled(false);
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(info.getText()), null);
            copy.setText(t("Copied"));
        });
        new Thread(() -> {
            String text = SystemInfo.text();
            SwingUtilities.invokeLater(() -> { info.setText(text); copy.setEnabled(true); });
        }, "system-info").start();
        JPanel infoBody = new JPanel(new BorderLayout(0, 8));
        infoBody.setOpaque(false);
        infoBody.add(info, BorderLayout.CENTER);
        infoBody.add(Theme.wrapped(t("Paste this into a problem report. Versions and names only, nothing personal."), 380, Theme.MUTED, 12f), BorderLayout.SOUTH);

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));
        right.add(section(Theme.label(t("System information"), Theme.bold(13f), Theme.TEXT), copy, infoBody));
        JPanel rightTop = new JPanel(new BorderLayout());
        rightTop.setOpaque(false);
        rightTop.add(right, BorderLayout.NORTH);

        JPanel body = new JPanel(new GridLayout(1, 2, 12, 0));
        body.setOpaque(false);
        body.add(left);
        body.add(rightTop);
        launcherPage.removeAll();
        launcherPage.add(Theme.page("Patchbay Launcher", state, actions, body, status, null), BorderLayout.CENTER);
        launcherPage.revalidate();
        launcherPage.repaint();
    }

    /** Says once, after a restart, that the last self-update could not put the new copy in place, and where to get it by hand. */
    private void reportFailedUpdate() {
        String why = SelfUpdate.takeFailure();
        if (why == null) return;
        Object[] choice = { t("Release page"), "OK" };
        int pick = JOptionPane.showOptionDialog(frame, Theme.message(
            t("The new launcher version couldn't be put in place, so this one is still running (")
            + VERSION + t("). Get the new version from the release page and replace the launcher's folder with it; settings, Patchbay and mods stay.")
            + "\n\n" + t("Details: ") + why),
            "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choice, choice[0]);
        if (pick == 0) Platform.open(PROJECT + "/releases/latest");
    }

    /** This version's part of the CHANGELOG built into the launcher, or null: what's new before the release is out or without internet. */
    private static String bundledNotes() {
        try (InputStream in = PatchbayLauncher.class.getResourceAsStream("/CHANGELOG.md")) {
            if (in == null) return null;
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            int from = text.indexOf("\n## " + VERSION + "\n");
            if (from < 0) return null;
            from = text.indexOf('\n', from + 1) + 1;
            int to = text.indexOf("\n## ", from);
            return text.substring(from, to < 0 ? text.length() : to);
        } catch (IOException e) {
            return null;
        }
    }

    /** The release's "What's new" section, the built-in CHANGELOG's when there is no release, or a line pointing to the release page. */
    private static JComponent whatsNew(String releaseNotes) {
        String notes = SelfUpdate.whatsNewHtml(releaseNotes != null ? releaseNotes : bundledNotes());
        JEditorPane text = new JEditorPane("text/html", "<html><body style='font-family:" + Theme.text(13f).getFamily() + "; font-size:13pt; color:"
            + Theme.hex(Theme.TEXT) + ";'>" + (notes != null ? notes : "<p>" + t("The changes are described on the release page.") + "</p>")
            + "</body></html>");
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        text.setFont(Theme.text(13f));
        text.setEditable(false);
        text.setOpaque(false);
        text.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(text, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    /** Downloads the new launcher, then quits; a script swaps it in and starts it again. A copy that can't update itself opens the release page. */
    private void updateLauncher(SelfUpdate.Release r, JLabel status, JButton update) {
        Path root = SelfUpdate.installRoot();
        if (root == null) {
            status.setText(t("This copy can't update itself: get the new version from the release page."));
            browse(r.page() != null ? r.page() : PROJECT + "/releases");
            return;
        }
        launcherUpdating = true;
        update.setEnabled(false);
        new Thread(() -> {
            try {
                SelfUpdate.prepare(r, root, line -> SwingUtilities.invokeLater(() -> status.setText(line)));
                SwingUtilities.invokeLater(() -> {
                    status.setText(t("Starting the new version…"));
                    javax.swing.Timer quit = new javax.swing.Timer(600, e -> System.exit(0));
                    quit.setRepeats(false);
                    quit.start();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    launcherUpdating = false;
                    update.setEnabled(true);
                    status.setText(" ");
                    JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "launcher-self-update").start();
    }

    private void start() {
        if (patchbayRunning()) {
            JOptionPane.showMessageDialog(frame, t("Patchbay is already running."),
                "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        setBusy(true, t("Checking the Bitwig version…"));
        new Thread(() -> {
            String bitwig = Platform.bitwigVersion(), cur = currentVersion();
            Path root = cur == null ? null : folderOf(cur);
            List<String> covered = Compat.versions(root, Platform.suffix());
            boolean unsupported = bitwig != null && !covered.isEmpty() && Compat.target(root, bitwig, Platform.suffix()) == null;
            SwingUtilities.invokeLater(() -> {
                setBusy(false, "");
                if (!unsupported || startAnyway(bitwig, cur, covered)) launch();
            });
        }, "bitwig-check").start();
    }

    /**
     * Patchbay has no map for the installed Bitwig, so it would stop with "exit code 1": says so in words,
     * with the Bitwig versions this Patchbay covers. True when the user starts it all the same.
     */
    private boolean startAnyway(String bitwig, String patchbay, List<String> covered) {
        String list = covered.size() <= 6 ? String.join(", ", covered) : String.join(", ", covered.subList(0, 5)) + " … " + covered.get(covered.size() - 1);
        String message = "<html><body style='width:420px'><p><b>Patchbay " + patchbay + t(" doesn't support your Bitwig ") + bitwig + ".</b></p><br>"
            + "<p>" + t("Supported Bitwig versions (") + Compat.platformName(Platform.suffix()) + "): " + list + "</p><br><p>"
            + t("Patchbay won't start with this Bitwig (it stops with \"exit code 1\"). Get the map pack for your Bitwig from Patchbay's \"maps\" release and add it on the Maps page in Patchbay (Import Map), or install a supported Bitwig version.")
            + "</p></body></html>";
        String cancel = t("Cancel"), anyway = t("Start anyway");
        int pick = JOptionPane.showOptionDialog(frame, message, "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
            null, new String[] { anyway, cancel }, cancel);
        return pick == 0;
    }

    private void launch() {
        try {
            startPatchbay();
            setBusy(true, t("Starting Patchbay…"));
            javax.swing.Timer quit = new javax.swing.Timer(2500, e -> System.exit(0));
            quit.setRepeats(false);
            quit.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--selftest")) { SelfTest.run(args); return; }
        if (Platform.MAC) {
            System.setProperty("apple.awt.application.name", "Patchbay Launcher");
            System.setProperty("apple.awt.application.appearance", Theme.chosenLook().dark() ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua");
        }
        try {
            Theme.loadFonts();
            Theme.use(Theme.chosenLook());
        } catch (Throwable t) {
            startFailed(t);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                Theme.install();
                new PatchbayLauncher().show();
            } catch (Throwable t) {
                startFailed(t);
            }
        });
    }

    /** What went wrong at start, for the window and for a report: the versions first, then Java's own account. */
    static String failureText(Throwable t) {
        java.io.StringWriter trace = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(trace));
        String info;
        try {
            info = SystemInfo.text();
        } catch (Throwable unknown) {
            info = "Patchbay Launcher " + VERSION + "\nSystem: " + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")\nJava: " + System.getProperty("java.version");
        }
        return info + "\nJava home: " + System.getProperty("java.home") + "\n\n" + trace;
    }

    /**
     * The launcher couldn't open its window: says so instead of closing without a word, keeps the details in
     * logs/start-error.log, and offers to copy them or to show the folder. Plain Swing, since the look may be the thing that failed.
     */
    private static void startFailed(Throwable t) {
        String text = failureText(t);
        System.err.println(text);
        Path log = data().resolve("logs").resolve("start-error.log");
        try {
            Files.createDirectories(log.getParent());
            Files.writeString(log, text);
        } catch (Exception ignored) {
            // the window below still shows the details
        }
        if (GraphicsEnvironment.isHeadless()) { System.exit(1); return; }
        String copy = t("Copy the details"), folder = t("Show the log folder"), close = t("Close");
        String first = t.toString();
        String message = t("Patchbay Launcher couldn't start.") + "\n\n"
            + (first.length() > 300 ? first.substring(0, 300) + "…" : first) + "\n\n"
            + t("The details are in the file: ") + log;
        while (true) {
            int pick = JOptionPane.showOptionDialog(null, message, "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE,
                null, new String[] { copy, folder, close }, close);
            if (pick == 0) Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
            else if (pick == 1) Platform.open(log.getParent().toString());
            else break;
        }
        System.exit(1);
    }

    /** Offline checks (the 4th argument is a folder of fixtures: two release lists and two mod ZIPs): java -Dlauncher.data=<empty temp folder> -jar launcher.jar --selftest <BML zip> <its version>. */
    static final class SelfTest {
        /** Classic is there on every system, and leaving it leaves none of its drawing behind. */
        static void classicTest() {
            Theme.Look before = Theme.look();
            check(Theme.Look.of("classic") == Theme.Look.CLASSIC, "Classic is offered on this system");
            Theme.use(Theme.Look.CLASSIC);
            Theme.install();
            check(new JProgressBar().getUI() instanceof ClassicLook.Progress, "Classic draws its progress bar in blocks");
            Theme.use(Theme.Look.MODERN_DARK);
            Theme.install();
            check(!(new JProgressBar().getUI() instanceof ClassicLook.Progress), "a Modern look after Classic has no Classic progress bar");
            Theme.use(before);
            Theme.install();
        }

        /** ⌘V and friends paste in text fields on macOS (Swing's own look only knows Ctrl). */
        static void editKeysTest() {
            UIDefaults d = new UIDefaults();
            InputMap im = new InputMap();
            d.put("TextField.focusInputMap", im);
            Theme.macEditKeys(d);
            int cmd = java.awt.event.InputEvent.META_DOWN_MASK;
            check(javax.swing.text.DefaultEditorKit.pasteAction.equals(im.get(KeyStroke.getKeyStroke('V', cmd))), "Cmd+V pastes");
            check(javax.swing.text.DefaultEditorKit.copyAction.equals(im.get(KeyStroke.getKeyStroke('C', cmd))), "Cmd+C copies");
            check(javax.swing.text.DefaultEditorKit.selectAllAction.equals(im.get(KeyStroke.getKeyStroke('A', cmd))), "Cmd+A selects all");
            check("polarity/bitwig-mods".equals(Sources.normalizeRepo("https://github.com/polarity/bitwig-mods")), "a pasted github.com link becomes owner/name");
            check("polarity/bitwig-mods".equals(Sources.normalizeRepo("github.com/polarity/bitwig-mods/")), "a link without https:// too");
            check(Themes.failedNote(List.of()).isEmpty() && Themes.failedNote(List.of("a/b: x")).contains("a/b: x"), "a theme source that can't be read is named");
        }

        static void check(boolean ok, String what) {
            System.out.println((ok ? "ok    " : "FAIL  ") + what);
            if (!ok) System.exit(1);
        }
        static void run(String[] args) throws Exception {
            check(compareVersions("0.36.0-dev.14", "0.36.0-dev.9") > 0, "dev.14 > dev.9");
            check(compareVersions("0.36.0-dev.9+bitwig-6.1.7", "0.36.0-dev.13") < 0, "dev.9+meta < dev.13");
            check(compareVersions("1.0.0", "1.0.0-dev.3") > 0, "1.0.0 > 1.0.0-dev.3");
            check(compareVersions("0.37.0-dev.1", "0.36.0-dev.16") > 0, "0.37.0-dev.1 > 0.36.0-dev.16");
            check(compareVersions("0.36.0-dev.14", "0.36.0-dev.14") == 0, "equal versions");
            String json = "[{\"tag_name\": \"0.36.0-dev.9+bitwig-6.1.7\", \"assets\": [{\"browser_download_url\": "
                + "\"https://github.com/o/r/releases/download/0.36.0-dev.9%2Bbitwig-6.1.7/BML-0.36.0-dev.9-linux.zip\"},"
                + "{\"browser_download_url\": \"https://github.com/o/r/releases/download/0.36.0-dev.9%2Bbitwig-6.1.7/BML-0.36.0-dev.9-macos.zip\"}]},"
                + "{\"tag_name\":\"0.36.0-dev.16\",\"assets\":[{\"browser_download_url\":\"https://github.com/o/r/releases/download/0.36.0-dev.16/BML-0.36.0-dev.16-macos.zip\"},"
                + "{\"browser_download_url\":\"https://github.com/o/r/releases/download/0.36.0-dev.16/BML-0.36.0-dev.16-windows.zip\"}]},"
                + "{\"tag_name\":\"no-mac\",\"assets\":[]}]";
            List<Release> list = parseReleases(json, Sources.glob("BML-*-macos.zip"));
            check(list.size() == 2, "two macOS releases parsed");
            check(list.get(0).version().equals("0.36.0-dev.16") && list.get(0).url().endsWith("BML-0.36.0-dev.16-macos.zip"), "newest first, right URL");
            check(list.get(1).version().equals("0.36.0-dev.9"), "version comes from the file name");
            Object parsed = Mods.Json.parse("{\"a\":[1,2,{\"b\":\"x\\n\\u0041\\\"\"}],\"t\":true,\"n\":null,\"e\":{},\"l\":[]}");
            check("x\nA\"".equals(Mods.Json.text(Mods.Json.object(Mods.Json.array(Mods.Json.object(parsed).get("a")).get(2)), "b")), "JSON parser reads nesting and escapes");
            check(Mods.ASSET.matcher("pre-5-style-side-browser-0.2.0-dev.1.zip").matches(), "asset pattern: id with a digit");
            String one = "[{\"body\":\"- fixed\",\"assets\":[{\"name\":\"scale-fold-0.1.0.zip\",\"browser_download_url\":\"https://x/scale-fold-0.1.0.zip\"}]}]";
            String two = one.replace("}]}]", "},{\"name\":\"step-sequencer-0.1.0.zip\",\"browser_download_url\":\"https://x/step-sequencer-0.1.0.zip\"}]}]");
            check("- fixed".equals(Mods.parseCatalog(one, "t").get("scale-fold").notes()) && Mods.parseCatalog(two, "t").get("scale-fold").notes() == null,
                "a release's notes go to its mod only when it holds that mod alone");
            check(!Mods.ASSET.matcher("all-mods-2026-11-15.zip").matches() && !Mods.ASSET.matcher("SHA256SUMS.txt").matches(), "asset pattern: bundles and sums skipped");
            check(Platform.dockEntry(Path.of("/Applications/Patchbay Launcher.app")).contains("<string>/Applications/Patchbay Launcher.app</string>"), "Dock entry holds the app's path");
            check(Platform.inApplications(Path.of("/Applications/Patchbay Launcher.app")) && !Platform.inApplications(Path.of("/Volumes/External/x/Patchbay Launcher.app")), "Dock offered only from Applications");
            check("6.1.4".equals(Platform.cleanVersion("6.1.4.0")) && "6.1.7".equals(Platform.cleanVersion(" 6.1.7 (Build 123)")) && Platform.cleanVersion("n/a") == null, "Bitwig version read from Windows and macOS forms");
            check(Platform.releasePattern().equals("BML-*-" + (Platform.WINDOWS ? "windows" : Platform.LINUX ? "linux" : "macos") + ".zip"), "release file for this system: " + Platform.releasePattern());
            if (Platform.LINUX) {
                check(Platform.patchbaySettings().toString().endsWith("bml") && !Platform.patchbaySettings().toString().contains("Library"),
                    "Linux: Patchbay settings in the XDG config folder: " + Platform.patchbaySettings());
                String entry = Platform.desktopEntry(Path.of("/home/a b/x$y/patchbay-launcher"), Path.of("/i/p.png"));
                check(entry.contains("Exec=\"/home/a b/x\\\\$y/patchbay-launcher\"") && entry.contains("StartupWMClass=PatchbayLauncher"),
                    "Linux: menu entry quotes the script's path");
            }
            Sources.authorSeen("t/a", "mod:x", "MariusR");
            Sources.authorSeen("t/a", "mod:y", "MariusR");
            Sources.authorSeen("t/a", "device:z", "Someone");
            Sources.authorSeen("t/a", "mod:x", "MariusR"); // the same mod read again counts once
            check("MariusR".equals(Sources.authorOf("t/a")) && Sources.authorOf("t/none") == null,
                "a source's author: the one most of its mods and devices name; none until one is read");
            I18n.remember("look", "");
            I18n.remember("appearance", "light");
            boolean oldLight = Theme.chosenLook() == Theme.Look.MODERN_LIGHT;
            I18n.remember("look", "no-such-look");
            boolean unknownLook = Theme.chosenLook() == Theme.Look.MODERN_LIGHT;
            Theme.choose(Theme.Look.MODERN_DARK);
            check(oldLight && unknownLook && Theme.chosenLook() == Theme.Look.MODERN_DARK && "dark".equals(I18n.setting("appearance")),
                "look: light from settings before 0.9.11, an unknown look falls back, the choice is kept for older launchers too");
            check(I18n.CODES.equals(java.util.List.of("en", "de", "fr")) && I18n.needs("A", "b", "1.0", null).contains("b"), "three languages, requirement note built");
            Path trees = Files.createTempDirectory("trees");
            Files.writeString(trees.resolve("a_folders.tree.json"), "{\"tree\":[{\"path\":\"one/mod.json\"},{\"path\":\"src/two/mod.json\"}]}");
            Files.writeString(trees.resolve("a_elsewhere.tree.json"), "{\"tree\":[{\"path\":\"src/two/mod.json\"},{\"path\":\"README.md\"}]}");
            check(Set.of("one").equals(Mods.modFolders("a/folders", trees.toString())) && Mods.modFolders("a/elsewhere", trees.toString()) == null,
                "a repository with no <id>/mod.json folders doesn't make its mods removed");
            Path inst = Files.createTempDirectory("inst"), fresh = Files.createTempDirectory("fresh");
            Files.writeString(inst.resolve("BUILD-INFO.json"), "{\"mods\":[{\"id\":\"kept\"},{\"id\":\"gone\"}]}");
            Files.createDirectories(inst.resolve("mods/kept"));
            Files.writeString(inst.resolve("mods/kept/mod.json"), "mine");
            for (String id : new String[] { "kept", "gone" }) {
                Files.createDirectories(fresh.resolve("mods").resolve(id));
                Files.writeString(fresh.resolve("mods").resolve(id).resolve("mod.json"), "fresh");
            }
            check(Mods.bundled(inst).equals(Set.of("kept", "gone")) && missingBundled(inst).equals(List.of("gone")),
                "the mods a Patchbay install came with are read from BUILD-INFO.json, missing ones found");
            check(copyMissingBundled(fresh, inst).equals(List.of("gone")) && "mine".equals(Files.readString(inst.resolve("mods/kept/mod.json")))
                && missingBundled(inst).isEmpty(), "restoring Patchbay's mods adds only the missing ones, nothing overwritten");
            if (args.length < 3) { System.out.println("SELFTEST_OK (logic only)"); return; }

            Path zip = Path.of(args[1]);
            String version = args[2];
            check(System.getProperty("launcher.data") != null, "launcher.data is set for the test");
            check(currentVersion() == null, "nothing installed at first");
            installZip(zip, version, s -> { });
            check(version.equals(currentVersion()), "installed version is current");
            Path ui = folderOf(version).resolve(Platform.startScript());
            // compatibility with the user's Bitwig, from the map packs this Patchbay ships
            Path installed = folderOf(version);
            String sys = Platform.suffix();
            Compat.Target t614 = Compat.target(installed, "6.1.4", sys);
            check(t614 != null && t614.build().version().equals("6.1.4"), "map pack for Bitwig 6.1.4 on " + sys + ": " + (t614 == null ? null : t614.packId()));
            check(Compat.versions(installed, sys).contains("6.1.4"), "Bitwig versions with a map: " + Compat.versions(installed, sys));
            String other = sys.equals("windows") ? "macos" : "windows";
            check(Compat.check(t614, "6.1.4", sys, "6.1.3", other, other.equals("macos") ? "universal" : "x64").state() == Compat.State.TRANSLATED,
                "mod built on " + other + " 6.1.3: translated");
            check(Compat.check(t614, "6.1.4", sys, "6.1.4", sys, t614 == null ? null : t614.build().arch()).state() == Compat.State.NATIVE, "mod built on this Bitwig: native");
            check(Compat.check(t614, "6.1.4", sys, "5.3.13", "windows", "x64").state() == Compat.State.UNAVAILABLE, "mod built on a Bitwig the map doesn't know: not available");
            check(Compat.target(installed, "6.1.5", sys) == null
                && Compat.check(null, "6.1.5", sys, "6.1.3", "windows", "x64").state() == Compat.State.UNAVAILABLE, "no map for Bitwig 6.1.5: nothing loads");
            check(Compat.check(t614, null, sys, "6.1.3", "windows", "x64").state() == Compat.State.UNKNOWN, "Bitwig unknown: no verdict");
            check("6.1".equals(Compat.norm("6.1.0")) && "6.1.4".equals(Compat.norm("6.1.4")), "6.1.0 counts as 6.1");
            check(Files.isRegularFile(ui) && (Platform.WINDOWS || Files.isExecutable(ui)), Platform.startScript() + " in place" + (Platform.WINDOWS ? "" : " and runnable"));
            check(Files.isRegularFile(folderOf(version).resolve("loader/app/bml-control.jar")), "control jar present");

            // a fake older install with a user mod and a theme
            String old = "0.0.1-dev.1";
            Path oldDir = folderOf(old);
            Files.createDirectories(oldDir.resolve("mods/my-mod"));
            Files.writeString(oldDir.resolve("mods/my-mod/mod.json"), "{}");
            Files.createDirectories(oldDir.resolve("mods/browser-framework"));
            Files.writeString(oldDir.resolve("mods/browser-framework/OLD"), "old");
            Files.createDirectories(oldDir.resolve("components"));
            Files.writeString(oldDir.resolve("components/theme.bte"), "t");
            Files.writeString(oldDir.resolve(Platform.startScript()), "#!/bin/sh\n");
            // map packs imported in the older install: one for a Bitwig the new one lacks, one it already has, one broken
            Files.createDirectories(oldDir.resolve("maps/imported-6.1.10"));
            Files.writeString(oldDir.resolve("maps/imported-6.1.10/map.json"), "{\"id\":\"imported-6.1.10\",\"target_jar_sha256\":\"0123abcd\"}");
            Files.createDirectories(oldDir.resolve("maps/broken"));
            Files.writeString(oldDir.resolve("maps/broken/map.json"), "{");
            Map<Path, String> shipped = mapTargets(folderOf(version).resolve("maps"));
            check(!shipped.isEmpty(), "the new install ships map packs");
            Files.createDirectories(oldDir.resolve("maps/same-bitwig-other-id"));
            Files.writeString(oldDir.resolve("maps/same-bitwig-other-id/map.json"),
                "{\"target_jar_sha256\":\"" + shipped.values().iterator().next() + "\"}");
            setCurrent(old);
            check(old.equals(currentVersion()), "switched to the older install");
            installZip(zip, version, s -> { });
            check(version.equals(currentVersion()), "update makes the new version current");
            check(Files.isRegularFile(folderOf(version).resolve("mods/my-mod/mod.json")), "user mod carried over");
            check(Files.isRegularFile(folderOf(version).resolve("components/theme.bte")), "theme carried over");
            check(!Files.exists(folderOf(version).resolve("mods/browser-framework/OLD")), "shipped framework not replaced by the old copy");
            check(Files.isRegularFile(folderOf(version).resolve("maps/imported-6.1.10/map.json")), "imported map pack carried over");
            check(!Files.exists(folderOf(version).resolve("maps/broken")), "broken map pack not carried over");
            check(!Files.exists(folderOf(version).resolve("maps/same-bitwig-other-id")), "no second pack for a Bitwig the new install has a pack for");
            check(Files.isDirectory(oldDir), "old install kept");
            check(installedVersions().get(0).equals(version), "newest listed first");
            rebuiltTest(zip, version);
            if (args.length >= 4) modsTest(Path.of(args[3]), folderOf(version).resolve("mods"));
            if (args.length >= 4) devicesTest(Path.of(args[3]));
            switchOffTest(folderOf(version).resolve("mods"));
            if (args.length >= 4 && Files.isRegularFile(Path.of(args[3], "csabacsaba_bw6themes.tree.json"))) themesTest(Path.of(args[3]));
            sourcesTest();
            selfUpdateTest();
            editKeysTest();
            classicTest();
            System.out.println("SELFTEST_OK");
        }

        /** A release rebuilt under the same version: told apart by its file, put in place with the user's mods, themes and maps. */
        static void rebuiltTest(Path zip, String version) throws Exception {
            String json = "[{\"tag_name\":\"v\",\"assets\":[{\"name\":\"BML-1.0.0-macos.zip\",\"browser_download_url\":\"https://x/BML-1.0.0-macos.zip\","
                + "\"digest\":\"sha256:ABC\",\"updated_at\":\"2026-11-23T21:15:49Z\"}]}]";
            Release parsed = parseReleases(json, Pattern.compile("BML-(.+)-macos\\.zip")).get(0);
            check("ABC".equals(parsed.digest()) && parsed.updated().toString().equals("2026-11-23T21:15:49Z"), "release file's digest and upload time read");
            Path dir = folderOf(version);
            String sha = Mods.sha256(zip);
            check(Files.readString(dir.resolve(ZIP_MARK)).strip().equals(sha), "the install keeps the SHA-256 of its ZIP");
            Release same = new Release("t", version, "https://x", null, sha, java.time.Instant.now());
            Release other = new Release("t", version, "https://x", null, "0000", java.time.Instant.now());
            check(!rebuilt(same) && rebuilt(other), "a changed file under the same version is a rebuilt release");
            // an install from an older launcher (no mark): its folder's age against the file's upload time
            Files.move(dir.resolve(ZIP_MARK), dir.resolve(ZIP_MARK + ".off"));
            check(rebuilt(new Release("t", version, "https://x", null, null, java.time.Instant.now().plus(java.time.Duration.ofDays(1))))
                && !rebuilt(new Release("t", version, "https://x", null, null, java.time.Instant.parse("2020-01-01T00:00:00Z"))), "without the mark: uploaded after the install is rebuilt");
            Files.move(dir.resolve(ZIP_MARK + ".off"), dir.resolve(ZIP_MARK));
            // the user's things in the install, and a shipped framework that the rebuilt release has newer
            Files.createDirectories(dir.resolve("mods/users-own"));
            Files.writeString(dir.resolve("mods/users-own/mod.json"), "{}");
            Files.createDirectories(dir.resolve("maps/imported-pack"));
            Files.writeString(dir.resolve("maps/imported-pack/map.json"), "{\"target_jar_sha256\":\"feed\"}");
            Files.writeString(dir.resolve("mods/browser-framework/OLD-BUILD"), "old");
            reinstallZip(zip, version, s -> { });
            check(Files.isRegularFile(dir.resolve("mods/users-own/mod.json")), "rebuilt release keeps the user's own mod");
            check(Files.isRegularFile(dir.resolve("maps/imported-pack/map.json")), "rebuilt release keeps an imported map pack");
            check(!Files.exists(dir.resolve("mods/browser-framework/OLD-BUILD")), "rebuilt release brings its own frameworks");
            check(Files.isRegularFile(installs().resolve(".replaced").resolve(dir.getFileName().toString()).resolve(Platform.startScript())), "the replaced folder is kept");
            check(version.equals(currentVersion()) && installedVersions().contains(version) && installedVersions().size() == installedVersions().stream().distinct().count(), "still the same current version, listed once");
            // rebuilt while another version is in use: the replaced folder's own copy of a mod wins over that version's
            String older = installedVersions().stream().filter(v -> !v.equals(version)).findFirst().orElseThrow();
            Files.writeString(dir.resolve("mods/my-mod/IN-USE"), "the copy in the rebuilt version");
            check(Files.isRegularFile(folderOf(older).resolve("mods/my-mod/mod.json")), "the other version has its own copy of the mod");
            setCurrent(older);
            reinstallZip(zip, version, s -> { });
            check(Files.isRegularFile(dir.resolve("mods/my-mod/IN-USE")), "rebuilt release takes its own folder's mods before another version's");
            check(version.equals(currentVersion()), "the rebuilt version is the one in use afterwards");
            // a failure on the way puts the old folder back
            Files.writeString(dir.resolve("mods/my-mod/KEEP"), "x");
            Path noZip = data().resolve("downloads").resolve("missing.zip");
            boolean failed = false;
            try { reinstallZip(noZip, version, s -> { }); } catch (IOException | RuntimeException e) { failed = true; }
            check(failed && Files.isRegularFile(dir.resolve("mods/my-mod/KEEP")) && Files.isRegularFile(dir.resolve(Platform.startScript())), "a failed rebuild install leaves the old folder in place");
        }

        static void devicesTest(Path fixtures) throws Exception {
            Map<String, String[]> about = Devices.parseReadme(Files.readString(fixtures.resolve("devices-readme.md")));
            check(about.size() == 12 && about.get("OTT")[0].equals("Audio FX") && about.get("FILAR")[1].startsWith("An additive"), "README table: 12 devices with type and text");
            String repo = "polarity/bitwig-devices";
            List<Devices.Item> all = Devices.parseTree(Files.readString(fixtures.resolve("devices-tree.json")), about, repo, "");
            Set<String> builds = new TreeSet<>();
            for (Devices.Item i : all) builds.add(i.build());
            check(builds.equals(Set.of("Bitwig-6.1.3-6.1.4", "Bitwig-6.1.7")), "two builds found, files outside them left out: " + builds);
            check(Devices.visible(all, "Bitwig-6.1.7").size() == 13 && Devices.visible(all, "Bitwig-6.1.3-6.1.4").size() == 12, "13 files for 6.1.7, 12 for 6.1.3-6.1.4");
            check(Devices.parseTree(Files.readString(fixtures.resolve("devices-tree.json")), about, repo, "Bitwig-6.1.7").size() == 13, "folder filter keeps one build");
            check(Devices.pickBuild(builds, "6.1.4").equals("Bitwig-6.1.3-6.1.4"), "Bitwig 6.1.4 gets the 6.1.3-6.1.4 build");
            check(Devices.pickBuild(builds, "6.1.5").equals("Bitwig-6.1.3-6.1.4"), "Bitwig 6.1.5 gets the 6.1.3-6.1.4 build");
            check(Devices.pickBuild(builds, "6.1.7").equals("Bitwig-6.1.7"), "Bitwig 6.1.7 gets the 6.1.7 build");
            check(Devices.pickBuild(builds, "6.2").equals("Bitwig-6.1.7"), "Bitwig 6.2 gets the 6.1.7 build");
            check(Devices.pickBuild(builds, null).equals("Bitwig-6.1.7"), "unknown Bitwig gets the newest build");
            check(Devices.rawUrl(repo, "Bitwig-6.1.7/Multiband FX-4.bwdevice").endsWith("/bitwig-devices/HEAD/Bitwig-6.1.7/Multiband%20FX-4.bwdevice"), "raw URL encodes spaces");
            String flat = "{\"tree\":[{\"path\":\"Cool Comp.bwdevice\",\"type\":\"blob\",\"sha\":\"aa\",\"size\":10},{\"path\":\"mods/x/Wobble.bwmodulator\",\"type\":\"blob\",\"sha\":\"bb\",\"size\":10},{\"path\":\"README.md\",\"type\":\"blob\",\"sha\":\"cc\"}]}";
            List<Devices.Item> other = Devices.parseTree(flat, Map.of(), "someone/devs", "");
            check(other.size() == 2 && other.stream().allMatch(i -> i.build().isEmpty()), "a repository without builds: every device file, for every version");
            check(Devices.visible(other, "Bitwig-6.1.7").size() == 2 && Devices.folderOf(other.get(0)).endsWith(Path.of("someone_devs", "files")), "build-less files show for any build, in their own folder");

            Devices.Item normalizer = Devices.visible(all, "Bitwig-6.1.7").stream().filter(i -> i.name().equals("Normalizer")).findFirst().orElseThrow();
            check(normalizer.previewPath().equals("previews/normalizer.png") && normalizer.type().equals("Audio FX"), "item carries type and preview path");
            Path sample = fixtures.resolve("Normalizer-617.bwdevice");
            check(Devices.gitBlobSha(sample).equals(normalizer.sha()), "git blob hash of the real file matches the list");
            check(Devices.folderOf(normalizer).endsWith(Path.of("polarity_bitwig-devices", "Bitwig-6.1.7")), "files kept per repository and build");

            check(Devices.rank(normalizer) == 2, "not downloaded yet");
            Devices.download(normalizer, (i, target) -> Files.copy(sample, target));
            check(Devices.rank(normalizer) == 1, "downloaded and up to date");
            Files.writeString(Devices.folderOf(normalizer).resolve("Normalizer.bwdevice"), "older content");
            check(Devices.rank(normalizer) == 0, "changed file shows as update");
            boolean refused = false;
            try { Devices.download(normalizer, (i, target) -> Files.writeString(target, "tampered")); } catch (IOException e) { refused = true; }
            check(refused && Files.readString(Devices.folderOf(normalizer).resolve("Normalizer.bwdevice")).equals("older content"), "wrong hash refused, existing file kept");

            check(System.getProperty("launcher.bmlsettings") != null, "launcher.bmlsettings is set for the test");
            Path list = Devices.folderListFile();
            Files.createDirectories(list.getParent());
            Path oldBuild = Devices.root().resolve("polarity_bitwig-devices").resolve("Bitwig-6.1.3-6.1.4");
            Files.writeString(list, "{\n  \"schema_version\": 1,\n  \"folders\": [\"/Users/x/My devices\", \"" + oldBuild + "\"],\n  \"registrations\": [{\"uuid\": \"u\", \"keywords\": [\"a\"]}]\n}\n");
            List<Path> wanted = Devices.foldersFor(Devices.visible(all, "Bitwig-6.1.7"));
            check(wanted.equals(List.of(Devices.folderOf(normalizer))), "Patchbay gets the folder that holds files: " + wanted);
            check(Devices.register(wanted), "folder list changed");
            Map<String, Object> written = Mods.Json.object(Mods.Json.parse(Files.readString(list)));
            List<Object> folders = Mods.Json.array(written.get("folders"));
            check(folders.equals(List.of("/Users/x/My devices", Devices.folderOf(normalizer).toAbsolutePath().normalize().toString())), "user's folder kept, other build replaced by the chosen one");
            check(written.containsKey("registrations") && Files.readString(list).contains("\"schema_version\": 1,"), "other keys kept, whole numbers stay whole");
            check(!Devices.register(wanted), "registering again changes nothing");

            Devices.setOn(normalizer, false);
            check(Devices.rank(normalizer) == 3 && !Files.exists(Devices.folderOf(normalizer).resolve("Normalizer.bwdevice")), "switched off: file renamed, shown as off");
            Devices.setOn(normalizer, true);
            check(Devices.rank(normalizer) == 0, "switched on again: the same file back");
            Devices.download(normalizer, (i, target) -> Files.copy(sample, target));
            Devices.setOn(normalizer, false);
            Devices.download(normalizer, (i, target) -> Files.copy(sample, target));
            check(Devices.rank(normalizer) == 1 && !Files.exists(Devices.offFile(normalizer)), "downloading a switched-off device switches it on");
            Devices.remove(normalizer);
            check(Devices.rank(normalizer) == 2 && !Files.exists(Devices.folderOf(normalizer)), "uninstalled: file and empty folder gone");
        }

        static void themesTest(Path fixtures) throws Exception {
            List<Themes.Item> bw6 = Themes.parseTree(Files.readString(fixtures.resolve("csabacsaba_bw6themes.tree.json")), "csabacsaba/bw6themes", "");
            check(bw6.stream().map(Themes.Item::name).toList().equals(List.of("black", "blackfire", "live12", "s1")), "four theme folders in bw6themes: " + bw6.stream().map(Themes.Item::name).toList());
            Themes.Item live = bw6.get(2);
            check(live.isFolder() && live.files().size() == 1 && live.files().get(0).path().equals("bw6b4/live12/theme.bte")
                && "bw6b4/live12/live_screenshot.png".equals(live.preview()), "a theme folder brings its .bte; the screenshot is only a preview");
            List<Themes.Item> mixed = Themes.parseTree(Files.readString(fixtures.resolve("test_lone-themes.tree.json")), "test/lone-themes", "");
            check(mixed.stream().map(Themes.Item::name).toList().equals(List.of("Midnight", "Neon Glow", "Sand", "Sea")), "lone .bte files and folders: " + mixed.stream().map(Themes.Item::name).toList());
            Themes.Item midnight = mixed.get(0), neon = mixed.get(1);
            check(!midnight.isFolder() && "Midnight.png".equals(midnight.preview()), "lone file with a picture of the same name");
            check(neon.files().stream().map(Themes.File::path).sorted().toList().equals(List.of("Neon Glow/mod.json", "Neon Glow/overlays/knob.svg", "Neon Glow/theme.bte"))
                && "Neon Glow/preview.png".equals(neon.preview()), "folder theme keeps overlays and mod.json, not its preview");
            check(Themes.parseTree(Files.readString(fixtures.resolve("test_lone-themes.tree.json")), "test/lone-themes", "pair").size() == 2, "folder filter");
            check(Themes.derivedId("Neon Glow").equals("neon-glow") && Themes.derivedId("Café  Noir!").equals("cafe-noir")
                && Themes.derivedId("2024 dark").equals("c-2024-dark") && Themes.derivedId("--live12--").equals("live12"), "theme IDs as Patchbay makes them");

            String tree = "{\"tree\":[{\"path\":\"nord.json\",\"type\":\"blob\",\"sha\":\"a\",\"size\":1},{\"path\":\"Frost.bte\",\"type\":\"blob\",\"sha\":\"c\",\"size\":1}]}";
            check(Themes.parseTree(tree, "o/r", "").stream().map(Themes.Item::name).toList().equals(List.of("Frost")), "only .bte files are themes (.json files are not listed)");
            String six = "// x\nGradient: true\nGrey 0: #101010\nAccent (default): #ff6a1a\n" + java.util.stream.IntStream.range(0, 12).mapToObj(n -> "Colour " + n + ": #10203" + (n % 10)).collect(java.util.stream.Collectors.joining("\n"));
            check(Themes.refusal(six) == null && Themes.refusal(six.replace("Grey 0", "Panel body")) != null && Themes.refusal("hello") != null, "a .bte file is added only when it has Bitwig 6's main colours");
            Path comps = Files.createTempDirectory("themes-local");
            Path picked = Files.createTempDirectory("themes-pick").resolve("My Theme.bte");
            Files.writeString(picked, six);
            Themes.addFile(comps, picked);
            Path old = picked.resolveSibling("Old.bte");
            Files.writeString(old, six.replace("Grey 0", "Panel body"));
            boolean oldRefused = false;
            try { Themes.addFile(comps, old); } catch (IOException e) { oldRefused = true; }
            boolean wrongType = false;
            try { Themes.addFile(comps, Files.writeString(picked.resolveSibling("x.json"), six)); } catch (IOException e) { wrongType = true; }
            List<Themes.Item> mine = Themes.localThemes(comps, List.of());
            check(oldRefused && wrongType && mine.size() == 1 && mine.get(0).name().equals("My Theme") && mine.get(0).isLocal()
                && Themes.rank(comps, mine.get(0)) == 1 && Themes.idOf(comps, mine.get(0)).equals("my-theme"), "a theme added from a file is listed as a local one; old and non-.bte files are refused");
            check(Categories.of("Arranger: Add Automation Points").equals("Arranger") && Categories.of("piano roll: Strum").equals("Piano Roll")
                && Categories.of("Browser (side): Hide Parts").equals("Browser") && Categories.of("Helper: X").equals("Framework")
                && Categories.of("Superpowers: Y").equals("Other") && Categories.of("Scale Fold").equals("Other"),
                "categories: the fixed list first, earlier names put in their place, anything else Other");
            check(Categories.ALL.size() == 15 && Categories.class.getResource("/icons/favorites.png") != null
                && Categories.class.getResource("/icons/favorites-filled.png") != null, "fifteen categories; the favourites star in the jar");
            check(Mods.category("Arranger: Add Automation Points").equals("Arranger") && Mods.category("Scale Fold").isEmpty() && Mods.category(null).isEmpty(), "a mod's category is what stands before the colon in its name");
            Mods.Available dated = Mods.parseCatalog("[{\"html_url\":\"https://x\",\"published_at\":\"2026-01-02T00:00:00Z\",\"assets\":[{\"name\":\"a-mod-1.0.0.zip\",\"browser_download_url\":\"https://x/a-mod-1.0.0.zip\",\"created_at\":\"2026-03-04T05:06:07Z\"},"
                + "{\"name\":\"b-mod-1.0.0.zip\",\"browser_download_url\":\"https://x/b-mod-1.0.0.zip\"}]}]", "o/r").get("a-mod");
            check(dated.published().startsWith("2026-03-04") && Mods.parseCatalog("[{\"published_at\":\"2026-01-02T00:00:00Z\",\"assets\":[{\"name\":\"b-mod-1.0.0.zip\",\"browser_download_url\":\"https://x/b-mod-1.0.0.zip\"}]}]", "o/r").get("b-mod").published().startsWith("2026-01-02"),
                "a mod version's date: its file's, else its release's");
            check(Mods.matches("", "Arranger: Add Automation Points", "add-automation-points") && Mods.matches("  ARR  points ", "Arranger: Add Automation Points", "x")
                && Mods.matches("automation-points", "Arranger", "add-automation-points") && !Mods.matches("piano", "Arranger: Add Automation Points", "add-automation-points")
                && Mods.matches("shaboo", "Arranger: Add Automation Points", "add-automation-points", "shaboogen"), "Search finds mods by every typed word, in the name, the id or the author");
            check(failureText(new IllegalStateException("boom")).startsWith("Patchbay Launcher " + VERSION) && failureText(new IllegalStateException("boom")).contains("IllegalStateException: boom"), "a start failure is described with the versions and Java's account");
            Map<String, Color> parsed = Themes.colours("// c\nGrey 0: #101010\nAccent (default): #ff6a1a80\nShort: #abc\nBad: #12\nNot a colour\n");
            check(parsed.size() == 3 && parsed.get("Grey 0").equals(new Color(0x101010)) && parsed.get("Accent (default)").getAlpha() == 0x80 && parsed.get("Short").equals(new Color(0xAABBCC)), "a theme's colours are read by name");
            check(Themes.drawnPreview(six) != null && Themes.drawnPreview(six).getWidth() == 560 && Themes.drawnPreview("hello") == null
                && comps.resolve("My Theme.bte").equals(Themes.bteOnDisk(comps, mine.get(0))), "a theme without a screenshot gets a picture of its own colours");
            Path bset = Files.createTempDirectory("backup-settings"), bsrc = Files.createTempDirectory("backup-src").resolve("sources.json"), bzip = Files.createTempDirectory("backup-zip").resolve("b.zip");
            Files.writeString(bset.resolve("enabled-mods.properties"), "mod.a=true\n");
            Files.writeString(bset.resolve("selected-components.properties"), "component.x=my-theme\n");
            Files.writeString(bset.resolve("bml.properties"), "bitwig=/Applications/Bitwig Studio.app\n");
            Files.writeString(bsrc, "{\"sources\":[]}");
            check(Backup.save(bzip, bset, comps, bsrc) == 4, "a backup holds the two Patchbay settings files, the sources and the theme files");
            Path rset = Files.createTempDirectory("restore-settings"), rcomp = Files.createTempDirectory("restore-comp"), rsrc = Files.createTempDirectory("restore-src").resolve("sources.json");
            check(Backup.restore(bzip, rset, rcomp, rsrc) == 4 && Files.readString(rset.resolve("enabled-mods.properties")).equals("mod.a=true\n")
                && Files.exists(rcomp.resolve("My Theme.bte")) && Files.exists(rsrc) && !Files.exists(rset.resolve("bml.properties")), "restoring puts them back, and nothing else");
            check(Backup.restore(bzip, rset, null, rsrc) == 3 && Backup.target("components/../../x", rset, rcomp, rsrc) == null && Backup.target("patchbay/bml.properties", rset, rcomp, rsrc) == null, "without Patchbay the theme files are left out; unsafe or unknown entries are skipped");
            boolean notBackup = false;
            try { Backup.restore(picked, rset, rcomp, rsrc); } catch (IOException e) { notBackup = true; }
            check(notBackup, "a file that isn't a backup is refused");
            check(Themes.linkedRepos("[a](https://github.com/lenninst/Macchiato_BitwigTheme.git) [b](https://github.com/o/r) https://github.com/Berikai/awesome-bitwig-themes https://github.com/o/r", "Berikai/awesome-bitwig-themes")
                .equals(List.of("lenninst/Macchiato_BitwigTheme", "o/r")), "a list repository's links: each once, without itself");

            if (System.getProperty("launcher.bmlsettings") == null) System.setProperty("launcher.bmlsettings", data().resolve("bml-settings").toString());
            Path components = Themes.components();
            check(components != null && components.startsWith(folderOf(currentVersion())), "themes go into the active Patchbay's components/");
            Themes.Fetcher local = (repo, path, target) -> Files.copy(fixtures.resolve(repo.replace('/', '_')).resolve(path), target, StandardCopyOption.REPLACE_EXISTING);
            check(Themes.rank(components, live) == 2, "not installed yet");
            Themes.install(components, live, local);
            check(Files.isRegularFile(components.resolve("live12/theme.bte")) && !Files.exists(components.resolve("live12/live_screenshot.png")), "installed as components/live12/theme.bte");
            check(Themes.rank(components, live) == 1, "installed and up to date");
            Themes.install(components, midnight, local);
            Themes.install(components, neon, local);
            check(Files.isRegularFile(components.resolve("Midnight.bte")) && Files.isRegularFile(components.resolve("Neon Glow/overlays/knob.svg")), "lone file and folder with overlays installed");
            Files.writeString(components.resolve("live12/theme.bte"), "older");
            check(Themes.rank(components, live) == 0, "changed theme shows as update");
            boolean refused = false;
            try { Themes.install(components, live, (repo, path, target) -> Files.writeString(target, "tampered")); } catch (IOException e) { refused = true; }
            check(refused && Files.readString(components.resolve("live12/theme.bte")).equals("older"), "wrong hash refused, installed theme kept");
            try (Stream<Path> st = Files.list(components)) { check(st.noneMatch(x -> x.getFileName().toString().startsWith(".theme-")), "no staging folder left"); }

            check(Themes.idOf(components, neon).equals("neon-glow-theme") && Themes.idOf(components, live).equals("live12") && Themes.idOf(components, midnight).equals("midnight"), "ID from mod.json, else from the name");
            Path settings = Devices.patchbaySettings();
            Files.createDirectories(settings);
            Files.writeString(settings.resolve("enabled-mods.properties"), "mod.other-mod=true\n");
            Files.writeString(settings.resolve("selected-components.properties"), "component.x.group.y.ids=z\n");
            check(Themes.activeId() == null, "no theme chosen yet");
            Themes.choose("live12");
            check("live12".equals(Themes.activeId()), "theme chosen");
            String enabled = Files.readString(settings.resolve("enabled-mods.properties")), selected = Files.readString(settings.resolve("selected-components.properties"));
            check(enabled.contains("mod.other-mod=true") && enabled.contains("mod.bte-theme-loader=true") && selected.contains("component.x.group.y.ids=z")
                && selected.contains("component.bte-theme-loader.group.themes.ids=live12"), "Patchbay's other settings kept");
            Themes.choose(null);
            check(Themes.activeId() == null && Files.readString(settings.resolve("enabled-mods.properties")).contains("mod.bte-theme-loader=false"), "themes turned off");
            Files.writeString(settings.resolve("bml.properties"), "bitwig.executable=x\nmods.disabled=a-mod,bte-theme-loader,z-mod\n");
            check(Themes.frameworkDisabled(), "Framework: Themes set aside in Patchbay is seen");
            Themes.choose("live12");
            String bml = Files.readString(settings.resolve("bml.properties"));
            check(!Themes.frameworkDisabled() && bml.contains("mods.disabled=a-mod,z-mod") && bml.contains("bitwig.executable=x") && "live12".equals(Themes.activeId()),
                "choosing a theme enables a disabled Framework: Themes, the other disabled mods and settings stay (issue #4)");
            check(Themes.reportLine().startsWith("live12 (Framework: Themes ticked: true"), "the report names the chosen theme");
            Themes.choose(null);
            java.util.function.Function<Map<String, String>, HttpURLConnection> answer = headers -> new HttpURLConnection(null) {
                @Override public String getHeaderField(String name) { return headers.get(name); }
                @Override public void connect() { }
                @Override public void disconnect() { }
                @Override public boolean usingProxy() { return false; }
            };
            Connection.answered(answer.apply(Map.of("X-RateLimit-Remaining", "57", "X-RateLimit-Limit", "60", "X-RateLimit-Reset", "1800000000")), 200);
            check(Connection.state() == Connection.State.ONLINE && Connection.remaining() == 57 && Connection.limit() == 60, "an answer: online, requests left");
            Connection.answered(answer.apply(Map.of("X-RateLimit-Remaining", "0")), 403);
            check(Connection.state() == Connection.State.LIMIT, "403 with nothing left: GitHub's limit");
            Connection.answered(answer.apply(Map.of("X-RateLimit-Remaining", "12")), 403);
            check(Connection.state() == Connection.State.ONLINE, "a 403 with requests left is an answer, not the limit");
            Connection.answered(answer.apply(Map.of("X-RateLimit-Remaining", "0", "X-RateLimit-Reset", "4000000000")), 200);
            check(Connection.state() == Connection.State.LIMIT, "an answer with nothing left (rate_limit): GitHub's limit");
            Connection.answered(answer.apply(Map.of()), 200);
            check(Connection.state() == Connection.State.LIMIT, "a raw file arriving doesn't end the limit before its reset");
            Connection.answered(answer.apply(Map.of("X-RateLimit-Remaining", "60", "X-RateLimit-Reset", "4000000000")), 200);
            check(Connection.state() == Connection.State.ONLINE, "requests counted again: online");
            Connection.unreachable();
            check(Connection.state() == Connection.State.OFFLINE, "no answer: offline");
            Theme.AuthorBox authors = new Theme.AuthorBox("selftestAuthor", () -> { });
            authors.refill(List.of("polarity", "", "Bo3k", "polarity", "cimmmusic"));
            check(authors.getItemCount() == 4 && "Bo3k".equals(authors.getItemAt(1)) && authors.accepts("anyone"), "authors listed once, sorted, all shown at first");
            authors.setSelectedItem("polarity");
            check(authors.accepts("polarity") && !authors.accepts("cimmmusic") && !authors.accepts("") && "polarity".equals(I18n.setting("selftestAuthor")), "one author chosen and remembered");
            authors.refill(List.of("cimmmusic"));
            check(authors.getSelectedIndex() == 0 && authors.accepts("cimmmusic"), "an author no longer listed falls back to all");
            I18n.remember("selftestAuthor", "");
            check("polarity".equals(Theme.owner("polarity/bitwig-devices")) && Theme.owner(null).isEmpty(), "the owner of a repository");
            byte[] head = new byte[64];
            byte[] entry = { 0, 0, 0, 14, 'd', 'e', 'v', 'i', 'c', 'e', '_', 'c', 'r', 'e', 'a', 't', 'o', 'r', 8, 0, 0, 0, 8, 'P', 'o', 'l', 'a', 'r', 'i', 't', 'y' };
            System.arraycopy(entry, 0, head, 10, entry.length);
            check("Polarity".equals(Devices.creator(head)) && Devices.creator(new byte[64]) == null, "a device's maker from its file's first bytes");
            Path linksDir = Files.createTempDirectory("links");
            Files.writeString(linksDir.resolve("me_mods.links.json"), "{\"all\":[{\"label\":\"Discord\",\"url\":\"https://discord.com/x\"}]}");
            Files.writeString(linksDir.resolve("me_mods.one.links.json"), "{\"links\":[{\"label\":\"Video\",\"url\":\"https://youtube.com/y\"},{\"label\":\"Bad\",\"url\":\"http://plain\"}]}");
            String keptFixtures = System.getProperty("launcher.fixtures");
            System.setProperty("launcher.fixtures", linksDir.toString());
            Sources.readLinks("me/mods");
            Sources.modLinks("me/mods", "one");
            if (keptFixtures == null) System.clearProperty("launcher.fixtures"); else System.setProperty("launcher.fixtures", keptFixtures);
            List<Sources.Link> got = Sources.links("me/mods", "mod", "one");
            check(got.size() == 2 && got.get(0).label().equals("Video") && got.get(1).label().equals("Discord")
                && Sources.links("me/mods", "device", "x.bwdevice").size() == 1, "links.json: the mod's folder first, then the repository's; only https");
            check("https://github.com/me/mods/blob/HEAD/one/docs/My%20Guide.md".equals(Sources.fileUrl("me/mods", "one/./docs/My Guide.md".replace("/./", "/")))
                && Sources.fileUrl("me/mods", "../secret") == null && Sources.fileUrl("me/mods", "javascript:x") == null, "a file's page in the repository; nothing outside it");
            Map<String, Object> manifest = Mods.Json.object(Mods.Json.parse("{\"mod\":{\"documentation\":\"readme\"},\"resources\":{\"readme\":{\"kind\":\"file\",\"path\":\"README.md\"}}}"));
            check("README.md".equals(Mods.guideFile(manifest, Mods.Json.object(manifest.get("mod")))), "a mod's guide from documentation and resources");
            I18n.remember("selftestOnOff", "off");
            Theme.OnOff onOff = new Theme.OnOff("selftestOnOff", () -> { });
            check(onOff.accepts(true, false) && !onOff.accepts(true, true) && !onOff.accepts(false, false), "OFF kept: only the switched-off installed ones");
            onOff.set(true, true);
            check(onOff.accepts(true, true) && onOff.accepts(true, false) && !onOff.accepts(false, false) && "both".equals(I18n.setting("selftestOnOff")), "ON and OFF: every installed one");
            onOff.set(true, false);
            check(onOff.accepts(true, true) && !onOff.accepts(true, false), "ON: only the switched-on ones");
            onOff.set(false, false);
            check(onOff.accepts(false, false) && onOff.accepts(true, false), "neither: everything");
            I18n.remember("selftestOnOff", "");
            Themes.remove(Themes.target(components, neon));
            check(!Files.exists(components.resolve("Neon Glow")) && Themes.rank(components, neon) == 2, "theme removed");
        }

        static void selfUpdateTest() throws Exception {
            String json = "{\"tag_name\":\"v9.9.9\",\"html_url\":\"https://github.com/arius77R/patchbay-launcher/releases/tag/v9.9.9\",\"assets\":["
                + "{\"name\":\"Patchbay-Launcher-9.9.9-macos.dmg\",\"browser_download_url\":\"https://x/Patchbay-Launcher-9.9.9-macos.dmg\"},"
                + "{\"name\":\"Patchbay-Launcher-9.9.9-macos.zip\",\"browser_download_url\":\"https://x/Patchbay-Launcher-9.9.9-macos.zip\",\"digest\":\"sha256:AB12\"},"
                + "{\"name\":\"Patchbay-Launcher-9.9.9-windows.zip\",\"browser_download_url\":\"https://x/Patchbay-Launcher-9.9.9-windows.zip\"},"
                + "{\"name\":\"Patchbay-Launcher-9.9.9-linux.tar.gz\",\"browser_download_url\":\"https://x/Patchbay-Launcher-9.9.9-linux.tar.gz\"},"
                + "{\"name\":\"SHA256SUMS.txt\",\"browser_download_url\":\"https://x/SHA256SUMS.txt\"}]}";
            String table = SelfUpdate.whatsNewHtml("| File | What it is |\n|---|---|\n| `a.zip` | Windows |\n\nAfter.");
            check(table.contains("<th align='left' valign='top'>File</th>") && table.contains("<td valign='top'><code>a.zip</code></td>")
                && !table.contains("---") && table.endsWith("</table><p>After.</p>"), "release notes: a table is shown as a table: " + table);
            SelfUpdate.Release r = SelfUpdate.parse(json);
            check(r != null && r.version().equals("9.9.9") && r.url().endsWith(SelfUpdate.assetSuffix()), "launcher release: this system's package " + (r == null ? null : r.url()));
            check(!Platform.MAC || "ab12".equals(r.sha256()), "launcher release: SHA-256 from GitHub's digest");
            check(SelfUpdate.newer(r) && !SelfUpdate.newer(new SelfUpdate.Release(VERSION, null, "x", null, null)), "a newer launcher is offered, the same one is not");
            Path tmp = Files.createTempDirectory("su");
            Path root;
            if (Platform.MAC) {
                root = tmp.resolve("Patchbay Launcher.app");
                Files.createDirectories(root.resolve("Contents/Resources"));
            } else {
                root = tmp.resolve(SelfUpdate.packageRoot());
                Files.createDirectories(root.resolve("app"));
                Files.writeString(root.resolve(Platform.WINDOWS ? "Patchbay Launcher.exe" : "patchbay-launcher"), "");
            }
            Path jar = SelfUpdate.jarIn(root);
            Files.writeString(jar, "");
            check(root.equals(SelfUpdate.rootFor(jar)), "install found from launcher.jar: " + SelfUpdate.rootFor(jar));
            check(SelfUpdate.rootFor(tmp.resolve("build").resolve("launcher.jar")) == null, "a jar outside an install can't update itself");
            Path note = tmp.resolve("failed.txt");
            String unix = SelfUpdate.unixScript(4242, root, tmp.resolve("new"), tmp.resolve("stage"), note);
            String win = SelfUpdate.windowsScript(4242, root, tmp.resolve("new"), tmp.resolve("stage"), note);
            check(unix.contains("kill -0 4242") && unix.contains(".old-update") && unix.contains(Platform.MAC ? "/usr/bin/open" : "nohup")
                && unix.contains("cd '" + tmp), "swap script for macOS and Linux, run from the folder that holds the install");
            check(win.contains("Wait-Process -Id 4242") && win.contains("Start-Process") && win.contains("Rename-Item")
                && win.contains("Set-Location -LiteralPath '" + tmp + "'") && win.contains("$i -lt 10") && win.contains(note.toString()),
                "swap script for Windows: run outside the install, rename retried, a failure noted for the next start");
            check(SelfUpdate.unixScript(1, Path.of("/tmp/it's/X.app"), Path.of("/n"), Path.of("/s"), Path.of("/f")).contains("'/tmp/it'\\''s/X.app'"), "quotes in folder names are escaped");
        }

        static void sourcesTest() throws Exception {
            check(Sources.all().size() == 5 && Sources.patchbay().repo().equals("shaboogen-dev/Patchbay"), "five built-in sources, Patchbay from shaboogen-dev");
            check(Sources.patchbay().filter().equals(Platform.releasePattern()), "built-in Patchbay source takes this system's file");
            check("o/r".equals(Sources.normalizeRepo(" https://github.com/o/r.git ")) && "o/r".equals(Sources.normalizeRepo("o/r/tree/main")), "repository from a pasted link");
            check(Sources.normalizeRepo("not a repo") == null && Sources.normalizeRepo("../x") == null, "bad repository refused");
            Matcher m = Sources.glob("BML-*-macos.zip").matcher("BML-0.36.0-dev.16-macos.zip");
            check(m.matches() && m.group(1).equals("0.36.0-dev.16"), "pattern takes the version from the file name");
            check(!Sources.glob("BML-*-macos.zip").matcher("BML-0.36.0-dev.16-windows.zip").matches(), "pattern skips other platforms");
            check(Sources.glob("*.zip").matcher("scale-fold-0.1.0-dev.4.zip").matches() && !Sources.glob("*.zip").matcher("SHA256SUMS.txt").matches(), "*.zip keeps only ZIPs");
            List<Sources.Source> next = new ArrayList<>(Sources.all());
            next.set(2, next.get(2).withEnabled(false));
            next.add(new Sources.Source("own-1", Sources.MODS, "me/my-mods", "*.zip", false, true));
            next.add(new Sources.Source("own-2", Sources.PATCHBAY, "me/patchbay-fork", "BML-*-macos.zip", false, false));
            Sources.save(next);
            List<Sources.Source> back = Sources.all();
            check(back.size() == 7 && !back.get(2).enabled() && back.get(5).repo().equals("me/my-mods"), "sources saved and read back");
            check(Sources.enabled(Sources.MODS).stream().map(Sources.Source::repo).toList().equals(List.of("shaboogen-dev/Mods", "me/my-mods")), "a switched-off source is left out");
            check(Sources.patchbay().repo().equals("shaboogen-dev/Patchbay"), "Patchbay keeps the source that's on");
            String json = "[{\"tag_name\":\"v2\",\"assets\":[{\"name\":\"BML-2.0.0-macos.zip\",\"browser_download_url\":\"https://x/BML-2.0.0-macos.zip\"},{\"name\":\"BML-2.0.0-linux.zip\",\"browser_download_url\":\"https://x/BML-2.0.0-linux.zip\"}]}]";
            List<Release> r = parseReleases(json, Sources.glob("BML-*-macos.zip"));
            check(r.size() == 1 && r.get(0).version().equals("2.0.0"), "Patchbay releases read with the source's pattern");
            List<Sources.Source> edited = new ArrayList<>(Sources.BUILTIN);
            edited.set(2, new Sources.Source("mods-polarity", Sources.MODS, "me/bitwig-mods-fork", "*.zip", true, true));
            edited.removeIf(x -> x.id().equals("devices-polarity"));
            Sources.save(edited);
            List<Sources.Source> got = Sources.all();
            Sources.Source fork = got.stream().filter(x -> x.id().equals("mods-polarity")).findFirst().orElseThrow();
            check(fork.builtin() && fork.repo().equals("me/bitwig-mods-fork") && Sources.changed(fork), "a built-in source can be changed and stays built-in");
            check(got.stream().noneMatch(x -> x.id().equals("devices-polarity")) && Sources.removedBuiltins().equals(Set.of("devices-polarity")), "a built-in source can be removed");
            check(Sources.enabled(Sources.DEVICES).isEmpty() && Sources.enabled(Sources.MODS).stream().anyMatch(x -> x.repo().equals("me/bitwig-mods-fork")), "sections follow the changes");
            Sources.save(Sources.BUILTIN);
            check(Sources.all().equals(Sources.BUILTIN) && Sources.removedBuiltins().isEmpty(), "back to the built-in sources");
        }

        /** Switching mods off and on in Patchbay's list, the warning for mods others need, and uninstalling. */
        static void switchOffTest(Path mods) throws Exception {
            check(System.getProperty("launcher.bmlsettings") != null, "launcher.bmlsettings is set for the test");
            Files.createDirectories(mods.resolve("needed-lib"));
            Files.writeString(mods.resolve("needed-lib/mod.json"), "{\"mod\":{\"id\":\"needed-lib\",\"name\":\"Framework: Lib\",\"version\":\"1.0.0\"}}");
            Files.createDirectories(mods.resolve("user-mod"));
            Files.writeString(mods.resolve("user-mod/mod.json"), "{\"mod\":{\"id\":\"user-mod\",\"name\":\"Arranger: User\",\"version\":\"1.0.0\"},\"requires\":[{\"id\":\"needed-lib\"}]}");
            Mods.setEnabled("needed-lib", true);
            Mods.setEnabled("user-mod", true);
            check(Mods.enabled("needed-lib") && Mods.enabled("user-mod"), "mods switched on in Patchbay's list");
            check(Mods.neededBy("needed-lib", mods).equals(List.of("Arranger: User")), "a switched-on mod that needs it is named");
            Mods.setEnabled("user-mod", false);
            check(!Mods.enabled("user-mod") && Files.isRegularFile(mods.resolve("user-mod/mod.json")), "switched off: unticked, files kept");
            check(Mods.neededBy("needed-lib", mods).isEmpty(), "a switched-off mod doesn't count as needing it");
            Mods.uninstall("needed-lib", mods);
            check(!Files.exists(mods.resolve("needed-lib")) && !Files.readString(Mods.enabledFile()).contains("needed-lib"), "uninstalled: folder and tick gone");
            boolean refused = false;
            try { Mods.uninstall("../x", mods); } catch (IOException e) { refused = true; }
            check(refused, "an ID outside mods is refused");
            Mods.uninstall("user-mod", mods);
        }

        static void modsTest(Path fixtures, Path mods) throws Exception {
            Map<String, Mods.Available> a = Mods.parseCatalog(Files.readString(fixtures.resolve("mods-shaboogen.json")), "shaboogen-dev/Mods");
            Map<String, Mods.Available> b = Mods.parseCatalog(Files.readString(fixtures.resolve("mods-polarity.json")), "polarity/bitwig-mods");
            check(a.size() >= 50 && a.containsKey("hibernate-tracks") && a.containsKey("pre-5-style-side-browser"), "shaboogen catalogue: " + a.size() + " mods");
            check(!a.containsKey("all-mods") && !a.containsKey("SHA256SUMS"), "no bundle rows in the catalogue");
            check(b.size() == 2 && b.get("scale-fold").version().equals("0.1.0-dev.4"), "polarity catalogue: 2 mods");
            check("Track: Hibernate Tracks".equals(Mods.NAMES.get("hibernate-tracks")) && Mods.NAMES.size() >= 50, "display names read from the release notes: " + Mods.NAMES.size());
            Mods.Info info = Mods.infoOf(Mods.readManifest(mods.resolve("piano-roll-framework/mod.json")));
            check(info != null && info.name().startsWith("Framework") && !info.description().isEmpty(), "manifest details read: " + info.name());
            Mods.Info built = Mods.infoOf(Mods.Json.object(Mods.Json.parse("{\"mod\":{\"id\":\"x\",\"name\":\"X\"},\"built_against\":{\"bitwig_version\":\"6.1.3\",\"platform\":\"windows\"}}")));
            check(built != null && "6.1.3".equals(built.builtFor()), "built_against read: Bitwig " + (built == null ? null : built.builtFor()));
            check(a.get("show-chord-name").sha256() != null && a.get("show-chord-name").sha256().length() == 64, "catalogue carries SHA-256");
            Map<String, Mods.Available> catalog = new TreeMap<>(a);
            catalog.putAll(b);

            Map<String, Mods.Installed> before = Mods.installed(mods);
            check(before.containsKey("piano-roll-framework") && !before.containsKey("scale-fold"), "frameworks installed, scale-fold not yet");
            Mods.Fetcher local = (av, target) -> Files.copy(fixtures.resolve(av.id() + "-" + av.version() + ".zip"), target, StandardCopyOption.REPLACE_EXISTING);
            Path downloads = data().resolve("downloads");
            List<String> notes = Mods.installAll(List.of(catalog.get("scale-fold"), catalog.get("show-chord-name")), catalog, mods, downloads, local, s -> { });
            Map<String, Mods.Installed> after = Mods.installed(mods);
            check(after.containsKey("scale-fold") && after.get("scale-fold").version().equals("0.1.0-dev.4"), "scale-fold installed with its version");
            check(after.containsKey("show-chord-name"), "show-chord-name installed");
            check(Files.isRegularFile(mods.resolve("scale-fold/helper.jar")), "helper.jar unpacked");
            System.out.println("      notes: " + notes);
            try (Stream<Path> s = Files.list(mods)) {
                check(s.noneMatch(p -> p.getFileName().toString().startsWith(Mods.STAGING_PREFIX)), "no staging folder left");
            }
            try (Stream<Path> s = Files.list(downloads)) { check(s.findAny().isEmpty(), "downloaded ZIPs removed"); }

            Files.writeString(mods.resolve("scale-fold/MARK"), "old copy");
            Mods.installAll(List.of(catalog.get("scale-fold")), catalog, mods, downloads, local, s -> { });
            check(!Files.exists(mods.resolve("scale-fold/MARK")), "reinstall replaces the old copy");

            Mods.Available wrong = new Mods.Available("scale-fold", "0.1.0-dev.4", "https://x", "0".repeat(64), "t", null, "", null);
            boolean refused = false;
            try { Mods.installAll(List.of(wrong), catalog, mods, downloads, local, s -> { }); } catch (IOException e) { refused = true; }
            check(refused && Files.isRegularFile(mods.resolve("scale-fold/mod.json")), "wrong SHA-256 refused, installed copy untouched");

            Path bad = data().resolve("bad.zip");
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(bad))) {
                z.putNextEntry(new ZipEntry("evil/../../escape.txt")); z.write(1); z.closeEntry();
            }
            boolean unsafe = false;
            try { Mods.check(bad, mods); } catch (IOException e) { unsafe = true; }
            check(unsafe, "ZIP with .. in a path refused");
        }
    }
}

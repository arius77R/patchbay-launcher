import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Install links from bitmod.app: {@code patchbay://install?mod=&lt;slug&gt;&source=bitmod.app&v=1}.
 * A link never installs by itself — confirmation, GitHub-only download, SHA-256 check, then the same
 * mod unpack path as Add Mod… ({@link Mods#check} / {@link Mods#install}).
 */
final class BitmodInstall {
    private BitmodInstall() { }

    static final String SOURCE = "bitmod.app";
    static final String LINK_VERSION = "1";
    static final int SCHEMA_VERSION = 1;
    static final String HOST = "bitmod.app";
    /** 3–64 chars: lowercase, digits, hyphens; must start and end with alphanumeric. */
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9][a-z0-9-]{1,62}[a-z0-9]$");
    private static final Pattern SHA = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern QUERY = Pattern.compile("(?:^|[?&])([^=&]+)=([^&]*)");
    private static final Set<String> GITHUB_HOSTS = Set.of(
        "github.com",
        "www.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
        "github.githubassets.com");

    /** Parsed install link, or null when the string is not an install link to handle. */
    record Link(String slug) { }

    /** Listing file from bitmod.app (schema 1). */
    record Listing(
        String slug, String modId, String name, String author, String version,
        String releaseTag, String assetUrl, String assetName, String sha256, String pageUrl,
        String bitwigVersion, boolean bitwigLocked, List<String> platforms, String listedAt) { }

    /** Result of {@link #parse(String)} when the URI is rejected without installing. */
    record Reject(String reason) { }

    /** Parses a {@code patchbay://} URI. Returns a Link, a Reject, or null when it is not an install link. */
    static Object parse(String raw) {
        if (raw == null) return null;
        String s = raw.strip();
        if (s.isEmpty()) return null;
        URI uri;
        try { uri = URI.create(s); } catch (IllegalArgumentException bad) {
            return new Reject("not a URI");
        }
        if (!"patchbay".equalsIgnoreCase(uri.getScheme())) return null;
        // Empty trailing "#" is fine; any non-empty fragment is refused.
        String frag = uri.getFragment();
        if (frag != null && !frag.isEmpty()) return new Reject("unexpected fragment");
        String path = uri.getSchemeSpecificPart(); // //install?… or install?… (or install/…)
        if (path == null) return new Reject("empty path");
        if (path.startsWith("//")) path = path.substring(2);
        int q = path.indexOf('?');
        String head = q < 0 ? path : path.substring(0, q);
        String query = q < 0 ? "" : path.substring(q + 1);
        // Browsers/Windows often normalize to host "install/" — allow exactly one trailing slash.
        if (head.endsWith("/")) head = head.substring(0, head.length() - 1);
        if (head.contains("/") || head.contains("#") || head.isEmpty())
            return new Reject("unexpected path");
        if (!"install".equalsIgnoreCase(head)) return null; // other patchbay:// actions: ignore
        Map<String, String> params = new LinkedHashMap<>();
        Matcher m = QUERY.matcher(query);
        while (m.find()) {
            String key = m.group(1), val = m.group(2);
            if (key.indexOf('%') >= 0 || val.indexOf('%') >= 0)
                return new Reject("encoded characters are refused"); // no double-decoding / no %xx
            if (params.put(key, val) != null) return new Reject("duplicate query key: " + key);
        }
        String source = params.get("source"), version = params.get("v"), slug = params.get("mod");
        if (source == null || version == null || slug == null)
            return new Reject("missing mod, source or v");
        if (!SOURCE.equals(source)) return new Reject("ignored source: " + source);
        if (!LINK_VERSION.equals(version)) return new Reject("ignored link version: " + version);
        if (!SLUG.matcher(slug).matches()) return new Reject("bad slug");
        if (params.size() != 3) return new Reject("unexpected query keys");
        return new Link(slug);
    }

    static String installJsonUrl(String slug) {
        return "https://" + HOST + "/mods/" + slug + "/install.json";
    }

    /** Fetches and validates install.json for the slug from the link. */
    static Listing fetchListing(String slug) throws IOException {
        String url = installJsonUrl(slug);
        HttpURLConnection c = PatchbayLauncher.open(url);
        try {
            int status;
            try { status = c.getResponseCode(); } catch (IOException none) { Connection.unreachable(); throw none; }
            Connection.answered(c, status);
            InputStream body = status >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = body == null ? "" : new String(body.readAllBytes(), StandardCharsets.UTF_8);
            if (status == 404)
                throw new IOException(PatchbayLauncher.t("This mod isn't listed on Bitmod, or has no listed release."));
            if (status != 200) throw new IOException(PatchbayLauncher.t("Bitmod answered HTTP ") + status);
            return parseListing(text, slug);
        } finally { c.disconnect(); }
    }

    static Listing parseListing(String json, String expectedSlug) throws IOException {
        Map<String, Object> root;
        try { root = Mods.Json.object(Mods.Json.parse(json)); }
        catch (RuntimeException bad) { throw new IOException(PatchbayLauncher.t("install.json can't be read.")); }
        Number schema = root.get("schema_version") instanceof Number n ? n : null;
        if (schema == null || schema.intValue() != SCHEMA_VERSION)
            throw new IOException(PatchbayLauncher.t("Unknown install.json schema; ignored."));
        String slug = Mods.Json.text(root, "slug");
        if (slug == null || !slug.equals(expectedSlug))
            throw new IOException(PatchbayLauncher.t("install.json slug doesn't match the link."));
        String assetUrl = Mods.Json.text(root, "asset_url");
        String sha = Mods.Json.text(root, "sha256");
        if (assetUrl == null || sha == null)
            throw new IOException(PatchbayLauncher.t("install.json is incomplete."));
        if (!SHA.matcher(sha).matches())
            throw new IOException(PatchbayLauncher.t("install.json has a bad SHA-256."));
        if (!isGithubHttps(assetUrl))
            throw new IOException(PatchbayLauncher.t("The download address isn't a github.com release asset."));
        List<String> platforms = new ArrayList<>();
        Object rawPlatforms = root.get("platforms");
        if (rawPlatforms instanceof List<?> list) {
            for (Object o : list) if (o != null) platforms.add(String.valueOf(o).toLowerCase(Locale.ROOT));
        }
        Object locked = root.get("bitwig_version_locked");
        boolean bitwigLocked = locked instanceof Boolean b && b;
        return new Listing(
            slug,
            Mods.Json.text(root, "mod_id"),
            Mods.Json.text(root, "name"),
            Mods.Json.text(root, "author"),
            Mods.Json.text(root, "version"),
            Mods.Json.text(root, "release_tag"),
            assetUrl,
            Mods.Json.text(root, "asset_name"),
            sha,
            Mods.Json.text(root, "page_url"),
            Mods.Json.text(root, "bitwig_version"),
            bitwigLocked,
            List.copyOf(platforms),
            Mods.Json.text(root, "listed_at"));
    }

    static boolean isGithubHttps(String url) {
        try {
            URI u = URI.create(url);
            return "https".equalsIgnoreCase(u.getScheme()) && hostAllowed(u.getHost());
        } catch (IllegalArgumentException e) { return false; }
    }

    static boolean hostAllowed(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (GITHUB_HOSTS.contains(h)) return true;
        return h.endsWith(".githubusercontent.com");
    }

    /**
     * Downloads {@code assetUrl} over https, following redirects only onto GitHub release hosts
     * (same idea as map-pack downloads, with an explicit host check the general downloader lacks).
     */
    static void downloadGithubAsset(String assetUrl, Path target, BiConsumer<Long, Long> progress) throws IOException {
        if (!isGithubHttps(assetUrl)) throw new IOException(PatchbayLauncher.t("The download address isn't a github.com release asset."));
        Files.createDirectories(target.getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        String url = assetUrl;
        HttpURLConnection c = null;
        try {
            for (int hop = 0; hop < 8; hop++) {
                if (!url.startsWith("https://")) throw new IOException("only https: " + url);
                URI u = URI.create(url);
                if (!hostAllowed(u.getHost()))
                    throw new IOException(PatchbayLauncher.t("Refused a redirect off GitHub: ") + u.getHost());
                c = (HttpURLConnection) u.toURL().openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(20_000);
                c.setReadTimeout(60_000);
                c.setRequestProperty("User-Agent", "PatchbayLauncher/" + PatchbayLauncher.VERSION);
                int status;
                try { status = c.getResponseCode(); } catch (IOException none) { Connection.unreachable(); throw none; }
                Connection.answered(c, status);
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String next = c.getHeaderField("Location");
                    c.disconnect();
                    c = null;
                    if (next == null || next.isBlank()) throw new IOException(PatchbayLauncher.t("Download failed: empty redirect."));
                    url = URI.create(url).resolve(next).toString();
                    continue;
                }
                if (status != 200) throw new IOException(PatchbayLauncher.t("Download failed: HTTP ") + status);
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
                    throw new IOException(PatchbayLauncher.t("The download is incomplete."));
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
            throw new IOException(PatchbayLauncher.t("Too many redirects while downloading."));
        } finally {
            if (c != null) c.disconnect();
            Files.deleteIfExists(part);
        }
    }

    /** Platform token matching Bitmod's {@code platforms} list. */
    static String platformToken() {
        if (Platform.WINDOWS) return "windows";
        if (Platform.LINUX) return "linux";
        return "macos";
    }

    static List<String> warnings(Listing listing) {
        List<String> out = new ArrayList<>();
        if (!listing.platforms().isEmpty() && !listing.platforms().contains(platformToken()))
            out.add(PatchbayLauncher.t("This listing names other systems (") + String.join(", ", listing.platforms())
                + PatchbayLauncher.t("); this computer is ") + platformToken() + ".");
        if (listing.bitwigLocked() && listing.bitwigVersion() != null) {
            String have = Platform.bitwigVersion();
            if (have != null && !have.equals(listing.bitwigVersion()))
                out.add(PatchbayLauncher.t("This mod is locked to Bitwig ") + listing.bitwigVersion()
                    + PatchbayLauncher.t("; this computer has ") + have + ".");
            else if (have == null)
                out.add(PatchbayLauncher.t("This mod is locked to Bitwig ") + listing.bitwigVersion()
                    + PatchbayLauncher.t(", and Bitwig's version couldn't be read here."));
        }
        return out;
    }

    /**
     * What the launcher should do when a Bitmod listing meets the mods folder.
     * Same version → info + quiet Bitmod origin; older / incomparable → info only;
     * newer → Update confirm.
     */
    enum Plan { FRESH_INSTALL, ALREADY_INSTALLED, OLDER_INSTALLED, OFFER_UPDATE, INCOMPARABLE }

    /**
     * Finds an installed mod for this listing: {@code mod_id} when set, otherwise name or slug
     * (folder id), same idea as Mods' installed map.
     */
    static Mods.Installed findInstalled(Listing listing, Path modsDir) {
        Map<String, Mods.Installed> have = Mods.installed(modsDir);
        if (listing.modId() != null && !listing.modId().isBlank()) {
            Mods.Installed byId = have.get(listing.modId());
            if (byId != null) return byId;
            return null;
        }
        if (listing.slug() != null) {
            Mods.Installed bySlug = have.get(listing.slug());
            if (bySlug != null) return bySlug;
        }
        String needle = listing.name() != null && !listing.name().isBlank() ? listing.name() : listing.slug();
        if (needle == null || needle.isBlank()) return null;
        for (Mods.Installed i : have.values()) {
            if (needle.equalsIgnoreCase(i.id()) || needle.equalsIgnoreCase(i.name())) return i;
        }
        return null;
    }

    /**
     * True when both strings look like versions {@link PatchbayLauncher#compareVersions} can order
     * (non-blank, each has at least one digit). Empty or letter-only → not comparable.
     */
    static boolean canCompareVersions(String a, String b) {
        if (a == null || b == null) return false;
        String x = a.strip(), y = b.strip();
        if (x.isEmpty() || y.isEmpty()) return false;
        if (!x.chars().anyMatch(Character::isDigit) || !y.chars().anyMatch(Character::isDigit)) return false;
        try {
            PatchbayLauncher.compareVersions(x, y);
            return true;
        } catch (RuntimeException bad) {
            return false;
        }
    }

    static Plan plan(Listing listing, Mods.Installed have) {
        if (have == null) return Plan.FRESH_INSTALL;
        if (!canCompareVersions(listing.version(), have.version())) return Plan.INCOMPARABLE;
        int cmp = PatchbayLauncher.compareVersions(listing.version(), have.version());
        if (cmp > 0) return Plan.OFFER_UPDATE;
        if (cmp < 0) return Plan.OLDER_INSTALLED; // listed is older — info only, no origin write
        return Plan.ALREADY_INSTALLED; // same version — may record Bitmod origin
    }

    /**
     * True when the installed mod was matched by {@code mod_id} or by slug (= folder id).
     * Name-only matches are not unambiguous enough to write {@code bitmod-sources.json}.
     */
    static boolean unambiguousMatch(Listing listing, Mods.Installed have) {
        if (listing == null || have == null || have.id() == null || have.id().isBlank()) return false;
        if (listing.modId() != null && !listing.modId().isBlank())
            return listing.modId().equals(have.id());
        return listing.slug() != null && listing.slug().equals(have.id());
    }

    /**
     * Same version already on disk: write Bitmod origin when the match is unambiguous.
     * No zip download, no mod file changes. Returns true when an origin entry was written
     * (including overwrite of an existing one — never duplicates the key).
     */
    static boolean recordOriginWhenSameVersion(Listing listing, Mods.Installed have) throws IOException {
        if (plan(listing, have) != Plan.ALREADY_INSTALLED) return false;
        if (!unambiguousMatch(listing, have)) return false;
        BitmodSources.remember(have.id(), listing);
        return true;
    }

    /** Recursive fingerprint of regular files under {@code root} (path + size + sha256) for selftest. */
    static String treeFingerprint(Path root) throws IOException {
        if (root == null || !Files.exists(root)) return "";
        StringBuilder sb = new StringBuilder();
        try (var walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).sorted().forEach(p -> {
                try {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    sb.append(rel).append('\t').append(Files.size(p)).append('\t')
                        .append(Mods.sha256(p)).append('\n');
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
        return sb.toString();
    }

    static Plan plan(Listing listing, Path modsDir) {
        return plan(listing, findInstalled(listing, modsDir));
    }

    /** Shared listing lines (name / version / author / page) for install and update dialogs. */
    private static void appendListingLines(StringBuilder msg, Listing listing) {
        String name = listing.name() != null ? listing.name() : listing.slug();
        String version = listing.version() != null ? listing.version() : "—";
        String author = listing.author() != null ? listing.author() : "—";
        msg.append(PatchbayLauncher.t("Name: ")).append(name).append('\n')
            .append(PatchbayLauncher.t("Version: ")).append(version).append('\n')
            .append(PatchbayLauncher.t("Author: ")).append(author).append('\n')
            .append(PatchbayLauncher.t("Source: ")).append(PatchbayLauncher.t("Bitmod")).append('\n');
        if (listing.pageUrl() != null) msg.append(PatchbayLauncher.t("Page: ")).append(listing.pageUrl()).append('\n');
    }

    private static void appendWarningsAndShaNote(StringBuilder msg, Listing listing) {
        List<String> warn = warnings(listing);
        if (!warn.isEmpty()) {
            msg.append('\n').append(PatchbayLauncher.t("Warning:")).append('\n');
            for (String w : warn) msg.append("• ").append(w).append('\n');
        }
        msg.append('\n').append(PatchbayLauncher.t(
            "A matching SHA-256 only shows that the file is the one listed on Bitmod and hasn't changed since. It does not say what the mod does."));
    }

    /**
     * Info dialog: version already on disk — no Install button.
     * {@code fromBitmod} true → same version after (or with) Bitmod origin recorded.
     */
    static void showAlreadyInstalled(Component parent, Listing listing, Mods.Installed have, boolean fromBitmod) {
        String ver = have.version() == null || have.version().isBlank() ? "—" : have.version();
        String name = have.name() != null ? have.name() : (listing.name() != null ? listing.name() : listing.slug());
        StringBuilder msg = new StringBuilder();
        if (fromBitmod) {
            msg.append(PatchbayLauncher.t("This mod is already installed (from Bitmod).")).append("\n\n");
        } else {
            msg.append(PatchbayLauncher.t("This mod is already installed (version ")).append(ver).append(").\n\n");
        }
        msg.append(PatchbayLauncher.t("Name: ")).append(name).append('\n')
            .append(PatchbayLauncher.t("Installed version: ")).append(ver).append('\n');
        if (listing.version() != null)
            msg.append(PatchbayLauncher.t("Listed version: ")).append(listing.version()).append('\n');
        String ok = PatchbayLauncher.t("OK");
        String view = PatchbayLauncher.t("View on Bitmod");
        String page = BitmodOpen.sanitize(listing.pageUrl());
        if (page == null && listing.slug() != null) page = BitmodOpen.fallbackPageUrl(listing.slug());
        if (fromBitmod && page != null) {
            Object[] options = new Object[] { ok, view };
            int pick = JOptionPane.showOptionDialog(parent, msg.toString(), "Patchbay Launcher",
                JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, Theme.bitmodIcon(32), options, ok);
            if (pick == 1) BitmodOpen.openUrl(parent, page);
        } else {
            JOptionPane.showMessageDialog(parent, msg.toString(), "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /** Same as {@link #showAlreadyInstalled(Component, Listing, Mods.Installed, boolean)} without Bitmod mark. */
    static void showAlreadyInstalled(Component parent, Listing listing, Mods.Installed have) {
        showAlreadyInstalled(parent, listing, have, false);
    }

    /** Info dialog: versions can't be ordered — no update, no force. */
    static void showIncomparable(Component parent, Listing listing, Mods.Installed have) {
        String haveVer = have.version() == null || have.version().isBlank() ? "—" : have.version();
        String listVer = listing.version() == null || listing.version().isBlank() ? "—" : listing.version();
        String name = have.name() != null ? have.name() : (listing.name() != null ? listing.name() : listing.slug());
        String msg = PatchbayLauncher.t("This mod is already installed (version ") + haveVer + ").\n\n"
            + PatchbayLauncher.t("Name: ") + name + "\n"
            + PatchbayLauncher.t("Installed version: ") + haveVer + "\n"
            + PatchbayLauncher.t("Listed version: ") + listVer + "\n\n"
            + PatchbayLauncher.t("The versions can't be compared, so the launcher won't update or reinstall from this link.");
        JOptionPane.showMessageDialog(parent, msg, "Patchbay Launcher", JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Confirmation for a fresh install or an update. Returns true only for Install / Update.
     * Wording: a matching checksum only means the file matches Bitmod's listing.
     */
    static boolean confirm(Component parent, Listing listing) {
        return confirm(parent, listing, null, Plan.FRESH_INSTALL);
    }

    static boolean confirm(Component parent, Listing listing, Mods.Installed have, Plan plan) {
        return confirm(parent, listing, have, plan, false);
    }

    /**
     * @param originRecorded when {@code plan} is {@link Plan#ALREADY_INSTALLED}, true if Bitmod
     *        origin was written (or already present) so the dialog can say "from Bitmod".
     */
    static boolean confirm(Component parent, Listing listing, Mods.Installed have, Plan plan, boolean originRecorded) {
        if (plan == Plan.ALREADY_INSTALLED) {
            showAlreadyInstalled(parent, listing, have, originRecorded || BitmodSources.has(have != null ? have.id() : null));
            return false;
        }
        if (plan == Plan.OLDER_INSTALLED) {
            showAlreadyInstalled(parent, listing, have, false);
            return false;
        }
        if (plan == Plan.INCOMPARABLE) {
            showIncomparable(parent, listing, have);
            return false;
        }
        StringBuilder msg = new StringBuilder();
        boolean update = plan == Plan.OFFER_UPDATE && have != null;
        if (update) {
            String from = have.version() == null || have.version().isBlank() ? "—" : have.version();
            String to = listing.version() != null ? listing.version() : "—";
            msg.append(PatchbayLauncher.t("Update ")).append(from).append(" → ").append(to).append("?\n\n");
        } else {
            msg.append(PatchbayLauncher.t("Install this mod from Bitmod?")).append("\n\n");
        }
        appendListingLines(msg, listing);
        if (update) msg.append(PatchbayLauncher.t("Installed version: ")).append(
            have.version() == null || have.version().isBlank() ? "—" : have.version()).append('\n');
        appendWarningsAndShaNote(msg, listing);
        String go = update ? PatchbayLauncher.t("Update") : PatchbayLauncher.t("Install");
        String cancel = PatchbayLauncher.t("Cancel"), view = PatchbayLauncher.t("View on Bitmod");
        String page = BitmodOpen.sanitize(listing.pageUrl());
        if (page == null && listing.slug() != null) page = BitmodOpen.fallbackPageUrl(listing.slug());
        Object[] options = page != null ? new Object[] { go, view, cancel } : new Object[] { go, cancel };
        Icon bitmod = Theme.bitmodIcon(32);
        int pick = JOptionPane.showOptionDialog(parent, msg.toString(), "Patchbay Launcher",
            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, bitmod, options, cancel);
        if (page != null && pick == 1) {
            BitmodOpen.openUrl(parent, page);
            return confirm(parent, listing, have, plan, originRecorded);
        }
        return pick == 0;
    }

    /**
     * After the user answered the dialog: Cancel → no disk writes; Accept → {@link #install}.
     * Used by the UI and by the hard Cancel selftest (file count before/after).
     */
    static boolean applyUserChoice(boolean accepted, Listing listing, Path modsDir, BiConsumer<Long, Long> progress)
        throws IOException {
        if (!accepted) return false;
        install(listing, modsDir, progress);
        return true;
    }

    /** Recursive regular-file count under {@code root} (for Cancel = zero disk changes). */
    static long countFiles(Path root) throws IOException {
        if (root == null || !Files.exists(root)) return 0;
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    /** Active Patchbay mods folder, or null when none is installed. */
    static Path modsDir() {
        String v = PatchbayLauncher.currentVersion();
        return v == null ? null : PatchbayLauncher.folderOf(v).resolve("mods");
    }

    /**
     * What an install link still needs after the user confirmed the mod, before download.
     * Same map logic as Go Patchbay ({@link MapPacks#find} / {@link MapPacks#notInstalled}); "Don't ask again" skips the map step.
     */
    enum GuidedNeed { READY, NEED_PATCHBAY, NEED_MAP, NO_MAP_NO_PACK, NEED_BITWIG, UNREACHABLE }

    /**
     * Pure decision for the guided path (selftest + UI). {@code packOnOffer} is already filtered by
     * {@link MapPacks#notInstalled}; {@code hasLocalMap} is {@link Compat#target} != null.
     */
    static GuidedNeed assessGuided(boolean patchbayInstalled, String bitwig, boolean mapSkipped,
                                   boolean hasLocalMap, boolean packOnOffer, boolean reachable) {
        if (!patchbayInstalled) return GuidedNeed.NEED_PATCHBAY;
        if (bitwig == null || bitwig.isBlank()) return GuidedNeed.NEED_BITWIG;
        if (mapSkipped) return GuidedNeed.READY;
        if (!reachable) return hasLocalMap ? GuidedNeed.READY : GuidedNeed.UNREACHABLE;
        if (packOnOffer) return GuidedNeed.NEED_MAP;
        if (!hasLocalMap) return GuidedNeed.NO_MAP_NO_PACK;
        return GuidedNeed.READY;
    }

    /** Message for the missing-Patchbay step (Install Patchbay and add / Cancel). */
    static String patchbayMissingMessage(String modName) {
        String name = modName == null || modName.isBlank() ? "mod" : modName;
        return PatchbayLauncher.t("Patchbay is not installed yet. Install the latest Patchbay now, then add ")
            + name + "?";
    }

    /** True when the user picks Install Patchbay and add. */
    static boolean confirmPatchbayMissing(Component parent, String modName) {
        String go = PatchbayLauncher.t("Install Patchbay and add"), cancel = PatchbayLauncher.t("Cancel");
        int pick = JOptionPane.showOptionDialog(parent, patchbayMissingMessage(modName), "Patchbay Launcher",
            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, new Object[] { go, cancel }, go);
        return pick == 0;
    }

    /**
     * Map step for the install link: Get map / Add mod anyway / Cancel.
     * Reuses {@link PatchbayLauncher#mapOfferPrompt} wording when a pack is on offer.
     * @return 0 get map, 1 add anyway, otherwise cancel
     */
    static int confirmMapForInstall(Component parent, String bitwig, MapPacks.Pack packOrNull) {
        String anyway = PatchbayLauncher.t("Add mod anyway");
        if (packOrNull != null) return PatchbayLauncher.mapOfferPrompt(parent, bitwig, packOrNull, anyway);
        String msg = PatchbayLauncher.t("Patchbay has no map for Bitwig ") + bitwig + ".\n\n"
            + PatchbayLauncher.t("You can still add the mod; it may not run until a map is installed.");
        String cancel = PatchbayLauncher.t("Cancel");
        int pick = JOptionPane.showOptionDialog(parent, msg, "Patchbay Launcher",
            JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
            new Object[] { anyway, cancel }, cancel);
        return pick == 0 ? 1 : -1;
    }

    /** One-sentence error for a rejected install link (never silent); shows the raw link (≤200 chars). */
    static void showReject(Component parent, String reason, String rawLink) {
        String text = reason == null || reason.isBlank()
            ? PatchbayLauncher.t("This install link can't be used.")
            : PatchbayLauncher.t("This install link can't be used: ") + reason;
        String shown = clipLink(rawLink);
        if (!shown.isEmpty()) text = text + "\n\n" + shown;
        JOptionPane.showMessageDialog(parent, text, "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
    }

    /** Raw link for reject dialogs: blank-safe, stripped, at most 200 characters (+ ellipsis). */
    static String clipLink(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        if (s.length() <= 200) return s;
        return s.substring(0, 200) + "…";
    }

    /**
     * After a confirmed listing: download, verify SHA-256, hand the zip to Mods.check/install.
     * When {@code mod_id} is set and the zip holds several mods, only that mod is kept.
     */
    static void install(Listing listing, Path modsDir, BiConsumer<Long, Long> progress) throws IOException {
        if (modsDir == null) throw new IOException(PatchbayLauncher.t("Install Patchbay in the launcher first."));
        String fileName = listing.assetName() != null && !listing.assetName().isBlank()
            ? listing.assetName().replaceAll("[\\\\/]+", "_") : listing.slug() + ".zip";
        Path zip = PatchbayLauncher.data().resolve("downloads").resolve("bitmod-" + listing.slug() + "-" + fileName);
        try {
            downloadGithubAsset(listing.assetUrl(), zip, progress);
            installFromLocalZip(listing, zip, modsDir);
        } finally {
            Files.deleteIfExists(zip);
            Files.deleteIfExists(Path.of(zip + ".part"));
        }
    }

    /**
     * SHA-256 check + Mods.check/install + {@link BitmodSources#remember}, without downloading.
     * Used after a GitHub download and by the Bitmod-updates selftest (wrong-sum refusal).
     */
    static void installFromLocalZip(Listing listing, Path zip, Path modsDir) throws IOException {
        if (modsDir == null) throw new IOException(PatchbayLauncher.t("Install Patchbay in the launcher first."));
        if (zip == null || !Files.isRegularFile(zip))
            throw new IOException(PatchbayLauncher.t("The download is incomplete."));
        String actual = Mods.sha256(zip);
        if (!actual.equalsIgnoreCase(listing.sha256()))
            throw new IOException(PatchbayLauncher.t("The SHA-256 doesn't match the Bitmod listing; the file was refused."));
        Path toCheck = zip;
        Path filtered = null;
        try {
            if (listing.modId() != null && !listing.modId().isBlank()) {
                filtered = filterZipToMod(zip, listing.modId());
                if (filtered != null) toCheck = filtered;
            }
            Mods.Checked checked = Mods.check(toCheck, modsDir);
            if (listing.modId() != null && !listing.modId().isBlank() && !checked.id().equals(listing.modId()))
                throw new IOException(PatchbayLauncher.t("The ZIP holds another mod (") + checked.id() + ").");
            Mods.install(checked, modsDir);
            BitmodSources.remember(checked.id(), listing);
        } finally {
            if (filtered != null) Files.deleteIfExists(filtered);
        }
    }

    /**
     * When the zip has several top folders (or the single top isn't {@code modId}), write a temp zip
     * with only {@code modId}/… so {@link Mods#check} can accept it. Returns null when the zip is already that mod alone.
     */
    static Path filterZipToMod(Path zip, String modId) throws IOException {
        String prefix = modId + "/";
        boolean otherTop = false, found = false;
        try (ZipFile z = new ZipFile(zip.toFile(), StandardCharsets.UTF_8)) {
            for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                String name = all.nextElement().getName();
                if (name.equals(modId) || name.startsWith(prefix)) found = true;
                else if (!name.isEmpty()) {
                    String top = name.split("/", 2)[0];
                    if (!top.equals(modId)) otherTop = true;
                }
            }
        }
        if (!found) throw new IOException(PatchbayLauncher.t("The ZIP has no folder for mod ") + modId + ".");
        if (!otherTop) return null;
        Path out = Files.createTempFile("bitmod-" + modId + "-", ".zip");
        try (ZipFile z = new ZipFile(zip.toFile(), StandardCharsets.UTF_8);
             ZipOutputStream zo = new ZipOutputStream(Files.newOutputStream(out))) {
            byte[] buf = new byte[1 << 16];
            for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                ZipEntry e = all.nextElement();
                String name = e.getName();
                if (!(name.equals(modId) || name.startsWith(prefix))) continue;
                ZipEntry copy = new ZipEntry(name);
                zo.putNextEntry(copy);
                if (!e.isDirectory()) {
                    try (InputStream in = z.getInputStream(e)) {
                        for (int n; (n = in.read(buf)) >= 0; ) zo.write(buf, 0, n);
                    }
                }
                zo.closeEntry();
            }
        }
        return out;
    }

    /** Offline unit checks for the parser, listing validation and host rules. */
    static void selfTest() throws Exception {
        check(parse("patchbay://install?mod=painter&source=bitmod.app&v=1") instanceof Link l && l.slug().equals("painter"), "good link");
        check(parse("patchbay://install/?mod=painter&source=bitmod.app&v=1") instanceof Link l2 && l2.slug().equals("painter"), "trailing slash after install");
        check(parse("patchbay://Install/?mod=painter&source=bitmod.app&v=1") instanceof Link l3 && l3.slug().equals("painter"), "Install host case");
        check(parse("patchbay://install/x?mod=painter&source=bitmod.app&v=1") instanceof Reject, "extra path segment");
        check(parse("patchbay://install//?mod=painter&source=bitmod.app&v=1") instanceof Reject, "double slash path");
        check(parse("patchbay://install/?mod=painter&source=bitmod.app&v=1&extra=1") instanceof Reject, "extra query key");
        check(parse("patchbay://install/?mod=painter&source=bitmod.app&v=1#") instanceof Link l4 && l4.slug().equals("painter"), "empty fragment ok");
        check(parse("patchbay://install/?mod=painter&source=bitmod.app&v=1#x") instanceof Reject r0 && r0.reason().contains("fragment"), "non-empty fragment");
        check(clipLink(null).isEmpty() && clipLink("  a  ").equals("a"), "clip blank");
        check(clipLink("x".repeat(200)).length() == 200, "clip exact 200");
        check(clipLink("x".repeat(201)).equals("x".repeat(200) + "…"), "clip over 200");
        check(parse("patchbay://install?mod=ab&source=bitmod.app&v=1") instanceof Reject, "slug too short");
        check(parse("patchbay://install?mod=Painter&source=bitmod.app&v=1") instanceof Reject, "uppercase slug");
        check(parse("patchbay://install?mod=painter&source=other.app&v=1") instanceof Reject r && r.reason().contains("source"), "bad source");
        check(parse("patchbay://install?mod=painter&source=bitmod.app&v=2") instanceof Reject r && r.reason().contains("version"), "bad v");
        check(parse("patchbay://install?mod=painter%2Fx&source=bitmod.app&v=1") instanceof Reject, "encoded refuse");
        check(parse("patchbay://other?mod=painter&source=bitmod.app&v=1") == null, "other action ignored");
        check(parse("https://bitmod.app/") == null, "https ignored");

        String good = "{\"schema_version\":1,\"slug\":\"painter\",\"mod_id\":\"painter\",\"name\":\"Painter\",\"author\":\"a\","
            + "\"version\":\"0.1.0\",\"release_tag\":\"downloads\",\"asset_url\":\"https://github.com/a/b/releases/download/t/x.zip\","
            + "\"asset_name\":\"x.zip\",\"sha256\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\","
            + "\"page_url\":\"https://bitmod.app/mods/painter\",\"bitwig_version\":\"6.1.10\",\"bitwig_version_locked\":false,"
            + "\"platforms\":[],\"listed_at\":null}";
        Listing listing = parseListing(good, "painter");
        check(listing.name().equals("Painter") && listing.sha256().length() == 64, "listing parse");
        try { parseListing(good.replace("\"schema_version\":1", "\"schema_version\":2"), "painter"); check(false, "schema 2"); }
        catch (IOException ok) { check(ok.getMessage() != null, "schema 2 refused"); }
        try { parseListing(good.replace("\"slug\":\"painter\"", "\"slug\":\"other\""), "painter"); check(false, "slug mismatch"); }
        catch (IOException ok) { check(ok.getMessage() != null, "slug mismatch refused"); }
        try {
            parseListing(good.replace("https://github.com/a/b/releases/download/t/x.zip", "https://evil.example/x.zip"), "painter");
            check(false, "non-github");
        } catch (IOException ok) { check(ok.getMessage() != null, "non-github refused"); }
        check(isGithubHttps("https://github.com/a/b/releases/download/t/x.zip"), "github ok");
        check(!isGithubHttps("http://github.com/a/b/x.zip"), "http refused");
        check(hostAllowed("objects.githubusercontent.com") && hostAllowed("release-assets.githubusercontent.com"), "cdn hosts");
        check(!hostAllowed("evil.example"), "evil host");

        // local atrapa under the launcher's data folder (deleteTree only allows that root)
        Path tmp = Files.createDirectories(PatchbayLauncher.data().resolve("bitmod-selftest"));
        try {
            Path mods = tmp.resolve("mods");
            Files.createDirectories(mods);
            Path multi = tmp.resolve("multi.zip");
            try (ZipOutputStream zo = new ZipOutputStream(Files.newOutputStream(multi))) {
                zo.putNextEntry(new ZipEntry("keep-me/mod.json"));
                zo.write("{\"mod\":{\"id\":\"keep-me\",\"name\":\"Keep\",\"version\":\"1\"}}".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
                zo.putNextEntry(new ZipEntry("keep-me/a.txt"));
                zo.write("a".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
                zo.putNextEntry(new ZipEntry("other/mod.json"));
                zo.write("{\"mod\":{\"id\":\"other\",\"name\":\"Other\",\"version\":\"1\"}}".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
            }
            Path filtered = filterZipToMod(multi, "keep-me");
            check(filtered != null, "multi zip filtered");
            Mods.Checked c = Mods.check(filtered, mods);
            check(c.id().equals("keep-me"), "filtered id");
            Mods.install(c, mods);
            check(Files.isRegularFile(mods.resolve("keep-me/mod.json")), "installed keep-me");
            check(!Files.exists(mods.resolve("other")), "other not installed");
            Files.deleteIfExists(filtered);

            Path one = tmp.resolve("one.zip");
            try (ZipOutputStream zo = new ZipOutputStream(Files.newOutputStream(one))) {
                zo.putNextEntry(new ZipEntry("solo/mod.json"));
                zo.write("{\"mod\":{\"id\":\"solo\",\"name\":\"Solo\",\"version\":\"1\"}}".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
            }
            String sha = Mods.sha256(one);
            Listing badSha = new Listing("solo", "solo", "Solo", "a", "1", "t",
                "https://github.com/a/b/releases/download/t/one.zip", "one.zip",
                "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                null, null, false, List.of(), null);
            check(!sha.equalsIgnoreCase(badSha.sha256()), "sha differs for refusal case");

            // --- already installed: same / newer / older (+ incomparable) ---
            Path modsHave = Files.createDirectories(tmp.resolve("mods-have"));
            Path keepDir = Files.createDirectories(modsHave.resolve("keep-me"));
            Files.writeString(keepDir.resolve("mod.json"),
                "{\"mod\":{\"id\":\"keep-me\",\"name\":\"Keep\",\"version\":\"1.0.0\"}}");
            Files.writeString(keepDir.resolve("a.txt"), "a");
            Mods.Installed have = findInstalled(
                new Listing("keep-me", "keep-me", "Keep", "a", "1.0.0", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    null, null, false, List.of(), null),
                modsHave);
            check(have != null && "1.0.0".equals(have.version()), "find by mod_id");
            check(plan(new Listing("keep-me", "keep-me", "Keep", "a", "1.0.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), have) == Plan.ALREADY_INSTALLED, "same version = already");
            check(plan(new Listing("keep-me", "keep-me", "Keep", "a", "0.9.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), have) == Plan.OLDER_INSTALLED, "older listed = older");
            check(plan(new Listing("keep-me", "keep-me", "Keep", "a", "1.1.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), have) == Plan.OFFER_UPDATE, "newer = update");
            check(plan(new Listing("keep-me", "keep-me", "Keep", "a", "not-a-version", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), have) == Plan.INCOMPARABLE, "no digits = incomparable");
            // mod_id null → match by slug / name
            check(findInstalled(new Listing("keep-me", null, "Keep", "a", "1.0.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), modsHave) != null, "find by slug when mod_id null");
            check(findInstalled(new Listing("other-slug", null, "Keep", "a", "1.0.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), modsHave) != null, "find by name when mod_id null");
            check(plan(new Listing("fresh", "fresh", "Fresh", "a", "1.0.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), modsHave) == Plan.FRESH_INSTALL, "unknown = fresh");

            // --- same version already installed, no origin yet → write Bitmod origin; mod tree unchanged ---
            String prevData = System.getProperty("launcher.data");
            Path originData = Files.createDirectories(tmp.resolve("origin-data"));
            try {
                System.setProperty("launcher.data", originData.toString());
                check(!BitmodSources.has("keep-me"), "no origin before same-version link");
                String fpBefore = treeFingerprint(modsHave.resolve("keep-me"));
                Listing sameListing = new Listing("keep-me", "keep-me", "Keep", "a", "1.0.0", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "https://bitmod.app/mods/keep-me", null, false, List.of(), null);
                check(plan(sameListing, have) == Plan.ALREADY_INSTALLED, "same-version plan for origin");
                check(unambiguousMatch(sameListing, have), "same-version match unambiguous");
                check(recordOriginWhenSameVersion(sameListing, have), "same-version records origin");
                check(BitmodSources.has("keep-me") && "keep-me".equals(BitmodSources.get("keep-me").slug()),
                    "origin entry created");
                check(fpBefore.equals(treeFingerprint(modsHave.resolve("keep-me"))),
                    "same-version: mod directory fingerprint unchanged");
                // second link → one entry still (overwrite, no duplicate key)
                check(recordOriginWhenSameVersion(sameListing, have), "second same-version link still records");
                Map<String, BitmodSources.Entry> afterSecond = BitmodSources.load();
                check(afterSecond.size() == 1 && afterSecond.containsKey("keep-me"),
                    "second link: no duplicate origin key");
                // older listed → no origin write (and would not create if cleared)
                BitmodSources.forget("keep-me");
                check(!BitmodSources.has("keep-me"), "cleared before older check");
                Listing olderListing = new Listing("keep-me", "keep-me", "Keep", "a", "0.9.0", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    "https://bitmod.app/mods/keep-me", null, false, List.of(), null);
                check(plan(olderListing, have) == Plan.OLDER_INSTALLED, "older plan");
                check(!recordOriginWhenSameVersion(olderListing, have), "older does not record origin");
                check(!BitmodSources.has("keep-me"), "older left sources empty");
                // incomparable → no origin
                Listing badVer = new Listing("keep-me", "keep-me", "Keep", "a", "not-a-version", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    null, null, false, List.of(), null);
                check(plan(badVer, have) == Plan.INCOMPARABLE, "incomparable plan");
                check(!recordOriginWhenSameVersion(badVer, have), "incomparable does not record");
                // name-only match is not unambiguous → no origin
                Mods.Installed byName = findInstalled(new Listing("other-slug", null, "Keep", "a", "1.0.0", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    null, null, false, List.of(), null), modsHave);
                check(byName != null && !unambiguousMatch(
                    new Listing("other-slug", null, "Keep", "a", "1.0.0", "t",
                        "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        null, null, false, List.of(), null), byName), "name-only match not unambiguous");
                check(!recordOriginWhenSameVersion(new Listing("other-slug", null, "Keep", "a", "1.0.0", "t",
                    "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                    null, null, false, List.of(), null), byName), "name-only does not record origin");
            } finally {
                if (prevData == null) System.clearProperty("launcher.data");
                else System.setProperty("launcher.data", prevData);
            }

            // --- hard Cancel: count files in mods/ before and after (not only a code path) ---
            long beforeCancel = countFiles(modsHave);
            Listing wouldUpdate = new Listing("keep-me", "keep-me", "Keep", "a", "2.0.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null);
            check(plan(wouldUpdate, modsHave) == Plan.OFFER_UPDATE, "cancel fixture is an update offer");
            check(!applyUserChoice(false, wouldUpdate, modsHave, null), "Cancel returns false");
            check(countFiles(modsHave) == beforeCancel, "Cancel = zero file-count change in mods/");
            // Prove the counter isn't vacuous: Accept-side local install of another mod changes the count
            Path otherZip = tmp.resolve("other-mod.zip");
            try (ZipOutputStream zo = new ZipOutputStream(Files.newOutputStream(otherZip))) {
                zo.putNextEntry(new ZipEntry("other-mod/mod.json"));
                zo.write("{\"mod\":{\"id\":\"other-mod\",\"name\":\"Other\",\"version\":\"1\"}}".getBytes(StandardCharsets.UTF_8));
                zo.closeEntry();
            }
            long beforeAccept = countFiles(modsHave);
            Mods.install(Mods.check(otherZip, modsHave), modsHave);
            check(countFiles(modsHave) > beforeAccept, "Accept-side install increases file count (counter works)");
            // Cancel again after that install still leaves the tree unchanged
            long beforeCancel2 = countFiles(modsHave);
            check(!applyUserChoice(false, wouldUpdate, modsHave, null), "Cancel again");
            check(countFiles(modsHave) == beforeCancel2, "second Cancel = zero file-count change");
        } finally {
            PatchbayLauncher.deleteTree(tmp);
        }

        // --- guided install: (a) no Patchbay (b) Patchbay without map (c) both ready (d) Cancel = zero disk ---
        check(assessGuided(false, "6.1.10", false, false, false, true) == GuidedNeed.NEED_PATCHBAY, "guided (a) no Patchbay → offer");
        check(assessGuided(true, "6.1.10", false, false, true, true) == GuidedNeed.NEED_MAP, "guided (b) no map + pack → offer map");
        check(assessGuided(true, "6.1.10", false, true, false, true) == GuidedNeed.READY, "guided (c) Patchbay + map → no extra questions");
        check(assessGuided(true, "6.1.10", true, false, true, true) == GuidedNeed.READY, "guided Don't ask again skips map");
        check(assessGuided(true, null, false, false, false, true) == GuidedNeed.NEED_BITWIG, "guided missing Bitwig");
        check(assessGuided(true, "6.1.10", false, false, false, false) == GuidedNeed.UNREACHABLE, "guided offline without map");
        check(assessGuided(true, "6.1.10", false, true, false, false) == GuidedNeed.READY, "guided offline with local map");
        check(assessGuided(true, "6.1.10", false, false, false, true) == GuidedNeed.NO_MAP_NO_PACK, "guided no map and no pack");
        String offerA = patchbayMissingMessage("Painter");
        check(offerA.contains("Patchbay is not installed yet") && offerA.contains("Painter"), "guided (a) dialog names mod");
        Path guidedCancel = Files.createDirectories(PatchbayLauncher.data().resolve("bitmod-guided-cancel"));
        try {
            long before = countFiles(guidedCancel);
            check(!applyUserChoice(false, new Listing("x", "x", "X", "a", "1", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null, null, false, List.of(), null), guidedCancel, null), "guided (d) Cancel returns false");
            check(countFiles(guidedCancel) == before, "guided (d) Cancel = zero file-count change");
        } finally {
            PatchbayLauncher.deleteTree(guidedCancel);
        }

        // registration helpers (unit + injected Windows registry)
        Path winExe = Files.createTempFile("Patchbay Launcher ", ".exe");
        try {
            String expected = SchemeRegistration.windowsCommandValue(winExe);
            check(expected.equals("\"" + winExe.toAbsolutePath().normalize() + "\" \"%1\"")
                && expected.contains("\" \"%1\""), "windows command value quotes path and %1");
            check(SchemeRegistration.windowsCommandMatches(expected, winExe)
                && !SchemeRegistration.windowsCommandBroken(expected, winExe)
                && SchemeRegistration.windowsCommandBroken(
                    winExe.toAbsolutePath().normalize() + " %1", winExe)
                && SchemeRegistration.windowsCommandBroken(
                    "\"/tmp/other/Patchbay Launcher.exe\" \"%1\"", winExe),
                "windows match detects missing quotes / other exe");
            String reg = SchemeRegistration.windowsRegCommand(winExe);
            check(reg.contains("HKCU") && reg.contains("patchbay") && reg.contains("%1")
                && reg.contains("[char]34")
                && reg.contains("$ProgressPreference='SilentlyContinue'")
                && reg.contains("$ErrorActionPreference='Stop'")
                && SchemeRegistration.windowsUnregCommand().startsWith(SchemeRegistration.windowsPowershellPreamble())
                && SchemeRegistration.windowsEncodedCommand(reg).equals(
                    java.util.Base64.getEncoder().encodeToString(reg.getBytes(java.nio.charset.StandardCharsets.UTF_16LE))),
                "windows reg script uses [char]34, progress off, and EncodedCommand UTF-16LE");
            // Injected “bad” then “good” registry: mismatch detected, rewrite verified
            final String[] slot = { winExe.toAbsolutePath().normalize() + " %1" };
            SchemeRegistration.WindowsRegistryIO prevIo = SchemeRegistration.windowsIo;
            SchemeRegistration.windowsIo = new SchemeRegistration.WindowsRegistryIO() {
                public void writeCommand(String commandValue) { slot[0] = commandValue; }
                public String readCommand() { return slot[0]; }
                public void remove() { slot[0] = null; }
            };
            try {
                check(SchemeRegistration.windowsCommandBroken(slot[0], winExe), "injected bad read is broken");
                SchemeRegistration.windowsIo.writeCommand(SchemeRegistration.windowsCommandValue(winExe));
                check(SchemeRegistration.windowsCommandMatches(SchemeRegistration.windowsIo.readCommand(), winExe)
                    && !SchemeRegistration.windowsCommandBroken(SchemeRegistration.windowsIo.readCommand(), winExe),
                    "after rewrite injected registry matches quoted value");
            } finally {
                SchemeRegistration.windowsIo = prevIo;
            }
            String clixml = "#< CLIXML\r\n<Objs Version=\"1.1.0.1\" xmlns=\"http://schemas.microsoft.com/powershell/2004/04\">"
                + "<Obj S=\"progress\" RefId=\"0\"><AV>Preparing modules for first use.</AV></Obj></Objs>";
            String queryBody = "\r\n\r\n    (Default)    REG_SZ    " + expected + "\r\n";
            String query = "HKEY_CURRENT_USER\\Software\\Classes\\patchbay\\shell\\open\\command" + queryBody;
            String fromQuery = SchemeRegistration.windowsCommandFromRegQuery(0, query, clixml);
            check(expected.equals(fromQuery)
                && !SchemeRegistration.windowsCommandBroken(fromQuery, winExe),
                "CLIXML / progress on stderr does not break a good REG_SZ");
            check(SchemeRegistration.windowsCommandBroken(expected + "\n" + clixml, winExe),
                "merged stdout+stderr CLIXML would look wrong (old redirectErrorStream bug)");
            String pf = "\"C:\\Program Files\\Patchbay Launcher\\Patchbay Launcher.exe\" \"%1\"";
            check(pf.equals(SchemeRegistration.parseRegQueryStdout(
                "HKEY_CURRENT_USER\\Software\\Classes\\patchbay\\shell\\open\\command\r\n\r\n"
                    + "    (Default)    REG_SZ    " + pf + "\r\n")),
                "reg query Program Files path with spaces");
            String polish = "\"C:\\Users\\Łukasz\\Paczki\\Patchbay Launcher.exe\" \"%1\"";
            check(polish.equals(SchemeRegistration.parseRegQueryStdout(
                "HKEY_CURRENT_USER\\Software\\Classes\\patchbay\\shell\\open\\command\n\n"
                    + "    (Domyślna)    REG_SZ    " + polish + "\n")),
                "reg query Polish letters and localized (Default)");
            String otherLetters = "\"C:\\Users\\Jörg\\アプリ\\Patchbay Launcher.exe\" \"%1\"";
            check(otherLetters.equals(SchemeRegistration.parseRegQueryStdout(
                "    (Standard)    REG_SZ\t" + otherLetters)),
                "reg query other letters and tab after REG_SZ");
            check(SchemeRegistration.windowsCommandFromRegQuery(1, "",
                    "ERROR: The system was unable to find the specified registry key or value.") == null
                && SchemeRegistration.parseRegQueryStdout(
                    "HKEY_CURRENT_USER\\Software\\Classes\\patchbay\r\n") == null
                && SchemeRegistration.parseRegQueryStdout("") == null,
                "missing key / no REG_SZ is no registration");
            check("(unreadable)".equals(SchemeRegistration.windowsRegistryErrorDetail(clixml))
                && !SchemeRegistration.windowsRegistryErrorDetail(clixml).contains("CLIXML")
                && !SchemeRegistration.windowsRegistryErrorDetail(clixml).contains("<Objs")
                && expected.equals(SchemeRegistration.windowsRegistryErrorDetail(expected))
                && SchemeRegistration.windowsRegistryErrorDetail("x".repeat(400)).length() == 300
                && "(empty)".equals(SchemeRegistration.windowsRegistryErrorDetail(null))
                && "(empty)".equals(SchemeRegistration.windowsRegistryErrorDetail("   ")),
                "error detail sanitizes CLIXML, truncates to 300, empty");
            String readScript = SchemeRegistration.windowsReadCommandScript();
            check(readScript.contains("[Console]::OutputEncoding")
                && readScript.contains("UTF8Encoding $false")
                && readScript.contains("Write-Output")
                && readScript.contains("$ProgressPreference='SilentlyContinue'"),
                "registry read script is UTF-8 PowerShell with progress off");
            String lukaszExe = "C:\\Users\\Łukasz Ż\\Downloads\\Patchbay Launcher\\Patchbay Launcher.exe";
            String juergenExe = "C:\\Users\\Jürgen\\Patchbay Launcher\\Patchbay Launcher.exe";
            String lukasz = "\"" + lukaszExe + "\" \"%1\"";
            String juergen = "\"" + juergenExe + "\" \"%1\"";
            byte[] lukaszUtf8 = ("\uFEFF" + lukasz + "\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] juergenUtf16 = juergen.getBytes(StandardCharsets.UTF_16LE);
            byte[] bom = new byte[] {(byte) 0xFF, (byte) 0xFE};
            byte[] juergenWithBom = new byte[bom.length + juergenUtf16.length];
            System.arraycopy(bom, 0, juergenWithBom, 0, bom.length);
            System.arraycopy(juergenUtf16, 0, juergenWithBom, bom.length, juergenUtf16.length);
            String lukaszRead = SchemeRegistration.windowsCommandFromPowershellStdout(0,
                SchemeRegistration.decodePowershellStdout(lukaszUtf8), clixml);
            String juergenRead = SchemeRegistration.windowsCommandFromPowershellStdout(0,
                SchemeRegistration.decodePowershellStdout(juergenWithBom), clixml);
            check(SchemeRegistration.windowsCommandMatches(lukaszRead, lukaszExe)
                && SchemeRegistration.windowsCommandMatches(juergenRead, juergenExe)
                && SchemeRegistration.windowsCommandFromPowershellStdout(0, clixml, "") == null
                && SchemeRegistration.windowsCommandFromPowershellStdout(2, lukasz, clixml) == null,
                "UTF-8 / UTF-16 PowerShell stdout: Łukasz Ż and Jürgen are a correct registration");
            String helper = String.join("\n", Platform.macPatchbayCommand(Path.of("/tmp/bml")));
            check(helper.contains("-Dapple.awt.UIElement=true") && helper.contains("bml_find_java")
                && !helper.contains("bml-ui.sh") && !helper.contains("JAVA_TOOL_OPTIONS")
                && !helper.contains("_JAVA_OPTIONS") && !helper.contains("-Xdock"),
                "mac Patchbay helper hides its Dock icon without JAVA_TOOL_OPTIONS");
        } finally {
            Files.deleteIfExists(winExe);
        }
        Path linuxScript = Path.of("/home/a b/patchbay-launcher");
        String desk = SchemeRegistration.linuxDesktopWithScheme(linuxScript, Path.of("/i/p.png"));
        check(desk.contains("MimeType=x-scheme-handler/patchbay;") && desk.contains("Exec=") && desk.contains("%u")
            && desk.contains("Exec=\"/home/a b/patchbay-launcher\" %u")
            && SchemeRegistration.linuxDesktopMatches(desk, linuxScript)
            && !SchemeRegistration.linuxDesktopMatches(desk.replace("\"/home/a b/patchbay-launcher\"", "/home/a b/patchbay-launcher"), linuxScript),
            "linux desktop mime quotes Exec path with spaces");
        Path deskFile = Files.createTempFile("patchbay-scheme", ".desktop");
        try {
            Files.writeString(deskFile, desk);
            String roundTrip = Files.readString(deskFile);
            check(SchemeRegistration.linuxDesktopMatches(roundTrip, linuxScript),
                "linux desktop Exec survives write+read");
        } finally {
            Files.deleteIfExists(deskFile);
        }
        check(SchemeRegistration.macosUrlTypesPlistFragment().contains("CFBundleURLSchemes")
            && SchemeRegistration.macosUrlTypesPlistFragment().contains("patchbay"), "macos url types");
        try {
            SchemeRegistration.otherHandlerMessage();
            check(true, "other-handler check");
        } catch (Throwable t) {
            check(false, "other-handler check");
        }

        BitmodSources.selfTest();
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }
}

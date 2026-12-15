import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * The mods section: a catalogue built from the GitHub releases of the mod repositories, compared
 * with the mods in the active Patchbay install, and an installer that does what Patchbay's own
 * Add Mod does (check the ZIP whole, unpack to a staging folder in mods/, swap it in).
 */
final class Mods {
    private Mods() { }

    /** Repositories whose releases hold one ZIP per mod, named <mod-id>-<version>.zip. */
    static final Pattern ASSET = Pattern.compile("(.+?)-(\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.]+)?)\\.zip");
    static final String STAGING_PREFIX = ".patchbay-add-";
    private static final long MAX_UNPACKED = 2_000_000_000L;

    /** published: when this version's file was put in the release (GitHub's ISO time), or "" when unknown. */
    /** notes: the release's description when that release holds only this mod (a shared release's notes are about many). */
    record Available(String id, String version, String url, String sha256, String repo, String page, String published, String notes) { }

    /** True when every word typed in Search is somewhere in the given fields (name, id or type, author; case ignored); an empty search finds all. */
    static boolean matches(String typed, String... fields) {
        String where = String.join(" ", fields).toLowerCase(Locale.ROOT);
        for (String word : typed.toLowerCase(Locale.ROOT).trim().split("\\s+"))
            if (!word.isEmpty() && !where.contains(word)) return false;
        return true;
    }

    /** A mod's category: what stands before the colon in its name ("Arranger: Add Automation Points"), or "" without one. */
    static String category(String name) {
        int colon = name == null ? -1 : name.indexOf(": ");
        return colon > 0 ? name.substring(0, colon).strip() : "";
    }
    /** A mod's name without its category ("Add Automation Points"). */
    static String withoutCategory(String name) {
        String category = category(name);
        return category.isEmpty() ? name : name.substring(name.indexOf(": ") + 2).strip();
    }
    /** What a mod's manifest says about it. */
    record Info(String name, String author, String description, List<Requirement> requires, String builtFor, String builtPlatform, String builtArch, String homepage, String guide) { }

    /** Mod ID to its display name, from the table in a release's notes ("| Name | `file.zip` | notes |"). */
    static final Map<String, String> NAMES = new java.util.concurrent.ConcurrentHashMap<>();
    static final Pattern NOTES_ROW = Pattern.compile("^\\|\\s*([^|]+?)\\s*\\|\\s*`([^`|]+\\.zip)`\\s*\\|.*$");

    static void readNames(String releaseNotes) {
        if (releaseNotes == null) return;
        for (String line : releaseNotes.split("\n")) {
            Matcher row = NOTES_ROW.matcher(line.strip());
            if (!row.matches()) continue;
            Matcher file = ASSET.matcher(row.group(2));
            if (file.matches()) NAMES.put(file.group(1), row.group(1));
        }
    }

    static Info infoOf(Map<String, Object> manifest) {
        if (manifest == null || !(manifest.get("mod") instanceof Map)) return null;
        Map<String, Object> mod = Json.object(manifest.get("mod"));
        String name = Json.text(mod, "name"), author = Json.text(mod, "author"), description = Json.text(mod, "description"), home = Json.text(mod, "homepage");
        Map<String, Object> built = manifest.get("built_against") instanceof Map ? Json.object(manifest.get("built_against")) : Map.of();
        return new Info(name, author == null ? "" : author, description == null ? "" : description, requirements(manifest),
            Json.text(built, "bitwig_version"), Json.text(built, "platform"), Json.text(built, "architecture"),
            home != null && home.strip().toLowerCase(Locale.ROOT).matches("https?://\\S+") ? home.strip() : null, guideFile(manifest, mod));
    }

    /**
     * The mod's guide as its manifest names it: "documentation" is the id of a file in "resources"
     * ({ "kind": "file", "path": ... }), a path inside the mod's folder. null without one.
     */
    static String guideFile(Map<String, Object> manifest, Map<String, Object> mod) {
        String doc = Json.text(mod, "documentation");
        if (doc == null || !(manifest.get("resources") instanceof Map)) return null;
        Object r = Json.object(manifest.get("resources")).get(doc.strip());
        if (!(r instanceof Map)) return null;
        Map<String, Object> res = Json.object(r);
        String kind = Json.text(res, "kind"), path = Json.text(res, "path");
        return path == null || path.isBlank() || kind != null && !kind.equals("file") ? null : path.strip();
    }

    /**
     * A mod's manifest from its source repository (the release list has file names only), kept in
     * the launcher's cache per version. Null when it can't be had; the list works without it.
     */
    static Info fetchInfo(Available a) {
        try {
            Path cached = PatchbayLauncher.data().resolve("cache").resolve("modinfo").resolve(a.id() + "-" + a.version() + ".json");
            if (!Files.isRegularFile(cached)) {
                String offline = System.getProperty("launcher.fixtures");
                if (offline != null) {
                    Path local = Path.of(offline, "modinfo", a.id() + ".json");
                    return Files.isRegularFile(local) ? infoOf(readManifest(local)) : null;
                }
                PatchbayLauncher.download("https://raw.githubusercontent.com/" + a.repo() + "/HEAD/" + a.id() + "/mod.json", cached, null);
            }
            return infoOf(readManifest(cached));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
    record Installed(String id, String name, String version) { }
    record Checked(Path zip, String id, String name, String version, Map<String, Object> manifest) { }

    // ---------- JSON (objects as Map, arrays as List, numbers as Double) ----------

    /** The mods a Patchbay install came with, from its BUILD-INFO.json (kept even when their folders were deleted). */
    static Set<String> bundled(Path install) {
        Set<String> out = new HashSet<>();
        try {
            Path info = install.resolve("BUILD-INFO.json");
            if (!Files.isRegularFile(info)) return out;
            for (Object m : Json.array(Json.object(Json.parse(Files.readString(info))).get("mods")))
                if (m instanceof Map<?, ?> map && map.get("id") instanceof String id) out.add(id);
        } catch (IOException | RuntimeException unreadable) {
            // an older or changed file: nothing is marked as part of Patchbay
        }
        return out;
    }

    static final class Json {
        private final String s;
        private int i;
        private Json(String s) { this.s = s; }

        static Object parse(String text) {
            Json j = new Json(text);
            Object v = j.value();
            j.space();
            if (j.i != j.s.length()) throw new IllegalArgumentException("unexpected text after JSON at " + j.i);
            return v;
        }
        @SuppressWarnings("unchecked")
        static Map<String, Object> object(Object o) {
            if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
            throw new IllegalArgumentException("not a JSON object");
        }
        @SuppressWarnings("unchecked")
        static List<Object> array(Object o) {
            if (o instanceof List<?> l) return (List<Object>) l;
            return List.of();
        }
        static String text(Map<String, Object> m, String key) {
            return m.get(key) instanceof String v ? v : null;
        }

        /** JSON text for maps, lists, strings, numbers, booleans and null; whole numbers are written without a fraction. */
        static String write(Object value) {
            StringBuilder b = new StringBuilder();
            write(b, value, "");
            return b.toString();
        }
        private static void write(StringBuilder b, Object v, String indent) {
            if (v instanceof Map<?, ?> m) {
                if (m.isEmpty()) { b.append("{}"); return; }
                b.append("{\n");
                int n = 0;
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    b.append(indent).append("  ");
                    quote(b, String.valueOf(e.getKey()));
                    b.append(": ");
                    write(b, e.getValue(), indent + "  ");
                    b.append(++n < m.size() ? ",\n" : "\n");
                }
                b.append(indent).append('}');
            } else if (v instanceof List<?> l) {
                if (l.isEmpty()) { b.append("[]"); return; }
                b.append("[\n");
                for (int k = 0; k < l.size(); k++) {
                    b.append(indent).append("  ");
                    write(b, l.get(k), indent + "  ");
                    b.append(k + 1 < l.size() ? ",\n" : "\n");
                }
                b.append(indent).append(']');
            } else if (v instanceof String str) {
                quote(b, str);
            } else if (v instanceof Double d && d == Math.rint(d) && Math.abs(d) < 1e15) {
                b.append(d.longValue());
            } else {
                b.append(v);
            }
        }
        private static void quote(StringBuilder b, String str) {
            b.append('"');
            for (int k = 0; k < str.length(); k++) {
                char c = str.charAt(k);
                switch (c) {
                    case '"' -> b.append("\\\"");
                    case '\\' -> b.append("\\\\");
                    case '\n' -> b.append("\\n");
                    case '\r' -> b.append("\\r");
                    case '\t' -> b.append("\\t");
                    default -> { if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c); }
                }
            }
            b.append('"');
        }

        private void space() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        private char peek() {
            if (i >= s.length()) throw new IllegalArgumentException("unexpected end of JSON");
            return s.charAt(i);
        }
        private void expect(char c) {
            if (peek() != c) throw new IllegalArgumentException("expected " + c + " at " + i);
            i++;
        }
        private Object value() {
            space();
            char c = peek();
            if (c == '{') {
                i++;
                Map<String, Object> m = new LinkedHashMap<>();
                space();
                if (peek() == '}') { i++; return m; }
                while (true) {
                    space();
                    String k = string();
                    space();
                    expect(':');
                    m.put(k, value());
                    space();
                    if (peek() == ',') { i++; continue; }
                    expect('}');
                    return m;
                }
            }
            if (c == '[') {
                i++;
                List<Object> l = new ArrayList<>();
                space();
                if (peek() == ']') { i++; return l; }
                while (true) {
                    l.add(value());
                    space();
                    if (peek() == ',') { i++; continue; }
                    expect(']');
                    return l;
                }
            }
            if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (start == i) throw new IllegalArgumentException("unexpected character at " + i);
            return Double.valueOf(s.substring(start, i));
        }
        private String string() {
            expect('"');
            StringBuilder b = new StringBuilder();
            while (true) {
                char c = peek();
                i++;
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = peek();
                i++;
                switch (e) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'r' -> b.append('\r');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                    default -> b.append(e);
                }
            }
        }
    }

    // ---------- catalogue ----------

    /** The newest version of every mod in one repository's release list (GitHub API JSON). */
    static Map<String, Available> parseCatalog(String json, String repo) {
        return parseCatalog(json, repo, null);
    }

    /** As above, keeping only the release files that match the source's pattern (null: all). */
    static Map<String, Available> parseCatalog(String json, String repo, Pattern files) {
        Map<String, Available> out = new TreeMap<>();
        for (Object r : Json.array(Json.parse(json))) {
            Map<String, Object> release = Json.object(r);
            if (Boolean.TRUE.equals(release.get("draft"))) continue;
            String page = Json.text(release, "html_url"), released = Json.text(release, "published_at");
            String body = Json.text(release, "body");
            readNames(body);
            java.util.Set<String> ids = new java.util.HashSet<>(); // one mod in the release: its notes are about that mod
            for (Object a : Json.array(release.get("assets"))) {
                Matcher m = ASSET.matcher(String.valueOf(Json.text(Json.object(a), "name")));
                if (m.matches()) ids.add(m.group(1));
            }
            for (Object a : Json.array(release.get("assets"))) {
                Map<String, Object> asset = Json.object(a);
                String name = Json.text(asset, "name"), url = Json.text(asset, "browser_download_url");
                if (name == null || url == null || !url.startsWith("https://")) continue;
                if (files != null && !files.matcher(name).matches()) continue;
                Matcher m = ASSET.matcher(name);
                if (!m.matches()) continue;
                String digest = Json.text(asset, "digest");
                String sha = digest != null && digest.startsWith("sha256:") ? digest.substring(7).toLowerCase(Locale.ROOT) : null;
                String at = Json.text(asset, "created_at");
                if (at == null) at = released;
                Available found = new Available(m.group(1), m.group(2), url, sha, repo, page, at == null ? "" : at, ids.size() == 1 ? body : null);
                merge(out, found);
            }
        }
        return out;
    }

    private static void merge(Map<String, Available> into, Available a) {
        Available have = into.get(a.id());
        if (have == null || PatchbayLauncher.compareVersions(a.version(), have.version()) > 0) into.put(a.id(), a);
    }

    /** Releases fetched per page, and how many pages at most (older mods stay in the catalogue). */
    static final int PAGE = 100, MAX_PAGES = 5;

    /** A repository's releases, page by page, until a page comes back less than full. */
    static List<String> releasePages(String repo, String offline) throws IOException {
        if (offline != null) {
            if (Files.exists(Path.of(offline, repo.replace('/', '_') + ".gone"))) throw new PatchbayLauncher.Gone(repo); // offline test: a deleted repository
            return List.of(Files.readString(Path.of(offline, repo.replace('/', '_') + ".json")));
        }
        List<String> pages = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            String json;
            try {
                json = PatchbayLauncher.httpText("https://api.github.com/repos/" + repo + "/releases?per_page=" + PAGE + "&page=" + page);
            } catch (IOException later) {
                if (page == 1) throw later;
                break; // the newest releases are in hand; the older pages can wait for the next refresh
            }
            pages.add(json);
            if (!(Json.parse(json) instanceof List<?> list) || list.size() < PAGE) break;
        }
        return pages;
    }

    /**
     * The mods a repository still holds: the ids with an <id>/mod.json on its default branch (PUBLISHING
     * rule 3). Null when the repository's files can't be had, or it has no such folder at all: then every mod in its releases counts.
     */
    static Set<String> modFolders(String repo, String offline) {
        try {
            String json;
            if (offline != null) {
                Path fx = Path.of(offline, repo.replace('/', '_') + ".tree.json");
                if (!Files.isRegularFile(fx)) return null;
                json = Files.readString(fx);
            } else {
                json = PatchbayLauncher.httpText("https://api.github.com/repos/" + repo + "/git/trees/HEAD?recursive=1");
            }
            Map<String, Object> root = Json.object(Json.parse(json));
            if (Boolean.TRUE.equals(root.get("truncated"))) return null; // too big to know for sure
            Set<String> out = new HashSet<>();
            for (Object o : Json.array(root.get("tree"))) {
                String path = Json.text(Json.object(o), "path");
                if (path != null && path.endsWith("/mod.json") && path.indexOf('/') == path.length() - "/mod.json".length())
                    out.add(path.substring(0, path.indexOf('/')));
            }
            return out.isEmpty() ? null : out; // keeps its mods' files elsewhere (src/, say): its folders say nothing about what was removed
        } catch (IOException | RuntimeException unknown) {
            return null;
        }
    }

    /**
     * Every mod in the enabled sources' releases; removed gets the ones whose folder is gone from their
     * repository, withdrawn the ones their author withdrew (withdrawn.json) with the reason.
     */
    static Map<String, Available> fetchCatalog(Set<String> removed, Map<String, String> withdrawn) throws IOException {
        Map<String, Available> all = new TreeMap<>();
        IOException failure = null;
        String offline = System.getProperty("launcher.fixtures"); // offline test: <repo name>.json files in this folder
        for (Sources.Source src : Sources.enabled(Sources.MODS)) {
            String repo = src.repo();
            try {
                Set<String> inRepo = modFolders(repo, offline);
                withdrawn.putAll(Sources.withdrawn(repo, "mods"));
                Sources.readLinks(repo);
                for (String json : releasePages(repo, offline))
                    for (Available a : parseCatalog(json, repo, Sources.glob(src.filter())).values()) {
                        if (inRepo != null && !inRepo.contains(a.id())) removed.add(a.id());
                        merge(all, a);
                    }
                Sources.answered(Sources.MODS, repo, null);
            } catch (IOException | RuntimeException ex) {
                failure = ex instanceof IOException io ? io : new IOException(repo + ": " + ex.getMessage());
                Sources.answered(Sources.MODS, repo, failure);
            }
        }
        if (all.isEmpty() && failure != null) throw failure;
        return all;
    }

    // ---------- installed mods ----------

    static Map<String, Object> readManifest(Path modJson) {
        try {
            return Json.object(Json.parse(Files.readString(modJson)));
        } catch (IOException | RuntimeException bad) {
            return null;
        }
    }

    static Map<String, Installed> installed(Path modsDir) {
        Map<String, Installed> out = new TreeMap<>();
        if (modsDir == null || !Files.isDirectory(modsDir)) return out;
        try (Stream<Path> s = Files.list(modsDir)) {
            for (Path dir : s.filter(Files::isDirectory).toList()) {
                if (dir.getFileName().toString().startsWith(".")) continue;
                Map<String, Object> manifest = readManifest(dir.resolve("mod.json"));
                if (manifest == null || !(manifest.get("mod") instanceof Map)) continue;
                Map<String, Object> mod = Json.object(manifest.get("mod"));
                String id = Json.text(mod, "id");
                if (id == null) continue;
                String name = Json.text(mod, "name"), version = Json.text(mod, "version");
                out.put(id, new Installed(id, name == null ? id : name, version == null ? "" : version));
            }
        } catch (IOException ignored) { }
        return out;
    }

    // ---------- install ----------

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) >= 0; ) d.update(buf, 0, n);
            return HexFormat.of().formatHex(d.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Checks a mod ZIP whole before anything is written; the exception's message is the reason it is refused. */
    static Checked check(Path zip, Path modsDir) throws IOException {
        String top = null;
        Set<String> seen = new HashSet<>();
        Map<String, Object> manifest = null;
        try (ZipFile z = new ZipFile(zip.toFile(), StandardCharsets.UTF_8)) {
            for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                ZipEntry entry = all.nextElement();
                String name = entry.getName();
                if (name.isEmpty() || name.startsWith("/") || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0)
                    throw new IOException("unsafe path in the ZIP (" + name + ")");
                String[] parts = name.split("/");
                for (String p : parts)
                    if (p.isEmpty() || p.equals(".") || p.equals("..")) throw new IOException("unsafe path in the ZIP (" + name + ")");
                if (top == null) top = parts[0];
                else if (!top.equals(parts[0])) throw new IOException("the ZIP has more than one top folder (" + top + ", " + parts[0] + ")");
                if (parts.length == 1 && !entry.isDirectory()) throw new IOException("the ZIP has a file outside the mod's folder (" + name + ")");
                if (!seen.add(name.toLowerCase(Locale.ROOT))) throw new IOException("the ZIP has two entries named " + name);
                if (name.equals(top + "/mod.json")) {
                    try (InputStream in = z.getInputStream(entry)) {
                        manifest = Json.object(Json.parse(new String(in.readNBytes(4_000_000), StandardCharsets.UTF_8)));
                    } catch (RuntimeException bad) {
                        throw new IOException("mod.json can't be read (" + bad.getMessage() + ")");
                    }
                }
            }
        } catch (ZipException notZip) {
            throw new IOException("the file isn't a readable ZIP");
        }
        if (top == null) throw new IOException("the ZIP is empty");
        if (top.startsWith(".")) throw new IOException("the mod's folder name starts with a dot");
        if (manifest == null) throw new IOException("there's no mod.json in " + top + "/");
        if (!(manifest.get("mod") instanceof Map)) throw new IOException("mod.json has no mod section");
        Map<String, Object> mod = Json.object(manifest.get("mod"));
        String id = Json.text(mod, "id"), name = Json.text(mod, "name"), version = Json.text(mod, "version");
        if (id == null) throw new IOException("mod.json has no mod.id");
        if (!id.equals(top)) throw new IOException("the folder " + top + " doesn't match the mod ID " + id);
        for (Installed other : installed(modsDir).values()) {
            if (other.id().equals(id) && !Files.isDirectory(modsDir.resolve(id)))
                throw new IOException(id + " is already installed in a folder with another name; remove that folder first");
        }
        return new Checked(zip, id, name == null ? id : name, version == null ? "" : version, manifest);
    }

    /** Unpacks a checked ZIP into a staging folder in mods/ and swaps it in; the old copy returns if the swap fails. */
    static void install(Checked c, Path modsDir) throws IOException {
        Files.createDirectories(modsDir);
        Path staging = Files.createTempDirectory(modsDir, STAGING_PREFIX);
        try {
            long total = 0;
            try (ZipFile z = new ZipFile(c.zip().toFile(), StandardCharsets.UTF_8)) {
                byte[] buf = new byte[1 << 16];
                for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                    ZipEntry entry = all.nextElement();
                    Path out = staging.resolve(entry.getName()).normalize();
                    if (!out.startsWith(staging.resolve(c.id()))) throw new IOException("unsafe path in the ZIP (" + entry.getName() + ")");
                    if (entry.isDirectory()) { Files.createDirectories(out); continue; }
                    Files.createDirectories(out.getParent());
                    try (InputStream in = z.getInputStream(entry); OutputStream o = Files.newOutputStream(out, StandardOpenOption.CREATE_NEW)) {
                        for (int n; (n = in.read(buf)) != -1; ) {
                            total += n;
                            if (total > MAX_UNPACKED) throw new IOException("the ZIP unpacks to more than 2 GB");
                            o.write(buf, 0, n);
                        }
                    }
                }
            }
            Path fresh = staging.resolve(c.id()), target = modsDir.resolve(c.id()), old = staging.resolve("previous");
            if (!Files.isRegularFile(fresh.resolve("mod.json"))) throw new IOException("there's no mod.json in " + c.id() + "/");
            boolean replacing = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
            if (replacing) Files.move(target, old);
            try {
                Files.move(fresh, target);
            } catch (IOException ex) {
                if (replacing) Files.move(old, target);
                throw new IOException(c.name() + " can't be moved into mods (" + ex.getMessage() + ")");
            }
        } finally {
            PatchbayLauncher.deleteTree(staging);
        }
    }

    // ---------- switching off and removing ----------

    /** Patchbay's list of the mods ticked in its window: mod.<id>=true. */
    static Path enabledFile() { return Devices.patchbaySettings().resolve("enabled-mods.properties"); }

    static boolean enabled(String id) {
        return "true".equals(Themes.load(enabledFile()).getProperty("mod." + id));
    }

    /** Ticks or unticks a mod the way Patchbay's own window does; the files stay. Patchbay must be closed. */
    static void setEnabled(String id, boolean on) throws IOException {
        Properties p = Themes.load(enabledFile());
        p.setProperty("mod." + id, Boolean.toString(on));
        Themes.store(enabledFile(), p, "BML enabled mods");
    }

    /**
     * Ticked as Patchbay's own window shows it (its EnabledModStore): the saved tick when there is one, else on,
     * except for a mod not available on the installed Bitwig and for a manifest_version 3 parent, which start off.
     * A mod just installed, with no saved tick, is therefore ON here as it is in Patchbay (enabled() above reads only saved ticks).
     */
    static boolean enabledOrDefault(String id, Map<String, Object> manifest, boolean unavailable) {
        String raw = Themes.load(enabledFile()).getProperty("mod." + id);
        if (raw != null) return Boolean.parseBoolean(raw.strip());
        if (unavailable || manifest == null) return false;
        return !(manifest.get("manifest_version") instanceof Double v && v.intValue() == 3);
    }

    /** The mods set aside with Patchbay's "Disable Mod" (mods.disabled in bml.properties): never ticked, never loaded. */
    static Set<String> disabledInPatchbay() {
        Set<String> out = new TreeSet<>();
        for (String part : Themes.load(Devices.patchbaySettings().resolve("bml.properties")).getProperty("mods.disabled", "").split(","))
            if (!part.isBlank()) out.add(part.strip());
        return out;
    }

    /**
     * Takes ids off Patchbay's Disable Mod list (mods.disabled), as {@link Themes#choose} does for
     * Framework: Themes. Split / trim / drop blanks; remaining ids keep their order, joined without
     * spaces. Does not create {@code bml.properties} or the key when they are missing.
     */
    static void clearDisabled(Collection<String> ids) throws IOException {
        Path file = Devices.patchbaySettings().resolve("bml.properties");
        if (!Files.isRegularFile(file)) return;
        Set<String> drop = new HashSet<>();
        for (String id : ids) if (id != null && !id.isBlank()) drop.add(id.strip());
        if (drop.isEmpty()) return;
        Properties settings = Themes.load(file);
        String raw = settings.getProperty("mods.disabled");
        if (raw == null) return;
        List<String> rest = new ArrayList<>();
        boolean changed = false;
        for (String part : raw.split(",")) {
            if (part.isBlank()) continue;
            String id = part.strip();
            if (drop.contains(id)) changed = true;
            else rest.add(id);
        }
        if (!changed) return;
        settings.setProperty("mods.disabled", String.join(",", rest));
        Themes.store(file, settings, "BML settings");
    }

    /**
     * Status after Switch on: "Switched on: …" only for names that are On after read-back.
     * {@code onNamed} is empty when none stayed On; {@code notOn} is "name: reason" lines.
     */
    static String switchedOnMessage(String onNamed, List<String> notOn) {
        StringBuilder s = new StringBuilder();
        if (onNamed != null && !onNamed.isBlank())
            s.append(PatchbayLauncher.t("Switched on: ")).append(onNamed);
        if (notOn != null && !notOn.isEmpty()) {
            if (s.length() > 0) s.append("  ");
            s.append(PatchbayLauncher.t("Not switched on: ")).append(String.join("; ", notOn));
        }
        return s.toString();
    }

    /** Saves ticks the way Patchbay does before a Load: these mods' ticks set, every other saved tick kept. */
    static void saveTicks(Map<String, Boolean> ticks) throws IOException {
        Properties p = Themes.load(enabledFile());
        for (Map.Entry<String, Boolean> e : new TreeMap<>(ticks).entrySet())
            p.setProperty("mod." + e.getKey(), Boolean.toString(Boolean.TRUE.equals(e.getValue())));
        Themes.store(enabledFile(), p, "BML enabled mod state. New discovered mods default to enabled.");
    }

    /**
     * What Patchbay's window writes before it runs launch-bitwig (BmlService.launch): the ticks, the IDs to load in
     * root/state/launch-enabled-mods.txt (sorted, one per line), and no stale agent session or progress file.
     * Returns the IDs, sorted.
     */
    static List<String> writeLaunchSelection(Path root, Map<String, Boolean> ticks) throws IOException {
        saveTicks(ticks);
        List<String> ids = ticks.entrySet().stream().filter(e -> Boolean.TRUE.equals(e.getValue())).map(Map.Entry::getKey).sorted().toList();
        Path state = root.resolve("state");
        Files.createDirectories(state);
        Files.write(selectionFile(root), ids, StandardCharsets.UTF_8);
        Files.deleteIfExists(root.resolve("loader").resolve("jvmti").resolve("active-session.txt"));
        Files.deleteIfExists(state.resolve("prepare-progress.properties"));
        Files.deleteIfExists(state.resolve("launch-console.log"));
        return ids;
    }

    static Path selectionFile(Path root) { return root.resolve("state").resolve("launch-enabled-mods.txt"); }

    /** Where a mod stands on the user's Bitwig: target is the pack for it (null: Patchbay has no map), info from its manifest. */
    static Compat.Verdict verdict(Compat.Target target, String bitwig, Info info) {
        if (bitwig != null && target == null) return Compat.check(null, bitwig, Platform.suffix(), null, null, null);
        if (info == null) return new Compat.Verdict(Compat.State.UNKNOWN, "");
        return Compat.check(target, bitwig, Platform.suffix(), info.builtFor(), info.builtPlatform(), info.builtArch());
    }

    /**
     * Folder on disk for this mod id: directory named {@code id}, or any mods/ child whose
     * {@code mod.json} id matches (installers normally use the id as the folder name).
     */
    static Path installedFolder(String id, Path modsDir) {
        List<Path> all = installedFolders(id, modsDir);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * Every mods/ child for this id: the directory named {@code id} (when present) and any other
     * folder whose {@code mod.json} id matches. A Bitmod zip + a renamed leftover can leave two.
     */
    static List<Path> installedFolders(String id, Path modsDir) {
        List<Path> out = new ArrayList<>();
        if (modsDir == null || id == null || id.isBlank() || !Files.isDirectory(modsDir)) return out;
        Path modsRoot = modsDir.normalize();
        Path named = modsDir.resolve(id).normalize();
        if (Files.isDirectory(named) && named.startsWith(modsRoot) && !named.equals(modsRoot)) out.add(named);
        try (Stream<Path> s = Files.list(modsDir)) {
            for (Path dir : s.filter(Files::isDirectory).toList()) {
                if (dir.getFileName().toString().startsWith(".")) continue;
                Path norm = dir.normalize();
                if (!norm.startsWith(modsRoot) || norm.equals(modsRoot)) continue;
                if (out.stream().anyMatch(p -> p.equals(norm))) continue;
                Map<String, Object> manifest = readManifest(dir.resolve("mod.json"));
                if (manifest == null || !(manifest.get("mod") instanceof Map)) continue;
                if (id.equals(Json.text(Json.object(manifest.get("mod")), "id"))) out.add(norm);
            }
        } catch (IOException ignored) { }
        return out;
    }

    /**
     * Deletes every folder for this mod id from mods/, its tick from Patchbay's list, and any Bitmod origin.
     * Succeeds only when no matching folder and no {@code bitmod-sources} entry remain (atomic vs UI success).
     * On failure the message names the path that could not be removed. Patchbay must be closed.
     */
    static void uninstall(String id, Path modsDir) throws IOException {
        if (modsDir == null) throw new IOException("no mods folder");
        Path modsRoot = modsDir.normalize();
        Path byId = modsDir.resolve(id).normalize();
        if (!byId.startsWith(modsRoot) || byId.equals(modsRoot)) throw new IOException("unsafe mod ID: " + id);
        List<Path> folders = installedFolders(id, modsDir);
        if (folders.isEmpty() && Files.exists(byId, LinkOption.NOFOLLOW_LINKS)) folders = List.of(byId);
        for (Path folder : folders) {
            if (!folder.startsWith(modsRoot) || folder.equals(modsRoot))
                throw new IOException("unsafe mod folder: " + folder);
            try {
                PatchbayLauncher.deleteTree(folder);
            } catch (IOException ex) {
                throw new IOException("could not remove mod folder: " + folder
                    + (ex.getMessage() == null || ex.getMessage().isBlank() ? "" : " (" + ex.getMessage() + ")"), ex);
            }
            if (Files.exists(folder, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("could not remove mod folder: " + folder);
        }
        Properties p = Themes.load(enabledFile());
        if (p.remove("mod." + id) != null) Themes.store(enabledFile(), p, "BML enabled mods");
        // Drop in-memory Bitmod cache while origin is still readable, then clear the file entry
        String slug = null;
        BitmodSources.Entry origin = BitmodSources.get(id);
        if (origin != null) slug = origin.slug();
        BitmodUpdates.forgetMod(id, slug);
        BitmodSources.forget(id);
        // Atomic vs "Uninstalled: …": never return while a folder or Bitmod origin remains
        List<Path> left = installedFolders(id, modsDir);
        if (!left.isEmpty() || Files.exists(byId, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("could not remove mod folder: " + (left.isEmpty() ? byId : left.get(0)));
        if (BitmodSources.has(id))
            throw new IOException("could not clear Bitmod origin: " + id);
    }

    /** The switched-on mods on disk that need this one: they stop working without it. */
    static List<String> neededBy(String id, Path modsDir) {
        List<String> out = new ArrayList<>();
        Set<String> aside = disabledInPatchbay();
        for (Installed other : installed(modsDir).values()) {
            if (other.id().equals(id) || aside.contains(other.id())) continue;
            Map<String, Object> manifest = readManifest(modsDir.resolve(other.id()).resolve("mod.json"));
            if (!enabledOrDefault(other.id(), manifest, false)) continue;
            if (manifest != null && requirements(manifest).stream().anyMatch(q -> q.id().equals(id))) out.add(other.name());
        }
        return out;
    }

    record Requirement(String id, String minVersion) { }

    static List<Requirement> requirements(Map<String, Object> manifest) {
        List<Requirement> out = new ArrayList<>();
        for (Object r : Json.array(manifest.get("requires"))) {
            if (!(r instanceof Map)) continue;
            Map<String, Object> req = Json.object(r);
            String id = Json.text(req, "id");
            if (id != null) out.add(new Requirement(id, Json.text(req, "min_version")));
        }
        return out;
    }

    /** Where a mod ZIP comes from: the network in the app, a local folder in the offline test. */
    interface Fetcher { void fetch(Available a, Path target) throws IOException; }

    /**
     * Installs the picked mods and the mods they need that the catalogue has. Returns notes for
     * the user: needed mods that are neither installed nor in the catalogue.
     */
    static List<String> installAll(List<Available> picks, Map<String, Available> catalog, Path modsDir,
                                   Path downloads, Fetcher fetcher, Consumer<String> status) throws IOException {
        Deque<Available> queue = new ArrayDeque<>(picks);
        Set<String> done = new HashSet<>();
        List<String> notes = new ArrayList<>();
        Files.createDirectories(downloads);
        while (!queue.isEmpty()) {
            Available a = queue.poll();
            if (!done.add(a.id())) continue;
            status.accept(a.id() + " " + a.version());
            Path zip = downloads.resolve(a.id() + "-" + a.version() + ".zip");
            try {
                fetcher.fetch(a, zip);
                if (a.sha256() != null) {
                    String actual = sha256(zip);
                    if (!actual.equals(a.sha256()))
                        throw new IOException(a.id() + ": " + PatchbayLauncher.t("the SHA-256 doesn't match, the file was refused."));
                }
                Checked c = check(zip, modsDir);
                if (!c.id().equals(a.id())) throw new IOException(a.id() + ": the ZIP holds another mod (" + c.id() + ")");
                install(c, modsDir);
                Map<String, Installed> have = installed(modsDir);
                for (Requirement r : requirements(c.manifest())) {
                    Installed got = have.get(r.id());
                    boolean enough = got != null && (r.minVersion() == null || got.version().isEmpty()
                        || PatchbayLauncher.compareVersions(got.version(), r.minVersion()) >= 0);
                    if (enough || done.contains(r.id())) continue;
                    Available dep = catalog.get(r.id());
                    if (dep != null) queue.add(dep);
                    else notes.add(I18n.needs(c.name(), r.id(), r.minVersion(), got == null ? null : got.version()));
                }
            } finally {
                Files.deleteIfExists(zip);
            }
        }
        return notes;
    }

    // ---------- the section ----------

    static final class Panel extends JPanel {
        private record Row(String id, String name, String installed, Available available, int rank) { }

        /** Every catalogue row; rows holds the ones the Show filter lets through, in display order. */
        private final List<Row> all = new ArrayList<>();
        private final List<Row> rows = new ArrayList<>();
        /** IDs of the mods marked with a star. */
        private final Set<String> favourites = SidePanel.favourites("favouriteMods");
        private final SidePanel side = new SidePanel("modsSide", key -> refilter());
        /** My gear (false): only the installed mods. Browse (true): every mod. */
        private boolean browse;
        /** Show: 0 all, 1 works on my Bitwig, 2 installed, 3 updates, 4 not available, 5 gone from their repository. */
        private final JComboBox<String> showBox = new JComboBox<>();
        /** Sort: 0 by status (updates, installed, new), 1 by category then name, 2 newest version first. */
        private final JComboBox<String> sortBox = new JComboBox<>();
        /** Author: the account a mod's source belongs to (issue #6). */
        private final Theme.AuthorBox authorBox = new Theme.AuthorBox("modsAuthor", this::refilter);
        /** ON / OFF under the list: only the switched-on or the switched-off mods. */
        private final Theme.OnOff onOff = new Theme.OnOff("modsOnOff", this::refilter);
        private final Theme.HintField searchField = new Theme.HintField(PatchbayLauncher.t("Search"));

        /** Cmd+F / Ctrl+F: to the search field, its text selected to type over. */
        void focusSearch() {
            searchField.requestFocusInWindow();
            searchField.selectAll();
        }
        /** "Update available" above the list; a click shows only the mods with updates. */
        private final Theme.UpdateBar updateBar = new Theme.UpdateBar(() -> {
            if (showChoice() != SHOW_UPDATES) beforeUpdates = showChoice();
            showChoice(SHOW_UPDATES);
        });
        /** Show choices by a fixed code, kept in the settings, so a choice added to the list doesn't change a remembered one. */
        private static final int SHOW_ALL = 0, SHOW_COMPATIBLE = 1, SHOW_INSTALLED = 2, SHOW_UPDATES = 3, SHOW_INCOMPATIBLE = 4,
            SHOW_GONE = 5, SHOW_OUTSIDE = 6;
        /** Codes 7 and 8 were Show → Switched on / Switched off; now the ON and OFF keys. */
        private static final int SHOWN_ON_BEFORE = 7, SHOWN_OFF_BEFORE = 8;
        /** The codes in the order the list shows them. */
        private static final int[] SHOW_ORDER = { SHOW_ALL, SHOW_COMPATIBLE, SHOW_INSTALLED, SHOW_UPDATES,
            SHOW_INCOMPATIBLE, SHOW_GONE, SHOW_OUTSIDE };

        private int showChoice() {
            int i = showBox.getSelectedIndex();
            return i < 0 ? SHOW_ALL : SHOW_ORDER[i];
        }

        private void showChoice(int code) {
            for (int i = 0; i < SHOW_ORDER.length; i++) if (SHOW_ORDER[i] == code) showBox.setSelectedIndex(i);
        }
        /** The Show choice to go back to when Updates has nothing left; All unless the update bar was clicked from another. */
        private int beforeUpdates;
        /** After a Bitmod install link: select this mod id on the next rebuild/refilter. */
        private String revealId;
        /** The Bitwig version when it can't be read from the system: chosen from the versions Patchbay has maps for. */
        private final JComboBox<String> bitwigBox = new JComboBox<>();
        private final JLabel bitwigLabel = Theme.label(PatchbayLauncher.t("Your Bitwig:"), Theme.text(13f), Theme.MUTED);
        /** Shown with the Bitwig box, which appears when the Bitwig isn't found: points to where it is installed. */
        private final JButton chooseBitwig = Theme.button(PatchbayLauncher.t("Choose Bitwig…"), "secondary");
        private String detectedBitwig;
        private boolean detecting = true, filling;
        private Compat.Target target;
        private final javax.swing.Timer refilterSoon = new javax.swing.Timer(250, e -> refilter());
        /** IDs of the ticked rows: ones to install or update, and installed ones to switch off or uninstall. */
        private final Set<String> checked = new HashSet<>();
        private final AbstractTableModel model = new AbstractTableModel() {
            private final String[] columns = {
                "", "", PatchbayLauncher.t("Category"), "Mod", PatchbayLauncher.t("Installed"),
                PatchbayLauncher.t("Available"), PatchbayLauncher.t("Status") };
            @Override public int getRowCount() { return rows.size(); }
            @Override public int getColumnCount() { return columns.length; }
            @Override public String getColumnName(int c) { return columns[c]; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int r, int c) { return c == 0 && !busy && tickable(rows.get(r)); }
            @Override public void setValueAt(Object v, int r, int c) {
                if (c != 0) return;
                if (Boolean.TRUE.equals(v)) checked.add(rows.get(r).id()); else checked.remove(rows.get(r).id());
                fireTableCellUpdated(r, c);
                refreshButtons();
            }
            @Override public Object getValueAt(int r, int c) {
                Row row = rows.get(r);
                return switch (c) {
                    case 0 -> checked.contains(row.id());
                    case 1 -> favourites.contains(row.id());
                    case 2 -> (unavailable(row) ? "~" : "") + Categories.of(nameOf(row));
                    case 3 -> (unavailable(row) ? "~" : "") + withoutCategory(nameOf(row));
                    case 4 -> row.installed() == null ? "–" : row.installed();
                    case 5 -> row.available() == null ? "" : row.available().version();
                    default -> withdrawn.containsKey(row.id()) && row.installed() != null ? "withdrawn|" + PatchbayLauncher.t("withdrawn")
                        : removed.contains(row.id()) && row.installed() != null ? "removed|" + PatchbayLauncher.t("removed")
                        : row.installed() != null && asideInPatchbay.contains(row.id()) ? "off|" + PatchbayLauncher.t("Disabled in Patchbay")
                        : row.available() == null && partOfPatchbay(row) ? "bundled|" + PatchbayLauncher.t("from Patchbay")
                        : row.available() == null && fromBitmod(row) ? "bitmod|" + PatchbayLauncher.t("Bitmod")
                        : outside(row) ? "outside|" + PatchbayLauncher.t("not in sources")
                        : unavailable(row) ? "off|" + PatchbayLauncher.t("incompatible") : switch (row.rank()) {
                        case 0 -> "update|" + PatchbayLauncher.t("update") + (fromBitmod(row) ? " · " + PatchbayLauncher.t("Bitmod") : "");
                        case 1 -> (switchedOn.contains(row.id()) ? "installed|" + PatchbayLauncher.t("on")
                            : "off|" + PatchbayLauncher.t("off")) + (fromBitmod(row) ? " · " + PatchbayLauncher.t("Bitmod") : "");
                        default -> browse ? "new|" + PatchbayLauncher.t("get") : "new|" + PatchbayLauncher.t("new");
                    };
                };
            }
        };
        /** IDs of the mods ticked in Patchbay's window, read again with the mods on disk. */
        private final Set<String> switchedOn = new HashSet<>();
        /** IDs set aside with Patchbay's "Disable Mod" (mods.disabled), read again with the mods on disk. */
        private Set<String> asideInPatchbay = Set.of();
        /** Sorted by category, a line over the first mod of each category, so the categories read as groups. */
        private final JTable table = new JTable(model) {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (sortBox.getSelectedIndex() != 1) return;
                Rectangle clip = g.getClipBounds();
                g.setColor(Theme.LINE);
                for (int r = Math.max(1, rowAtPoint(new Point(0, clip.y))); r < rows.size() && r < getRowCount(); r++) {
                    Rectangle cell = getCellRect(r, 0, true);
                    if (cell.y > clip.y + clip.height) break;
                    if (!Categories.of(nameOf(rows.get(r))).equals(Categories.of(nameOf(rows.get(r - 1))))) g.fillRect(0, cell.y, getWidth(), 1);
                }
            }
        };

        /** The counts over the list (Bitwig, compatible, installed, updates), shown beside the tabs above the page. */
        /** Each time the list changes: how many mods it shows (the count on the Mods tab). */
        void countTo(java.util.function.IntConsumer shown) { model.addTableModelListener(e -> shown.accept(model.getRowCount())); }
        private final JPanel details = new Theme.Card(new BorderLayout(), Theme.FRAME);
        /** Under the details, in line with the actions under the list: the pages of the item shown (release, project). */
        private final JPanel pages = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));

        private final JButton installButton = Theme.button(" ", "primary");
        private final JButton switchButton = Theme.button(PatchbayLauncher.t("Switch off"), "secondary");
        private final JButton removeButton = Theme.button(PatchbayLauncher.t("Uninstall"), "danger");
        private final JButton checkAllButton = Theme.button(" ", "secondary");
        private final JButton updateAllButton = Theme.button(" ", "secondary");
        private final JButton refreshButton = Theme.button(PatchbayLauncher.t("Refresh"), "secondary");
        private final JLabel status = Theme.label(" ", Theme.text(12f), Theme.MUTED);

        /** What the panel is doing or has done, shown on the bottom bar while the panel is. */
        JLabel status() { return status; }
        /** The progress bar under the keys under the list. */
        private final Theme.Progress progress = new Theme.Progress();
        private final Consumer<Integer> updatesFound;
        /** Manifest details by mod ID, filled in the background after the list is shown. */
        private final Map<String, Info> infos = new java.util.concurrent.ConcurrentHashMap<>();
        /** Name and version of the mods on disk, frameworks included, for the "Needs" list. */
        private final Map<String, Installed> onDisk = new HashMap<>();
        private Map<String, Available> catalog = Map.of();
        /**
         * Mods whose folder is gone from their repository, and mods their author withdrew (id to reason): not
         * offered any more, even if an old release still has the ZIP; one that is installed stays in the list,
         * marked, with no update.
         */
        private Set<String> removed = Set.of();
        private Map<String, String> withdrawn = Map.of();
        private boolean busy, notified, reloadAgain;
        private int infoRun;

        private String nameOf(Row row) {
            Info info = infos.get(row.id());
            if (info != null && info.name() != null) return info.name();
            String listed = NAMES.get(row.id());
            return listed != null ? listed : row.name();
        }

        /** The account the mod's source belongs to; "" for a mod no source offers. */
        private static String ownerOf(Row row) { return row.available() == null ? "" : Theme.owner(row.available().repo()); }

        /** The author for the Author filter: from the mod's manifest, else (until it is read, or without one) the source's account. */
        private String authorOrOwner(Row row) {
            String a = authorOf(row);
            return a.isBlank() ? ownerOf(row) : a.strip();
        }

        /** The author from the mod's manifest, or "" until it has been read. */
        private String authorOf(Row row) {
            Info info = infos.get(row.id());
            return info == null || info.author() == null ? "" : info.author();
        }

        // ---- Explore (Zacchino version): what the front page reads from this list ----
        /** One mod as Explore shows it. */
        record Brief(String id, String name, String author, String version, String description, String category, boolean installed, boolean update) { }
        private final List<Runnable> changed = new ArrayList<>();
        /** Runs after each change of the list or of what is known about a mod. */
        void onChange(Runnable r) { changed.add(r); }
        /** The mod with this id as the list knows it now; null when no source offers it and it isn't installed. */
        Brief brief(String id) {
            for (Row r : all) if (r.id().equals(id)) return briefOf(r);
            return null;
        }
        /** Every mod on the list, installed or not. */
        List<Brief> briefs() { return all.stream().map(this::briefOf).toList(); }
        private Brief briefOf(Row r) {
            Info info = infos.get(r.id());
            String name = nameOf(r);
            String version = r.available() != null ? r.available().version() : r.installed();
            return new Brief(r.id(), name, authorOrOwner(r), version == null ? "" : version,
                info == null || info.description() == null ? "" : info.description(), Categories.of(name), r.installed() != null, r.rank() == 0);
        }
        /** Explore's search: the words go into this list's Search field. */
        void search(String words) {
            if (!searchField.getText().equals(words)) searchField.setText(words);
            searchField.requestFocusInWindow();
            searchField.setCaretPosition(words.length());
        }
        /** Explore opens a mod: the list (in Browse) selects it. */
        void reveal(String id) {
            revealId = id;
            if (!searchField.getText().isEmpty()) searchField.setText("");
            refilter();
            revealId = null;
        }

        /** updatesFound gets the number of installed mods with a newer version each time the list is rebuilt. */
        Panel(Consumer<Integer> updatesFound) {
            super(new BorderLayout());
            this.updatesFound = updatesFound;
            Theme.styleTable(table);
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.getColumnModel().getColumn(0).setMinWidth(40);
            table.getColumnModel().getColumn(0).setMaxWidth(40);
            table.getColumnModel().getColumn(1).setMinWidth(30);
            table.getColumnModel().getColumn(1).setMaxWidth(30);
            table.getColumnModel().getColumn(1).setCellRenderer(Theme.starCells());
            Theme.typeColumn(table.getColumnModel().getColumn(2), Categories::colour);
            table.getColumnModel().getColumn(3).setPreferredWidth(260);
            table.getColumnModel().getColumn(3).setCellRenderer(Theme.nameCells());
            table.getColumnModel().getColumn(4).setCellRenderer(Theme.monoCells(Theme.MUTED));
            table.getColumnModel().getColumn(5).setCellRenderer(Theme.monoCells(Theme.SOFT));
            table.getColumnModel().getColumn(6).setCellRenderer(Theme.pillCells());
            table.getColumnModel().moveColumn(3, 2); // the name first, then its category
            Theme.fitColumns(table, 150, 3, 4, 5); // category and versions as wide as they need: the names get the rest
            Theme.keepNames(table, 2, 170, 4, 5); // a narrow window: the versions give way to the names (the details show them)
            table.getColumnModel().getColumn(6).setMinWidth(104); // a mark and "update"; a longer state ("not in sources" / "Bitmod") ends in "…"
            table.getColumnModel().getColumn(6).setMaxWidth(128);
            SidePanel.starClicks(table, 1, r -> rows.get(r).id(), favourites, "favouriteMods", this::refilter);
            // Status › Bitmod: hand + tooltip; click opens the mod page on bitmod.app only
            table.addMouseMotionListener(new MouseMotionAdapter() {
                @Override public void mouseMoved(MouseEvent e) {
                    int r = table.rowAtPoint(e.getPoint()), c = table.columnAtPoint(e.getPoint());
                    boolean bitmodStatus = r >= 0 && c >= 0
                        && table.convertColumnIndexToModel(c) == 6
                        && fromBitmod(rows.get(table.convertRowIndexToModel(r)));
                    table.setCursor(bitmodStatus
                        ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                        : Cursor.getDefaultCursor());
                    if (bitmodStatus) table.setToolTipText(PatchbayLauncher.t("Open on Bitmod"));
                    else table.setToolTipText(null);
                }
            });
            table.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    int r = table.rowAtPoint(e.getPoint()), c = table.columnAtPoint(e.getPoint());
                    if (r < 0 || c < 0 || table.convertColumnIndexToModel(c) != 6) return;
                    Row row = rows.get(table.convertRowIndexToModel(r));
                    if (!fromBitmod(row)) return;
                    BitmodOpen.openForMod(SwingUtilities.getWindowAncestor(Panel.this), row.id());
                }
                @Override public void mouseExited(MouseEvent e) {
                    table.setCursor(Cursor.getDefaultCursor());
                }
            });
            table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showSelected(); });

            details.setBorder(new EmptyBorder(18, 18, 18, 18));

            refilterSoon.setRepeats(false);
            for (String o : new String[] { PatchbayLauncher.t("All"), PatchbayLauncher.t("Compatible"),
                    PatchbayLauncher.t("Installed"), PatchbayLauncher.t("Updates"),
                    PatchbayLauncher.t("Incompatible"), PatchbayLauncher.t("Removed from repo"),
                    PatchbayLauncher.t("Not in sources") })
                showBox.addItem(o);
            try {
                int saved = Integer.parseInt(String.valueOf(I18n.setting("modsShow")));
                if (saved == SHOWN_ON_BEFORE || saved == SHOWN_OFF_BEFORE) { // the old Show → Switched on / off becomes All with ON / OFF
                    onOff.set(saved == SHOWN_ON_BEFORE, saved == SHOWN_OFF_BEFORE);
                    saved = SHOW_ALL;
                    I18n.remember("modsShow", String.valueOf(SHOW_ALL));
                }
                showChoice(saved);
            } catch (RuntimeException none) { showChoice(SHOW_COMPATIBLE); } // first time: only the mods that can run
            if (showBox.getSelectedIndex() < 0) showChoice(SHOW_COMPATIBLE);
            showBox.addActionListener(e -> { if (!filling) { I18n.remember(showKey(), String.valueOf(showChoice())); refilter(); } });
            showBox.setPreferredSize(new Dimension(140, 32));
            for (String o : new String[] { PatchbayLauncher.t("Status"), PatchbayLauncher.t("Category"), PatchbayLauncher.t("Newest") })
                sortBox.addItem(o);
            try { sortBox.setSelectedIndex(Integer.parseInt(String.valueOf(I18n.setting("modsSort")))); } catch (RuntimeException none) { sortBox.setSelectedIndex(0); }
            sortBox.addActionListener(e -> { I18n.remember("modsSort", String.valueOf(sortBox.getSelectedIndex())); refilter(); });
            sortBox.setPreferredSize(new Dimension(120, 32));
            bitwigBox.setPreferredSize(new Dimension(120, 32));
            bitwigBox.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Your Bitwig"));
            bitwigBox.addActionListener(e -> {
                if (filling || bitwigBox.getSelectedIndex() < 0) return;
                I18n.remember("modsBitwig", bitwigBox.getSelectedIndex() == 0 ? "" : String.valueOf(bitwigBox.getSelectedItem()));
                rebuild();
            });
            bitwigLabel.setVisible(false);
            bitwigBox.setVisible(false);
            chooseBitwig.setVisible(false);
            chooseBitwig.addActionListener(e -> BitwigChoice.dialog(SwingUtilities.getWindowAncestor(this), PatchbayLauncher::bitwigPlaceChanged));
            showBox.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Show"));
            showBox.setToolTipText(PatchbayLauncher.t("Show"));
            sortBox.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Sort"));
            sortBox.setToolTipText(PatchbayLauncher.t("Sort"));
            searchField.setPreferredSize(new Dimension(140, 32));
            searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
            });
            JComponent tools = SidePanel.over(side, Theme.labelled(PatchbayLauncher.t("Show"), showBox), Theme.toolbar(8, authorBox, sortBox, searchField), true);
            JComponent body = Theme.split(tools, checkAllButton, SidePanel.beside(side, Theme.framed(table, onOff.link())), Theme.row(8, bitwigLabel, bitwigBox, chooseBitwig), refreshButton, details,
                null, Theme.row(8, switchButton, removeButton, updateAllButton, installButton), pages,
                onOff.keys(), progress); // ON / OFF under the categories; the connection is on the bottom bar
            add(Theme.listPage(PatchbayLauncher.t("Mods"), updateBar, body, null, null), BorderLayout.CENTER);

            installButton.addActionListener(e -> installRows(checkedRows().stream().filter(this::installable).toList()));
            switchButton.addActionListener(e -> {
                List<Row> mine = checkedRows().stream().filter(r -> r.installed() != null).toList();
                switchMods(mine, mine.stream().noneMatch(r -> switchedOn.contains(r.id())));
            });
            removeButton.addActionListener(e -> uninstallMods(checkedRows().stream().filter(r -> r.installed() != null).toList()));
            checkAllButton.addActionListener(e -> checkAll());
            updateAllButton.addActionListener(e -> installRows(all.stream().filter(r -> r.rank() == 0 && !unavailable(r)).toList()));
            refreshButton.addActionListener(e -> { PatchbayLauncher.askAgain(); reload(); });
            showSelected();
            refreshButtons();
        }

        /** My gear (false) or Browse (true); see browse. */
        void browseMode(boolean on) {
            if (on == browse) return;
            browse = on;
            onOff.browse(on);
            boolean was = filling;
            filling = true; // each tab keeps its own Show, so Installed chosen in My gear doesn't empty Browse
            try { showChoice(Integer.parseInt(String.valueOf(I18n.setting(showKey())))); } catch (RuntimeException none) { showChoice(SHOW_COMPATIBLE); }
            if (showBox.getSelectedIndex() < 0) showChoice(SHOW_COMPATIBLE);
            filling = was;
            refilter();
        }

        /** Where the Show choice is kept: one for My gear, one for Browse. */
        private String showKey() { return browse ? "modsShowBrowse" : "modsShow"; }

        /** The link under the list in My gear opens this: the mods in Browse. */
        void browseLink(Runnable open) { onOff.toBrowse(open); }

        private Path modsDir() {
            String v = PatchbayLauncher.currentVersion();
            return v == null ? null : PatchbayLauncher.folderOf(v).resolve("mods");
        }

        private String bundledFor;
        private Set<String> bundledIds = Set.of();

        /** The mod came with the Patchbay in use: other mods, devices and themes need it. */
        private boolean partOfPatchbay(Row row) {
            String v = PatchbayLauncher.currentVersion();
            if (v == null) return false;
            if (!v.equals(bundledFor)) {
                bundledIds = bundled(PatchbayLauncher.folderOf(v));
                bundledFor = v;
            }
            return bundledIds.contains(row.id());
        }

        /** A warning that some of the chosen mods are part of Patchbay, or "". */
        private String patchbayWarning(List<Row> chosen) {
            List<String> parts = chosen.stream().filter(this::partOfPatchbay).map(this::nameOf).toList();
            if (parts.isEmpty()) return "";
            return PatchbayLauncher.t("Careful, part of Patchbay: ") + shortList(parts) + "\n"
                + PatchbayLauncher.t("They came with Patchbay and other mods, devices and themes need them. Without them those may stop working. You can bring them back in the Patchbay tab (Restore Patchbay's mods).") + "\n\n";
        }

        /** Every ticked mod, also those another category, Show or Search hides: ticks add up across them. */
        private List<Row> checkedRows() {
            return all.stream().filter(r -> checked.contains(r.id())).toList();
        }

        /**
         * Rows Tick all ticks: the ones that can be installed or updated; when the list shown has none (Not in sources,
         * Removed from repo, Installed with nothing to update), every installed one but those that are part of Patchbay,
         * to switch off or uninstall them together.
         */
        private List<Row> checkable() {
            List<Row> install = rows.stream().filter(this::installable).toList();
            return install.isEmpty() ? rows.stream().filter(r -> tickable(r) && !partOfPatchbay(r)).toList() : install;
        }

        private boolean installable(Row r) { return r.rank() != 1 && r.available() != null && !unavailable(r); }

        /** A row can be ticked to install or update it, or, when installed, to switch it off or uninstall it. */
        private boolean tickable(Row r) { return installable(r) || r.installed() != null; }

        // ---------- compatibility with the user's Bitwig ----------

        /** The Bitwig the list is checked against: read from the system, else the one chosen in the list. */
        private String bitwig() {
            if (detectedBitwig != null) return detectedBitwig;
            Object chosen = I18n.setting("modsBitwig");
            return chosen == null || String.valueOf(chosen).isBlank() ? null : String.valueOf(chosen);
        }

        private Compat.Verdict verdict(Row row) {
            return Mods.verdict(target, bitwig(), infos.get(row.id()));
        }

        /** Gone from its repository: removed, or withdrawn by its author. */
        private boolean gone(Row row) {
            return removed.contains(row.id()) || withdrawn.containsKey(row.id());
        }

        /**
         * Once per mod: installed and switched-on mods their author withdrew are offered to be switched off
         * (with the reason); installed mods removed from their repository get one notice.
         */
        private void askAboutGone() {
            Set<String> asked = new HashSet<>(List.of(String.valueOf(I18n.setting("modsGoneSeen")).split(",")));
            List<Row> pulled = all.stream().filter(r -> r.installed() != null && withdrawn.containsKey(r.id()) && switchedOn.contains(r.id()) && !asked.contains(r.id())).toList();
            List<Row> fresh = all.stream().filter(r -> r.installed() != null && removed.contains(r.id()) && !withdrawn.containsKey(r.id()) && !asked.contains(r.id())).toList();
            if (pulled.isEmpty() && fresh.isEmpty()) return;
            for (Row r : pulled) asked.add(r.id());
            for (Row r : fresh) asked.add(r.id());
            asked.remove("null");
            I18n.remember("modsGoneSeen", String.join(",", asked));
            if (!fresh.isEmpty()) {
                String text = PatchbayLauncher.t("Removed from their repository (still work, no updates): ") + named(fresh);
                status.setText(text);
                PatchbayLauncher.notifyUser(text);
            }
            if (pulled.isEmpty()) return;
            StringBuilder why = new StringBuilder();
            for (Row r : pulled) why.append("\n• ").append(withoutCategory(nameOf(r))).append(withdrawn.get(r.id()).isEmpty() ? "" : ": " + withdrawn.get(r.id()));
            Object[] choice = { PatchbayLauncher.t("Switch off"), PatchbayLauncher.t("Keep") };
            int pick = JOptionPane.showOptionDialog(this, Theme.message(PatchbayLauncher.t("The author withdrew because of problems:") + why
                    + "\n\n" + PatchbayLauncher.t("Switch off now? The files stay on disk; you can switch them on or uninstall them later.")),
                "Patchbay Launcher", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, choice, choice[0]);
            if (pick == 0) switchMods(pulled, false);
        }

        private boolean unavailable(Row row) {
            return verdict(row).state() == Compat.State.UNAVAILABLE;
        }

        /** Ticks every row checkable() gives; unticks them when they are all ticked. Ticks in other categories stay. */
        private void checkAll() {
            List<Row> tickable = checkable();
            boolean allTicked = !tickable.isEmpty() && tickable.stream().allMatch(r -> checked.contains(r.id()));
            for (Row r : tickable) if (allTicked) checked.remove(r.id()); else checked.add(r.id());
            model.fireTableDataChanged();
            refreshButtons();
        }

        private static JLabel left(JLabel l) {
            l.setAlignmentX(LEFT_ALIGNMENT);
            return l;
        }

        /** Mods' pictures read so far, by "repo id"; kept for the whole run, so a new tab (another language) has them too. */
        private static final Map<String, java.awt.image.BufferedImage> pictures = new java.util.concurrent.ConcurrentHashMap<>();

        /** A mod's picture from its folder in the repository (raw files don't count against GitHub's limit); null without one. */
        private static java.awt.image.BufferedImage modPicture(String repo, String id, String path) {
            try {
                java.awt.image.BufferedImage img;
                String offline = System.getProperty("launcher.fixtures");
                if (offline != null) {
                    Path f = Path.of(offline, "modpictures", id, path);
                    if (!Files.isRegularFile(f)) return null;
                    img = javax.imageio.ImageIO.read(f.toFile());
                } else {
                    Path temp = Files.createTempFile("patchbay-mod-picture", ".img");
                    try {
                        PatchbayLauncher.download(Devices.rawUrl(repo, id + "/" + path), temp, null);
                        img = javax.imageio.ImageIO.read(temp.toFile());
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                }
                return img == null ? null : Theme.shrink(img, 640);
            } catch (IOException | RuntimeException none) {
                return null; // no picture (404) or not an image
            }
        }

        /** The side card: what the selected mod is, who wrote it, what it needs. */
        private void showSelected() {
            details.removeAll();
            pages.removeAll();
            pages.setOpaque(false);
            pages.revalidate();
            pages.repaint();
            JPanel col = new Theme.Column();
            int r = table.getSelectedRow();
            if (r < 0 || r >= rows.size()) {
                col.add(left(Theme.wrapped(PatchbayLauncher.t("Click a mod in the list to see what it does and needs."), 190, Theme.MUTED, 13f)));
                details.add(col, BorderLayout.NORTH);
                details.revalidate();
                details.repaint();
                return;
            }
            Row row = rows.get(r);
            Info info = infos.get(row.id());
            String name = withoutCategory(nameOf(row));
            String part = Categories.of(nameOf(row));
            // the top, as the design has it: category, name, versions, what you can do with this mod, what's new, compatibility
            col.add(left(Theme.label(part, Theme.text(13f), Categories.colour(part))));
            col.add(Box.createVerticalStrut(4));
            col.add(left(Theme.wrapped(name, 190, Theme.TEXT, 20f)));
            ((JLabel) col.getComponent(col.getComponentCount() - 1)).setFont(Theme.bold(20f));
            String have = row.installed(), offered = row.available() == null ? null : row.available().version();
            boolean newer = have != null && offered != null && row.rank() == 0 && !unavailable(row);
            String versions = newer ? have + " → <font color='" + Theme.hex(Theme.ACCENT_TEXT) + "'>" + offered + "</font>" : have != null ? have : offered;
            if (versions != null) {
                col.add(Box.createVerticalStrut(4));
                col.add(left(Theme.label("<html>" + versions + "</html>", Theme.mono(12f), Theme.SOFT)));
            }
            JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            actions.setOpaque(false);
            boolean ready = !busy && modsDir() != null;
            if (newer || (have == null && installable(row))) {
                JButton get = Theme.button(newer ? PatchbayLauncher.t("Update to ") + offered : PatchbayLauncher.t("Install"), "primary");
                get.setEnabled(ready);
                get.addActionListener(e -> installRows(List.of(row)));
                actions.add(get);
            }
            if (have != null) {
                boolean on = switchedOn.contains(row.id());
                JButton flip = Theme.button(on ? PatchbayLauncher.t("Switch off") : PatchbayLauncher.t("Switch on"), "secondary");
                flip.setEnabled(ready);
                flip.addActionListener(e -> switchMods(List.of(row), !on));
                if (actions.getComponentCount() > 0) actions.add(Box.createHorizontalStrut(8));
                actions.add(flip);
            }
            if (actions.getComponentCount() > 0) {
                col.add(Box.createVerticalStrut(12));
                actions.setAlignmentX(LEFT_ALIGNMENT);
                actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, actions.getPreferredSize().height));
                col.add(actions);
            }
            JComponent notes = row.available() == null ? null : Theme.releaseNotes(row.available().notes());
            if (notes != null) { // what the offered version brings, before it is installed
                col.add(Box.createVerticalStrut(12));
                col.add(Theme.hairline());
                col.add(Box.createVerticalStrut(12));
                col.add(left(Theme.label(PatchbayLauncher.t("What's new in ").toUpperCase(Locale.ROOT) + offered, Theme.mono(10.5f), Theme.MUTED)));
                col.add(Box.createVerticalStrut(6));
                col.add(notes);
            }
            col.add(Box.createVerticalStrut(12));
            if (row.installed() != null && row.available() == null && partOfPatchbay(row)) {
                col.add(Theme.bundledNote(166));
                col.add(Box.createVerticalStrut(12));
            } else if (row.installed() != null && row.available() == null && fromBitmod(row)) {
                col.add(Theme.bitmodNote(166, BitmodSources.get(row.id())));
                col.add(Box.createVerticalStrut(12));
            } else if (row.installed() != null && row.available() != null && fromBitmod(row)) {
                col.add(Theme.alsoOnBitmodNote(166, BitmodSources.get(row.id())));
                col.add(Box.createVerticalStrut(12));
            } else if (row.installed() != null && outside(row)) {
                col.add(Theme.outsideNote(166));
                col.add(Box.createVerticalStrut(12));
            } else if (row.installed() != null && gone(row)) {
                col.add(Theme.goneNote(withdrawn.containsKey(row.id()), withdrawn.get(row.id()), PatchbayLauncher.t("This mod"), 166));
                col.add(Box.createVerticalStrut(12));
            }
            Compat.Verdict v = verdict(row);
            if (v.state() != Compat.State.UNKNOWN) { // one line when it runs here; why not, when it doesn't
                boolean ok = v.state() != Compat.State.UNAVAILABLE;
                JPanel box = new Theme.Card(new BorderLayout(0, 6), Theme.FRAME);
                box.setBorder(Theme.noteBorder(ok ? Theme.EDGE : Theme.FAULT_TEXT, 8, 10, 8, 10));
                String where = bitwig() == null ? "" : " " + bitwig() + " · " + Compat.platformName(Platform.suffix());
                String verdictText = (ok ? PatchbayLauncher.t("Compatible with your Bitwig") : PatchbayLauncher.t("Not compatible with your Bitwig")) + where;
                JLabel head = Theme.label(ok ? "<html><font color='" + Theme.hex(Theme.ACCENT) + "'>✓</font>&nbsp; " + verdictText + "</html>" : "×  " + verdictText,
                    Theme.text(12f), ok ? Theme.SOFT : Theme.FAULT_TEXT);
                String why = v.state() == Compat.State.NATIVE ? PatchbayLauncher.t("Built for exactly your Bitwig.") : v.reason();
                head.setToolTipText(why);
                box.add(head, BorderLayout.NORTH);
                if (!ok) box.add(Theme.wrapped(why, 166, Theme.SOFT, 13f), BorderLayout.CENTER);
                box.setAlignmentX(LEFT_ALIGNMENT);
                box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
                col.add(box);
                col.add(Box.createVerticalStrut(12));
            }
            if (row.available() != null) { // the mod's picture, from its links.json or preview.png
                java.awt.image.BufferedImage pic = pictures.get(row.available().repo() + " " + row.id());
                if (pic != null) {
                    Theme.Picture preview = new Theme.Picture(282, 280);
                    preview.setImage(pic);
                    preview.setAlignmentX(LEFT_ALIGNMENT);
                    preview.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Preview: ") + name);
                    col.add(preview);
                    col.add(Box.createVerticalStrut(14));
                }
            }
            if (info != null && !info.description().isEmpty()) {
                col.add(left(Theme.wrapped(info.description(), 180, Theme.SOFT, 14f)));
                col.add(Box.createVerticalStrut(12));
            }
            List<String[]> facts = new ArrayList<>();
            if (info != null && !info.author().isEmpty()) facts.add(new String[] { PatchbayLauncher.t("Author"), info.author() });
            if (info != null && info.builtFor() != null && !info.builtFor().isBlank())
                facts.add(new String[] { PatchbayLauncher.t("Built for"), "Bitwig " + info.builtFor()
                    + (info.builtPlatform() == null ? "" : " · " + Compat.platformName(info.builtPlatform())) });
            BitmodSources.Entry bitmod = BitmodSources.get(row.id());
            if (row.available() != null) {
                if (row.available().published().length() >= 10)
                    facts.add(new String[] { PatchbayLauncher.t("Released"), row.available().published().substring(0, 10), "mono" });
                facts.add(new String[] { PatchbayLauncher.t("Source"), row.available().repo() });
                if (bitmod != null)
                    facts.add(new String[] { PatchbayLauncher.t("Also on Bitmod"),
                        bitmod.pageUrl() != null ? bitmod.pageUrl() : PatchbayLauncher.t("Bitmod") });
            } else if (bitmod != null) {
                facts.add(new String[] { PatchbayLauncher.t("Source"),
                    bitmod.pageUrl() != null ? bitmod.pageUrl() : PatchbayLauncher.t("Bitmod") });
            }
            JPanel f = Theme.facts(facts.toArray(new String[0][]));
            f.setAlignmentX(LEFT_ALIGNMENT);
            f.setMaximumSize(new Dimension(Integer.MAX_VALUE, f.getPreferredSize().height));
            col.add(f);
            if (info != null && !info.requires().isEmpty()) {
                col.add(Box.createVerticalStrut(12));
                col.add(left(Theme.label(PatchbayLauncher.t("Needs"), Theme.bold(13f), Theme.TEXT)));
                col.add(Box.createVerticalStrut(6));
                for (Requirement q : info.requires()) {
                    Installed got = onDisk.get(q.id());
                    boolean ok = got != null && (q.minVersion() == null || got.version().isEmpty()
                        || PatchbayLauncher.compareVersions(got.version(), q.minVersion()) >= 0);
                    String label = NAMES.getOrDefault(q.id(), got != null ? got.name() : q.id());
                    JLabel state = ok ? Theme.label("✓", Theme.bold(13f), Theme.ACCENT)
                        : catalog.containsKey(q.id()) ? Theme.label(PatchbayLauncher.t("will be added"), Theme.text(12f), Theme.MUTED)
                        : Theme.label(PatchbayLauncher.t("missing"), Theme.text(12f), Theme.FAULT_TEXT);
                    if (!ok && got != null) state = Theme.label(PatchbayLauncher.t("too old"), Theme.text(12f), Theme.FAULT_TEXT);
                    JPanel line = new JPanel(new BorderLayout(8, 0));
                    line.setOpaque(false);
                    JLabel n = new JLabel(Theme.twoTone(label));
                    n.setFont(Theme.text(13f));
                    n.setForeground(Theme.TEXT);
                    line.add(n, BorderLayout.CENTER);
                    line.add(state, BorderLayout.EAST);
                    line.setAlignmentX(LEFT_ALIGNMENT);
                    line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
                    col.add(line);
                    col.add(Box.createVerticalStrut(4));
                }
            }
            if (row.available() != null && !Sources.modLinksRead(row.available().repo(), row.id())) {
                String repo = row.available().repo(), id = row.id();
                new Thread(() -> { // the mod's links.json and picture, then these details again if it is still the one shown
                    boolean more = !Sources.modLinks(repo, id).isEmpty();
                    java.awt.image.BufferedImage pic = modPicture(repo, id, Sources.modPreview(repo, id));
                    if (pic != null) { pictures.put(repo + " " + id, pic); more = true; }
                    if (!more) return;
                    SwingUtilities.invokeLater(() -> {
                        int at = table.getSelectedRow();
                        if (at >= 0 && at < rows.size() && rows.get(at).id().equals(id)) showSelected();
                    });
                }, "mod-links").start();
            }
            if (row.available() != null) { // under Needs: the guide first, then the author's links
                List<Sources.Link> all = new ArrayList<>();
                String guide = info == null || info.guide() == null ? null : Sources.fileUrl(row.available().repo(), row.id() + "/" + info.guide());
                if (guide != null) all.add(new Sources.Link(PatchbayLauncher.t("Guide"), guide));
                for (Sources.Link l : Sources.links(row.available().repo(), "mod", row.id())) if (guide == null || !l.url().equals(guide)) all.add(l);
                JComponent links = Theme.links(all);
                if (links != null) {
                    col.add(Box.createVerticalStrut(14));
                    col.add(links);
                }
            }
            JScrollPane scroll = new JScrollPane(col);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.setViewportView(col);
            details.add(scroll, BorderLayout.CENTER);
            JPanel south = new JPanel(new GridLayout(0, 1, 0, 8));
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(12, 0, 0, 0));
            if (v.state() == Compat.State.UNAVAILABLE && row.rank() != 1 && row.available() != null) {
                JButton anyway = Theme.button(PatchbayLauncher.t("Install anyway"), "secondary");
                anyway.setEnabled(!busy && modsDir() != null);
                anyway.addActionListener(e -> {
                    int answer = JOptionPane.showConfirmDialog(this, PatchbayLauncher.t("This mod won't run on your Bitwig, and Patchbay will show it as not available. Install it anyway?"),
                        "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                    if (answer == JOptionPane.OK_OPTION) installRows(List.of(row));
                });
                south.add(anyway);
            }
            if (row.available() != null && row.available().page() != null) { // Release page and Mod page under the details
                JButton page = Theme.button(PatchbayLauncher.t("Release page"), "secondary");
                String url = row.available().page();
                // Bitmod Available rows carry a bitmod.app page — open only when host is allowed
                page.addActionListener(e -> {
                    if (BitmodUpdates.isBitmod(row.available())) BitmodOpen.openUrl(SwingUtilities.getWindowAncestor(this), url);
                    else Platform.open(url);
                });
                pages.add(page);
            }
            if (info != null && info.homepage() != null) {
                JButton home = Theme.button(PatchbayLauncher.t("Mod page"), "secondary");
                home.setToolTipText(info.homepage());
                home.addActionListener(e -> Platform.open(info.homepage()));
                pages.add(home);
            }
            if (fromBitmod(row)) {
                JButton openBitmod = Theme.button(PatchbayLauncher.t("Open on Bitmod"), "secondary");
                openBitmod.setToolTipText(PatchbayLauncher.t("Open on Bitmod"));
                openBitmod.addActionListener(e ->
                    BitmodOpen.openForMod(SwingUtilities.getWindowAncestor(this), row.id()));
                pages.add(openBitmod);
            }
            Theme.smallKeys(pages);
            if (south.getComponentCount() > 0) details.add(south, BorderLayout.SOUTH);
            details.revalidate();
            details.repaint();
        }

        /** Fills in names, descriptions and needs: from the mod on disk when installed, else from its repository. */
        private void loadInfos() {
            int run = ++infoRun;
            List<Available> todo = new ArrayList<>(catalog.values());
            Path mods = modsDir();
            new Thread(() -> {
                for (Available a : todo) {
                    if (run != infoRun) return;
                    if (infos.containsKey(a.id())) continue;
                    Info info = mods == null ? null : infoOf(readManifest(mods.resolve(a.id()).resolve("mod.json")));
                    if (info == null) info = fetchInfo(a);
                    if (info == null) continue;
                    infos.put(a.id(), info);
                    Sources.authorSeen(a.repo(), "mod:" + a.id(), info.author());
                    SwingUtilities.invokeLater(() -> {
                        for (int r = 0; r < rows.size(); r++) {
                            if (!rows.get(r).id().equals(a.id())) continue;
                            model.fireTableRowsUpdated(r, r);
                            if (table.getSelectedRow() == r) showSelected();
                        }
                        refilterSoon.restart();
                    });
                }
            }, "mods-info").start();
        }

        /** Fetches the catalogue again and rebuilds the list. */
        void reload() {
            if (busy) { reloadAgain = true; return; }
            reloadAgain = false;
            if (modsDir() == null) {
                rows.clear();
                model.fireTableDataChanged();
                setBusy(false, PatchbayLauncher.t("Install Patchbay in the Patchbay section first."));
                return;
            }
            loading(PatchbayLauncher.t("Loading the mod list…"));
            Path mods = modsDir();
            new Thread(() -> {
                try {
                    String version = Compat.norm(Platform.bitwigVersion());
                    Set<String> gone = new HashSet<>();
                    Map<String, String> pulled = new HashMap<>();
                    Map<String, Available> found = fetchCatalog(gone, pulled);
                    // Bitmod origins (not already in the GitHub catalogue): quiet install.json checks, 30 min cache
                    Map<String, Available> withBitmod = BitmodUpdates.merge(found, installed(mods));
                    SwingUtilities.invokeLater(() -> { detectedBitwig = version; detecting = false; catalog = withBitmod; removed = gone; withdrawn = pulled; rebuild(); setBusy(false, ""); loadInfos(); reloadIfAsked(); SwingUtilities.invokeLater(this::askAboutGone); });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> { rebuild(); setBusy(false, ex.getMessage()); reloadIfAsked(); });
                }
            }, "mods-catalog").start();
        }

        /**
         * After a Bitmod install link: rebuild My gear, select {@code id}, and if Show=Compatible would hide it
         * (not compatible with the map), switch to All so it stays visible.
         * @return true when the mod is compatible with the current Bitwig map (or compatibility is unknown)
         */
        boolean revealInstalled(String id) {
            if (id == null || id.isBlank()) return true;
            browse = false;
            revealId = id;
            rebuild();
            boolean compatible = true;
            for (Row r : all) {
                if (!r.id().equals(id)) continue;
                compatible = !unavailable(r);
                break;
            }
            if (!compatible && showChoice() == SHOW_COMPATIBLE) {
                filling = true;
                showChoice(SHOW_ALL);
                filling = false;
                I18n.remember(showKey(), String.valueOf(SHOW_ALL));
                refilter();
            } else {
                // refilter already ran in rebuild; ensure selection if the row appeared later
                for (int r = 0; r < rows.size(); r++) {
                    if (!rows.get(r).id().equals(id)) continue;
                    table.setRowSelectionInterval(r, r);
                    table.scrollRectToVisible(table.getCellRect(r, 0, true));
                    break;
                }
            }
            revealId = null;
            return compatible;
        }

        /** A reload asked for while one was running (sources changed, say) runs once that one ends. */
        private void reloadIfAsked() {
            if (reloadAgain) reload();
        }

        /**
         * Patchbay was installed or updated: the list is rebuilt against the new mods folder, and the
         * catalogue is fetched if there is none yet (it can't be fetched before Patchbay is installed).
         */
        void patchbayChanged() {
            if (catalog.isEmpty()) reload();
            else rebuild();
        }

        /** Rebuilds the list from the catalogue in hand and the mods on disk (after a Patchbay update, say). */
        /** Installed, but no enabled source offers it; not said while the sources couldn't be read (GitHub offline or at its limit). */
        private boolean outside(Row row) {
            return row.available() == null && !catalog.isEmpty() && !partOfPatchbay(row) && !fromBitmod(row);
        }

        /** Installed through a Bitmod link (origin kept in bitmod-sources.json). */
        private boolean fromBitmod(Row row) {
            return row != null && BitmodSources.has(row.id());
        }

        /** After Patchbay's window was used (Disable / Enable Mod there): the list again from disk, unless it is loading. */
        void refreshFromPatchbay() {
            if (busy) { reloadAgain = true; return; }
            if (modsDir() != null) rebuild();
        }

        void rebuild() {
            Map<String, Installed> have = installed(modsDir());
            onDisk.clear();
            onDisk.putAll(have);
            switchedOn.clear();
            asideInPatchbay = disabledInPatchbay();
            for (String id : have.keySet()) if (!asideInPatchbay.contains(id) && enabled(id)) switchedOn.add(id);
            all.clear();
            for (Available a : catalog.values()) {
                Installed i = have.get(a.id());
                boolean gone = removed.contains(a.id()) || withdrawn.containsKey(a.id());
                if (gone && i == null) continue;
                int rank = i == null ? 2 : !gone && PatchbayLauncher.compareVersions(a.version(), i.version()) > 0 ? 0 : 1;
                all.add(new Row(a.id(), i == null ? a.id() : i.name(), i == null ? null : i.version(), a, rank));
            }
            // installed mods no source offers, or every installed mod while GitHub can't be read: listed so they can be switched off or uninstalled
            for (Installed i : have.values()) if (!catalog.containsKey(i.id())) all.add(new Row(i.id(), i.name(), i.version(), null, 1));
            String v = PatchbayLauncher.currentVersion();
            Path root = v == null ? null : PatchbayLauncher.folderOf(v);
            target = Compat.target(root, bitwig(), Platform.suffix());
            // ON as Patchbay's window shows it: a mod with no saved tick is on, unless it can't run on this Bitwig or Patchbay set it aside
            Set<String> aside = disabledInPatchbay();
            asideInPatchbay = aside;
            switchedOn.clear();
            for (Installed i : have.values()) {
                Map<String, Object> manifest = readManifest(modsDir().resolve(i.id()).resolve("mod.json"));
                boolean na = target != null && manifest != null && Mods.verdict(target, bitwig(), infoOf(manifest)).state() == Compat.State.UNAVAILABLE;
                if (!aside.contains(i.id()) && enabledOrDefault(i.id(), manifest, na)) switchedOn.add(i.id());
            }
            fillBitwigBox(root);
            refilter();
        }

        /** Shown only when the system doesn't say which Bitwig is installed: the versions Patchbay has maps for. */
        private void fillBitwigBox(Path root) {
            boolean ask = !detecting && detectedBitwig == null && root != null;
            filling = true;
            bitwigBox.removeAllItems();
            if (ask) {
                bitwigBox.addItem(PatchbayLauncher.t("don't know"));
                for (String version : Compat.versions(root, Platform.suffix())) bitwigBox.addItem(version);
                String chosen = bitwig();
                bitwigBox.setSelectedIndex(0);
                for (int i = 1; chosen != null && i < bitwigBox.getItemCount(); i++) if (chosen.equals(bitwigBox.getItemAt(i))) bitwigBox.setSelectedIndex(i);
            }
            filling = false;
            bitwigLabel.setVisible(ask);
            bitwigBox.setVisible(ask);
            chooseBitwig.setVisible(ask);
        }

        /** The list's order for a Sort choice; mods that can't run on this Bitwig always come last. */
        private Comparator<Row> order(int sort) {
            Comparator<Row> usable = Comparator.comparing(this::unavailable);
            Comparator<Row> byName = Comparator.comparing(this::nameOf, String.CASE_INSENSITIVE_ORDER);
            return switch (sort) {
                // a mod without a category goes after the named ones
                case 1 -> usable.thenComparingInt((Row r) -> Categories.ALL.indexOf(Categories.find(Categories.of(nameOf(r))))).thenComparing(byName);
                case 2 -> usable.thenComparing((Row r) -> r.available() == null ? "" : r.available().published(), Comparator.reverseOrder()).thenComparing(byName);
                default -> usable.thenComparingInt(Row::rank).thenComparing(Row::id);
            };
        }

        /** The rows the Show filter lets through, mods that can run first, then updates, installed, new; and the counts. */
        private void refilter() {
            for (Runnable r : changed) r.run(); // Explore (Zacchino version) draws from the same list
            String keep = table.getSelectedRow() >= 0 && table.getSelectedRow() < rows.size() ? rows.get(table.getSelectedRow()).id() : null;
            int show = showChoice();
            boolean bundledShown = "true".equals(String.valueOf(I18n.setting("showPatchbayMods")));
            rows.clear();
            List<Row> shown = new ArrayList<>();
            authorBox.refill(all.stream().map(this::authorOrOwner).toList());
            for (Row r : all) {
                if (!bundledShown && r.available() == null && partOfPatchbay(r)) continue; // Patchbay's own: hidden unless the Patchbay tab says otherwise
                if (!browse && r.rank() == 2) continue; // My gear: only what is installed
                if (!authorBox.accepts(authorOrOwner(r))) continue;
                if (!browse && !onOff.accepts(r.installed() != null, switchedOn.contains(r.id()))) continue; // ON / OFF: My gear only
                boolean off = unavailable(r);
                boolean pass = switch (show) {
                    case SHOW_COMPATIBLE -> !off;
                    case SHOW_INSTALLED -> r.rank() != 2;
                    case SHOW_UPDATES -> r.rank() == 0;
                    case SHOW_INCOMPATIBLE -> off;
                    case SHOW_GONE -> gone(r);
                    case SHOW_OUTSIDE -> outside(r);
                    default -> true;
                };
                if (pass && matches(searchField.getText(), nameOf(r), r.id(), authorOf(r))) shown.add(r);
            }
            showSide(shown);
            String part = side.selected();
            for (Row r : shown)
                if (part.equals(SidePanel.ALL) || part.equals(SidePanel.FAVOURITES) && favourites.contains(r.id())
                    || part.equals(SidePanel.categoryKey(Categories.of(nameOf(r))))) rows.add(r);
            rows.sort(order(sortBox.getSelectedIndex()));
            Set<String> canTick = new HashSet<>();
            for (Row r : all) if (tickable(r)) canTick.add(r.id());
            checked.retainAll(canTick); // ticks in other categories stay
            model.fireTableDataChanged();

            int updates = (int) all.stream().filter(r -> r.rank() == 0 && !unavailable(r)).count();
            if (!busy && bitwig() != null && target == null && !catalog.isEmpty())
                status.setText(Compat.check(null, bitwig(), Platform.suffix(), null, null, null).reason());

            String select = System.getProperty("launcher.select"); // offline test: show this mod's details
            if (select == null) select = revealId;
            if (select == null) select = keep;
            int pick = rows.isEmpty() ? -1 : 0;
            for (int r = 0; select != null && r < rows.size(); r++) if (rows.get(r).id().equals(select)) pick = r;
            if (pick >= 0) { table.setRowSelectionInterval(pick, pick); table.scrollRectToVisible(table.getCellRect(pick, 0, true)); }
            updateAllButton.setText(PatchbayLauncher.t("Update all (") + updates + ")");
            List<Row> waiting = all.stream().filter(r -> r.rank() == 0 && !unavailable(r)).toList();
            updateBar.show(updates, waiting.size() == 1
                ? nameOf(waiting.get(0)) + "  " + waiting.get(0).installed() + " → " + waiting.get(0).available().version()
                : String.join(", ", waiting.stream().map(this::nameOf).toList()));
            updatesFound.accept(updates);
            if (updates == 0 && !busy && !catalog.isEmpty() && showChoice() == SHOW_UPDATES) showChoice(beforeUpdates);
            if (updates > 0 && !notified) {
                notified = true;
                PatchbayLauncher.notifyUser(PatchbayLauncher.t("Mod updates: ") + updates);
            }
            showSelected();
            refreshButtons();
        }

        /** The side panel's counts for the rows the Show filter and Search let through. */
        private void showSide(List<Row> shown) {
            Map<String, Integer> count = new HashMap<>();
            for (Row r : shown) count.merge(Categories.of(nameOf(r)), 1, Integer::sum);
            List<SidePanel.Entry> parts = new ArrayList<>();
            for (Categories.Category c : Categories.ALL)
                if (count.containsKey(c.name()))
                    parts.add(new SidePanel.Entry(SidePanel.categoryKey(c.name()), c.name(), SidePanel.swatch(Categories.colour(c.name())), count.get(c.name())));
            side.show(SidePanel.top(shown.size(), (int) shown.stream().filter(r -> favourites.contains(r.id())).count()), parts);
        }

        private void refreshButtons() {
            boolean ready = !busy && modsDir() != null;
            List<Row> tickable = checkable();
            List<Row> ticked = checkedRows();
            int toInstall = (int) ticked.stream().filter(this::installable).count();
            List<Row> mine = ticked.stream().filter(r -> r.installed() != null).toList();
            boolean allTicked = !tickable.isEmpty() && tickable.stream().allMatch(r -> checked.contains(r.id()));
            checkAllButton.setText(allTicked ? PatchbayLauncher.t("Untick all") : PatchbayLauncher.t("Tick all"));
            checkAllButton.setEnabled(ready && !tickable.isEmpty());
            installButton.setText(PatchbayLauncher.t("Install ticked (") + toInstall + ")");
            installButton.setEnabled(ready && toInstall > 0);
            boolean allOff = !mine.isEmpty() && mine.stream().noneMatch(r -> switchedOn.contains(r.id()));
            switchButton.setText(allOff ? PatchbayLauncher.t("Switch on") : PatchbayLauncher.t("Switch off"));
            switchButton.setEnabled(ready && !mine.isEmpty());
            removeButton.setEnabled(ready && !mine.isEmpty());
            // only while installed mods are ticked: the details have their own Switch off for the mod shown
            switchButton.setVisible(!mine.isEmpty());
            removeButton.setVisible(!mine.isEmpty());
            updateAllButton.setEnabled(ready && all.stream().anyMatch(r -> r.rank() == 0 && !unavailable(r)));
            refreshButton.setEnabled(!busy);
        }

        /** Reading the list from GitHub: busy, with the loading sign over the list; the line under the list stays for installing. */
        private void loading(String text) {
            busy = true;
            status.setText(text);
            Theme.loadingSign(table, text);
            refreshButtons();
        }

        private void setBusy(boolean b, String text) {
            busy = b;
            status.setText(text == null || text.isEmpty() ? " " : text);
            Theme.loadingSign(table, null);
            if (b) progress.run(); else progress.stop();
            refreshButtons();
            if (!b) showSelected(); // the details' own keys, made while busy, can be used again
        }

        /** True when Bitwig and Patchbay are closed; says so otherwise. Patchbay rewrites its mod list and holds the files while it runs. */
        private boolean patchbayClosed() {
            if (!PatchbayLauncher.bitwigRunning() && !PatchbayLauncher.patchbayRunning()) return true;
            JOptionPane.showMessageDialog(this,
                PatchbayLauncher.t("Quit Bitwig Studio and the Patchbay window, then try again."),
                "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            return false;
        }

        /** The warning for switching off or removing mods that other switched-on mods need; "" when none do. */
        private String neededWarning(List<Row> going) {
            Set<String> ids = new HashSet<>();
            for (Row r : going) ids.add(r.id());
            Set<String> users = new TreeSet<>();
            for (Row r : going) users.addAll(neededBy(r.id(), modsDir()));
            for (Row r : going) users.remove(onDisk.containsKey(r.id()) ? onDisk.get(r.id()).name() : r.name());
            return users.isEmpty() ? "" : "\n\n" + PatchbayLauncher.t("Switched-on mods that need them and will stop working: ") + shortList(new ArrayList<>(users));
        }

        /** "Name" for one mod, "N mods: a, b, c" for several. */
        private String named(List<Row> chosen) {
            if (chosen.size() == 1) return nameOf(chosen.get(0));
            return chosen.size() + PatchbayLauncher.t(" mods: ") + shortList(chosen.stream().map(this::nameOf).toList());
        }

        /** The first eight names, then "and N more". */
        private static String shortList(List<String> names) {
            return String.join(", ", names.subList(0, Math.min(8, names.size())))
                + (names.size() > 8 ? PatchbayLauncher.t(" and ") + (names.size() - 8) + PatchbayLauncher.t(" more") : "");
        }

        private void switchMods(List<Row> chosen, boolean on) {
            if (chosen.isEmpty() || !patchbayClosed()) return;
            if (!on) {
                String warning = neededWarning(chosen), parts = patchbayWarning(chosen);
                if (!(warning + parts).isEmpty() && JOptionPane.showConfirmDialog(this, Theme.message(parts + PatchbayLauncher.t("Switch off ") + named(chosen) + "?" + warning),
                        "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            }
            try {
                if (on) Mods.clearDisabled(chosen.stream().map(Row::id).toList());
                for (Row r : chosen) Mods.setEnabled(r.id(), on);
                for (Row r : chosen) checked.remove(r.id());
                rebuild();
                status.setText(on ? switchOnStatus(chosen) : PatchbayLauncher.t("Switched off: ") + named(chosen));
            } catch (IOException ex) {
                rebuild();
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
        }

        /** "Switched on: …" only for ids that rebuild() put in switchedOn; otherwise "Not switched on: name: reason". */
        private String switchOnStatus(List<Row> chosen) {
            List<Row> ok = new ArrayList<>();
            List<String> fail = new ArrayList<>();
            for (Row r : chosen) {
                if (switchedOn.contains(r.id())) ok.add(r);
                else fail.add(nameOf(r) + ": " + switchOnReason(r));
            }
            return Mods.switchedOnMessage(ok.isEmpty() ? "" : named(ok), fail);
        }

        /** First reason Switch on did not leave this row On after read-back. */
        private String switchOnReason(Row r) {
            if (disabledInPatchbay().contains(r.id())) return PatchbayLauncher.t("set aside in Patchbay");
            if (unavailable(r)) return PatchbayLauncher.t("incompatible");
            Info info = infos.get(r.id());
            if (info != null) {
                List<String> needs = new ArrayList<>();
                for (Requirement q : info.requires()) {
                    Installed got = onDisk.get(q.id());
                    if (got == null) needs.add(NAMES.getOrDefault(q.id(), q.id()) + " (" + PatchbayLauncher.t("missing") + ")");
                    else if (!switchedOn.contains(q.id())) needs.add(got.name() + " (" + PatchbayLauncher.t("off") + ")");
                    else if (q.minVersion() != null && !got.version().isEmpty()
                        && PatchbayLauncher.compareVersions(got.version(), q.minVersion()) < 0)
                        needs.add(got.name() + " (" + PatchbayLauncher.t("too old") + ")");
                }
                if (!needs.isEmpty()) return PatchbayLauncher.t("Needs") + " " + String.join(", ", needs);
            }
            return PatchbayLauncher.t("off");
        }

        private void uninstallMods(List<Row> chosen) {
            if (chosen.isEmpty() || !patchbayClosed()) return;
            String question = patchbayWarning(chosen) + PatchbayLauncher.t("Uninstall ") + named(chosen) + "?\n\n"
                + PatchbayLauncher.t("The files are deleted from disk. To bring a mod back, install it again. To only stop loading it, choose Switch off.")
                + neededWarning(chosen);
            String remove = PatchbayLauncher.t("Uninstall"), cancel = PatchbayLauncher.t("Cancel");
            if (JOptionPane.showOptionDialog(this, Theme.message(question), "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                    null, new String[] { remove, cancel }, cancel) != 0) return;
            Path mods = modsDir();
            List<String> names = List.copyOf(chosen.stream().map(this::nameOf).toList());
            List<String> ids = List.copyOf(chosen.stream().map(Row::id).toList());
            try {
                for (String id : ids) uninstall(id, mods);
                for (String id : ids) checked.remove(id);
                if (revealId != null && ids.contains(revealId)) revealId = null;
                // Success only after folder + forget already verified in uninstall(); rebuild must run before the status line
                rebuild();
                for (String id : ids) {
                    if (onDisk.containsKey(id) || BitmodSources.has(id))
                        throw new IOException("still listed after uninstall: " + id
                            + (onDisk.containsKey(id) && mods != null
                                ? " (" + mods.resolve(id) + ")" : ""));
                    // catalogue may still offer the mod; My gear must not keep an installed row
                    for (Row r : all) {
                        if (id.equals(r.id()) && r.installed() != null)
                            throw new IOException("still listed after uninstall: " + id);
                    }
                }
                status.setText(PatchbayLauncher.t("Uninstalled: ") + String.join(", ", names));
            } catch (IOException ex) {
                rebuild();
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
        }

        private void installRows(List<Row> chosen) {
            List<Available> picks = chosen.stream().filter(r -> r.rank() != 1 && r.available() != null).map(Row::available).toList();
            Path mods = modsDir();
            if (picks.isEmpty() || mods == null) return;
            if (!patchbayClosed()) return;
            List<Available> bitmodPicks = picks.stream().filter(BitmodUpdates::isBitmod).toList();
            List<Available> githubPicks = picks.stream().filter(a -> !BitmodUpdates.isBitmod(a)).toList();
            List<BitmodUpdates.Offer> bitmodOffers = BitmodUpdates.offersFor(bitmodPicks, onDisk);
            if (!bitmodOffers.isEmpty() && !BitmodUpdates.confirmUpdates(this, bitmodOffers)) {
                // Cancel only drops the Bitmod updates; GitHub picks still install when present
                bitmodOffers = List.of();
                if (githubPicks.isEmpty()) return;
            }
            List<BitmodUpdates.Offer> toBitmod = bitmodOffers;
            if (githubPicks.isEmpty() && toBitmod.isEmpty()) return;
            setBusy(true, "");
            java.util.concurrent.atomic.AtomicInteger started = new java.util.concurrent.atomic.AtomicInteger();
            int total = githubPicks.size() + toBitmod.size();
            new Thread(() -> {
                try {
                    List<String> notes = new ArrayList<>();
                    if (!toBitmod.isEmpty()) {
                        BitmodUpdates.installOffers(toBitmod, mods, null);
                        started.addAndGet(toBitmod.size());
                        SwingUtilities.invokeLater(() -> {
                            status.setText(PatchbayLauncher.t("Installing: ") + "Bitmod");
                            progress.count(started.get(), Math.max(started.get(), total));
                        });
                    }
                    if (!githubPicks.isEmpty()) {
                        notes.addAll(installAll(githubPicks, catalog, mods, PatchbayLauncher.data().resolve("downloads"),
                            (a, target) -> PatchbayLauncher.download(a.url(), target, null),
                            s -> {
                                int n = started.incrementAndGet();
                                SwingUtilities.invokeLater(() -> {
                                    status.setText(PatchbayLauncher.t("Installing: ") + s);
                                    progress.count(n, Math.max(n, total));
                                });
                            }));
                    }
                    SwingUtilities.invokeLater(() -> {
                        checked.clear();
                        rebuild();
                        setBusy(false, PatchbayLauncher.t("Done. Tick the mods in the Patchbay window and click Load."));
                        if (!notes.isEmpty())
                            JOptionPane.showMessageDialog(this, String.join("\n", notes), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        rebuild();
                        setBusy(false, "");
                        JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                    });
                }
            }, "mods-install").start();
        }
    }
}

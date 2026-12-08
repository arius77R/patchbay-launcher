import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mods installed through a bitmod.app {@code patchbay://install} link: which ones came from Bitmod,
 * so My gear can show "Source: Bitmod" instead of "not in sources", keep them out of Outside sources,
 * and remember the page URL. Kept in {@code bitmod-sources.json} under the launcher's data folder.
 */
final class BitmodSources {
    private BitmodSources() { }

    static final String SOURCE = "bitmod.app";

    /** One installed mod's Bitmod origin. */
    record Entry(String source, String slug, String pageUrl, String version, String installedAt) { }

    static Path file() { return PatchbayLauncher.data().resolve("bitmod-sources.json"); }

    /** True when this mod id was installed (or last updated) from a Bitmod link. */
    static boolean has(String modId) { return get(modId) != null; }

    static Entry get(String modId) {
        if (modId == null || modId.isBlank()) return null;
        Map<String, Entry> all = load();
        return all.get(modId);
    }

    /**
     * After a successful Bitmod install/update: record origin for {@code modId}
     * (folder id from {@link Mods#install}). Same slug on Update overwrites the entry.
     */
    static void remember(String modId, BitmodInstall.Listing listing) throws IOException {
        if (modId == null || modId.isBlank() || listing == null) return;
        Map<String, Entry> all = loadForUpdate();
        all.put(modId, new Entry(
            SOURCE,
            listing.slug(),
            listing.pageUrl(),
            listing.version(),
            Instant.now().toString()));
        save(all);
    }

    /**
     * After uninstall: drop the origin entry when present.
     * Guarantees the key is absent afterwards (writes even when load had to recover);
     * throws if the entry is still readable after save.
     */
    static void forget(String modId) throws IOException {
        if (modId == null || modId.isBlank()) return;
        Map<String, Entry> all = loadForUpdate();
        all.remove(modId);
        save(all);
        if (has(modId)) throw new IOException("bitmod origin still present: " + modId);
    }

    /** Best-effort read for UI; a broken file looks empty (My gear still lists the mod from disk). */
    static Map<String, Entry> load() {
        try {
            return loadForUpdate();
        } catch (IOException bad) {
            return new LinkedHashMap<>();
        }
    }

    /** Read for write paths (remember / forget / backup): missing file = empty; unreadable file fails. */
    static Map<String, Entry> loadForUpdate() throws IOException {
        Path f = file();
        if (!Files.isRegularFile(f)) return new LinkedHashMap<>();
        try {
            Object parsed = Mods.Json.parse(Files.readString(f));
            Map<String, Object> root = Mods.Json.object(parsed);
            Map<String, Entry> out = new LinkedHashMap<>();
            for (Map.Entry<String, Object> e : root.entrySet()) {
                String id = e.getKey();
                if (id == null || id.isBlank() || !(e.getValue() instanceof Map)) continue;
                Map<String, Object> m = Mods.Json.object(e.getValue());
                String source = Mods.Json.text(m, "source");
                if (source == null) source = SOURCE;
                out.put(id, new Entry(
                    source,
                    Mods.Json.text(m, "slug"),
                    Mods.Json.text(m, "page_url"),
                    Mods.Json.text(m, "version"),
                    Mods.Json.text(m, "installed_at")));
            }
            return out;
        } catch (IOException bad) {
            throw bad;
        } catch (Exception bad) {
            throw new IOException("unreadable bitmod-sources.json: " + bad.getMessage(), bad);
        }
    }

    static void save(Map<String, Entry> all) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : all.entrySet()) {
            Entry v = e.getValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", v.source() == null ? SOURCE : v.source());
            if (v.slug() != null) m.put("slug", v.slug());
            if (v.pageUrl() != null) m.put("page_url", v.pageUrl());
            if (v.version() != null) m.put("version", v.version());
            if (v.installedAt() != null) m.put("installed_at", v.installedAt());
            root.put(e.getKey(), m);
        }
        Path f = file();
        Files.createDirectories(f.getParent());
        Path temp = f.resolveSibling("bitmod-sources.json.tmp");
        Files.writeString(temp, Mods.Json.write(root) + "\n");
        Files.move(temp, f, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Offline checks: write/read, not outside, forget on uninstall, backup round-trip. */
    static void selfTest() throws Exception {
        Path tmp = Files.createDirectories(PatchbayLauncher.data().resolve("bitmod-sources-selftest"));
        String prev = System.getProperty("launcher.data");
        try {
            System.setProperty("launcher.data", tmp.toString());
            Path mods = Files.createDirectories(tmp.resolve("mods"));
            Files.createDirectories(mods.resolve("painter"));
            Files.writeString(mods.resolve("painter/mod.json"),
                "{\"mod\":{\"id\":\"painter\",\"name\":\"Painter\",\"version\":\"0.1.0\"}}");

            BitmodInstall.Listing listing = new BitmodInstall.Listing(
                "painter", "painter", "Painter", "a", "0.1.0", "t",
                "https://github.com/a/b/releases/download/t/x.zip", "x.zip",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "https://bitmod.app/mods/painter", null, false, java.util.List.of(), null);
            remember("painter", listing);
            check(has("painter"), "remembered");
            Entry got = get("painter");
            check(got != null && SOURCE.equals(got.source()) && "painter".equals(got.slug())
                && "https://bitmod.app/mods/painter".equals(got.pageUrl())
                && "0.1.0".equals(got.version()) && got.installedAt() != null, "fields");
            String onDisk = Files.readString(file());
            check(onDisk.contains("\"painter\"") && onDisk.contains("bitmod.app"), "file written");

            // not "outside": has Bitmod origin even with empty catalogue
            check(has("painter") && !has("other"), "has only remembered id");

            forget("painter");
            check(!has("painter") && !Files.readString(file()).contains("\"painter\""), "forget removes entry");

            remember("painter", listing);
            Path bset = Files.createDirectories(tmp.resolve("bset"));
            Files.writeString(bset.resolve("enabled-mods.properties"), "mod.a=true\n");
            Files.writeString(bset.resolve("selected-components.properties"), "component.x=y\n");
            Path comps = Files.createDirectories(tmp.resolve("comps"));
            Files.writeString(comps.resolve("t.bte"), "x");
            Path sources = tmp.resolve("sources.json");
            Files.writeString(sources, "{\"sources\":[]}");
            Path zip = tmp.resolve("backup.zip");
            int n = Backup.save(zip, bset, comps, sources, file());
            check(n >= 5, "backup includes bitmod-sources: " + n);
            forget("painter");
            check(!has("painter"), "cleared before restore");
            Path rset = Files.createDirectories(tmp.resolve("rset"));
            Path rcomp = Files.createDirectories(tmp.resolve("rcomp"));
            Path rsrc = tmp.resolve("rsrc").resolve("sources.json");
            Files.createDirectories(rsrc.getParent());
            Backup.restore(zip, rset, rcomp, rsrc, file());
            check(has("painter") && "painter".equals(get("painter").slug()), "backup restores bitmod origin");
        } finally {
            if (prev == null) System.clearProperty("launcher.data");
            else System.setProperty("launcher.data", prev);
            PatchbayLauncher.deleteTree(tmp);
        }
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("bitmod sources: " + name);
    }
}

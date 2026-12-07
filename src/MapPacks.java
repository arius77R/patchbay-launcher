import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Map packs for Bitwig builds the installed Patchbay has none for (Bitwig 6.1.10 came after 0.36.0-dev.17's zip): the
 * pack Patchbay publishes as a separate download (patchbay-map-&lt;platform&gt;-&lt;bitwig&gt;-&lt;pack version&gt;.zip, in the
 * Patchbay release or in its "maps" release) is fetched, checked, and unpacked into the install's maps/ folder, which
 * is what Import Map on Patchbay's Maps page does by hand.
 */
final class MapPacks {
    private MapPacks() { }

    /**
     * A pack on offer: file name, where from, its SHA-256 as GitHub gives it (null when not), the release it is in,
     * and the asset's updated_at / created_at (ISO-8601, null when absent) for equal pack-version ties.
     */
    record Pack(String name, String url, String sha, String tag, String updated) {
        Pack(String name, String url, String sha, String tag) { this(name, url, sha, tag, null); }
    }

    /** Remembers the GitHub zip SHA next to an installed pack so the next offer can skip it. */
    static final String SHA_FILE = ".launcher-sha";

    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]*");

    /** Pack ids already under maps/ (from each pack's map.json). */
    static Set<String> installedIds(Path patchbayRoot) {
        Set<String> out = new LinkedHashSet<>();
        for (Compat.Target t : Compat.packs(patchbayRoot)) if (t.packId() != null && !t.packId().isBlank()) out.add(t.packId());
        return out;
    }

    /** Zip SHA-256 values written when the launcher added a pack (lower case). */
    static Set<String> installedShas(Path patchbayRoot) {
        Set<String> out = new LinkedHashSet<>();
        Path maps = patchbayRoot == null ? null : patchbayRoot.resolve("maps");
        if (maps == null || !Files.isDirectory(maps)) return out;
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(maps, Files::isDirectory)) {
            for (Path dir : dirs) {
                Path sha = dir.resolve(SHA_FILE);
                if (!Files.isRegularFile(sha)) continue;
                try {
                    String v = Files.readString(sha).strip();
                    if (!v.isEmpty()) out.add(v.toLowerCase(Locale.ROOT));
                } catch (IOException ignored) { }
            }
        } catch (IOException ignored) { }
        return out;
    }

    /**
     * Content fingerprint of a map.json: id + format + target_jar_sha256 + every file_sha256 entry (sorted).
     * Same map ↔ same fingerprint; a newer pack for the same Bitwig (extra remaps, changed hashes) differs.
     */
    static String contentKey(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        String id = Mods.Json.text(map, "id"), format = Mods.Json.text(map, "format"), jar = Mods.Json.text(map, "target_jar_sha256");
        if (id == null || format == null || jar == null) return null;
        Map<String, Object> files = Mods.Json.object(map.get("file_sha256"));
        TreeMap<String, String> ordered = new TreeMap<>();
        for (Map.Entry<String, Object> e : files.entrySet()) ordered.put(e.getKey(), String.valueOf(e.getValue()).toLowerCase(Locale.ROOT));
        StringBuilder sb = new StringBuilder();
        sb.append(id).append('\n').append(format).append('\n').append(jar.toLowerCase(Locale.ROOT));
        for (Map.Entry<String, String> e : ordered.entrySet()) sb.append('\n').append(e.getKey()).append('=').append(e.getValue());
        return sb.toString();
    }

    /** Fingerprint of an unpacked pack folder (its map.json), or null when unreadable. */
    static String contentKey(Path packDir) {
        if (packDir == null || !Files.isDirectory(packDir)) return null;
        try {
            return contentKey(Mods.Json.object(Mods.Json.parse(Files.readString(packDir.resolve("map.json"), StandardCharsets.UTF_8))));
        } catch (IOException | RuntimeException bad) {
            return null;
        }
    }

    /** Fingerprint of the map.json inside a pack ZIP (one entry), or null when unreadable. */
    static String contentKeyFromZip(Path zip) {
        if (zip == null || !Files.isRegularFile(zip)) return null;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String name = e.getName().replace('\\', '/');
                if (e.isDirectory() || !name.endsWith("/map.json") && !name.equals("map.json")) continue;
                if (name.startsWith("/") || name.contains("../") || name.contains(":")) continue;
                byte[] raw = in.readAllBytes();
                return contentKey(Mods.Json.object(Mods.Json.parse(new String(raw, StandardCharsets.UTF_8))));
            }
        } catch (IOException | RuntimeException bad) {
            return null;
        }
        return null;
    }

    /** Fingerprint of the pack already covering this Bitwig on this platform, or null. */
    static String installedContentKey(Path patchbayRoot, String bitwig, String platform) {
        Compat.Target t = Compat.target(patchbayRoot, bitwig, platform);
        if (t == null || t.packId() == null || t.packId().isBlank()) return null;
        return contentKey(patchbayRoot.resolve("maps").resolve(t.packId()));
    }

    /**
     * Fingerprint of an offered pack when its bytes are at hand (file: URL or a kept download); null for a remote
     * pack not yet fetched — then only the zip SHA can prove it is already installed.
     */
    static String packContentKey(Pack pack) {
        if (pack == null) return null;
        Path zip = localPackZip(pack);
        return zip == null ? null : contentKeyFromZip(zip);
    }

    private static Path localPackZip(Pack pack) {
        if (pack.url() != null) {
            try {
                URI u = URI.create(pack.url());
                if ("file".equalsIgnoreCase(u.getScheme())) {
                    Path p = Path.of(u);
                    if (Files.isRegularFile(p)) return p;
                }
            } catch (RuntimeException ignored) { }
        }
        if (pack.name() == null || pack.name().isBlank()) return null;
        try {
            Path cached = PatchbayLauncher.data().resolve("downloads").resolve(pack.name());
            if (Files.isRegularFile(cached)) return cached;
        } catch (RuntimeException ignored) { }
        return null;
    }

    /** True when the pack covering this Bitwig was put there by the launcher (has {@link #SHA_FILE}). */
    static boolean launcherInstalled(Path patchbayRoot, String bitwig, String platform) {
        Compat.Target t = Compat.target(patchbayRoot, bitwig, platform);
        if (t == null || t.packId() == null || t.packId().isBlank() || patchbayRoot == null) return false;
        return Files.isRegularFile(patchbayRoot.resolve("maps").resolve(t.packId()).resolve(SHA_FILE));
    }

    /**
     * True when this pack should not be offered: zip SHA already recorded, map content matches the pack covering this
     * Bitwig, or the launcher already installed a pack for this Bitwig and this offer's bytes aren't at hand to prove
     * it is different.
     */
    static boolean alreadyHave(Pack pack, Path patchbayRoot, String bitwig, String platform) {
        if (pack == null) return false;
        Set<String> shas = installedShas(patchbayRoot);
        if (pack.sha() != null && shas.contains(pack.sha().toLowerCase(Locale.ROOT))) return true;
        String installed = installedContentKey(patchbayRoot, bitwig, platform);
        String offer = packContentKey(pack);
        if (installed != null && offer != null && installed.equals(offer)) return true;
        if (installed != null && offer == null && launcherInstalled(patchbayRoot, bitwig, platform)) return true;
        return false;
    }

    /**
     * Packs still missing from this install ({@code found} is newest-first from {@link #find}). When the newest pack is
     * already installed (same content / SHA), returns empty — do not offer an older pack. Otherwise keeps every pack
     * that is still missing, newest first, so a failed download of the newest can fall back to an older one.
     * A built-in map (no SHA file) no longer hides a different pack: remote offers stay, and a local zip whose content
     * key differs is offered and can replace the built-in on Get map.
     */
    static List<Pack> notInstalled(List<Pack> found, Path patchbayRoot, String bitwig, String platform) {
        if (found == null || found.isEmpty()) return List.of();
        if (alreadyHave(found.get(0), patchbayRoot, bitwig, platform)) return List.of();
        List<Pack> out = new ArrayList<>();
        for (Pack pack : found) {
            if (!alreadyHave(pack, patchbayRoot, bitwig, platform)) out.add(pack);
        }
        return out;
    }

    /** Bitwig versions the user asked not to be offered a map pack for (Settings can clear them). */
    static Set<String> skippedVersions() {
        String raw = I18n.setting("mapAskSkip");
        if (raw == null || raw.isBlank()) return new LinkedHashSet<>();
        Set<String> out = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String v = part.strip();
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    static boolean skipped(String bitwig) {
        if (bitwig == null || bitwig.isBlank()) return false;
        String want = Compat.norm(bitwig);
        for (String v : skippedVersions()) if (Objects.equals(Compat.norm(v), want)) return true;
        return false;
    }

    static void skip(String bitwig) {
        if (bitwig == null || bitwig.isBlank()) return;
        Set<String> all = skippedVersions();
        all.add(bitwig.strip());
        I18n.remember("mapAskSkip", String.join(",", all));
    }

    static void unskip(String bitwig) {
        if (bitwig == null) return;
        String want = Compat.norm(bitwig);
        Set<String> all = skippedVersions();
        all.removeIf(v -> Objects.equals(Compat.norm(v), want));
        I18n.remember("mapAskSkip", String.join(",", all));
    }

    static void unskipAll() { I18n.remember("mapAskSkip", ""); }

    /**
     * Pack version from the file name {@code patchbay-map-<platform>-<bitwig>-<version>.zip}, or null when the name
     * does not match.
     */
    static String packVersion(String name, String platform, String bitwig) {
        if (name == null || platform == null || bitwig == null) return null;
        String prefix = "patchbay-map-" + platform + "-" + bitwig + "-", suffix = ".zip";
        if (!name.startsWith(prefix) || !name.endsWith(suffix)) return null;
        String v = name.substring(prefix.length(), name.length() - suffix.length());
        return v.isEmpty() ? null : v;
    }

    /** Pack version from {@link Pack#name()}, or null. */
    static String packVersion(Pack pack, String platform, String bitwig) {
        return pack == null ? null : packVersion(pack.name(), platform, bitwig);
    }

    /**
     * Newest pack first: higher semantic version in the file name wins (2.0.0-dev.15 &gt; 2.0.0-dev.14;
     * 2.0.0 &gt; 2.0.0-dev.N). Equal versions: newer asset date (updated_at / created_at), then the installed
     * Patchbay's own release, then stable name order.
     */
    static int compareNewestFirst(Pack a, Pack b, String platform, String bitwig, String installedTag) {
        String va = packVersion(a, platform, bitwig), vb = packVersion(b, platform, bitwig);
        if (va == null && vb == null) { /* fall through */ }
        else if (va == null) return 1;
        else if (vb == null) return -1;
        else {
            int byVer = PatchbayLauncher.compareVersions(vb, va);
            if (byVer != 0) return byVer;
        }
        String da = a.updated() == null ? "" : a.updated(), db = b.updated() == null ? "" : b.updated();
        int byDate = db.compareTo(da);
        if (byDate != 0) return byDate;
        boolean aOwn = installedTag != null && installedTag.equals(a.tag());
        boolean bOwn = installedTag != null && installedTag.equals(b.tag());
        if (aOwn != bOwn) return aOwn ? -1 : 1;
        String na = a.name() == null ? "" : a.name(), nb = b.name() == null ? "" : b.name();
        return na.compareTo(nb);
    }

    /**
     * The packs for this Bitwig version and platform in GitHub's release list, newest pack version first (from the
     * file name), then by asset date, then the installed Patchbay's own release. Older packs stay in the list as
     * fallbacks when downloading the newest fails.
     */
    static List<Pack> find(String releasesJson, String platform, String bitwig, String installedTag) {
        List<Pack> out = new ArrayList<>();
        if (bitwig == null || bitwig.isBlank()) return out;
        Pattern file = Pattern.compile("patchbay-map-" + Pattern.quote(platform) + "-" + Pattern.quote(bitwig) + "-[A-Za-z0-9][A-Za-z0-9_.+-]*\\.zip");
        try {
            for (Object r : Mods.Json.array(Mods.Json.parse(releasesJson))) {
                Map<String, Object> release = Mods.Json.object(r);
                if (Boolean.TRUE.equals(release.get("draft"))) continue;
                String tag = Mods.Json.text(release, "tag_name");
                for (Object a : Mods.Json.array(release.get("assets"))) {
                    Map<String, Object> asset = Mods.Json.object(a);
                    String name = Mods.Json.text(asset, "name"), url = Mods.Json.text(asset, "browser_download_url"), digest = Mods.Json.text(asset, "digest");
                    if (name == null || url == null || !url.startsWith("https://") && !url.startsWith("file:") || !file.matcher(name).matches()) continue;
                    String updated = Mods.Json.text(asset, "updated_at");
                    if (updated == null || updated.isBlank()) updated = Mods.Json.text(asset, "created_at");
                    out.add(new Pack(name, url, digest != null && digest.startsWith("sha256:") ? digest.substring(7) : null, tag, updated));
                }
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        out.sort((a, b) -> compareNewestFirst(a, b, platform, bitwig, installedTag));
        return out;
    }

    /**
     * Unpacks a pack's ZIP into maps/&lt;pack id&gt;, after checking the ZIP as Patchbay's importer does: one top-level folder named
     * as the pack's id, a map.json naming a Bitwig build, and the SHA-256 of every file it lists. Nothing is left behind when
     * a check fails. Returns the pack's id. When this Bitwig already has a pack (built-in or imported) with the <em>same</em>
     * content, the install is a no-op (SHA recorded). When the content differs, the old pack for that Bitwig is replaced.
     */
    static String install(Path zip, Path patchbayRoot, String expectedSha) throws IOException {
        if (expectedSha != null && !Mods.sha256(zip).equalsIgnoreCase(expectedSha))
            throw new IOException(PatchbayLauncher.t("the SHA-256 doesn't match, the file was refused."));
        Path maps = Files.createDirectories(patchbayRoot.resolve("maps"));
        Path tmp = Files.createTempDirectory(maps, ".incoming-");
        try {
            String top = null;
            try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
                for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                    String name = e.getName().replace('\\', '/');
                    if (name.startsWith("/") || name.contains("../") || name.startsWith("..") || name.contains(":")) throw new IOException("unsafe path in the pack: " + name);
                    String first = name.contains("/") ? name.substring(0, name.indexOf('/')) : name;
                    if (top == null) top = first;
                    if (!top.equals(first) || !name.contains("/")) throw new IOException(PatchbayLauncher.t("This isn't a map pack: it should hold one folder."));
                    Path out = tmp.resolve(name).normalize();
                    if (!out.startsWith(tmp)) throw new IOException("unsafe path in the pack: " + name);
                    if (e.isDirectory()) { Files.createDirectories(out); continue; }
                    Files.createDirectories(out.getParent());
                    Files.copy(in, out);
                }
            }
            if (top == null || !ID.matcher(top).matches()) throw new IOException(PatchbayLauncher.t("This isn't a map pack: it should hold one folder."));
            Path pack = tmp.resolve(top);
            Map<String, Object> map = Mods.Json.object(Mods.Json.parse(Files.readString(pack.resolve("map.json"), StandardCharsets.UTF_8)));
            String sha = Mods.Json.text(map, "target_jar_sha256");
            if (!"bml-map-pack-v2".equals(Mods.Json.text(map, "format")) || !top.equals(Mods.Json.text(map, "id")) || sha == null || sha.isBlank())
                throw new IOException(PatchbayLauncher.t("This isn't a map pack: it should hold one folder."));
            Map<String, Object> files = Mods.Json.object(map.get("file_sha256"));
            if (files.isEmpty()) throw new IOException(PatchbayLauncher.t("This isn't a map pack: it should hold one folder."));
            for (Map.Entry<String, Object> f : files.entrySet()) {
                Path p = pack.resolve(f.getKey()).normalize();
                if (!p.startsWith(pack) || !Files.isRegularFile(p) || !Mods.sha256(p).equalsIgnoreCase(String.valueOf(f.getValue())))
                    throw new IOException(PatchbayLauncher.t("The map pack is damaged: ") + f.getKey());
            }
            String incomingKey = contentKey(map);
            Path dest = maps.resolve(top);
            Map<Path, String> targets = PatchbayLauncher.mapTargets(maps);
            Path sameTarget = null;
            for (Map.Entry<Path, String> e : targets.entrySet()) {
                if (sha.equalsIgnoreCase(e.getValue())) { sameTarget = e.getKey(); break; }
            }
            if (Files.exists(dest) || sameTarget != null) {
                Path existing = Files.exists(dest) ? dest : sameTarget;
                String have = contentKey(existing);
                if (incomingKey != null && incomingKey.equals(have)) {
                    if (expectedSha != null && !expectedSha.isBlank())
                        Files.writeString(existing.resolve(SHA_FILE), expectedSha.strip().toLowerCase(Locale.ROOT));
                    return Mods.Json.text(Mods.Json.object(Mods.Json.parse(Files.readString(existing.resolve("map.json"), StandardCharsets.UTF_8))), "id");
                }
                // Newer / different pack for the same Bitwig: remove the old pack(s) so Patchbay never sees two.
                if (Files.exists(dest)) deleteTree(dest);
                if (sameTarget != null && !sameTarget.equals(dest) && Files.exists(sameTarget)) deleteTree(sameTarget);
            }
            Files.move(pack, dest, StandardCopyOption.ATOMIC_MOVE);
            if (expectedSha != null && !expectedSha.isBlank())
                Files.writeString(dest.resolve(SHA_FILE), expectedSha.strip().toLowerCase(Locale.ROOT));
            return top;
        } finally {
            try (Stream<Path> s = Files.walk(tmp)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            } catch (IOException ignored) { }
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root)) return;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }

    /** Downloads the pack and installs it; progress gets (bytes so far, total or -1). Returns the pack's id. */
    static String fetch(Pack pack, Path patchbayRoot, BiConsumer<Long, Long> progress) throws IOException {
        Path zip = PatchbayLauncher.data().resolve("downloads").resolve(pack.name());
        try {
            PatchbayLauncher.download(pack.url(), zip, progress);
            return install(zip, patchbayRoot, pack.sha());
        } finally {
            Files.deleteIfExists(zip);
        }
    }
}

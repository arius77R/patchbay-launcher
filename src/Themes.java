import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

/**
 * Bitwig themes for Patchbay's "Framework: Themes" (bte-theme-loader): .bte colour files from
 * GitHub repositories, put into the components/ folder of the active Patchbay, as its README says.
 * A folder holding one .bte file is one theme (with its overlays/ and mod.json, if any) named after
 * the folder; a .bte file elsewhere is a theme on its own, named after the file. The theme chosen in
 * Patchbay lives in selected-components.properties in Patchbay's settings folder.
 */
final class Themes {
    private Themes() { }

    static final String FRAMEWORK_ID = "bte-theme-loader";
    static final String SELECTION_KEY = "component." + FRAMEWORK_ID + ".group.themes.ids";

    /** One file of a theme: its path in the repository, its git blob hash and size. */
    record File(String path, String sha, long size) { }

    /**
     * A theme in a repository: folder "" for a lone file; files holds what gets installed. bte is the theme file.
     */
    record Item(String repo, String name, String folder, File bte, List<File> files, String preview) {
        boolean isFolder() { return !folder.isEmpty(); }
        /** Added from a file on this computer, not from a repository: repo is empty. */
        boolean isLocal() { return repo.isEmpty(); }
        String source() { return isLocal() ? PatchbayLauncher.t("plik lokalny", "local file") : repo; }
        long size() { return files.stream().mapToLong(File::size).sum(); }
    }

    private static boolean image(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        return p.endsWith(".png") || p.endsWith(".jpg") || p.endsWith(".jpeg") || p.endsWith(".gif");
    }

    private static String parent(String path) { return path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : ""; }
    private static String leaf(String path) { return path.substring(path.lastIndexOf('/') + 1); }
    private static String stem(String file) { return file.contains(".") ? file.substring(0, file.lastIndexOf('.')) : file; }

    /** The themes in one repository's tree (tree API JSON); folder, when given, keeps only what is under it. */
    static List<Item> parseTree(String json, String repo, String folder) {
        String prefix = folder == null || folder.isBlank() ? "" : folder.strip().replaceAll("^/+|/+$", "") + "/";
        List<File> blobs = new ArrayList<>();
        Map<String, Object> root = Mods.Json.object(Mods.Json.parse(json));
        for (Object e : Mods.Json.array(root.get("tree"))) {
            Map<String, Object> entry = Mods.Json.object(e);
            String path = Mods.Json.text(entry, "path"), sha = Mods.Json.text(entry, "sha");
            if (path == null || sha == null || !"blob".equals(entry.get("type")) || !path.startsWith(prefix)) continue;
            long size = entry.get("size") instanceof Double d ? d.longValue() : 0;
            blobs.add(new File(path, sha, size));
        }
        Map<String, List<File>> btesByDir = new LinkedHashMap<>();
        for (File f : blobs) if (f.path().toLowerCase(Locale.ROOT).endsWith(".bte")) btesByDir.computeIfAbsent(parent(f.path()), k -> new ArrayList<>()).add(f);
        List<Item> out = new ArrayList<>();
        for (Map.Entry<String, List<File>> dir : btesByDir.entrySet()) {
            String d = dir.getKey();
            if (!d.isEmpty() && dir.getValue().size() == 1) {
                // a theme folder: the .bte, overlays/, mod.json, resources/ and README go into components/<folder>/
                File bte = dir.getValue().get(0);
                List<File> files = new ArrayList<>();
                String preview = null;
                for (File f : blobs) {
                    if (!f.path().startsWith(d + "/")) continue;
                    String rel = f.path().substring(d.length() + 1);
                    boolean topImage = !rel.contains("/") && image(rel);
                    if (topImage) {
                        if (preview == null || rel.toLowerCase(Locale.ROOT).matches(".*(screenshot|preview).*")) preview = f.path();
                        continue; // screenshots stay in the repository
                    }
                    files.add(f);
                }
                out.add(new Item(repo, leaf(d), d, bte, List.copyOf(files), preview));
            } else {
                // lone .bte files: each one a theme named after the file, with a picture of the same name if there is one
                for (File bte : dir.getValue()) {
                    String name = stem(leaf(bte.path()));
                    String preview = null;
                    for (File f : blobs)
                        if (parent(f.path()).equals(d) && image(f.path()) && stem(leaf(f.path())).equalsIgnoreCase(name)) preview = f.path();
                    out.add(new Item(repo, name, "", bte, List.of(bte), preview));
                }
            }
        }
        out.sort(Comparator.comparing(Item::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static Path fixtures() {
        String f = System.getProperty("launcher.fixtures"); // offline test
        return f == null ? null : Path.of(f);
    }

    static List<Item> fetchRepo(String repo, String folder) throws IOException {
        return fetchRepo(repo, folder, true);
    }

    /** At most this many repositories are followed from a list repository's README. */
    static final int LIST_LINKS = 40;

    /**
     * The themes in a repository. A repository with no themes of its own whose README links to other
     * repositories (a list like awesome-bitwig-themes) brings in the themes of the repositories it links to.
     */
    static List<Item> fetchRepo(String repo, String folder, boolean followList) throws IOException {
        Path fx = fixtures();
        String tree = fx != null
            ? Files.readString(fx.resolve(repo.replace('/', '_') + ".tree.json"))
            : PatchbayLauncher.httpText("https://api.github.com/repos/" + repo + "/git/trees/HEAD?recursive=1");
        List<Item> items = parseTree(tree, repo, folder);
        if (!items.isEmpty() || !followList || (folder != null && !folder.isBlank())) return items;
        String readme = readmePath(tree);
        if (readme == null) return items;
        String text = fx != null ? Files.readString(fx.resolve(repo.replace('/', '_')).resolve(readme))
            : PatchbayLauncher.httpText(Devices.rawUrl(repo, readme));
        List<Item> all = new ArrayList<>();
        for (String linked : linkedRepos(text, repo)) {
            try { all.addAll(fetchRepo(linked, "", false)); } catch (IOException | RuntimeException skip) { /* a moved or private repository */ }
        }
        all.sort(Comparator.comparing(Item::name, String.CASE_INSENSITIVE_ORDER));
        return all;
    }

    /**
     * For a list repository (no themes of its own, a README linking to other repositories): how many
     * repositories it links to, found with two requests instead of opening each one. 0 when it isn't a list.
     */
    static int listLinks(String repo) throws IOException {
        Path fx = fixtures();
        String tree = fx != null
            ? Files.readString(fx.resolve(repo.replace('/', '_') + ".tree.json"))
            : PatchbayLauncher.httpText("https://api.github.com/repos/" + repo + "/git/trees/HEAD?recursive=1");
        if (!parseTree(tree, repo, "").isEmpty()) return 0;
        String readme = readmePath(tree);
        if (readme == null) return 0;
        String text = fx != null ? Files.readString(fx.resolve(repo.replace('/', '_')).resolve(readme))
            : PatchbayLauncher.httpText(Devices.rawUrl(repo, readme));
        return linkedRepos(text, repo).size();
    }

    private static String readmePath(String tree) {
        for (Object e : Mods.Json.array(Mods.Json.object(Mods.Json.parse(tree)).get("tree"))) {
            String path = Mods.Json.text(Mods.Json.object(e), "path");
            if (path != null && !path.contains("/") && path.toLowerCase(Locale.ROOT).matches("readme(\\.md|\\.markdown|\\.txt)?")) return path;
        }
        return null;
    }

    /** The GitHub repositories a README links to, each once, in order, without the list itself. */
    static List<String> linkedRepos(String readme, String self) {
        Set<String> out = new LinkedHashSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("github\\.com/([A-Za-z0-9-]{1,39})/([A-Za-z0-9._-]{1,100})").matcher(readme);
        while (m.find() && out.size() < LIST_LINKS) {
            String name = m.group(2).replaceAll("\\.git$", "").replaceAll("[.]+$", "");
            String r = m.group(1) + "/" + name;
            if (!r.equalsIgnoreCase(self) && !name.isEmpty()) out.add(r);
        }
        return List.copyOf(out);
    }

    /** Every enabled theme source's themes; a source that fails is skipped unless all fail. */
    static List<Item> fetch() throws IOException {
        return fetch(new ArrayList<>());
    }

    /** As fetch(), noting each source that could not be read ("owner/name: why") in failed. */
    static List<Item> fetch(List<String> failed) throws IOException {
        List<Item> all = new ArrayList<>();
        IOException failure = null;
        for (Sources.Source s : Sources.enabled(Sources.THEMES)) {
            try {
                all.addAll(fetchRepo(s.repo(), s.filter()));
                Sources.answered(Sources.THEMES, s.repo(), null);
            } catch (IOException | RuntimeException ex) {
                failure = ex instanceof IOException io ? io : new IOException(s.repo() + ": " + ex.getMessage());
                Sources.answered(Sources.THEMES, s.repo(), failure);
                failed.add(s.repo() + ": " + ex.getMessage());
            }
        }
        if (all.isEmpty() && failure != null) throw failure;
        return all;
    }

    /** The line under the list when some sources could not be read; empty when all were. */
    static String failedNote(List<String> failed) {
        if (failed.isEmpty()) return "";
        return (failed.size() == 1 ? PatchbayLauncher.t("Nie udało się wczytać źródła ", "Couldn't read the source ")
            : PatchbayLauncher.t("Nie udało się wczytać źródeł: ", "Couldn't read these sources: ")) + String.join(" · ", failed);
    }

    // ---------- themes added from a file ----------

    private static final java.util.regex.Pattern COLOUR_LINE = java.util.regex.Pattern.compile("^\\s*([^/:][^:]*?)\\s*:\\s*#[0-9A-Fa-f]{3,8}\\s*(//.*)?$");

    /**
     * Why a .bte file's text can't be added, or null when it is a theme for Bitwig 6. Bitwig 6 paints most of
     * its window from "Grey 0"… and "Accent…": a theme without them (one made for Bitwig 5) changes very little.
     */
    static String refusal(String text) {
        Set<String> names = new HashSet<>();
        for (String line : text.split("\\R")) {
            java.util.regex.Matcher m = COLOUR_LINE.matcher(line);
            if (m.matches()) names.add(m.group(1));
        }
        if (names.size() < 10) return PatchbayLauncher.t("To nie jest motyw: w pliku nie ma kolorów w formacie .bte.",
            "This isn't a theme: the file holds no colours in the .bte format.");
        boolean six = names.contains("Grey 0") && names.stream().anyMatch(n -> n.startsWith("Accent"));
        return six ? null : PatchbayLauncher.t("Ten motyw jest dla starszego Bitwiga: nie ma głównych kolorów Bitwiga 6, więc zmieniłby niewiele. Nie został dodany.",
            "This theme is for an older Bitwig: it lacks Bitwig 6's main colours, so it would change very little. It wasn't added.");
    }

    /** The colours of a .bte file's text by name, in the file's order; lines that aren't "Name: #colour" are skipped. */
    static Map<String, Color> colours(String text) {
        Map<String, Color> out = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            java.util.regex.Matcher m = COLOUR_LINE.matcher(line);
            if (!m.matches()) continue;
            String hex = line.substring(line.indexOf('#') + 1).replaceAll("[^0-9A-Fa-f].*", "");
            if (hex.length() == 3) hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2);
            if (hex.length() != 6 && hex.length() != 8) continue;
            int rgb = Integer.parseInt(hex.substring(0, 6), 16);
            int alpha = hex.length() == 8 ? Integer.parseInt(hex.substring(6), 16) : 255;
            out.put(m.group(1), new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, alpha));
        }
        return out;
    }

    /**
     * A picture of a theme made from its own colours, for a theme that brings no screenshot: the greys Bitwig 6
     * builds its window from, the accents, then the other colours. Null when the file has too few colours.
     */
    static BufferedImage drawnPreview(String text) {
        Map<String, Color> all = colours(text);
        if (all.size() < 10) return null;
        List<Color> greys = new ArrayList<>(), accents = new ArrayList<>(), rest = new ArrayList<>();
        for (Map.Entry<String, Color> e : all.entrySet()) {
            Color c = new Color(e.getValue().getRGB()); // opaque: a swatch shows the colour itself
            if (e.getKey().matches("Grey \\d+")) greys.add(c);
            else if (e.getKey().startsWith("Accent")) { if (!accents.contains(c)) accents.add(c); }
            else if (!rest.contains(c) && !greys.contains(c)) rest.add(c);
        }
        int w = 560, pad = 14, gap = 6;
        Color ground = Theme.WELL; // the launcher's own ground, so the theme's darkest grey still shows as a swatch
        BufferedImage img = new BufferedImage(w, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(ground);
        g.fillRect(0, 0, w, 300);
        int y = pad;
        y = band(g, greys, pad, y, w - 2 * pad, 84, 0) + gap;
        y = band(g, accents.subList(0, Math.min(accents.size(), 8)), pad, y, w - 2 * pad, 40, 0) + gap;
        List<Color> shown = rest.subList(0, Math.min(rest.size(), 48));
        int perRow = 16, rowsOf = (shown.size() + perRow - 1) / perRow;
        for (int r = 0; r < rowsOf; r++)
            y = band(g, shown.subList(r * perRow, Math.min(shown.size(), (r + 1) * perRow)), pad, y, w - 2 * pad, 30, perRow) + gap;
        g.dispose();
        return img.getSubimage(0, 0, w, Math.min(300, y + pad - gap));
    }

    /** One row of swatches across width; slots > 0 keeps every swatch as wide as in a full row. Returns the row's bottom. */
    private static int band(Graphics2D g, List<Color> colours, int x, int y, int width, int height, int slots) {
        if (colours.isEmpty()) return y - 6;
        int n = slots > 0 ? slots : colours.size();
        double each = (width + 2.0) / n;
        for (int i = 0; i < colours.size(); i++) {
            java.awt.geom.RoundRectangle2D swatch = new java.awt.geom.RoundRectangle2D.Double(x + i * each, y, each - 2, height, 6, 6);
            g.setColor(colours.get(i));
            g.fill(swatch);
            g.setColor(Theme.EDGE);
            g.draw(swatch);
        }
        return y + height;
    }

    /** The .bte file of a theme that is on this computer, or null when it isn't. */
    static Path bteOnDisk(Path components, Item item) {
        if (components == null) return null;
        Path file = item.isLocal() ? components.resolve(item.bte().path()) : installedBte(components, item);
        return Files.isRegularFile(file) ? file : null;
    }

    /** Where a .bte file picked on this computer would go in components/. */
    static Path localTarget(Path components, Path file) {
        return components.resolve(stem(file.getFileName().toString()) + ".bte");
    }

    /** Copies a .bte file picked on this computer into components/ after checking it; an IOException says why not. */
    static Path addFile(Path components, Path file) throws IOException {
        String name = file.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".bte") || stem(name).isBlank())
            throw new IOException(PatchbayLauncher.t("Motyw musi być plikiem .bte.", "A theme must be a .bte file."));
        if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024)
            throw new IOException(PatchbayLauncher.t("To nie jest motyw: w pliku nie ma kolorów w formacie .bte.",
                "This isn't a theme: the file holds no colours in the .bte format."));
        String text;
        try { text = Files.readString(file, StandardCharsets.UTF_8); }
        catch (java.nio.charset.CharacterCodingException e) { text = Files.readString(file, StandardCharsets.ISO_8859_1); }
        String why = refusal(text);
        if (why != null) throw new IOException(why);
        Files.createDirectories(components);
        Path target = localTarget(components, file);
        Path staging = Files.createTempFile(components, ".theme-", ".bte");
        try {
            Files.copy(file, staging, StandardCopyOption.REPLACE_EXISTING);
            remove(target);
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(staging);
        }
        return target;
    }

    /** Themes in components/ that no listed repository theme accounts for: added from a file, or put there by hand. */
    static List<Item> localThemes(Path components, List<Item> listed) {
        if (components == null || !Files.isDirectory(components)) return List.of();
        Set<Path> known = new HashSet<>();
        for (Item i : listed) known.add(target(components, i));
        List<Item> out = new ArrayList<>();
        try (var entries = Files.list(components)) {
            for (Path p : entries.sorted().toList()) {
                String name = p.getFileName().toString();
                if (name.startsWith(".") || known.contains(p)) continue;
                if (Files.isRegularFile(p) && name.toLowerCase(Locale.ROOT).endsWith(".bte")) {
                    File f = new File(name, "", Files.size(p));
                    out.add(new Item("", stem(name), "", f, List.of(f), null));
                } else if (Files.isDirectory(p)) {
                    List<Path> btes;
                    try (var inside = Files.list(p)) { btes = inside.filter(q -> q.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bte")).toList(); }
                    if (btes.size() != 1) continue;
                    File f = new File(name + "/" + btes.get(0).getFileName(), "", Files.size(btes.get(0)));
                    out.add(new Item("", name, name, f, List.of(f), null));
                }
            }
        } catch (IOException ignored) {
            // an unreadable folder: only the repository themes are listed
        }
        return out;
    }

    // ---------- where they go ----------

    /** components/ of the active Patchbay, or null before Patchbay is installed. */
    static Path components() {
        String v = PatchbayLauncher.currentVersion();
        return v == null ? null : PatchbayLauncher.folderOf(v).resolve("components");
    }

    /** Where a theme sits in components/: its folder, or its .bte file for a lone file. */
    static Path target(Path components, Item item) {
        return item.isFolder() ? components.resolve(item.name()) : components.resolve(stem(leaf(item.bte().path())) + ".bte");
    }

    private static Path installedBte(Path components, Item item) {
        Path t = target(components, item);
        return item.isFolder() ? t.resolve(leaf(item.bte().path())) : t;
    }

    /** 2 = not installed, 0 = installed but the repository has another version, 1 = up to date. */
    static int rank(Path components, Item item) {
        if (components == null) return 2;
        if (item.isLocal()) return 1; // only ever listed because it is there
        Path bte = installedBte(components, item);
        if (!Files.isRegularFile(bte)) return 2;
        try {
            return Devices.gitBlobSha(bte).equals(item.bte().sha()) ? 1 : 0;
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    interface Fetcher { void fetch(String repo, String path, Path target) throws IOException; }

    /** Installs one theme: every file is checked against its listed hash before the old copy is replaced. */
    static void install(Path components, Item item, Fetcher fetcher) throws IOException {
        Files.createDirectories(components);
        Path staging = Files.createTempDirectory(components, ".theme-");
        try {
            for (File f : item.files()) {
                String rel = item.isFolder() ? f.path().substring(item.folder().length() + 1) : leaf(f.path());
                Path out = staging.resolve(rel).normalize();
                if (!out.startsWith(staging)) throw new IOException(item.name() + ": " + rel);
                Files.createDirectories(out.getParent());
                fetcher.fetch(item.repo(), f.path(), out);
                if (!Devices.gitBlobSha(out).equals(f.sha()))
                    throw new IOException(item.name() + ": " + PatchbayLauncher.t(
                        "plik różni się od wersji z listy. Kliknij Odśwież i spróbuj ponownie.",
                        "the file differs from the listed version. Click Refresh and try again."));
            }
            Path target = target(components, item);
            remove(target);
            Path made = item.isFolder() ? staging : staging.resolve(stem(leaf(item.bte().path())) + ".bte");
            Files.move(made, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            remove(staging);
        }
    }

    static void remove(Path p) throws IOException {
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return;
        try (var walk = Files.walk(p)) {
            for (Path q : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(q);
        }
    }

    // ---------- which theme Patchbay uses ----------

    /** Patchbay's ID for a theme named only by its folder or file (its ComponentCatalog.derivedId). */
    static String derivedId(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        String id = plain.replaceAll("[^a-z0-9_.-]+", "-").replaceAll("-{2,}", "-").replaceAll("^[-_.]+|[-_.]+$", "");
        if (id.isEmpty()) {
            try {
                id = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8))).substring(0, 8);
            } catch (java.security.NoSuchAlgorithmException never) {
                id = "theme";
            }
        }
        return Character.isLetter(id.charAt(0)) ? id : "c-" + id;
    }

    /** The ID Patchbay gives an installed theme: its mod.json's component.id, else the derived one. */
    static String idOf(Path components, Item item) {
        if (components != null && item.isFolder()) {
            Path manifest = target(components, item).resolve("mod.json");
            try {
                if (Files.isRegularFile(manifest)) {
                    Object c = Mods.Json.object(Mods.Json.parse(Files.readString(manifest))).get("component");
                    String id = c instanceof Map ? Mods.Json.text(Mods.Json.object(c), "id") : null;
                    if (id != null && !id.isBlank()) return id;
                }
            } catch (IOException | RuntimeException ignored) { }
        }
        return derivedId(item.isFolder() ? item.name() : stem(leaf(item.bte().path())));
    }

    private static Path selectionFile() { return Devices.patchbaySettings().resolve("selected-components.properties"); }

    static Properties load(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { p.load(r); } catch (IOException ignored) { }
        }
        return p;
    }

    static void store(Path file, Properties p, String comment) throws IOException {
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) { p.store(w, comment); }
    }

    /** The theme ID chosen in Patchbay, when Framework: Themes is ticked; else null. */
    static String activeId() {
        if (!"true".equals(load(Mods.enabledFile()).getProperty("mod." + FRAMEWORK_ID))) return null;
        String ids = load(selectionFile()).getProperty(SELECTION_KEY, "").trim();
        return ids.isEmpty() ? null : ids.split(",")[0];
    }

    /**
     * Chooses a theme in Patchbay's settings and ticks Framework: Themes; id null unticks it. Patchbay must be closed.
     * A Framework: Themes set aside with Patchbay's "Disable Mod" is enabled again, as Patchbay's own Enable Mod
     * does: Patchbay clears the tick of a disabled mod when it opens, so the theme would never load (issue #4).
     */
    static void choose(String id) throws IOException {
        Properties enabled = load(Mods.enabledFile());
        enabled.setProperty("mod." + FRAMEWORK_ID, Boolean.toString(id != null));
        if (id != null) {
            Properties selection = load(selectionFile());
            selection.setProperty(SELECTION_KEY, id);
            store(selectionFile(), selection, "BML v3 requested component selections; never auto-substitute unavailable IDs.");
            if (frameworkDisabled()) {
                Properties settings = load(settingsFile());
                List<String> rest = new ArrayList<>();
                for (String part : settings.getProperty(DISABLED_KEY, "").split(","))
                    if (!part.isBlank() && !part.strip().equals(FRAMEWORK_ID)) rest.add(part.strip());
                settings.setProperty(DISABLED_KEY, String.join(",", rest));
                store(settingsFile(), settings, "BML settings");
            }
        }
        store(Mods.enabledFile(), enabled, "BML enabled mods");
    }

    /** Patchbay's settings, where its "Disable Mod" list is kept (mods.disabled, comma-separated IDs). */
    private static Path settingsFile() { return Devices.patchbaySettings().resolve("bml.properties"); }
    private static final String DISABLED_KEY = "mods.disabled";

    /** Whether Framework: Themes is set aside with Patchbay's "Disable Mod". */
    static boolean frameworkDisabled() {
        for (String part : load(settingsFile()).getProperty(DISABLED_KEY, "").split(","))
            if (part.strip().equals(FRAMEWORK_ID)) return true;
        return false;
    }

    /** For reports: the chosen theme and the state of Framework: Themes in Patchbay's settings. */
    static String reportLine() {
        String ids = load(selectionFile()).getProperty(SELECTION_KEY, "").trim();
        String tick = load(Mods.enabledFile()).getProperty("mod." + FRAMEWORK_ID, "not set");
        return (ids.isEmpty() ? "none chosen" : ids) + " (Framework: Themes ticked: " + tick + (frameworkDisabled() ? ", disabled in Patchbay" : "") + ")";
    }

    // ---------- the section ----------

    static final class Panel extends JPanel {
        private record Row(Item item, int rank, boolean active) { }

        private final List<Row> rows = new ArrayList<>();
        private final Set<String> checked = new HashSet<>();
        private final AbstractTableModel model = new AbstractTableModel() {
            private final String[] columns = { "", PatchbayLauncher.t("Motyw", "Theme"), PatchbayLauncher.t("Źródło", "Source"), PatchbayLauncher.t("Stan", "Status") };
            @Override public int getRowCount() { return rows.size(); }
            @Override public int getColumnCount() { return columns.length; }
            @Override public String getColumnName(int c) { return columns[c]; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int r, int c) { return c == 0 && !busy; }
            @Override public void setValueAt(Object v, int r, int c) {
                if (c != 0) return;
                if (Boolean.TRUE.equals(v)) checked.add(key(rows.get(r).item())); else checked.remove(key(rows.get(r).item()));
                fireTableCellUpdated(r, c);
                refreshButtons();
            }
            @Override public Object getValueAt(int r, int c) {
                Row row = rows.get(r);
                return switch (c) {
                    case 0 -> checked.contains(key(row.item()));
                    case 1 -> row.item().name();
                    case 2 -> row.item().source();
                    default -> row.active() ? "active|" + PatchbayLauncher.t("aktywny", "active") : switch (row.rank()) {
                        case 0 -> "update|" + PatchbayLauncher.t("aktualizacja", "update");
                        case 1 -> "installed|" + PatchbayLauncher.t("zainstalowany", "installed");
                        default -> browse ? "new|" + PatchbayLauncher.t("pobierz", "get") : "new|" + PatchbayLauncher.t("nowy", "new");
                    };
                };
            }
        };
        private final JTable table = new JTable(model);
        /** My gear (false): only the installed themes. Browse (true): every theme. */
        private boolean browse;

        /** My gear (false) or Browse (true); see browse. */
        void browseMode(boolean on) {
            if (on == browse) return;
            browse = on;
            if (loaded) rebuild();
        }
        private final JLabel subtitle = Theme.label(" ", Theme.text(14f), Theme.MUTED);

        /** The counts over the list (Bitwig, compatible, installed, updates), shown beside the tabs above the page. */
        JLabel counts() { return subtitle; }
        private final JPanel details = new Theme.Card(new BorderLayout(), Theme.FRAME);
        private final JButton checkAllButton = Theme.button(" ", "secondary");
        private final JButton installButton = Theme.button(" ", "primary");
        private final JButton removeButton = Theme.button(PatchbayLauncher.t("Odinstaluj", "Uninstall"), "danger");
        private final JButton folderButton = Theme.button(PatchbayLauncher.t("Pokaż folder", "Show folder"), "secondary");
        private final JButton refreshButton = Theme.button(PatchbayLauncher.t("Odśwież", "Refresh"), "secondary");
        private final JButton addFileButton = Theme.button(PatchbayLauncher.t("Dodaj plik…", "Add a file…"), "secondary");
        private final JLabel status = Theme.label(" ", Theme.text(14f), Theme.MUTED);
        /** The progress bar under the keys under the list. */
        private final Theme.Progress progress = new Theme.Progress();
        private final Map<String, BufferedImage> previews = new HashMap<>();
        private List<Item> items = List.of();
        private boolean busy, loaded;
        private String shownPreview;
        /** A theme to select at the next rebuild (the one just added from a file). */
        private String selectNext;

        private static String key(Item i) { return i.repo() + "/" + i.bte().path(); }

        Panel() {
            super(new BorderLayout());
            Theme.styleTable(table);
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.getColumnModel().getColumn(0).setMinWidth(40);
            table.getColumnModel().getColumn(0).setMaxWidth(40);
            table.getColumnModel().getColumn(1).setPreferredWidth(220);
            table.getColumnModel().getColumn(2).setPreferredWidth(180);
            table.getColumnModel().getColumn(3).setMinWidth(140);
            table.getColumnModel().getColumn(3).setMaxWidth(150);
            table.getColumnModel().getColumn(3).setCellRenderer(Theme.pillCells());
            table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showSelected(); });

            details.setBorder(new EmptyBorder(18, 18, 18, 18));

            JComponent body = Theme.split(Theme.row(8, addFileButton), checkAllButton, Theme.framed(table), null, refreshButton, details,
                status, removeButton, Theme.row(8, folderButton, installButton), Theme.connectionKey(), progress);
            add(Theme.listPage(PatchbayLauncher.t("Motywy", "Themes"), subtitle, null, body, null, null), BorderLayout.CENTER);

            checkAllButton.addActionListener(e -> checkAll());
            installButton.addActionListener(e -> installChecked());
            removeButton.addActionListener(e -> removeThemes(checkedRows()));
            refreshButton.addActionListener(e -> reload());
            addFileButton.setToolTipText(PatchbayLauncher.t("Dodaj motyw z pliku .bte na tym komputerze (tylko motywy dla Bitwiga 6)",
                "Add a theme from a .bte file on this computer (themes for Bitwig 6 only)"));
            addFileButton.addActionListener(e -> addFile());
            folderButton.addActionListener(e -> {
                Path c = components();
                if (c == null) return;
                try { Files.createDirectories(c); } catch (IOException ignored) { }
                Platform.open(c.toString());
            });
            showSelected();
            refreshButtons();
        }

        void shown() { if (!loaded) reload(); }
        void sourcesChanged() { if (loaded) reload(); }
        /** Patchbay was installed or updated: its components/ folder changed. */
        void patchbayChanged() { if (loaded) rebuild(); }

        void reload() {
            if (busy) return;
            loaded = true;
            setBusy(true, PatchbayLauncher.t("Pobieranie listy motywów…", "Loading the theme list…"));
            new Thread(() -> {
                try {
                    List<String> failed = new ArrayList<>();
                    List<Item> found = fetch(failed);
                    SwingUtilities.invokeLater(() -> { items = found; setBusy(false, failedNote(failed)); rebuild(); });
                } catch (IOException | RuntimeException ex) {
                    SwingUtilities.invokeLater(() -> setBusy(false, String.valueOf(ex.getMessage())));
                }
            }, "themes-list").start();
        }

        /** Installed state and the active theme are read off the event thread (hashing files). */
        private void rebuild() {
            List<Item> shown = items;
            Path components = components();
            boolean gear = !browse;
            new Thread(() -> {
                String active = activeId();
                List<Row> fresh = new ArrayList<>();
                List<Item> every = new ArrayList<>(shown);
                every.addAll(localThemes(components, shown));
                for (Item i : every) {
                    int rank = rank(components, i);
                    if (gear && rank == 2) continue; // My gear: only what is installed
                    fresh.add(new Row(i, rank, rank != 2 && active != null && active.equals(idOf(components, i))));
                }
                fresh.sort(Comparator.comparing((Row r) -> !r.active()).thenComparingInt(Row::rank)
                    .thenComparing(r -> r.item().name(), String.CASE_INSENSITIVE_ORDER));
                SwingUtilities.invokeLater(() -> {
                    if (gear != !browse) return; // switched between My gear and Browse meanwhile: that rebuild shows the list
                    String keep = table.getSelectedRow() >= 0 && table.getSelectedRow() < rows.size() ? key(rows.get(table.getSelectedRow()).item()) : null;
                    rows.clear();
                    rows.addAll(fresh);
                    Set<String> canTick = new HashSet<>();
                    for (Row r : rows) canTick.add(key(r.item()));
                    checked.retainAll(canTick);
                    model.fireTableDataChanged();
                    long have = rows.stream().filter(r -> r.rank() != 2).count();
                    String activeName = rows.stream().filter(Row::active).map(r -> r.item().name()).findFirst().orElse(null);
                    subtitle.setText(components == null ? PatchbayLauncher.t("Najpierw zainstaluj Patchbay.", "Install Patchbay first.")
                        : PatchbayLauncher.t("Na liście: ", "Listed: ") + rows.size()
                            + " · " + PatchbayLauncher.t("zainstalowane: ", "installed: ") + have
                            + " · " + (activeName == null ? PatchbayLauncher.t("brak aktywnego motywu", "no active theme")
                                : PatchbayLauncher.t("aktywny: ", "active: ") + activeName));
                    String select = System.getProperty("launcher.select"); // offline test: show this theme's details
                    if (select == null) select = selectNext != null ? selectNext : keep;
                    selectNext = null;
                    int pick = rows.isEmpty() ? -1 : 0;
                    for (int r = 0; select != null && r < rows.size(); r++)
                        if (key(rows.get(r).item()).equals(select) || rows.get(r).item().name().equals(select)) pick = r;
                    if (pick >= 0) table.setRowSelectionInterval(pick, pick);
                    refreshButtons();
                    showSelected();
                });
            }, "themes-rows").start();
        }

        private List<Row> checkable() { return rows.stream().filter(r -> r.rank() != 1).toList(); }
        private List<Row> checkedRows() { return rows.stream().filter(r -> checked.contains(key(r.item()))).toList(); }

        private void checkAll() {
            List<Row> tickable = checkable();
            boolean allTicked = !tickable.isEmpty() && tickable.stream().allMatch(r -> checked.contains(key(r.item())));
            checked.clear();
            if (!allTicked) for (Row r : tickable) checked.add(key(r.item()));
            model.fireTableDataChanged();
            refreshButtons();
        }

        private void refreshButtons() {
            boolean ready = !busy && components() != null;
            List<Row> tickable = checkable();
            List<Row> ticked = checkedRows();
            int toInstall = (int) ticked.stream().filter(r -> r.rank() != 1).count();
            boolean allTicked = !tickable.isEmpty() && tickable.stream().allMatch(r -> checked.contains(key(r.item())));
            checkAllButton.setText(allTicked ? PatchbayLauncher.t("Odznacz wszystkie", "Untick all") : PatchbayLauncher.t("Zaznacz wszystkie", "Tick all"));
            checkAllButton.setEnabled(ready && !tickable.isEmpty());
            installButton.setText(PatchbayLauncher.t("Zainstaluj zaznaczone (", "Install ticked (") + toInstall + ")");
            installButton.setEnabled(ready && toInstall > 0);
            removeButton.setEnabled(ready && ticked.stream().anyMatch(r -> r.rank() != 2));
            folderButton.setEnabled(components() != null);
            addFileButton.setEnabled(ready);
            refreshButton.setEnabled(!busy);
        }

        private void setBusy(boolean b, String text) {
            busy = b;
            status.setText(text == null || text.isEmpty() ? " " : text);
            if (b) progress.run(); else progress.stop();
            refreshButtons();
        }

        private void showSelected() {
            details.removeAll();
            int r = table.getSelectedRow();
            JPanel col = new JPanel();
            col.setOpaque(false);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            if (r < 0 || r >= rows.size()) {
                col.add(Theme.wrapped(PatchbayLauncher.t(
                    "Motyw zmienia kolory Bitwiga. Kliknij motyw na liście, żeby zobaczyć podgląd.",
                    "A theme changes Bitwig's colours. Click a theme in the list to see a preview."), 226, Theme.MUTED, 13f));
                details.add(col, BorderLayout.NORTH);
                details.revalidate();
                details.repaint();
                return;
            }
            Row row = rows.get(r);
            Item item = row.item();
            Theme.Picture preview = new Theme.Picture(282, 280);
            preview.setAlignmentX(LEFT_ALIGNMENT);
            preview.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Podgląd motywu: ", "Theme preview: ") + item.name());
            col.add(preview);
            col.add(Box.createVerticalStrut(14));
            JLabel name = Theme.label(item.name(), Theme.bold(20f), Theme.TEXT);
            name.setAlignmentX(LEFT_ALIGNMENT);
            col.add(name);
            col.add(Box.createVerticalStrut(10));
            JPanel facts = Theme.facts(new String[][] {
                { PatchbayLauncher.t("Stan", "Status"), row.active() ? PatchbayLauncher.t("aktywny w Patchbay", "active in Patchbay")
                    : row.rank() == 2 ? PatchbayLauncher.t("nie zainstalowany", "not installed")
                    : row.rank() == 0 ? PatchbayLauncher.t("jest nowsza wersja", "a newer version is out") : PatchbayLauncher.t("zainstalowany", "installed") },
                { PatchbayLauncher.t("Rozmiar", "Size"), Math.max(1, item.size() / 1024) + " KB" },
                { PatchbayLauncher.t("Źródło", "Source"), item.source() } });
            facts.setAlignmentX(LEFT_ALIGNMENT);
            facts.setMaximumSize(new Dimension(Integer.MAX_VALUE, facts.getPreferredSize().height));
            col.add(facts);
            col.add(Box.createVerticalStrut(10));
            JLabel how = Theme.wrapped(PatchbayLauncher.t(
                "Po zmianie motywu uruchom Bitwiga ponownie z Patchbay (Load).",
                "After changing the theme, start Bitwig again from Patchbay (Load)."), 226, Theme.MUTED, 12f);
            how.setAlignmentX(LEFT_ALIGNMENT);
            col.add(how);
            details.add(Theme.scrolling(col), BorderLayout.CENTER); // a tall preview or a short window: the details scroll, the buttons stay

            JPanel south = new JPanel(new GridLayout(0, 1, 0, 8));
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(12, 0, 0, 0));
            Path components = components();
            if (row.rank() != 2 && components != null) {
                if (!row.active()) {
                    JButton use = Theme.button(PatchbayLauncher.t("Ustaw jako motyw", "Use this theme"), "primary");
                    use.setEnabled(!busy);
                    use.addActionListener(e -> choose(item, components));
                    south.add(use);
                } else {
                    JButton off = Theme.button(PatchbayLauncher.t("Wyłącz motywy", "Turn themes off"), "secondary");
                    off.setEnabled(!busy);
                    off.addActionListener(e -> turnOff());
                    south.add(off);
                }
                JButton delete = Theme.button(PatchbayLauncher.t("Odinstaluj", "Uninstall"), "danger");
                delete.setEnabled(!busy);
                delete.addActionListener(e -> removeThemes(List.of(row)));
                south.add(delete);
            }
            if (!item.isLocal()) {
                JButton page = Theme.button(PatchbayLauncher.t("Strona projektu", "Project page"), "secondary");
                page.addActionListener(e -> Platform.open("https://github.com/" + item.repo()
                    + (item.isFolder() ? "/tree/HEAD/" + item.folder().replace(" ", "%20") : "")));
                south.add(page);
            }
            details.add(south, BorderLayout.SOUTH);
            details.revalidate();
            details.repaint();

            if (item.preview() == null) {
                // no screenshot with the theme: a picture of its own colours, when the theme is on this computer
                Path file = bteOnDisk(components(), item);
                if (file != null) {
                    try { preview.setImage(drawnPreview(Files.readString(file, StandardCharsets.ISO_8859_1))); }
                    catch (IOException | RuntimeException ignored) { /* no picture then */ }
                }
                return;
            }
            String k = item.repo() + "/" + item.preview();
            shownPreview = k;
            BufferedImage have = previews.get(k);
            if (have != null) { preview.setImage(have); return; }
            new Thread(() -> {
                BufferedImage icon = loadPreview(item);
                SwingUtilities.invokeLater(() -> {
                    if (icon != null) previews.put(k, icon);
                    if (k.equals(shownPreview)) { preview.setImage(icon); details.revalidate(); }
                });
            }, "themes-preview").start();
        }

        private BufferedImage loadPreview(Item item) {
            try {
                BufferedImage img;
                if (fixtures() != null) {
                    Path f = fixtures().resolve(item.repo().replace('/', '_')).resolve(item.preview());
                    if (!Files.isRegularFile(f)) return null;
                    img = ImageIO.read(f.toFile());
                } else {
                    Path temp = Files.createTempFile("patchbay-theme", ".img");
                    try {
                        PatchbayLauncher.download(Devices.rawUrl(item.repo(), item.preview()), temp, null);
                        img = ImageIO.read(temp.toFile());
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                }
                if (img == null) return null;
                return Theme.shrink(img, 640);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }

        /** Patchbay reads its settings when it starts and writes them when it closes, so it must be closed here. */
        private boolean patchbayClosed() {
            if (!Platform.patchbayRunning()) return true;
            JOptionPane.showMessageDialog(this, PatchbayLauncher.t(
                    "Zamknij okno Patchbay, a potem spróbuj ponownie.", "Close the Patchbay window, then try again."),
                "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            return false;
        }

        private void choose(Item item, Path components) {
            if (!patchbayClosed()) return;
            try {
                Themes.choose(idOf(components, item));
                status.setText(PatchbayLauncher.t("Ustawiono motyw „", "Theme set: \"") + item.name()
                    + PatchbayLauncher.t("”. Uruchom Patchbay i kliknij Load.", "\". Start Patchbay and click Load."));
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
            rebuild();
        }

        private void turnOff() {
            if (!patchbayClosed()) return;
            try {
                Themes.choose(null);
                status.setText(PatchbayLauncher.t("Motywy wyłączone. Bitwig wróci do swoich kolorów po ponownym starcie.",
                    "Themes are off. Bitwig gets its own colours back at the next start."));
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
            rebuild();
        }

        /** Deletes installed themes from Patchbay; when the active one goes, themes are turned off. */
        private void removeThemes(List<Row> chosen) {
            Path components = components();
            List<Row> mine = chosen.stream().filter(r -> r.rank() != 2).toList();
            if (mine.isEmpty() || components == null) return;
            List<String> names = mine.stream().map(r -> r.item().name()).limit(8).toList();
            String named = mine.size() == 1 ? names.get(0)
                : mine.size() + PatchbayLauncher.t(" motywów: ", " themes: ") + String.join(", ", names) + (mine.size() > 8 ? ", …" : "");
            String question = PatchbayLauncher.t("Odinstalować ", "Uninstall ") + named + "?\n\n"
                + PatchbayLauncher.t("Pliki zostaną usunięte z Patchbay. Żeby przywrócić motyw, trzeba go zainstalować ponownie.",
                    "The files are deleted from Patchbay. To bring a theme back, install it again.");
            String remove = PatchbayLauncher.t("Odinstaluj", "Uninstall"), cancel = PatchbayLauncher.t("Anuluj", "Cancel");
            if (JOptionPane.showOptionDialog(this, Theme.message(question), "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                    null, new String[] { remove, cancel }, cancel) != 0) return;
            boolean active = mine.stream().anyMatch(Row::active);
            if (active && !patchbayClosed()) return;
            try {
                for (Row r : mine) Themes.remove(target(components, r.item()));
                for (Row r : mine) checked.remove(key(r.item()));
                if (active) Themes.choose(null);
                status.setText(PatchbayLauncher.t("Odinstalowano: ", "Uninstalled: ") + named);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
            rebuild();
        }

        /** Picks a .bte file on this computer and adds it, if it is a theme for Bitwig 6. */
        private void addFile() {
            Path components = components();
            if (busy || components == null) return;
            FileDialog pick = new FileDialog((Frame) SwingUtilities.getWindowAncestor(this),
                PatchbayLauncher.t("Wybierz plik motywu (.bte)", "Choose a theme file (.bte)"), FileDialog.LOAD);
            pick.setFilenameFilter((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".bte"));
            if (Platform.WINDOWS) pick.setFile("*.bte");
            pick.setVisible(true);
            // when the system's file window closes, the keyboard focus would land on the first tab; it stays in this list
            SwingUtilities.invokeLater(table::requestFocusInWindow);
            if (pick.getFile() == null) return;
            Path file = Path.of(pick.getDirectory(), pick.getFile());
            try {
                Path target = localTarget(components, file);
                if (Files.exists(target)) {
                    int answer = JOptionPane.showConfirmDialog(this,
                        PatchbayLauncher.t("Motyw o tej nazwie już jest w Patchbay. Zastąpić go?", "A theme with this name is already in Patchbay. Replace it?"),
                        "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
                    if (answer != JOptionPane.OK_OPTION) return;
                }
                Themes.addFile(components, file);
                status.setText(PatchbayLauncher.t("Dodano. Kliknij „Ustaw jako motyw”, żeby go włączyć.", "Added. Click \"Use this theme\" to turn it on."));
                selectNext = stem(file.getFileName().toString());
            } catch (IOException | RuntimeException ex) {
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
            }
            rebuild();
        }

        private void installChecked() {
            List<Item> picks = checkedRows().stream().filter(r -> r.rank() != 1).map(Row::item).toList();
            Path components = components();
            if (picks.isEmpty() || components == null) return;
            setBusy(true, "");
            new Thread(() -> {
                try {
                    for (Item item : picks) {
                        SwingUtilities.invokeLater(() -> status.setText(PatchbayLauncher.t("Instalowanie: ", "Installing: ") + item.name()));
                        install(components, item, (repo, path, target) -> {
                            Path fx = fixtures();
                            if (fx != null) Files.copy(fx.resolve(repo.replace('/', '_')).resolve(path), target, StandardCopyOption.REPLACE_EXISTING);
                            else PatchbayLauncher.download(Devices.rawUrl(repo, path), target, null);
                        });
                    }
                    SwingUtilities.invokeLater(() -> {
                        checked.clear();
                        setBusy(false, picks.size() == 1
                            ? PatchbayLauncher.t("Zainstalowano. Kliknij „Ustaw jako motyw”, żeby go włączyć.", "Installed. Click \"Use this theme\" to turn it on.")
                            : PatchbayLauncher.t("Zainstalowano. Wybierz motyw i kliknij „Ustaw jako motyw”.", "Installed. Pick a theme and click \"Use this theme\"."));
                        rebuild();
                    });
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> {
                        setBusy(false, "");
                        rebuild();
                        JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                    });
                }
            }, "themes-install").start();
        }
    }
}

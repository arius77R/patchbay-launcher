import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where the launcher gets things: GitHub repositories in three groups. Patchbay comes from one
 * repository at a time (its releases), mods from the releases of any number of repositories,
 * devices from the files of any number of repositories. The built-in sources can be switched off
 * but not removed; the user's own are kept in sources.json in the launcher's folder.
 */
final class Sources {
    private Sources() { }

    static final String PATCHBAY = "patchbay", MODS = "mods", DEVICES = "devices", THEMES = "themes";
    static final List<String> GROUPS = List.of(PATCHBAY, MODS, DEVICES, THEMES);

    /** filter: a file pattern for releases (* = any text; for Patchbay it marks the version), a folder for devices and themes. */
    record Source(String id, String group, String repo, String filter, boolean builtin, boolean enabled) {
        Source withEnabled(boolean on) { return new Source(id, group, repo, filter, builtin, on); }
    }

    static final List<Source> BUILTIN = List.of(
        new Source("patchbay", PATCHBAY, "shaboogen-dev/Patchbay", Platform.releasePattern(), true, true),
        new Source("mods-shaboogen", MODS, "shaboogen-dev/Mods", "*.zip", true, true),
        new Source("mods-polarity", MODS, "polarity/bitwig-mods", "*.zip", true, true),
        new Source("devices-polarity", DEVICES, "polarity/bitwig-devices", "", true, true),
        new Source("themes-csabacsaba", THEMES, "csabacsaba/bw6themes", "", true, true));

    static Path file() { return PatchbayLauncher.data().resolve("sources.json"); }

    /** The built-in source with this ID as the launcher ships it, or null. */
    static Source original(String id) {
        return BUILTIN.stream().filter(b -> b.id().equals(id)).findFirst().orElse(null);
    }

    /** A built-in source the user has changed (group, repository or files). */
    static boolean changed(Source s) {
        Source o = s.builtin() ? original(s.id()) : null;
        return o != null && !(o.group().equals(s.group()) && o.repo().equals(s.repo()) && o.filter().equals(s.filter()));
    }

    /** IDs of the built-in sources the user removed. */
    static Set<String> removedBuiltins() {
        Set<String> out = new HashSet<>();
        for (Source b : BUILTIN) out.add(b.id());
        for (Source s : all()) out.remove(s.id());
        return out;
    }

    /**
     * Built-in sources first (with the user's on/off and changes; removed ones left out), then the user's own, in the order added.
     */
    static List<Source> all() {
        Map<String, Boolean> switched = new HashMap<>();
        Map<String, Source> changes = new HashMap<>();
        Set<String> removed = new HashSet<>();
        List<Source> own = new ArrayList<>();
        try {
            if (Files.isRegularFile(file())) {
                Map<String, Object> root = Mods.Json.object(Mods.Json.parse(Files.readString(file())));
                for (Object o : Mods.Json.array(root.get("sources"))) {
                    Map<String, Object> m = Mods.Json.object(o);
                    String id = Mods.Json.text(m, "id"), group = Mods.Json.text(m, "group"), repo = Mods.Json.text(m, "repo");
                    boolean on = !Boolean.FALSE.equals(m.get("enabled"));
                    if (id == null) continue;
                    if (Boolean.TRUE.equals(m.get("builtin"))) {
                        if (Boolean.TRUE.equals(m.get("removed"))) { removed.add(id); continue; }
                        switched.put(id, on);
                        Source shipped = original(id);
                        if (shipped != null && repo != null && normalizeRepo(repo) != null) {
                            String g = group != null && GROUPS.contains(group) ? group : shipped.group(), f = Mods.Json.text(m, "filter");
                            changes.put(id, new Source(id, g, normalizeRepo(repo), f == null ? shipped.filter() : f, true, on));
                        }
                        continue;
                    }
                    if (group == null || !GROUPS.contains(group) || repo == null || normalizeRepo(repo) == null) continue;
                    String filter = Mods.Json.text(m, "filter");
                    own.add(new Source(id, group, normalizeRepo(repo), filter == null ? "" : filter, false, on));
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            // a broken file falls back to the built-in sources
        }
        List<Source> out = new ArrayList<>();
        for (Source b : BUILTIN) {
            if (removed.contains(b.id())) continue;
            out.add(changes.getOrDefault(b.id(), b).withEnabled(switched.getOrDefault(b.id(), true)));
        }
        out.addAll(own);
        return out;
    }

    /** Saves the list; a built-in source missing from it is saved as removed, a changed one with its changes. */
    static void save(List<Source> sources) throws IOException {
        List<Object> list = new ArrayList<>();
        Set<String> present = new HashSet<>();
        for (Source s : sources) {
            present.add(s.id());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id());
            m.put("builtin", s.builtin());
            m.put("enabled", s.enabled());
            if (!s.builtin() || changed(s)) {
                m.put("group", s.group());
                m.put("repo", s.repo());
                m.put("filter", s.filter());
            }
            list.add(m);
        }
        for (Source b : BUILTIN) {
            if (present.contains(b.id())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", b.id());
            m.put("builtin", true);
            m.put("removed", true);
            list.add(m);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", 1.0);
        root.put("sources", list);
        Files.createDirectories(file().getParent());
        Path temp = file().resolveSibling("sources.json.tmp");
        Files.writeString(temp, Mods.Json.write(root) + "\n");
        Files.move(temp, file(), StandardCopyOption.REPLACE_EXISTING);
    }

    // ---------- recommended sources ----------

    // ---------- sources whose repository is gone ----------

    /** "group repo" of the sources GitHub said don't exist (HTTP 404) the last time each was read. */
    private static final Set<String> MISSING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Runs (on the event thread) when the set above changes, so the Sources section can show it. */
    static volatile Runnable missingChanged = () -> { };

    /** Notes what reading a source's repository said: gone (404) or there; anything else (no network, rate limit) leaves it as it was. */
    static void answered(String group, String repo, IOException failure) {
        String key = group + " " + repo.toLowerCase(Locale.ROOT);
        boolean change = failure instanceof PatchbayLauncher.Gone ? MISSING.add(key) : failure == null && MISSING.remove(key);
        if (change) SwingUtilities.invokeLater(missingChanged);
    }

    static boolean missing(Source s) { return MISSING.contains(s.group() + " " + s.repo().toLowerCase(Locale.ROOT)); }

    static Set<String> missingRepos(String group) {
        Set<String> out = new HashSet<>();
        for (Source s : enabled(group)) if (missing(s)) out.add(s.repo());
        return out;
    }

    /** The list of sources the launcher's author keeps on GitHub: sources.json in this repository (Recommended). */
    static final String LIST_REPO = "arius77R/bitwig-mods-list";

    /** A repository on GitHub to add as a source: from the author's list or found by its topic. */
    record Suggestion(String group, String repo, String note) { }

    /**
     * Every source on the author's list (LIST_REPO/sources.json), the ones the user has too. The list lives
     * on GitHub, so a new source reaches everyone without a new launcher version. No list there yet means
     * none: an empty list, not an error.
     */
    static List<Suggestion> listed() throws IOException {
        String f = System.getProperty("launcher.fixtures"); // offline test
        String json;
        if (f != null) {
            Path fx = Path.of(f).resolve("launcher-sources.json");
            if (!Files.isRegularFile(fx)) return List.of();
            json = Files.readString(fx);
        } else {
            try {
                json = PatchbayLauncher.httpText("https://raw.githubusercontent.com/" + LIST_REPO + "/HEAD/sources.json");
            } catch (IOException none) {
                if (String.valueOf(none.getMessage()).contains("HTTP 404")) return List.of();
                throw none;
            }
        }
        Set<String> seen = new HashSet<>();
        List<Suggestion> out = new ArrayList<>();
        for (Object o : Mods.Json.array(Mods.Json.object(Mods.Json.parse(json)).get("sources"))) {
            Map<String, Object> m = Mods.Json.object(o);
            String group = Mods.Json.text(m, "group"), repo = normalizeRepo(String.valueOf(Mods.Json.text(m, "repo")));
            if (group == null || group.equals(PATCHBAY) || !GROUPS.contains(group) || repo == null) continue;
            if (seen.add(group + " " + repo.toLowerCase(Locale.ROOT))) out.add(new Suggestion(group, repo, Mods.Json.text(m, "note")));
        }
        return out;
    }

    /**
     * What a repository's author withdrew because it causes problems (withdrawn.json at its top, PUBLISHING):
     * mod ids ("mods") or device file names ("devices") with the reason. Empty when there is no such file or
     * it can't be had.
     */
    static Map<String, String> withdrawn(String repo, String list) {
        Map<String, String> out = new HashMap<>();
        try {
            String f = System.getProperty("launcher.fixtures"); // offline test
            String json;
            if (f != null) {
                Path fx = Path.of(f).resolve(repo.replace('/', '_') + ".withdrawn.json");
                if (!Files.isRegularFile(fx)) return out;
                json = Files.readString(fx);
            } else {
                json = PatchbayLauncher.httpText("https://raw.githubusercontent.com/" + repo + "/HEAD/withdrawn.json");
            }
            for (Object o : Mods.Json.array(Mods.Json.object(Mods.Json.parse(json)).get(list))) {
                Map<String, Object> m = Mods.Json.object(o);
                String id = Mods.Json.text(m, list.equals("mods") ? "id" : "file"), reason = Mods.Json.text(m, "reason");
                if (id != null && !id.isBlank()) out.put(id.strip(), reason == null ? "" : reason.strip());
            }
        } catch (IOException | RuntimeException none) {
            // no withdrawn.json (404) or not readable: nothing withdrawn
        }
        return out;
    }

    /** A link an author gives in links.json: what the key says and where it goes. */
    record Link(String label, String url) { }

    /** The most links shown for one mod or device. */
    static final int MOST_LINKS = 3;

    /** links.json of each repository read so far: "all", "mod:<id>" or "device:<file>" to its links. */
    private static final Map<String, Map<String, List<Link>>> LINKS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Reads a repository's links.json at its top (PUBLISHING): "all" for everything from it and "devices" by
     * file name, each a list of { "label", "url" }. A mod's own links are in its folder (modLinks). Only https
     * addresses with a label count. Kept until the next read; nothing when there is no such file or it can't be had.
     */
    static void readLinks(String repo) {
        Map<String, List<Link>> out = new HashMap<>();
        try {
            String f = System.getProperty("launcher.fixtures"); // offline test
            String json = null;
            if (f != null) {
                Path fx = Path.of(f).resolve(repo.replace('/', '_') + ".links.json");
                if (Files.isRegularFile(fx)) json = Files.readString(fx);
            } else {
                json = PatchbayLauncher.httpText("https://raw.githubusercontent.com/" + repo + "/HEAD/links.json");
            }
            if (json != null) {
                Map<String, Object> top = Mods.Json.object(Mods.Json.parse(json));
                out.put("all", linkList(top.get("all"), repo, ""));
                if (top.get("devices") instanceof Map<?, ?> byName)
                    for (Map.Entry<?, ?> e : byName.entrySet()) out.put("device:" + String.valueOf(e.getKey()).strip(), linkList(e.getValue(), repo, ""));
            }
        } catch (IOException | RuntimeException none) {
            // no links.json (404) or not readable: no links
        }
        Map<String, List<Link>> kept = LINKS.computeIfAbsent(repo.toLowerCase(Locale.ROOT), k -> new java.util.concurrent.ConcurrentHashMap<>());
        kept.keySet().removeIf(k -> !k.startsWith("mod:")); // a mod's own links stay; the top file's are replaced
        kept.putAll(out);
    }

    /** Links from a list of { "label", "url" }: an https address, or a file's path in the repository from folder (the mod's or its top). */
    private static List<Link> linkList(Object o, String repo, String folder) {
        List<Link> out = new ArrayList<>();
        if (o == null) return out;
        for (Object e : Mods.Json.array(o)) {
            if (!(e instanceof Map)) continue;
            Map<String, Object> m = Mods.Json.object(e);
            String label = Mods.Json.text(m, "label"), url = Mods.Json.text(m, "url");
            if (label == null || label.isBlank() || url == null) continue;
            url = url.strip();
            if (!url.toLowerCase(Locale.ROOT).startsWith("https://")) url = fileUrl(repo, folder + url);
            if (url == null) continue;
            label = label.strip();
            out.add(new Link(label.length() > 40 ? label.substring(0, 40) : label, url));
        }
        return out;
    }

    /** The GitHub page of a file in a repository, by its path there; null for anything that isn't a plain path inside it. */
    static String fileUrl(String repo, String path) {
        if (repo == null || path == null) return null;
        String p = path.strip().replace('\\', '/');
        while (p.startsWith("./")) p = p.substring(2);
        if (p.isEmpty() || p.startsWith("/") || p.contains("://") || p.contains(":") || Arrays.asList(p.split("/")).contains("..")) return null;
        StringBuilder b = new StringBuilder("https://github.com/" + repo + "/blob/HEAD");
        for (String part : p.split("/")) if (!part.isEmpty()) b.append('/').append(java.net.URLEncoder.encode(part, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"));
        return b.toString();
    }

    /**
     * A mod's own links: links.json in its folder, next to its mod.json ({ "links": [ { "label", "url" } ] }).
     * Read once per run; empty when there is none or it can't be had.
     */
    static List<Link> modLinks(String repo, String id) {
        String key = repo.toLowerCase(Locale.ROOT);
        Map<String, List<Link>> all = LINKS.computeIfAbsent(key, k -> new java.util.concurrent.ConcurrentHashMap<>());
        List<Link> have = all.get("mod:" + id);
        if (have != null) return have;
        List<Link> got = List.of();
        try {
            String f = System.getProperty("launcher.fixtures"); // offline test
            String json = null;
            if (f != null) {
                Path fx = Path.of(f).resolve(repo.replace('/', '_') + "." + id + ".links.json");
                if (Files.isRegularFile(fx)) json = Files.readString(fx);
            } else {
                json = PatchbayLauncher.httpText("https://raw.githubusercontent.com/" + repo + "/HEAD/" + id + "/links.json");
            }
            if (json != null) {
                Map<String, Object> top = Mods.Json.object(Mods.Json.parse(json));
                got = linkList(top.get("links"), repo, id + "/");
                String preview = Mods.Json.text(top, "preview");
                if (preview != null && fileUrl(repo, id + "/" + preview) != null) PREVIEWS.put(key + " " + id, preview.strip());
            }
        } catch (IOException | RuntimeException none) {
            // no links.json in the mod's folder (404) or not readable: no links
        }
        all.put("mod:" + id, got);
        return got;
    }

    /** The picture a mod's links.json names ("preview", a path in its folder), by "repo id". */
    private static final Map<String, String> PREVIEWS = new java.util.concurrent.ConcurrentHashMap<>();

    /** The path of a mod's picture in its folder: what its links.json names, else preview.png. Read its links first. */
    static String modPreview(String repo, String id) {
        return PREVIEWS.getOrDefault(repo.toLowerCase(Locale.ROOT) + " " + id, "preview.png");
    }

    /** Whether a mod's own links have been read. */
    static boolean modLinksRead(String repo, String id) {
        Map<String, List<Link>> all = LINKS.get(repo.toLowerCase(Locale.ROOT));
        return all != null && all.containsKey("mod:" + id);
    }

    /** The links for one mod ("mod", its id) or device ("device", its file name): its own first, then the repository's; at most MOST_LINKS. */
    static List<Link> links(String repo, String kind, String name) {
        Map<String, List<Link>> all = repo == null ? null : LINKS.get(repo.toLowerCase(Locale.ROOT));
        if (all == null) return List.of();
        List<Link> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String key : new String[] { kind + ":" + name, "all" })
            for (Link l : all.getOrDefault(key, List.of()))
                if (out.size() < MOST_LINKS && seen.add(l.url())) out.add(l);
        return out;
    }

    /** GitHub topics an author puts on a repository so the launcher lists it (PUBLISHING), and the group each stands for. */
    static final Map<String, String> TOPICS = new LinkedHashMap<>(Map.of("patchbay-mod", MODS, "patchbay-devices", DEVICES, "patchbay-themes", THEMES));

    /**
     * Repositories on GitHub with one of the launcher's topics, with their description, the ones the user
     * has too. A topic that can't be searched is skipped unless all fail.
     */
    static List<Suggestion> discovered() throws IOException {
        String f = System.getProperty("launcher.fixtures"); // offline test
        Set<String> seen = new HashSet<>();
        List<Suggestion> out = new ArrayList<>();
        IOException failed = null;
        int searched = 0;
        for (Map.Entry<String, String> topic : TOPICS.entrySet()) {
            String json;
            try {
                if (f != null) {
                    Path fx = Path.of(f).resolve("launcher-topic-" + topic.getKey() + ".json");
                    json = Files.isRegularFile(fx) ? Files.readString(fx) : "{\"items\":[]}";
                } else {
                    json = PatchbayLauncher.httpText("https://api.github.com/search/repositories?q=topic:" + topic.getKey() + "&sort=updated&per_page=100");
                }
                searched++;
            } catch (IOException ex) {
                failed = ex;
                continue;
            }
            for (Object o : Mods.Json.array(Mods.Json.object(Mods.Json.parse(json)).get("items"))) {
                Map<String, Object> m = Mods.Json.object(o);
                String repo = normalizeRepo(String.valueOf(Mods.Json.text(m, "full_name")));
                if (repo == null || Boolean.TRUE.equals(m.get("archived")) || Boolean.TRUE.equals(m.get("fork"))) continue;
                if (seen.add(topic.getValue() + " " + repo.toLowerCase(Locale.ROOT))) out.add(new Suggestion(topic.getValue(), repo, Mods.Json.text(m, "description")));
            }
        }
        if (searched == 0 && failed != null) throw failed;
        out.sort(Comparator.comparing((Suggestion x) -> GROUPS.indexOf(x.group())).thenComparing(x -> x.repo().toLowerCase(Locale.ROOT)));
        return out;
    }

    /** Adds a recommended source, switched on, with the usual files for its group. */
    static void add(Suggestion s) throws IOException {
        List<Source> list = new ArrayList<>(all());
        list.add(new Source("own-" + System.currentTimeMillis(), s.group(), s.repo(), inRepository(s.group()) ? "" : "*.zip", false, true));
        save(list);
    }

    static List<Source> enabled(String group) {
        return all().stream().filter(s -> s.group().equals(group) && s.enabled()).toList();
    }

    /** The one Patchbay source in use; the built-in one when none is switched on. */
    static Source patchbay() {
        List<Source> on = enabled(PATCHBAY);
        return on.isEmpty() ? BUILTIN.get(0) : on.get(0);
    }

    static final Pattern REPO = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})/[A-Za-z0-9._-]{1,100}");

    /** "owner/name" from what the user typed or pasted (a github.com link works too); null when it isn't one. */
    static String normalizeRepo(String typed) {
        if (typed == null) return null;
        String s = typed.strip();
        s = s.replaceFirst("^(?i)(https?://)?(www\\.)?github\\.com/", "");
        s = s.replaceFirst("\\.git$", "");
        String[] parts = s.split("/");
        if (parts.length < 2) return null;
        String repo = parts[0] + "/" + parts[1];
        return REPO.matcher(repo).matches() ? repo : null;
    }

    /** A file pattern as a regular expression; each * becomes a group. Null for an empty pattern. */
    static Pattern glob(String pattern) {
        if (pattern == null || pattern.isBlank()) return null;
        String[] parts = pattern.strip().split("\\*", -1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) b.append("(.+?)");
            if (!parts[i].isEmpty()) b.append(Pattern.quote(parts[i]));
        }
        return Pattern.compile(b.toString());
    }

    static String groupName(String group) {
        return switch (group) {
            case PATCHBAY -> "Patchbay";
            case MODS -> PatchbayLauncher.t("Mods");
            case THEMES -> PatchbayLauncher.t("Themes");
            default -> PatchbayLauncher.t("Devices");
        };
    }

    static String describe(Source s) {
        String where = inRepository(s.group())
            ? PatchbayLauncher.t("Files in the repository")
                + (s.filter().isBlank() ? "" : " · " + s.filter())
            : PatchbayLauncher.t("Releases") + " · " + s.filter();
        return (s.builtin() ? changed(s) ? PatchbayLauncher.t("Changed by you · ") : "" : PatchbayLauncher.t("Added by you · ")) + where;
    }

    /** Devices and themes are files in the repository itself; Patchbay and mods come from releases. */
    static boolean inRepository(String group) { return group.equals(DEVICES) || group.equals(THEMES); }

    /** Authors written in the files of each repository's mods and devices: repository → item → author. */
    private static final Map<String, Map<String, String>> AUTHORS = new java.util.concurrent.ConcurrentHashMap<>();

    /** A mod's or device's file names its author (item: "mod:<id>" or "device:<path>"). */
    static void authorSeen(String repo, String item, String author) {
        if (repo == null || author == null || author.isBlank()) return;
        AUTHORS.computeIfAbsent(repo, r -> new java.util.concurrent.ConcurrentHashMap<>()).put(item, author.strip());
    }

    /** The author most of a repository's mods and devices name; null until one of them has been read. */
    static String authorOf(String repo) {
        Map<String, String> seen = AUTHORS.get(repo);
        if (seen == null || seen.isEmpty()) return null;
        Map<String, Long> count = new java.util.HashMap<>();
        for (String a : seen.values()) count.merge(a, 1L, Long::sum);
        return count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    /** What GitHub says about a repository: who owns it, what it is, when it last changed. */
    record RepoInfo(String owner, String description, String changed, int stars, String license, boolean isPrivate) { }

    /** Repositories GitHub said are private (seen with the user's token), and those already asked about in this run. */
    private static final Set<String> PRIVATE = java.util.concurrent.ConcurrentHashMap.newKeySet(), ASKED_PRIVATE = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static boolean isPrivate(String repo) { return PRIVATE.contains(repo.toLowerCase(java.util.Locale.ROOT)); }

    /** Asks GitHub once per run, in the background, whether a source the user added is private; then runs changed. */
    static void checkPrivate(String repo, Runnable changed) {
        if (!GitHubToken.present() || !ASKED_PRIVATE.add(repo.toLowerCase(java.util.Locale.ROOT))) return;
        new Thread(() -> {
            try {
                if (repoInfo(repo).isPrivate() && PRIVATE.add(repo.toLowerCase(java.util.Locale.ROOT))) SwingUtilities.invokeLater(changed);
            } catch (IOException | RuntimeException ignored) { }
        }, "private-source").start();
    }

    static RepoInfo repoInfo(String repo) throws IOException {
        String f = System.getProperty("launcher.fixtures"); // offline test
        String json = f != null ? Files.readString(Path.of(f).resolve("launcher-repo-" + repo.replace('/', '_') + ".json"))
            : PatchbayLauncher.httpText("https://api.github.com/repos/" + repo);
        Map<String, Object> m = Mods.Json.object(Mods.Json.parse(json));
        Map<String, Object> owner = m.get("owner") instanceof Map<?, ?> ? Mods.Json.object(m.get("owner")) : Map.of();
        Map<String, Object> licence = m.get("license") instanceof Map<?, ?> ? Mods.Json.object(m.get("license")) : Map.of();
        String pushed = Mods.Json.text(m, "pushed_at");
        return new RepoInfo(Objects.requireNonNullElse(Mods.Json.text(owner, "login"), repo.substring(0, repo.indexOf('/'))),
            Mods.Json.text(m, "description"), pushed == null || pushed.length() < 10 ? null : pushed.substring(0, 10),
            m.get("stargazers_count") instanceof Number n ? n.intValue() : 0, Mods.Json.text(licence, "spdx_id"),
            Boolean.TRUE.equals(m.get("private")));
    }

    /** What a repository holds for its group: how many mods, devices or themes (0: nothing the launcher can use), or, for a list of theme repositories, how many it links to. */
    record Holds(int count, boolean list) { }

    static Holds found(Suggestion x) throws IOException {
        return switch (x.group()) {
            case MODS -> new Holds(Mods.parseCatalog(Mods.releasePages(x.repo(), System.getProperty("launcher.fixtures")).get(0), x.repo(), glob("*.zip")).size(), false);
            case THEMES -> {
                int own = Themes.fetchRepo(x.repo(), "", false).size();
                yield own > 0 ? new Holds(own, false) : new Holds(Themes.listLinks(x.repo()), true);
            }
            default -> new Holds(Devices.fetchRepo(x.repo(), "").size(), false);
        };
    }

    /** What the repository holds for this group, in a sentence for the user. */
    /** What the check says about a repository GitHub doesn't show without a token: missing, or private. */
    /** The account a repository belongs to: "arius77R" for arius77R/bitwig-mods. */
    static String ownerOf(String repo) {
        int slash = repo == null ? -1 : repo.indexOf('/');
        return slash > 0 ? repo.substring(0, slash) : "";
    }

    /** Whether a token is kept for this repository's account (or for any account). */
    static boolean hasToken(String repo) { return GitHubToken.tokenFor(ownerOf(repo)) != null; }

    static final java.util.function.Supplier<String> NOT_FOUND_NO_TOKEN = () -> PatchbayLauncher.t(
        "There is no such repository, or it is private. For a private repository, add a GitHub token for its account in Settings › GitHub tokens.");

    static String check(Source s) {
        try {
            switch (s.group()) {
                case PATCHBAY -> {
                    List<PatchbayLauncher.Release> found = PatchbayLauncher.parseReleases(
                        PatchbayLauncher.httpText("https://api.github.com/repos/" + s.repo() + "/releases?per_page=100"), glob(s.filter()));
                    return found.isEmpty()
                        ? PatchbayLauncher.t("The repository exists, but its releases have no files matching the pattern.")
                        : PatchbayLauncher.t("Patchbay versions found: ") + found.size()
                            + PatchbayLauncher.t(". Latest: ") + found.get(0).version();
                }
                case MODS -> {
                    int n = Mods.parseCatalog(PatchbayLauncher.httpText("https://api.github.com/repos/" + s.repo() + "/releases?per_page=100"),
                        s.repo(), glob(s.filter())).size();
                    return n == 0
                        ? PatchbayLauncher.t("The repository exists, but its releases have no mod ZIPs (name-version.zip).")
                        : PatchbayLauncher.t("Mods found: ") + n;
                }
                case THEMES -> {
                    int n = Themes.fetchRepo(s.repo(), s.filter()).size();
                    return n == 0
                        ? PatchbayLauncher.t("The repository exists, but it holds no themes (.bte files).")
                        : PatchbayLauncher.t("Themes found: ") + n;
                }
                default -> {
                    List<Devices.Item> items = Devices.fetchRepo(s.repo(), s.filter());
                    return items.isEmpty()
                        ? PatchbayLauncher.t("The repository exists, but it holds no .bwdevice, .bwmodulator or .bwmodule files.")
                        : PatchbayLauncher.t("Device files found: ") + items.size();
                }
            }
        } catch (IOException | RuntimeException ex) {
            String m = String.valueOf(ex.getMessage());
            if (m.contains("HTTP 404"))
                return hasToken(s.repo()) ? PatchbayLauncher.t("There is no such repository, or your GitHub token can't read it.")
                    : NOT_FOUND_NO_TOKEN.get();
            return m;
        }
    }

    // ---------- the section ----------

    static final class Panel extends JPanel {
        private final Runnable changed;
        private final JPanel groups = new JPanel();
        private final JPanel form = new Theme.Card(new BorderLayout(), Theme.FRAME);
        private List<Source> sources;
        /** The source being edited, or a new one (id null). */
        private Source draft;
        private String draftGroup = MODS;
        /** "Private repository" ticked in the form: the token window opens at once when there's no token. */
        private boolean draftPrivate;
        /** Nothing picked yet: the form only says what to do; no row is marked. */
        private boolean idle = true;
        private final JTextField repoField = new JTextField();
        /** The account of the repository typed in the form, or "". */
        private String formOwner() {
            String repo = normalizeRepo(repoField.getText());
            return repo == null ? "" : ownerOf(repo);
        }
        private final JTextField filterField = new JTextField();
        private final JLabel message = new JLabel();
        /** Brings back the built-in sources as the launcher ships them; shown while one is removed or changed. */
        private final JButton restoreButton = Theme.button(PatchbayLauncher.t("Restore built-in"), "secondary");
        private int nextId;
        /** "Source list" (the user's sources) or "Recommended" (recommended ones to add), switched by the tabs above. */
        private final CardLayout views = new CardLayout();
        private final JPanel viewCards = new JPanel(views);
        private final JButton activeTab = Theme.button(PatchbayLauncher.t("Active"), "nav");
        private final JButton foundTab = Theme.button(PatchbayLauncher.t("Source list"), "nav");
        private final JButton recommendedTab = Theme.button(PatchbayLauncher.t("Recommended"), "nav");
        private final JPanel foundList = new JPanel();
        private final JPanel recommended = new JPanel();
        private JComponent listActions;
        /** Refresh, on every tab: asks GitHub again about the sources and the lists. */
        private JButton refreshOnline;
        /** "active", "found" or "recommended": the tab on view. */
        private String view = "active";
        /** The author's list of sources (Recommended: the ones not active yet); null until loaded, or when it can't be had (failed). */
        private List<Suggestion> listed;
        private boolean listedFailed;
        /** Repositories found on GitHub by topic; null until searched. */
        private List<Suggestion> discovered;
        private boolean discoveredFailed;
        /** The repository picked in Source list and in Recommended (group and name), shown in the card beside each. */
        private String pickedFound, pickedRecommended;
        private String adding; // the repository "+ add" was clicked for, added once it has been checked
        private final JPanel foundCard = new Theme.Card(new BorderLayout(), Theme.FRAME);
        private final JPanel recommendedCard = new Theme.Card(new BorderLayout(), Theme.FRAME);
        /** What GitHub said about a repository, and how many things it holds (-1: couldn't check); filled as they are picked. */
        private final Map<String, RepoInfo> infos = new HashMap<>();
        private final Map<String, Holds> counts = new HashMap<>();
        /** Gets how many recommended sources the user hasn't looked at yet: the red count on the Sources tab. */
        private final java.util.function.IntConsumer unseen;

        /** changed runs after the user changes the sources, so the other sections reload; unseen gets the count of new recommended ones. */
        Panel(Runnable changed, java.util.function.IntConsumer unseen) {
            super(new BorderLayout());
            this.changed = changed;
            this.unseen = unseen;
            sources = all();
            groups.setOpaque(false);
            groups.setLayout(new BoxLayout(groups, BoxLayout.Y_AXIS));
            JScrollPane scroll = new JScrollPane(groups);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getViewport().setOpaque(false);
            scroll.setOpaque(false);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            form.setPreferredSize(new Dimension(316, 10));
            form.setBorder(new EmptyBorder(18, 18, 18, 18));
            JPanel body = new JPanel(new BorderLayout(16, 0));
            body.setOpaque(false);
            body.add(scroll, BorderLayout.CENTER);
            body.add(form, BorderLayout.EAST);
            JButton add = Theme.button(PatchbayLauncher.t("Add source"), "secondary");
            add.addActionListener(e -> startNew(MODS));
            restoreButton.addActionListener(e -> restoreBuiltins());
            JButton refresh = Theme.button(PatchbayLauncher.t("Refresh"), "secondary");
            refresh.addActionListener(e -> { PatchbayLauncher.askAgain(); refreshOnline(); });
            refreshOnline = refresh;
            listActions = Theme.row(8, restoreButton, add);
            JPanel actions = Theme.row(8, listActions, refresh);

            viewCards.setOpaque(false);
            viewCards.add(body, "active");
            viewCards.add(withCard(foundList, foundCard), "found");
            viewCards.add(withCard(recommended, recommendedCard), "recommended");
            JPanel tabs = Theme.tabStrip(PatchbayLauncher.t("Sources view"));
            activeTab.addActionListener(e -> showView("active"));
            foundTab.addActionListener(e -> showView("found"));
            recommendedTab.addActionListener(e -> showView("recommended"));
            tabs.add(activeTab);
            tabs.add(foundTab);
            tabs.add(recommendedTab);
            JPanel both = new JPanel(new BorderLayout(0, 12));
            both.setOpaque(false);
            JPanel tabsRow = new JPanel(new BorderLayout(16, 0));
            tabsRow.setOpaque(false);
            tabsRow.add(Theme.row(0, tabs), BorderLayout.WEST);
            JPanel actionsBox = new JPanel(new java.awt.GridBagLayout());
            actionsBox.setOpaque(false);
            actionsBox.add(actions);
            tabsRow.add(actionsBox, BorderLayout.EAST);
            both.add(tabsRow, BorderLayout.NORTH);
            both.add(viewCards, BorderLayout.CENTER);
            add(Theme.page(PatchbayLauncher.t("Sources"),
                prose(Theme.label(PatchbayLauncher.t("GitHub repositories the launcher gets Patchbay, mods, devices and themes from."), Theme.text(13f), Theme.MUTED)),
                null, both, null, null), BorderLayout.CENTER);
            showView("active");
            buildOnline();
            missingChanged = () -> { rebuild(); countUnseen(); };
            repoField.setFont(Theme.mono(13f));
            filterField.setFont(Theme.mono(13f));
            rebuild();
        }

        // ---------- Source list and Recommended: sources on GitHub to add ----------

        /** A list on the left and the card for the picked repository on the right, as in Aktywne. */
        private static JComponent withCard(JPanel column, JPanel card) {
            card.setPreferredSize(new Dimension(316, 10));
            card.setBorder(new EmptyBorder(18, 18, 18, 18));
            JPanel both = new JPanel(new BorderLayout(16, 0));
            both.setOpaque(false);
            both.add(scrolled(column), BorderLayout.CENTER);
            both.add(card, BorderLayout.EAST);
            return both;
        }

        private static JScrollPane scrolled(JPanel column) {
            column.setOpaque(false);
            column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
            return Theme.scrolling(column); // as wide as its view: a long description is cut short, never scrolled sideways
        }

        /**
         * Gets the recommended sources (in the background). The topic search (3 Search API requests, which have their
         * own, stricter limit) waits until the Source list tab is opened, so a start of the launcher doesn't spend them.
         */
        void loadOnline() {
            new Thread(() -> {
                List<Suggestion> picked;
                try {
                    picked = listed();
                } catch (IOException | RuntimeException none) {
                    picked = null; // no network or GitHub busy: the tab says the list couldn't be had
                }
                List<Suggestion> p = picked;
                SwingUtilities.invokeLater(() -> onlineLoaded(p));
            }, "online-sources").start();
            if (view.equals("found")) searchTopics();
        }

        /** Asks a running search's answer to be dropped: a Refresh started a new one. */
        private int searchRound;
        private boolean searching;

        /** Searches GitHub by topic (in the background), once per opening of Source list or Refresh on it. */
        void searchTopics() {
            if (searching) return;
            searching = true;
            searchedOnce = true;
            int round = ++searchRound;
            new Thread(() -> {
                List<Suggestion> topics;
                try {
                    topics = discovered();
                } catch (IOException | RuntimeException none) {
                    topics = null;
                }
                List<Suggestion> t = topics;
                SwingUtilities.invokeLater(() -> {
                    searching = false;
                    if (round != searchRound) return;
                    discoveredFailed = t == null;
                    discovered = t == null ? List.of() : t;
                    buildOnline();
                });
            }, "topic-search").start();
        }

        /** True once the topic search ran (the self-test checks that a start doesn't run it). */
        boolean searched() { return searchedOnce; }
        private boolean searchedOnce;

        private void onlineLoaded(List<Suggestion> picked) {
            listedFailed = picked == null;
            listed = picked == null ? List.of() : picked;
            buildOnline();
            if (view.equals("recommended") && isShowing()) markSeen(); else countUnseen();
        }

        /**
         * Refresh: the active sources (Patchbay, mods, devices, themes, so a repository that is gone or back shows),
         * the author's list, the repositories' cards, and, when Source list is open, the topic search, from GitHub again.
         */
        void refreshOnline() {
            changed.run();
            infos.clear();
            counts.clear();
            listed = null;
            discovered = null;
            searching = false;
            searchRound++; // a search still running is answered into nothing
            buildOnline();
            loadOnline();
        }

        /** The Sources section came on screen: recommended ones on view count as seen. */
        void shown() {
            if (view.equals("recommended")) markSeen();
        }

        private void showView(String which) {
            view = which;
            activeTab.putClientProperty("current", which.equals("active"));
            foundTab.putClientProperty("current", which.equals("found"));
            recommendedTab.putClientProperty("current", which.equals("recommended"));
            activeTab.repaint();
            foundTab.repaint();
            recommendedTab.repaint();
            views.show(viewCards, which);
            listActions.setVisible(which.equals("active"));
            if (which.equals("recommended")) markSeen();
            if (which.equals("found") && discovered == null) searchTopics();
        }

        private Set<String> seen() {
            return new HashSet<>(List.of(String.valueOf(I18n.setting("sourcesSeen")).split(",")));
        }

        /** The red count on the Recommended tab and on the Sources tab: recommended sources not looked at yet. */
        private void countUnseen() {
            Set<String> seen = seen();
            List<Suggestion> fresh = recommendedNow();
            int n = fresh == null ? 0 : (int) fresh.stream().filter(x -> !seen.contains(x.repo())).count();
            recommendedTab.putClientProperty("badge", n);
            recommendedTab.getAccessibleContext().setAccessibleDescription(n > 0 ? PatchbayLauncher.t("New: ") + n : null);
            recommendedTab.revalidate();
            recommendedTab.repaint();
            unseen.accept(n + (int) sources.stream().filter(x -> x.enabled() && missing(x)).count());
        }

        private void markSeen() {
            List<Suggestion> fresh = recommendedNow();
            if (fresh == null) return;
            Set<String> seen = seen();
            for (Suggestion x : fresh) seen.add(x.repo());
            seen.remove("null");
            I18n.remember("sourcesSeen", String.join(",", seen));
            countUnseen();
        }

        private static String key(Suggestion x) { return x.group() + " " + x.repo().toLowerCase(Locale.ROOT); }

        /** The sources the user has (Aktywne), by group and name. */
        private Set<String> active() {
            Set<String> out = new HashSet<>();
            for (Source x : sources) out.add(x.group() + " " + x.repo().toLowerCase(Locale.ROOT));
            return out;
        }

        /** Recommended: the author's list without the sources the user has; null until loaded. */
        private List<Suggestion> recommendedNow() {
            if (listed == null) return null;
            Set<String> active = active();
            return listed.stream().filter(x -> !active.contains(key(x))).toList();
        }

        /**
         * Source list: everything on GitHub, the author's list and the repositories with a topic, the active
         * ones marked; Recommended: the author's list without the active ones. Each in one framed list like a group
         * of sources, with a line when there are none, and the card for the picked repository beside it.
         */
        private void buildOnline() {
            Set<String> picked = new HashSet<>();
            if (listed != null) for (Suggestion x : listed) picked.add(key(x));
            List<Suggestion> everything = null;
            if (listed != null && discovered != null) {
                Map<String, Suggestion> byKey = new LinkedHashMap<>();
                for (Suggestion x : listed) byKey.put(key(x), x);
                for (Suggestion x : discovered) byKey.putIfAbsent(key(x), x);
                everything = new ArrayList<>(byKey.values());
                everything.sort(Comparator.comparing((Suggestion x) -> GROUPS.indexOf(x.group())).thenComparing(x -> x.repo().toLowerCase(Locale.ROOT)));
            }
            List<Suggestion> fresh = recommendedNow();
            fill(foundList, PatchbayLauncher.t("Source list"),
                PatchbayLauncher.t("the list ") + LIST_REPO + PatchbayLauncher.t(" and repositories with the topic patchbay-mod, patchbay-devices or patchbay-themes"),
                everything, discoveredFailed && listedFailed, picked, true);
            fill(recommended, PatchbayLauncher.t("Recommended"),
                PatchbayLauncher.t("from the list ") + LIST_REPO + PatchbayLauncher.t(", not active yet"),
                fresh, listedFailed, picked, false);
            fillCard(foundCard, find(everything, pickedFound), picked);
            fillCard(recommendedCard, find(fresh, pickedRecommended), picked);
        }

        private static Suggestion find(List<Suggestion> items, String key) {
            if (items == null || key == null) return null;
            return items.stream().filter(x -> key(x).equals(key)).findFirst().orElse(null);
        }

        private void fill(JPanel column, String title, String hint, List<Suggestion> items, boolean failed, Set<String> picked, boolean inFound) {
            column.removeAll();
            JPanel box = new JPanel(new BorderLayout());
            box.setOpaque(false);
            box.setBorder(Theme.listBorder());
            box.setAlignmentX(LEFT_ALIGNMENT);
            JPanel head = new JPanel(new BorderLayout(12, 0));
            head.setBackground(Theme.FRAME);
            head.setBorder(new EmptyBorder(8, 14, 8, 10));
            head.add(Theme.row(10, Theme.label(title, Theme.bold(15f), Theme.TEXT), Theme.label(hint, Theme.text(12f), Theme.MUTED)), BorderLayout.WEST);
            box.add(head, BorderLayout.NORTH);
            JPanel list = new JPanel();
            list.setOpaque(false);
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            if (items == null || items.isEmpty()) {
                String text = items == null ? PatchbayLauncher.t("Checking the sources on GitHub…")
                    : failed ? PatchbayLauncher.t("Couldn't get the list of sources from GitHub.")
                    : PatchbayLauncher.t("No new sources. You have them all.");
                JLabel none = Theme.label(text, Theme.text(12f), Theme.MUTED);
                none.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR), new EmptyBorder(10, 14, 10, 12)));
                none.setAlignmentX(LEFT_ALIGNMENT);
                none.setMaximumSize(new Dimension(Integer.MAX_VALUE, none.getPreferredSize().height));
                list.add(none);
            } else {
                for (Suggestion x : items) list.add(onlineRow(x, inFound && picked.contains(key(x)), inFound ? state(x) : null, inFound));
            }
            box.add(list, BorderLayout.CENTER);
            box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
            column.add(box);
            column.revalidate();
            column.repaint();
        }

        /** The repository's name (null: none) with its group and, when they hold, "recommended" and what the user has of it ("active", "off"; null: nothing). */
        private static JPanel tags(String repo, String group, boolean picked, String has) {
            List<Component> parts = new ArrayList<>();
            if (repo != null) parts.add(Theme.label(repo, Theme.mono(13f), Theme.TEXT));
            parts.add(badge(groupName(group)));
            if (picked) parts.add(badge(PatchbayLauncher.t("recommended")));
            if (has != null) parts.add(badge(has));
            return Theme.row(8, parts.toArray(new Component[0]));
        }

        /** The user's source for a repository on GitHub; null when they don't have it. */
        private Source owned(Suggestion x) {
            for (Source s : sources)
                if (key(x).equals(s.group() + " " + s.repo().toLowerCase(Locale.ROOT))) return s;
            return null;
        }

        /** In the Source list, what the user has of a repository, as the lists say it: active (a dot), off (a ring) or to add (a plus). */
        private String state(Suggestion x) {
            Source mine = owned(x);
            return mine == null ? "new|" + (key(x).equals(adding) ? PatchbayLauncher.t("adding…") : PatchbayLauncher.t("add"))
                : mine.enabled() ? "installed|" + PatchbayLauncher.t("active") : "off|" + PatchbayLauncher.t("off");
        }

        /**
         * Whether a repository the user doesn't have can be added: once it has been checked, unless it holds nothing
         * the launcher can get. One GitHub couldn't be asked about (at its limit, offline) can be added: its mods
         * show once GitHub answers.
         */
        private boolean addable(Suggestion x) {
            Holds held = counts.get(key(x));
            return held != null && held.count() != 0;
        }

        /** "+ add" or "off" in a row of the Source list: the source added, or switched on, without going to the card. */
        private void addFromRow(Suggestion x) {
            Source mine = owned(x);
            if (mine != null) {
                if (!mine.enabled()) toggle(mine, true);
                return;
            }
            if (adding != null) return; // one at a time
            adding = key(x);
            pick(x, true); // checks what the repository holds, when that isn't known yet
            addWhenChecked(x);
        }

        /** Adds the repository "+ add" was clicked for once its check is in; one that holds nothing stays out, its card says why. */
        private void addWhenChecked(Suggestion x) {
            if (!key(x).equals(adding) || !counts.containsKey(key(x))) return;
            adding = null;
            if (addable(x)) addOnline(x, foundList);
            else buildOnline();
        }

        /**
         * One repository on GitHub: its name, group and description, and at the right (state, null for none) whether
         * the user has it; a click shows it in the card beside the list.
         */
        private JComponent onlineRow(Suggestion x, boolean markPicked, String state, boolean inFound) {
            boolean selected = key(x).equals(inFound ? pickedFound : pickedRecommended);
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setBackground(selected ? Theme.ACCENT_SEL : Theme.FIELD);
            row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR),
                selected ? BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 3, 0, 0, Theme.ACCENT), new EmptyBorder(8, 11, 8, 12))
                    : new EmptyBorder(8, 14, 8, 12)));
            row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            JPanel top = tags(x.repo(), x.group(), markPicked, null);
            top.setAlignmentX(LEFT_ALIGNMENT);
            text.add(top);
            if (x.note() != null && !x.note().isBlank()) {
                text.add(Box.createVerticalStrut(3));
                JLabel note = Theme.label(x.note(), Theme.text(12f), Theme.MUTED);
                note.setAlignmentX(LEFT_ALIGNMENT);
                text.add(note);
            }
            row.add(text, BorderLayout.CENTER);
            if (selected) Theme.inkLabels(text);
            row.getAccessibleContext().setAccessibleName(x.repo());
            java.awt.event.MouseAdapter pick = new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) { pick(x, inFound); }
            };
            row.addMouseListener(pick);
            if (state != null) {
                JPanel right = new JPanel(new GridBagLayout());
                right.setOpaque(false);
                boolean key = !state.startsWith("installed|") && !key(x).equals(adding);
                JComponent status = Theme.status(state, row.getBackground(), selected, key ? () -> addFromRow(x) : null);
                if (!key) status.addMouseListener(pick);
                right.add(status);
                row.add(right, BorderLayout.EAST);
            }
            for (Component c : text.getComponents()) c.addMouseListener(pick);
            for (Component c : top.getComponents()) c.addMouseListener(pick);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
            return row;
        }

        /** Marks the repository, shows it in the card and asks GitHub about it (once). */
        private void pick(Suggestion x, boolean inFound) {
            if (inFound) pickedFound = key(x); else pickedRecommended = key(x);
            buildOnline();
            if (infos.containsKey(key(x)) || counts.containsKey(key(x))) return;
            new Thread(() -> {
                RepoInfo info;
                try {
                    info = repoInfo(x.repo());
                } catch (IOException | RuntimeException ex) {
                    info = null;
                }
                Holds n;
                try {
                    n = found(x);
                } catch (IOException | RuntimeException ex) {
                    n = new Holds(-1, false);
                }
                RepoInfo i = info;
                Holds count = n;
                SwingUtilities.invokeLater(() -> {
                    if (i != null) infos.put(key(x), i);
                    counts.put(key(x), count);
                    buildOnline();
                    addWhenChecked(x);
                });
            }, "repo-info").start();
        }

        /**
         * The card beside Source list and Recommended: who made the picked repository, what it is and holds, and
         * Add to active (Turn on or Turn off for a source the user has).
         */
        private void fillCard(JPanel card, Suggestion x, Set<String> picked) {
            card.removeAll();
            JPanel col = new JPanel();
            col.setOpaque(false);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            if (x == null) {
                add(col, Theme.label(PatchbayLauncher.t("Repository"), Theme.bold(18f), Theme.TEXT), 10);
                add(col, Theme.wrapped(PatchbayLauncher.t("Click a repository in the list to see who made it and what's in it, and to add it to the active sources."), 230, Theme.MUTED, 13f), 0);
                card.add(col, BorderLayout.NORTH);
                card.revalidate();
                card.repaint();
                return;
            }
            String k = key(x);
            RepoInfo info = infos.get(k);
            Holds held = counts.get(k);
            Integer count = held == null ? null : held.count();
            Source mine = owned(x);
            boolean on = mine != null && mine.enabled();
            add(col, tags(null, x.group(), picked.contains(k), mine == null ? null : on ? PatchbayLauncher.t("active") : PatchbayLauncher.t("off")), 8);
            add(col, Theme.wrapped(x.repo().replace("/", "/\u200B"), 230, Theme.TEXT, 18f), 10);
            String about = info != null && info.description() != null && !info.description().isBlank() ? info.description() : x.note();
            if (about != null && !about.isBlank()) add(col, Theme.wrapped(about, 230, Theme.SOFT, 14f), 12);
            String holds = count == null ? PatchbayLauncher.t("checking…")
                : count < 0 ? PatchbayLauncher.t("couldn't check")
                : count == 0 ? PatchbayLauncher.t("nothing the launcher can get")
                : held.list() ? PatchbayLauncher.t("a list: ") + count + PatchbayLauncher.t(" theme repositories")
                : groupName(x.group()) + ": " + count;
            List<String[]> facts = new ArrayList<>();
            // the author its mods and devices name, once read; until then the GitHub account that owns it
            String named = authorOf(x.repo());
            facts.add(new String[] { PatchbayLauncher.t("Author"), named != null ? named : info != null ? info.owner() : x.repo().substring(0, x.repo().indexOf('/')) });
            facts.add(new String[] { PatchbayLauncher.t("Holds"), holds });
            if (info != null && info.changed() != null) facts.add(new String[] { PatchbayLauncher.t("Last change"), info.changed(), "mono" });
            if (info != null && info.license() != null && !"NOASSERTION".equals(info.license())) facts.add(new String[] { PatchbayLauncher.t("Licence"), info.license() });
            if (info != null) facts.add(new String[] { PatchbayLauncher.t("Stars"), String.valueOf(info.stars()), "mono" });
            JPanel table = Theme.facts(facts.toArray(new String[0][]));
            add(col, table, 0);
            card.add(Theme.scrolling(col), BorderLayout.CENTER);

            JButton addIt = Theme.button(on ? PatchbayLauncher.t("Turn off") : mine != null ? PatchbayLauncher.t("Turn on") : PatchbayLauncher.t("Add to active"), on ? "secondary" : "primary");
            addIt.setEnabled(mine != null || addable(x));
            addIt.addActionListener(e -> { if (mine != null) toggle(mine, !on); else addOnline(x, card); });
            JButton page = Theme.button(PatchbayLauncher.t("Repository page"), "secondary");
            page.addActionListener(e -> Platform.open("https://github.com/" + x.repo()));
            JPanel south = new JPanel(new GridLayout(0, 1, 0, 8));
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(12, 0, 0, 0));
            south.add(addIt);
            south.add(page);
            card.add(south, BorderLayout.SOUTH);
            card.revalidate();
            card.repaint();
        }

        private void addOnline(Suggestion x, JComponent row) {
            try {
                Sources.add(x);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(row, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                return;
            }
            if (key(x).equals(pickedFound)) pickedFound = null;
            if (key(x).equals(pickedRecommended)) pickedRecommended = null;
            sources = all();
            rebuild();
            buildOnline();
            countUnseen();
            changed.run();
        }

        private void rebuild() {
            if (listed != null) { buildOnline(); countUnseen(); } // an added or removed source changes what is marked active
            restoreButton.setVisible(!removedBuiltins().isEmpty() || sources.stream().anyMatch(Sources::changed));
            groups.removeAll();
            for (String g : GROUPS) {
                groups.add(section(g));
                groups.add(Box.createVerticalStrut(14));
            }
            groups.revalidate();
            groups.repaint();
            buildForm();
        }

        private JComponent section(String group) {
            JPanel box = new JPanel(new BorderLayout());
            box.setOpaque(false);
            box.setBorder(Theme.listBorder());
            box.setAlignmentX(LEFT_ALIGNMENT);
            JPanel head = new JPanel(new BorderLayout(12, 0));
            head.setBackground(Theme.FRAME);
            head.setBorder(new EmptyBorder(6, 14, 6, 10));
            String hint = switch (group) {
                case PATCHBAY -> PatchbayLauncher.t("one active source");
                case MODS -> PatchbayLauncher.t("mod ZIPs from releases");
                case THEMES -> PatchbayLauncher.t(".bte themes");
                default -> PatchbayLauncher.t(".bwdevice and .bwmodulator files");
            };
            head.add(Theme.row(10, Theme.label(groupName(group), Theme.bold(15f), Theme.TEXT), Theme.label(hint, Theme.text(12f), Theme.MUTED)), BorderLayout.WEST);
            JButton add = Theme.button(PatchbayLauncher.t("+ Add"), "secondary");
            add.putClientProperty("small", true);
            add.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Add source: ") + groupName(group));
            add.addActionListener(e -> startNew(group));
            head.add(add, BorderLayout.EAST);
            box.add(head, BorderLayout.NORTH);
            JPanel list = new JPanel();
            list.setOpaque(false);
            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            for (Source s : sources) if (s.group().equals(group)) list.add(sourceRow(s));
            if (list.getComponentCount() == 0) {
                JLabel none = Theme.label(PatchbayLauncher.t("No sources. Click + Add or Restore built-in."), Theme.text(12f), Theme.MUTED);
                none.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR), new EmptyBorder(10, 14, 10, 12)));
                none.setAlignmentX(LEFT_ALIGNMENT);
                none.setMaximumSize(new Dimension(Integer.MAX_VALUE, none.getPreferredSize().height));
                list.add(none);
            }
            box.add(list, BorderLayout.CENTER);
            box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
            return box;
        }

        private JComponent sourceRow(Source s) {
            boolean selected = !idle && draft != null && s.id().equals(draft.id());
            JPanel row = new JPanel(new BorderLayout(12, 0));
            row.setBackground(selected ? Theme.ACCENT_SEL : Theme.FIELD);
            // the row being edited is marked like a selected list row: a darker fill and an orange edge on the left
            row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR),
                selected ? BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 3, 0, 0, Theme.ACCENT), new EmptyBorder(8, 11, 8, 12))
                    : new EmptyBorder(8, 14, 8, 12)));
            Theme.Switch sw = new Theme.Switch(s.enabled(),
                (s.enabled() ? PatchbayLauncher.t("Turn off ") : PatchbayLauncher.t("Turn on ")) + s.repo(),
                on -> toggle(s, on));
            JPanel left = new JPanel(new GridBagLayout());
            left.setOpaque(false);
            left.add(sw);
            row.add(left, BorderLayout.WEST);
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            JLabel repo = Theme.label(s.repo(), Theme.mono(13f), s.enabled() ? Theme.TEXT : Theme.MUTED);
            List<Component> parts = new ArrayList<>(List.of(repo));
            if (s.builtin()) parts.add(badge(changed(s) ? PatchbayLauncher.t("built-in · changed") : PatchbayLauncher.t("built-in")));
            else checkPrivate(s.repo(), this::rebuild);
            if (isPrivate(s.repo())) parts.add(privateBadge());
            if (missing(s)) {
                // GitHub answers "not found" both for a repository that isn't there and for a private one without a token
                JComponent f = fault(hasToken(s.repo()) ? PatchbayLauncher.t("doesn't exist") : PatchbayLauncher.t("not found or private"));
                parts.add(f);
                if (!hasToken(s.repo())) {
                    f.setToolTipText(PatchbayLauncher.t("If this repository is private, add a GitHub token for its account in Settings › GitHub tokens."));
                    JButton token = Theme.button(PatchbayLauncher.t("Add token…"), "secondary");
                    token.putClientProperty("small", true);
                    token.setFont(Theme.text(11f));
                    token.setToolTipText(PatchbayLauncher.t("If this repository is private, add a GitHub token for its account in Settings › GitHub tokens."));
                    token.addActionListener(e -> GitHubToken.ask(SwingUtilities.getWindowAncestor(this), ownerOf(s.repo()), () -> { ASKED_PRIVATE.clear(); changed.run(); rebuild(); }));
                    parts.add(token);
                }
            }
            JPanel top = Theme.row(8, parts.toArray(new Component[0]));
            top.setAlignmentX(LEFT_ALIGNMENT);
            text.add(top);
            text.add(Box.createVerticalStrut(3));
            GitHubToken.Token used = isPrivate(s.repo()) ? GitHubToken.tokenFor(ownerOf(s.repo())) : null;
            JLabel meta = Theme.label(describe(s) + (used == null ? "" : " · " + PatchbayLauncher.t("Token: ") + used.label()), Theme.text(12f), Theme.MUTED);
            meta.setAlignmentX(LEFT_ALIGNMENT);
            text.add(meta);
            row.add(text, BorderLayout.CENTER);
            if (selected) Theme.inkLabels(text);
            JButton edit = Theme.button(PatchbayLauncher.t("Edit"), "secondary");
            edit.putClientProperty("small", true);
            edit.setFont(Theme.text(12f));
            edit.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Edit ") + s.repo());
            edit.addActionListener(e -> { idle = false; draft = s; draftGroup = s.group(); draftPrivate = isPrivate(s.repo()); message.setText(""); rebuild(); });
            JPanel right = new JPanel(new GridBagLayout());
            right.setOpaque(false);
            right.add(edit);
            row.add(right, BorderLayout.EAST);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
            return row;
        }

        /** A short result line ("Saved.", what Check found) in a framed box. */
        private static JComponent note(String text) {
            JLabel m = Theme.wrapped(text, 204, Theme.TEXT, 12f);
            m.setOpaque(true);
            m.setBackground(Theme.WELL);
            m.setBorder(Theme.look().classic() ? new ClassicLook.Edge(true, 9, 11, 9, 11)
                : BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Theme.LINE), new EmptyBorder(8, 10, 8, 10)));
            m.getAccessibleContext().setAccessibleDescription(text);
            return m;
        }

        /** A subtitle that is a sentence keeps the text face (numbers and versions get the mono one). */
        private static JLabel prose(JLabel l) { l.putClientProperty("prose", true); return l; }

        /** A badge in the fault colour: a source whose repository is gone. */
        private static JComponent fault(String text) {
            JLabel l = Theme.label(text, Theme.text(11f), Theme.FAULT_TEXT);
            l.setOpaque(true);
            l.setBackground(Theme.CONTROL);
            l.setBorder(new EmptyBorder(1, 7, 1, 7));
            return l;
        }

        /** "private" lit green, with a soft green glow around it. */
        private static JComponent privateBadge() {
            Color green = new Color(0x3DDC84);
            JLabel l = new JLabel(PatchbayLauncher.t("private")) {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = getWidth(), h = getHeight(), glow = 2;
                    for (int i = glow; i >= 1; i--) {
                        g2.setColor(new Color(green.getRed(), green.getGreen(), green.getBlue(), 28 * (glow - i + 1)));
                        g2.fillRoundRect(glow - i, glow - i, w - 2 * (glow - i), h - 2 * (glow - i), 8 + 2 * i, 8 + 2 * i);
                    }
                    g2.setColor(new Color(green.getRed(), green.getGreen(), green.getBlue(), 50));
                    g2.fillRoundRect(glow, glow, w - 2 * glow, h - 2 * glow, 6, 6);
                    g2.setColor(new Color(green.getRed(), green.getGreen(), green.getBlue(), 170));
                    g2.drawRoundRect(glow, glow, w - 2 * glow - 1, h - 2 * glow - 1, 6, 6);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            l.setFont(Theme.text(11f));
            l.setForeground(green);
            l.setOpaque(false);
            l.setBorder(new EmptyBorder(2, 9, 2, 9));
            return l;
        }

        private static JComponent badge(String text) {
            JLabel l = Theme.label(text, Theme.text(11f), Theme.MUTED);
            l.setOpaque(true);
            l.setBackground(Theme.CONTROL);
            l.setBorder(new EmptyBorder(1, 7, 1, 7));
            return l;
        }

        private void toggle(Source s, boolean on) {
            List<Source> next = new ArrayList<>();
            for (Source x : sources) {
                if (x.id().equals(s.id())) next.add(x.withEnabled(on));
                else if (on && s.group().equals(PATCHBAY) && x.group().equals(PATCHBAY)) next.add(x.withEnabled(false));
                else next.add(x);
            }
            if (s.group().equals(PATCHBAY) && next.stream().noneMatch(x -> x.group().equals(PATCHBAY) && x.enabled())) {
                message.setText(PatchbayLauncher.t("Patchbay needs one source switched on."));
                rebuild();
                return;
            }
            commit(next);
        }

        private void startNew(String group) {
            idle = false;
            draft = null;
            draftGroup = group;
            draftPrivate = false;
            repoField.setText("");
            filterField.setText(group.equals(PATCHBAY) ? Platform.releasePattern() : group.equals(MODS) ? "*.zip" : "");
            message.setText("");
            rebuild();
            repoField.requestFocusInWindow();
        }

        private void buildForm() {
            if (idle) {
                form.removeAll();
                JPanel col = new JPanel();
                col.setOpaque(false);
                col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
                add(col, Theme.label(PatchbayLauncher.t("Source"), Theme.bold(18f), Theme.TEXT), 10);
                add(col, Theme.wrapped(PatchbayLauncher.t("Click Edit beside a source to change its settings, or + Add to add a new one. The switch turns a source on and off."), 230, Theme.MUTED, 13f), 12);
                if (message.getText() != null && !message.getText().isEmpty()) add(col, note(message.getText()), 10);
                form.add(col, BorderLayout.NORTH);
                form.revalidate();
                form.repaint();
                return;
            }
            form.removeAll();
            boolean isNew = draft == null;
            boolean builtin = !isNew && draft.builtin();
            if (!isNew) {
                repoField.setText(draft.repo());
                filterField.setText(draft.filter());
            }
            JPanel col = new JPanel();
            col.setOpaque(false);
            col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
            add(col, Theme.label(isNew ? PatchbayLauncher.t("New source: ") + groupName(draftGroup) : PatchbayLauncher.t("Edit source"), Theme.bold(18f), Theme.TEXT), 14);
            if (!isNew && missing(draft)) {
                add(col, note(PatchbayLauncher.t("The repository was deleted, made private or renamed. Mods and devices from it still work, but won't get updates. Check the author's account, or remove the source from the list.")), 8);
                String owner = draft.repo().substring(0, draft.repo().indexOf('/'));
                JButton author = Theme.button(PatchbayLauncher.t("Author's page"), "secondary");
                author.addActionListener(e -> Platform.open("https://github.com/" + owner));
                author.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                add(col, author, 14);
            }

            add(col, Theme.label(PatchbayLauncher.t("Group"), Theme.text(12f), Theme.MUTED), 6);
            JPanel picks = new JPanel(new GridLayout(2, 2, 2, 2));
            picks.setBackground(Theme.WELL);
            picks.setBorder(new EmptyBorder(3, 3, 3, 3));
            for (String g : GROUPS) {
                JButton b = Theme.button(groupName(g), g.equals(draftGroup) ? "nav" : "nav");
                b.putClientProperty("current", g.equals(draftGroup));
                b.putClientProperty("small", true);
                b.setHorizontalAlignment(SwingConstants.CENTER);
                b.setFont(Theme.text(12f));
                b.addActionListener(e -> { draftGroup = g; if (draft == null) filterField.setText(g.equals(PATCHBAY) ? Platform.releasePattern() : g.equals(MODS) ? "*.zip" : ""); buildForm(); });
                picks.add(b);
            }
            add(col, picks, 14);

            add(col, Theme.label(PatchbayLauncher.t("GitHub repository (owner/name)"), Theme.text(12f), Theme.MUTED), 6);
            repoField.putClientProperty("JTextField.placeholderText", "polarity/bitwig-mods");
            repoField.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("GitHub repository"));
            add(col, repoField, 8);
            JCheckBox priv = new JCheckBox(PatchbayLauncher.t("Private repository"), draftPrivate);
            priv.setOpaque(false);
            priv.setForeground(Theme.TEXT);
            priv.setFont(Theme.text(13f));
            priv.addActionListener(e -> {
                draftPrivate = priv.isSelected();
                buildForm();
                // ticked without a token: the token window opens at once
                if (draftPrivate && GitHubToken.tokenFor(formOwner()) == null)
                    GitHubToken.ask(SwingUtilities.getWindowAncestor(this), formOwner(), this::buildForm);
            });
            add(col, Theme.row(6, priv, GitHubToken.infoButton(() -> SwingUtilities.getWindowAncestor(this), this::formOwner, this::buildForm)), draftPrivate ? 4 : 14);
            if (draftPrivate) {
                String account = formOwner();
                GitHubToken.Token used = GitHubToken.tokenFor(account);
                if (used != null) {
                    add(col, Theme.wrapped(PatchbayLauncher.t("Uses the token “") + used.label() + "” (" + (used.owner().isEmpty() ? PatchbayLauncher.t("any account") : used.owner())
                        + PatchbayLauncher.t("). Tokens are kept in Settings."), 214, Theme.MUTED, 12f), 14);
                } else {
                    add(col, Theme.wrapped((account.isEmpty() ? PatchbayLauncher.t("A private repository needs a GitHub token.")
                        : PatchbayLauncher.t("No token for ") + account + PatchbayLauncher.t(" yet.")) + " " + PatchbayLauncher.t("It is kept in Settings."), 214, Theme.MUTED, 12f), 6);
                    JButton token = Theme.button(PatchbayLauncher.t("Add token…"), "secondary");
                    token.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                    token.addActionListener(e -> GitHubToken.ask(SwingUtilities.getWindowAncestor(this), formOwner(), this::buildForm));
                    add(col, token, 14);
                }
            }

            add(col, Theme.label(PatchbayLauncher.t("Where files come from"), Theme.text(12f), Theme.MUTED), 6);
            add(col, Theme.label(inRepository(draftGroup)
                ? PatchbayLauncher.t("Files in the repository")
                : PatchbayLauncher.t("Releases (ZIP files)"), Theme.text(14f), Theme.TEXT), 14);

            String filterLabel = switch (draftGroup) {
                case PATCHBAY -> PatchbayLauncher.t("Release file (* = version)");
                case MODS -> PatchbayLauncher.t("Which release files");
                default -> PatchbayLauncher.t("Folder in the repository (empty = all)");
            };
            add(col, Theme.label(filterLabel, Theme.text(12f), Theme.MUTED), 6);
            filterField.getAccessibleContext().setAccessibleName(filterLabel);
            add(col, filterField, 12);

            if (builtin) add(col, Theme.wrapped(changed(draft)
                ? PatchbayLauncher.t("A built-in source you changed. \"Restore default\" goes back to the launcher's settings.")
                : PatchbayLauncher.t("A source built into the launcher. You can change or remove it; \"Restore built-in\" at the top brings it back at any time."), 214, Theme.MUTED, 12f), 10);
            if (draftGroup.equals(PATCHBAY) && !builtin) add(col, Theme.wrapped(PatchbayLauncher.t("Patchbay comes from one source at a time. Switching this one on switches the others off."), 214, Theme.MUTED, 12f), 10);
            if (message.getText() != null && !message.getText().isEmpty()) {
                add(col, note(message.getText()), 10);
            }
            form.add(col, BorderLayout.NORTH);

            JPanel buttons = new JPanel();
            buttons.setOpaque(false);
            buttons.setLayout(new BoxLayout(buttons, BoxLayout.Y_AXIS));
            JPanel pair = new JPanel(new GridLayout(1, 2, 8, 0));
            pair.setOpaque(false);
            JButton check = Theme.button(PatchbayLauncher.t("Check"), "secondary");
            check.addActionListener(e -> runCheck());
            JButton save = Theme.button(isNew ? PatchbayLauncher.t("Add") : PatchbayLauncher.t("Save"), "primary");
            save.addActionListener(e -> saveDraft());
            pair.add(check);
            pair.add(save);
            pair.setAlignmentX(LEFT_ALIGNMENT);
            buttons.add(pair);
            if (builtin && changed(draft)) {
                buttons.add(Box.createVerticalStrut(8));
                JButton reset = Theme.button(PatchbayLauncher.t("Restore default"), "secondary");
                reset.setAlignmentX(LEFT_ALIGNMENT);
                reset.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                reset.addActionListener(e -> resetDraft());
                buttons.add(reset);
            }
            if (!isNew) {
                buttons.add(Box.createVerticalStrut(8));
                JButton remove = Theme.button(PatchbayLauncher.t("Remove source"), "danger");
                remove.setAlignmentX(LEFT_ALIGNMENT);
                remove.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
                remove.addActionListener(e -> removeDraft());
                buttons.add(remove);
            }
            form.add(buttons, BorderLayout.SOUTH);
            form.revalidate();
            form.repaint();
        }

        private static void add(JPanel col, JComponent c, int gapAfter) {
            c.setAlignmentX(LEFT_ALIGNMENT);
            if (c instanceof JTextField) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            if (c instanceof JPanel) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
            col.add(c);
            col.add(Box.createVerticalStrut(gapAfter));
        }

        /** The form as a source, or null with a message when the repository isn't valid. */
        private Source fromForm() {
            String repo = normalizeRepo(repoField.getText());
            if (repo == null) {
                message.setText(PatchbayLauncher.t("Type the repository as owner/name, for example polarity/bitwig-mods."));
                buildForm();
                return null;
            }
            String filter = filterField.getText().strip();
            if (filter.isEmpty() && !inRepository(draftGroup)) filter = draftGroup.equals(PATCHBAY) ? Platform.releasePattern() : "*.zip";
            String id = draft != null ? draft.id() : "own-" + System.currentTimeMillis() + "-" + (nextId++);
            return new Source(id, draftGroup, repo, filter, draft != null && draft.builtin(), draft == null || draft.enabled());
        }

        private void runCheck() {
            Source s = fromForm();
            if (s == null) return;
            message.setText(PatchbayLauncher.t("Checking…"));
            buildForm();
            new Thread(() -> {
                String result = check(s);
                SwingUtilities.invokeLater(() -> {
                    message.setText(result);
                    buildForm();
                    // not found without a token: it may be private, so the token window opens at once; with a token, checked again
                    if (!hasToken(s.repo()) && result.equals(NOT_FOUND_NO_TOKEN.get()))
                        GitHubToken.ask(SwingUtilities.getWindowAncestor(this), ownerOf(s.repo()), () -> { if (hasToken(s.repo())) { ASKED_PRIVATE.clear(); runCheck(); } });
                });
            }, "source-check").start();
        }

        private void saveDraft() {
            Source s = fromForm();
            if (s == null) return;
            boolean isNew = draft == null;
            if (isNew) {
                int ok = JOptionPane.showConfirmDialog(this,
                    PatchbayLauncher.t("Mods and devices are code that runs inside Bitwig, and themes change how it looks. Only add repositories you trust.\n\nAdd ") + s.repo() + "?",
                    "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                if (ok != JOptionPane.OK_OPTION) return;
            }
            List<Source> next = new ArrayList<>();
            boolean replaced = false;
            for (Source x : sources) {
                if (x.id().equals(s.id())) { next.add(s); replaced = true; }
                else next.add(x);
            }
            if (!replaced) next.add(s);
            if (s.group().equals(PATCHBAY) && s.enabled())
                next.replaceAll(x -> x.group().equals(PATCHBAY) && !x.id().equals(s.id()) ? x.withEnabled(false) : x);
            draft = s;
            message.setText(isNew ? PatchbayLauncher.t("Added.") : PatchbayLauncher.t("Saved."));
            commit(next);
        }

        private void removeDraft() {
            if (draft == null) return;
            Source gone = draft;
            List<Source> next = new ArrayList<>(sources);
            next.removeIf(x -> x.id().equals(gone.id()));
            if (gone.group().equals(PATCHBAY) && next.stream().noneMatch(x -> x.group().equals(PATCHBAY))) {
                message.setText(PatchbayLauncher.t("Patchbay needs at least one source. Add another one before you remove this one."));
                buildForm();
                return;
            }
            int ok = JOptionPane.showConfirmDialog(this,
                PatchbayLauncher.t("Remove the source ") + gone.repo() + "?"
                    + (gone.builtin() ? PatchbayLauncher.t("\n\nIt is built in: \"Restore built-in\" brings it back later.") : ""),
                "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) return;
            if (gone.group().equals(PATCHBAY) && gone.enabled() && next.stream().noneMatch(x -> x.group().equals(PATCHBAY) && x.enabled())) {
                String first = next.stream().filter(x -> x.group().equals(PATCHBAY)).findFirst().orElseThrow().id();
                next.replaceAll(x -> x.id().equals(first) ? x.withEnabled(true) : x);
            }
            idle = true;
            draft = null;
            message.setText(PatchbayLauncher.t("Removed ") + gone.repo() + ".");
            commit(next);
        }

        /** A changed built-in source back to the launcher's settings (on/off kept). */
        private void resetDraft() {
            Source o = draft == null ? null : original(draft.id());
            if (o == null) return;
            Source back = o.withEnabled(draft.enabled());
            List<Source> next = new ArrayList<>(sources);
            next.replaceAll(x -> x.id().equals(back.id()) ? back : x);
            draft = back;
            draftGroup = back.group();
            message.setText(PatchbayLauncher.t("Back to the launcher's settings."));
            commit(next);
        }

        /** Every built-in source as shipped, removed ones back; the user's own stay. Patchbay keeps a single source on. */
        private void restoreBuiltins() {
            int ok = JOptionPane.showConfirmDialog(this, PatchbayLauncher.t("Bring back the built-in sources as the launcher ships them? Your changes to them are dropped; sources you added stay."),
                "Patchbay Launcher", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) return;
            List<Source> own = sources.stream().filter(x -> !x.builtin()).toList();
            boolean ownPatchbayOn = own.stream().anyMatch(x -> x.group().equals(PATCHBAY) && x.enabled());
            List<Source> next = new ArrayList<>();
            for (Source b : BUILTIN) {
                Source now = sources.stream().filter(x -> x.id().equals(b.id())).findFirst().orElse(null);
                boolean on = b.group().equals(PATCHBAY) ? !ownPatchbayOn && (now == null || now.enabled()) : now == null || now.enabled();
                next.add(b.withEnabled(on));
            }
            next.addAll(own);
            if (next.stream().noneMatch(x -> x.group().equals(PATCHBAY) && x.enabled()))
                next.replaceAll(x -> x.id().equals(BUILTIN.get(0).id()) ? x.withEnabled(true) : x);
            idle = true;
            draft = null;
            message.setText(PatchbayLauncher.t("Built-in sources restored."));
            commit(next);
        }

        private void commit(List<Source> next) {
            try {
                save(next);
                sources = all();
                if (draft != null) {
                    Source keep = draft;
                    draft = sources.stream().filter(x -> x.id().equals(keep.id())).findFirst().orElse(keep);
                }
                rebuild();
                changed.run();
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, String.valueOf(ex.getMessage()), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
}

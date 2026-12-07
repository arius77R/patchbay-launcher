import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * catalog.json in the author's list (bitwig-mods-list): a GitHub Action gathers, every 30 minutes, the release
 * lists and file trees of the known sources (the list's sources.json and the built-in ones) with its own token
 * (5000 requests an hour). The launcher reads that one file from raw.githubusercontent.com, which doesn't count
 * against GitHub's limit of 60 API requests an hour per address, and answers those API requests from it. A source
 * that isn't in it (one the user added), and everything when the file is missing, out of date or unreadable, goes to
 * GitHub's API as before.
 *
 * Format 1: { "format": 1, "generated_at": "2026-12-07T12:00:00Z", "repos": { "owner/name": {
 *   "releases": [ GitHub release objects, newest first, complete ], "tree": { GitHub git tree, recursive } } } }
 * Repository keys are lower case. Either part may be missing for a repository.
 */
final class Catalog {
    private Catalog() { }

    static final String URL = "https://raw.githubusercontent.com/" + Sources.LIST_REPO + "/HEAD/catalog.json";
    static final int FORMAT = 1;
    /** Older than this the Action has stopped: the API is asked instead. The Action rewrites the file at least daily. */
    static final Duration MAX_AGE = Duration.ofHours(48);

    private static final Pattern API = Pattern.compile("https://api\\.github\\.com/repos/([^/?#]+/[^/?#]+)(/[^#]*)?");
    private static final Pattern RELEASES = Pattern.compile("/releases\\?per_page=(\\d+)(?:&page=(\\d+))?");

    /** The catalog of this run: null until asked, EMPTY when there is none (until a Refresh). */
    private static volatile Map<String, Object> repos;
    private static final Map<String, Object> EMPTY = Map.of();
    private static volatile String why = "not read yet";

    /** For "System information": whether the catalog is in use, or why not. */
    static String status() { return why; }

    /** A Refresh: the catalog is read again on the next request. */
    static void forget() { repos = null; }

    /**
     * The answer to a GitHub API request from the catalog, or null when the request has to go to GitHub: an
     * unknown repository, a request the catalog doesn't cover, or no usable catalog.
     */
    static String answer(String url) {
        if (System.getProperty("launcher.fixtures") != null && System.getProperty("launcher.catalog") == null) return null; // offline tests
        Matcher m = API.matcher(url);
        if (!m.matches()) return null;
        Map<String, Object> all = load();
        if (all.isEmpty()) return null;
        if (!(all.get(m.group(1).toLowerCase(Locale.ROOT)) instanceof Map<?, ?> found)) return null;
        Map<String, Object> repo = Mods.Json.object(found);
        String rest = m.group(2) == null ? "" : m.group(2);
        if (rest.equals("/git/trees/HEAD?recursive=1")) return repo.get("tree") instanceof Map ? Mods.Json.write(repo.get("tree")) : null;
        if (!(repo.get("releases") instanceof List<?> releases)) return null;
        if (rest.equals("/releases/latest")) {
            for (Object o : releases) {
                Map<String, Object> r = Mods.Json.object(o);
                if (!Boolean.TRUE.equals(r.get("draft")) && !Boolean.TRUE.equals(r.get("prerelease"))) return Mods.Json.write(r);
            }
            return null; // GitHub would say 404: let it
        }
        Matcher page = RELEASES.matcher(rest);
        if (page.matches()) {
            int per = Integer.parseInt(page.group(1)), n = page.group(2) == null ? 1 : Integer.parseInt(page.group(2));
            if (per < 1 || n < 1) return null;
            int from = Math.min(releases.size(), (n - 1) * per), to = Math.min(releases.size(), from + per);
            return Mods.Json.write(new ArrayList<>(releases.subList(from, to)));
        }
        return null;
    }

    private static synchronized Map<String, Object> load() {
        if (repos != null) return repos;
        try {
            String local = System.getProperty("launcher.catalog"); // tests: a catalog file on disk
            String text = local != null ? Files.readString(Path.of(local)) : PatchbayLauncher.httpText(URL);
            repos = parse(text, Instant.now());
            why = repos.isEmpty() ? "catalog.json unusable (" + why + ")" : "catalog.json in use (" + repos.size() + " repositories)";
        } catch (IOException | RuntimeException none) {
            repos = EMPTY;
            why = "no catalog.json (" + none.getClass().getSimpleName() + ": " + none.getMessage() + "): GitHub's API is used";
        }
        return repos;
    }

    /** The repositories in a catalog; empty when it is of another format, out of date or damaged. */
    static Map<String, Object> parse(String text, Instant now) {
        try {
            Map<String, Object> root = Mods.Json.object(Mods.Json.parse(text));
            if (!(root.get("format") instanceof Double f) || f.intValue() != FORMAT) { why = "format " + root.get("format"); return EMPTY; }
            Instant at = Instant.parse(String.valueOf(root.get("generated_at")));
            if (at.isBefore(now.minus(MAX_AGE))) { why = "out of date: " + at; return EMPTY; }
            if (!(root.get("repos") instanceof Map<?, ?> r)) { why = "no repos"; return EMPTY; }
            Map<String, Object> out = new HashMap<>();
            for (Map.Entry<String, Object> e : Mods.Json.object(r).entrySet()) out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException damaged) {
            why = "damaged: " + damaged.getMessage();
            return EMPTY;
        }
    }
}

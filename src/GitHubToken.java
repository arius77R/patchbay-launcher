import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The user's own GitHub token, for sources in private repositories (and GitHub's higher limit).
 * Kept where the system keeps secrets: macOS Keychain, Windows (DPAPI, readable only by this
 * Windows user), Linux Secret Service through secret-tool, else a file only the user can read.
 * The token never goes into argv, a log or the launcher's settings, and is sent only to GitHub.
 */
final class GitHubToken {
    private GitHubToken() { }

    static final String SERVICE = "Patchbay Launcher GitHub";
    private static final Set<String> HOSTS = Set.of("api.github.com", "github.com", "raw.githubusercontent.com", "codeload.github.com");

    /**
     * A kept token as the user described it: label (their own words), owner (the GitHub account or
     * organisation whose repositories it reads; empty: any account). The secret itself is kept apart,
     * under id, in the system's secure storage; this list holds no secret.
     */
    record Token(String id, String label, String owner) {
        /** "PBL · arius77R", or "PBL · any account". */
        String shown() { return label + " · " + (owner.isEmpty() ? PatchbayLauncher.t("any account") : owner); }
    }

    /** The id of the one token earlier versions kept; its secret stays where it was. */
    static final String FIRST = "github";

    private static volatile List<Token> tokens;
    private static final java.util.Map<String, String> secrets = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Set<String> readIds = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Whether a token may be sent with a request to this address: https, and GitHub's own hosts only. */
    static boolean forHost(String url) {
        try {
            URI u = URI.create(url);
            return "https".equals(u.getScheme()) && u.getHost() != null && HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException bad) {
            return false;
        }
    }

    /** The GitHub account an address on GitHub's hosts is about (api.github.com/repos/<owner>/…, github.com/<owner>/…), or null. */
    static String ownerOf(String url) {
        try {
            URI u = URI.create(url);
            String[] p = String.valueOf(u.getPath()).replaceFirst("^/+", "").split("/");
            String host = String.valueOf(u.getHost()).toLowerCase(java.util.Locale.ROOT);
            String owner = host.equals("api.github.com") ? p.length > 1 && p[0].equals("repos") ? p[1] : null : p.length > 0 ? p[0] : null;
            return owner == null || owner.isEmpty() ? null : owner;
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    /** The kept tokens, in the order they were added. */
    static List<Token> list() {
        List<Token> t = tokens;
        if (t != null) return t;
        synchronized (GitHubToken.class) {
            if (tokens == null) tokens = readList();
            return tokens;
        }
    }

    static boolean present() { return !list().isEmpty(); }

    /** The token for an account's repositories: the one kept for that account, else one for any account, else null. */
    static Token tokenFor(String owner) {
        Token any = null;
        for (Token t : list()) {
            if (owner != null && t.owner().equalsIgnoreCase(owner)) return t;
            if (t.owner().isEmpty() && any == null) any = t;
        }
        return any;
    }

    /** Tokens GitHub answered 401 to in this run (expired or revoked): not sent again until the launcher starts again or the token is replaced. */
    private static final Set<String> rejected = java.util.concurrent.ConcurrentHashMap.newKeySet();

    static void reject(String id) { rejected.add(id); }
    static boolean rejected(String id) { return rejected.contains(id); }

    /**
     * The token to send with a request to url, or null: only to GitHub's hosts; the token kept for the
     * repository's account, else one for any account, else (public repositories, GitHub's higher limit) the first.
     * A token GitHub rejected in this run, or whose secret can't be read, is left out.
     */
    static Token forUrl(String url) {
        if (!forHost(url) || !present()) return null;
        Token t = tokenFor(ownerOf(url));
        if (t == null || rejected(t.id())) t = list().stream().filter(x -> !rejected(x.id())).findFirst().orElse(null);
        return t == null || secret(t.id()) == null ? null : t;
    }

    /** A token's secret, read once per run. */
    static String secret(String id) {
        if (readIds.contains(id)) return secrets.get(id);
        synchronized (GitHubToken.class) {
            if (!readIds.contains(id)) {
                try { String v = clean(load(id)); if (v != null) secrets.put(id, v); } catch (IOException | InterruptedException | RuntimeException e) { }
                readIds.add(id);
            }
        }
        return secrets.get(id);
    }

    /** Keeps a new token with its description and account (one already kept for the same account is replaced). */
    static void add(String label, String owner, String token) throws IOException, InterruptedException {
        String t = clean(token);
        if (t == null) throw new IOException(PatchbayLauncher.t("That doesn't look like a GitHub token."));
        String o = owner == null ? "" : owner.strip();
        if (!o.isEmpty() && !o.matches("[A-Za-z0-9][A-Za-z0-9-]{0,38}")) throw new IOException(PatchbayLauncher.t("That doesn't look like a GitHub account name."));
        String l = label == null || label.isBlank() ? (o.isEmpty() ? "GitHub" : o) : label.strip();
        List<Token> next = new java.util.ArrayList<>(list());
        Token same = next.stream().filter(x -> x.owner().equalsIgnoreCase(o)).findFirst().orElse(null);
        String id = same != null ? same.id() : next.stream().noneMatch(x -> x.id().equals(FIRST)) ? FIRST : freshId(next);
        store(id, t);
        secrets.put(id, t);
        readIds.add(id);
        rejected.remove(id);
        Token made = new Token(id, l, o);
        if (same != null) next.replaceAll(x -> x.id().equals(id) ? made : x); else next.add(made);
        writeList(next);
    }

    /** Removes a kept token. */
    static void remove(String id) throws IOException, InterruptedException {
        erase(id);
        secrets.remove(id);
        readIds.add(id);
        List<Token> next = new java.util.ArrayList<>(list());
        next.removeIf(x -> x.id().equals(id));
        writeList(next);
    }

    private static String freshId(List<Token> taken) {
        for (int n = 2; ; n++) {
            String id = FIRST + "-" + n;
            if (taken.stream().noneMatch(x -> x.id().equals(id))) return id;
        }
    }

    // ---------- the list (no secrets) ----------

    private static Path listFile() { return PatchbayLauncher.data().resolve("github-tokens.json"); }

    /** The list; with none written yet but a token from an earlier version, that one, for any account. */
    private static List<Token> readList() {
        List<Token> out = new java.util.ArrayList<>();
        try {
            if (Files.isRegularFile(listFile())) {
                for (Object o : Mods.Json.array(Mods.Json.parse(Files.readString(listFile())))) {
                    java.util.Map<String, Object> m = Mods.Json.object(o);
                    String id = Mods.Json.text(m, "id");
                    if (id == null || !id.matches("github(-[0-9]+)?")) continue;
                    out.add(new Token(id, java.util.Objects.requireNonNullElse(Mods.Json.text(m, "label"), "GitHub"),
                        java.util.Objects.requireNonNullElse(Mods.Json.text(m, "owner"), "")));
                }
            } else if (secret(FIRST) != null) out.add(new Token(FIRST, "GitHub", ""));
        } catch (IOException | RuntimeException broken) { }
        return java.util.Collections.unmodifiableList(out);
    }

    private static void writeList(List<Token> next) throws IOException {
        List<Object> rows = new java.util.ArrayList<>();
        for (Token t : next) {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", t.id());
            m.put("label", t.label());
            m.put("owner", t.owner());
            rows.add(m);
        }
        Files.createDirectories(listFile().getParent());
        Files.writeString(listFile(), Mods.Json.write(rows));
        tokens = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(next));
    }

    /** A token as GitHub makes them: letters, digits and _ only; null for anything else. */
    static String clean(String token) {
        if (token == null) return null;
        String t = token.strip();
        if (t.length() < 20 || t.length() > 255 || !t.matches("[A-Za-z0-9_]+")) return null;
        return t;
    }

    /**
     * Asks for a token in a dialog over owner and keeps it in the background; after runs on the event thread
     * when it is kept (or the keeping failed, which is shown).
     */
    static void ask(java.awt.Window owner, Runnable after) { ask(owner, "", after); }

    /**
     * Asks for a token, its description and the account it reads (filled in with account), then keeps it
     * in the background; after runs on the event thread when it is kept (or the keeping failed, which is shown).
     */
    static void ask(java.awt.Window owner, String account, Runnable after) {
        javax.swing.JTextField label = new javax.swing.JTextField(36), who = new javax.swing.JTextField(account == null ? "" : account, 36);
        javax.swing.JPasswordField field = new javax.swing.JPasswordField(36);
        label.putClientProperty("JTextField.placeholderText", PatchbayLauncher.t("e.g. My private mods"));
        who.putClientProperty("JTextField.placeholderText", PatchbayLauncher.t("empty: any account"));
        Object[] ask = {
            Theme.wrapped(PatchbayLauncher.t("Paste a GitHub token that can read your private repositories. On github.com: Settings › Developer settings › Fine-grained tokens, with read-only access to the repositories' Contents. The token is kept in your system's secure storage and sent only to GitHub."), 420, Theme.TEXT, 13f),
            Theme.label(PatchbayLauncher.t("Description"), Theme.text(12f), Theme.MUTED), label,
            Theme.label(PatchbayLauncher.t("GitHub account the repositories belong to"), Theme.text(12f), Theme.MUTED), who,
            Theme.wrapped(PatchbayLauncher.t("One token reads the repositories of one account. For private repositories of another account, add another token."), 420, Theme.MUTED, 12f),
            Theme.label(PatchbayLauncher.t("Token"), Theme.text(12f), Theme.MUTED), field };
        if (javax.swing.JOptionPane.showConfirmDialog(owner, ask, PatchbayLauncher.t("GitHub token"), javax.swing.JOptionPane.OK_CANCEL_OPTION,
            javax.swing.JOptionPane.PLAIN_MESSAGE) != javax.swing.JOptionPane.OK_OPTION) return;
        char[] typed = field.getPassword();
        String token = new String(typed);
        java.util.Arrays.fill(typed, '\0');
        String l = label.getText(), o = who.getText();
        new Thread(() -> {
            String error = null;
            try { add(l, o, token); PatchbayLauncher.askAgain(); }
            catch (Exception ex) { error = String.valueOf(ex.getMessage()); }
            String shown = error;
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (shown != null) javax.swing.JOptionPane.showMessageDialog(owner, shown, "Patchbay Launcher", javax.swing.JOptionPane.WARNING_MESSAGE);
                if (after != null) after.run();
            });
        }, "github-token").start();
    }

    /** The page on github.com where a fine-grained token is made. */
    static final String NEW_TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new";

    /** A small round "i" that opens help(); owner is asked for when clicked, after: as for ask. */
    static javax.swing.JComponent infoButton(java.util.function.Supplier<java.awt.Window> owner, Runnable after) { return infoButton(owner, () -> "", after); }

    /** As infoButton, with the account Add token… fills in. */
    static javax.swing.JComponent infoButton(java.util.function.Supplier<java.awt.Window> owner, java.util.function.Supplier<String> account, Runnable after) {
        javax.swing.JButton b = new javax.swing.JButton() {
            @Override protected void paintComponent(java.awt.Graphics g) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                boolean hot = getModel().isRollover() || hasFocus();
                java.awt.Color c = hot ? Theme.ACCENT : Theme.MUTED;
                int d = Math.min(getWidth(), getHeight()) - 2, x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
                g2.setColor(c);
                g2.setStroke(new java.awt.BasicStroke(1.3f));
                g2.drawOval(x, y, d, d);
                g2.setFont(Theme.bold(11f));
                java.awt.FontMetrics fm = g2.getFontMetrics();
                g2.drawString("i", x + (d - fm.stringWidth("i")) / 2f + 0.5f, y + (d + fm.getAscent() - fm.getDescent()) / 2f);
                g2.dispose();
            }
        };
        b.setPreferredSize(new java.awt.Dimension(18, 18));
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setRolloverEnabled(true);
        b.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        b.setToolTipText(PatchbayLauncher.t("How to add a GitHub token"));
        b.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("How to add a GitHub token"));
        b.addActionListener(e -> help(owner.get(), account.get(), after));
        return b;
    }

    /** How to make a token on github.com and add it here, with Open GitHub, Add token… and Close. */
    static void help(java.awt.Window owner, Runnable after) { help(owner, "", after); }

    static void help(java.awt.Window owner, String account, Runnable after) {
        String[] steps = {
            PatchbayLauncher.t("On github.com open <b>Settings › Developer settings › Personal access tokens › Fine-grained tokens</b> and click <b>Generate new token</b>."),
            PatchbayLauncher.t("Name it, e.g. <i>Patchbay Launcher</i>. Choose when it expires (e.g. 90 days)."),
            PatchbayLauncher.t("<b>Repository access:</b> <i>Only select repositories</i>, then pick your private repositories."),
            PatchbayLauncher.t("<b>Permissions › Repository permissions › Contents:</b> <i>Read-only</i>."),
            PatchbayLauncher.t("Click <b>Generate token</b> and copy it (it starts with github_pat_). GitHub shows it only once."),
            PatchbayLauncher.t("In the launcher click <b>Add token…</b>, give it a description, type the account the repositories belong to and paste the token."),
        };
        StringBuilder html = new StringBuilder("<html><body style='width:440px'><ol style='margin-left:18px'>");
        for (String step : steps) html.append("<li style='margin-bottom:6px'>").append(step).append("</li>");
        html.append("</ol><p>").append(PatchbayLauncher.t("The token is kept in your system's secure storage (Keychain on Mac, protected storage on Windows) and sent only to GitHub. You can remove it in Settings at any time."))
            .append("</p><p style='margin-top:6px'>").append(PatchbayLauncher.t("One token reads the repositories of one account. For private repositories of another account, add another token."))
            .append("</p></body></html>");
        javax.swing.JLabel text = new javax.swing.JLabel(html.toString());
        text.setFont(Theme.text(13f));
        text.setForeground(Theme.TEXT);
        String github = PatchbayLauncher.t("Open GitHub"), add = PatchbayLauncher.t("Add token…"), close = PatchbayLauncher.t("Close");
        while (true) {
            int pick = javax.swing.JOptionPane.showOptionDialog(owner, text, PatchbayLauncher.t("How to add a GitHub token"), javax.swing.JOptionPane.DEFAULT_OPTION,
                javax.swing.JOptionPane.PLAIN_MESSAGE, null, new String[] { github, add, close }, add);
            if (pick == 0) { Platform.open(NEW_TOKEN_PAGE); continue; } // the steps stay open beside the page
            if (pick == 1) ask(owner, account, after);
            return;
        }
    }

    // ---------- where it is kept ----------

    /** The file for a token's secret where there is no system store (Windows: sealed by DPAPI); the first keeps its old name. */
    private static Path file(String id) { return PatchbayLauncher.data().resolve(id.equals(FIRST) ? "github-token" : "github-token" + id.substring(FIRST.length())); }

    private static String load(String id) throws IOException, InterruptedException {
        if (Platform.MAC) return run(List.of("security", "find-generic-password", "-s", SERVICE, "-a", id, "-w"), null);
        if (Platform.WINDOWS) {
            if (!Files.isRegularFile(file(id))) return null;
            String script = "$e = [Console]::In.ReadToEnd().Trim(); $s = ConvertTo-SecureString $e; "
                + "[Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))";
            return powershell(script, Files.readString(file(id)));
        }
        if (secretTool()) {
            String t = run(List.of("secret-tool", "lookup", "service", "patchbay-launcher", "account", id), null);
            if (t != null) return t;
        }
        return Files.isRegularFile(file(id)) ? Files.readString(file(id)) : null;
    }

    private static void store(String id, String t) throws IOException, InterruptedException {
        if (Platform.MAC) {
            // through security's own command line on stdin, so the token is never in a process's arguments
            String cmd = "add-generic-password -U -s \"" + SERVICE + "\" -a " + id + " -w " + t + "\n";
            run(List.of("security", "-i"), cmd);
            if (!t.equals(clean(load(id))))
                throw new IOException(PatchbayLauncher.t("The token couldn't be kept in the Keychain."));
            return;
        }
        if (Platform.WINDOWS) {
            String script = "$t = [Console]::In.ReadToEnd().Trim(); ConvertFrom-SecureString (ConvertTo-SecureString $t -AsPlainText -Force)";
            String sealed = powershell(script, t);
            if (sealed == null || sealed.isBlank()) throw new IOException(PatchbayLauncher.t("The token couldn't be kept."));
            writePrivate(file(id), sealed);
            return;
        }
        if (secretTool()) {
            run(List.of("secret-tool", "store", "--label=" + SERVICE, "service", "patchbay-launcher", "account", id), t);
            if (t.equals(clean(run(List.of("secret-tool", "lookup", "service", "patchbay-launcher", "account", id), null)))) {
                Files.deleteIfExists(file(id));
                return;
            }
        }
        writePrivate(file(id), t);
    }

    private static void erase(String id) throws IOException, InterruptedException {
        if (Platform.MAC) run(List.of("security", "delete-generic-password", "-s", SERVICE, "-a", id), null);
        else if (!Platform.WINDOWS && secretTool()) run(List.of("secret-tool", "clear", "service", "patchbay-launcher", "account", id), null);
        Files.deleteIfExists(file(id));
    }

    /** A file only this user can read (on Windows its folder is already the user's own). */
    private static void writePrivate(Path f, String text) throws IOException {
        Files.createDirectories(f.getParent());
        Path part = f.resolveSibling(f.getFileName() + ".part");
        Files.deleteIfExists(part);
        try {
            Files.createFile(part, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException noPosix) {
            Files.createFile(part);
        }
        Files.writeString(part, text);
        Files.move(part, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static boolean secretTool() {
        for (String dir : String.valueOf(System.getenv("PATH")).split(java.io.File.pathSeparator))
            if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, "secret-tool"))) return true;
        return false;
    }

    private static String powershell(String script, String input) throws IOException, InterruptedException {
        String full = "[Console]::OutputEncoding = [Text.Encoding]::UTF8; " + script;
        return run(List.of("powershell", "-NoProfile", "-NonInteractive", "-EncodedCommand", SchemeRegistration.windowsEncodedCommand(full)), input);
    }

    /** Runs a command, writes input to it, returns its first line of output when it ends well, else null. */
    private static String run(List<String> cmd, String input) throws IOException, InterruptedException {
        Process p;
        try {
            p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException missing) {
            return null;
        }
        try (OutputStream in = p.getOutputStream()) {
            if (input != null) in.write(input.getBytes(StandardCharsets.UTF_8));
        }
        byte[] out;
        try (InputStream o = p.getInputStream()) { out = o.readNBytes(64 * 1024); }
        if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
        if (p.exitValue() != 0) return null;
        String text = new String(out, StandardCharsets.UTF_8).strip();
        int nl = text.indexOf('\n');
        return nl < 0 ? text : text.substring(0, nl).strip();
    }
}

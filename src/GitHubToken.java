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

    private static volatile String cached;
    private static volatile boolean read;

    /** Whether the token may be sent with a request to this address: https, and GitHub's own hosts only. */
    static boolean forHost(String url) {
        try {
            URI u = URI.create(url);
            return "https".equals(u.getScheme()) && u.getHost() != null && HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException bad) {
            return false;
        }
    }

    /** The kept token, or null. Read once per run. */
    static String get() {
        if (read) return cached;
        synchronized (GitHubToken.class) {
            if (!read) {
                try { cached = clean(load()); } catch (IOException | InterruptedException | RuntimeException e) { cached = null; }
                read = true;
            }
        }
        return cached;
    }

    static boolean present() { return get() != null; }

    /** Keeps a new token (replacing the old one). */
    static void set(String token) throws IOException, InterruptedException {
        String t = clean(token);
        if (t == null) throw new IOException(PatchbayLauncher.t("That doesn't look like a GitHub token."));
        store(t);
        cached = t;
        read = true;
    }

    /** Removes the kept token. */
    static void remove() throws IOException, InterruptedException {
        erase();
        cached = null;
        read = true;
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
    static void ask(java.awt.Window owner, Runnable after) {
        javax.swing.JPasswordField field = new javax.swing.JPasswordField(36);
        Object[] ask = { Theme.wrapped(PatchbayLauncher.t("Paste a GitHub token that can read your private repositories. On github.com: Settings › Developer settings › Fine-grained tokens, with read-only access to the repositories' Contents. The token is kept in your system's secure storage and sent only to GitHub."), 420, Theme.TEXT, 13f), field };
        if (javax.swing.JOptionPane.showConfirmDialog(owner, ask, PatchbayLauncher.t("GitHub token"), javax.swing.JOptionPane.OK_CANCEL_OPTION,
            javax.swing.JOptionPane.PLAIN_MESSAGE) != javax.swing.JOptionPane.OK_OPTION) return;
        char[] typed = field.getPassword();
        String token = new String(typed);
        java.util.Arrays.fill(typed, '\0');
        new Thread(() -> {
            String error = null;
            try { set(token); PatchbayLauncher.askAgain(); }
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
    static javax.swing.JComponent infoButton(java.util.function.Supplier<java.awt.Window> owner, Runnable after) {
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
        b.addActionListener(e -> help(owner.get(), after));
        return b;
    }

    /** How to make a token on github.com and add it here, with Open GitHub, Add token… and Close. */
    static void help(java.awt.Window owner, Runnable after) {
        String[] steps = {
            PatchbayLauncher.t("On github.com open <b>Settings › Developer settings › Personal access tokens › Fine-grained tokens</b> and click <b>Generate new token</b>."),
            PatchbayLauncher.t("Name it, e.g. <i>Patchbay Launcher</i>. Choose when it expires (e.g. 90 days)."),
            PatchbayLauncher.t("<b>Repository access:</b> <i>Only select repositories</i>, then pick your private repositories."),
            PatchbayLauncher.t("<b>Permissions › Repository permissions › Contents:</b> <i>Read-only</i>."),
            PatchbayLauncher.t("Click <b>Generate token</b> and copy it (it starts with github_pat_). GitHub shows it only once."),
            PatchbayLauncher.t("In the launcher click <b>Add token…</b> and paste it."),
        };
        StringBuilder html = new StringBuilder("<html><body style='width:440px'><ol style='margin-left:18px'>");
        for (String step : steps) html.append("<li style='margin-bottom:6px'>").append(step).append("</li>");
        html.append("</ol><p>").append(PatchbayLauncher.t("The token is kept in your system's secure storage (Keychain on Mac, protected storage on Windows) and sent only to GitHub. You can remove it in Settings at any time."))
            .append("</p></body></html>");
        javax.swing.JLabel text = new javax.swing.JLabel(html.toString());
        text.setFont(Theme.text(13f));
        text.setForeground(Theme.TEXT);
        String github = PatchbayLauncher.t("Open GitHub"), add = present() ? PatchbayLauncher.t("Replace token…") : PatchbayLauncher.t("Add token…"), close = PatchbayLauncher.t("Close");
        while (true) {
            int pick = javax.swing.JOptionPane.showOptionDialog(owner, text, PatchbayLauncher.t("How to add a GitHub token"), javax.swing.JOptionPane.DEFAULT_OPTION,
                javax.swing.JOptionPane.PLAIN_MESSAGE, null, new String[] { github, add, close }, add);
            if (pick == 0) { Platform.open(NEW_TOKEN_PAGE); continue; } // the steps stay open beside the page
            if (pick == 1) ask(owner, after);
            return;
        }
    }

    // ---------- where it is kept ----------

    private static Path file() { return PatchbayLauncher.data().resolve("github-token"); }

    private static String load() throws IOException, InterruptedException {
        if (Platform.MAC) return run(List.of("security", "find-generic-password", "-s", SERVICE, "-a", "github", "-w"), null);
        if (Platform.WINDOWS) {
            if (!Files.isRegularFile(file())) return null;
            String script = "$e = [Console]::In.ReadToEnd().Trim(); $s = ConvertTo-SecureString $e; "
                + "[Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))";
            return powershell(script, Files.readString(file()));
        }
        if (secretTool()) {
            String t = run(List.of("secret-tool", "lookup", "service", "patchbay-launcher", "account", "github"), null);
            if (t != null) return t;
        }
        return Files.isRegularFile(file()) ? Files.readString(file()) : null;
    }

    private static void store(String t) throws IOException, InterruptedException {
        if (Platform.MAC) {
            // through security's own command line on stdin, so the token is never in a process's arguments
            String cmd = "add-generic-password -U -s \"" + SERVICE + "\" -a github -w " + t + "\n";
            run(List.of("security", "-i"), cmd);
            if (!t.equals(clean(load())))
                throw new IOException(PatchbayLauncher.t("The token couldn't be kept in the Keychain."));
            return;
        }
        if (Platform.WINDOWS) {
            String script = "$t = [Console]::In.ReadToEnd().Trim(); ConvertFrom-SecureString (ConvertTo-SecureString $t -AsPlainText -Force)";
            String sealed = powershell(script, t);
            if (sealed == null || sealed.isBlank()) throw new IOException(PatchbayLauncher.t("The token couldn't be kept."));
            writePrivate(sealed);
            return;
        }
        if (secretTool()) {
            run(List.of("secret-tool", "store", "--label=" + SERVICE, "service", "patchbay-launcher", "account", "github"), t);
            if (t.equals(clean(run(List.of("secret-tool", "lookup", "service", "patchbay-launcher", "account", "github"), null)))) {
                Files.deleteIfExists(file());
                return;
            }
        }
        writePrivate(t);
    }

    private static void erase() throws IOException, InterruptedException {
        if (Platform.MAC) run(List.of("security", "delete-generic-password", "-s", SERVICE, "-a", "github"), null);
        else if (!Platform.WINDOWS && secretTool()) run(List.of("secret-tool", "clear", "service", "patchbay-launcher", "account", "github"), null);
        Files.deleteIfExists(file());
    }

    /** A file only this user can read (on Windows its folder is already the user's own). */
    private static void writePrivate(String text) throws IOException {
        Path f = file();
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

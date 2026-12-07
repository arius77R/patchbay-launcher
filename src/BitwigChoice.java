import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Which Bitwig Studio the launcher and Patchbay use. Auto-detection looks in the usual places; when Bitwig lives
 * elsewhere (another drive, a custom folder) the user points to it here. The choice is kept in the launcher's settings
 * ("bitwigPath") and written into Patchbay's own settings the way Patchbay's chooser does (bitwig.executable in its
 * bml.properties), so Patchbay's window and Load use the same program. Patchbay's own chooser writes the same key:
 * sync() notices that and takes its choice over, so the two stay one.
 */
final class BitwigChoice {
    private BitwigChoice() { }

    private static String t(String en) { return PatchbayLauncher.t(en); }

    enum Os {
        WINDOWS, MAC, LINUX;
        static Os current() { return Platform.WINDOWS ? WINDOWS : Platform.MAC ? MAC : LINUX; }
    }

    /** exe: the program Patchbay is given (null when the pick isn't Bitwig); problem: why, in words; note: something to know about a usable pick. */
    record Result(Path exe, String problem, String note) {
        boolean ok() { return exe != null; }
    }

    // ---------- checking a pick ----------

    /**
     * Turns what the user picked into Bitwig's program, as each system's Patchbay wants it: Windows "Bitwig Studio.exe"
     * (or the folder holding it), macOS the .app (its Contents/MacOS/BitwigStudio is used), Linux the bitwig-studio
     * launcher or its install folder. The files Patchbay reads must be beside it (bin/bitwig.jar, in the app
     * bundle Contents/Java/bitwig.jar).
     */
    static Result check(Path picked, Os os) {
        if (picked == null) return new Result(null, t("Nothing chosen."), null);
        Path p = picked.toAbsolutePath().normalize();
        if (!Files.exists(p)) return new Result(null, t("That path doesn't exist."), null);
        Path exe = switch (os) {
            case WINDOWS -> windowsExe(p);
            case MAC -> macExe(p);
            case LINUX -> linuxExe(p);
        };
        if (exe == null) return new Result(null, switch (os) {
            case WINDOWS -> t("That isn't Bitwig Studio.exe, nor a folder with it.");
            case MAC -> t("That isn't Bitwig Studio.app, nor a folder with it.");
            case LINUX -> t("That isn't Bitwig's bitwig-studio program, nor its install folder.");
        }, null);
        Path real = exe;
        try { real = exe.toRealPath(); } catch (IOException ignored) { }
        Path jar = os == Os.MAC ? real.getParent().getParent().resolve("Java").resolve("bitwig.jar") : real.getParent().resolve("bin").resolve("bitwig.jar");
        if (!Files.isRegularFile(jar))
            return new Result(null, t("Bitwig's files aren't beside it (%s), so this isn't a complete Bitwig Studio install.")
                .replace("%s", os == Os.MAC ? "Contents/Java/bitwig.jar" : "bin/bitwig.jar"), null);
        String note = null;
        if (os == Os.LINUX && p.toString().toLowerCase(Locale.ROOT).contains("flatpak"))
            note = t("This is the Flatpak version of Bitwig. It runs in a sandbox, and Patchbay starts the program directly, so mods may not load. The .deb or .rpm package works best.");
        return new Result(exe, null, note);
    }

    private static Path windowsExe(Path p) {
        if (Files.isRegularFile(p)) {
            String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
            return n.endsWith(".exe") && n.startsWith("bitwig") ? p : null;
        }
        List<Path> tries = new ArrayList<>(List.of(p.resolve("Bitwig Studio.exe"), p.resolve("Bitwig Studio").resolve("Bitwig Studio.exe")));
        if (p.getFileName() != null && p.getFileName().toString().equalsIgnoreCase("bin") && p.getParent() != null) tries.add(p.getParent().resolve("Bitwig Studio.exe"));
        for (Path c : tries) if (Files.isRegularFile(c)) return c;
        return null;
    }

    private static Path macExe(Path p) {
        if (Files.isDirectory(p)) {
            Path inside = p.resolve("Contents").resolve("MacOS").resolve("BitwigStudio");
            if (p.getFileName() != null && p.getFileName().toString().endsWith(".app") && Files.isRegularFile(inside)) return inside;
            Path named = p.resolve("Bitwig Studio.app").resolve("Contents").resolve("MacOS").resolve("BitwigStudio");
            if (Files.isRegularFile(named)) return named;
            try (DirectoryStream<Path> apps = Files.newDirectoryStream(p, "*.app")) {
                for (Path app : apps) {
                    Path e = app.resolve("Contents").resolve("MacOS").resolve("BitwigStudio");
                    if (Files.isRegularFile(e)) return e;
                }
            } catch (IOException ignored) { }
            return null;
        }
        boolean named = p.getFileName() != null && p.getFileName().toString().equalsIgnoreCase("BitwigStudio");
        return named && p.getParent() != null && p.getParent().getFileName() != null && p.getParent().getFileName().toString().equals("MacOS") ? p : null;
    }

    private static Path linuxExe(Path p) {
        if (Files.isDirectory(p)) {
            List<Path> tries = new ArrayList<>(List.of(p.resolve("bitwig-studio"), p.resolve("bitwig-studio").resolve("bitwig-studio")));
            if (p.getFileName() != null && p.getFileName().toString().equals("bin") && p.getParent() != null) tries.add(p.getParent().resolve("bitwig-studio"));
            for (Path c : tries) if (Files.isRegularFile(c) && Files.isExecutable(c)) return c;
            return null;
        }
        return Files.isRegularFile(p) && Files.isExecutable(p) ? p : null;
    }

    /** Where Bitwig is found without a choice: its usual places (Windows: every drive's "Bitwig Studio" and "Program Files\Bitwig Studio"). */
    static Path autoDetect(Os os) {
        List<Path> tries = new ArrayList<>();
        switch (os) {
            case WINDOWS -> {
                String pf = System.getenv("ProgramFiles");
                tries.add(Path.of(pf != null ? pf : "C:\\Program Files", "Bitwig Studio", "Bitwig Studio.exe"));
                for (Path root : FileSystems.getDefault().getRootDirectories()) {
                    tries.add(root.resolve("Bitwig Studio").resolve("Bitwig Studio.exe"));
                    tries.add(root.resolve("Program Files").resolve("Bitwig Studio").resolve("Bitwig Studio.exe"));
                }
                Path running = Path.of(System.getProperty("java.home")).getParent(); // …\Bitwig Studio\jre
                if (running != null) tries.add(running.resolve("Bitwig Studio.exe"));
            }
            case MAC -> {
                tries.add(Path.of("/Applications/Bitwig Studio.app/Contents/MacOS/BitwigStudio"));
                tries.add(Path.of(System.getProperty("user.home"), "Applications", "Bitwig Studio.app", "Contents", "MacOS", "BitwigStudio"));
            }
            case LINUX -> {
                tries.add(Path.of("/opt/bitwig-studio/bitwig-studio"));
                tries.add(Path.of("/usr/bin/bitwig-studio"));
            }
        }
        for (Path c : tries) if (Files.isRegularFile(c)) return c;
        return null;
    }

    // ---------- the choice, in the launcher's and in Patchbay's settings ----------

    private static String clean(String s) { return s == null ? "" : s.strip(); }

    /** The launcher's own choice (setting "bitwigPath"); null when Bitwig is found automatically. */
    static Path chosen() {
        String s = clean(I18n.setting("bitwigPath"));
        return s.isEmpty() ? null : Path.of(s);
    }

    /** The Bitwig in use: the choice when it is there, else the one found automatically; null when none. */
    static Path effective() {
        Path c = chosen();
        if (c != null && Files.isRegularFile(c)) return c;
        return autoDetect(Os.current());
    }

    private static Path propsFile() { return Devices.patchbaySettings().resolve("bml.properties"); }

    /** bitwig.executable in Patchbay's bml.properties as it is now; "" when it has none. */
    static String patchbayValue() {
        Path f = propsFile();
        if (!Files.isRegularFile(f)) return "";
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException | RuntimeException e) {
            return "";
        }
        return clean(p.getProperty("bitwig.executable"));
    }

    /** When Patchbay's settings file last changed (0: none): the panel looks at it to notice Patchbay's own chooser. */
    static long stamp() {
        try { return Files.getLastModifiedTime(propsFile()).toMillis(); } catch (IOException e) { return 0; }
    }

    /** Sets (or, with null, removes) bitwig.executable in Patchbay's bml.properties, all its other settings kept, written as Patchbay writes them. */
    private static void writePatchbay(Path exe) throws IOException {
        Path f = propsFile();
        Properties p = new Properties();
        if (Files.isRegularFile(f)) try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) { p.load(r); }
        if (exe == null) p.remove("bitwig.executable"); else p.setProperty("bitwig.executable", exe.toAbsolutePath().normalize().toString());
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling("bml.properties.launcher-tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) { p.store(w, "BML configuration"); }
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Keeps this program: in the launcher's settings and in Patchbay's. */
    static void choose(Path exe) throws IOException {
        writePatchbay(exe);
        I18n.remember("bitwigPath", exe.toAbsolutePath().normalize().toString());
        I18n.remember("bitwigSeen", exe.toAbsolutePath().normalize().toString());
    }

    /** Back to automatic: the choice is dropped from both. */
    static void reset() throws IOException {
        writePatchbay(null);
        I18n.remember("bitwigPath", "");
        I18n.remember("bitwigSeen", "");
    }

    /** Called when sync() took over a choice made outside the launcher (in Patchbay's own window). */
    static volatile Runnable onExternalChange = () -> { };

    /**
     * Makes the two one. The launcher remembers what Patchbay's key held when it last looked ("bitwigSeen"): if it
     * holds something else now, Patchbay's own chooser was used and that choice is taken over (when it is a real
     * Bitwig and not just the default Patchbay saves along with other settings); if it is unchanged, the launcher's
     * choice is written into it again when it went missing (a deleted settings folder, a new Patchbay).
     * True when the launcher's choice changed.
     */
    static synchronized boolean sync() {
        String mine = clean(I18n.setting("bitwigPath")), seen = clean(I18n.setting("bitwigSeen")), cur = patchbayValue();
        try {
            if (cur.equals(seen)) {
                if (!mine.isEmpty() && !mine.equals(cur)) { writePatchbay(Path.of(mine)); I18n.remember("bitwigSeen", mine); }
                return false;
            }
            I18n.remember("bitwigSeen", cur);
            if (!cur.isEmpty() && !cur.equals(mine)) {
                Result r = check(Path.of(cur), Os.current());
                if (r.ok() && !r.exe().equals(autoDetect(Os.current()))) {
                    I18n.remember("bitwigPath", cur);
                    onExternalChange.run();
                    return true;
                }
            }
            if (cur.isEmpty() && !mine.isEmpty()) { writePatchbay(Path.of(mine)); I18n.remember("bitwigSeen", mine); }
            else if (!mine.isEmpty() && !cur.equals(mine)) { writePatchbay(Path.of(mine)); I18n.remember("bitwigSeen", mine); }
        } catch (IOException | RuntimeException ignored) { }
        return false;
    }

    // ---------- the screen ----------

    private static final java.util.List<Bar> BARS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Every line showing the choice reads it again (it was made in another place, or in Patchbay's window). */
    static void refreshBars() { for (Bar b : BARS) b.refresh(); }

    /** One line: where Bitwig is and how it was found, with its Change… key; the setting's section and the Patchbay panel's strip both use it. */
    static final class Bar extends JPanel {
        private final JLabel state = Theme.label(" ", Theme.text(13f), Theme.MUTED);
        private final JLabel path = Theme.label(" ", Theme.mono(12f), Theme.TEXT);
        private final JButton change = Theme.button(t("Change…"), "secondary");
        private Runnable changed;

        Bar(Component owner, Runnable changed) {
            super(new BorderLayout(10, 0));
            this.changed = changed;
            setOpaque(false);
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            state.setAlignmentX(LEFT_ALIGNMENT);
            path.setAlignmentX(LEFT_ALIGNMENT);
            text.add(state);
            text.add(path);
            JPanel keys = new JPanel(new GridBagLayout());
            keys.setOpaque(false);
            keys.add(change);
            add(text, BorderLayout.CENTER);
            add(keys, BorderLayout.EAST);
            change.addActionListener(e -> dialog(SwingUtilities.getWindowAncestor(this), () -> { refresh(); this.changed.run(); }));
            BARS.add(this);
            refresh();
        }

        void onChanged(Runnable r) { changed = r; }

        void setBusy(boolean busy) { change.setEnabled(!busy); }

        void refresh() {
            Path chosen = chosen(), shown = effective();
            if (shown == null) {
                state.setText(t("Bitwig Studio wasn't found."));
                state.setForeground(Theme.FAULT_TEXT);
                path.setText(t("Choose where it is installed."));
                change.setText(t("Choose Bitwig…"));
            } else {
                boolean mine = chosen != null && chosen.equals(shown);
                state.setText(mine ? t("Bitwig Studio · your choice") : t("Bitwig Studio · found automatically"));
                state.setForeground(Theme.MUTED);
                path.setText(shown.toString());
                change.setText(t("Change…"));
            }
            path.setToolTipText(path.getText());
        }
    }

    /** What to pick, said for this system. */
    private static String hint(Os os) {
        return switch (os) {
            case WINDOWS -> t("Pick Bitwig Studio.exe, or paste the folder it is in (for example D:\\Bitwig Studio).");
            case MAC -> t("Pick Bitwig Studio.app, or paste its path (for example /Volumes/Music/Bitwig Studio.app).");
            case LINUX -> t("Pick the bitwig-studio program, or paste Bitwig's install folder (for example /mnt/otherdrive/bitwig-studio).");
        };
    }

    /**
     * The window to point to Bitwig: the path (typed, pasted or picked), a line saying at once whether it is a Bitwig
     * Studio, Save, and "Use auto-detect" to drop the choice. changed runs after a save or a reset.
     */
    static void dialog(Window owner, Runnable changed) {
        Os os = Os.current();
        JDialog d = new JDialog(owner, t("Bitwig Studio"), Dialog.ModalityType.APPLICATION_MODAL);
        JTextField field = new JTextField(46);
        Path shown = effective();
        field.setText(shown == null ? "" : shown.toString());
        field.setFont(Theme.mono(12f));
        JLabel verdict = Theme.label(" ", Theme.text(13f), Theme.MUTED);
        JLabel note = Theme.label(" ", Theme.text(12f), Theme.MUTED);
        JButton browse = Theme.button(t("Browse…"), "secondary");
        JButton save = Theme.button(t("Save"), "primary");
        JButton auto = Theme.button(t("Use auto-detect"), "secondary");
        JButton cancel = Theme.button(t("Cancel"), "secondary");
        auto.setEnabled(chosen() != null);
        Path[] ok = new Path[1];
        Runnable validate = () -> {
            String s = field.getText().strip();
            if (s.isEmpty()) { ok[0] = null; verdict.setText(t("Paste or pick the path.")); verdict.setForeground(Theme.MUTED); note.setText(" "); save.setEnabled(false); return; }
            Result r;
            try { r = check(Path.of(s), os); } catch (InvalidPathException bad) { r = new Result(null, t("That isn't a valid path."), null); }
            ok[0] = r.exe();
            save.setEnabled(r.ok());
            verdict.setText(r.ok() ? "✓ " + t("Bitwig Studio found: ") + r.exe() : r.problem());
            verdict.setForeground(r.ok() ? Theme.TEXT : Theme.FAULT_TEXT);
            note.setText(r.note() == null ? " " : "<html><div style='width:430px'>" + r.note() + "</div></html>");
        };
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { validate.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { validate.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { validate.run(); }
        });
        browse.addActionListener(e -> { String p = pick(d, os, field.getText()); if (p != null) field.setText(p); });
        save.addActionListener(e -> {
            try { choose(ok[0]); } catch (IOException ex) {
                JOptionPane.showMessageDialog(d, t("Bitwig Studio couldn't be saved: ") + ex.getMessage(), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                return;
            }
            d.dispose();
            changed.run();
        });
        auto.addActionListener(e -> {
            try { reset(); } catch (IOException ex) {
                JOptionPane.showMessageDialog(d, ex.getMessage(), "Patchbay Launcher", JOptionPane.ERROR_MESSAGE);
                return;
            }
            d.dispose();
            changed.run();
        });
        cancel.addActionListener(e -> d.dispose());
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.getRootPane().setDefaultButton(save);

        JPanel box = new JPanel(new BorderLayout(0, 12));
        box.setBackground(Theme.FRAME);
        box.setBorder(new EmptyBorder(18, 20, 16, 20));
        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel title = Theme.label(t("Where is Bitwig Studio?"), Theme.bold(16f), Theme.STRONG);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JComponent why = Theme.wrapped(t("The launcher and Patchbay look for Bitwig in its usual places. If yours is somewhere else, for example on another drive, point to it here: both use it from then on."), 520, Theme.MUTED, 13f);
        why.setAlignmentX(Component.LEFT_ALIGNMENT);
        JComponent how = Theme.wrapped(hint(os), 520, Theme.TEXT, 13f);
        how.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(title);
        top.add(Box.createVerticalStrut(6));
        top.add(why);
        top.add(Box.createVerticalStrut(10));
        top.add(how);
        JPanel mid = new JPanel(new BorderLayout(0, 8));
        mid.setOpaque(false);
        JPanel fieldRow = new JPanel(new BorderLayout(8, 0));
        fieldRow.setOpaque(false);
        fieldRow.add(field, BorderLayout.CENTER);
        fieldRow.add(browse, BorderLayout.EAST);
        JPanel says = new JPanel();
        says.setOpaque(false);
        says.setLayout(new BoxLayout(says, BoxLayout.Y_AXIS));
        verdict.setAlignmentX(Component.LEFT_ALIGNMENT);
        note.setAlignmentX(Component.LEFT_ALIGNMENT);
        says.add(verdict);
        says.add(Box.createVerticalStrut(4));
        says.add(note);
        mid.add(fieldRow, BorderLayout.NORTH);
        mid.add(says, BorderLayout.CENTER);
        JPanel keys = new JPanel(new BorderLayout());
        keys.setOpaque(false);
        keys.add(auto, BorderLayout.WEST);
        keys.add(Theme.row(8, cancel, save), BorderLayout.EAST);
        JPanel north = new JPanel(new BorderLayout(0, 14));
        north.setOpaque(false);
        north.add(top, BorderLayout.NORTH);
        north.add(mid, BorderLayout.CENTER);
        box.add(north, BorderLayout.CENTER);
        box.add(keys, BorderLayout.SOUTH);
        d.setContentPane(box);
        validate.run();
        d.pack();
        d.setMinimumSize(new Dimension(620, d.getHeight()));
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    /** The system's own file window: Windows and macOS through FileDialog (macOS can pick the .app), Linux through Swing's, which can pick folders. */
    private static String pick(Window owner, Os os, String current) {
        Path start = null;
        try { if (!current.isBlank()) start = Path.of(current.strip()); } catch (InvalidPathException ignored) { }
        while (start != null && !Files.isDirectory(start)) start = start.getParent();
        if (os == Os.LINUX) {
            JFileChooser fc = new JFileChooser(start == null ? null : start.toFile());
            fc.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            fc.setDialogTitle(t("Choose Bitwig Studio"));
            return fc.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile().getPath() : null;
        }
        String packages = System.getProperty("apple.awt.use-file-dialog-packages");
        if (os == Os.MAC) System.setProperty("apple.awt.use-file-dialog-packages", "true");
        try {
            FileDialog fd = new FileDialog(owner instanceof Frame f ? f : null, t("Choose Bitwig Studio"), FileDialog.LOAD);
            if (owner instanceof Dialog dd) fd = new FileDialog(dd, t("Choose Bitwig Studio"), FileDialog.LOAD);
            if (start != null) fd.setDirectory(start.toString());
            if (os == Os.WINDOWS) fd.setFilenameFilter((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".exe"));
            fd.setVisible(true);
            return fd.getFile() == null ? null : Path.of(fd.getDirectory(), fd.getFile()).toString();
        } finally {
            if (os == Os.MAC) { if (packages == null) System.clearProperty("apple.awt.use-file-dialog-packages"); else System.setProperty("apple.awt.use-file-dialog-packages", packages); }
        }
    }
}

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;

/**
 * Patchbay inside the launcher's window, instead of Patchbay's own window: the installed mods with their ticks,
 * the Bitwig and whether Patchbay has a map for it, and Load, which prepares the ticked mods and starts Bitwig the
 * way Load in Patchbay's window does (through a PatchbayBackend). Patchbay's window stays one click away
 * ("Open Patchbay window") for what the panel doesn't do (Import Map, Debug Mode, sessions).
 */
final class PatchbayPanel extends JPanel {
    private static String t(String en) { return PatchbayLauncher.t(en); }

    /** Patchbay's own window (PatchbayEmbed) in the launcher's colours: what the panel shows when it can be built. */
    private PatchbayEmbed embed;
    /** Why Patchbay's window couldn't be built here (the simple panel is shown instead); null when it was. */
    private String embedProblem;
    private final CardLayout modes = new CardLayout();
    private final JPanel embedHost = new JPanel(new BorderLayout());
    private final JPanel strip = new JPanel(new BorderLayout());
    private JPanel actionsHome;
    private boolean wasBusy, wasRunning;
    private final javax.swing.Timer embedPoll = new javax.swing.Timer(400, e -> embedTick());
    private long sessionsPolled;
    /** Where Bitwig is, with Change…: at the left of the strip above Patchbay's window. */
    private final BitwigChoice.Bar bitwigBar = new BitwigChoice.Bar(null, () -> bitwigChanged());
    /** Runs after Bitwig's place changed (the launcher reads its lists again, which show what runs on that Bitwig). */
    Runnable onBitwigChanged = () -> { };
    private long propsStamp;

    private final Supplier<PatchbayBackend> backends;
    private PatchbayBackend backend;
    private PatchbayBackend.State state;
    /** The ticks on screen: saved with Load, as in Patchbay's window. */
    private final Map<String, Boolean> ticks = new LinkedHashMap<>();
    private final JLabel subtitle = Theme.label(" ", Theme.mono(12f), Theme.MUTED);
    private final JPanel note = new JPanel(new BorderLayout(12, 0));
    private final JPanel list = new JPanel();
    private final JLabel counts = Theme.label(" ", Theme.text(12f), Theme.MUTED);
    private final JButton load = Theme.button(t("Load"), "start");
    private final JButton openWindow = Theme.button(t("Open Patchbay window"), "secondary");
    private final JButton refresh = Theme.button(t("Refresh"), "secondary");
    private final JProgressBar bar = new JProgressBar(0, 1000);
    private final JLabel stage = Theme.label(" ", Theme.text(13f), Theme.MUTED);
    private final JTextArea log = new JTextArea();
    private final JScrollPane logScroll;
    private final JComponent logBox;
    private final JButton showLog = Theme.button(t("Show log"), "secondary");
    /** At the right of the title: the way back to the launcher and the minimize switch. */
    final JPanel actions = Theme.row(12);
    /** Runs when Load worked (Bitwig is on its way). */
    Runnable onLoaded = () -> { };
    private volatile boolean loading;
    private int reading;

    /** backends gives the backend for the Patchbay in use (asked anew on each look, since the user may switch versions). */
    PatchbayPanel(Supplier<PatchbayBackend> backends) {
        super();
        setLayout(modes);
        this.backends = backends;
        setBackground(Theme.WELL);
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        note.setOpaque(false);
        note.setVisible(false);

        log.setEditable(false);
        log.setFont(Theme.mono(11f));
        log.setForeground(Theme.SOFT);
        log.setBackground(Theme.FIELD == null ? Theme.WELL : Theme.FIELD);
        log.setRows(8);
        logScroll = Theme.framed(log);
        logScroll.setPreferredSize(new Dimension(10, 150));
        logBox = logScroll;
        logBox.setVisible(false);
        showLog.addActionListener(e -> showLog(!logBox.isVisible()));

        bar.setVisible(false);
        bar.setPreferredSize(new Dimension(220, 6));
        load.addActionListener(e -> loadClicked());
        openWindow.addActionListener(e -> openPatchbayWindow());
        refresh.addActionListener(e -> reload());

        JPanel listCard = new Theme.Card(new BorderLayout(), Theme.FRAME);
        listCard.setBorder(new EmptyBorder(6, 6, 6, 6));
        listCard.add(Theme.scrolling(list), BorderLayout.CENTER);
        JPanel head = new JPanel(new BorderLayout(12, 0));
        head.setOpaque(false);
        head.setBorder(new EmptyBorder(0, 0, 8, 0));
        head.add(counts, BorderLayout.WEST);
        head.add(Theme.row(8, showLog, refresh), BorderLayout.EAST);
        JPanel body = new JPanel(new BorderLayout(0, 10));
        body.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(0, 10));
        top.setOpaque(false);
        top.add(note, BorderLayout.NORTH);
        top.add(head, BorderLayout.SOUTH);
        body.add(top, BorderLayout.NORTH);
        body.add(listCard, BorderLayout.CENTER);
        body.add(logBox, BorderLayout.SOUTH);

        JPanel footLeft = new JPanel(new BorderLayout(12, 0));
        footLeft.setOpaque(false);
        JPanel barBox = new JPanel(new GridBagLayout());
        barBox.setOpaque(false);
        barBox.add(bar);
        footLeft.add(barBox, BorderLayout.WEST);
        footLeft.add(stage, BorderLayout.CENTER);
        add(Theme.page("Patchbay", subtitle, actions, body, footLeft, Theme.row(10, openWindow, load)), "simple");
        actionsHome = (JPanel) actions.getParent();
        // above Patchbay's window: the way back and the minimize switch, in the launcher's title colours
        strip.setBackground(Theme.TITLE);
        strip.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE), new EmptyBorder(6, 14, 6, 14)));
        embedHost.setBackground(Theme.WELL);
        strip.add(bitwigBar, BorderLayout.WEST);
        embedHost.add(strip, BorderLayout.NORTH);
        add(embedHost, "embedded");
        modes.show(this, "simple");
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED) == 0) return;
            if (!isDisplayable()) { embedPoll.stop(); if (embed != null) embed.dispose(); }
        });
    }

    /** The place Bitwig is at changed here (Choose Bitwig…, or Settings): Patchbay's window is built again, as it keeps the place it read. */
    void bitwigChanged() {
        bitwigPlaceRead();
        onBitwigChanged.run();
    }

    /** The same, when the launcher has already told everything else (the other bars, the lists). */
    void bitwigPlaceRead() {
        bitwigBar.refresh();
        if (embed != null && !embed.busy()) { dropEmbed(); showEmbedded(backends.get()); }
        else if (embed == null && isShowing() && !loading) reload();
        propsStamp = BitwigChoice.stamp();
    }

    /** Whether the panel shows Patchbay's own window (true) or the simple list (false). */
    boolean embedded() { return embed != null; }

    /** Why Patchbay's own window isn't shown; null when it is. */
    String embedProblem() { return embedProblem; }

    /**
     * Shows Patchbay's own window of the Patchbay in use, built anew when the version changed. False when it can't
     * be built (no Patchbay, a Patchbay whose window is made differently, -Dlauncher.embed=false): the simple panel then.
     */
    private boolean showEmbedded(PatchbayBackend b) {
        Path root = b == null ? null : b.root();
        if (!Boolean.parseBoolean(System.getProperty("launcher.embed", "true")) || PatchbayEmbed.jar(root) == null) {
            dropEmbed();
            embedProblem = root == null ? t("Patchbay isn't installed.") : "launcher.embed=false or no bml-control.jar";
            return false;
        }
        if (embed != null && embed.root.equals(root)) { embed.refresh(); return true; }
        dropEmbed();
        try {
            embed = PatchbayEmbed.open(root);
        } catch (Exception | LinkageError ex) {
            embedProblem = String.valueOf(ex);
            System.err.println("Patchbay's window couldn't be shown in the launcher: " + ex);
            return false;
        }
        embedProblem = null;
        embedHost.add(embed.view, BorderLayout.CENTER);
        strip.add(actions, BorderLayout.EAST);
        modes.show(this, "embedded");
        embedHost.revalidate();
        embedHost.repaint();
        embed.start();
        propsStamp = BitwigChoice.stamp();
        bitwigBar.refresh();
        wasBusy = false;
        wasRunning = embed.sessionRunning();
        embedPoll.start();
        Window w = SwingUtilities.getWindowAncestor(this);
        if (w != null && !Boolean.TRUE.equals(getClientProperty("focusHooked"))) {
            putClientProperty("focusHooked", true);
            // Patchbay reads everything again when its window gets the focus: here when the launcher's does
            w.addWindowFocusListener(new java.awt.event.WindowAdapter() {
                @Override public void windowGainedFocus(java.awt.event.WindowEvent e) { if (embed != null && isShowing()) embed.refresh(); }
            });
        }
        return true;
    }

    private void dropEmbed() {
        if (embed == null) return;
        embedPoll.stop();
        embedHost.remove(embed.view);
        embed.dispose();
        embed = null;
        actionsHome.add(actions, BorderLayout.SOUTH);
        modes.show(this, "simple");
    }

    /** Follows Patchbay's window: Load running (the launcher waits with a new look), Bitwig started, the Sessions poll. */
    private void embedTick() {
        if (embed == null) return;
        boolean busy = embed.busy(), running = embed.sessionRunning();
        bitwigBar.setBusy(busy || running);
        long stamp = BitwigChoice.stamp();
        if (stamp != propsStamp) { // Patchbay's own window saved its settings: its Bitwig chooser may have been used
            propsStamp = stamp;
            if (BitwigChoice.sync()) { bitwigBar.refresh(); onBitwigChanged.run(); }
        }
        if (busy != wasBusy) { wasBusy = busy; firePropertyChange("loading", !busy, busy); }
        if (running && !wasRunning) onLoaded.run();
        wasRunning = running;
        long now = System.currentTimeMillis();
        if (now - sessionsPolled >= 1200) { sessionsPolled = now; embed.pollSessions(); }
    }

    /** Cmd/Ctrl+F in the panel: Patchbay's search field. */
    void find() { if (embed != null) embed.find(); }

    /** Esc: clears a selection in Patchbay's window first; false when there was none (the panel then closes). */
    boolean escape() { return embed != null && embed.escape(); }

    private void showLog(boolean on) {
        logBox.setVisible(on);
        showLog.setText(on ? t("Hide log") : t("Show log"));
        revalidate();
        repaint();
    }

    boolean loading() { return embed != null ? embed.busy() : loading; }

    /** The line beside the progress bar (after Load: whether Bitwig came up). */
    void status(String text) {
        if (embed != null) { if (text != null && !text.isEmpty()) embed.status(text); return; }
        stage.setText(text == null || text.isEmpty() ? " " : text);
    }

    /** The panel came on screen: Patchbay's state is read again (a version switch, a mod installed in My gear). */
    void shown() {
        if (loading) return;
        if (BitwigChoice.sync()) onBitwigChanged.run(); // Patchbay's own chooser was used meanwhile
        bitwigBar.refresh();
        if (showEmbedded(backends.get())) return;
        reload();
    }

    void reload() {
        int round = ++reading;
        backend = backends.get();
        PatchbayBackend b = backend;
        load.setEnabled(false);
        stage.setText(t("Reading Patchbay's state…"));
        new Thread(() -> {
            PatchbayBackend.State s = null;
            String problem = null;
            try {
                s = b.read();
            } catch (IOException | RuntimeException ex) {
                problem = String.valueOf(ex.getMessage());
            }
            PatchbayBackend.State got = s;
            String why = problem;
            SwingUtilities.invokeLater(() -> { if (round == reading) showState(got, why); });
        }, "patchbay-state").start();
    }

    private void showState(PatchbayBackend.State s, String problem) {
        state = s;
        if (!loading) stage.setText(" ");
        ticks.clear();
        list.removeAll();
        if (s == null) {
            subtitle.setText(" ");
            showNote(problem == null ? t("Patchbay isn't installed.") : problem, false);
            counts.setText(" ");
            load.setEnabled(false);
            list.revalidate();
            list.repaint();
            return;
        }
        String bitwig = s.bitwig() == null ? t("Bitwig: version unknown") : "Bitwig " + s.bitwig();
        String map = s.bitwig() == null ? "" : s.map() != null ? " · " + t("map ✓") : " · " + t("no map");
        subtitle.setText("BML " + s.patchbay() + " · " + bitwig + map + " · " + Compat.platformName(Platform.suffix()));
        int ticked = 0, off = 0;
        for (PatchbayBackend.ModRow r : s.mods()) {
            ticks.put(r.id(), r.ticked());
            if (r.ticked()) ticked++;
            if (r.disabledInPatchbay()) off++;
            list.add(row(r));
            list.add(Theme.hairline());
        }
        if (s.mods().isEmpty()) {
            JLabel none = Theme.label(t("No mods installed. Add some in My gear or Browse."), Theme.text(13f), Theme.MUTED);
            none.setBorder(new EmptyBorder(14, 12, 14, 12));
            list.add(none);
        }
        counts.setText(s.mods().size() + " " + t("installed") + " · " + ticked + " " + t("ticked") + (off > 0 ? " · " + off + " " + t("disabled in Patchbay") : ""));
        if (!s.scriptPresent()) showNote(t("This Patchbay has no launch script, so it can't load from the launcher. Use Patchbay's own window."), true);
        else if (s.bitwig() != null && s.map() == null) showNote(Compat.check(null, s.bitwig(), Platform.suffix(), null, null, null).reason(), true);
        else if (s.bitwigRunning()) showNote(t("Bitwig is running. Close it before Load: mods are put in place when Bitwig starts."), false);
        else hideNote();
        load.setEnabled(!loading && s.scriptPresent());
        list.revalidate();
        list.repaint();
    }

    private JComponent row(PatchbayBackend.ModRow r) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(7, 10, 7, 12));
        Theme.Switch tick = new Theme.Switch(r.ticked(), r.name(), on -> { ticks.put(r.id(), on); recount(); });
        tick.putClientProperty("off", r.disabledInPatchbay());
        tick.setEnabled(!r.disabledInPatchbay() && !loading);
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        JLabel name = Theme.label(r.name(), Theme.medium(14f), r.disabledInPatchbay() ? Theme.DIM : Theme.TEXT);
        String extra = r.id() + (r.version().isEmpty() ? "" : " · " + r.version()) + (r.bundled() ? " · " + t("part of Patchbay") : "");
        JLabel sub = Theme.label(extra, Theme.mono(11f), Theme.MUTED);
        names.add(name);
        names.add(sub);
        String status;
        Color colour;
        if (r.disabledInPatchbay()) { status = t("Disabled in Patchbay"); colour = Theme.DIM; }
        else if (r.compat() == Compat.State.UNAVAILABLE) { status = t("Not available on this Bitwig"); colour = Theme.FAULT_TEXT; }
        else if (r.compat() == Compat.State.TRANSLATED) { status = t("Translated"); colour = Theme.MUTED; }
        else if (r.compat() == Compat.State.NATIVE) { status = t("Compatible"); colour = Theme.ACCENT_TEXT; }
        else { status = " "; colour = Theme.MUTED; }
        JLabel right = Theme.label(status, Theme.text(12f), colour);
        if (r.why() != null && !r.why().isBlank()) right.setToolTipText("<html><div style='width:320px'>" + r.why() + "</div></html>");
        JPanel tickBox = new JPanel(new GridBagLayout());
        tickBox.setOpaque(false);
        tickBox.add(tick);
        row.add(tickBox, BorderLayout.WEST);
        row.add(names, BorderLayout.CENTER);
        row.add(right, BorderLayout.EAST);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private void recount() {
        if (state == null) return;
        long ticked = ticks.values().stream().filter(Boolean::booleanValue).count();
        long off = state.mods().stream().filter(PatchbayBackend.ModRow::disabledInPatchbay).count();
        counts.setText(state.mods().size() + " " + t("installed") + " · " + ticked + " " + t("ticked") + (off > 0 ? " · " + off + " " + t("disabled in Patchbay") : ""));
    }

    private void showNote(String text, boolean withWindow) {
        note.removeAll();
        JPanel card = new Theme.Card(new BorderLayout(12, 0), Theme.FRAME);
        card.setBorder(new EmptyBorder(10, 14, 10, 14));
        card.add(Theme.wrapped(text, 600, Theme.TEXT, 13f), BorderLayout.CENTER);
        if (withWindow) {
            JButton open = Theme.button(t("Open Patchbay window"), "secondary");
            open.addActionListener(e -> openPatchbayWindow());
            JPanel box = new JPanel(new GridBagLayout());
            box.setOpaque(false);
            box.add(open);
            card.add(box, BorderLayout.EAST);
        }
        note.add(card, BorderLayout.CENTER);
        note.setVisible(true);
        note.revalidate();
        note.repaint();
    }

    private void hideNote() {
        note.removeAll();
        note.setVisible(false);
    }

    // ---------- Load ----------

    private Component owner() { return SwingUtilities.getWindowAncestor(this); }

    private void loadClicked() {
        PatchbayBackend.State s = state;
        if (s == null || loading) return;
        load.setEnabled(false);
        stage.setText(t("Checking…"));
        new Thread(() -> {
            // checked again now: Bitwig or Patchbay's window may have been opened since the panel was read
            boolean bitwigRunning = Platform.bitwigRunning(), windowOpen = Platform.patchbayRunning();
            boolean noMap = s.bitwig() != null && s.map() == null;
            PatchbayLauncher.MapCheck check = !bitwigRunning && !windowOpen
                ? PatchbayLauncher.mapCheck(s.bitwig(), s.patchbay(), s.root())
                : new PatchbayLauncher.MapCheck(List.of(), true);
            SwingUtilities.invokeLater(() -> {
                stage.setText(" ");
                load.setEnabled(true);
                if (bitwigRunning) { message(t("Bitwig is already running. Close it, then press Load again."), JOptionPane.INFORMATION_MESSAGE); return; }
                if (windowOpen) { message(t("Patchbay's own window is open. Close it first, so the two don't change the same ticks."), JOptionPane.INFORMATION_MESSAGE); return; }
                if (Platform.WINDOWS && s.bitwigExe() == null) { message(t("Bitwig Studio wasn't found. Choose it in Patchbay's window, or install it in its usual place."), JOptionPane.WARNING_MESSAGE); return; }
                PatchbayLauncher.mapDecision(owner(), s.bitwig(), s.patchbay(), Compat.versions(s.root(), Platform.suffix()),
                    check, noMap, t("Load anyway"),
                    () -> PatchbayLauncher.getMapThen(check.offer(), s.bitwig(), s.patchbay(), this::reload),
                    () -> startLoad(s));
            });
        }, "load-check").start();
    }

    private void startLoad(PatchbayBackend.State s) {
        Map<String, Boolean> chosen = new LinkedHashMap<>();
        for (PatchbayBackend.ModRow r : s.mods()) chosen.put(r.id(), !r.disabledInPatchbay() && Boolean.TRUE.equals(ticks.get(r.id())));
        setLoading(true);
        log.setText("");
        PatchbayBackend b = backend;
        new Thread(() -> {
            PatchbayBackend.Result result = null;
            String failure = null;
            try {
                result = b.launch(chosen, false, new PatchbayBackend.Listener() {
                    @Override public void stage(String label, double fraction) { SwingUtilities.invokeLater(() -> showStage(label, fraction)); }
                    @Override public void log(String line) { SwingUtilities.invokeLater(() -> appendLog(line)); }
                });
            } catch (IOException | RuntimeException ex) {
                failure = String.valueOf(ex.getMessage());
            }
            PatchbayBackend.Result r = result;
            String f = failure;
            SwingUtilities.invokeLater(() -> loadEnded(r, f));
        }, "patchbay-load").start();
    }

    private void setLoading(boolean on) {
        loading = on;
        load.setEnabled(!on && state != null && state.scriptPresent());
        refresh.setEnabled(!on);
        openWindow.setEnabled(!on);
        bar.setVisible(on);
        if (on) { bar.setIndeterminate(true); stage.setText(t("Preparing mods…")); }
        for (Component c : list.getComponents()) setTicksEnabled(c, !on);
        firePropertyChange("loading", !on, on);
    }

    private void setTicksEnabled(Component c, boolean on) {
        if (c instanceof Theme.Switch sw) {
            sw.setEnabled(on && !(sw.getClientProperty("off") instanceof Boolean b && b));
            return;
        }
        if (c instanceof Container box) for (Component inside : box.getComponents()) setTicksEnabled(inside, on);
    }

    private void showStage(String label, double fraction) {
        if (!loading) return;
        stage.setText(label);
        if (fraction < 0) bar.setIndeterminate(true);
        else { bar.setIndeterminate(false); bar.setValue((int) Math.round(fraction * 1000)); }
    }

    private void appendLog(String line) {
        log.append(line + "\n");
        // the last 500 lines are enough on screen; the whole output is in Patchbay's state/launch-console.log
        int lines = log.getLineCount();
        if (lines > 500) {
            try { log.replaceRange("", 0, log.getLineStartOffset(lines - 500)); } catch (javax.swing.text.BadLocationException ignored) { }
        }
        log.setCaretPosition(log.getDocument().getLength());
    }

    /** Load is over: Bitwig is on its way, or the reason it isn't, with the end of Patchbay's output. */
    private void loadEnded(PatchbayBackend.Result r, String failure) {
        setLoading(false);
        if (r != null && r.ok()) {
            stage.setText(t("Bitwig is starting with your mods."));
            onLoaded.run();
            return;
        }
        stage.setText(t("Load failed."));
        String what = failure != null ? failure : r.problem();
        showLog(true);
        List<String> tail = r == null ? List.of() : r.log();
        failed(what, r == null ? -1 : r.exit(), tail);
        reload();
    }

    private void failed(String what, int exit, List<String> tail) {
        String details = String.join("\n", tail);
        JPanel box = new JPanel(new BorderLayout(0, 10));
        box.add(Theme.message(what + (exit > 0 ? "  (exit code " + exit + ")" : "")), BorderLayout.NORTH);
        if (!tail.isEmpty()) {
            JTextArea area = new JTextArea(details, Math.min(14, tail.size()), 70);
            area.setEditable(false);
            area.setFont(Theme.mono(11f));
            box.add(new JScrollPane(area), BorderLayout.CENTER);
        }
        String copy = t("Copy the details"), folder = t("Show the log folder"), window = t("Open Patchbay window"), close = t("Close");
        while (true) {
            int pick = JOptionPane.showOptionDialog(owner(), box, "Patchbay Launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE,
                null, new String[] { copy, folder, window, close }, close);
            if (pick == 0) Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(
                what + (exit > 0 ? " (exit code " + exit + ")" : "") + "\n\n" + details), null);
            else if (pick == 1 && state != null) Platform.open(ScriptBackend.console(state.root()).getParent().toString());
            else if (pick == 2) { openPatchbayWindow(); break; }
            else break;
        }
    }

    private void message(String text, int kind) {
        JOptionPane.showMessageDialog(owner(), text, "Patchbay Launcher", kind);
    }

    /** The way out when the panel can't do it: Patchbay's own window, as the launcher opened it before. */
    void openPatchbayWindow() {
        openWindow.setEnabled(false);
        stage.setText(t("Opening Patchbay's window…"));
        new Thread(() -> {
            String problem = null;
            try {
                if (Platform.patchbayRunning()) problem = t("Patchbay is already running.");
                else PatchbayLauncher.startPatchbay();
            } catch (IOException | RuntimeException ex) {
                problem = String.valueOf(ex.getMessage());
            }
            String p = problem;
            SwingUtilities.invokeLater(() -> {
                openWindow.setEnabled(!loading);
                stage.setText(p == null ? t("Patchbay's window is opening. Press Refresh here after closing it.") : " ");
                if (p != null) message(p, JOptionPane.INFORMATION_MESSAGE);
            });
        }, "patchbay-window").start();
    }
}

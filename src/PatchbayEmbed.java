import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.Taskbar;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.cert.Certificate;
import java.util.*;
import java.util.List;

/**
 * Patchbay's own window inside the launcher: the classes of the Patchbay in use (loader/app/bml-control.jar) are
 * loaded in a class loader of their own and its PatchbayWindow is built as Patchbay builds it, then its content
 * (sidebar, Mods, Maps, Errors, Sessions, Settings, the bars below, Load) is shown in the launcher's panel instead of
 * in a window. So every page, control and function is Patchbay's own, of the version installed.
 *
 * Only the colours change: Patchbay keeps them in PatchbayStyle's constants, built once when the class is loaded.
 * The loader hands Patchbay a PatchbayStyle whose colour numbers (in its constant pool) are the launcher's look's;
 * nothing else in Patchbay's classes is changed. A new look builds a new loader and window.
 *
 * What depends on the window itself is done here: its key shortcuts and file drop move to the panel, the window's
 * focus refresh and the Sessions page's live poll are driven by the panel.
 */
final class PatchbayEmbed {
    private static final String PKG = "dev.bitwigre.bml.";

    final JComponent view;
    private final Object window;
    private final JFrame frame;
    private final Loader loader;
    final Path root;

    /** Patchbay's Load as a floating action button (#18); null when Patchbay's own button is used. */
    LoadFab loadFab;

    private PatchbayEmbed(Path root, Loader loader, Object window, JFrame frame, JComponent view) {
        this.root = root; this.loader = loader; this.window = window; this.frame = frame; this.view = view;
    }

    /** The jar of Patchbay's window in an install; null when it has none. */
    static Path jar(Path root) {
        if (root == null) return null;
        Path jar = root.resolve("loader").resolve("app").resolve("bml-control.jar");
        return Files.isRegularFile(jar) ? jar : null;
    }

    /**
     * Patchbay's constructor builds a real {@link JFrame} titled {@code Patchbay} and, on macOS,
     * calls {@code Taskbar.setIconImage} with Patchbay's icon. That Java child of the .app stub
     * then gets its own Dock tile named Patchbay next to Patchbay Launcher. The frame is never
     * shown (the panel steals its content); this undoes the Dock/taskbar identity and keeps the
     * frame from acting as a window (EXIT_ON_CLOSE would quit the launcher).
     */
    static void hideStolenFrame(JFrame frame) {
        if (frame == null) return;
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        try {
            if (!frame.isDisplayable()) frame.setType(Window.Type.UTILITY);
        } catch (IllegalArgumentException | IllegalStateException ignored) { }
        frame.setVisible(false);
    }

    /**
     * Restores the launcher's name and Dock/taskbar icon after Patchbay's window class has run.
     * Does not set {@code JAVA_TOOL_OPTIONS} / {@code _JAVA_OPTIONS} (those would reach Bitwig).
     */
    static void reclaimHostIdentity() {
        if (Platform.MAC) System.setProperty("apple.awt.application.name", "Patchbay Launcher");
        try {
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
                java.net.URL url = PatchbayLauncher.class.getResource("/icon-128.png");
                if (url != null) Taskbar.getTaskbar().setIconImage(new ImageIcon(url).getImage());
            }
        } catch (RuntimeException | Error ignored) { }
    }

    /** Builds Patchbay's window of this install in the launcher's colours. Event thread only. */
    static PatchbayEmbed open(Path root) throws Exception {
        Path jar = jar(root);
        if (jar == null) throw new IOException("bml-control.jar not found in " + root);
        Loader loader = new Loader(jar.toUri().toURL(), PatchbayEmbed.class.getClassLoader(), palette());
        try {
            Class<?> pathsClass = loader.loadClass(PKG + "BmlPaths"), serviceClass = loader.loadClass(PKG + "BmlService");
            Class<?> windowClass = loader.loadClass(PKG + "PatchbayWindow");
            Method fromRuntime = pathsClass.getDeclaredMethod("fromRuntime");
            fromRuntime.setAccessible(true);
            Object paths = fromRuntime.invoke(null); // <root>/loader/app/bml-control.jar: the install the jar is in
            Constructor<?> sc = serviceClass.getDeclaredConstructor(pathsClass);
            sc.setAccessible(true);
            Object service = sc.newInstance(paths);
            Constructor<?> wc = windowClass.getDeclaredConstructor(serviceClass);
            wc.setAccessible(true);
            Object window = wc.newInstance(service);
            JFrame frame = (JFrame) field(window, "frame");
            JComponent view = (JComponent) frame.getContentPane();
            frame.setContentPane(new JPanel());
            hideStolenFrame(frame);
            reclaimHostIdentity();
            PatchbayEmbed e = new PatchbayEmbed(root, loader, window, frame, view);
            e.moveWindowBindings();
            e.showTiles = installShowTiles(window);
            e.loadFab = LoadFab.install(window);
            return e;
        } catch (Exception | LinkageError ex) {
            try { loader.close(); } catch (IOException ignored) { }
            if (ex instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() instanceof Exception c) throw c;
            throw ex instanceof Exception x ? x : new IOException(ex.toString(), ex);
        }
    }

    /** What show() does after making the window visible: the first reading of mods, maps, errors and sessions. */
    void start() {
        call("readEverything", true);
        call("refreshSessionState");
        call("readSessions");
        // as show() does: the list has the keyboard, not the first item of the sidebar
        if (fieldOrNull("modsTable") instanceof JComponent list) SwingUtilities.invokeLater(list::requestFocusInWindow);
    }

    /** Patchbay preparing mods or doing something else that holds its window (its "busy"). */
    boolean busy() { return Boolean.TRUE.equals(fieldOrNull("busy")); }
    /** Bitwig started by Patchbay is running (its session). */
    boolean sessionRunning() { return Boolean.TRUE.equals(fieldOrNull("sessionRunning")); }

    /** Patchbay reads everything again when its window gets the focus; the panel calls this when the launcher does. */
    void refresh() {
        if (Boolean.TRUE.equals(fieldOrNull("loaded")) && !busy()) call("readEverything", false);
    }

    /** The Sessions page reads its list every 1.2 s while it is shown (Patchbay asks whether its window is showing). */
    void pollSessions() {
        Object page = fieldOrNull("page");
        if (page != null && "SESSIONS".equals(page.toString()) && view.isShowing() && !Boolean.TRUE.equals(fieldOrNull("sessionsReading"))) call("readSessions");
    }

    /** Patchbay's status line. */
    void status(String text) { call("setStatus", text); }

    /** Cmd/Ctrl+F: Patchbay's search field. */
    void find() { run("find"); }

    /** Esc: clears a selection in Patchbay's list, as in its window; false when there was nothing to clear. */
    boolean escape() {
        for (JTable t : tables(view)) if (t.isShowing() && t.getSelectedRow() >= 0) { t.clearSelection(); return true; }
        return false;
    }

    void dispose() {
        frame.dispose();
        Object poll = fieldOrNull("prepareProgressPoll");
        if (poll instanceof javax.swing.Timer t) t.stop();
        poll = fieldOrNull("sessionsPoll");
        if (poll instanceof javax.swing.Timer t) t.stop();
    }

    // ---------- the window's own parts ----------

    private final Map<String, Action> actions = new HashMap<>();

    /** The window's shortcuts (find, add mod) and its file drop go to the view, as the window is never shown. */
    private void moveWindowBindings() {
        JRootPane rp = frame.getRootPane();
        InputMap in = rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        KeyStroke[] keys = in.keys();
        if (keys != null) for (KeyStroke k : keys) {
            Object name = in.get(k);
            Action a = rp.getActionMap().get(name);
            if (a == null || "find".equals(name)) { if (a != null) actions.put("find", a); continue; } // find: through the launcher's Cmd+F
            view.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(k, name);
            view.getActionMap().put(name, a);
            actions.put(String.valueOf(name), a);
        }
        if (frame.getTransferHandler() != null) view.setTransferHandler(frame.getTransferHandler());
        // Esc on the page clears its selection in Patchbay; here Esc also goes back to the launcher (see escape())
        JComponent main = mainPanel();
        if (main != null) main.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).remove(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
    }

    private JComponent mainPanel() {
        for (Component c : view.getComponents()) if (c instanceof JComponent j && j.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0)) != null) return j;
        return null;
    }

    private void run(String action) {
        Action a = actions.get(action);
        if (a != null) a.actionPerformed(new ActionEvent(view, ActionEvent.ACTION_PERFORMED, action));
    }

    private static List<JTable> tables(Container c) {
        List<JTable> out = new ArrayList<>();
        for (Component k : c.getComponents()) {
            if (k instanceof JTable t) out.add(t);
            else if (k instanceof Container box) out.addAll(tables(box));
        }
        return out;
    }

    // ---------- Show as tiles ----------

    private ShowTiles showTiles;

    /**
     * Patchbay's Show list (All / Ticked / Unticked / Disabled) shown as tiles with counts. Only when this
     * Patchbay has that list with those four choices and its mods table; otherwise its own list stays.
     */
    static ShowTiles installShowTiles(Object window) {
        try {
            if (!(field(window, "show") instanceof JComboBox<?> list) || !(field(window, "modsTable") instanceof JTable table)) return null;
            String[] want = { "All", "Ticked", "Unticked", "Disabled" };
            if (list.getItemCount() != want.length) return null;
            for (int i = 0; i < want.length; i++) if (!want[i].equals(String.valueOf(list.getItemAt(i)))) return null;
            Container parent = list.getParent();
            if (parent == null || counts(window) == null) return null;
            ShowTiles tiles = new ShowTiles(list);
            int at = Arrays.asList(parent.getComponents()).indexOf(list);
            parent.add(tiles, at);
            list.setVisible(false);
            list.addActionListener(ev -> tiles.select(list.getSelectedIndex()));
            Runnable update = () -> { int[] c = counts(window); if (c != null) tiles.counts(c[0], c[1], c[2]); };
            table.getModel().addTableModelListener(ev -> SwingUtilities.invokeLater(update));
            update.run();
            parent.revalidate();
            return tiles;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            System.err.println("Patchbay window: Show tiles not used: " + ex);
            return null;
        }
    }

    /** Ticked, unticked and disabled mods as Patchbay's window counts them; null when it can't be read. */
    static int[] counts(Object window) {
        try {
            Object snapshot = field(window, "snapshot");
            if (snapshot == null) return new int[3];
            Method entries = snapshot.getClass().getDeclaredMethod("entries");
            entries.setAccessible(true);
            Method ticked = null, disabled = null;
            for (Method m : window.getClass().getDeclaredMethods()) {
                if (m.getParameterCount() != 1) continue;
                if (m.getName().equals("ticked")) ticked = m;
                if (m.getName().equals("isDisabled")) disabled = m;
            }
            if (ticked == null || disabled == null) return null;
            ticked.setAccessible(true);
            disabled.setAccessible(true);
            int[] c = new int[3];
            for (Object e : (Collection<?>) entries.invoke(snapshot)) {
                if (Boolean.TRUE.equals(disabled.invoke(window, e))) c[2]++;
                else if (Boolean.TRUE.equals(ticked.invoke(window, e))) c[0]++;
                else c[1]++;
            }
            return c;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return null;
        }
    }

    // ---------- reflection ----------

    static Object field(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private Object fieldOrNull(String name) {
        try { return field(window, name); } catch (ReflectiveOperationException | RuntimeException e) { return null; }
    }

    /** Calls one of the window's methods by name; false when this Patchbay hasn't got it. */
    private boolean call(String name, Object... args) {
        for (Method m : window.getClass().getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            Class<?>[] types = m.getParameterTypes();
            boolean fits = true;
            for (int i = 0; i < args.length; i++) {
                Class<?> t = types[i].isPrimitive() ? (types[i] == boolean.class ? Boolean.class : types[i] == int.class ? Integer.class : types[i]) : types[i];
                if (args[i] != null && !t.isInstance(args[i])) fits = false;
            }
            if (!fits) continue;
            try {
                m.setAccessible(true);
                m.invoke(window, args);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                System.err.println("Patchbay window: " + name + " failed: " + e);
                return false;
            }
        }
        return false;
    }

    // ---------- colours ----------

    /** Patchbay's colour constants (PatchbayStyle) in the launcher's look in use. SHADOW: null keeps Patchbay's black. */
    static Map<String, Color> palette() {
        boolean dark = Theme.look().dark();
        Map<String, Color> p = new LinkedHashMap<>();
        p.put("TITLE", Theme.TITLE);
        p.put("FRAME", Theme.FRAME);
        p.put("HEAD", Theme.HEAD);
        p.put("WELL", Theme.FIELD); // lists and pages: the page in Modern, the "window" colour in Classic
        p.put("BLACK", Theme.INPUT); // logs
        p.put("LINE", dark ? Theme.LINE : Theme.CTRL); // the outlines of Patchbay's keys and fields: in a light look the launcher's own outline, not the pale divider
        p.put("HAIR", Theme.HAIR);
        p.put("TEXT", Theme.TEXT);
        p.put("MUTED", Theme.MUTED);
        p.put("DIM", Theme.DIM);
        p.put("FAULT", Theme.FAULT);
        p.put("FAULT_BG", Theme.SELECT_INK != null ? ClassicLook.mix(Theme.FIELD, Theme.FAULT, dark ? .22f : .12f) : Theme.DANGER_HOVER); // Classic: a tint of the list's colour
        p.put("FAULT_INK", dark ? new Color(0x1F0F0E) : Color.WHITE);
        p.put("ACCENT", Theme.ACCENT);
        p.put("ACCENT_INK", Theme.ACCENT_INK);
        // Classic selects in a dark colour with white words; Patchbay's rows keep their words, so a tint of it
        p.put("ACCENT_SEL", Theme.SELECT_INK != null ? ClassicLook.mix(Theme.FIELD, Theme.ACCENT_SEL, dark ? .45f : .28f) : Theme.ACCENT_SEL);
        p.put("CONTROL", Theme.CONTROL);
        p.put("CONTROL_HOVER", Theme.CONTROL_HOVER);
        p.put("LOG_TEXT", Theme.SOFT); // ReaderPanel's log words
        return p;
    }

    /** Patchbay's classes, with PatchbayStyle's and ReaderPanel's colours in the launcher's. */
    static final class Loader extends URLClassLoader {
        private final Map<String, Color> palette;
        private final URL jar;

        Loader(URL jar, ClassLoader parent, Map<String, Color> palette) {
            super(new URL[] { jar }, parent);
            this.jar = jar;
            this.palette = palette;
        }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            boolean style = name.equals(PKG + "PatchbayStyle"), reader = name.equals(PKG + "ReaderPanel");
            if (!style && !reader) return super.findClass(name);
            byte[] bytes;
            try (InputStream in = getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) throw new ClassNotFoundException(name);
                bytes = in.readAllBytes();
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
            try {
                if (style) bytes = Recolour.style(bytes, palette);
                else bytes = Recolour.ints(bytes, Map.of(0xC9CBCF, palette.get("LOG_TEXT").getRGB() & 0xFFFFFF));
            } catch (RuntimeException unreadable) {
                System.err.println("Patchbay colours not applied to " + name + ": " + unreadable);
            }
            return defineClass(name, bytes, 0, bytes.length, new CodeSource(jar, (Certificate[]) null));
        }
    }

    /**
     * Changes colour numbers in a class file, nothing else. In PatchbayStyle's static initializer each colour is
     * "new Color(int); putstatic NAME": the int is found in the constant pool through the code and set to the
     * launcher's colour for NAME. SHADOW (Color.BLACK) on a light look points at LINE instead.
     */
    static final class Recolour {
        private Recolour() { }

        private static final class Pool {
            final int count;
            final int[] at;
            final byte[] tag;
            final int end;
            final ByteBuffer b;

            Pool(byte[] cls) {
                b = ByteBuffer.wrap(cls);
                if (b.getInt(0) != 0xCAFEBABE) throw new IllegalArgumentException("not a class file");
                count = b.getShort(8) & 0xFFFF;
                at = new int[count];
                tag = new byte[count];
                int p = 10;
                for (int i = 1; i < count; i++) {
                    at[i] = p;
                    tag[i] = cls[p];
                    switch (cls[p]) {
                        case 1 -> p += 3 + (b.getShort(p + 1) & 0xFFFF);
                        case 3, 4, 9, 10, 11, 12, 17, 18 -> p += 5;
                        case 5, 6 -> { p += 9; i++; }
                        case 7, 8, 16, 19, 20 -> p += 3;
                        case 15 -> p += 4;
                        default -> throw new IllegalArgumentException("constant pool tag " + cls[p]);
                    }
                }
                end = p;
            }

            int u2(int p) { return b.getShort(p) & 0xFFFF; }
            String utf(int i) {
                int p = at[i], n = u2(p + 1);
                return new String(b.array(), p + 3, n, java.nio.charset.StandardCharsets.UTF_8); // ASCII names
            }
            String className(int i) { return utf(u2(at[i] + 1)); }
            /** A Fieldref or Methodref: { class, name, descriptor }. */
            String[] ref(int i) {
                int nt = u2(at[i] + 3);
                return new String[] { className(u2(at[i] + 1)), utf(u2(at[nt] + 1)), utf(u2(at[nt] + 3)) };
            }
        }

        /** Replaces int constants by value (ReaderPanel's log text colour). */
        static byte[] ints(byte[] cls, Map<Integer, Integer> swap) {
            byte[] out = cls.clone();
            Pool pool = new Pool(out);
            for (int i = 1; i < pool.count; i++) {
                if (pool.tag[i] != 3) continue;
                Integer to = swap.get(pool.b.getInt(pool.at[i] + 1));
                if (to != null) ByteBuffer.wrap(out).putInt(pool.at[i] + 1, to);
            }
            return out;
        }

        static byte[] style(byte[] cls, Map<String, Color> palette) {
            byte[] out = cls.clone();
            Pool pool = new Pool(out);
            ByteBuffer b = ByteBuffer.wrap(out);
            String self = pool.className(pool.u2(pool.end + 2));
            int p = pool.end + 6;
            p += 2 + 2 * pool.u2(p); // interfaces
            int fields = pool.u2(p);
            p += 2;
            for (int i = 0; i < fields; i++) { // fields: access, name, descriptor, attributes
                int attrs = pool.u2(p + 6);
                p += 8;
                for (int k = 0; k < attrs; k++) p += 6 + b.getInt(p + 2);
            }
            int methods = pool.u2(p);
            p += 2;
            for (int m = 0; m < methods; m++) {
                String name = pool.utf(pool.u2(p + 2));
                int attrs = pool.u2(p + 6);
                p += 8;
                for (int a = 0; a < attrs; a++) {
                    String an = pool.utf(pool.u2(p));
                    int len = b.getInt(p + 2);
                    if (name.equals("<clinit>") && an.equals("Code")) recolourCode(out, pool, self, p + 6 + 8, b.getInt(p + 6 + 4), palette);
                    p += 6 + len;
                }
            }
            return out;
        }

        private static void recolourCode(byte[] out, Pool pool, String self, int code, int length, Map<String, Color> palette) {
            ByteBuffer b = ByteBuffer.wrap(out);
            int prev = -1, prev2 = -1; // offsets of the two instructions before
            Integer lineRef = null;
            List<Integer> shadowAt = new ArrayList<>();
            for (int pc = 0; pc < length; ) {
                int at = code + pc, op = out[at] & 0xFF;
                if (op == 0xB3) { // putstatic
                    String[] f = pool.ref(pool.u2(at + 1));
                    if (f[0].equals(self) && f[2].equals("Ljava/awt/Color;")) {
                        if (f[1].equals("LINE")) lineRef = pool.u2(at + 1);
                        Color c = palette.get(f[1]);
                        if (prev >= 0 && (out[prev] & 0xFF) == 0xB7 && prev2 >= 0) { // new Color(int) before it
                            int lop = out[prev2] & 0xFF;
                            int idx = lop == 0x12 ? out[prev2 + 1] & 0xFF : lop == 0x13 ? pool.u2(prev2 + 1) : -1;
                            if (c != null && idx > 0 && pool.tag[idx] == 3) b.putInt(pool.at[idx] + 1, c.getRGB() & 0xFFFFFF);
                        } else if (prev >= 0 && (out[prev] & 0xFF) == 0xB2 && f[1].equals("SHADOW")) {
                            shadowAt.add(prev);
                        }
                    }
                }
                prev2 = prev;
                prev = at;
                pc += length(out, code, pc);
            }
            // SHADOW is Patchbay's black edge: on a light look, the look's line colour (LINE, set earlier in the same code)
            if (!Theme.look().dark() && lineRef != null) for (int at : shadowAt) b.putShort(at + 1, (short) (int) lineRef);
        }

        /** The length of the instruction at pc (JVMS 6.5). */
        static int length(byte[] c, int code, int pc) {
            int op = c[code + pc] & 0xFF;
            if (op == 0xAA || op == 0xAB) {
                int p = pc + 1 + ((4 - (pc + 1) % 4) % 4);
                ByteBuffer b = ByteBuffer.wrap(c);
                if (op == 0xAA) {
                    int low = b.getInt(code + p + 4), high = b.getInt(code + p + 8);
                    return p - pc + 12 + 4 * (high - low + 1);
                }
                return p - pc + 8 + 8 * b.getInt(code + p + 4);
            }
            if (op == 0xC4) return (c[code + pc + 1] & 0xFF) == 0x84 ? 6 : 4;
            if (op == 0x10 || op == 0x12 || (op >= 0x15 && op <= 0x19) || (op >= 0x36 && op <= 0x3A) || op == 0xA9 || op == 0xBC) return 2;
            if (op == 0x11 || op == 0x13 || op == 0x14 || op == 0x84 || (op >= 0x99 && op <= 0xA8) || (op >= 0xB2 && op <= 0xB8)
                || op == 0xBB || op == 0xBD || op == 0xC0 || op == 0xC1 || op == 0xC6 || op == 0xC7) return 3;
            if (op == 0xC5) return 4;
            if (op == 0xB9 || op == 0xBA || op == 0xC8 || op == 0xC9) return 5;
            return 1;
        }
    }
}

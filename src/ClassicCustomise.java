import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Settings › Look › Classic › Customize: the effects' strengths, the colours of the title bar, selection and background,
 * the typeface and text size, named presets, and theme files in and out. Every change is kept at once and the window is
 * built again in it (Host.apply); the section stays open across that.
 */
final class ClassicCustomise {
    /** What the section needs from the window around it. */
    interface Host {
        Window owner();
        /** Keeps the look: a theme and colour (null: unchanged) with the changes, and builds the window again. */
        void apply(String theme, String colour, ClassicCustom custom);
        void say(String message);
    }

    private static final Map<String, String> EFFECT_NAMES = new LinkedHashMap<>();
    static {
        String[][] names = { { "radius", "Button corners" }, { "gloss", "Button gloss" }, { "innerHighlight", "Top highlight" }, { "glow", "Hover glow" },
            { "titleRadius", "Title bar corners" }, { "titleSheen", "Title bar sheen" }, { "windowGradient", "Window gradient" }, { "windowSheen", "Window sheen" },
            { "selectionLift", "Selection, lighter top" }, { "selectionSink", "Selection, darker bottom" }, { "selectionOutline", "Selection outline" },
            { "selectionRim", "Selection rim" }, { "selectionGloss", "Selection gloss" }, { "inactiveSelection", "Selection without focus" }, { "fieldShade", "Shade in fields" } };
        for (String[] n : names) EFFECT_NAMES.put(n[0], n[1]);
    }

    private static final Map<String, String> COLOUR_NAMES = Map.of("title1", "Title bar, start", "title2", "Title bar, end",
        "selection", "Selection", "face", "Background");

    private final Host host;
    private final String theme, colour;
    private final boolean dark;
    private final ClassicCustom custom = ClassicCustom.current();

    private ClassicCustomise(Host host) {
        this.host = host;
        theme = Theme.classicTheme();
        colour = Theme.classicColour();
        dark = Theme.classicDark();
    }

    static JComponent build(Host host) { return new ClassicCustomise(host).section(); }

    // ---------- the section ----------

    private JComponent section() {
        boolean open = "true".equals(I18n.setting("classicCustomOpen"));
        JPanel all = new JPanel();
        all.setOpaque(false);
        all.setAlignmentX(Component.LEFT_ALIGNMENT);
        all.setLayout(new BoxLayout(all, BoxLayout.Y_AXIS));
        JButton head = Theme.button((open ? "v  " : ">  ") + PatchbayLauncher.t("Customize"), "secondary");
        head.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Customize"));
        head.addActionListener(e -> {
            I18n.remember("classicCustomOpen", String.valueOf(!open));
            host.apply(null, null, custom); // built again, open or shut
        });
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        top.setOpaque(false);
        top.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(head);
        all.add(top);
        if (!open) return all;
        all.add(Box.createVerticalStrut(8));
        all.add(presets());
        all.add(Box.createVerticalStrut(10));
        all.add(heading("Colours"));
        for (String key : ClassicCustom.COLOURS) all.add(colourRow(key));
        all.add(Box.createVerticalStrut(10));
        all.add(heading("Text"));
        all.add(fontRow());
        all.add(sizeRow());
        all.add(Box.createVerticalStrut(10));
        all.add(heading("Effects"));
        ClassicLook.Palette standard = ClassicLook.palette(theme, dark, colour);
        for (String name : EFFECT_NAMES.keySet()) all.add(effectRow(name, standard.effects.getOrDefault(name, 0f)));
        all.add(Box.createVerticalStrut(10));
        all.add(files());
        return all;
    }

    private static JComponent heading(String text) {
        JLabel l = Theme.label(PatchbayLauncher.t(text), Theme.bold(13f), Theme.TEXT);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(0, 0, 4, 0));
        return l;
    }

    private static JPanel row(String label, JComponent control) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel l = Theme.label(PatchbayLauncher.t(label), Theme.text(13f), Theme.TEXT);
        l.setPreferredSize(new Dimension(150, 28));
        row.add(l, BorderLayout.WEST);
        row.add(control, BorderLayout.CENTER);
        row.setBorder(new EmptyBorder(2, 0, 2, 0));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height + 4));
        return row;
    }

    private static JPanel flow() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        p.setOpaque(false);
        return p;
    }

    private void keep(ClassicCustom c) { host.apply(null, null, c); }

    // ---------- presets ----------

    private JComponent presets() {
        java.util.List<String> names = ClassicCustom.presetNames();
        JComboBox<String> box = new JComboBox<>(names.toArray(new String[0]));
        box.insertItemAt(PatchbayLauncher.t("(none chosen)"), 0);
        box.setSelectedIndex(0);
        box.setPreferredSize(new Dimension(100, 30));
        box.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Presets"));
        JButton use = Theme.button(PatchbayLauncher.t("Use"), "secondary");
        use.addActionListener(e -> {
            if (box.getSelectedIndex() <= 0) return;
            ClassicCustom p = ClassicCustom.preset((String) box.getSelectedItem());
            if (p != null) keep(p);
        });
        JButton save = Theme.button(PatchbayLauncher.t("Save as…"), "secondary");
        save.addActionListener(e -> {
            String name = ask(PatchbayLauncher.t("Name this preset"));
            if (name == null) return;
            custom.saveAs(name);
            host.say(PatchbayLauncher.t("Preset saved: ") + name);
            keep(custom);
        });
        JButton delete = Theme.button(PatchbayLauncher.t("Delete"), "secondary");
        delete.addActionListener(e -> {
            if (box.getSelectedIndex() <= 0) return;
            ClassicCustom.deletePreset((String) box.getSelectedItem());
            keep(custom);
        });
        JPanel buttons = flow();
        for (JButton b : new JButton[] { use, save, delete }) { if (buttons.getComponentCount() > 0) buttons.add(Box.createHorizontalStrut(6)); buttons.add(b); }
        JPanel both = new JPanel(new BorderLayout(0, 4));
        both.setOpaque(false);
        both.add(box, BorderLayout.NORTH);
        both.add(buttons, BorderLayout.CENTER);
        return row("Presets", both);
    }

    private String ask(String prompt) {
        Object o = JOptionPane.showInputDialog(host.owner(), prompt, "Patchbay Launcher", JOptionPane.PLAIN_MESSAGE, null, null, "");
        if (o == null) return null;
        String s = o.toString().strip();
        return s.isEmpty() ? null : s;
    }

    // ---------- colours ----------

    private JComponent colourRow(String key) {
        ClassicLook.Palette standard = ClassicLook.palette(theme, dark, colour);
        String mine = custom.colours(dark).get(key);
        Color shown = mine != null ? Color.decode(mine) : ClassicLook.pal.get(key);
        JButton swatch = new JButton() {
            @Override protected void paintComponent(Graphics g) {
                ClassicLook.raised(g, 0, 0, getWidth(), getHeight(), getModel().isArmed(), getModel().isRollover());
                g.setColor(shown);
                g.fillRect(5, 5, getWidth() - 10, getHeight() - 10);
                ClassicLook.edge(g, 4, 4, getWidth() - 8, getHeight() - 8, true);
            }
        };
        swatch.setPreferredSize(new Dimension(52, 28));
        swatch.setFocusable(true);
        swatch.setBorderPainted(false);
        swatch.getAccessibleContext().setAccessibleName(PatchbayLauncher.t(COLOUR_NAMES.get(key)) + " " + Theme.hex(shown));
        swatch.addActionListener(e -> {
            String picked = ColourPicker.ask(host.owner(), theme, dark, shown);
            if (picked == null) return;
            ClassicCustom c = custom.copy();
            c.colours(dark).put(key, picked);
            keep(c);
        });
        JButton reset = Theme.button(PatchbayLauncher.t("Reset"), "secondary");
        reset.setEnabled(mine != null);
        reset.addActionListener(e -> {
            ClassicCustom c = custom.copy();
            c.colours(dark).remove(key);
            keep(c);
        });
        JPanel p = flow();
        p.add(swatch);
        p.add(Box.createHorizontalStrut(8));
        p.add(Theme.label(Theme.hex(shown).toLowerCase(Locale.ROOT), Theme.mono(12f), Theme.MUTED));
        p.add(Box.createHorizontalStrut(8));
        p.add(reset);
        return row(COLOUR_NAMES.get(key), p);
    }

    // ---------- text ----------

    private JComponent fontRow() {
        java.util.List<String> families = new java.util.ArrayList<>();
        families.add(PatchbayLauncher.t("Default"));
        for (String f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)) families.add(f);
        JComboBox<String> box = new JComboBox<>(families.toArray(new String[0]));
        box.setSelectedItem(custom.font != null && families.contains(custom.font) ? custom.font : families.get(0));
        box.setMaximumRowCount(14);
        box.setPreferredSize(new Dimension(100, 30));
        box.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Typeface"));
        box.addActionListener(e -> {
            String chosen = box.getSelectedIndex() <= 0 ? null : (String) box.getSelectedItem();
            if (java.util.Objects.equals(chosen, custom.font)) return;
            ClassicCustom c = custom.copy();
            c.font = chosen;
            SwingUtilities.invokeLater(() -> keep(c));
        });
        JPanel p = flow();
        p.add(box);
        return row("Typeface", p);
    }

    private JComponent sizeRow() {
        Track t = new Track(PatchbayLauncher.t("Text size"), 70, 200, custom.size, 100, v -> {
            ClassicCustom c = custom.copy();
            c.size = Math.round(v);
            keep(c);
        }, v -> Math.round(v) + " %");
        return row("Text size", t.panel());
    }

    // ---------- effects ----------

    private JComponent effectRow(String name, float standard) {
        float max = ClassicCustom.EFFECTS.get(name);
        boolean whole = max > 1;
        float value = custom.effects.getOrDefault(name, standard);
        Track t = new Track(PatchbayLauncher.t(EFFECT_NAMES.get(name)), 0, max, value, standard, v -> {
            ClassicCustom c = custom.copy();
            float rounded = whole ? Math.round(v) : Math.round(v * 100) / 100f;
            if (Math.abs(rounded - standard) < .001f) c.effects.remove(name); else c.effects.put(name, rounded);
            keep(c);
        }, v -> whole ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.2f", v));
        return row(EFFECT_NAMES.get(name), t.panel());
    }

    /** A slider in the look: a sunken track, a raised thumb, the arrow keys and Home and End; applies when let go. */
    private static final class Track extends JPanel { // a JPanel: a bare JComponent has no accessible context to name
        private final float min, max, standard;
        private float value;
        private final java.util.function.Consumer<Float> done;
        private final java.util.function.Function<Float, String> show;
        private final JLabel number = Theme.label("", Theme.mono(12f), Theme.MUTED);

        Track(String name, float min, float max, float value, float standard, java.util.function.Consumer<Float> done,
              java.util.function.Function<Float, String> show) {
            this.min = min; this.max = max; this.value = value; this.standard = standard; this.done = done; this.show = show;
            setOpaque(false);
            keyTimer = new javax.swing.Timer(600, e -> done.accept(Track.this.value));
            keyTimer.setRepeats(false);
            setPreferredSize(new Dimension(110, 24));
            setFocusable(true);
            getAccessibleContext().setAccessibleName(name);
            number.setText(show.apply(value));
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { requestFocusInWindow(); set(e.getX()); }
                @Override public void mouseDragged(MouseEvent e) { set(e.getX()); }
                @Override public void mouseReleased(MouseEvent e) { done.accept(Track.this.value); }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) { Track.this.value = standard; done.accept(standard); } // double-click: the usual value
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    float step = (max - min) / (max > 1 ? 50f : 20f) * (e.isShiftDown() ? 5 : 1);
                    float v = Track.this.value;
                    switch (e.getKeyCode()) {
                        case KeyEvent.VK_LEFT, KeyEvent.VK_DOWN -> v -= step;
                        case KeyEvent.VK_RIGHT, KeyEvent.VK_UP -> v += step;
                        case KeyEvent.VK_HOME -> v = min;
                        case KeyEvent.VK_END -> v = max;
                        default -> { return; }
                    }
                    Track.this.value = Math.max(min, Math.min(max, v));
                    number.setText(show.apply(Track.this.value));
                    repaint();
                    e.consume();
                    keyTimer.restart(); // applied when the keys rest
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override public void focusGained(FocusEvent e) { repaint(); }
                @Override public void focusLost(FocusEvent e) { repaint(); }
            });
        }

        private final javax.swing.Timer keyTimer;

        private void set(int x) {
            float f = Math.max(0f, Math.min(1f, (x - 8) / (float) (getWidth() - 16)));
            value = min + f * (max - min);
            number.setText(show.apply(value));
            repaint();
        }

        JPanel panel() {
            JPanel p = new JPanel(new BorderLayout(8, 0));
            p.setOpaque(false);
            p.add(this, BorderLayout.CENTER);
            number.setPreferredSize(new Dimension(52, 24));
            p.add(number, BorderLayout.EAST);
            return p;
        }

        @Override protected void paintComponent(Graphics g) {
            int w = getWidth(), h = getHeight(), mid = h / 2;
            ClassicLook.edge(g, 4, mid - 3, w - 8, 6, true);
            g.setColor(ClassicLook.c("window"));
            g.fillRect(6, mid - 1, w - 12, 2);
            int at = 8 + Math.round((value - min) / (max - min) * (w - 16));
            if (value != standard) { // the usual value stays marked
                int mark = 8 + Math.round((standard - min) / (max - min) * (w - 16));
                g.setColor(ClassicLook.c("shadow"));
                g.fillRect(mark, mid + 5, 1, 4);
            }
            ClassicLook.raised(g, at - 5, mid - 9, 10, 18, false, false);
            if (isFocusOwner() && Theme.ring(this)) ClassicLook.focus(g, 1, 1, w - 2, h - 2);
        }
    }

    // ---------- theme files ----------

    private JComponent files() {
        JButton load = Theme.button(PatchbayLauncher.t("Import a theme file…"), "secondary");
        load.addActionListener(e -> importFile());
        JButton export = Theme.button(PatchbayLauncher.t("Export a theme file…"), "secondary");
        export.addActionListener(e -> exportFile());
        JButton reset = Theme.button(PatchbayLauncher.t("Reset all"), "secondary");
        reset.setEnabled(!custom.isDefault());
        reset.addActionListener(e -> keep(new ClassicCustom()));
        JPanel p = new JPanel(new java.awt.GridLayout(0, 1, 0, 6));
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(load);
        p.add(export);
        p.add(reset);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        return p;
    }

    private Frame frame() { return host.owner() instanceof Frame f ? f : null; }

    private void exportFile() {
        String name = ClassicLook.themes().stream().filter(x -> x.id().equals(theme)).findFirst().map(ClassicLook.Choice::name).orElse(theme);
        FileDialog pick = new FileDialog(frame(), PatchbayLauncher.t("Save the theme file"), FileDialog.SAVE);
        pick.setFile("my-" + theme + ".json");
        pick.setVisible(true);
        if (pick.getFile() == null) return;
        String file = pick.getFile().toLowerCase(Locale.ROOT).endsWith(".json") ? pick.getFile() : pick.getFile() + ".json";
        String title = file.substring(0, file.length() - 5);
        try {
            Files.writeString(Path.of(pick.getDirectory(), file), ClassicCustom.themeFile(title, theme, colour, custom) + "\n", StandardCharsets.UTF_8);
            host.say(PatchbayLauncher.t("Theme file saved: ") + file);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(host.owner(), PatchbayLauncher.t("Couldn't save the theme file: ") + ex.getMessage(), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
        }
    }

    private void importFile() {
        FileDialog pick = new FileDialog(frame(), PatchbayLauncher.t("Choose a theme file"), FileDialog.LOAD);
        pick.setFilenameFilter((dir, n) -> n.toLowerCase(Locale.ROOT).endsWith(".json"));
        if (Platform.WINDOWS) pick.setFile("*.json");
        pick.setVisible(true);
        if (pick.getFile() == null) return;
        try {
            ClassicCustom.Imported in = ClassicCustom.read(Path.of(pick.getDirectory(), pick.getFile())); // all checked before any of it is used
            host.say(PatchbayLauncher.t("Theme file used: ") + in.name());
            host.apply(in.base(), in.accent() != null ? in.accent() : "default", in.custom());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(host.owner(), PatchbayLauncher.t("Couldn't use the theme file: ") + ex.getMessage(), "Patchbay Launcher", JOptionPane.WARNING_MESSAGE);
        }
    }
}

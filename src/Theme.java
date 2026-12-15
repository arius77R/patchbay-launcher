import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.InputStream;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The launcher's look: the dark greys of Patchbay's own window (its PatchbayStyle), Bitwig's orange
 * as the accent, red for what is waiting (updates, as macOS shows them), Inter and JetBrains Mono
 * (bundled), thin frames with small corners.
 */
public final class Theme {
    private Theme() { }

    // The palette of the look in use, filled by use() before any window is built; every part of the launcher paints with these.
    static Color TITLE, FRAME, HEAD, WELL, LINE, HAIR, TEXT, STRONG, SOFT, MUTED, DIM, FAULT, FAULT_TEXT, DANGER_HOVER, DISABLED;
    /** Bitwig's orange: the accent for everything you can do (ticks, Start, the main button of a section, selection). */
    static Color ACCENT, ACCENT_INK, ACCENT_SEL, ACCENT_SOFT;
    /** Orange words (the main button, links, a newer version): the accent, darker on a light background so it reads. */
    static Color ACCENT_TEXT;
    /** Something waiting for you: the count on a tab, "update" in a list (as macOS marks updates). */
    static Color BADGE, UPDATE;
    static Color CONTROL, CONTROL_HOVER, EDGE, NAV_ON;
    /** The ground of lists, the side panel and text fields: the page's own in Modern, white in Classic. */
    static Color FIELD, PANEL, INPUT;
    /** Words on a selected row; null: as they are (Modern), white on Classic's dark blue. */
    static Color SELECT_INK;
    /**
     * The outline of what you operate (keys, fields, drop-downs, check boxes, switches), apart from LINE (dividers) and EDGE (card
     * frames): the same grey as LINE in the dark and Classic looks, a firmer one on Modern light so the outline reads against white (3:1).
     */
    static Color CTRL;
    /** The box of an unticked check box, the off track of a switch, and the knobs of a switch. */
    static Color CHECK_EDGE, TRACK_OFF, KNOB_OFF, KNOB_ON;
    /** Go Patchbay under the pointer: lighter orange (the dark look uses ACCENT_SOFT, which on Modern light is a text colour). */
    static Color START_HOVER;

    // Category colours after Bitwig's track colours; the light set is darker so it reads on the pale background.
    private static final Color[] CATEGORY_DARK = { new Color(0xFF5A6E), new Color(0xFF8F3A), new Color(0xF2D34A), new Color(0xBBDD21), new Color(0x4FC42A),
        new Color(0x26D098), new Color(0x1FD0E0), new Color(0x5CA8EE), new Color(0xC36EFF), new Color(0xFF6EC0) };
    private static final Color[] CATEGORY_LIGHT = { new Color(0xC2283E), new Color(0xA55008), new Color(0x7E6500), new Color(0x5A7100), new Color(0x28770F),
        new Color(0x10775D), new Color(0x09727E), new Color(0x2C68AD), new Color(0x8A3FC7), new Color(0xB2357B) };
    /** Classic: the old sixteen-colour set, dark enough to read on white. */
    private static final Color[] CATEGORY_CLASSIC = { new Color(0x800000), new Color(0x806000), new Color(0x808000), new Color(0x008000), new Color(0x008080),
        new Color(0x000080), new Color(0x0000C0), new Color(0x800080), new Color(0x804000), new Color(0x404040) };

    /**
     * A look: its colours and how it draws keys, fields, frames and the marks in lists. The layout and sizes are the
     * same in every look.
     */
    enum Look {
        /** Patchbay's dark greys with the orange accent; buttons flat with a thin outline, states as dots and rings. */
        MODERN_DARK("modern-dark", true) {
            @Override void colours() {
                TITLE = new Color(0x121212); FRAME = new Color(0x1C1C1C); HEAD = new Color(0x242424);
                WELL = new Color(0x161616); LINE = new Color(0x3A3A3A); HAIR = new Color(0x2A2A2A);
                TEXT = new Color(0xEDEDED); STRONG = Color.WHITE; SOFT = new Color(0xCFCFCF); MUTED = new Color(0x909090); DIM = new Color(0x5C5C5C);
                FAULT = new Color(0xFF4A3D); FAULT_TEXT = new Color(0xFF7A70); DANGER_HOVER = new Color(0x2A1614); DISABLED = new Color(0x1C1C1C);
                ACCENT = new Color(0xFF6A1A); ACCENT_INK = new Color(0x161616); ACCENT_SEL = new Color(0x2E2017); ACCENT_SOFT = new Color(0xFFA36B);
                ACCENT_TEXT = new Color(0xFF6A1A);
                BADGE = new Color(0xFF4A3D); UPDATE = new Color(0xFF6A1A);
                CONTROL = new Color(0x2A2A2A); CONTROL_HOVER = new Color(0x333333); EDGE = new Color(0x3A3A3A); NAV_ON = new Color(0x2A2A2A);
                FIELD = WELL; PANEL = FRAME; INPUT = TITLE; SELECT_INK = null;
                CTRL = LINE; CHECK_EDGE = DIM; TRACK_OFF = LINE; KNOB_OFF = MUTED; KNOB_ON = ACCENT_INK; START_HOVER = ACCENT_SOFT;
            }
        },
        /**
         * The same look in daylight, in three layers: the bars and window edge in a stone grey, the page in a lighter one, cards and lists
         * in white, with headers and hovers in between. Outlines of keys and fields are firm (3:1 on white); text is 4.5:1 or better
         * on every layer, the orange words darker, the main key keeps dark words on Bitwig's orange.
         */
        MODERN_LIGHT("modern-light", false) {
            @Override void colours() {
                TITLE = new Color(0xE5E5DF); FRAME = new Color(0xFFFFFF); HEAD = new Color(0xF5F5F1);
                WELL = new Color(0xEEEEE9); LINE = new Color(0xBEBEB6); HAIR = new Color(0xE3E3DC);
                TEXT = new Color(0x1A1B1E); STRONG = new Color(0x0D0E10); SOFT = new Color(0x2F3238); MUTED = new Color(0x4C4F56); DIM = new Color(0x62666D);
                FAULT = new Color(0xC9302A); FAULT_TEXT = new Color(0xA8201A); DANGER_HOVER = new Color(0xFBE3E0); DISABLED = new Color(0xE7E7E2);
                ACCENT = new Color(0xF2600F); ACCENT_INK = new Color(0x17181A); ACCENT_SEL = new Color(0xFDE4D3); ACCENT_SOFT = new Color(0xB8410A);
                ACCENT_TEXT = new Color(0xA63A04);
                BADGE = new Color(0xC62828); UPDATE = new Color(0xA63A04);
                CONTROL = new Color(0xF7F7F4); CONTROL_HOVER = new Color(0xE7E7E1); EDGE = new Color(0xD0D0C8); NAV_ON = new Color(0xFFFFFF);
                FIELD = FRAME; PANEL = FRAME; INPUT = FRAME; SELECT_INK = null;
                CTRL = new Color(0x85888F); CHECK_EDGE = new Color(0x7D8087); TRACK_OFF = new Color(0x8E9198); KNOB_OFF = Color.WHITE; KNOB_ON = Color.WHITE; START_HOVER = new Color(0xFF7A30);
            }
            @Override Color[] categories() { return CATEGORY_LIGHT; }
        },
        /**
         * Classic Look by asanielofficial (with their permission; see ClassicLook): Bevel, Gel
         * or Glass, light or dark, in a colour, kept as three settings of their own. Raised keys and sunken fields,
         * lists on the "window" colour, the selection in its own colour with its own words.
         */
        CLASSIC("classic", false) {
            @Override void colours() {
                ClassicLook.custom = ClassicCustom.current();
                ClassicLook.Palette p = ClassicLook.palette(classicTheme(), classicDark(), classicColour(), ClassicLook.custom);
                ClassicLook.pal = p;
                Color face = p.get("face"), window = p.get("window"), text = p.get("text");
                TITLE = face; FRAME = face; WELL = face; HEAD = p.get("light");
                LINE = p.get("shadow"); EDGE = p.get("shadow"); HAIR = ClassicLook.mix(window, p.get("shadow"), p.dark ? .8f : .4f);
                TEXT = text; STRONG = text;
                SOFT = ClassicLook.mix(text, face, .08f); MUTED = ClassicLook.mix(text, face, .24f); DIM = ClassicLook.mix(text, face, .52f);
                ACCENT = p.get("wave"); ACCENT_SOFT = p.get("wave"); ACCENT_TEXT = p.get("wave");
                ACCENT_SEL = p.get("selection"); ACCENT_INK = p.get("selectionText"); SELECT_INK = p.get("selectionText");
                // the states have no token in Classic Look: one set for light, one for dark
                FAULT = new Color(p.dark ? 0xFF6B60 : 0xA80000); FAULT_TEXT = new Color(p.dark ? 0xFF8A80 : 0x900000);
                DANGER_HOVER = ClassicLook.mix(face, FAULT, .15f); DISABLED = face;
                BADGE = new Color(0xC42B1C); UPDATE = FAULT;
                CONTROL = face; CONTROL_HOVER = p.get("light"); NAV_ON = face;
                FIELD = window; PANEL = window; INPUT = window;
                CTRL = LINE; CHECK_EDGE = DIM; TRACK_OFF = LINE; KNOB_OFF = MUTED; KNOB_ON = ACCENT_INK; START_HOVER = ACCENT;
                if (!p.dark) { // the launcher's own mixes on a light Classic palette: words that must be read are 4.5:1 on the face and the window
                    DIM = readable(DIM, text, face, window);
                    ACCENT_TEXT = readable(ACCENT_TEXT, text, face, window);
                    UPDATE = readable(FAULT_TEXT, text, face, window);
                    FAULT_TEXT = readable(FAULT_TEXT, text, face, window);
                } else if (ClassicLook.isCustom(classicColour())) ACCENT_TEXT = readable(ACCENT_TEXT, text, face, window); // a very dark colour of one's own
            }
            @Override boolean dark() { return ClassicLook.pal != null && ClassicLook.pal.dark; }
            @Override Color[] categories() { return dark() ? CATEGORY_DARK : CATEGORY_CLASSIC; }
            @Override boolean classic() { return true; }
            // Windows' own faces where the system has them (macOS has Tahoma and Monaco); else the bundled ones
            @Override String face() {
                return ClassicLook.pal != null && ClassicLook.pal.style == ClassicLook.Style.GLASS ? installed("Segoe UI", "Tahoma") : installed("Tahoma");
            }
            @Override String monoFace() { return installed("Lucida Console", "Monaco"); }
        };

        /** As kept in the settings ("look"). */
        final String id;
        private final boolean darkGround;

        Look(String id, boolean dark) { this.id = id; this.darkGround = dark; }

        /** Fills the palette. */
        abstract void colours();
        /** Dark: the Mac window and the Windows title bar follow it. */
        boolean dark() { return darkGround; }
        Color[] categories() { return CATEGORY_DARK; }
        /** Classic Look: keys raised and fields sunken (ClassicLook draws them); else flat with small rounded corners. */
        boolean classic() { return false; }
        /** The system font the look uses instead of the bundled Inter and JetBrains Mono; null: the bundled ones. */
        String face() { return null; }
        String monoFace() { return null; }
        static Look of(String id) {
            for (Look l : values()) if (l.id.equals(id)) return l;
            return null;
        }
    }

    private static java.util.Set<String> families;

    /** The first of these font families the system has; null when it has none of them. */
    static String installed(String... names) {
        if (families == null)
            families = new java.util.HashSet<>(java.util.Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)));
        for (String n : names) if (families.contains(n)) return n;
        return null;
    }

    /** The colour c, moved towards ink only as far as it takes to read at 4.5:1 (WCAG AA) on each of the grounds. */
    static Color readable(Color c, Color ink, Color... grounds) {
        for (int step = 0; step <= 20; step++) {
            Color m = ClassicLook.mix(c, ink, step / 20f);
            boolean ok = true;
            for (Color g : grounds) ok &= contrast(m, g) >= 4.5;
            if (ok) return m;
        }
        return ink;
    }

    /** WCAG contrast ratio of two colours. */
    static double contrast(Color a, Color b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double luminance(Color c) {
        double[] v = { c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0 };
        for (int i = 0; i < 3; i++) v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    private static Look look;

    static { use(Look.MODERN_DARK); }

    static Look look() { return look; }

    /** Paints from now on in this look (the window is built again to show it). */
    static void use(Look l) {
        look = l;
        l.colours();
    }

    /**
     * The user's choice, kept in the launcher's settings as "look"; settings from before 0.9.11 have only
     * "appearance" (light or dark). An unknown one falls back to Modern dark.
     */
    static Look chosenLook() {
        Look l = Look.of(String.valueOf(I18n.setting("look")));
        if (l != null) return l;
        return "light".equals(I18n.setting("appearance")) ? Look.MODERN_LIGHT : Look.MODERN_DARK;
    }

    /** Whether the launcher draws its windows' title bars and frames itself: the Classic look, except on macOS. */
    static boolean ownFrames() { return look.classic() && !Platform.MAC; }

    // Classic Look's three settings, kept apart as it asks: its theme (bevel, gel, glass), dark or not, its colour.
    static String classicTheme() { return ClassicLook.themeId(String.valueOf(I18n.setting("classicTheme"))); }
    static boolean classicDark() { return "true".equals(I18n.setting("classicDark")); }
    static String classicColour() { return ClassicLook.colourId(String.valueOf(I18n.setting("classicColour"))); }

    /** Keeps the choice; "appearance" too, so an older launcher opened later still finds light or dark. */
    static void choose(Look l) {
        I18n.remember("look", l.id);
        I18n.remember("appearance", (l.classic() ? classicDark() : l.dark()) ? "dark" : "light");
    }

    /** True once the keyboard moves focus; a mouse press clears it, so a click never leaves an orange ring behind. */
    private static boolean keyboardFocus;

    private static boolean watching;

    /** Starts telling keyboard from mouse (for ring()); called once a window is built, so the toolkit isn't started early. */
    private static void watchInput() {
        if (watching) return;
        watching = true;
        // a text field's border is drawn from whether it has the focus, but Swing repaints only its caret on a focus change
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e instanceof java.awt.event.FocusEvent f && f.getComponent() instanceof javax.swing.text.JTextComponent t) t.repaint();
        }, AWTEvent.FOCUS_EVENT_MASK);
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            boolean keys = e.getID() == KeyEvent.KEY_PRESSED;
            if (keys == keyboardFocus || (!keys && e.getID() != MouseEvent.MOUSE_PRESSED)) return;
            keyboardFocus = keys;
            if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JComponent c) c.repaint();
        }, AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK);
    }

    /** The focus ring shows only while the user moves around with the keyboard. */
    static boolean ring(Component c) { return keyboardFocus && c.isFocusOwner(); }

    /** A colour for HTML in labels. */
    static String hex(Color c) { return String.format("#%06X", c.getRGB() & 0xFFFFFF); }

    private static Font regular, medium, semibold, mono;

    /** Loads the bundled fonts (Inter, JetBrains Mono); without them the system's faces stand in. */
    static void loadFonts() {
        regular = font("/fonts/Inter-Regular.ttf");
        medium = font("/fonts/Inter-Medium.ttf");
        semibold = font("/fonts/Inter-SemiBold.ttf");
        mono = font("/fonts/JetBrainsMonoNL-Regular.ttf");
    }

    private static Font font(String resource) {
        try (InputStream in = Theme.class.getResourceAsStream(resource)) {
            if (in == null) return null;
            Font f = Font.createFont(Font.TRUETYPE_FONT, in);
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(f);
            return f;
        } catch (Exception ex) {
            return null;
        }
    }

    private static final java.util.Map<String, Font> FACES = new java.util.HashMap<>();
    /** A system font by name, made once. */
    private static Font face(String name) { return FACES.computeIfAbsent(name, n -> new Font(n, Font.PLAIN, 1)); }
    /** Classic: the user's text size (percent) and, for words, their typeface. */
    private static float sized(float size) { return look.classic() ? size * ClassicLook.custom.size / 100f : size; }
    private static String ownFace() { return look.classic() && ClassicLook.custom.font != null ? installed(ClassicLook.custom.font) : null; }

    static Font text(float size) {
        size = sized(size);
        if (ownFace() != null) return face(ownFace()).deriveFont(size);
        if (look.face() != null) return face(look.face()).deriveFont(size - 1);
        return regular != null ? regular.deriveFont(size) : new Font(Font.SANS_SERIF, Font.PLAIN, Math.round(size));
    }
    static Font medium(float size) { return look.face() == null && ownFace() == null && medium != null ? medium.deriveFont(sized(size)) : text(size); }
    static Font bold(float size) {
        size = sized(size);
        if (ownFace() != null) return new Font(ownFace(), Font.BOLD, 1).deriveFont(size);
        if (look.face() != null) return new Font(look.face(), Font.BOLD, 1).deriveFont(size - 1);
        return semibold != null ? semibold.deriveFont(size) : new Font(Font.SANS_SERIF, Font.BOLD, Math.round(size));
    }
    static Font mono(float size) {
        size = sized(size);
        if (look.monoFace() != null) return face(look.monoFace()).deriveFont(size - 1);
        return mono != null ? mono.deriveFont(size) : new Font(Font.MONOSPACED, Font.PLAIN, Math.round(size));
    }

    /**
     * The look is Swing's own, which copies and pastes with Ctrl; on macOS ⌘C, ⌘V, ⌘X, ⌘A and ⌘Z
     * do it too, in every text field.
     */
    static void macEditKeys(UIDefaults d) {
        int cmd = java.awt.event.InputEvent.META_DOWN_MASK;
        String[][] keys = { { "C", javax.swing.text.DefaultEditorKit.copyAction }, { "V", javax.swing.text.DefaultEditorKit.pasteAction },
            { "X", javax.swing.text.DefaultEditorKit.cutAction }, { "A", javax.swing.text.DefaultEditorKit.selectAllAction } };
        for (String map : new String[] { "TextField.focusInputMap", "FormattedTextField.focusInputMap", "PasswordField.focusInputMap",
            "TextArea.focusInputMap", "TextPane.focusInputMap", "EditorPane.focusInputMap" }) {
            if (!(d.get(map) instanceof InputMap im)) continue;
            for (String[] k : keys) im.put(KeyStroke.getKeyStroke(k[0].charAt(0), cmd), k[1]);
            // ⌘← / ⌘→ to the start and end of the line, as everywhere else on a Mac
            im.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_LEFT, cmd), javax.swing.text.DefaultEditorKit.beginLineAction);
            im.put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_RIGHT, cmd), javax.swing.text.DefaultEditorKit.endLineAction);
        }
    }

    private static boolean editMenuOn;

    /** Right-click in any text field: Cut, Copy, Paste, Select all. */
    private static void editMenu() {
        if (editMenuOn || GraphicsEnvironment.isHeadless()) return;
        editMenuOn = true;
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (!(e instanceof java.awt.event.MouseEvent m) || !m.isPopupTrigger()
                || !(m.getComponent() instanceof javax.swing.text.JTextComponent t) || !t.isShowing()) return;
            JPopupMenu menu = new JPopupMenu();
            boolean editable = t.isEditable() && t.isEnabled();
            boolean selected = t.getSelectionStart() != t.getSelectionEnd();
            JMenuItem cut = new JMenuItem(PatchbayLauncher.t("Cut"));
            cut.setEnabled(editable && selected);
            cut.addActionListener(a -> t.cut());
            JMenuItem copy = new JMenuItem(PatchbayLauncher.t("Copy"));
            copy.setEnabled(selected);
            copy.addActionListener(a -> t.copy());
            JMenuItem paste = new JMenuItem(PatchbayLauncher.t("Paste"));
            paste.setEnabled(editable);
            paste.addActionListener(a -> t.paste());
            JMenuItem all = new JMenuItem(PatchbayLauncher.t("Select all"));
            all.addActionListener(a -> { t.requestFocusInWindow(); t.selectAll(); });
            menu.add(cut); menu.add(copy); menu.add(paste); menu.addSeparator(); menu.add(all);
            menu.show(t, m.getX(), m.getY());
            m.consume();
        }, AWTEvent.MOUSE_EVENT_MASK);
    }

    /** Sets the look before any window is built. */
    static void install() {
        watchInput();
        SPLITS.clear(); // panes of a window built before (language or appearance changed)
        try {
            UIManager.setLookAndFeel(new MetalLookAndFeel());
        } catch (Exception ignored) { }
        UIDefaults d = UIManager.getDefaults();
        d.put("ClassLoader", Theme.class.getClassLoader());
        if (Platform.MAC) macEditKeys(d);
        editMenu();
        // the right-click menu in our colours, not Metal's light grey
        d.put("PopupMenu.background", FRAME);
        d.put("PopupMenu.border", new javax.swing.plaf.BorderUIResource(BorderFactory.createCompoundBorder(
            look.classic() ? new ClassicLook.Edge(false, 2, 2, 2, 2) : BorderFactory.createLineBorder(EDGE),
            new EmptyBorder(look.classic() ? 2 : 4, 0, look.classic() ? 2 : 4, 0))));
        d.put("MenuItem.background", FRAME);
        d.put("MenuItem.foreground", TEXT);
        d.put("MenuItem.selectionBackground", ACCENT_SEL);
        d.put("MenuItem.selectionForeground", ink(true, STRONG));
        d.put("MenuItem.disabledForeground", DIM);
        d.put("MenuItem.font", new FontUIResource(text(13f)));
        d.put("MenuItem.border", new javax.swing.plaf.BorderUIResource(new EmptyBorder(5, 12, 5, 24)));
        d.put("MenuItem.acceleratorForeground", MUTED);
        if (look.classic()) d.put("MenuItemUI", ClassicMenuItem.class.getName());
        d.put("Separator.foreground", HAIR);
        d.put("Separator.background", FRAME);
        d.put("PopupMenuSeparator.foreground", HAIR);
        d.put("PopupMenuSeparator.background", FRAME);
        d.put("ButtonUI", FlatButtonUI.class.getName());
        d.put("ScrollBarUI", (look.classic() ? ClassicLook.ScrollBar.class : ThinScrollBarUI.class).getName());
        d.put("ProgressBarUI", look.classic() ? ClassicLook.Progress.class.getName() : "javax.swing.plaf.metal.MetalProgressBarUI");
        // Classic on Windows and Linux: the window and every dialog framed by the theme (ClassicFrame); macOS keeps its own
        JDialog.setDefaultLookAndFeelDecorated(ownFrames());
        d.put("RootPaneUI", ownFrames() ? ClassicFrame.class.getName() : "javax.swing.plaf.metal.MetalRootPaneUI");
        d.put("ComboBoxUI", FlatComboUI.class.getName());
        FontUIResource f = new FontUIResource(text(13f));
        for (String k : new String[] { "Label", "Button", "ComboBox", "TextField", "TextArea", "Table", "TableHeader",
            "OptionPane", "List", "CheckBox", "ToolTip", "ProgressBar", "OptionPane.message", "OptionPane.button", "EditorPane" })
            d.put(k.endsWith(".message") || k.endsWith(".button") ? k + "Font" : k + ".font", f);
        put(d, WELL, "Panel.background", "OptionPane.background", "Viewport.background", "ScrollPane.background",
            "Table.background", "SplitPane.background", "CheckBox.background", "TextArea.background", "EditorPane.background", "ProgressBar.background");
        put(d, TEXT, "Label.foreground", "Panel.foreground", "OptionPane.messageForeground", "Table.foreground", "CheckBox.foreground",
            "TextField.foreground", "TextArea.foreground", "ComboBox.foreground", "Button.foreground", "TextField.caretForeground",
            "List.foreground", "EditorPane.foreground");
        put(d, ink(true, TEXT), "ComboBox.selectionForeground", "Table.selectionForeground", "List.selectionForeground", "TextField.selectionForeground");
        put(d, ACCENT_SEL, "Table.selectionBackground", "ComboBox.selectionBackground", "List.selectionBackground", "TextField.selectionBackground");
        put(d, CONTROL, "ComboBox.background", "ComboBox.buttonBackground", "List.background");
        boolean lightModern = !look.classic() && !look.dark(); // light: a dark tooltip (white words on graphite), which stands out from white cards
        put(d, look.classic() ? ClassicLook.c("tooltip") : lightModern ? new Color(0x26282D) : CONTROL, "ToolTip.background");
        put(d, look.classic() ? ClassicLook.c("tooltipText") : lightModern ? Color.WHITE : TEXT, "ToolTip.foreground");
        put(d, INPUT, "TextField.background", "TextField.inactiveBackground");
        put(d, MUTED, "Label.disabledForeground", "ComboBox.disabledForeground", "TextField.inactiveForeground");
        put(d, HAIR, "Table.gridColor", "SplitPane.dividerFocusColor", "Separator.foreground");
        put(d, ACCENT, "ProgressBar.foreground", "ProgressBar.selectionBackground");
        put(d, CONTROL, "ComboBox.buttonShadow", "ComboBox.buttonHighlight", "ComboBox.buttonDarkShadow", "ComboBox.disabledBackground");
        d.put("ProgressBar.border", BorderFactory.createEmptyBorder());
        d.put("ProgressBar.selectionForeground", new ColorUIResource(ACCENT_INK));
        d.put("ComboBox.border", BorderFactory.createEmptyBorder(4, 8, 4, 4));
        d.put("TextField.border", look.classic() ? new ClassicLook.Edge(true, 6, 6, 6, 6)
            : new Round(4, CTRL, new Insets(7, 10, 7, 10)));
        d.put("ToolTip.border", look.classic()
            ? BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(ClassicLook.c("tooltipOutline")), new EmptyBorder(3, 5, 3, 5))
            : BorderFactory.createEmptyBorder(6, 8, 6, 8));
        d.put("ScrollPane.border", BorderFactory.createEmptyBorder());
        d.put("SplitPane.border", BorderFactory.createEmptyBorder());
        d.put("SplitPaneDivider.border", BorderFactory.createEmptyBorder());
        d.put("CheckBox.icon", new CheckIcon());
        d.put("Table.focusCellHighlightBorder", BorderFactory.createEmptyBorder());
        d.put("List.focusCellHighlightBorder", BorderFactory.createEmptyBorder(2, 8, 2, 8));
    }

    private static void put(UIDefaults d, Color c, String... keys) {
        for (String k : keys) d.put(k, new ColorUIResource(c));
    }

    // ---------- buttons ----------

    /** primary (accent), secondary (grey), start (Go Patchbay), nav (tabs), danger (outlined red). A client property "badge" (Integer) adds a red count. */
    static JButton button(String text, String kind) {
        JButton b = new JButton(text);
        b.putClientProperty("kind", kind);
        b.updateUI();
        return b;
    }

    public static final class FlatButtonUI extends BasicButtonUI {
        public static ComponentUI createUI(JComponent c) { return new FlatButtonUI(); }

        private static String kind(AbstractButton b) {
            Object k = b.getClientProperty("kind");
            return k == null ? "secondary" : k.toString();
        }

        @Override protected void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            String k = kind(b);
            b.setOpaque(false);
            b.setContentAreaFilled(false);
            b.setFocusPainted(false);
            b.setRolloverEnabled(true);
            b.setBorder(new EmptyBorder(0, 14, 0, 14));
            b.setFont(k.equals("primary") || k.equals("start") ? bold(13f) : text(13f));
            b.setHorizontalAlignment(SwingConstants.CENTER);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override public Dimension getPreferredSize(JComponent c) {
            Dimension d = super.getPreferredSize(c);
            if (d == null) return null; // a button laid out from its own parts (a row in Settings): its layout decides
            String k = kind((AbstractButton) c);
            int h = k.equals("nav") ? 30 : 32;
            if (Boolean.TRUE.equals(c.getClientProperty("small"))) h = 28;
            if (Boolean.TRUE.equals(c.getClientProperty("mini"))) h = 22;
            int w = d.width + (look.classic() ? 12 : 0) + (c.getClientProperty("badge") instanceof Integer n && n > 0 ? 26 : 0)
                + (c.getClientProperty("count") instanceof String count ? countWidth(c, count) : 0);
            return new Dimension(w, h);
        }

        /** The room a tab's count takes after its name, the gap included. */
        private static int countWidth(JComponent c, String count) {
            return look.classic() ? 5 + c.getFontMetrics(text(12f)).stringWidth("(" + count + ")")
                : 6 + c.getFontMetrics(mono(11f)).stringWidth(count);
        }

        @Override public void paint(Graphics g, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            String k = kind(b);
            if (k.equals("plain")) return;
            if (look.classic()) paintClassic(g, b, k, Boolean.TRUE.equals(b.getClientProperty("current")));
            else paintFlat(g, b, k, Boolean.TRUE.equals(b.getClientProperty("current")));
            super.paint(g, c);
        }

        /**
         * Classic Look: a raised key (ClassicLook.raised: bevelled, or Gel's and Glass's gradients), pressed while
         * pressed or chosen (a tab, ON / OFF); in Bevel the main action and Start have a dark line round them.
         */
        private static void paintClassic(Graphics g, AbstractButton b, String k, boolean on) {
            ButtonModel m = b.getModel();
            int w = b.getWidth(), h = b.getHeight();
            Graphics2D g2 = (Graphics2D) g.create();
            boolean down = on || m.isPressed() && m.isArmed();
            if (k.equals("bare")) { // the bottom bar's icons: a key only under the pointer
                if (m.isRollover() || down) ClassicLook.raised(g2, 0, 0, w, h, down, m.isRollover());
            } else {
                boolean framed = ClassicLook.bevel() && (k.equals("primary") || k.equals("start")) && b.isEnabled();
                int i = framed ? 1 : 0;
                if (framed) { g2.setColor(ClassicLook.c("dark")); g2.drawRect(0, 0, w - 1, h - 1); } // the default key's dark line
                ClassicLook.raised(g2, i, i, w - 2 * i, h - 2 * i, down, m.isRollover() && b.isEnabled());
            }
            if (!ClassicLook.bevel() && "nav".equals(k) && (on || m.isRollover()) && b.isEnabled()) { // Gel and Glass: a 2 px stripe on the front or hovered tab
                g2.setColor(ClassicLook.c(ClassicLook.pal.style == ClassicLook.Style.GEL ? "hover" : "selection"));
                g2.fillRect(3, 1, w - 6, 2);
            }
            if (ring(b)) ClassicLook.focus(g2, 4, 4, w - 8, h - 8);
            if (b.getClientProperty("badge") instanceof Integer n && n > 0) {
                String s = String.valueOf(n);
                g2.setFont(bold(11f));
                FontMetrics fm = g2.getFontMetrics();
                int bw = Math.max(16, fm.stringWidth(s) + 8), x = w - bw - 10, y = (h - 16) / 2;
                g2.setColor(BADGE);
                g2.fillRect(x, y, bw, 16);
                g2.setColor(Color.WHITE);
                g2.drawString(s, x + (bw - fm.stringWidth(s)) / 2, y + (16 + fm.getAscent() - fm.getDescent()) / 2);
            }
            g2.dispose();
        }

        /**
         * A flat control with a hairline and small corners; the chosen tab is lifted with an orange line
         * under it, the main action (Install) is outlined in orange and Start is filled with it.
         */
        private static void paintFlat(Graphics g, AbstractButton b, String k, boolean on) {
            ButtonModel m = b.getModel();
            int w = b.getWidth(), h = b.getHeight();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color bg, line;
            switch (k) {
                case "start" -> { bg = !b.isEnabled() ? CONTROL : m.isPressed() ? ACCENT.darker() : m.isRollover() ? START_HOVER : ACCENT; line = null; }
                case "nav" -> { bg = on ? NAV_ON : m.isRollover() ? HEAD : null; line = null; }
                case "bare" -> { bg = null; line = null; } // only its icon and words
                case "primary" -> { bg = !b.isEnabled() ? DISABLED : m.isRollover() ? ACCENT_SEL : CONTROL; line = b.isEnabled() ? ACCENT : HAIR; }
                case "danger" -> { bg = !b.isEnabled() ? DISABLED : m.isRollover() ? DANGER_HOVER : CONTROL; line = b.isEnabled() ? CTRL : HAIR; }
                case "accent" -> { bg = !b.isEnabled() ? DISABLED : m.isPressed() ? HEAD : m.isRollover() ? CONTROL_HOVER : CONTROL; line = b.isEnabled() ? ACCENT : HAIR; } // Accent Button: an orange 1 px line
                default -> { bg = !b.isEnabled() ? DISABLED : m.isPressed() ? HEAD : m.isRollover() ? CONTROL_HOVER : CONTROL; line = b.isEnabled() ? CTRL : HAIR; }
            }
            if (bg != null) { g2.setColor(bg); g2.fillRoundRect(0, 0, w, h, 6, 6); }
            if (line != null) { g2.setColor(line); roundRect(g2, 0, 0, w - 1, h - 1, 6); }
            if (k.equals("nav") && on) { g2.setColor(ACCENT); g2.fillRect(0, h - 2, w, 2); }
            if (ring(b)) {
                g2.setColor(ACCENT);
                g2.setStroke(new BasicStroke(2f));
                roundRect(g2, 1, 1, w - 3, h - 3, 5);
            }
            if (b.getClientProperty("badge") instanceof Integer n && n > 0) {
                String s = String.valueOf(n);
                g2.setFont(bold(11f));
                FontMetrics fm = g2.getFontMetrics();
                int bw = Math.max(18, fm.stringWidth(s) + 10), x = w - bw - 12, y = (h - 18) / 2;
                g2.setColor(BADGE);
                g2.fillRoundRect(x, y, bw, 18, 18, 18);
                g2.setColor(Color.WHITE);
                g2.drawString(s, x + (bw - fm.stringWidth(s)) / 2, y + (18 + fm.getAscent() - fm.getDescent()) / 2);
            }
            g2.dispose();
        }

        @Override protected void paintText(Graphics g, AbstractButton b, Rectangle r, String text) {
            String k = kind(b);
            boolean on = Boolean.TRUE.equals(b.getClientProperty("current"));
            if (look.classic()) { // Classic Look: the palette's words, greyed while the key can't be used
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                if (k.equals("primary") || k.equals("start") || k.equals("nav") && on) g2.setFont(bold(b.getFont().getSize2D() + 1));
                FontMetrics fm = g2.getFontMetrics();
                int shift = b.getClientProperty("badge") instanceof Integer n && n > 0 ? -13 : 0, push = b.getModel().isPressed() || on ? 1 : 0;
                if (b.getClientProperty("count") instanceof String count) shift -= countWidth(b, count) / 2; // name and count centred together
                if (!b.isEnabled() && ClassicLook.bevel()) { // Bevel: greyed words embossed in white
                    g2.setColor(ClassicLook.c("edge"));
                    BasicGraphicsUtils.drawStringUnderlineCharAt(b, g2, text, -1, r.x + shift + 1, r.y + fm.getAscent() + 1);
                }
                g2.setColor(!b.isEnabled() ? DIM : k.equals("danger") ? FAULT_TEXT : TEXT);
                BasicGraphicsUtils.drawStringUnderlineCharAt(b, g2, text, -1, r.x + shift + push, r.y + fm.getAscent() + push);
                if (b.getClientProperty("count") instanceof String count) {
                    g2.setFont(text(12f));
                    g2.drawString("(" + count + ")", r.x + shift + push + fm.stringWidth(text) + 5, r.y + fm.getAscent() + push);
                }
                return;
            }
            if (b.isEnabled() && k.equals("primary")) { // outlined in orange, orange words
                Graphics2D g2 = (Graphics2D) g;
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(ACCENT_TEXT);
                FontMetrics fm = g2.getFontMetrics();
                int shift = b.getClientProperty("badge") instanceof Integer n && n > 0 ? -13 : 0;
                BasicGraphicsUtils.drawStringUnderlineCharAt(b, g2, text, -1, r.x + shift, r.y + fm.getAscent());
                return;
            }
            Color fg = !b.isEnabled() ? DIM : switch (k) {
                case "start" -> ACCENT_INK;
                case "nav" -> on ? STRONG : SOFT;
                case "bare" -> b.getModel().isRollover() ? TEXT : SOFT;
                case "danger" -> FAULT_TEXT;
                default -> TEXT;
            };
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(fg);
            if (k.equals("nav") && on) g2.setFont(bold(b.getFont().getSize2D()));
            FontMetrics fm = g2.getFontMetrics();
            String count = b.getClientProperty("count") instanceof String s ? s : null;
            int shift = b.getClientProperty("badge") instanceof Integer n && n > 0 ? -13 : 0;
            if (count != null) shift -= (6 + b.getFontMetrics(mono(11f)).stringWidth(count)) / 2;
            BasicGraphicsUtils.drawStringUnderlineCharAt(b, g2, text, -1, r.x + shift, r.y + fm.getAscent());
            if (count != null) { // a tab's count after its name, small and quiet
                g2.setFont(mono(11f));
                g2.setColor(MUTED);
                g2.drawString(count, r.x + shift + fm.stringWidth(text) + 6, r.y + fm.getAscent());
            }
        }

        @Override protected void paintFocus(Graphics g, AbstractButton b, Rectangle v, Rectangle t, Rectangle i) { }
    }

    /** A drop-down like the buttons: a grey rounded field with a chevron, no focus line inside. */
    public static final class FlatComboUI extends javax.swing.plaf.basic.BasicComboBoxUI {
        public static ComponentUI createUI(JComponent c) { return new FlatComboUI(); }

        @Override protected void installDefaults() {
            super.installDefaults();
            comboBox.setOpaque(false);
            comboBox.setBorder(new EmptyBorder(0, 10, 0, 4));
            comboBox.setBackground(CONTROL);
            comboBox.setForeground(TEXT);
            comboBox.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override protected JButton createArrowButton() {
            JButton b = new JButton() {
                @Override protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int cx = getWidth() / 2, cy = getHeight() / 2;
                    if (look.classic()) { // Classic Look: the small solid arrow
                        ClassicLook.triangle(g2, cx, cy, SwingConstants.SOUTH, isEnabled() ? TEXT : DIM);
                        g2.dispose();
                        return;
                    }
                    g2.setColor(isEnabled() ? MUTED : DIM);
                    g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawPolyline(new int[] { cx - 4, cx, cx + 4 }, new int[] { cy - 2, cy + 2, cy - 2 }, 3);
                    g2.dispose();
                }
            };
            b.putClientProperty("kind", "plain");
            b.setOpaque(false);
            b.setContentAreaFilled(false);
            b.setBorderPainted(false);
            b.setFocusable(false);
            b.setBorder(new EmptyBorder(0, 0, 0, 0));
            b.setPreferredSize(new Dimension(28, 28));
            b.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Open the list"));
            return b;
        }

        @Override public void paint(Graphics g, JComponent c) {
            Graphics2D g2 = (Graphics2D) g.create();
            if (look.classic()) { // Classic Look: a sunken field, the arrow on a raised square key at its right
                int w = c.getWidth(), h = c.getHeight(), k = h - 4;
                g2.setColor(c.isEnabled() ? FIELD : CONTROL);
                g2.fillRect(0, 0, w, h);
                ClassicLook.edge(g2, 0, 0, w, h, true);
                ClassicLook.raised(g2, w - 2 - k, 2, k, k, comboBox.isPopupVisible(), false);
                if (ring(comboBox)) ClassicLook.focus(g2, 3, 3, w - k - 7, h - 6);
                g2.dispose();
                super.paint(g, c);
                return;
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(!c.isEnabled() ? FRAME : comboBox.isPopupVisible() ? CONTROL_HOVER : CONTROL);
            g2.fillRoundRect(0, 0, c.getWidth(), c.getHeight(), 8, 8);
            g2.setColor(ring(comboBox) ? ACCENT : CTRL);
            g2.setStroke(new BasicStroke(ring(comboBox) ? (look.dark() ? 1.5f : 2f) : 1f));
            roundRect(g2, 0, 0, c.getWidth() - 1, c.getHeight() - 1, 8);
            g2.dispose();
            super.paint(g, c);
        }

        @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) { }

        @Override public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
            Object v = comboBox.getSelectedItem();
            if (v == null) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(comboBox.getFont());
            g2.setColor(comboBox.isEnabled() ? TEXT : DIM);
            FontMetrics fm = g2.getFontMetrics();
            int x = bounds.x, y = bounds.y + (bounds.height + fm.getAscent() - fm.getDescent()) / 2;
            g2.drawString(fit(v.toString(), fm, bounds.width + 12), x, y); // the arrow sits in the middle of its square: 12 px before it stay free
            g2.dispose();
        }

        /** The text, ending in "…" when it is wider than the room, so a narrow list never runs under its arrow. */
        private static String fit(String text, FontMetrics fm, int room) {
            if (fm.stringWidth(text) <= room) return text;
            int end = text.length();
            while (end > 1 && fm.stringWidth(text.substring(0, end).stripTrailing() + "…") > room) end--;
            return text.substring(0, end).stripTrailing() + "…";
        }

        /** The open list shows its values in the middle of each line. */
        @Override protected ListCellRenderer<Object> createRenderer() {
            javax.swing.plaf.basic.BasicComboBoxRenderer.UIResource r = new javax.swing.plaf.basic.BasicComboBoxRenderer.UIResource();
            r.setHorizontalAlignment(SwingConstants.CENTER);
            return r;
        }

        @Override protected javax.swing.plaf.basic.ComboPopup createPopup() {
            javax.swing.plaf.basic.BasicComboPopup p = new javax.swing.plaf.basic.BasicComboPopup(comboBox);
            p.setBorder(BorderFactory.createLineBorder(look.classic() ? ClassicLook.c("dark") : LINE));
            p.getList().setBackground(FRAME);
            p.getList().setForeground(TEXT);
            p.getList().setSelectionBackground(ACCENT_SEL);
            p.getList().setSelectionForeground(ink(true, STRONG));
            p.getList().setFont(comboBox.getFont());
            if (look.classic()) { // Classic: the chosen line as the selection recipe draws it
                ListCellRenderer<Object> inner = createRenderer();
                p.getList().setCellRenderer((list, v, i, sel, foc) -> {
                    Component c = inner.getListCellRendererComponent(list, v, i, false, false);
                    if (!sel || !(c instanceof JLabel l)) return c;
                    JLabel lit = new JLabel(l.getText(), l.getHorizontalAlignment()) {
                        @Override protected void paintComponent(Graphics g) {
                            ClassicLook.selection(g, 0, 0, getWidth(), getHeight(), true);
                            super.paintComponent(g);
                        }
                    };
                    lit.setFont(l.getFont());
                    lit.setForeground(ClassicLook.c("selectionText"));
                    lit.setBorder(l.getBorder());
                    lit.setOpaque(false);
                    return lit;
                });
            }
            return p;
        }
    }

    public static final class ThinScrollBarUI extends BasicScrollBarUI {
        public static ComponentUI createUI(JComponent c) { return new ThinScrollBarUI(); }

        @Override protected void configureScrollBarColors() {
            thumbColor = CONTROL_HOVER;
            trackColor = WELL;
        }
        @Override protected JButton createDecreaseButton(int o) { return zero(); }
        @Override protected JButton createIncreaseButton(int o) { return zero(); }
        private static JButton zero() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension(0, 0));
            b.setMinimumSize(new Dimension(0, 0));
            b.setMaximumSize(new Dimension(0, 0));
            return b;
        }
        @Override public Dimension getPreferredSize(JComponent c) {
            return scrollbar.getOrientation() == JScrollBar.VERTICAL ? new Dimension(10, 48) : new Dimension(48, 10);
        }
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            g.setColor(trackColor);
            g.fillRect(r.x, r.y, r.width, r.height);
        }
        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isThumbRollover() ? LINE : thumbColor);
            g2.fillRoundRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4, 6, 6);
            g2.dispose();
        }
    }

    /** Classic: the menu line under the pointer is drawn as the selection recipe says. */
    public static final class ClassicMenuItem extends javax.swing.plaf.basic.BasicMenuItemUI {
        public static ComponentUI createUI(JComponent c) { return new ClassicMenuItem(); }
        @Override protected void paintBackground(Graphics g, JMenuItem item, Color bg) {
            if (item.getModel().isArmed() || item.isSelected() && item.getParent() instanceof JMenuBar) {
                g.setColor(item.getBackground());
                g.fillRect(0, 0, item.getWidth(), item.getHeight());
                ClassicLook.selection(g, 0, 0, item.getWidth(), item.getHeight(), true);
            } else super.paintBackground(g, item, bg);
        }
    }

    /** A list row: its own colour when selected; in Classic the selection as its recipe draws it (gradient, rim, outline). */
    static JPanel row(LayoutManager layout, boolean selected) {
        JPanel row = new JPanel(layout) {
            @Override protected void paintComponent(Graphics g) {
                if (selected && look.classic()) {
                    g.setColor(FIELD);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    ClassicLook.selection(g, 0, 0, getWidth(), getHeight(), true);
                } else super.paintComponent(g);
            }
        };
        row.setBackground(selected ? ACCENT_SEL : FIELD);
        return row;
    }

    /** A rounded check box like Patchbay's: filled accent with a dark tick when on. */
    static final class CheckIcon implements Icon {
        @Override public int getIconWidth() { return 18; }
        @Override public int getIconHeight() { return 18; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            boolean on = c instanceof AbstractButton b && b.getModel().isSelected();
            boolean enabled = c.isEnabled();
            Graphics2D g2 = (Graphics2D) g.create();
            if (look.classic()) { // Classic Look: the sunken 13 px box with its tick
                ClassicLook.checkBox(g2, x + 2, y + 2, on, enabled);
                g2.dispose();
                return;
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (on) {
                g2.setColor(enabled ? ACCENT : DIM);
                g2.fillRoundRect(x, y, 18, 18, 6, 6);
                g2.setColor(ACCENT_INK);
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawPolyline(new int[] { x + 4, x + 8, x + 14 }, new int[] { y + 9, y + 13, y + 5 }, 3);
            } else {
                g2.setColor(enabled ? CHECK_EDGE : HAIR);
                g2.setStroke(new BasicStroke(1.5f));
                roundRect(g2, x + 1, y + 1, 16, 16, 5);
            }
            g2.dispose();
        }
    }

    /** A line around a component with rounded corners. */
    static final class Round extends AbstractBorder {
        private final int radius;
        private final Color color;
        private final Insets pad;
        Round(int radius, Color color, Insets pad) { this.radius = radius; this.color = color; this.pad = pad; }
        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean focus = c.isFocusOwner();
            g2.setColor(focus ? ACCENT : color);
            if (focus && !look.dark() && !look.classic()) g2.setStroke(new BasicStroke(2f)); // light: a 2 px ring, a 1 px orange line is lost on white
            roundRect(g2, x, y, w - 1, h - 1, radius * 2);
            g2.dispose();
        }
        @Override public Insets getBorderInsets(Component c) { return new Insets(pad.top, pad.left, pad.bottom, pad.right); }
    }

    /** A column for a scroll pane that takes the pane's width, so rows with right-hand parts never run off the edge. */
    static final class Column extends JPanel implements Scrollable {
        Column() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** A panel with a rounded fill and a hairline, for cards. */
    static class Card extends JPanel {
        private final Color fill;
        Card(LayoutManager layout, Color fill) {
            super(layout);
            this.fill = fill;
            setOpaque(false);
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            if (look.classic()) { // Classic Look: a frame raised from the face, a list (window colour) sunk into it
                g2.setColor(fill);
                g2.fillRect(0, 0, getWidth(), getHeight());
                ClassicLook.edge(g2, 0, 0, getWidth(), getHeight(), !fill.equals(FRAME));
                g2.dispose();
                return;
            }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            g2.setColor(EDGE);
            roundRect(g2, 0, 0, getWidth() - 1, getHeight() - 1, 8);
            g2.dispose();
        }
    }

    /** An on/off switch (a real toggle button: Tab reaches it, Space flips it); the consumer gets the new state. */
    static final class Switch extends JToggleButton {
        Switch(boolean on, String label, Consumer<Boolean> changed) {
            super("", on);
            putClientProperty("kind", "switch");
            setPreferredSize(new Dimension(40, 24));
            setMinimumSize(new Dimension(40, 24));
            setToolTipText(label);
            getAccessibleContext().setAccessibleName(label);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(0, 0, 0, 0));
            // only our own drawing: the system look (Aqua on macOS) would paint a white button behind it
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            addActionListener(e -> changed.accept(isSelected()));
        }
        @Override protected void paintComponent(Graphics g) {
            if (look.classic()) { // Classic: on or off is a check box
                int x = (getWidth() - 13) / 2, y = (getHeight() - 13) / 2;
                ClassicLook.checkBox(g, x, y, isSelected(), isEnabled());
                if (ring(this)) ClassicLook.focus(g, x - 3, y - 3, 19, 19);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (!isEnabled()) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .45f)); // can't be flipped now: dimmed
            boolean on = isSelected();
            int x = (getWidth() - 36) / 2, y = (getHeight() - 20) / 2;
            g2.setColor(on ? ACCENT : TRACK_OFF);
            g2.fillRoundRect(x, y, 36, 20, 20, 20);
            g2.setColor(on ? KNOB_ON : KNOB_OFF);
            g2.fillOval(x + (on ? 18 : 2), y + 2, 16, 16);
            if (ring(this)) {
                g2.setColor(ACCENT);
                g2.setStroke(new BasicStroke(1.5f));
                roundRect(g2, x - 2, y - 2, 39, 23, 24);
            }
            g2.dispose();
        }
    }

    /**
     * Dark or light as a switch: the knob at the left for light, at the right for dark; its tooltip names the one
     * in use. Clicking anywhere switches.
     */
    static final class ModeSwitch extends JToggleButton {
        private final String lightName, darkName;

        ModeSwitch(boolean light, String lightName, String darkName, Consumer<Boolean> changed) {
            super("", light);
            this.lightName = lightName;
            this.darkName = darkName;
            putClientProperty("kind", "switch");
            setPreferredSize(new Dimension(52, 28));
            setMinimumSize(new Dimension(52, 28));
            setMaximumSize(new Dimension(52, 28));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(0, 0, 0, 0));
            // only our own drawing: the system look (Aqua on macOS) would paint a white button behind it
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            describe();
            addActionListener(e -> { describe(); repaint(); changed.accept(isSelected()); });
        }

        private void describe() {
            String now = isSelected() ? lightName : darkName;
            setToolTipText(now);
            getAccessibleContext().setAccessibleName(now);
        }

        private void paintKeys(Graphics g) {
            int x = (getWidth() - 52) / 2, y = (getHeight() - 24) / 2;
            paintModeKeys(g, x, y, isSelected());
            if (ring(this)) ClassicLook.focus(g, x + 3, y + 3, 46, 18);
        }

        /** A plain track with an orange knob: at the left for light, at the right for dark. Classic: two keys. */
        @Override protected void paintComponent(Graphics g) {
            if (look.classic()) {
                paintKeys(g);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = 48, h = 24, x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g2.setColor(getModel().isRollover() ? CONTROL_HOVER : CONTROL);
            g2.fillRoundRect(x, y, w, h, h, h);
            g2.setColor(CTRL);
            roundRect(g2, x, y, w - 1, h - 1, h);
            int d = 18, ky = y + (h - d) / 2;
            g2.setColor(ACCENT);
            g2.fillOval(isSelected() ? x + 3 : x + w - 3 - d, ky, d, d);
            if (ring(this)) {
                g2.setColor(ACCENT);
                g2.setStroke(new BasicStroke(1.5f));
                roundRect(g2, x - 2, y - 2, w + 3, h + 3, h + 4);
            }
            g2.dispose();
        }
    }

    /**
     * drawRoundRect, with the line where it is asked for at every display scale. Java moves a line onto whole
     * pixels; at 125 or 150 % on Windows that put the top and left lines of keys, fields and swatches half outside
     * them, so they looked cut off there (issue #11).
     */
    static void roundRect(Graphics2D g, int x, int y, int w, int h, int arc) {
        Object control = g.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.draw(new java.awt.geom.RoundRectangle2D.Float(x + 0.5f, y + 0.5f, w, h, arc, arc));
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, control);
    }

    /** The red ground of a count: a pill, or a plain square in Classic. */
    static void fillBadge(Graphics2D g2, int x, int y, int w, int h) {
        g2.setColor(BADGE);
        if (look.classic()) g2.fillRect(x, y, w, h);
        else g2.fillRoundRect(x, y, w, h, h, h);
    }

    /**
     * Classic: a sun and a moon on two keys side by side, the one in use held down.
     */
    private static void paintModeKeys(Graphics g, int x, int y, boolean light) {
        ClassicLook.raised(g, x, y, 26, 24, light, false);
        ClassicLook.raised(g, x + 26, y, 26, 24, !light, false);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        float sx = x + 13, mx = x + 39, cy = y + 12;
        g2.setColor(light ? TEXT : DIM); // the sun
        g2.fill(new java.awt.geom.Ellipse2D.Float(sx - 3.2f, cy - 3.2f, 6.4f, 6.4f));
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            g2.draw(new java.awt.geom.Line2D.Float(sx + c * 5.4f, cy + s * 5.4f, sx + c * 7.2f, cy + s * 7.2f));
        }
        g2.setColor(light ? DIM : TEXT); // the moon: a disc with another taken out of it
        java.awt.geom.Area moon = new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(mx - 6, cy - 6, 12, 12));
        moon.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(mx - 2, cy - 8.5f, 11, 11)));
        g2.fill(moon);
        g2.dispose();
    }

    /**
     * "Update available" across a section, as macOS shows it: the text and what is new on the left,
     * a red count and a chevron on the right. Hidden while there is nothing to update; clicking it runs onClick.
     */
    static final class UpdateBar extends JButton {
        private int count;
        private String detail = "";

        UpdateBar(Runnable onClick) {
            putClientProperty("kind", "plain");
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addActionListener(e -> onClick.run());
            setVisible(false);
        }

        static String title(int count) {
            return count == 1 ? PatchbayLauncher.t("Update available")
                : PatchbayLauncher.t("Updates available");
        }

        void show(int count, String detail) {
            this.count = count;
            this.detail = detail == null ? "" : detail;
            getAccessibleContext().setAccessibleName(title(count) + ": " + count + (this.detail.isEmpty() ? "" : ". " + this.detail));
            setToolTipText(this.detail.isEmpty() ? null : this.detail);
            setVisible(count > 0);
            repaint();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(200, 40); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, 40); }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (look.classic()) { // Classic: a raised key
                ClassicLook.raised(g2, 0, 0, w, h, getModel().isArmed() && getModel().isPressed(), getModel().isRollover());
                if (ring(this)) ClassicLook.focus(g2, 4, 4, w - 8, h - 8);
            } else {
                g2.setColor(getModel().isRollover() ? CONTROL : FRAME);
                g2.fillRoundRect(0, 0, w, h, 8, 8);
                g2.setColor(ring(this) ? ACCENT : getModel().isRollover() ? CTRL : EDGE);
                g2.setStroke(new BasicStroke(ring(this) ? 2f : 1f));
                roundRect(g2, 0, 0, w - 1, h - 1, 8);
            }
            // right: count and chevron
            String n = String.valueOf(count);
            g2.setFont(bold(12f));
            FontMetrics bm = g2.getFontMetrics();
            int bw = Math.max(20, bm.stringWidth(n) + 12), bx = w - 14 - 8 - 10 - bw, by = (h - 20) / 2;
            fillBadge(g2, bx, by, bw, 20);
            g2.setColor(Color.WHITE);
            g2.drawString(n, bx + (bw - bm.stringWidth(n)) / 2, by + (20 + bm.getAscent() - bm.getDescent()) / 2);
            g2.setColor(MUTED);
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = w - 14 - 6, cy = h / 2;
            g2.drawPolyline(new int[] { cx, cx + 5, cx }, new int[] { cy - 5, cy, cy + 5 }, 3);
            // left: title and what is new, cut to fit
            g2.setFont(text(13f));
            FontMetrics fm = g2.getFontMetrics();
            String head = title(count);
            int x = 14, base = (h + fm.getAscent() - fm.getDescent()) / 2, room = bx - 12 - x;
            g2.setColor(TEXT);
            g2.drawString(head, x, base);
            int used = fm.stringWidth(head);
            if (!detail.isEmpty() && room - used > 40) {
                String more = " · " + detail;
                while (more.length() > 4 && fm.stringWidth(more) > room - used) more = more.substring(0, more.length() - 2) + "…";
                if (more.endsWith("……")) more = more.substring(0, more.length() - 1);
                g2.setColor(MUTED);
                g2.drawString(more, x + used, base);
            }
            g2.dispose();
        }
    }

    // ---------- labels and layout ----------

    static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    /** Text that wraps to the width it is given; width is what it asks for when nothing gives it more. */
    static JLabel wrapped(String text, int width, Color color, float size) {
        String safe = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        JLabel l = new Wrap("<html>" + safe + "</html>", width);
        l.setFont(text(size));
        l.setForeground(color);
        return l;
    }

    /**
     * An HTML label that wraps at its current width, so text in a panel the user can widen fills it.
     * It asks for the given width; a layout that gives it more (a column, the centre of a border layout) gets taller-to-shorter text.
     */
    static final class Wrap extends JLabel {
        private final int hint;
        private int measured = -1;

        Wrap(String html, int hint) {
            super(html);
            this.hint = hint;
            setVerticalAlignment(SwingConstants.TOP);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override public void componentResized(java.awt.event.ComponentEvent e) {
                    if (getWidth() != measured) { measured = getWidth(); revalidate(); }
                }
            });
        }

        private int heightAt(int width) {
            Object v = getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            Insets in = getInsets();
            if (!(v instanceof javax.swing.text.View view)) return super.getPreferredSize().height;
            int w = Math.max(20, width - in.left - in.right);
            view.setSize(w, 0);
            return (int) Math.ceil(view.getPreferredSpan(javax.swing.text.View.Y_AXIS)) + in.top + in.bottom;
        }

        @Override public Dimension getPreferredSize() {
            if (isPreferredSizeSet()) return super.getPreferredSize();
            return new Dimension(hint, heightAt(getWidth() > 0 ? getWidth() : hint));
        }
        @Override public Dimension getMinimumSize() { return new Dimension(Math.min(hint, 60), getPreferredSize().height); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    }

    /** A picture that takes the width it is given (up to its own) and keeps its proportions; at most maxHeight tall. */
    static final class Picture extends JComponent {
        private java.awt.image.BufferedImage image;
        private final int hint, maxHeight;
        private int measured = -1;

        Picture(int hint, int maxHeight) {
            this.hint = hint;
            this.maxHeight = maxHeight;
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override public void componentResized(java.awt.event.ComponentEvent e) {
                    if (getWidth() != measured) { measured = getWidth(); revalidate(); repaint(); }
                }
            });
        }

        void setImage(java.awt.image.BufferedImage img) { image = img; revalidate(); repaint(); }

        @Override public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) accessibleContext = new AccessibleJComponent() {
                @Override public javax.accessibility.AccessibleRole getAccessibleRole() { return javax.accessibility.AccessibleRole.ICON; }
            };
            return accessibleContext;
        }

        private Dimension fit(int width) {
            if (image == null) return new Dimension(0, 0);
            double scale = Math.min(1.0, Math.min((double) width / image.getWidth(), (double) maxHeight / image.getHeight()));
            return new Dimension(Math.max(1, (int) (image.getWidth() * scale)), Math.max(1, (int) (image.getHeight() * scale)));
        }

        @Override public Dimension getPreferredSize() {
            if (image == null) return new Dimension(0, 0);
            return new Dimension(Math.min(hint, image.getWidth()), fit(getWidth() > 0 ? getWidth() : hint).height);
        }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

        @Override protected void paintComponent(Graphics g) {
            if (image == null) return;
            Dimension d = fit(getWidth());
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.drawImage(image, 0, 0, d.width, d.height, null);
            g2.dispose();
        }
    }

    /** A copy no wider than maxWidth, scaled once with care, for pictures shown many times. */
    static java.awt.image.BufferedImage shrink(java.awt.image.BufferedImage img, int maxWidth) {
        if (img.getWidth() <= maxWidth) return img;
        int w = maxWidth, h = Math.max(1, (int) Math.round(img.getHeight() * (double) maxWidth / img.getWidth()));
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(img.getScaledInstance(w, h, Image.SCALE_SMOOTH), 0, 0, null);
        g.dispose();
        return out;
    }

    // ---------- the list and its details, side by side ----------

    /** The details' share of the width, the same in every section; dragging the divider changes it, a double-click resets it. */
    static final double DETAILS_SHARE = 0.36;
    private static final java.util.List<JSplitPane> SPLITS = new java.util.ArrayList<>();

    static double detailsShare() {
        try {
            double v = Double.parseDouble(String.valueOf(I18n.setting("detailsShare")));
            return Math.max(0.2, Math.min(0.5, v));
        } catch (RuntimeException none) {
            return DETAILS_SHARE;
        }
    }

    /** A list on the left and its details on the right with a divider between them that the user can drag. */
    static JSplitPane split(JComponent list, JComponent details) {
        JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, list, details);
        sp.setUI(new SplitUI());
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.setDividerSize(16);
        list.setMinimumSize(new Dimension(420, 100));
        details.setMinimumSize(new Dimension(280, 100));
        sp.setResizeWeight(1 - detailsShare());
        sp.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Divider between the list and the details"));
        SPLITS.add(sp);
        sp.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { place(sp, detailsShare()); }
        });
        return sp;
    }

    /** Puts the divider where the details get this share of the width, keeping both sides above their minimum. */
    private static void place(JSplitPane sp, double share) {
        int room = sp.getWidth() - sp.getDividerSize();
        if (room <= 0) return;
        int details = (int) Math.round(room * share);
        details = Math.max(sp.getRightComponent().getMinimumSize().width, Math.min(details, room - sp.getLeftComponent().getMinimumSize().width));
        sp.setResizeWeight(1 - share);
        sp.setDividerLocation(room - details);
    }

    private static void remember(double share) {
        I18n.remember("detailsShare", String.format(Locale.ROOT, "%.3f", share));
        for (JSplitPane other : SPLITS) place(other, share);
    }

    /** The divider: a short bar in the middle that turns orange under the pointer; dragging it or double-clicking resets. */
    static final class SplitUI extends javax.swing.plaf.basic.BasicSplitPaneUI {
        @Override public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
            javax.swing.plaf.basic.BasicSplitPaneDivider d = new javax.swing.plaf.basic.BasicSplitPaneDivider(this) {
                private boolean over;
                {
                    setBorder(null);
                    setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
                    addMouseListener(new java.awt.event.MouseAdapter() {
                        @Override public void mouseEntered(java.awt.event.MouseEvent e) { over = true; repaint(); }
                        @Override public void mouseExited(java.awt.event.MouseEvent e) { over = false; repaint(); }
                        @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                            JSplitPane sp = splitPane;
                            int room = sp.getWidth() - sp.getDividerSize();
                            if (room > 0) remember((double) (room - sp.getDividerLocation()) / room);
                        }
                        @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                            if (e.getClickCount() == 2) remember(DETAILS_SHARE);
                        }
                    });
                }
                @Override public void paint(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    int w = 4, h = 44;
                    if (look.classic()) ClassicLook.raised(g2, (getWidth() - 7) / 2, (getHeight() - h) / 2, 7, h, false, over);
                    else {
                        g2.setColor(over ? ACCENT : DIM);
                        g2.fillRoundRect((getWidth() - w) / 2, (getHeight() - h) / 2, w, h, 4, 4);
                    }
                    g2.dispose();
                }
            };
            return d;
        }
        @Override public void installUI(JComponent c) {
            super.installUI(c);
            c.setBorder(null);
        }
    }

    /** "Track: Hibernate Tracks" as a grey prefix and a light name. */
    static String twoTone(String name) {
        int colon = name.indexOf(':');
        String safe = name.replace("&", "&amp;").replace("<", "&lt;");
        if (colon < 0 || colon > 30) return "<html><nobr>" + safe + "</nobr></html>";
        return "<html><nobr><font color='" + hex(MUTED) + "'>" + safe.substring(0, colon + 1) + "</font>" + safe.substring(colon + 1) + "</nobr></html>";
    }

    /** A colour from the look's category palette, by position: the categories in alphabetical order take it in turn, so neighbours never share one. */
    static Color categoryColour(int i) {
        Color[] palette = look.categories();
        return palette[Math.floorMod(i, palette.length)];
    }

    static final class TypeColours {
        private final java.util.Map<String, Integer> order = new java.util.HashMap<>();

        void reset(java.util.stream.Stream<String> categories) {
            order.clear();
            categories.filter(c -> !c.isEmpty()).map(c -> c.toLowerCase(Locale.ROOT)).distinct().sorted().forEach(c -> order.put(c, order.size()));
        }

        Color colour(String category) {
            Integer i = order.get(category.toLowerCase(Locale.ROOT));
            return i == null ? MUTED : categoryColour(i);
        }
    }

    /** A row of tabs in a rounded well, like the sections in the top bar; the tabs are buttons of kind "nav". */
    static JPanel tabStrip(String name) {
        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.CENTER, look.classic() ? 2 : 0, 0)) {
            @Override protected void paintComponent(Graphics gr) {
                if (look.classic()) return; // Classic: the keys stand side by side, each with its own edge
                Graphics2D g2 = (Graphics2D) gr.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(WELL);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
                g2.setColor(EDGE);
                roundRect(g2, 0, 0, getWidth() - 1, getHeight() - 1, 8);
                g2.dispose();
            }
        };
        tabs.setOpaque(false);
        tabs.setBorder(new EmptyBorder(3, 3, 3, 3));
        tabs.getAccessibleContext().setAccessibleName(name);
        return tabs;
    }

    /**
     * A row of tools over a list: like row, but when the list is narrow the last part (the search field) gives
     * up width down to 60 px and the parts between the first and the last up to 10 px each. The list beside it is never narrower than this row at its smallest (see split).
     * Call it once the parts have their sizes.
     */
    static JPanel toolbar(int gap, JComponent... parts) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        p.setOpaque(false);
        for (int i = 0; i < parts.length; i++) {
            JComponent c = parts[i];
            c.setAlignmentY(Component.CENTER_ALIGNMENT);
            Dimension pref = c.getPreferredSize();
            c.setMaximumSize(pref);
            int least = i == parts.length - 1 ? 60 : i == 0 ? pref.width : pref.width - 10; // search down to 60, the lists between a little
            c.setMinimumSize(new Dimension(Math.min(pref.width, least), pref.height));
            if (i > 0) p.add(Box.createHorizontalStrut(gap));
            p.add(c);
        }
        p.add(Box.createHorizontalGlue());
        return p;
    }

    static JPanel row(int gap, Component... parts) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        p.setOpaque(false);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) p.add(Box.createHorizontalStrut(gap));
            p.add(parts[i]);
        }
        return p;
    }

    /**
     * A section with a list, the same on every such tab: an optional strip, the list beside its details (see split
     * with tools), and the foot. No title line: the tabs above name the page and carry the count of each list.
     */
    static JPanel listPage(String title, JComponent strip, JComponent body, JComponent footLeft, JComponent footRight) {
        JPanel all = new JPanel(new BorderLayout(0, 10));
        all.setOpaque(false);
        if (strip != null) all.add(strip, BorderLayout.NORTH); // no title line: the Mods / Devices / Themes tabs above name the list
        all.add(body, BorderLayout.CENTER);
        JPanel p = page(title, null, null, all, footLeft, footRight);
        // page() adds its own title line: this layout has none
        p.remove(((BorderLayout) p.getLayout()).getLayoutComponent(BorderLayout.NORTH));
        ((JComponent) ((BorderLayout) p.getLayout()).getLayoutComponent(BorderLayout.CENTER)).setBorder(
            new EmptyBorder(16, 18, footLeft == null && footRight == null ? 10 : 0, 18));
        return p;
    }

    /** A thin line across a column, between its parts. */
    static JComponent hairline() {
        JSeparator line = new JSeparator();
        line.setForeground(HAIR);
        line.setBackground(HAIR);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return line;
    }

    /** A control with its name before it in a quiet colour ("Show" before its list), the control taking the rest of the width. */
    static JComponent labelled(String name, JComponent control) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setOpaque(false);
        p.add(label(name, text(13f), MUTED), BorderLayout.WEST);
        p.add(control, BorderLayout.CENTER);
        return p;
    }

    /** A text field that says what it is for while it is empty ("Search"), in a quieter colour. */
    static final class HintField extends JTextField {
        private final String hint;

        HintField(String hint) {
            this.hint = hint;
            getAccessibleContext().setAccessibleName(hint);
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!getText().isEmpty()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(getFont());
            g2.setColor(DIM);
            Insets in = getInsets();
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(hint, in.left, in.top + (getHeight() - in.top - in.bottom + fm.getAscent() - fm.getDescent()) / 2);
            g2.dispose();
        }
    }

    /**
     * The list beside its details with a row of controls over each and a row under each, so the controls follow
     * the divider: over the list, tools at its left and atListEdge (Tick all) at its right edge; over the details,
     * atEdge (Refresh) at the window's edge. Under the list, underLeft (ON / OFF) at its left with the
     * progress bar beside it while something runs, the status after them and listActions ending at the list's right edge; under the details, detailsActions
     * ending at the window's edge.
     */
    static JSplitPane split(JComponent tools, JComponent atListEdge, JComponent list, JComponent besideRefresh, JComponent atEdge, JComponent details,
            JComponent status, JComponent listActions, JComponent detailsActions, JComponent underLeft, Progress progress) {
        JPanel overList = new JPanel(new BorderLayout(8, 0));
        overList.setOpaque(false);
        overList.add(tools, BorderLayout.CENTER); // takes what Tick all leaves; a toolbar's search field gives way
        overList.add(atListEdge, BorderLayout.EAST);
        JPanel left = new JPanel(new BorderLayout(0, 10)) {
            /** Never narrower than the tools over it at their smallest, with Tick all: the details give way instead. */
            @Override public Dimension getMinimumSize() {
                return new Dimension(Math.max(420, tools.getMinimumSize().width + 8 + atListEdge.getPreferredSize().width), 100);
            }
        };
        left.setOpaque(false);
        left.add(overList, BorderLayout.NORTH);
        left.add(list, BorderLayout.CENTER);
        JPanel overDetails = new JPanel(new BorderLayout(8, 0));
        overDetails.setOpaque(false);
        if (besideRefresh != null) overDetails.add(besideRefresh, BorderLayout.WEST);
        overDetails.add(atEdge, BorderLayout.EAST);
        // both rows are as tall as the taller one, so the list and the details start on one line
        int tall = Math.max(overList.getPreferredSize().height, overDetails.getPreferredSize().height);
        overList.setPreferredSize(new Dimension(overList.getPreferredSize().width, tall));
        overDetails.setPreferredSize(new Dimension(overDetails.getPreferredSize().width, tall));
        JPanel underDetails = new JPanel(new BorderLayout());
        // the details are never narrower than the keys under them (their words change: counts, language), so none is cut off
        JPanel right = new JPanel(new BorderLayout(0, 10)) {
            @Override public Dimension getMinimumSize() {
                return new Dimension(Math.max(280, detailsActions == null ? 0 : detailsActions.getPreferredSize().width + 8), 100);
            }
        };
        right.setOpaque(false);
        right.add(overDetails, BorderLayout.NORTH);
        right.add(details, BorderLayout.CENTER);
        JPanel underList = new JPanel(new BorderLayout(12, 0));
        underList.setOpaque(false);
        if (status != null) underList.add(atTop(status, underLeft), BorderLayout.CENTER);
        if (listActions != null) { smallKeys(listActions); underList.add(atTop(listActions, underLeft), BorderLayout.EAST); }
        underDetails.setOpaque(false);
        if (detailsActions != null) underDetails.add(atTop(detailsActions, underLeft), BorderLayout.EAST);
        underList.add(beside(underLeft, progress), BorderLayout.WEST);
        int low = Math.max(underList.getPreferredSize().height, underDetails.getPreferredSize().height);
        underList.setPreferredSize(new Dimension(underList.getPreferredSize().width, low));
        underDetails.setPreferredSize(new Dimension(underDetails.getPreferredSize().width, low));
        left.add(underList, BorderLayout.SOUTH);
        right.add(underDetails, BorderLayout.SOUTH);
        return split(left, right);
    }

    /** A part of the row under a list or its details, in line with the keys at the left. */
    private static JComponent atTop(JComponent part, JComponent keys) {
        JPanel line = new JPanel(new GridBagLayout()) {
            @Override public Dimension getPreferredSize() { return new Dimension(super.getPreferredSize().width, keys.getPreferredSize().height); }
        };
        line.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        line.add(part, c);
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(line, BorderLayout.NORTH);
        return p;
    }

    /** The progress bar beside the keys at the left, in the same row; it takes no room while nothing runs. */
    private static JComponent beside(JComponent keys, Progress progress) {
        JPanel row = new JPanel(new GridBagLayout());
        row.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        row.add(keys, c);
        c.insets = new Insets(0, 12, 0, 0);
        row.add(progress, c);
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(row, BorderLayout.NORTH);
        return p;
    }

    /**
     * The connection key on the lower bar, like Start: a lamp and a word. Lit "Online" while GitHub answers,
     * grey "Offline" when it can't be reached (the kept lists are shown), red "GitHub limit" while GitHub holds
     * requests back; the tooltip says how many requests are left or when they come back. A click asks again,
     * with a request that doesn't count against the limit.
     */
    static JButton connectionKey() {
        String[] words = { "Online", "Offline", PatchbayLauncher.t("GitHub limit"), "GitHub" };
        JButton b = new JButton("") {
            /** As wide as its longest word, so the keys beside it stay put when the state changes. */
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                FontMetrics fm = getFontMetrics(getFont());
                String now = getText();
                int widest = 0;
                for (String w : words) widest = Math.max(widest, fm.stringWidth(w));
                return new Dimension(d.width + widest - fm.stringWidth(now), d.height);
            }
            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        };
        b.putClientProperty("kind", "bare");
        b.updateUI();
        b.setBorder(new EmptyBorder(0, 2, 0, 8)); // its dot in line with the panel's edge above
        b.setIconTextGap(8);
        Runnable show = () -> {
            Connection.State s = Connection.state();
            Color lamp = switch (s) { case ONLINE -> ACCENT; case LIMIT -> FAULT; default -> DIM; };
            b.setIcon(new Dot(lamp, true));
            b.setText(words[switch (s) { case ONLINE -> 0; case OFFLINE -> 1; case LIMIT -> 2; default -> 3; }]);
            String left = Connection.remaining() >= 0 && Connection.limit() > 0
                ? PatchbayLauncher.t(" ") + Connection.remaining() + PatchbayLauncher.t(" of ") + Connection.limit()
                    + PatchbayLauncher.t(" requests left this hour.") : "";
            String back = Connection.reset() > 0 ? java.time.LocalTime.ofInstant(java.time.Instant.ofEpochSecond(Connection.reset()),
                java.time.ZoneId.systemDefault()).withNano(0).withSecond(0).toString() : "?";
            String search = Connection.searchLimited()
                ? PatchbayLauncher.t(" Topic search (Source list) paused until ") + Connection.clock(Connection.searchReset()) + "."
                : Connection.searchRemaining() >= 0 && Connection.searchLimit() > 0
                    ? PatchbayLauncher.t(" Topic search: ") + Connection.searchRemaining() + PatchbayLauncher.t(" of ") + Connection.searchLimit() + PatchbayLauncher.t(" left this minute.") : "";
            b.setToolTipText(switch (s) {
                case ONLINE -> PatchbayLauncher.t("GitHub answers.") + left;
                case OFFLINE -> PatchbayLauncher.t("GitHub can't be reached: the launcher shows the lists it kept.");
                case LIMIT -> PatchbayLauncher.t("GitHub holds requests back (hourly limit) until ") + back
                    + PatchbayLauncher.t(". Until then the launcher shows the lists it kept.");
                default -> PatchbayLauncher.t("GitHub hasn't been asked yet.");
            } + search + PatchbayLauncher.t(" Click to check now."));
            b.getAccessibleContext().setAccessibleName(b.getText());
            b.revalidate();
            b.repaint();
        };
        show.run();
        Connection.onChange(() -> SwingUtilities.invokeLater(show));
        b.addActionListener(e -> {
            b.setEnabled(false);
            new Thread(() -> {
                Connection.check();
                SwingUtilities.invokeLater(() -> b.setEnabled(true));
            }, "connection-check").start();
        });
        return b;
    }

    /**
     * The progress bar beside the connection key and ON / OFF, under a list: a thin line in the accent colour.
     * Running (no count known) a short piece sweeps along it; with a count it fills as far as it got, with
     * "3 / 8" beside it. Hidden while nothing runs.
     */
    static final class Progress extends JComponent {
        private static final int LENGTH = 186, THICK = 3, PIECE = 48;
        private int step, done, total;
        private final javax.swing.Timer sweep = new javax.swing.Timer(30, e -> { step = (step + 6) % (LENGTH + PIECE); repaint(); });

        Progress() {
            setOpaque(false);
            setFont(text(12f));
            setVisible(false);
        }

        /** Running, with no count: a short piece sweeps along the line. */
        void run() {
            total = 0;
            step = 0;
            sweep.start();
            lit(true);
        }

        /** How far it got: done of total, with the count beside the line. */
        void count(int done, int total) {
            sweep.stop();
            this.done = done;
            this.total = Math.max(1, total);
            lit(true);
        }

        void stop() {
            sweep.stop();
            lit(false);
        }

        private void lit(boolean on) {
            if (isVisible() != on) setVisible(on);
            revalidate(); // the count beside the line widens it
            String text = label();
            setToolTipText(text == null ? PatchbayLauncher.t("Working…") : text);
            repaint();
        }

        private String label() { return total > 0 ? done + " / " + total : null; }

        @Override public Dimension getPreferredSize() {
            String text = label();
            return new Dimension(LENGTH + (text == null ? 0 : 10 + getFontMetrics(getFont()).stringWidth(text)), getFontMetrics(getFont()).getHeight());
        }


        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int from = total > 0 ? 0 : Math.max(0, step - PIECE);
            int to = total > 0 ? Math.round(LENGTH * Math.min(1f, done / (float) total)) : Math.min(LENGTH, step);
            if (look.classic()) { // Classic: blocks in a sunken trough
                int h = Math.min(14, getHeight());
                Graphics2D trough = (Graphics2D) g.create(0, (getHeight() - h) / 2, LENGTH, h);
                ClassicLook.blocks(trough, LENGTH, h, from, to);
                trough.dispose();
            } else {
                int y = (getHeight() - THICK) / 2;
                g2.setColor(LINE);
                g2.fillRoundRect(0, y, LENGTH, THICK, THICK, THICK);
                g2.setColor(ACCENT);
                if (to > from) g2.fillRoundRect(from, y, to - from, THICK, THICK, THICK);
            }
            String text = label();
            if (text != null) {
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(getFont());
                g2.setColor(SOFT);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(text, LENGTH + 10, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
            g2.dispose();
        }
    }

    /**
     * The author's links (links.json) at the end of the details: a small LINKS heading and, for each, its
     * label with a link icon, without a frame; the label lights up amber under the pointer. null when there are none.
     */
    static JComponent links(java.util.List<Sources.Link> links) {
        if (links == null || links.isEmpty()) return null;
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setOpaque(false);
        JLabel head = label(PatchbayLauncher.t("Links").toUpperCase(Locale.ROOT), text(11f), MUTED);
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.add(head);
        box.add(Box.createVerticalStrut(6));
        JPanel keys = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override public Dimension getPreferredSize() { // wraps to more lines in a narrow panel
                int w = getParent() == null ? 300 : Math.max(120, getParent().getWidth());
                int x = 0, y = 0, line = 0;
                for (Component c : getComponents()) {
                    Dimension d = c.getPreferredSize();
                    if (x > 0 && x + d.width > w) { x = 0; y += line + 8; line = 0; }
                    x += d.width + 8;
                    line = Math.max(line, d.height);
                }
                return new Dimension(w, y + line);
            }
        };
        ((FlowLayout) keys.getLayout()).setHgap(8);
        ((FlowLayout) keys.getLayout()).setVgap(8);
        keys.setBorder(new javax.swing.border.EmptyBorder(-8, -8, 0, 0));
        keys.setOpaque(false);
        for (Sources.Link l : links) {
            JLabel b = new JLabel(l.label(), new LinkIcon(), SwingConstants.LEFT); // a link, not a key: no frame
            b.setFont(text(13f));
            b.setForeground(SOFT);
            b.setIconTextGap(6);
            b.setBorder(new javax.swing.border.EmptyBorder(4, 2, 4, 10));
            b.setToolTipText(l.url());
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.addMouseListener(new java.awt.event.MouseAdapter() { // the label lights up under the pointer
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { b.setForeground(ACCENT_TEXT); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { b.setForeground(SOFT); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) { Platform.open(l.url()); }
            });
            b.getAccessibleContext().setAccessibleName(l.label());
            keys.add(b);
        }
        keys.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.add(keys);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        return box;
    }

    /** Two chain links, for an author's link (drawn). */
    private static final class LinkIcon implements Icon {
        @Override public int getIconWidth() { return 14; }
        @Override public int getIconHeight() { return 14; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            g2.setColor(ACCENT);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.rotate(-Math.PI / 4, 7, 7);
            roundRect(g2, 0, 4, 8, 6, 6);
            roundRect(g2, 6, 4, 8, 6, 6);
            g2.dispose();
        }
    }

    /**
     * ON and OFF under a list: two keys with a lamp that narrow the list to the switched-on or the switched-off
     * items. A pressed key's lamp is lit in the accent colour, otherwise dark. One pressed shows only those; both show every
     * installed one; none shows all. Kept under a settings key ("on", "off", "both" or empty).
     */
    static final class OnOff {
        private final String key;
        private final Runnable changed;
        private final JButton onKey = button("ON", "nav"), offKey = button("OFF", "nav");
        /** In My gear, beside the keys: a link to the same list in Browse, where the things to get are. */
        private final JLabel more = new JLabel(PatchbayLauncher.t("More to get in Browse →"));
        /** The two keys closed in one well, like the tabs over a list: a pressed one is lifted with an orange line. */
        private final JPanel row = tabStrip(PatchbayLauncher.t("Filter"));
        private Runnable toBrowse;
        private boolean on, off;

        OnOff(String settingsKey, Runnable changed) {
            key = settingsKey;
            this.changed = changed;
            String saved = I18n.setting(key);
            on = "on".equals(saved) || "both".equals(saved);
            off = "off".equals(saved) || "both".equals(saved);
            onKey.setFocusable(false); // no ring after a click: the lamp alone shows the state
            offKey.setFocusable(false);
            for (JButton k : new JButton[] { onKey, offKey }) { // small keys in one well: a filter, not an action
                k.putClientProperty("mini", true);
                k.setFont(text(11f));
                k.setBorder(new EmptyBorder(0, 9, 0, 10));
                k.setIconTextGap(5);
                row.add(k);
            }
            onKey.addActionListener(e -> set(!on, off));
            offKey.addActionListener(e -> set(on, !off));
            more.setFont(text(13f));
            more.setForeground(ACCENT_TEXT);
            more.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            more.setVisible(false);
            more.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { more.setForeground(ACCENT_SOFT); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { more.setForeground(ACCENT_TEXT); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) { if (toBrowse != null) toBrowse.run(); }
            });
            show();
        }

        /** What the link beside the keys opens: the same list in Browse. */
        void toBrowse(Runnable open) {
            toBrowse = open;
            more.setVisible(row.isVisible());
        }

        /** In Browse the keys are hidden and filter nothing: it is for getting things, ON and OFF are for what is installed. */
        void browse(boolean inBrowse) {
            row.setVisible(!inBrowse);
            more.setVisible(!inBrowse && toBrowse != null);
            row.revalidate();
            more.revalidate();
        }

        /** Sets both, keeps them and lists again. */
        void set(boolean on, boolean off) {
            this.on = on;
            this.off = off;
            I18n.remember(key, on && off ? "both" : on ? "on" : off ? "off" : "");
            show();
            changed.run();
        }

        /** Whether an item passes: everything with neither pressed, else only installed ones of a pressed kind. */
        boolean accepts(boolean installed, boolean switchedOn) {
            if (!on && !off) return true;
            return installed && (switchedOn ? on : off);
        }

        JComponent keys() { return row; }

        /** The link to Browse, at the right edge of the list. */
        JComponent link() { return more; }

        private void show() {
            // pressed: lifted, an orange dot and line; not pressed: a quiet ring
            onKey.putClientProperty("current", on);
            offKey.putClientProperty("current", off);
            onKey.setIcon(new Dot(on ? ACCENT : MUTED, on));
            offKey.setIcon(new Dot(off ? ACCENT : MUTED, off));
            onKey.setToolTipText(PatchbayLauncher.t(on ? "Shows only the switched-on ones. Click to take this filter off." : "Show only the switched-on ones."));
            offKey.setToolTipText(PatchbayLauncher.t(off ? "Shows only the switched-off ones. Click to take this filter off." : "Show only the switched-off ones."));
            onKey.getAccessibleContext().setAccessibleDescription(onKey.getToolTipText());
            offKey.getAccessibleContext().setAccessibleDescription(offKey.getToolTipText());
            onKey.repaint();
            offKey.repaint();
        }
    }

    /** A state as an icon: a dot in its colour when lit, a quiet ring when not. */
    private record Dot(Color color, boolean lit) implements Icon {
        @Override public int getIconWidth() { return 8; }
        @Override public int getIconHeight() { return 8; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            if (lit) g2.fillOval(x, y, 8, 8);
            else { g2.setStroke(new BasicStroke(1.4f)); g2.drawOval(x + 1, y + 1, 6, 6); }
            g2.dispose();
        }
    }

    /** A dialog's text, wrapped at a fixed width, so a long list of names doesn't stretch the window across the screen. */
    static JComponent message(String text) {
        JTextArea area = new JTextArea(text);
        area.setFont(text(13f));
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setOpaque(false);
        area.setBorder(null);
        area.setSize(460, Short.MAX_VALUE);
        area.setPreferredSize(new Dimension(460, area.getPreferredSize().height));
        return area;
    }

    /**
     * A section page: a title and a line under it, actions on the right, the body, and a footer
     * with a status line on the left and actions on the right. Any part may be null.
     */
    static JPanel page(String title, JComponent subtitle, JComponent actions, JComponent body, JComponent footLeft, JComponent footRight) {
        JPanel p = new JPanel(new BorderLayout(0, 0));
        p.setBackground(WELL);
        JPanel head = new JPanel(new BorderLayout(16, 0));
        head.setOpaque(false);
        head.setBorder(new EmptyBorder(16, 18, 12, 18));
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        JLabel t = label(title, bold(20f), TEXT);
        titles.add(t);
        if (subtitle != null) {
            titles.add(Box.createVerticalStrut(3));
            if (subtitle instanceof JLabel l && l.getClientProperty("prose") == null) l.setFont(mono(12f));
            titles.add(subtitle);
        }
        head.add(titles, BorderLayout.CENTER);
        if (actions != null) {
            JPanel right = new JPanel(new BorderLayout());
            right.setOpaque(false);
            right.add(actions, BorderLayout.SOUTH);
            head.add(right, BorderLayout.EAST);
        }
        p.add(head, BorderLayout.NORTH);
        if (body != null) {
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setOpaque(false);
            wrap.setBorder(new EmptyBorder(0, 18, footLeft == null && footRight == null ? 18 : 0, 18));
            wrap.add(body, BorderLayout.CENTER);
            p.add(wrap, BorderLayout.CENTER);
        }
        if (footLeft != null || footRight != null) {
            JPanel foot = new JPanel(new BorderLayout(12, 0));
            foot.setOpaque(false);
            foot.setBorder(new EmptyBorder(12, 18, 14, 18));
            if (footLeft != null) foot.add(footLeft, BorderLayout.CENTER);
            if (footRight != null) foot.add(footRight, BorderLayout.EAST);
            p.add(foot, BorderLayout.SOUTH);
        }
        return p;
    }

    // ---------- tables ----------

    static void styleTable(JTable table) {
        // Space ticks or unticks the selected rows, like a click on their box
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "tick");
        table.getActionMap().put("tick", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                int[] selected = table.getSelectedRows();
                for (int r : selected) {
                    if (table.isCellEditable(r, 0) && table.getValueAt(r, 0) instanceof Boolean on) table.setValueAt(!on, r, 0);
                }
                table.repaint();
            }
        });
        table.setRowHeight(look.classic() ? 24 : 34);
        table.setShowVerticalLines(false);
        table.setShowHorizontalLines(!look.classic());
        table.setGridColor(HAIR);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setBackground(FIELD);
        if (!look.classic() && !look.dark()) rowHover(table);
        table.setSelectionBackground(ACCENT_SEL);
        table.setSelectionForeground(ink(true, TEXT));
        table.setFont(text(13f));
        JTableHeader h = table.getTableHeader();
        h.setReorderingAllowed(false);
        h.setPreferredSize(new Dimension(10, look.classic() ? 22 : 28));
        h.setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                if (look.classic()) { // Classic: each heading a raised key
                    JLabel l = (JLabel) super.getTableCellRendererComponent(t, v == null ? "" : v.toString(), false, false, r, c);
                    l.setOpaque(true);
                    l.setBackground(CONTROL);
                    l.setForeground(TEXT);
                    l.setFont(text(13f));
                    l.setBorder(new ClassicLook.Edge(false, 0, 8, 0, 4));
                    return l;
                }
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v == null ? "" : v.toString().toUpperCase(Locale.ROOT), false, false, r, c);
                l.setBackground(FRAME);
                l.setForeground(MUTED);
                l.setFont(mono(11f));
                l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, EDGE), new EmptyBorder(0, 10, 0, 6)));
                return l;
            }
        });
        DefaultTableCellRenderer cells = new DefaultTableCellRenderer() {
            private boolean lit, active;
            @Override protected void paintComponent(Graphics g) {
                if (lit) ClassicLook.selection(g, 0, 0, getWidth(), getHeight(), active); // Classic: the selection as its recipe draws it
                super.paintComponent(g);
            }
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, s, false, r, c);
                lit = look.classic() && s;
                active = t.hasFocus() || t.isEditing();
                if (lit) l.setOpaque(false);
                if (lit) l.setForeground(active ? ClassicLook.c("selectionText") : TEXT);
                l.setBorder(new EmptyBorder(0, 10, 0, 6));
                l.setFont(text(13f));
                if (!lit) l.setForeground(ink(s, TEXT));
                return l;
            }
        };
        table.setDefaultRenderer(String.class, cells);
        table.setDefaultRenderer(Object.class, cells);
        TableCellRenderer checks = table.getDefaultRenderer(Boolean.class);
        table.setDefaultRenderer(Boolean.class, (t, v, s, f, r, c) -> {
            Component comp = checks.getTableCellRendererComponent(t, v, s, false, r, c);
            if (comp instanceof JCheckBox box) {
                // the selected row is marked with an accent edge on its left, as in the design
                box.setBorderPainted(s && !look.classic());
                box.setBorder(s ? BorderFactory.createMatteBorder(0, 2, 0, 0, ACCENT) : new EmptyBorder(0, 0, 0, 0));
                box.setHorizontalAlignment(SwingConstants.CENTER);
                box.setBackground(s ? ACCENT_SEL : FIELD);
                box.setEnabled(t.isCellEditable(r, c) || Boolean.TRUE.equals(v));
            }
            return comp;
        });
        if (table.getDefaultEditor(Boolean.class) instanceof DefaultCellEditor e && e.getComponent() instanceof JCheckBox box) {
            box.setHorizontalAlignment(SwingConstants.CENTER);
            box.setBackground(ACCENT_SEL);
        }
    }

    /**
     * Modern light: the row under the pointer is tinted (the selected row keeps its own colour), so a list shows where a click
     * lands. Drawn over the finished row, so it works with every cell renderer.
     */
    private static void rowHover(JTable table) {
        final int[] over = { -1 };
        table.setUI(new javax.swing.plaf.basic.BasicTableUI() {
            @Override public void paint(Graphics g, JComponent c) {
                super.paint(g, c);
                if (over[0] < 0 || over[0] >= table.getRowCount() || table.isRowSelected(over[0])) return;
                Rectangle r = table.getCellRect(over[0], 0, true);
                g.setColor(new Color(0x1A, 0x1B, 0x1E, 20));
                g.fillRect(0, r.y, table.getWidth(), r.height);
            }
        });
        java.awt.event.MouseAdapter watch = new java.awt.event.MouseAdapter() {
            private void move(int row) {
                if (row == over[0]) return;
                over[0] = row;
                table.repaint();
            }
            @Override public void mouseMoved(java.awt.event.MouseEvent e) { move(table.rowAtPoint(e.getPoint())); }
            @Override public void mouseExited(java.awt.event.MouseEvent e) { move(-1); }
        };
        table.addMouseMotionListener(watch);
        table.addMouseListener(watch);
    }

    /** Versions in the mono face. */
    static DefaultTableCellRenderer monoCells(Color color) {
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, s, false, r, c);
                l.setBorder(new EmptyBorder(0, 10, 0, 6));
                l.setFont(mono(12f));
                l.setForeground(ink(s, color));
                return l;
            }
        };
    }

    /** Names; a name starting with "~" is dimmed (a mod that can't run here). */
    static DefaultTableCellRenderer nameCells() {
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                String name = v == null ? "" : v.toString();
                boolean dim = name.startsWith("~");
                if (dim) name = name.substring(1);
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, name, s, false, r, c);
                l.setToolTipText(name.isEmpty() ? null : name);
                l.setBorder(new EmptyBorder(0, 10, 0, 6));
                l.setFont(medium(13f));
                l.setForeground(ink(s, dim ? MUTED : TEXT));
                return l;
            }
        };
    }

    /**
     * Columns as wide as their widest value or heading (at most max), so the name column beside them gets the rest
     * of the room; follows the list as its rows change.
     */
    static void fitColumns(JTable table, int max, int... columns) {
        Runnable fit = () -> {
            for (int c : columns) {
                if (table.getClientProperty("dropped") instanceof java.util.Map<?, ?> dropped && dropped.containsKey(c)) continue;
                javax.swing.table.TableColumn column = table.getColumnModel().getColumn(c);
                TableCellRenderer head = column.getHeaderRenderer() != null ? column.getHeaderRenderer() : table.getTableHeader().getDefaultRenderer();
                int width = head.getTableCellRendererComponent(table, column.getHeaderValue(), false, false, -1, c).getPreferredSize().width;
                for (int r = 0; r < table.getRowCount(); r++) {
                    width = Math.max(width, table.prepareRenderer(table.getCellRenderer(r, c), r, c).getPreferredSize().width);
                }
                width = Math.min(max, width + 8);
                if (column.getWidth() == width && column.getMinWidth() == width) continue;
                column.setMinWidth(0);
                column.setMaxWidth(width);
                column.setMinWidth(width);
                column.setPreferredWidth(width);
            }
        };
        table.putClientProperty("fit", fit);
        table.getModel().addTableModelListener(e -> { if (e.getColumn() == javax.swing.event.TableModelEvent.ALL_COLUMNS) SwingUtilities.invokeLater(fit); });
        fit.run();
    }

    /**
     * Names first: when the list is so narrow that the name column gets less than least, the drop columns (the
     * versions, which the details show too) are hidden; they come back once there is room for them and the names.
     */
    static void keepNames(JTable table, int name, int least, int... drop) {
        java.util.Map<Integer, Integer> dropped = new java.util.HashMap<>(); // column → its width before it was hidden
        table.putClientProperty("dropped", dropped);
        Runnable check = () -> {
            int room = table.getColumnModel().getColumn(name).getWidth();
            if (dropped.isEmpty() && room > 0 && room < least) {
                for (int c : drop) {
                    javax.swing.table.TableColumn column = table.getColumnModel().getColumn(c);
                    dropped.put(c, column.getWidth());
                    column.setMinWidth(0);
                    column.setMaxWidth(0);
                    column.setPreferredWidth(0);
                }
            } else if (!dropped.isEmpty() && room - dropped.values().stream().mapToInt(Integer::intValue).sum() >= least) {
                dropped.clear();
                if (table.getClientProperty("fit") instanceof Runnable fit) fit.run();
            }
        };
        table.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { SwingUtilities.invokeLater(check); }
        });
        table.getModel().addTableModelListener(e -> SwingUtilities.invokeLater(check));
    }

    /**
     * A release's "What's new" (its description on GitHub, see SelfUpdate.whatsNewHtml) as text in the page, without
     * a scroll bar of its own; null when the release says nothing.
     */
    static JComponent releaseNotes(String markdown) {
        String html = SelfUpdate.whatsNewHtml(markdown);
        if (html == null || html.isBlank()) return null;
        JEditorPane text = new JEditorPane();
        // the caret stays put: set at the end of the text, it would scroll the page under it down to the notes
        ((javax.swing.text.DefaultCaret) text.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        text.setContentType("text/html");
        text.setText("<html><body style='font-family:" + text(13f).getFamily() + "; font-size:13pt; color:"
            + hex(SOFT) + ";'>" + html + "</body></html>");
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        text.setFont(text(13f));
        text.setEditable(false);
        text.setOpaque(false);
        text.setBorder(null);
        text.setAlignmentX(Component.LEFT_ALIGNMENT);
        return text;
    }

    /** The Type column of Mods and Devices: the same width in both, values in their category colours. */
    static void typeColumn(javax.swing.table.TableColumn column, java.util.function.Function<String, Color> colours) {
        column.setMinWidth(104);
        column.setMaxWidth(130);
        column.setCellRenderer(categoryCells(colours));
    }

    /** A Category column in its category colour; a value starting with "~" is dimmed (a mod that can't run here). */
    private static DefaultTableCellRenderer categoryCells(java.util.function.Function<String, Color> colours) {
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                String category = v == null ? "" : v.toString();
                boolean dim = category.startsWith("~");
                if (dim) category = category.substring(1);
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, category, s, false, r, c);
                l.setToolTipText(category.isEmpty() ? null : category);
                l.setBorder(new EmptyBorder(0, 10, 0, 6));
                l.setFont(text(13f));
                l.setForeground(ink(s, dim ? DIM : colours.apply(category)));
                return l;
            }
        };
    }

    /** On a selected row of a look with its own selection ink (Classic), every label inside takes that ink. */
    static void inkLabels(Container c) {
        if (SELECT_INK == null) return;
        for (Component k : c.getComponents()) {
            if (k instanceof JLabel l) {
                if (!l.isOpaque()) l.setForeground(SELECT_INK); // a chip keeps its words: it has its own grey ground
            }
            else if (k instanceof Container inner) inkLabels(inner);
        }
    }

    /** Words on a row: white on Classic's selected (dark blue) row, else as given. */
    static Color ink(boolean selected, Color colour) { return selected && SELECT_INK != null ? SELECT_INK : colour; }

    /** The favourite mark: a star, filled in the accent when on, an outline otherwise. Clicks are the table's to handle. */
    static TableCellRenderer starCells() {
        return new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                JLabel l = (JLabel) super.getTableCellRendererComponent(t, "", s, false, r, c);
                boolean on = Boolean.TRUE.equals(v);
                l.setIcon(Categories.icon(on ? "favorites-filled" : "favorites", ink(s, on ? ACCENT : DIM), 16));
                l.setHorizontalAlignment(SwingConstants.CENTER);
                l.setToolTipText(on ? PatchbayLauncher.t("Remove from favourites") : PatchbayLauncher.t("Add to favourites"));
                return l;
            }
        };
    }

    /**
     * Status as a small drawn mark and coloured text; the value is "kind|label" with kind update (red dot),
     * installed (tick), new (plus), off (cross: can't run here) or active (accent dot).
     */
    static TableCellRenderer pillCells() {
        return new TableCellRenderer() {
            private final Status cell = new Status();
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                String[] parts = v == null ? new String[] { "", "" } : v.toString().split("\\|", 2);
                cell.kind = parts[0];
                cell.text = parts.length > 1 ? parts[1] : "";
                cell.picked = s;
                cell.setBackground(s ? ACCENT_SEL : FIELD);
                cell.setToolTipText(cell.text.isEmpty() ? null : cell.text);
                return cell;
            }
        };
    }

    static Color statusColor(String kind) {
        return switch (kind) { case "update" -> UPDATE; case "active" -> ACCENT; case "installed" -> SOFT; case "off" -> DIM;
            case "bitmod" -> ACCENT; case "removed" -> ACCENT_SOFT; case "withdrawn" -> FAULT_TEXT; default -> MUTED; };
    }

    /**
     * Header brand before the Patchbay tab: drawn {@code b} chip + "Bitmod", opens bitmod.app.
     * Always visible in modern dark / light and classic. {@code onOpen} runs on click (caller opens
     * only https://bitmod.app via {@link BitmodOpen#openUrl}).
     */
    static JComponent bitmodHeaderLink(Runnable onOpen) {
        JPanel link = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)) {
            @Override public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                d.height = Math.max(d.height, 28);
                return d;
            }
        };
        link.setOpaque(false);
        link.setBorder(new EmptyBorder(0, 2, 0, 2));
        JLabel chip = new JLabel(bitmodIcon(14));
        chip.setOpaque(false);
        JLabel name = label(PatchbayLauncher.t("Bitmod"), bold(13f), TEXT);
        name.setOpaque(false);
        link.add(chip);
        link.add(name);
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.setToolTipText(PatchbayLauncher.t("Open Bitmod"));
        link.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Bitmod"));
        link.getAccessibleContext().setAccessibleDescription(PatchbayLauncher.t("Open Bitmod"));
        java.awt.event.MouseAdapter click = new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (onOpen != null) onOpen.run();
            }
        };
        link.addMouseListener(click);
        chip.addMouseListener(click);
        name.addMouseListener(click);
        return link;
    }

    /**
     * Drawn Bitmod site mark (no image file — bitmod.app has no official logo yet). One place to swap
     * when an official mark arrives: rounded chip with a lowercase {@code b} in the look's accent.
     */
    static void paintBitmodChip(Graphics2D g2, int x, int y, int size) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int arc = Math.max(3, size / 3);
        g2.setColor(ACCENT);
        g2.fillRoundRect(x, y, size, size, arc, arc);
        Color ink = ACCENT_INK != null ? ACCENT_INK : Color.WHITE;
        g2.setColor(ink);
        float fs = Math.max(8f, size * 0.62f);
        g2.setFont(bold(fs));
        FontMetrics fm = g2.getFontMetrics();
        String letter = "b";
        int tx = x + (size - fm.stringWidth(letter)) / 2;
        int ty = y + (size - fm.getHeight()) / 2 + fm.getAscent();
        g2.drawString(letter, tx, ty);
    }

    /** Dialog / details icon for Bitmod (same drawn chip as the Status mark). */
    static Icon bitmodIcon(int size) {
        int s = Math.max(12, size);
        return new Icon() {
            @Override public int getIconWidth() { return s; }
            @Override public int getIconHeight() { return s; }
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                paintBitmodChip(g2, x, y, s);
                g2.dispose();
            }
        };
    }

    /** The mark before a status: dot, tick, plus or cross, drawn so it never depends on a font's glyphs. */
    static void paintMark(Graphics2D g2, String kind, int x, int cy, Color color) {
        if ("bitmod".equals(kind)) {
            paintBitmodChip(g2, x, cy - 6, 12);
            return;
        }
        if (paintDot(g2, kind, x, cy, null)) return;
        g2.setColor(color);
        switch (kind) {
            case "update", "active" -> g2.fillOval(x + 1, cy - 4, 8, 8);
            case "installed" -> {
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawPolyline(new int[] { x, x + 3, x + 9 }, new int[] { cy, cy + 3, cy - 4 }, 3);
            }
            case "off" -> {
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x + 1, cy - 4, x + 8, cy + 3);
                g2.drawLine(x + 8, cy - 4, x + 1, cy + 3);
            }
            case "bundled" -> { // a small dot: part of Patchbay
                g2.fillOval(x + 3, cy - 2, 5, 5);
            }
            case "outside" -> { // a short dash: installed, but no source offers it
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x + 2, cy, x + 8, cy);
            }
            case "removed", "withdrawn" -> { // an exclamation mark: gone from its repository
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x + 5, cy - 5, x + 5, cy + 1);
                g2.fillOval(x + 4, cy + 3, 3, 3);
            }
            default -> {
                g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x + 1, cy, x + 9, cy);
                g2.drawLine(x + 5, cy - 4, x + 5, cy + 4);
            }
        }
    }

    /** Dark: a flat orange dot for on, a ring for off, a dashed ring for no source. False for the others, which keep their marks. */
    /** ink: the colour on a selected row (Classic's white), else null. */
    private static boolean paintDot(Graphics2D g2, String kind, int x, int cy, Color ink) {
        int d = 8, lx = x + 1, ly = cy - d / 2;
        switch (kind) {
            case "active", "update", "installed" -> { g2.setColor(ink != null ? ink : ACCENT); g2.fillOval(lx, ly, d, d); }
            case "off" -> { g2.setColor(ink != null ? ink : MUTED); g2.setStroke(new BasicStroke(1.5f)); g2.drawOval(lx, ly, d - 1, d - 1); }
            case "outside" -> {
                g2.setColor(ink != null ? ink : MUTED);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 2f, 2f }, 0f));
                g2.drawOval(lx, ly, d - 1, d - 1);
            }
            default -> { return false; }
        }
        return true;
    }

    /**
     * Author: a drop-down of the GitHub accounts the listed items come from (a source's owner), first "All
     * authors"; the choice is kept under a settings key and comes back when that author is listed again.
     */
    static final class AuthorBox extends JComboBox<String> {
        private final String key;
        private boolean filling;

        AuthorBox(String settingsKey, Runnable changed) {
            key = settingsKey;
            addItem(PatchbayLauncher.t("All authors"));
            setPreferredSize(new Dimension(150, 32));
            getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Author"));
            setToolTipText(PatchbayLauncher.t("Author"));
            addActionListener(e -> {
                if (filling) return;
                I18n.remember(key, getSelectedIndex() <= 0 ? "" : (String) getSelectedItem());
                changed.run();
            });
        }

        /** The listed authors, sorted ignoring case; the remembered one is chosen when it is among them. */
        void refill(java.util.Collection<String> owners) {
            java.util.TreeSet<String> sorted = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (String o : owners) if (o != null && !o.isEmpty()) sorted.add(o);
            java.util.List<String> names = new java.util.ArrayList<>(sorted);
            java.util.List<String> now = new java.util.ArrayList<>();
            for (int i = 1; i < getItemCount(); i++) now.add(getItemAt(i));
            if (now.equals(names)) return;
            filling = true;
            while (getItemCount() > 1) removeItemAt(1);
            for (String n : names) addItem(n);
            String saved = I18n.setting(key);
            setSelectedIndex(saved != null && names.contains(saved) ? names.indexOf(saved) + 1 : 0);
            filling = false;
        }

        /** Whether an item of this owner is shown: always with "All authors", else only the chosen one's. */
        boolean accepts(String owner) {
            if (getSelectedIndex() > 0) return getSelectedItem().equals(owner);
            String saved = I18n.setting(key); // before the list is filled, the remembered choice already holds
            return saved == null || saved.isEmpty() || getItemCount() > 1 || saved.equals(owner);
        }
    }

    /** The owner part of "owner/name", or "" for none. */
    static String owner(String repo) {
        if (repo == null) return "";
        int slash = repo.indexOf('/');
        return slash < 0 ? repo : repo.substring(0, slash);
    }

    /**
     * A status as in the lists, a mark and a word ("installed|active", "off|off", "new|add"), to stand in a row
     * outside a table, on that row's ground. With a click (null: none) it is a key: the hand over it, the word in
     * the link colour and underlined.
     */
    static JComponent status(String kindAndText, Color ground, boolean picked, Runnable click) {
        Status s = new Status();
        int bar = kindAndText.indexOf('|');
        s.kind = kindAndText.substring(0, bar);
        s.text = kindAndText.substring(bar + 1);
        s.picked = picked;
        s.setBackground(ground);
        s.setPreferredSize(new Dimension(10 + 16 + s.getFontMetrics(medium(13f)).stringWidth(s.text) + 8, 22));
        if (click != null) {
            s.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            s.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) { s.hover = true; s.repaint(); }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { s.hover = false; s.repaint(); }
                @Override public void mouseClicked(java.awt.event.MouseEvent e) { click.run(); }
            });
        }
        return s;
    }

    private static final class Status extends JComponent {
        String kind = "", text = "";
        boolean picked, hover;
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(getBackground());
            g2.fillRect(0, 0, getWidth(), getHeight());
            if (text.isEmpty()) { g2.dispose(); return; }
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Color color = ink(picked, hover ? ACCENT_TEXT : statusColor(kind));
            int cy = getHeight() / 2, x = 10;
            if (!(picked && SELECT_INK != null && paintDot(g2, kind, x, cy, SELECT_INK))) paintMark(g2, kind, x, cy, color);
            g2.setFont(kind.equals("update") || kind.equals("active") ? medium(13f) : text(13f));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(color);
            String shown = text;
            int room = getWidth() - x - 16 - 6;
            if (fm.stringWidth(shown) > room) {
                while (shown.length() > 1 && fm.stringWidth(shown + "…") > room) shown = shown.substring(0, shown.length() - 1);
                shown += "…";
            }
            int baseline = cy + (fm.getAscent() - fm.getDescent()) / 2;
            g2.drawString(shown, x + 16, baseline);
            if (hover) g2.drawLine(x + 16, baseline + 2, x + 16 + fm.stringWidth(shown), baseline + 2);
            g2.dispose();
        }
    }

    /** A column of details that scrolls when it is taller than its place, without a frame and following the width. */
    static JScrollPane scrolling(JComponent col) {
        Column holder = new Column();
        col.setAlignmentX(Component.LEFT_ALIGNMENT);
        holder.add(col);
        JScrollPane s = new JScrollPane(holder, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setOpaque(false);
        s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(16);
        return s;
    }

    /** A scroll pane with a hairline frame, for tables and lists. */
    /** The keys in a row under a list or its details, smaller than the ones over it: 28 px high, 12 px words. */
    static void smallKeys(Container row) {
        for (Component c : row.getComponents()) {
            if (c instanceof AbstractButton b) {
                b.putClientProperty("small", true);
                b.setFont(b.getFont().deriveFont(12f));
                b.setBorder(new EmptyBorder(0, 12, 0, 12));
            } else if (c instanceof Container inner) smallKeys(inner);
        }
    }

    /** A list in its frame with a line at its foot, inside the frame at the right (the link to Browse). */
    static JComponent framed(JComponent inside, JComponent foot) {
        JScrollPane s = framed(inside);
        s.setBorder(BorderFactory.createEmptyBorder());
        JPanel strip = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        strip.setBackground(FIELD);
        // below the rows, never over them: a line of its own under the list, a hairline between
        strip.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, HAIR), new EmptyBorder(6, 12, 7, 12)));
        strip.add(foot);
        strip.setVisible(foot.isVisible());
        foot.addComponentListener(new java.awt.event.ComponentAdapter() { // the line takes room only while it shows something
            @Override public void componentShown(java.awt.event.ComponentEvent e) { strip.setVisible(true); }
            @Override public void componentHidden(java.awt.event.ComponentEvent e) { strip.setVisible(false); }
        });
        JPanel box = new JPanel(new BorderLayout());
        box.setBorder(look.classic() ? new ClassicLook.Edge(true, 2, 2, 2, 2) : BorderFactory.createLineBorder(EDGE));
        box.add(s, BorderLayout.CENTER);
        box.add(strip, BorderLayout.SOUTH);
        return box;
    }

    /** Over a list while it is read: a turning sign and the text (null takes it away). */
    static void loadingSign(JComponent list, String text) {
        list.putClientProperty("loading", text);
        if (list.getParent() != null) list.getParent().repaint();
    }

    /** A list's view that draws the loading sign over the rows while its list says "loading". */
    private static final class LoadingViewport extends JViewport {
        /** Turns the sign while it is on screen; stops by itself once the list is read or out of sight. */
        private final javax.swing.Timer turn = new javax.swing.Timer(60, e -> {
            if (sign() == null || !isShowing()) ((javax.swing.Timer) e.getSource()).stop();
            repaint();
        });

        private Object sign() { return getView() instanceof JComponent v ? v.getClientProperty("loading") : null; }

        @Override public void paint(Graphics g) {
            super.paint(g);
            Object text = sign();
            if (text == null) return;
            if (!turn.isRunning()) turn.start();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setFont(text(13f));
            FontMetrics fm = g2.getFontMetrics();
            String line = String.valueOf(text);
            int w = Math.min(getWidth() - 16, Math.max(180, fm.stringWidth(line) + 40)), h = 86;
            int x = (getWidth() - w) / 2, y = Math.max(8, (getHeight() - h) / 2);
            g2.setColor(FRAME);
            if (look.classic()) {
                g2.fillRect(x, y, w, h);
                ClassicLook.edge(g2, x, y, w, h, false);
            } else {
                g2.fillRoundRect(x, y, w, h, 10, 10);
                g2.setColor(EDGE);
                roundRect(g2, x, y, w - 1, h - 1, 10);
            }
            int r = 12, cx = getWidth() / 2, cy = y + 30;
            g2.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(HAIR);
            g2.drawOval(cx - r, cy - r, 2 * r, 2 * r);
            g2.setColor(ACCENT);
            int start = (int) (System.currentTimeMillis() / 3 % 360);
            g2.drawArc(cx - r, cy - r, 2 * r, 2 * r, -start, 90);
            g2.setColor(TEXT);
            g2.drawString(line, cx - fm.stringWidth(line) / 2, y + h - 16);
            g2.dispose();
        }

        @Override public void removeNotify() {
            turn.stop();
            super.removeNotify();
        }
    }

    /** The line round a box of rows: a hairline, or Classic's sunken edge. */
    static javax.swing.border.Border listBorder() {
        return look.classic() ? new ClassicLook.Edge(true, 2, 2, 2, 2) : BorderFactory.createLineBorder(HAIR);
    }

    static JScrollPane framed(JComponent inside) {
        JScrollPane s = new JScrollPane();
        s.setViewport(new LoadingViewport());
        s.setViewportView(inside);
        s.setBorder(look.classic() ? new ClassicLook.Edge(true, 2, 2, 2, 2) : BorderFactory.createLineBorder(EDGE));
        s.getViewport().setBackground(FIELD);
        return s;
    }

    /**
     * The line round a note inside a Card, with its padding. Classic: the card's own raised edge does, so only a
     * warning gets a line, square.
     */
    static javax.swing.border.Border noteBorder(Color line, int top, int left, int bottom, int right) {
        if (look.classic() && (line.equals(EDGE) || line.equals(LINE)))
            return new EmptyBorder(top + 1, left + 1, bottom + 1, right + 1);
        return BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(line, 1, !look.classic()), new EmptyBorder(top, left, bottom, right));
    }

    /**
     * The note on a mod or device gone from its repository: withdrawn by its author because of problems
     * (with the reason), or just removed. thisOne names it as the sentence starts: "Ten mod" / "This mod".
     */
    static JComponent goneNote(boolean withdrawn, String reason, String thisOne, int width) {
        JPanel box = new Card(new BorderLayout(0, 6), WELL);
        Color edge = withdrawn ? FAULT_TEXT : ACCENT_SOFT;
        box.setBorder(noteBorder(edge, 10, 10, 10, 10));
        box.add(label(withdrawn ? "!  " + PatchbayLauncher.t("Withdrawn by its author because of problems")
            : "!  " + PatchbayLauncher.t("Removed from the repository"), bold(13f), edge), BorderLayout.NORTH);
        String text = withdrawn
            ? (reason == null || reason.isBlank() ? "" : reason + " ") + PatchbayLauncher.t("Best switch it off or uninstall it.")
            : thisOne + PatchbayLauncher.t(" still works, but won't get updates. You can keep it or uninstall it.");
        box.add(wrapped(text, width, SOFT, 13f), BorderLayout.CENTER);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
        return box;
    }

    /** The note on an installed mod no enabled source offers: added by hand, or its repository is gone. */
    static JComponent outsideNote(int width) {
        JPanel box = new Card(new BorderLayout(0, 6), WELL);
        box.setBorder(noteBorder(LINE, 10, 10, 10, 10));
        box.add(label(PatchbayLauncher.t("Not in your sources"), bold(13f), TEXT), BorderLayout.NORTH);
        box.add(wrapped(PatchbayLauncher.t("No source you have switched on offers this mod: it was added by hand, or its repository is gone. It still works, but the launcher won't update it."), width, SOFT, 13f), BorderLayout.CENTER);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
        return box;
    }

    /** Note for a mod installed from a Bitmod link (no GitHub catalogue hit yet). */
    static JComponent bitmodNote(int width, BitmodSources.Entry entry) {
        JPanel box = new Card(new BorderLayout(0, 6), WELL);
        box.setBorder(noteBorder(ACCENT, 10, 10, 10, 10));
        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        head.setOpaque(false);
        head.add(new JLabel(bitmodIcon(16)));
        head.add(label(PatchbayLauncher.t("Source: Bitmod"), bold(13f), TEXT));
        box.add(head, BorderLayout.NORTH);
        String page = entry != null && entry.pageUrl() != null ? entry.pageUrl() : "https://bitmod.app";
        box.add(wrapped(PatchbayLauncher.t("Installed from Bitmod. Open the page: ") + page, width, SOFT, 13f), BorderLayout.CENTER);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
        return box;
    }

    /** When GitHub already lists the mod, Bitmod origin stays as a secondary mark. */
    static JComponent alsoOnBitmodNote(int width, BitmodSources.Entry entry) {
        JPanel box = new Card(new BorderLayout(0, 6), WELL);
        box.setBorder(noteBorder(LINE, 10, 10, 10, 10));
        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        head.setOpaque(false);
        head.add(new JLabel(bitmodIcon(16)));
        head.add(label(PatchbayLauncher.t("Also on Bitmod"), bold(13f), TEXT));
        box.add(head, BorderLayout.NORTH);
        String page = entry != null && entry.pageUrl() != null ? entry.pageUrl() : "https://bitmod.app";
        box.add(wrapped(PatchbayLauncher.t("This mod is also listed on Bitmod: ") + page, width, SOFT, 13f), BorderLayout.CENTER);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
        return box;
    }

    /** The note for a mod that came with Patchbay: keep it, others need it. */
    static JComponent bundledNote(int width) {
        JPanel box = new Card(new BorderLayout(0, 6), WELL);
        box.setBorder(noteBorder(LINE, 10, 10, 10, 10));
        box.add(label(PatchbayLauncher.t("Part of Patchbay"), bold(13f), TEXT), BorderLayout.NORTH);
        box.add(wrapped(PatchbayLauncher.t("This mod came with Patchbay. Other mods, devices or themes need it, so keep it. It is updated with a new Patchbay version."), width, SOFT, 13f), BorderLayout.CENTER);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
        return box;
    }

    /** Key/value lines (Author, Available, Source…) between two hairlines. */
    static JPanel facts(String[][] rows) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, LINE), new EmptyBorder(10, 0, 10, 0)));
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.NORTHWEST;
        g.insets = new Insets(3, 0, 3, 12);
        for (int i = 0; i < rows.length; i++) {
            g.gridy = i;
            g.gridx = 0; g.weightx = 0;
            p.add(label(rows[i][0], text(13f), MUTED), g);
            g.gridx = 1; g.weightx = 1;
            boolean monoValue = rows[i].length > 2;
            // long values ("Bitwig 6.1.7 · Windows", "owner/repository") wrap instead of ending in "…"
            JLabel value = monoValue ? label(rows[i][1], mono(12f), TEXT)
                : wrapped(rows[i][1].replace("/", "/\u200B"), 104, TEXT, 13f);
            value.setToolTipText(rows[i][1]);
            g.fill = GridBagConstraints.HORIZONTAL;
            p.add(value, g);
            g.fill = GridBagConstraints.NONE;
        }
        return p;
    }
}

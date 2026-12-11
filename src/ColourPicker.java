import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.Locale;

/**
 * The Classic look's colour of one's own: a square of saturation and brightness, a hue bar, a #rrggbb field and a
 * preview of the theme in that colour. Square and bar take the arrow keys too (Shift: bigger steps).
 */
final class ColourPicker {
    private static final int SIDE = 200;

    private float hue, saturation, brightness;
    private final JTextField hex = new JTextField(8);
    private final JComponent square = square(), bar = bar(), preview;
    private boolean writing;

    private ColourPicker(String theme, boolean dark, Color start) {
        float[] hsb = Color.RGBtoHSB(start.getRed(), start.getGreen(), start.getBlue(), null);
        hue = hsb[0];
        saturation = hsb[1];
        brightness = hsb[2];
        preview = preview(theme, dark);
        write();
        hex.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { typed(); }
            @Override public void removeUpdate(DocumentEvent e) { typed(); }
            @Override public void changedUpdate(DocumentEvent e) { typed(); }
        });
    }

    /** "#rrggbb" for what was typed, with or without the #, or null while it is not a colour. */
    static String parse(String typed) {
        String s = typed.strip();
        if (s.startsWith("#")) s = s.substring(1);
        return s.matches("[0-9a-fA-F]{6}") ? "#" + s.toLowerCase(Locale.ROOT) : null;
    }

    private Color colour() { return new Color(Color.HSBtoRGB(hue, saturation, brightness)); }

    private void write() {
        writing = true;
        hex.setText(Theme.hex(colour()).toLowerCase(Locale.ROOT));
        writing = false;
    }

    private void typed() {
        if (writing) return;
        String s = parse(hex.getText());
        if (s == null) return;
        Color c = Color.decode(s);
        float[] hsb = Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null);
        if (hsb[1] > 0 && hsb[2] > 0) hue = hsb[0]; // a grey keeps the bar where it was
        saturation = hsb[1];
        brightness = hsb[2];
        repaint();
    }

    private void pick(float s, float b) {
        saturation = Math.max(0, Math.min(1, s));
        brightness = Math.max(0, Math.min(1, b));
        write();
        repaint();
    }

    private void turn(float h) {
        hue = Math.max(0, Math.min(.999f, h));
        write();
        repaint();
    }

    private void repaint() {
        square.repaint();
        bar.repaint();
        preview.repaint();
    }

    private JComponent square() {
        JPanel c = new JPanel() { // a JPanel: a bare JComponent has no accessible context to name
            private BufferedImage image;
            private float drawn = -1;

            @Override protected void paintComponent(Graphics g) {
                if (image == null || drawn != hue) {
                    image = new BufferedImage(SIDE, SIDE, BufferedImage.TYPE_INT_RGB);
                    for (int x = 0; x < SIDE; x++)
                        for (int y = 0; y < SIDE; y++)
                            image.setRGB(x, y, Color.HSBtoRGB(hue, x / (SIDE - 1f), 1 - y / (SIDE - 1f)));
                    drawn = hue;
                }
                g.drawImage(image, 2, 2, null);
                ClassicLook.edge(g, 0, 0, SIDE + 4, SIDE + 4, true);
                int x = 2 + Math.round(saturation * (SIDE - 1)), y = 2 + Math.round((1 - brightness) * (SIDE - 1));
                Graphics2D g2 = (Graphics2D) g.create();
                g2.clipRect(2, 2, SIDE, SIDE);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.BLACK);
                g2.drawOval(x - 6, y - 6, 12, 12);
                g2.setColor(Color.WHITE);
                g2.drawOval(x - 5, y - 5, 10, 10);
                g2.dispose();
                if (isFocusOwner()) ClassicLook.focus(g, 3, 3, SIDE - 2, SIDE - 2);
            }
        };
        c.setPreferredSize(new Dimension(SIDE + 4, SIDE + 4));
        c.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Saturation and brightness"));
        control(c, e -> pick((e.getX() - 2) / (SIDE - 1f), 1 - (e.getY() - 2) / (SIDE - 1f)),
            (dx, dy) -> pick(saturation + dx / 100f, brightness - dy / 100f));
        return c;
    }

    private JComponent bar() {
        JPanel c = new JPanel() { // a JPanel: a bare JComponent has no accessible context to name
            @Override protected void paintComponent(Graphics g) {
                for (int y = 0; y < SIDE; y++) {
                    g.setColor(Color.getHSBColor(y / (float) SIDE, 1f, 1f));
                    g.fillRect(2, 2 + y, 20, 1);
                }
                ClassicLook.edge(g, 0, 0, 24, SIDE + 4, true);
                int y = 2 + Math.round(hue * (SIDE - 1));
                ClassicLook.raised(g, 0, Math.max(0, Math.min(SIDE - 4, y - 4)), 24, 8, false, false);
                if (isFocusOwner()) ClassicLook.focus(g, 3, 3, 18, SIDE - 2);
            }
        };
        c.setPreferredSize(new Dimension(24, SIDE + 4));
        c.getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Hue"));
        control(c, e -> turn((e.getY() - 2) / (float) SIDE), (dx, dy) -> turn(hue + (dx + dy) / 360f));
        return c;
    }

    private interface Step { void by(int dx, int dy); }

    private static void control(JComponent c, java.util.function.Consumer<MouseEvent> mouse, Step keys) {
        c.setFocusable(true);
        c.setOpaque(false);
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { c.requestFocusInWindow(); mouse.accept(e); }
            @Override public void mouseDragged(MouseEvent e) { mouse.accept(e); }
        };
        c.addMouseListener(m);
        c.addMouseMotionListener(m);
        c.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                int step = e.isShiftDown() ? 10 : 1;
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_LEFT -> keys.by(-step, 0);
                    case KeyEvent.VK_RIGHT -> keys.by(step, 0);
                    case KeyEvent.VK_UP -> keys.by(0, -step);
                    case KeyEvent.VK_DOWN -> keys.by(0, step);
                    default -> { return; }
                }
                e.consume();
            }
        });
        c.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { c.repaint(); }
            @Override public void focusLost(FocusEvent e) { c.repaint(); }
        });
    }

    /** A small window in the theme as the colour would make it. */
    private JComponent preview(String theme, boolean dark) {
        JComponent c = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                ClassicLook.Palette now = ClassicLook.pal;
                ClassicLook.pal = ClassicLook.palette(theme, dark, Theme.hex(colour()));
                try {
                    int w = getWidth(), h = getHeight();
                    g.setColor(ClassicLook.c("face"));
                    g.fillRect(0, 0, w, h);
                    ClassicLook.edge(g, 0, 0, w, h, false);
                    ClassicLook.titleBar(g, 3, 3, w - 6, 22);
                    g.setColor(ClassicLook.c("window"));
                    g.fillRect(8, 31, w - 16, h - 39);
                    ClassicLook.edge(g, 8, 31, w - 16, h - 39, true);
                    g.setColor(ClassicLook.c("selection"));
                    g.fillRect(11, 56, w - 22, 20);
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setFont(Theme.bold(12f));
                    g2.setColor(ClassicLook.c("titleText"));
                    g2.drawString(PatchbayLauncher.t("Preview"), 9, 18);
                    g2.setFont(Theme.text(12f));
                    g2.setColor(ClassicLook.c("text"));
                    g2.drawString(PatchbayLauncher.t("List row"), 14, 49);
                    g2.drawString(PatchbayLauncher.t("List row"), 14, 91);
                    g2.setColor(ClassicLook.c("selectionText"));
                    g2.drawString(PatchbayLauncher.t("Selected row"), 14, 70);
                    g2.dispose();
                } finally {
                    ClassicLook.pal = now;
                }
            }
        };
        c.setPreferredSize(new Dimension(160, 110));
        return c;
    }

    /** Asks for a colour, starting from start. Returns "#rrggbb", or null if cancelled. */
    static String ask(Window owner, String theme, boolean dark, Color start) {
        ColourPicker p = new ColourPicker(theme, dark, start);
        JDialog d = new JDialog(owner, PatchbayLauncher.t("Custom colour"), Dialog.ModalityType.APPLICATION_MODAL);
        String[] chosen = new String[1];
        JButton ok = Theme.button(PatchbayLauncher.t("OK"), "primary");
        JButton cancel = Theme.button(PatchbayLauncher.t("Cancel"), "secondary");
        ok.addActionListener(e -> {
            String typed = parse(p.hex.getText());
            chosen[0] = typed != null ? typed : Theme.hex(p.colour()).toLowerCase(Locale.ROOT);
            d.dispose();
        });
        cancel.addActionListener(e -> d.dispose());

        JPanel field = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        field.setOpaque(false);
        JLabel label = Theme.label("Hex", Theme.text(13f), Theme.TEXT);
        label.setLabelFor(p.hex);
        label.setBorder(new EmptyBorder(0, 0, 0, 8));
        p.hex.setFont(Theme.mono(13f));
        field.add(label);
        field.add(p.hex);
        JPanel side = new JPanel(new BorderLayout(0, 10));
        side.setOpaque(false);
        side.add(p.preview, BorderLayout.NORTH);
        JPanel under = new JPanel(new BorderLayout());
        under.setOpaque(false);
        under.add(field, BorderLayout.NORTH);
        side.add(under, BorderLayout.CENTER);

        JPanel pickers = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        pickers.setOpaque(false);
        pickers.add(p.square);
        pickers.add(Box.createHorizontalStrut(10));
        pickers.add(p.bar);
        pickers.add(Box.createHorizontalStrut(14));
        pickers.add(side);

        JPanel keys = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        keys.setOpaque(false);
        keys.add(ok);
        keys.add(cancel);

        JPanel box = new JPanel(new BorderLayout(0, 14));
        box.setBackground(Theme.FRAME);
        box.setBorder(new EmptyBorder(14, 14, 14, 14));
        box.add(pickers, BorderLayout.CENTER);
        box.add(keys, BorderLayout.SOUTH);
        d.setContentPane(box);
        d.getRootPane().setDefaultButton(ok);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.setResizable(false);
        d.pack();
        d.setLocationRelativeTo(owner);
        d.setVisible(true); // waits here until the dialog closes
        return chosen[0];
    }
}

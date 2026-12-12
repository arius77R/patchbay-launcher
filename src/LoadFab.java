import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.lang.reflect.Field;

/**
 * Patchbay's Load button in its window inside the launcher, drawn as a floating action button
 * (#18): a pill in the accent colour with an Enter symbol, "Load" and the number of mods, and a
 * soft glow that grows on hover. It only stands in for Patchbay's own button, which stays in its
 * row, hidden: a click clicks it, and its state (on or off, the count) is read from it.
 */
final class LoadFab extends JButton {
    /** Room around the pill for the glow: 10 px as in the mockup, 16 px on hover. */
    static final int GLOW = 8;
    private final AbstractButton load;
    private boolean hover;
    private int shown = -1;
    /** Patchbay sets the count on its hidden button without an event: followed while the button is on screen. */
    private final Timer follow = new Timer(300, e -> { int n = count(); if (n != shown) { shown = n; repaint(); } });

    @Override public void addNotify() { super.addNotify(); follow.start(); }
    @Override public void removeNotify() { follow.stop(); super.removeNotify(); }

    LoadFab(AbstractButton load) {
        this.load = load;
        setText(PatchbayLauncher.t("Load"));
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.medium(14));
        setToolTipText(PatchbayLauncher.t("Start Bitwig with the ticked mods"));
        setEnabled(load.isEnabled());
        load.addPropertyChangeListener("enabled", e -> { setEnabled(load.isEnabled()); repaint(); });
        addActionListener(e -> { if (load.isEnabled()) load.doClick(0); });
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
        });
        getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Load"));
    }

    /** The number Patchbay's button shows (ticked mods that can load); -1 when it can't be read. */
    int count() {
        for (Class<?> c = load.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("count");
                f.setAccessible(true);
                return f.getInt(load);
            } catch (NoSuchFieldException ignored) {
            } catch (ReflectiveOperationException | RuntimeException e) {
                return -1;
            }
        }
        return -1;
    }

    @Override public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int w = 18 + 18 + 8 + fm.stringWidth(getText()) + 14 + fm.stringWidth("000") + 18;
        return new Dimension(Math.max(150, w) + 2 * GLOW, 40 + 2 * GLOW);
    }
    @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    @Override public float getAlignmentY() { return CENTER_ALIGNMENT; }

    @Override protected void paintComponent(Graphics gr) {
        Graphics2D g = (Graphics2D) gr.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        boolean on = isEnabled();
        Color accent = Theme.ACCENT != null ? Theme.ACCENT : new Color(255, 106, 26);
        Color ink = Theme.ACCENT_INK != null ? Theme.ACCENT_INK : Color.WHITE;
        float x = GLOW, y = GLOW, w = getWidth() - 2f * GLOW, h = getHeight() - 2f * GLOW, r = h;
        if (on) { // the glow: rings fading out, stronger on hover (box-shadow 10 px 50 %, 16 px 75 %)
            int rings = GLOW;
            float strength = hover ? 0.75f : 0.5f;
            for (int i = rings; i >= 1; i--) {
                float a = strength * (1f - (float) i / (rings + 1)) * (hover ? 0.32f : 0.22f);
                g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(255 * Math.min(1f, a))));
                g.fill(new RoundRectangle2D.Float(x - i, y - i, w + 2 * i, h + 2 * i, r + 2 * i, r + 2 * i));
            }
        }
        Color fill = on ? (getModel().isPressed() ? accent.darker() : accent) : Theme.CONTROL != null ? Theme.CONTROL : Color.GRAY;
        g.setColor(fill);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, r, r));
        Color text = on ? ink : Theme.DIM != null ? Theme.DIM : Color.LIGHT_GRAY;
        g.setColor(text);
        // the Enter symbol (↵), from the mockup's 100 × 125 drawing, 18 px tall
        float s = 18f / 100f, ix = x + 18, iy = y + (h - 18) / 2f - 1;
        Path2D.Float p = new Path2D.Float();
        p.moveTo(75, 49); p.lineTo(75, 23); p.lineTo(67, 23); p.lineTo(67, 49);
        p.quadTo(67, 53, 63, 53); p.lineTo(38.66, 53); p.lineTo(48.66, 43); p.lineTo(43, 37.34);
        p.lineTo(26.17, 54.17); p.quadTo(24.5, 57, 26.17, 59.83); p.lineTo(43, 76.66); p.lineTo(48.66, 71);
        p.lineTo(38.66, 61); p.lineTo(63, 61); p.quadTo(75, 61, 75, 49); p.closePath();
        Graphics2D gi = (Graphics2D) g.create();
        gi.translate(ix - 24 * s, iy);
        gi.scale(s, s);
        gi.fill(p);
        gi.dispose();
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        float base = y + (h - fm.getHeight()) / 2f + fm.getAscent();
        g.drawString(getText(), x + 18 + 18 + 8, base);
        int n = count();
        if (n >= 0) {
            String c = String.valueOf(n);
            g.setFont(Theme.bold(14));
            fm = g.getFontMetrics();
            g.drawString(c, x + w - 18 - fm.stringWidth(c), base);
        }
        if (on && isFocusOwner()) {
            g.setColor(ink);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new RoundRectangle2D.Float(x + 2.5f, y + 2.5f, w - 5, h - 5, r - 5, r - 5));
        }
        g.dispose();
    }

    /**
     * Puts the button in place of Patchbay's Load in its window; null (Patchbay's own button stays)
     * when the window has no such button.
     */
    static LoadFab install(Object window) {
        try {
            if (!(PatchbayEmbed.field(window, "load") instanceof AbstractButton load)) return null;
            Container parent = load.getParent();
            if (parent == null) return null;
            LoadFab fab = new LoadFab(load);
            int at = java.util.Arrays.asList(parent.getComponents()).indexOf(load);
            parent.add(fab, at);
            load.setVisible(false);
            parent.revalidate();
            return fab;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            System.err.println("Patchbay window: Load button kept as Patchbay draws it: " + ex);
            return null;
        }
    }
}

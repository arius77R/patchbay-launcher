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
    /** Room around the pill for the glow, which reaches 10 px (box-shadow 0 0 10px) and 16 px on hover. */
    static final int GLOW = 16;
    private final AbstractButton load;
    private boolean hover;
    private int shown = -1;
    /** Patchbay sets the count on its hidden button without an event: followed while the button is on screen. */
    private final Timer follow = new Timer(300, e -> { int n = count(); if (n != shown) { shown = n; tip(); } });

    @Override public void addNotify() { super.addNotify(); follow.start(); }
    @Override public void removeNotify() { follow.stop(); super.removeNotify(); }

    LoadFab(AbstractButton load) {
        this.load = load;
        setText(PatchbayLauncher.t("Launch Bitwig"));
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFont(Theme.medium(13));
        tip();
        setEnabled(load.isEnabled());
        load.addPropertyChangeListener("enabled", e -> { setEnabled(load.isEnabled()); repaint(); });
        addActionListener(e -> { if (load.isEnabled()) load.doClick(0); });
        addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
        });
        getAccessibleContext().setAccessibleName(PatchbayLauncher.t("Launch Bitwig"));
    }

    /** The number of mods it starts, as Patchbay's button counts them, in the tip. */
    private void tip() {
        int n = count();
        setToolTipText(PatchbayLauncher.t("Start Bitwig with the ticked mods") + (n >= 0 ? " (" + n + ")" : ""));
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

    /** As tall as Patchbay's own button (Stop / Quit beside it), plus room for the glow. */
    @Override public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        int h = Math.max(28, load.getPreferredSize().height);
        int w = 12 + 14 + 8 + fm.stringWidth(getText()) + 14;
        return new Dimension(w + 2 * GLOW, h + 2 * GLOW);
    }
    @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    @Override public float getAlignmentY() { return CENTER_ALIGNMENT; }

    @Override protected void paintComponent(Graphics gr) {
        Graphics2D g = (Graphics2D) gr.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        boolean on = isEnabled();
        Color accent = Theme.ACCENT != null ? Theme.ACCENT : new Color(255, 106, 26);
        // the button keeps Patchbay's height (Stop / Quit) even when its row has less room than the glow wants:
        // then the glow is cut at the row's edges, never the button
        float h = Math.min(Math.max(28, load.getPreferredSize().height), getHeight());
        float x = GLOW, y = (getHeight() - h) / 2f, w = getWidth() - 2f * GLOW, r = 6;
        if (on) { // the glow as box-shadow: 0 0 10px rgba(accent, .5), on hover 0 0 16px rgba(accent, .75)
            int blur = hover ? 16 : 10;
            float strength = hover ? 0.75f : 0.5f;
            for (int i = blur; i >= 1; i--) {
                float fade = 1f - (float) i / (blur + 1);
                float a = strength * fade * fade * 0.35f;
                g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(255 * Math.min(1f, a))));
                g.fill(new RoundRectangle2D.Float(x - i, y - i, w + 2 * i, h + 2 * i, r + 2 * i, r + 2 * i));
            }
        }
        Color fill = on ? (getModel().isPressed() ? accent.darker() : accent) : Theme.CONTROL != null ? Theme.CONTROL : Color.GRAY;
        g.setColor(fill);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, r, r));
        Color text = on ? Color.WHITE : Theme.DIM != null ? Theme.DIM : Color.LIGHT_GRAY;
        g.setColor(text);
        // the arrow ↳ of the mockup: the drawing from #18 (viewBox 0 0 100 125) mirrored left to right, 14 px tall
        Path2D.Float p = new Path2D.Float();
        p.moveTo(75, 49); p.lineTo(75, 23); p.lineTo(67, 23); p.lineTo(67, 49);
        p.curveTo(67, 51.2, 65.2, 53, 63, 53); p.lineTo(38.66, 53); p.lineTo(48.66, 43); p.lineTo(43, 37.34);
        p.lineTo(26.17, 54.17); p.curveTo(24.61, 55.73, 24.61, 58.27, 26.17, 59.83); p.lineTo(43, 76.66); p.lineTo(48.66, 71);
        p.lineTo(38.66, 61); p.lineTo(63, 61); p.curveTo(69.63, 61, 75, 55.63, 75, 49); p.closePath();
        float size = 14, s = size / 54f; // the drawing spans x 24.6–75, y 23–76.7
        Graphics2D gi = (Graphics2D) g.create();
        gi.translate(x + 12 + size, y + (h - size) / 2f);
        gi.scale(-s, s);
        gi.translate(-24.6, -23);
        gi.fill(p);
        gi.dispose();
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        float base = y + (h - fm.getHeight()) / 2f + fm.getAscent();
        g.drawString(getText(), x + 12 + size + 8, base);
        if (on && isFocusOwner()) {
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new RoundRectangle2D.Float(x + 2.5f, y + 2.5f, w - 5, h - 5, r - 2, r - 2));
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

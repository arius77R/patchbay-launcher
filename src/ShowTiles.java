import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Patchbay's "Show" list (All / Ticked / Unticked / Disabled) as a row of tiles with a count on
 * every tile, in Patchbay's window inside the launcher. The tiles only drive Patchbay's own list,
 * which stays the one Patchbay reads and saves; when its window changes, the list is used as before.
 */
final class ShowTiles extends JPanel {
    /** Index in Patchbay's list: 0 All, 1 Ticked, 2 Unticked, 3 Disabled. */
    private final List<Tile> tiles = new ArrayList<>();
    private final JComboBox<?> list;

    ShowTiles(JComboBox<?> list) {
        super(new FlowLayout(FlowLayout.LEFT, 4, 0));
        this.list = list;
        setOpaque(false);
        String[] names = { t("All"), t("Will load"), t("Off"), t("Disabled") };
        String[] tips = {
            t("Every mod except the disabled ones: Will load + Off."),
            t("Ticked: these mods start with Bitwig at Load."),
            t("Unticked: installed, but not started at this Load. Tick a mod to load it."),
            t("Set aside with Disable Mod: hidden from the list, never loaded, until Enable Mod.") };
        for (int i = 0; i < names.length; i++) {
            if (i == 3) add(new Separator());
            Tile tile = new Tile(i, names[i], tips[i]);
            tiles.add(tile);
            add(tile);
        }
        select(list.getSelectedIndex());
        getAccessibleContext().setAccessibleName(t("Show"));
    }

    /** As wide as its tiles: Patchbay's row keeps its gap before Select All, Refresh and Add Mod. */
    @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    @Override public float getAlignmentY() { return CENTER_ALIGNMENT; }

    /** Ticked, unticked and disabled mods as Patchbay counts them. */
    void counts(int ticked, int unticked, int disabled) {
        tiles.get(0).count = ticked + unticked;
        tiles.get(1).count = ticked;
        tiles.get(2).count = unticked;
        tiles.get(3).count = disabled;
        for (Tile tile : tiles) tile.refresh();
        revalidate();
        repaint();
    }

    void select(int index) {
        for (Tile tile : tiles) tile.on = tile.index == index;
        repaint();
    }

    /** For the self-test: a tile's count, and choosing a tile as a click does. */
    int count(int index) { return tiles.get(index).count; }
    void choose(int index) { tiles.get(index).choose(); }

    private static String t(String s) { return PatchbayLauncher.t(s); }

    private final class Tile extends JButton {
        final int index;
        final String name;
        int count = -1;
        boolean on, hover;

        Tile(int index, String name, String tip) {
            this.index = index;
            this.name = name;
            setToolTipText(tip);
            setFocusable(true);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setBorder(new EmptyBorder(0, 10, 0, 10));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(name);
            addActionListener(e -> choose());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
            refresh();
        }

        void choose() {
            if (list.getSelectedIndex() != index) list.setSelectedIndex(index); // Patchbay saves it and fills its list
            select(index);
        }

        String countText() { return count < 0 ? "" : String.valueOf(count); }

        void refresh() {
            getAccessibleContext().setAccessibleDescription(countText());
            FontMetrics nf = getFontMetrics(Theme.text(13f)), cf = getFontMetrics(Theme.bold(12f));
            int w = 10 + nf.stringWidth(name) + (count < 0 ? 0 : 7 + cf.stringWidth(countText())) + (dot() ? 10 : 0) + 10;
            Dimension d = new Dimension(w, 28);
            setPreferredSize(d);
            setMinimumSize(d);
            setMaximumSize(d);
        }

        /** An orange dot on Disabled while something is set aside, so it is seen without opening it. */
        boolean dot() { return index == 3 && count > 0; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(on ? Theme.ACCENT_SEL : hover ? Theme.CONTROL_HOVER : Theme.CONTROL);
            g2.fillRoundRect(0, 0, w, h, 6, 6);
            g2.setColor(on ? Theme.ACCENT : Theme.CTRL);
            g2.drawRoundRect(0, 0, w - 1, h - 1, 6, 6);
            if (isFocusOwner()) {
                g2.setColor(Theme.ACCENT);
                g2.setStroke(new BasicStroke(2f));
                g2.drawRoundRect(1, 1, w - 3, h - 3, 5, 5);
            }
            int x = 10;
            g2.setFont(Theme.text(13f));
            FontMetrics nf = g2.getFontMetrics();
            int base = (h + nf.getAscent() - nf.getDescent()) / 2;
            g2.setColor(on ? Theme.TEXT : Theme.MUTED);
            g2.drawString(name, x, base);
            x += nf.stringWidth(name);
            if (count >= 0) {
                x += 7;
                g2.setFont(Theme.bold(12f));
                g2.setColor(count == 0 ? Theme.DIM : on ? Theme.ACCENT : Theme.TEXT);
                g2.drawString(countText(), x, base);
                x += g2.getFontMetrics().stringWidth(countText());
            }
            if (dot()) {
                g2.setColor(Theme.ACCENT);
                g2.fillOval(x + 4, h / 2 - 3, 6, 6);
            }
            g2.dispose();
        }
    }

    /** A thin line before Disabled: a different state from Off, not one more way of looking at the list. */
    private static final class Separator extends JComponent {
        Separator() { setPreferredSize(new Dimension(9, 28)); }
        @Override protected void paintComponent(Graphics g) {
            g.setColor(Theme.LINE);
            g.fillRect(4, 5, 1, getHeight() - 10);
        }
    }
}

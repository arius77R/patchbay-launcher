import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.function.Consumer;

/**
 * The side panel beside a list (Mods, Devices): All, Favourites, then each category with its icon and how many
 * it holds. A click shows only that part of the list; the choice is remembered. The panel always keeps its width.
 */
final class SidePanel extends JPanel {
    record Entry(String key, String label, Icon icon, int count) { }

    /** The mark before an entry: a small square outlined in the category's colour. */
    static Icon swatch(Color colour) {
        return new Icon() {
            @Override public int getIconWidth() { return 10; }
            @Override public int getIconHeight() { return 10; }
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(colour);
                g2.setStroke(new BasicStroke(1.6f));
                if (Theme.look().classic()) g2.drawRect(x + 1, y + 1, 7, 7);
                else Theme.roundRect(g2, x + 1, y + 1, 8, 8, 4);
                g2.dispose();
            }
        };
    }

    static final String ALL = "all", FAVOURITES = "favourites";
    private static final int WIDE = 186, ROW = 32;

    private final String setting;
    private final Consumer<String> picked;
    private final JPanel items = new JPanel();
    private final JLabel heading = Theme.label(PatchbayLauncher.t("CATEGORIES"), Theme.bold(11f), Theme.MUTED);
    private String selected;

    /** setting: the prefix the choice is remembered under; picked runs with the chosen key. */
    SidePanel(String setting, Consumer<String> picked) {
        super(new BorderLayout());
        this.setting = setting;
        this.picked = picked;
        String kept = I18n.setting(setting + "Pick");
        selected = kept == null ? ALL : kept;
        setOpaque(false);
        items.setOpaque(false);
        items.setLayout(new BoxLayout(items, BoxLayout.Y_AXIS));
        JPanel card = new Theme.Card(new BorderLayout(), Theme.PANEL);
        card.setBorder(new EmptyBorder(8, 6, 8, 6));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(new EmptyBorder(4, 6, 8, 0));
        head.add(heading, BorderLayout.CENTER);
        card.add(head, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(items, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        card.add(scroll, BorderLayout.CENTER);
        add(card, BorderLayout.CENTER);
    }

    static String categoryKey(String category) { return "category:" + category; }

    /** All and Favourites with their counts. */
    static List<Entry> top(int all, int favourites) {
        return List.of(
            new Entry(ALL, PatchbayLauncher.t("All"), swatch(Theme.MUTED), all),
            new Entry(FAVOURITES, PatchbayLauncher.t("Favourites"), swatch(Theme.ACCENT), favourites));
    }

    /**
     * A row over or under the panel and its list: first (Show, or the connection key) at the panel, the rest from the
     * list's left edge, so each control stands over what it filters. stretch: first as wide as the panel, else its own
     * width.
     */
    static JComponent over(SidePanel side, JComponent first, JComponent rest, boolean stretch) {
        JPanel row = new JPanel(new LayoutManager() {
            private int column() { return side.getPreferredSize().width; }
            private int firstWidth() { return stretch ? column() : Math.min(first.getPreferredSize().width, column()); }
            private int gap() { return 12; }
            @Override public void addLayoutComponent(String name, Component c) { }
            @Override public void removeLayoutComponent(Component c) { }
            @Override public Dimension preferredLayoutSize(Container c) {
                return new Dimension(column() + gap() + rest.getPreferredSize().width, Math.max(first.getPreferredSize().height, rest.getPreferredSize().height));
            }
            @Override public Dimension minimumLayoutSize(Container c) {
                return new Dimension(column() + gap() + rest.getMinimumSize().width, preferredLayoutSize(c).height);
            }
            @Override public void layoutContainer(Container c) {
                int h = c.getHeight(), w = column(), fh = first.getPreferredSize().height, rh = rest.getPreferredSize().height;
                first.setBounds(0, (h - fh) / 2, firstWidth(), fh);
                rest.setBounds(w + gap(), (h - rh) / 2, Math.max(0, c.getWidth() - w - gap()), rh);
            }
        });
        row.setOpaque(false);
        row.add(first);
        row.add(rest);
        side.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { row.revalidate(); row.repaint(); }
        });
        return row;
    }

    /** The panel at the list's left, the list beside it. */
    static JComponent beside(SidePanel side, JComponent list) {
        JPanel both = new JPanel(new BorderLayout(12, 0));
        both.setOpaque(false);
        both.add(side, BorderLayout.WEST);
        both.add(list, BorderLayout.CENTER);
        return both;
    }

    /** The starred keys kept under this setting (one comma-separated line). */
    static java.util.Set<String> favourites(String setting) {
        java.util.Set<String> out = new java.util.HashSet<>();
        String kept = I18n.setting(setting);
        if (kept != null) for (String k : kept.split(",")) if (!k.isBlank()) out.add(k);
        return out;
    }

    /** A click on the star column turns the row's star on or off, remembers it and runs changed. */
    static void starClicks(JTable table, int column, java.util.function.IntFunction<String> keyOf, java.util.Set<String> starred, String setting, Runnable changed) {
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int r = table.rowAtPoint(e.getPoint()), c = table.columnAtPoint(e.getPoint());
                if (r < 0 || c != column) return;
                String key = keyOf.apply(table.convertRowIndexToModel(r));
                if (!starred.remove(key)) starred.add(key);
                I18n.remember(setting, String.join(",", new java.util.TreeSet<>(starred)));
                changed.run();
            }
        });
    }

    @Override public Dimension getPreferredSize() { return new Dimension(WIDE, super.getPreferredSize().height); }
    @Override public Dimension getMinimumSize() { return getPreferredSize(); }

    /** The chosen key: ALL, FAVOURITES or a category's key. */
    String selected() { return selected; }

    /** Shows these entries: top ones (All, Favourites), a line, then the categories. A choice that is gone falls back to All. */
    void show(List<Entry> top, List<Entry> categories) {
        items.removeAll();
        boolean known = false;
        for (Entry e : top) { items.add(new Item(e)); known |= e.key().equals(selected); }
        JComponent line = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.EDGE);
                g.fillRect(4, getHeight() / 2, getWidth() - 8, 1);
            }
        };
        line.setPreferredSize(new Dimension(10, 13));
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 13));
        line.setAlignmentX(LEFT_ALIGNMENT);
        items.add(line);
        for (Entry e : categories) { items.add(new Item(e)); known |= e.key().equals(selected); }
        if (!known) selected = ALL;
        items.revalidate();
        items.repaint();
    }

    private void pick(String key) {
        selected = key;
        I18n.remember(setting + "Pick", key);
        items.repaint();
        picked.accept(key);
    }

    /** One line: the mark, the name and the count. */
    private final class Item extends JPanel {
        private final Entry entry;
        private boolean over;

        Item(Entry entry) {
            this.entry = entry;
            setOpaque(false);
            setAlignmentX(LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, ROW));
            setPreferredSize(new Dimension(10, ROW));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(entry.label() + ", " + entry.count());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) { pick(entry.key()); }
                @Override public void mouseEntered(MouseEvent e) { over = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { over = false; repaint(); }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean on = entry.key().equals(selected);
            if (on && Theme.SELECT_INK != null) { // Classic: the chosen line in the selection's dark blue
                g2.setColor(Theme.ACCENT_SEL);
                g2.fillRect(0, 1, getWidth(), getHeight() - 2);
            } else if (on || over) {
                g2.setColor(on ? Theme.CONTROL_HOVER : Theme.CONTROL);
                if (Theme.look().classic()) g2.fillRect(0, 1, getWidth(), getHeight() - 2);
                else g2.fillRoundRect(0, 1, getWidth(), getHeight() - 2, 8, 8);
            }
            Icon mark = on && Theme.SELECT_INK != null ? swatch(Theme.SELECT_INK) : entry.icon(); // white on Classic's dark blue
            mark.paintIcon(this, g2, 8, (getHeight() - mark.getIconHeight()) / 2);
            g2.setFont(on ? Theme.bold(13f) : Theme.text(13f));
            FontMetrics fm = g2.getFontMetrics();
            int base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
            String count = String.valueOf(entry.count());
            g2.setFont(Theme.mono(11f));
            int countW = g2.getFontMetrics().stringWidth(count);
            g2.setColor(Theme.ink(on, Theme.MUTED));
            g2.drawString(count, getWidth() - 8 - countW, base);
            g2.setFont(on ? Theme.bold(13f) : Theme.text(13f));
            g2.setColor(Theme.ink(on, Theme.TEXT));
            int room = getWidth() - 8 - countW - 8 - 28;
            String label = entry.label();
            while (label.length() > 1 && fm.stringWidth(label) > room) label = label.substring(0, label.length() - 2) + "…";
            g2.drawString(label, 28, base);
            g2.dispose();
        }
    }
}

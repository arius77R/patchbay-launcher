import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/**
 * Explore (Zacchino version, test only): the marketplace front from Zacchino's design (patchbay-launcher-design PR #1).
 * Heroes, Top charts and Highlights, drawn from explore.sample.json bundled in the jar; names, authors and descriptions
 * come from the launcher's own mod list. Typing in Search or opening an item goes to Browse, the existing list.
 */
final class Explore extends JPanel {
    /** What the page asks the launcher to do. */
    interface Actions {
        void results(String kind, String words);      // Search: Browse with these words
        void openMod(String id);                      // a mod: Browse, selected
        void open(String key);                        // a page, e.g. browse:devices, browse:themes, guide
        void url(String url);                         // a web page
    }

    private final Mods.Panel mods;
    private final Devices.Panel devices;
    private final Themes.Panel themes;
    private final Actions actions;
    private final JPanel body = new Column();
    private final Theme.HintField search = new Theme.HintField(PatchbayLauncher.t("Search mods, devices and themes"));
    private final JLabel updated = new JLabel();
    private String kind = "mods";
    /** One mod's numbers, counted from its release files on GitHub: downloads, first and newest file. */
    record Stat(String id, long downloads, Instant first, Instant last) { }
    private volatile Map<String, Stat> stats = Map.of();
    private volatile Instant counted;
    private volatile boolean counting;
    private final Timer redraw = new Timer(300, e -> rebuild());
    private final Timer typed = new Timer(250, e -> go());

    Explore(Mods.Panel mods, Devices.Panel devices, Themes.Panel themes, Actions actions) {
        super(new BorderLayout());
        this.mods = mods;
        this.devices = devices;
        this.themes = themes;
        this.actions = actions;
        setOpaque(false);
        redraw.setRepeats(false);
        typed.setRepeats(false);
        count();

        // the top: Search, Filters, when the list was made, Refresh
        search.setPreferredSize(new Dimension(520, 34));
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { typed.restart(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        JButton filters = Theme.button(PatchbayLauncher.t("Filters"), "secondary");
        filters.setIcon(new Glyph("down", 12, Theme.SOFT));
        filters.setHorizontalTextPosition(SwingConstants.LEFT);
        filters.setIconTextGap(6);
        filters.addActionListener(e -> filterMenu().show(filters, 0, filters.getHeight()));
        JButton refresh = Theme.button(PatchbayLauncher.t("Refresh"), "secondary");
        refresh.putClientProperty("small", true);
        refresh.addActionListener(e -> count());
        updated.setFont(Theme.text(12f));
        updated.setForeground(Theme.MUTED);
        JPanel left = new JPanel(new BorderLayout(10, 0));
        left.setOpaque(false);
        left.add(search, BorderLayout.CENTER);
        left.add(filters, BorderLayout.EAST);
        JPanel top = new JPanel(new BorderLayout(16, 0));
        top.setOpaque(false);
        top.setBorder(new EmptyBorder(14, 18, 14, 18));
        JPanel leftHolder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        leftHolder.setOpaque(false);
        leftHolder.add(left);
        top.add(leftHolder, BorderLayout.CENTER);
        top.add(Theme.row(8, updated, refresh), BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        body.setBorder(new EmptyBorder(0, 18, 18, 18));
        add(Theme.scrolling(body), BorderLayout.CENTER);
        mods.onChange(redraw::restart);
        devices.onListed(redraw::restart);
        themes.onListed(redraw::restart);
        rebuild();
    }

    /** Called when the tab is shown: the field is empty again and the list is drawn from what is known now. */
    void shown() {
        typed.stop();
        if (!search.getText().isEmpty()) search.setText("");
        rebuild();
    }

    private void go() {
        String words = search.getText().strip();
        if (words.isEmpty()) return;
        actions.results(kind, search.getText());
    }

    private JPopupMenu filterMenu() {
        JPopupMenu m = new JPopupMenu();
        ButtonGroup g = new ButtonGroup();
        for (String[] k : new String[][] { { "mods", "Mods" }, { "devices", "Devices" }, { "themes", "Themes" } }) {
            JRadioButtonMenuItem it = new JRadioButtonMenuItem(PatchbayLauncher.t(k[1]), kind.equals(k[0]));
            it.addActionListener(e -> { kind = k[0]; if (!search.getText().isBlank()) go(); });
            g.add(it);
            m.add(it);
        }
        return m;
    }

    // ---------- data ----------

    /**
     * Counts every mod's downloads, first and newest release file from the enabled mod sources' releases on GitHub
     * (the API itself: catalog.json leaves the download counts out), then draws the page again.
     */
    private void count() {
        if (counting) return;
        counting = true;
        updated.setText(PatchbayLauncher.t("Counting downloads…"));
        devices.preload();
        themes.shown();
        new Thread(() -> {
            Map<String, Stat> out = new java.util.HashMap<>();
            for (Sources.Source src : Sources.enabled(Sources.MODS)) {
                java.util.regex.Pattern files = Sources.glob(src.filter());
                for (int page = 1; page <= 3; page++) {
                    Object parsed;
                    try {
                        parsed = Mods.Json.parse(PatchbayLauncher.httpText("https://api.github.com/repos/" + src.repo() + "/releases?per_page=100&page=" + page, false));
                    } catch (IOException | RuntimeException e) { break; }
                    List<Object> releases = Mods.Json.array(parsed);
                    for (Object r : releases) {
                        Map<String, Object> release = Mods.Json.object(r);
                        if (Boolean.TRUE.equals(release.get("draft"))) continue;
                        for (Object a : Mods.Json.array(release.get("assets"))) {
                            Map<String, Object> asset = Mods.Json.object(a);
                            String name = Mods.Json.text(asset, "name"), at = Mods.Json.text(asset, "created_at");
                            if (name == null || at == null || (files != null && !files.matcher(name).matches())) continue;
                            java.util.regex.Matcher m = Mods.ASSET.matcher(name);
                            if (!m.matches()) continue;
                            Instant when;
                            try { when = Instant.parse(at); } catch (RuntimeException e) { continue; }
                            long dl = asset.get("download_count") instanceof Number n ? n.longValue() : 0;
                            out.merge(m.group(1), new Stat(m.group(1), dl, when, when), (x, y) -> new Stat(x.id(), x.downloads() + y.downloads(),
                                x.first().isBefore(y.first()) ? x.first() : y.first(), x.last().isAfter(y.last()) ? x.last() : y.last()));
                        }
                    }
                    if (releases.size() < 100) break;
                }
            }
            SwingUtilities.invokeLater(() -> {
                if (!out.isEmpty()) { stats = out; counted = Instant.now(); }
                counting = false;
                updated.setText(counted == null ? PatchbayLauncher.t("Couldn't reach GitHub") : PatchbayLauncher.t("Updated") + " " + ago(counted));
                updated.setToolTipText(PatchbayLauncher.t("Downloads and dates counted from the sources' releases on GitHub"));
                rebuild();
            });
        }, "explore-count").start();
    }

    private static String ago(Instant at) {
        long min = Math.max(0, Duration.between(at, Instant.now()).toMinutes());
        if (min < 1) return PatchbayLauncher.t("just now");
        if (min < 60) return min + " min ago";
        if (min < 48 * 60) return (min / 60) + " h ago";
        return (min / (24 * 60)) + " d ago";
    }

    /** The mods on the launcher's list, with their numbers, the given order; only those the list holds. */
    private List<Stat> ranked(java.util.Comparator<Stat> order) {
        return stats.values().stream().filter(t -> mods.brief(t.id()) != null).sorted(order).toList();
    }

    private static String count(long n) {
        if (n < 1000) return String.valueOf(n);
        String s = String.format(java.util.Locale.ROOT, "%.1f", n / 1000.0);
        return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + "k";
    }

    // ---------- the page ----------

    private void rebuild() {
        body.removeAll();
        // New: the mod whose first release file is the newest. Featured: the most downloaded mod updated in the last 30 days.
        Stat newest = ranked((a, b) -> b.first().compareTo(a.first())).stream().findFirst().orElse(null);
        Instant month = Instant.now().minus(Duration.ofDays(30));
        Stat featured = ranked((a, b) -> Long.compare(b.downloads(), a.downloads())).stream()
            .filter(t -> newest == null || !t.id().equals(newest.id())).filter(t -> t.last().isAfter(month)).findFirst()
            .orElse(ranked((a, b) -> Long.compare(b.downloads(), a.downloads())).stream().filter(t -> newest == null || !t.id().equals(newest.id())).findFirst().orElse(null));
        JPanel heroRow = new JPanel(new GridLayout(1, 2, 16, 0));
        heroRow.setOpaque(false);
        heroRow.add(hero(newest, "NEW", newest == null ? "" : PatchbayLauncher.t("Released") + " " + ago(newest.first()), "rings"));
        heroRow.add(hero(featured, "FEATURED", featured == null ? "" : count(featured.downloads()) + " " + PatchbayLauncher.t("downloads") + " · " + PatchbayLauncher.t("updated") + " " + ago(featured.last()), "waves"));
        add(heroRow, 0);

        add(caption("TOP CHARTS"), 22);
        JPanel tops = new JPanel(new GridLayout(1, 3, 16, 0));
        tops.setOpaque(false);
        tops.add(topMods());
        tops.add(deviceTypes());
        tops.add(recent());
        add(tops, 8);

        add(caption("HIGHLIGHTS"), 22);
        JPanel hl = new JPanel(new GridLayout(2, 2, 16, 16));
        hl.setOpaque(false);
        hl.add(themeOfMonth());
        hl.add(tutorial());
        hl.add(community());
        hl.add(wishlist());
        add(hl, 8);
        body.revalidate();
        body.repaint();
    }

    private void add(JComponent c, int gapAbove) {
        if (gapAbove > 0) body.add(Box.createVerticalStrut(gapAbove));
        c.setAlignmentX(LEFT_ALIGNMENT);
        body.add(c);
    }

    private static JLabel caption(String text) {
        JLabel l = Theme.label(text, Theme.medium(11f), Theme.MUTED);
        l.setBorder(new EmptyBorder(0, 0, 0, 0));
        return l;
    }

    // ---------- heroes ----------

    private JComponent hero(Stat t, String badge, String why, String style) {
        String id = t == null ? null : t.id();
        Mods.Panel.Brief b = id == null ? null : mods.brief(id);
        int seed = id == null ? 0 : Math.floorMod(id.hashCode(), 7);
        JPanel card = new Pattern(style, seed);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(16, 18, 16, 18));
        JLabel tag = new Pill(badge);
        JLabel reason = Theme.label(b == null ? PatchbayLauncher.t("Counting downloads…") : why, Theme.text(12f), Theme.MUTED);
        JPanel head = Theme.row(8, tag, reason);
        JLabel title = Theme.label(b == null ? "" : b.name(), Theme.bold(18f), Theme.STRONG);
        Clamp text = new Clamp(b == null ? "" : b.description(), Theme.text(12.5f), Theme.SOFT, 2);
        text.maxWidth = 430;
        JButton get = Theme.button(b != null && b.installed() ? PatchbayLauncher.t("Open") : "+ " + PatchbayLauncher.t("Get"), "primary");
        get.putClientProperty("small", true);
        get.addActionListener(e -> { if (id != null) actions.openMod(id); });
        String by = b == null ? "" : (b.author().isEmpty() ? "" : b.author() + " · ") + b.version();
        JPanel foot = Theme.row(12, get, Theme.label(by, Theme.mono(11.5f), Theme.MUTED));
        for (JComponent c : new JComponent[] { head, title, text, foot }) c.setAlignmentX(LEFT_ALIGNMENT);
        card.add(head);
        card.add(Box.createVerticalStrut(6));
        card.add(title);
        card.add(Box.createVerticalStrut(6));
        card.add(text);
        card.add(Box.createVerticalStrut(14));
        card.add(Box.createVerticalGlue());
        card.add(foot);
        card.setPreferredSize(new Dimension(300, 158));
        clickable(card, () -> { if (id != null) actions.openMod(id); });
        return card;
    }

    // ---------- top charts ----------

    private JComponent chart(Glyph icon, String title, String note, List<JComponent> rows, String more, Runnable seeAll) {
        Theme.Card card = new Theme.Card(new BorderLayout(), Theme.PANEL);
        card.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel t = Theme.label(title, Theme.bold(13f), Theme.STRONG);
        t.setIcon(icon);
        t.setIconTextGap(8);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(t, BorderLayout.WEST);
        head.add(Theme.label(note, Theme.text(12f), Theme.MUTED), BorderLayout.EAST);
        head.setBorder(new EmptyBorder(0, 0, 6, 0));
        card.add(head, BorderLayout.NORTH);
        JPanel list = new JPanel();
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        for (int i = 0; i < rows.size(); i++) {
            JComponent r = rows.get(i);
            r.setAlignmentX(LEFT_ALIGNMENT);
            if (i > 0) r.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.HAIR), r.getBorder()));
            list.add(r);
        }
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(list, BorderLayout.NORTH);
        card.add(holder, BorderLayout.CENTER);
        if (more != null) {
            JLabel link = link(more + " →", seeAll);
            link.setBorder(new EmptyBorder(10, 0, 0, 0));
            card.add(link, BorderLayout.SOUTH);
        }
        return card;
    }

    private JComponent rankRow(int rank, JComponent middle, JComponent right, Runnable open) {
        JPanel r = new HoverRow(new BorderLayout(10, 0));
        r.setBorder(new EmptyBorder(4, 2, 4, 2));
        JLabel n = Theme.label(String.valueOf(rank), Theme.mono(11f), Theme.DIM);
        n.setPreferredSize(new Dimension(14, 10));
        r.add(n, BorderLayout.WEST);
        r.add(middle, BorderLayout.CENTER);
        if (right != null) r.add(right, BorderLayout.EAST);
        if (open != null) clickable(r, open);
        return r;
    }

    private static JComponent twoLines(String first, Font f1, Color c1, String second, Font f2, Color c2) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JLabel a = Theme.label(first, f1, c1), b = Theme.label(second, f2, c2);
        a.setAlignmentX(LEFT_ALIGNMENT);
        b.setAlignmentX(LEFT_ALIGNMENT);
        a.setMinimumSize(new Dimension(10, a.getPreferredSize().height));
        p.add(a);
        if (second != null && !second.isEmpty()) p.add(b);
        return p;
    }

    private JComponent topMods() {
        List<JComponent> rows = new ArrayList<>();
        int i = 0;
        for (Stat t : ranked((a, b) -> Long.compare(b.downloads(), a.downloads())).stream().limit(5).toList()) {
            Mods.Panel.Brief b = mods.brief(t.id());
            JLabel dl = Theme.label(count(t.downloads()), Theme.mono(11.5f), Theme.MUTED);
            dl.setIcon(new Glyph("download", 13, Theme.MUTED));
            dl.setIconTextGap(6);
            String id = t.id();
            rows.add(rankRow(++i, twoLines(b.name(), Theme.text(13f), Theme.TEXT, b.category(), Theme.text(11f), Categories.colour(b.category())), dl,
                () -> actions.openMod(id)));
        }
        return chart(new Glyph("star", 14, Theme.ACCENT), PatchbayLauncher.t("Top 5 mods"), PatchbayLauncher.t("Downloads on GitHub"), rows,
            PatchbayLauncher.t("See all mods"), () -> actions.open("browse:mods"));
    }

    /** The devices on the list by type, with how many of each: the sources' files have no download counts. */
    private JComponent deviceTypes() {
        List<JComponent> rows = new ArrayList<>();
        int i = 0;
        for (Map.Entry<String, Integer> e : devices.typeCounts().stream().limit(5).toList()) {
            JLabel name = Theme.label(e.getKey(), Theme.text(13f), Theme.TEXT);
            name.setIcon(new Glyph(glyphOf(e.getKey()), 14, Theme.ACCENT));
            name.setIconTextGap(8);
            rows.add(rankRow(++i, name, Theme.label(String.valueOf(e.getValue()), Theme.mono(11.5f), Theme.MUTED), () -> actions.open("browse:devices")));
        }
        return chart(new Glyph("audio-fx", 14, Theme.ACCENT), PatchbayLauncher.t("Devices"), PatchbayLauncher.t("By type"), rows,
            PatchbayLauncher.t("See all devices"), () -> actions.open("browse:devices"));
    }

    private static String glyphOf(String type) {
        String t = type.toLowerCase(java.util.Locale.ROOT);
        return t.contains("modulator") ? "modulator" : t.contains("note") ? "note-fx" : "audio-fx";
    }

    private JComponent recent() {
        List<JComponent> rows = new ArrayList<>();
        int i = 0;
        for (Stat t : ranked((a, b) -> b.last().compareTo(a.last())).stream().limit(10).toList()) {
            JLabel name = Theme.label(mods.brief(t.id()).name(), Theme.text(13f), Theme.TEXT);
            name.setMinimumSize(new Dimension(10, 10));
            String id = t.id();
            JComponent row = rankRow(++i, name, Theme.label(ago(t.last()), Theme.mono(11.5f), Theme.MUTED), () -> actions.openMod(id));
            row.setBorder(new EmptyBorder(3, 2, 3, 2));
            rows.add(row);
        }
        return chart(new Glyph("clock", 14, Theme.ACCENT), PatchbayLauncher.t("Recently updated"), "Top 10", rows, null, null);
    }

    // ---------- highlights ----------

    private Theme.Card highlight(JComponent picture, String caption, String title, String text, JComponent action) {
        Theme.Card card = new Theme.Card(new BorderLayout(16, 0), Theme.PANEL);
        card.setBorder(new EmptyBorder(16, 16, 16, 16));
        JPanel left = new JPanel(new GridBagLayout());
        left.setOpaque(false);
        left.add(picture);
        card.add(left, BorderLayout.WEST);
        JPanel col = new JPanel();
        col.setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        JComponent[] parts = { caption(caption), Theme.label(title, Theme.bold(13f), Theme.STRONG), new Clamp(text, Theme.text(12f), Theme.SOFT, 2) };
        for (JComponent p : parts) { p.setAlignmentX(LEFT_ALIGNMENT); col.add(p); col.add(Box.createVerticalStrut(3)); }
        col.add(Box.createVerticalStrut(6));
        JPanel a = Theme.row(0, action);
        a.setAlignmentX(LEFT_ALIGNMENT);
        col.add(a);
        JPanel mid = new JPanel(new GridBagLayout());
        mid.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        mid.add(col, c);
        card.add(mid, BorderLayout.CENTER);
        return card;
    }

    private JButton small(String text, String kind, Runnable r) {
        JButton b = Theme.button(text, kind);
        b.putClientProperty("small", true);
        b.addActionListener(e -> r.run());
        return b;
    }

    /** A theme from the sources that changes each month (the list in order); no source has a ranking for themes. */
    private JComponent themeOfMonth() {
        List<String[]> all = themes.named();
        String[] t = all.isEmpty() ? null : all.get(java.time.LocalDate.now().getMonthValue() % all.size());
        int seed = t == null ? 0 : Math.floorMod(t[0].hashCode(), 7);
        JComponent strip = new JComponent() {
            { setPreferredSize(new Dimension(104, 74)); }
            @Override protected void paintComponent(Graphics g) {
                int n = 5, w = getWidth() / n;
                for (int i = 0; i < n; i++) {
                    g.setColor(Theme.categoryColour(seed + i));
                    g.fillRect(i * w, 0, i == n - 1 ? getWidth() - i * w : w, getHeight());
                }
                g.setColor(Theme.EDGE);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
        };
        return highlight(strip, "THEME OF THE MONTH", t == null ? PatchbayLauncher.t("Loading themes…") : t[0],
            t == null ? "" : "by " + Theme.owner(t[1]), small(PatchbayLauncher.t("View theme"), "secondary", () -> actions.open("browse:themes")));
    }

    private JComponent iconBox(String glyph) {
        JComponent box = new JComponent() {
            { setPreferredSize(new Dimension(52, 52)); }
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.WELL);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.setColor(Theme.EDGE);
                Theme.roundRect(g2, 0, 0, getWidth() - 2, getHeight() - 2, 8);
                new Glyph(glyph, 20, Theme.ACCENT).paintIcon(this, g2, (getWidth() - 20) / 2, (getHeight() - 20) / 2);
                g2.dispose();
            }
        };
        return box;
    }

    private JComponent tutorial() {
        return highlight(iconBox("book"), "TUTORIAL", PatchbayLauncher.t("Getting started"),
            PatchbayLauncher.t("Install mods, devices and themes, and start Bitwig with them, step by step."),
            small(PatchbayLauncher.t("Read the guide") + " ↗", "secondary", () -> actions.open("guide")));
    }

    private JComponent community() {
        return highlight(iconBox("chat"), "COMMUNITY", PatchbayLauncher.t("Bitwig Discord"),
            PatchbayLauncher.t("Ask questions, share mods and get help from other users."),
            small(PatchbayLauncher.t("Open Discord") + " ↗", "primary", () -> actions.url(PatchbayLauncher.DISCORD)));
    }

    private JComponent wishlist() {
        return highlight(iconBox("heart"), "WISHLIST", PatchbayLauncher.t("Ideas for new mods"),
            PatchbayLauncher.t("See and vote on what people ask for on bitwish.top."),
            small(PatchbayLauncher.t("Open wishlist") + " ↗", "secondary", () -> actions.url("https://bitwish.top/top")));
    }

    // ---------- small parts ----------

    private static JLabel link(String text, Runnable r) {
        JLabel l = Theme.label(text, Theme.text(12.5f), Theme.ACCENT_TEXT);
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (r != null) r.run(); }
        });
        return l;
    }

    /** Hover lights the row or card up a little; a click opens it. */
    private static void clickable(JComponent c, Runnable r) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { r.run(); }
            @Override public void mouseEntered(MouseEvent e) { c.putClientProperty("hover", true); c.repaint(); }
            @Override public void mouseExited(MouseEvent e) {
                if (c.contains(e.getPoint())) return;
                c.putClientProperty("hover", false);
                c.repaint();
            }
        });
    }

    /** The column the sections stack in: as wide as the view, as tall as its parts. */
    private static final class Column extends JPanel implements Scrollable {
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

    /** A row that lights up softly under the pointer. */
    private static final class HoverRow extends JPanel {
        HoverRow(LayoutManager l) { super(l); setOpaque(false); }
        @Override protected void paintComponent(Graphics g) {
            if (Boolean.TRUE.equals(getClientProperty("hover"))) {
                g.setColor(Theme.CONTROL_HOVER);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
            super.paintComponent(g);
        }
    }

    /** NEW / FEATURED: words on the accent. */
    private static final class Pill extends JLabel {
        Pill(String text) {
            super(text);
            setFont(Theme.bold(10.5f));
            setForeground(Theme.ACCENT_INK);
            setBorder(new EmptyBorder(2, 7, 2, 7));
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.ACCENT);
            if (Theme.look().classic()) g2.fillRect(0, 0, getWidth(), getHeight());
            else g2.fillRoundRect(0, 0, getWidth(), getHeight(), 4, 4);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Text broken into lines, at most so many, the last one ending in … when there is more. */
    private static final class Clamp extends JComponent {
        private final String text;
        private final int lines;
        /** Hero text stays off the pattern at the right. */
        int maxWidth = Integer.MAX_VALUE;
        Clamp(String text, Font font, Color colour, int lines) {
            this.text = text == null ? "" : text.strip();
            this.lines = lines;
            setFont(font);
            setForeground(colour);
        }
        @Override public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            return new Dimension(200, fm.getHeight() * lines);
        }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(getFont());
            g2.setColor(getForeground());
            FontMetrics fm = g2.getFontMetrics();
            String[] words = text.split("\\s+");
            int w = Math.min(getWidth(), maxWidth), y = fm.getAscent(), line = 0, i = 0;
            while (i < words.length && line < lines) {
                StringBuilder b = new StringBuilder(words[i++]);
                while (i < words.length && fm.stringWidth(b + " " + words[i]) <= w) b.append(' ').append(words[i++]);
                String s = b.toString();
                if (line == lines - 1 && i < words.length) {
                    while (!s.isEmpty() && fm.stringWidth(s + "…") > w) s = s.substring(0, s.length() - 1);
                    s = s.stripTrailing() + "…";
                }
                g2.drawString(s, 0, y);
                y += fm.getHeight();
                line++;
            }
            g2.dispose();
        }
    }

    /** A hero card: the look's panel colour with a pattern drawn from the category colours at the right. */
    private static final class Pattern extends JPanel {
        private final String style;
        private final int seed;
        Pattern(String style, int seed) {
            this.style = style;
            this.seed = seed;
            setOpaque(false);
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            boolean classic = Theme.look().classic();
            g2.setColor(Theme.PANEL);
            if (classic) g2.fillRect(0, 0, w, h); else g2.fillRoundRect(0, 0, w, h, 8, 8);
            Shape clip = classic ? new Rectangle(0, 0, w, h) : new java.awt.geom.RoundRectangle2D.Float(0, 0, w, h, 8, 8);
            g2.clip(clip);
            g2.setStroke(new BasicStroke(1.8f));
            if (style.equals("waves")) {
                for (int k = 0; k < 8; k++) {
                    g2.setColor(alpha(Theme.categoryColour(seed + k), 150));
                    Path2D p = new Path2D.Float();
                    int base = 10 + k * (h - 20) / 8;
                    for (int x = (int) (w * 0.42); x <= w; x += 4) {
                        double y = base + Math.sin((x + seed * 31 + k * 22) / 46.0) * 9;
                        if (x == (int) (w * 0.42)) p.moveTo(x, y); else p.lineTo(x, y);
                    }
                    g2.draw(p);
                }
            } else {
                int cx = (int) (w * 0.74), cy = h / 2 - 14;
                for (int k = 0; k < 8; k++) {
                    int r = 18 + k * 16;
                    g2.setColor(alpha(Theme.categoryColour(seed + k), 150));
                    g2.drawOval(cx - r, cy - r, r * 2, r * 2);
                }
            }
            // a fade from the left keeps the words readable over the pattern
            g2.setPaint(new GradientPaint(0, 0, Theme.PANEL, (float) (w * 0.62), 0, alpha(Theme.PANEL, 0)));
            g2.fillRect(0, 0, w, h);
            g2.setClip(null);
            if (classic) ClassicLook.edge(g2, 0, 0, w, h, false);
            else {
                g2.setColor(Boolean.TRUE.equals(getClientProperty("hover")) ? Theme.ACCENT : Theme.EDGE);
                Theme.roundRect(g2, 0, 0, w - 1, h - 1, 8);
            }
            g2.dispose();
        }
        private static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
    }

    /** Small line icons drawn in a colour: star, rise, clock, download, heart, book, chat and the device types. */
    static final class Glyph implements Icon {
        private final String kind;
        private final int size;
        private final Color colour;
        Glyph(String kind, int size, Color colour) { this.kind = kind; this.size = size; this.colour = colour; }
        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            g2.scale(size / 24.0, size / 24.0);
            g2.setColor(colour);
            g2.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D p = new Path2D.Float();
            switch (kind) {
                case "star" -> {
                    for (int i = 0; i < 10; i++) {
                        double a = -Math.PI / 2 + i * Math.PI / 5, r = i % 2 == 0 ? 9.5 : 4.2;
                        double px = 12 + Math.cos(a) * r, py = 12.5 + Math.sin(a) * r;
                        if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
                    }
                    p.closePath();
                }
                case "rise" -> { p.moveTo(5, 4); p.lineTo(19, 4); p.moveTo(12, 20); p.lineTo(12, 8); p.moveTo(7, 13); p.lineTo(12, 8); p.lineTo(17, 13); }
                case "download" -> { p.moveTo(12, 4); p.lineTo(12, 15); p.moveTo(7, 10); p.lineTo(12, 15); p.lineTo(17, 10); p.moveTo(5, 20); p.lineTo(19, 20); }
                case "clock" -> { p.append(new java.awt.geom.Ellipse2D.Float(3, 3, 18, 18), false); p.moveTo(12, 7); p.lineTo(12, 12); p.lineTo(15.5, 14); }
                case "heart" -> {
                    p.moveTo(12, 20);
                    p.curveTo(4, 14, 2, 9, 6, 5.5);
                    p.curveTo(9, 3.5, 11.5, 5.5, 12, 7.5);
                    p.curveTo(12.5, 5.5, 15, 3.5, 18, 5.5);
                    p.curveTo(22, 9, 20, 14, 12, 20);
                }
                case "book" -> { p.moveTo(12, 6.5); p.curveTo(9, 4.5, 6, 4.5, 3, 5.5); p.lineTo(3, 19); p.curveTo(6, 18, 9, 18, 12, 20); p.curveTo(15, 18, 18, 18, 21, 19);
                    p.lineTo(21, 5.5); p.curveTo(18, 4.5, 15, 4.5, 12, 6.5); p.lineTo(12, 20); }
                case "chat" -> { p.moveTo(4, 5); p.lineTo(20, 5); p.lineTo(20, 16); p.lineTo(10, 16); p.lineTo(6, 20); p.lineTo(6, 16); p.lineTo(4, 16); p.closePath();
                    p.moveTo(8, 10.5); p.lineTo(16, 10.5); }
                case "modulator" -> { p.moveTo(3, 12); p.curveTo(6, 3, 9, 3, 12, 12); p.curveTo(15, 21, 18, 21, 21, 12); }
                case "note-fx" -> { p.append(new java.awt.geom.Ellipse2D.Float(4, 14, 6, 6), false); p.moveTo(10, 17); p.lineTo(10, 5); p.lineTo(17, 8); p.moveTo(17, 12); p.lineTo(21, 12); p.moveTo(19, 10); p.lineTo(19, 14); }
                case "audio-fx" -> { p.moveTo(4, 9); p.lineTo(4, 15); p.moveTo(20, 9); p.lineTo(20, 15); p.append(new java.awt.geom.Rectangle2D.Float(8, 6, 8, 12), false); }
                case "down" -> { p.moveTo(6, 9); p.lineTo(12, 15); p.lineTo(18, 9); }
                default -> p.append(new java.awt.geom.Ellipse2D.Float(7, 7, 10, 10), false);
            }
            g2.draw(p);
            g2.dispose();
        }
    }

}

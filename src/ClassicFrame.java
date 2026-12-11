import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicRootPaneUI;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.beans.PropertyChangeEvent;

/**
 * The window frame of the Classic look on Windows and Linux: the title bar, its three buttons and the raised frame,
 * drawn in the theme instead of the system's. It is Swing's own "decorated by the look and feel" way of doing it
 * (a RootPaneUI), so the launcher's window and every dialog get the same frame. macOS keeps its traffic lights and
 * gets {@link #strip} behind them instead.
 */
public final class ClassicFrame extends BasicRootPaneUI {
    static final int TITLE_HEIGHT = 26, BORDER = 4, CORNER = 16;

    private JRootPane root;
    private TitleBar title;
    private LayoutManager before;
    private MouseAdapter resizer;
    private JComponent overlay;
    private Component previousGlass;

    public static ComponentUI createUI(JComponent c) { return new ClassicFrame(); }

    @Override public void installUI(JComponent c) {
        super.installUI(c);
        root = (JRootPane) c;
        if (root.getWindowDecorationStyle() != JRootPane.NONE) decorate();
    }

    @Override public void uninstallUI(JComponent c) {
        undecorate();
        super.uninstallUI(c);
        root = null;
    }

    @Override public void propertyChange(PropertyChangeEvent e) {
        super.propertyChange(e);
        if (!"windowDecorationStyle".equals(e.getPropertyName()) || root == null) return;
        undecorate();
        if (root.getWindowDecorationStyle() != JRootPane.NONE) decorate();
        root.revalidate();
        root.repaint();
    }

    private void decorate() {
        title = new TitleBar(root);
        before = root.getLayout();
        root.setLayout(new Layout());
        root.getLayeredPane().add(title, JLayeredPane.FRAME_CONTENT_LAYER);
        root.setBorder(new Edges());
        overlay = new JComponent() { // the window effects over the body; the pointer passes through
            @Override protected void paintComponent(Graphics g) {
                Insets i = root.getInsets();
                int top = title == null ? 0 : title.getHeight();
                ClassicLook.windowOverlay(g.create(i.left, Math.max(i.top, top), Math.max(0, getWidth() - i.left - i.right),
                    Math.max(0, getHeight() - Math.max(i.top, top) - i.bottom)),
                    Math.max(0, getWidth() - i.left - i.right), Math.max(0, getHeight() - Math.max(i.top, top) - i.bottom));
            }
            @Override public boolean contains(int x, int y) { return false; }
        };
        overlay.setOpaque(false);
        previousGlass = root.getGlassPane();
        root.setGlassPane(overlay);
        overlay.setVisible(true);
        resizer = new Resizer();
        root.addMouseListener(resizer);
        root.addMouseMotionListener(resizer);
    }

    private void undecorate() {
        if (title == null) return;
        root.getLayeredPane().remove(title);
        root.setLayout(before);
        root.setBorder(null);
        if (previousGlass != null) root.setGlassPane(previousGlass);
        root.removeMouseListener(resizer);
        root.removeMouseMotionListener(resizer);
        root.setCursor(null);
        title = null;
    }

    /** The part of the screen the window is on that is free of the taskbar or panels. */
    static Rectangle usable(GraphicsConfiguration gc) {
        Rectangle r = gc.getBounds();
        Insets i = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(r.x + i.left, r.y + i.top, r.width - i.left - i.right, r.height - i.top - i.bottom);
    }

    /** An undecorated window maximizes over the taskbar unless told where to stop. Linux's window managers know already. */
    static void fit(Frame frame) {
        if (!Platform.WINDOWS || !frame.isUndecorated()) return;
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc == null) return;
        Insets i = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        Rectangle r = gc.getBounds(); // Windows takes the place relative to the screen it maximizes on
        frame.setMaximizedBounds(new Rectangle(i.left, i.top, r.width - i.left - i.right, r.height - i.top - i.bottom));
    }

    private static boolean maximized(Window w) {
        return w instanceof Frame f && (f.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
    }

    private static boolean resizable(Window w) {
        return w instanceof Frame f ? f.isResizable() : w instanceof Dialog d && d.isResizable();
    }

    private final class Layout implements LayoutManager {
        @Override public void addLayoutComponent(String name, Component c) { }
        @Override public void removeLayoutComponent(Component c) { }

        private Dimension size(Dimension content, Dimension menu) {
            Insets i = root.getInsets();
            int w = Math.max(Math.max(content.width, menu.width), title.getPreferredSize().width);
            return new Dimension(w + i.left + i.right, content.height + menu.height + TITLE_HEIGHT + i.top + i.bottom);
        }

        @Override public Dimension preferredLayoutSize(Container c) {
            JMenuBar menu = root.getJMenuBar();
            return size(root.getContentPane().getPreferredSize(), menu == null ? new Dimension() : menu.getPreferredSize());
        }

        @Override public Dimension minimumLayoutSize(Container c) {
            JMenuBar menu = root.getJMenuBar();
            return size(root.getContentPane().getMinimumSize(), menu == null ? new Dimension() : menu.getMinimumSize());
        }

        @Override public void layoutContainer(Container c) {
            Insets i = root.getInsets();
            int w = root.getWidth() - i.left - i.right, h = root.getHeight() - i.top - i.bottom;
            root.getLayeredPane().setBounds(i.left, i.top, w, h);
            root.getGlassPane().setBounds(i.left, i.top, w, h);
            title.setBounds(0, 0, w, TITLE_HEIGHT);
            int y = TITLE_HEIGHT;
            JMenuBar menu = root.getJMenuBar();
            if (menu != null) {
                int mh = menu.getPreferredSize().height;
                menu.setBounds(0, y, w, mh);
                y += mh;
            }
            root.getContentPane().setBounds(0, y, w, h - y);
        }
    }

    /** The raised frame: the face with its edge in bevel; in gel and glass a band of the title's colour with an outline. */
    private static final class Edges extends AbstractBorder {
        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) {
            Window window = SwingUtilities.getWindowAncestor(c);
            if (maximized(window)) return;
            Graphics g2 = g.create();
            Shape clip = g2.getClip();
            java.awt.geom.Area ring = new java.awt.geom.Area(new Rectangle(x, y, w, h));
            ring.subtract(new java.awt.geom.Area(new Rectangle(x + BORDER, y + BORDER, w - 2 * BORDER, h - 2 * BORDER)));
            ((Graphics2D) g2).clip(ring);
            boolean active = window == null || window.isActive();
            if (ClassicLook.bevel()) g2.setColor(ClassicLook.c("face"));
            else g2.setColor(active ? ClassicLook.c("title2") : ClassicLook.faded(ClassicLook.c("title2")));
            g2.fillRect(x, y, w, h);
            g2.setClip(clip);
            ClassicLook.edge(g2, x, y, w, h, false);
            g2.dispose();
        }

        @Override public Insets getBorderInsets(Component c) { return getBorderInsets(c, new Insets(0, 0, 0, 0)); }

        @Override public Insets getBorderInsets(Component c, Insets i) {
            int b = maximized(SwingUtilities.getWindowAncestor(c)) ? 0 : BORDER;
            i.set(b, b, b, b);
            return i;
        }
    }

    /** Dragging the frame's edges and corners. */
    private final class Resizer extends MouseAdapter {
        private int zone;
        private Point from;
        private Rectangle start;

        private int zone(MouseEvent e) {
            Window w = SwingUtilities.getWindowAncestor(root);
            if (w == null || maximized(w) || !resizable(w)) return Cursor.DEFAULT_CURSOR;
            int x = e.getX(), y = e.getY(), width = root.getWidth(), height = root.getHeight();
            boolean left = x < BORDER, right = x >= width - BORDER, top = y < BORDER, bottom = y >= height - BORDER;
            if (!(left || right || top || bottom)) return Cursor.DEFAULT_CURSOR;
            boolean nearLeft = x < CORNER, nearRight = x >= width - CORNER, nearTop = y < CORNER, nearBottom = y >= height - CORNER;
            if (nearTop && nearLeft) return Cursor.NW_RESIZE_CURSOR;
            if (nearTop && nearRight) return Cursor.NE_RESIZE_CURSOR;
            if (nearBottom && nearLeft) return Cursor.SW_RESIZE_CURSOR;
            if (nearBottom && nearRight) return Cursor.SE_RESIZE_CURSOR;
            return left ? Cursor.W_RESIZE_CURSOR : right ? Cursor.E_RESIZE_CURSOR : top ? Cursor.N_RESIZE_CURSOR : Cursor.S_RESIZE_CURSOR;
        }

        private void show(int cursor) {
            root.setCursor(cursor == Cursor.DEFAULT_CURSOR ? null : Cursor.getPredefinedCursor(cursor));
        }

        @Override public void mouseMoved(MouseEvent e) { show(zone(e)); }
        @Override public void mouseExited(MouseEvent e) { if (from == null) show(Cursor.DEFAULT_CURSOR); }

        @Override public void mousePressed(MouseEvent e) {
            zone = SwingUtilities.isLeftMouseButton(e) ? zone(e) : Cursor.DEFAULT_CURSOR;
            if (zone == Cursor.DEFAULT_CURSOR) return;
            from = e.getLocationOnScreen();
            start = SwingUtilities.getWindowAncestor(root).getBounds();
        }

        @Override public void mouseReleased(MouseEvent e) { from = null; }

        @Override public void mouseDragged(MouseEvent e) {
            if (from == null) return;
            Window w = SwingUtilities.getWindowAncestor(root);
            Dimension min = w.getMinimumSize();
            int dx = e.getXOnScreen() - from.x, dy = e.getYOnScreen() - from.y;
            Rectangle r = new Rectangle(start);
            boolean west = zone == Cursor.W_RESIZE_CURSOR || zone == Cursor.NW_RESIZE_CURSOR || zone == Cursor.SW_RESIZE_CURSOR;
            boolean east = zone == Cursor.E_RESIZE_CURSOR || zone == Cursor.NE_RESIZE_CURSOR || zone == Cursor.SE_RESIZE_CURSOR;
            boolean north = zone == Cursor.N_RESIZE_CURSOR || zone == Cursor.NW_RESIZE_CURSOR || zone == Cursor.NE_RESIZE_CURSOR;
            boolean south = zone == Cursor.S_RESIZE_CURSOR || zone == Cursor.SW_RESIZE_CURSOR || zone == Cursor.SE_RESIZE_CURSOR;
            if (east) r.width = Math.max(min.width, start.width + dx);
            if (south) r.height = Math.max(min.height, start.height + dy);
            if (west) { r.width = Math.max(min.width, start.width - dx); r.x = start.x + start.width - r.width; }
            if (north) { r.height = Math.max(min.height, start.height - dy); r.y = start.y + start.height - r.height; }
            w.setBounds(r);
            w.validate();
        }
    }

    private enum Key { MINIMIZE, MAXIMIZE, CLOSE }

    /** The title bar: icon, title, and the window's buttons (only Close on a dialog). */
    private static final class TitleBar extends JPanel {
        private final JRootPane root;
        private final JButton minimize = key(Key.MINIMIZE, "Minimize"), maximize = key(Key.MAXIMIZE, "Maximize"), close = key(Key.CLOSE, "Close");
        private Window window;
        private Point grab;
        private final WindowAdapter watcher = new WindowAdapter() {
            @Override public void windowActivated(WindowEvent e) { root.repaint(); }
            @Override public void windowDeactivated(WindowEvent e) { root.repaint(); }
            @Override public void windowStateChanged(WindowEvent e) { root.revalidate(); root.repaint(); }
        };
        private final java.beans.PropertyChangeListener renamed = e -> repaint();

        TitleBar(JRootPane root) {
            super(null);
            this.root = root;
            setOpaque(true);
            add(minimize);
            add(maximize);
            add(close);
            minimize.addActionListener(e -> { if (window instanceof Frame f) f.setExtendedState(f.getExtendedState() | Frame.ICONIFIED); });
            maximize.addActionListener(e -> toggle());
            close.addActionListener(e -> { if (window != null) window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)); });
            MouseAdapter drag = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    grab = SwingUtilities.isLeftMouseButton(e) && window != null
                        ? new Point(e.getXOnScreen() - window.getX(), e.getYOnScreen() - window.getY()) : null;
                }
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) toggle();
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (grab == null) return;
                    if (maximized(window)) { // pulled off the top: back to its size, still under the pointer
                        double share = grab.x / (double) window.getWidth();
                        ((Frame) window).setExtendedState(Frame.NORMAL);
                        grab = new Point((int) (window.getWidth() * share), grab.y);
                    }
                    window.setLocation(e.getXOnScreen() - grab.x, e.getYOnScreen() - grab.y);
                }
                @Override public void mouseReleased(MouseEvent e) { // dropped at the top of the screen: maximized
                    if (grab != null && e.getClickCount() == 1 && window != null && !maximized(window)
                        && e.getYOnScreen() <= window.getGraphicsConfiguration().getBounds().y && e.getY() != grab.y) toggle();
                    grab = null;
                }
            };
            addMouseListener(drag);
            addMouseMotionListener(drag);
        }

        private void toggle() {
            if (!(window instanceof Frame f) || !f.isResizable()) return;
            if (maximized(f)) f.setExtendedState(Frame.NORMAL);
            else {
                fit(f);
                f.setExtendedState(Frame.MAXIMIZED_BOTH);
            }
        }

        @Override public void addNotify() {
            super.addNotify();
            window = SwingUtilities.getWindowAncestor(this);
            if (window == null) return;
            window.addWindowListener(watcher);
            window.addWindowStateListener(watcher);
            window.addPropertyChangeListener("title", renamed);
            minimize.setVisible(window instanceof Frame);
            maximize.setVisible(window instanceof Frame f && f.isResizable());
        }

        @Override public void removeNotify() {
            if (window != null) {
                window.removeWindowListener(watcher);
                window.removeWindowStateListener(watcher);
                window.removePropertyChangeListener("title", renamed);
            }
            super.removeNotify();
        }

        @Override public Dimension getPreferredSize() { return new Dimension(160, TITLE_HEIGHT); }

        @Override public void doLayout() {
            int size = TITLE_HEIGHT - 8, x = getWidth() - 4;
            for (JButton b : new JButton[] { close, maximize, minimize }) {
                if (!b.isVisible()) continue;
                x -= size + 2;
                b.setBounds(x, 4, size + 2, size);
                x -= b == close ? 4 : 2;
            }
        }

        @Override protected void paintComponent(Graphics g) {
            boolean active = window == null || window.isActive();
            ClassicLook.titleBar(g, 0, 0, getWidth(), getHeight(), active);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int x = 6;
            if (window instanceof Frame f && f.getIconImage() != null) {
                g2.drawImage(f.getIconImage(), x, (getHeight() - 16) / 2, 16, 16, null);
                x += 22;
            }
            String text = window instanceof Frame f ? f.getTitle() : window instanceof Dialog d ? d.getTitle() : "";
            if (text != null) {
                int right = (minimize.isVisible() ? minimize : maximize.isVisible() ? maximize : close).getX() - 6;
                g2.clipRect(x, 0, Math.max(0, right - x), getHeight());
                g2.setFont(Theme.bold(13f));
                g2.setColor(ClassicLook.c("titleText"));
                FontMetrics m = g2.getFontMetrics();
                g2.drawString(text, x, (getHeight() - m.getHeight()) / 2 + m.getAscent());
            }
            g2.dispose();
        }

        private static JButton key(Key key, String name) {
            JButton b = new JButton() {
                @Override public void updateUI() { setUI(new javax.swing.plaf.basic.BasicButtonUI()); }
                @Override protected void paintComponent(Graphics g) { paintKey((Graphics2D) g, this, key); }
            };
            b.getAccessibleContext().setAccessibleName(PatchbayLauncher.t(name));
            b.setToolTipText(PatchbayLauncher.t(name));
            b.setBorderPainted(false);
            b.setFocusable(false);
            b.setRolloverEnabled(true);
            return b;
        }

        private static void paintKey(Graphics2D g, JButton b, Key key) {
            int w = b.getWidth(), h = b.getHeight();
            boolean down = b.getModel().isArmed() && b.getModel().isPressed(), over = b.getModel().isRollover();
            Graphics2D g2 = (Graphics2D) g.create();
            Color ink;
            if (ClassicLook.bevel()) {
                ClassicLook.raised(g2, 0, 0, w, h, down, over);
                ink = ClassicLook.c("text");
            } else {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color base = ClassicLook.c(key == Key.CLOSE ? "closeButton" : "titleButton");
                if (down) base = ClassicLook.darker(base, .2f);
                else if (over) base = ClassicLook.brighter(base, .2f);
                g2.setPaint(new GradientPaint(0, 0, ClassicLook.brighter(base, .25f), 0, h, base));
                g2.fillRoundRect(0, 0, w, h, 6, 6);
                g2.setColor(new Color(255, 255, 255, 204));
                g2.draw(new RoundRectangle2D.Float(.5f, .5f, w - 1, h - 1, 6, 6));
                // light glass's minimize and maximize are pale: black marks there
                ink = key != Key.CLOSE && ClassicLook.pal.style == ClassicLook.Style.GLASS && !ClassicLook.pal.dark ? Color.BLACK : Color.WHITE;
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            }
            g2.setColor(ink);
            int cx = w / 2 + (down ? 1 : 0), cy = h / 2 + (down ? 1 : 0);
            switch (key) {
                case MINIMIZE -> g2.fillRect(cx - 4, cy + 3, 7, 2);
                case MAXIMIZE -> {
                    if (maximized(SwingUtilities.getWindowAncestor(b))) { // restore: two small windows
                        g2.drawRect(cx - 2, cy - 5, 6, 5);
                        g2.drawRect(cx - 5, cy - 2, 6, 6);
                        g2.fillRect(cx - 5, cy - 2, 7, 2);
                    } else {
                        g2.drawRect(cx - 5, cy - 4, 9, 8);
                        g2.fillRect(cx - 5, cy - 4, 10, 2);
                    }
                }
                case CLOSE -> {
                    for (int i = 0; i < 8; i++) {
                        g2.fillRect(cx - 4 + i, cy - 4 + i, 2, 1);
                        g2.fillRect(cx + 3 - i, cy - 4 + i, 2, 1);
                    }
                }
            }
            g2.dispose();
        }
    }

    /** macOS: the title colours behind the traffic lights, which stay the system's own. */
    static JComponent strip(JFrame frame) {
        JPanel strip = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                boolean active = frame.isActive();
                ClassicLook.titleBar(g, 0, 0, getWidth(), getHeight(), active);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(Theme.bold(13f));
                g2.setColor(ClassicLook.c("titleText"));
                FontMetrics m = g2.getFontMetrics();
                g2.drawString(frame.getTitle(), Math.max(80, (getWidth() - m.stringWidth(frame.getTitle())) / 2),
                    (getHeight() - m.getHeight()) / 2 + m.getAscent());
                g2.dispose();
            }
        };
        strip.setPreferredSize(new Dimension(0, 28));
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowActivated(WindowEvent e) { strip.repaint(); }
            @Override public void windowDeactivated(WindowEvent e) { strip.repaint(); }
        });
        return strip;
    }
}

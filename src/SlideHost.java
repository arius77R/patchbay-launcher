import javax.swing.*;
import java.awt.*;

/**
 * The launcher's pages with the Patchbay panel over them: the panel slides in from the right edge and back out
 * (220 ms, easing out). The bars above and below stay where they are.
 */
final class SlideHost extends JPanel {
    private final JComponent base, panel;
    /** Where the panel's left edge is, as a share of the width: 0 in view, 1 out at the right. */
    private double offset = 1;
    private Timer running;

    SlideHost(JComponent base, JComponent panel) {
        super(null);
        this.base = base;
        this.panel = panel;
        setOpaque(false);
        add(panel); // first: drawn over the pages
        add(base);
        panel.setVisible(false);
    }

    @Override public void doLayout() {
        int w = getWidth(), h = getHeight();
        base.setBounds(0, 0, w, h);
        panel.setBounds((int) Math.round(offset * w), 0, w, h);
    }

    @Override public Dimension getPreferredSize() { return base.getPreferredSize(); }
    @Override public Dimension getMinimumSize() { return base.getMinimumSize(); }

    /** Slides the panel in (or out); done runs once it is there. With animations off (or no width yet) it jumps. */
    void slide(boolean in, Runnable done) {
        if (running != null) running.stop();
        double from = offset, to = in ? 0 : 1;
        if (from == to || getWidth() == 0 || Boolean.getBoolean("launcher.noAnimation")) { jump(in); if (done != null) done.run(); return; }
        long t0 = System.nanoTime();
        panel.setVisible(true);
        base.setVisible(true);
        running = new Timer(15, null);
        running.addActionListener(e -> {
            double p = Math.min(1, (System.nanoTime() - t0) / 220e6), ease = 1 - Math.pow(1 - p, 3);
            offset = from + (to - from) * ease;
            doLayout();
            repaint();
            if (p >= 1) {
                ((Timer) e.getSource()).stop();
                running = null;
                jump(in);
                if (done != null) done.run();
            }
        });
        running.start();
    }

    /** Shows or hides the panel at once (a tab picked in the top bar while it is in view). */
    void jump(boolean in) {
        if (running != null) { running.stop(); running = null; }
        offset = in ? 0 : 1;
        panel.setVisible(in);
        base.setVisible(!in);
        doLayout();
        revalidate();
        repaint();
    }
}

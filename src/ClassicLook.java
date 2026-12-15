import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicProgressBarUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

/**
 * Classic Look by asanielofficial (github.com/asanielofficial/Classic-Look), used in Patchbay Launcher with its
 * author's permission: the palettes of its themes.json (Bevel, Gel, Glass; light and dark), the Color
 * setting (with a colour of one's own) and the drawing recipes of its THEMING.md, ported to Swing in their fork of this launcher. Everything is
 * built from edge() and raised(). It is the Classic look (Theme.Look.CLASSIC) on Windows, macOS and Linux.
 */
final class ClassicLook {
    private ClassicLook() { }

    enum Style { BEVEL, GEL, GLASS }

    /** An id with the name shown for it. */
    record Choice(String id, String name) { @Override public String toString() { return name; } }

    static final class Palette {
        Style style;
        boolean dark;
        private final Map<String, Color> tokens = new LinkedHashMap<>();
        Color get(String token) { return tokens.get(token); }
        void set(String token, Color c) { tokens.put(token, c); }
        final Map<String, Float> effects = new LinkedHashMap<>();
        Palette copy() { Palette p = new Palette(); p.style = style; p.dark = dark; p.tokens.putAll(tokens); p.effects.putAll(effects); return p; }
    }

    // ---------- themes.json ----------

    private static final Map<String, Object> FILE = load();

    private static Map<String, Object> load() {
        try (InputStream in = ClassicLook.class.getResourceAsStream("/themes.json")) {
            if (in == null) throw new IllegalStateException("themes.json is missing from the launcher");
            return Mods.Json.object(Mods.Json.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static List<Choice> choices(String key) {
        List<Choice> out = new ArrayList<>();
        for (Object o : Mods.Json.array(FILE.get(key))) {
            Map<String, Object> m = Mods.Json.object(o);
            out.add(new Choice(Mods.Json.text(m, "id"), Mods.Json.text(m, "name")));
        }
        return out;
    }

    static List<Choice> themes() { return choices("themes"); }

    static List<Choice> colours() {
        List<Choice> out = choices("colours");
        out.add(0, new Choice("default", "Default"));
        return out;
    }

    private static Map<String, Object> entry(String key, String id) {
        for (Object o : Mods.Json.array(FILE.get(key))) {
            Map<String, Object> m = Mods.Json.object(o);
            if (Mods.Json.text(m, "id").equals(id)) return m;
        }
        return null;
    }

    /** The themes' names before Classic Look renamed them, so saved settings carry over. */
    private static final Map<String, String> OLD_IDS = Map.of("classic", "bevel", "luna", "gel", "aero", "glass");

    /** An unknown theme id falls back to bevel, an unknown colour to default. A colour of one's own is "#rrggbb". */
    static String themeId(String id) {
        String now = OLD_IDS.getOrDefault(String.valueOf(id), String.valueOf(id));
        return entry("themes", now) != null ? now : "bevel";
    }
    static boolean isCustom(String id) { return id != null && id.matches("#[0-9a-fA-F]{6}"); }
    static String colourId(String id) {
        if (isCustom(id)) return id.toLowerCase(java.util.Locale.ROOT);
        return entry("colours", id) != null ? id : "default";
    }

    static Palette palette(String theme, boolean dark, String colour) { return palette(theme, dark, colour, null); }

    /** The palette with the user's own changes (ClassicCustom) laid over it: effects, colours of single tokens. */
    static Palette palette(String theme, boolean dark, String colour, ClassicCustom custom) {
        Palette p = base(theme, dark, colour);
        if (custom != null) custom.apply(p);
        return p;
    }

    private static Palette base(String theme, boolean dark, String colour) {
        Map<String, Object> t = entry("themes", themeId(theme));
        Palette p = new Palette();
        p.style = switch (Mods.Json.text(t, "style")) { case "gel" -> Style.GEL; case "glass" -> Style.GLASS; default -> Style.BEVEL; };
        for (Map.Entry<String, Object> e : Mods.Json.object(t.get(dark ? "dark" : "light")).entrySet())
            p.set(e.getKey(), Color.decode(String.valueOf(e.getValue())));
        p.dark = dark;
        Map<String, Object> fx = Mods.Json.object(Mods.Json.object(FILE.get("effects")).get(themeId(theme)));
        for (Map.Entry<String, Object> e : fx.entrySet()) p.effects.put(e.getKey(), ((Number) e.getValue()).floatValue());
        // the fixed values of the recipes
        p.tokens.putIfAbsent("buttonOutline", p.style == Style.GEL ? new Color(dark ? 0x6d8fc2 : 0x24518f) : p.get("dark"));
        p.tokens.putIfAbsent("hoverTop", new Color(dark ? 0x40637f : 0xeaf6fd));
        p.tokens.putIfAbsent("hoverBottom", new Color(dark ? 0x27465f : 0xa7d9f5));
        p.tokens.putIfAbsent("tooltip", dark ? p.get("window") : new Color(0xffffe1));
        p.tokens.putIfAbsent("tooltipText", p.get("text"));
        p.tokens.putIfAbsent("tooltipOutline", dark ? p.get("border") : Color.BLACK);
        // the title bar's buttons in gel and glass
        p.tokens.putIfAbsent("closeButton", new Color(p.style == Style.GLASS ? 0xc75050 : 0xe0603c));
        p.tokens.putIfAbsent("titleButton", new Color(p.style == Style.GLASS ? (dark ? 0x46627f : 0xbdd3ea) : 0x2f6fea));
        if (isCustom(colour)) return withColour(p, Color.decode(colour));
        Map<String, Object> c = entry("colours", colour);
        return c == null ? p : withColour(p, Color.decode(Mods.Json.text(c, "value")));
    }

    private static Palette withColour(Palette original, Color colour) {
        Palette p = original.copy();
        p.set("selection", colour);
        p.set("selectionText", contrast(colour, Color.WHITE) >= contrast(colour, Color.BLACK) ? Color.WHITE : Color.BLACK);
        p.set("wave", p.dark ? brighter(colour, .5f) : colour);
        float[] hsb = hsb(colour);
        float strength = Math.min(1f, hsb[1] * 2f);
        List<String> tinted = new ArrayList<>(List.of("title1", "title2", "border"));
        if (p.style != Style.BEVEL) tinted.add("buttonOutline");
        if (p.style != Style.BEVEL) tinted.add("titleButton");
        if (p.style == Style.GLASS) tinted.addAll(List.of("hover", "hoverTop", "hoverBottom"));
        for (String key : tinted) p.set(key, tint(original.get(key), hsb[0], strength));
        fixTitleText(p);
        return p;
    }

    /** Black or white title words when the colours behind them would make the set ones hard to read. */
    static void fixTitleText(Palette p) {
        Color title = p.get("titleText");
        if (Math.min(contrast(title, p.get("title1")), contrast(title, p.get("title2"))) < 3) {
            double white = Math.min(contrast(Color.WHITE, p.get("title1")), contrast(Color.WHITE, p.get("title2")));
            double black = Math.min(contrast(Color.BLACK, p.get("title1")), contrast(Color.BLACK, p.get("title2")));
            p.set("titleText", white >= black ? Color.WHITE : Color.BLACK);
        }
    }

    /** A colour of one's own as the accent: the selection, its words and the wave follow it. */
    static void setSelection(Palette p, Color colour) {
        p.set("selection", colour);
        p.set("selectionText", contrast(colour, Color.WHITE) >= contrast(colour, Color.BLACK) ? Color.WHITE : Color.BLACK);
        p.set("wave", p.dark ? brighter(colour, .5f) : colour);
    }

    /** Hue, saturation and brightness as Classic Look's reference computes them (single precision, whole numbers rounded), so the colours match. */
    static float[] hsb(Color c) {
        int r = c.getRed(), g = c.getGreen(), b = c.getBlue(), hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
        float[] out = new float[3];
        if (hi <= 0) return out;
        out[1] = (float) (hi - lo) / hi;
        if (out[1] > 0) {
            float hue = 0;
            if (hi != lo) {
                float inv = 1f / (hi - lo), red = (hi - r) * inv, green = (hi - g) * inv, blue = (hi - b) * inv;
                hue = r == hi ? blue - green : g == hi ? 2f + red - blue : 4f + green - red;
                hue *= 1f / 6f;
                if (hue < 0) hue += 1f;
            }
            out[0] = hue;
        }
        out[2] = hi / 255f;
        return out;
    }

    /** Rounds to the nearest whole number, halves to the even one (the reference's byte conversion). */
    private static int even(float x) {
        int fl = (int) Math.floor(x);
        float d = x - fl;
        return d < .5f ? fl : d > .5f ? fl + 1 : fl % 2 == 0 ? fl : fl + 1;
    }

    static Color fromHsb(float h, float s, float v) {
        v = Math.min(255f, Math.max(0f, v * 255f));
        int iv = even(v);
        if (s <= 0) return new Color(iv, iv, iv);
        s = Math.min(1f, s);
        h = (h - (float) Math.floor(h)) * 360f / 60f;
        float fr = h - (float) Math.floor(h);
        int x = even(v * (1f - s)), up = even(v * (1f - s * (1f - fr))), down = even(v * (1f - s * fr));
        if (h < 1) return new Color(iv, up, x);
        if (h < 2) return new Color(down, iv, x);
        if (h < 3) return new Color(x, iv, up);
        if (h < 4) return new Color(x, down, iv);
        if (h < 5) return new Color(up, x, iv);
        return new Color(iv, x, down);
    }

    /** c in another hue at the same luminance, so it is as light to the eye as before. */
    private static Color tint(Color c, float hue, float strength) {
        float saturation = hsb(c)[1] * strength;
        double target = contrast(c, Color.BLACK);
        boolean fade = contrast(fromHsb(hue, saturation, 1f), Color.BLACK) < target;
        float low = 0f, high = 1f;
        for (int i = 0; i < 16; i++) {
            float mid = (low + high) * .5f;
            Color trial = fade ? fromHsb(hue, saturation * (1 - mid), 1f) : fromHsb(hue, saturation, mid);
            if (contrast(trial, Color.BLACK) < target) low = mid; else high = mid;
        }
        float x = (low + high) * .5f;
        return fade ? fromHsb(hue, saturation * (1 - x), 1f) : fromHsb(hue, saturation, x);
    }

    // ---------- colour arithmetic ----------

    static double luminance(Color c) { return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue()); }

    private static double linear(int v) {
        double x = v / 255.0;
        return x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    }

    static double contrast(Color a, Color b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** The spec's arithmetic, in single precision with the fraction cut off, so every port gets the same numbers. */
    static Color darker(Color c, float a) {
        float k = 1f / (1f + a);
        return new Color((int) (k * c.getRed()), (int) (k * c.getGreen()), (int) (k * c.getBlue()));
    }

    static Color brighter(Color c, float a) {
        float k = 1f / (1f + a);
        return new Color((int) (255f - k * (255 - c.getRed())), (int) (255f - k * (255 - c.getGreen())), (int) (255f - k * (255 - c.getBlue())));
    }

    /** a with share t of b. */
    static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
            Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    // ---------- the current palette and the two primitives ----------

    static Palette pal;
    /** The user's own changes, as laid over pal (Theme.Look.CLASSIC sets both). */
    static ClassicCustom custom = new ClassicCustom();
    static Color c(String token) { return pal.get(token); }
    static boolean bevel() { return pal.style == Style.BEVEL; }

    /** An effect's strength from the theme (Classic Look's "effects"; 0 where it has none). */
    static float fx(String name) { return pal.effects.getOrDefault(name, 0f); }

    /** Highlights and sheens are halved on dark palettes. */
    private static float soft(String name) { return fx(name) * (pal.dark ? .5f : 1f); }

    private static Color white(float strength) { return new Color(255, 255, 255, Math.round(255 * Math.max(0f, Math.min(1f, strength)))); }

    private static void ring(Graphics g, int x, int y, int w, int h, Color topLeft, Color bottomRight) {
        g.setColor(topLeft);
        g.fillRect(x, y, w - 1, 1);
        g.fillRect(x, y, 1, h - 1);
        g.setColor(bottomRight);
        g.fillRect(x, y + h - 1, w, 1);
        g.fillRect(x + w - 1, y, 1, h);
    }

    /** The edge of a field (sunken) or of a menu, frame or header cell (raised). */
    static void edge(Graphics g, int x, int y, int w, int h, boolean sunken) {
        if (bevel()) {
            ring(g, x, y, w, h, c(sunken ? "shadow" : "edge"), c(sunken ? "edge" : "dark"));
            ring(g, x + 1, y + 1, w - 2, h - 2, c(sunken ? "dark" : "light"), c(sunken ? "light" : "shadow"));
        } else {
            Color line = c(sunken ? "border" : "shadow");
            ring(g, x, y, w, h, line, line);
        }
        if (sunken && w > 24 && h > 16) fieldShade(g, x + 1, y + 1, w - 2, h - 2);
    }

    /** The surface of a button or a thumb. */
    static void raised(Graphics g, int x, int y, int w, int h, boolean pressed, boolean hovered) {
        if (bevel()) {
            g.setColor(c("face"));
            g.fillRect(x, y, w, h);
            edge(g, x, y, w, h, pressed);
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        boolean glass = pal.style == Style.GLASS, hot = glass && hovered;
        Color top = c("buttonTop"), bottom = c("buttonBottom");
        if (hot) { top = c("hoverTop"); bottom = c("hoverBottom"); }
        else if (pressed) { top = darker(c("buttonBottom"), .08f); bottom = darker(c("buttonTop"), .08f); }
        if (glass && !pressed) // the glass split
            g2.setPaint(new LinearGradientPaint(x, y, x, y + h, new float[] { 0f, .48f, .52f, 1f },
                new Color[] { top, darker(top, .03f), brighter(bottom, .05f), bottom }));
        else g2.setPaint(new GradientPaint(x, y, top, x, y + h, bottom));
        int arc = Math.round(fx("radius")) * 2;
        g2.fillRoundRect(x, y, w, h, arc, arc);
        // the overlays of the effects: gloss on the upper half (cut to 30% while pressed), a line inside the top edge
        float gloss = soft("gloss") * (pressed ? .3f : 1f);
        if (gloss > 0) {
            Shape inside = g2.getClip();
            g2.clip(new java.awt.geom.RoundRectangle2D.Float(x, y, w, h, arc, arc));
            if (glass) { g2.setColor(white(gloss)); g2.fillRect(x, y, w, h / 2); }
            else g2.setPaint(new GradientPaint(x, y, white(gloss), x, y + h * .55f, white(0)));
            if (!glass) g2.fillRect(x, y, w, Math.round(h * .55f));
            g2.setClip(inside);
        }
        if (!pressed && soft("innerHighlight") > 0) {
            g2.setColor(white(soft("innerHighlight")));
            g2.drawLine(x + arc / 2, y + 1, x + w - 1 - arc / 2, y + 1);
        }
        g2.setColor(hot ? c("hover") : c("buttonOutline"));
        Theme.roundRect(g2, x, y, w - 1, h - 1, arc);
        if (hovered && !pressed && fx("glow") > 0) { // a soft ring in the hover colour, kept inside the key so a neighbour does not cut it
            Color hc = c("hover");
            for (int i = 1; i <= 3; i++) {
                g2.setColor(new Color(hc.getRed(), hc.getGreen(), hc.getBlue(), Math.round(255 * fx("glow") * (.5f - .13f * i))));
                g2.draw(new java.awt.geom.RoundRectangle2D.Float(x + i + .5f, y + i + .5f, w - 2 * i - 1, h - 2 * i - 1, Math.max(0, arc - i), Math.max(0, arc - i)));
            }
        }
        if (pal.style == Style.GEL && hovered) {
            g2.setColor(c("hover"));
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new java.awt.geom.RoundRectangle2D.Float(x + 1.75f, y + 1.75f, w - 3.5f, h - 3.5f, 4, 4));
        }
        g2.dispose();
    }

    /** What a selection is drawn from (THEMING.md, "Selection and backgrounds"); the numbers every port shares. */
    record SelectionLook(Color top, Color bottom, Color outline, float rimAlpha, float glossAlpha) { }

    static SelectionLook selectionLook(Palette p, boolean active) {
        java.util.function.Function<String, Float> fx = n -> p.effects.getOrDefault(n, 0f);
        Color selection = p.get("selection"), face = p.get("face");
        Color base = selection;
        if (!active) {
            float[] hsb = hsb(selection);
            base = mix(fromHsb(hsb[0], hsb[1] * .3f, hsb[2]), face, fx.apply("inactiveSelection"));
        }
        float lift = fx.apply("selectionLift"), sink = fx.apply("selectionSink"), outline = fx.apply("selectionOutline");
        float dim = p.dark ? .5f : 1f;
        return new SelectionLook(lift > 0 ? brighter(base, lift) : base, sink > 0 ? darker(base, sink) : base,
            darker(base, outline * (active ? 1f : .625f)), // equal to base when the style has no outline: drawn only for outline > 0
            fx.apply("selectionRim") * dim, fx.apply("selectionGloss") * dim);
    }

    /**
     * A selected row, menu item or bar: a soft gradient between the corners with a line along the top (gel) or a rim
     * and a gloss (glass), and a thin outline; flat in bevel. Not focused: muted.
     */
    static void selection(Graphics g, int x, int y, int w, int h, boolean active) {
        SelectionLook s = selectionLook(pal, active);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int arc = Math.round(fx("radius")) * 2;
        g2.setPaint(new GradientPaint(x, y, s.top(), x, y + h, s.bottom()));
        java.awt.geom.RoundRectangle2D.Float body = new java.awt.geom.RoundRectangle2D.Float(x + .5f, y + .5f, w - 1, h - 1, arc, arc);
        g2.fill(body);
        if (s.glossAlpha() > 0) {
            Shape saved = g2.getClip();
            g2.clip(body);
            g2.setColor(white(s.glossAlpha()));
            g2.fillRect(x, y, w, h / 2);
            g2.setClip(saved);
        }
        if (s.rimAlpha() > 0) {
            g2.setColor(white(s.rimAlpha()));
            if (pal.style == Style.GLASS) g2.draw(new java.awt.geom.RoundRectangle2D.Float(x + 1.5f, y + 1.5f, w - 3, h - 3, Math.max(0, arc - 2), Math.max(0, arc - 2)));
            else g2.drawLine(x + arc / 2, y + 1, x + w - 1 - arc / 2, y + 1);
        }
        if (fx("selectionOutline") > 0) {
            g2.setColor(s.outline());
            g2.draw(body);
        }
        g2.dispose();
    }

    /** The shadow just inside the top edge of a sunken field, list or menu: it reads as sunken. */
    static void fieldShade(Graphics g, int x, int y, int w, int h) {
        float shade = fx("fieldShade") * (pal.dark ? 3.75f : 1f);
        if (shade <= 0) return;
        shade = Math.min(1f, shade);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setPaint(new GradientPaint(x, y, new Color(0, 0, 0, Math.round(255 * shade)), x, y + 6, new Color(0, 0, 0, 0)));
        g2.fillRect(x, y, w, Math.min(6, h));
        g2.dispose();
    }

    /** The keyboard focus, which the recipes leave to each project: the dotted line of old. */
    static void focus(Graphics g, int x, int y, int w, int h) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(c("text"));
        g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] { 1f, 1f }, 0f));
        g2.drawRect(x, y, w - 1, h - 1);
        g2.dispose();
    }

    /** The title bar's gradient: left to right in bevel, top to bottom otherwise, with glass's sheen. */
    static void titleBar(Graphics g, int x, int y, int w, int h) { titleBar(g, x, y, w, h, true); }

    /** An inactive window's title bar keeps 30% of each colour's saturation. */
    static void titleBar(Graphics g, int x, int y, int w, int h, boolean active) {
        Graphics2D g2 = (Graphics2D) g.create();
        Color from = active ? c("title1") : faded(c("title1")), to = active ? c("title2") : faded(c("title2"));
        g2.setPaint(bevel() ? new GradientPaint(x, y, from, x + w, y, to) : new GradientPaint(x, y, from, x, y + h, to));
        g2.fillRect(x, y, w, h);
        if (pal.style == Style.GLASS) {
            g2.setColor(white(soft("gloss")));
            g2.fillRect(x, y, w, h / 2);
            reflection(g2, x, y, w, h, .30f, soft("titleSheen"));
            reflection(g2, x, y, w, h, .70f, soft("titleSheen") * .6f);
        } else if (pal.style == Style.GEL && fx("titleSheen") > 0) {
            g2.setPaint(new GradientPaint(x, y, white(soft("titleSheen")), x, y + h * .45f, white(0)));
            g2.fillRect(x, y, w, Math.round(h * .45f));
        }
        if (soft("innerHighlight") > 0 && !bevel()) {
            g2.setColor(white(soft("innerHighlight")));
            g2.drawLine(x, y + 1, x + w - 1, y + 1);
        }
        g2.dispose();
    }

    /** A diagonal reflection centred at a fraction of the width, brightest down its middle. */
    private static void reflection(Graphics2D g2, int x, int y, int w, int h, float at, float strength) {
        if (strength <= 0) return;
        float half = Math.max(h, w * .09f), cx = x + w * at, lean = h * .6f;
        Shape saved = g2.getClip();
        g2.clipRect(x, y, w, h);
        g2.setPaint(new LinearGradientPaint(cx - half, 0, cx + half, 0, new float[] { 0f, .5f, 1f },
            new Color[] { white(0), white(strength * .5f), white(0) }));
        g2.fill(new java.awt.Polygon(new int[] { Math.round(cx - half + lean), Math.round(cx + half + lean), Math.round(cx + half - lean), Math.round(cx - half - lean) },
            new int[] { y, y, y + h, y + h }, 4));
        g2.setClip(saved);
    }

    /**
     * The window body's own effects, drawn over it: the face lightening toward the top (windowGradient, gone by 60% of
     * the height) and glass's diagonal sheen from the top-left corner (windowSheen, gone by 38% of the width).
     */
    static void windowOverlay(Graphics g, int w, int h) {
        float gradient = fx("windowGradient"), sheen = soft("windowSheen");
        if (gradient <= 0 && sheen <= 0) return;
        Graphics2D g2 = (Graphics2D) g.create();
        if (gradient > 0) {
            g2.setPaint(new GradientPaint(0, 0, white(gradient), 0, h * .6f, white(0)));
            g2.fillRect(0, 0, w, Math.round(h * .6f));
        }
        if (sheen > 0) {
            float reach = w * .38f;
            g2.setPaint(new GradientPaint(0, 0, white(sheen), reach, reach * .5f, white(0)));
            g2.fill(new java.awt.Polygon(new int[] { 0, Math.round(reach), 0 }, new int[] { 0, 0, Math.round(reach * 1.4f) }, 3));
        }
        g2.dispose();
    }

    static Color faded(Color c) {
        float[] hsb = hsb(c);
        return fromHsb(hsb[0], hsb[1] * .3f, hsb[2]);
    }

    /** A tick in a 13 x 13 box. */
    static void checkBox(Graphics g, int x, int y, boolean on, boolean enabled) {
        g.setColor(c("window"));
        g.fillRect(x, y, 13, 13);
        edge(g, x, y, 13, 13, true);
        if (!on) return;
        Color ink = bevel() ? c("text") : darker(c("selection"), .3f);
        g.setColor(enabled ? ink : mix(ink, c("window"), .5f));
        for (int i = 0; i < 7; i++) g.fillRect(x + 3 + i, y + (i < 3 ? 5 + i : 9 - i), 1, 3);
    }

    /** A 12 x 12 radio button: a round sunken well with a dot when chosen. */
    static void radio(Graphics g, int x, int y, boolean on) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(c("window"));
        g2.fillOval(x, y, 12, 12);
        g2.setStroke(new BasicStroke(1.2f));
        if (bevel()) { // shaded above and left, lit below and right
            g2.setColor(c("shadow"));
            g2.drawArc(x, y, 12, 12, 45, 180);
            g2.setColor(c("edge"));
            g2.drawArc(x, y, 12, 12, 225, 180);
        } else {
            g2.setColor(c("border"));
            g2.drawOval(x, y, 12, 12);
        }
        if (on) {
            if (bevel()) g2.setColor(c("text"));
            else g2.setPaint(new GradientPaint(x, y + 4, brighter(c("selection"), .25f), x, y + 9, darker(c("selection"), .3f)));
            g2.fillOval(x + 4, y + 4, 5, 5);
        }
        g2.dispose();
    }

    // ---------- borders and component looks ----------

    /** A sunken or raised edge around a component, with room inside. */
    static final class Edge extends AbstractBorder {
        private final boolean sunken;
        private final Insets pad;
        Edge(boolean sunken, int top, int left, int bottom, int right) { this.sunken = sunken; pad = new Insets(top, left, bottom, right); }
        @Override public void paintBorder(Component c, Graphics g, int x, int y, int w, int h) { edge(g, x, y, w, h, sunken); }
        @Override public Insets getBorderInsets(Component c) { return (Insets) pad.clone(); }
        @Override public Insets getBorderInsets(Component c, Insets i) { i.set(pad.top, pad.left, pad.bottom, pad.right); return i; }
    }

    /** 16 wide, with arrow buttons, a light track and a raised thumb. */
    public static final class ScrollBar extends BasicScrollBarUI {
        public static ComponentUI createUI(JComponent c) { return new ScrollBar(); }

        @Override protected JButton createDecreaseButton(int o) { return arrow(o); }
        @Override protected JButton createIncreaseButton(int o) { return arrow(o); }

        private static JButton arrow(int direction) {
            JButton b = new JButton() {
                @Override public void updateUI() { setUI(new javax.swing.plaf.basic.BasicButtonUI()); }
                @Override protected void paintComponent(Graphics g) {
                    boolean down = getModel().isPressed();
                    raised(g, 0, 0, getWidth(), getHeight(), down, getModel().isRollover());
                    triangle(g, getWidth() / 2 + (down ? 1 : 0), getHeight() / 2 + (down ? 1 : 0), direction, c("text"));
                }
            };
            b.setPreferredSize(new Dimension(16, 16));
            b.setBorderPainted(false);
            b.setFocusable(false);
            b.setRolloverEnabled(true);
            return b;
        }

        @Override public Dimension getPreferredSize(JComponent c) {
            return scrollbar.getOrientation() == JScrollBar.VERTICAL ? new Dimension(16, 64) : new Dimension(64, 16);
        }
        @Override protected Dimension getMinimumThumbSize() { return new Dimension(16, 16); }
        @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            g.setColor(c("light"));
            g.fillRect(r.x, r.y, r.width, r.height);
        }
        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (!r.isEmpty()) raised(g, r.x, r.y, r.width, r.height, false, isThumbRollover());
        }
    }

    /** A small solid arrow pointing in a SwingConstants direction. */
    static void triangle(Graphics g, int cx, int cy, int direction, Color colour) {
        g.setColor(colour);
        for (int i = 0; i < 4; i++) {
            switch (direction) {
                case SwingConstants.NORTH -> g.fillRect(cx - i, cy - 2 + i, 2 * i + 1, 1);
                case SwingConstants.SOUTH -> g.fillRect(cx - i, cy + 2 - i, 2 * i + 1, 1);
                case SwingConstants.WEST -> g.fillRect(cx - 2 + i, cy - i, 1, 2 * i + 1);
                default -> g.fillRect(cx + 2 - i, cy - i, 1, 2 * i + 1);
            }
        }
    }

    /** A sunken trough with selection blocks 8 wide, 2 apart. */
    public static final class Progress extends BasicProgressBarUI {
        public static ComponentUI createUI(JComponent c) { return new Progress(); }
        @Override public void paint(Graphics g, JComponent c) {
            int w = c.getWidth(), h = c.getHeight();
            if (progressBar.isIndeterminate()) {
                Rectangle box = getBox(new Rectangle());
                blocks(g, w, h, box == null ? 0 : box.x, box == null ? 0 : box.x + box.width);
            } else blocks(g, w, h, 0, (int) Math.round(w * progressBar.getPercentComplete()));
        }
    }

    /** The progress recipe for a trough w x h, filled between from and to. */
    static void blocks(Graphics g, int w, int h, int from, int to) {
        g.setColor(c("face"));
        g.fillRect(0, 0, w, h);
        edge(g, 0, 0, w, h, true);
        g.setColor(c("selection"));
        for (int x = 3; x < w - 3; x += 10)
            if (x >= from && x < to) g.fillRect(x, 3, Math.min(8, w - 3 - x), h - 6);
    }
}

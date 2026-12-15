import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the user changed in the Classic look beyond its three choices: the effects' strengths, single colours (title bar,
 * selection, background), the typeface and the text size. Kept as one JSON text in the settings ("classicCustom"),
 * as named presets ("classicPresets"), and exchanged as a Classic Look theme file (THEMING.md, section 7).
 */
final class ClassicCustom {
    /** The effects, with the largest value each takes (Classic Look: radii 0 to 32 px, the rest strengths 0 to 1). */
    static final Map<String, Float> EFFECTS = new LinkedHashMap<>();
    static {
        for (String n : new String[] { "radius", "titleRadius" }) EFFECTS.put(n, 32f);
        for (String n : new String[] { "gloss", "innerHighlight", "glow", "titleSheen", "windowSheen", "windowGradient", "selectionLift",
            "selectionSink", "selectionOutline", "selectionRim", "selectionGloss", "inactiveSelection", "fieldShade" }) EFFECTS.put(n, 1f);
    }

    /** The colours the Customize section offers; a theme file may set any token. */
    static final List<String> COLOURS = List.of("title1", "title2", "selection", "face");

    final Map<String, Float> effects = new TreeMap<>();
    final Map<String, String> light = new TreeMap<>(), dark = new TreeMap<>();
    /** A system font family for the interface; null: the look's own. */
    String font;
    /** Text size in percent of the usual one. */
    int size = 100;

    boolean isDefault() { return effects.isEmpty() && light.isEmpty() && dark.isEmpty() && font == null && size == 100; }

    Map<String, String> colours(boolean darkMode) { return darkMode ? dark : light; }

    ClassicCustom copy() {
        ClassicCustom c = new ClassicCustom();
        c.effects.putAll(effects); c.light.putAll(light); c.dark.putAll(dark); c.font = font; c.size = size;
        return c;
    }

    /** Lays the changes over a palette. */
    void apply(ClassicLook.Palette p) {
        p.effects.putAll(effects);
        Map<String, String> mine = colours(p.dark);
        for (Map.Entry<String, String> e : mine.entrySet()) {
            Color c = Color.decode(e.getValue());
            if (e.getKey().equals("selection")) ClassicLook.setSelection(p, c);
            else p.set(e.getKey(), c);
        }
        if (mine.containsKey("selectionText")) p.set("selectionText", Color.decode(mine.get("selectionText")));
        if (mine.containsKey("face") && !mine.containsKey("light"))
            p.set("light", p.dark ? ClassicLook.brighter(p.get("face"), .08f) : ClassicLook.brighter(p.get("face"), .4f));
        if (mine.containsKey("title1") || mine.containsKey("title2")) ClassicLook.fixTitleText(p);
    }

    // ---------- kept in the settings ----------

    private static final String KEY = "classicCustom", PRESETS = "classicPresets";

    static ClassicCustom current() {
        try {
            String s = I18n.setting(KEY);
            return s == null || s.isBlank() ? new ClassicCustom() : fromMap(Mods.Json.object(Mods.Json.parse(s)), false);
        } catch (RuntimeException broken) {
            return new ClassicCustom(); // a damaged setting is the same as none
        }
    }

    void save() { I18n.remember(KEY, isDefault() ? "" : Mods.Json.write(toMap())); }

    static List<String> presetNames() {
        List<String> out = new ArrayList<>(presets().keySet());
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    static ClassicCustom preset(String name) {
        Object o = presets().get(name);
        return o == null ? null : fromMap(Mods.Json.object(o), false);
    }

    void saveAs(String name) {
        Map<String, Object> all = presets();
        all.put(name, toMap());
        I18n.remember(PRESETS, Mods.Json.write(all));
    }

    static void deletePreset(String name) {
        Map<String, Object> all = presets();
        all.remove(name);
        I18n.remember(PRESETS, all.isEmpty() ? "" : Mods.Json.write(all));
    }

    private static Map<String, Object> presets() {
        try {
            String s = I18n.setting(PRESETS);
            return s == null || s.isBlank() ? new LinkedHashMap<>() : new LinkedHashMap<>(Mods.Json.object(Mods.Json.parse(s)));
        } catch (RuntimeException broken) {
            return new LinkedHashMap<>();
        }
    }

    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (!effects.isEmpty()) m.put("effects", new LinkedHashMap<String, Object>(effects));
        if (!light.isEmpty()) m.put("light", new LinkedHashMap<String, Object>(light));
        if (!dark.isEmpty()) m.put("dark", new LinkedHashMap<String, Object>(dark));
        if (font != null) m.put("font", font);
        if (size != 100) m.put("size", (double) size);
        return m;
    }

    /** Reads what toMap wrote; with strict, an unknown name or a value out of range is an error (a file of someone else's). */
    static ClassicCustom fromMap(Map<String, Object> m, boolean strict) {
        ClassicCustom c = new ClassicCustom();
        Object fx = m.get("effects");
        if (fx != null) for (Map.Entry<String, Object> e : Mods.Json.object(fx).entrySet()) {
            Float max = EFFECTS.get(e.getKey());
            if (max == null) { if (strict) throw new IllegalArgumentException("unknown effect \"" + e.getKey() + "\""); continue; }
            if (!(e.getValue() instanceof Number n)) throw new IllegalArgumentException("effect \"" + e.getKey() + "\" is not a number");
            float v = n.floatValue();
            if (v < 0 || v > max) { if (strict) throw new IllegalArgumentException("effect \"" + e.getKey() + "\" must be 0 to " + max.intValue()); v = Math.max(0, Math.min(max, v)); }
            c.effects.put(e.getKey(), v);
        }
        for (String mode : new String[] { "light", "dark" }) {
            Object o = m.get(mode);
            if (o == null) continue;
            for (Map.Entry<String, Object> e : Mods.Json.object(o).entrySet()) {
                String hex = String.valueOf(e.getValue());
                if (!hex.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException(mode + " \"" + e.getKey() + "\": \"" + hex + "\" is not a #rrggbb colour");
                (mode.equals("dark") ? c.dark : c.light).put(e.getKey(), hex.toLowerCase(Locale.ROOT));
            }
        }
        if (m.get("font") instanceof String f && !f.isBlank()) c.font = f;
        if (m.get("size") instanceof Number n) c.size = Math.max(70, Math.min(200, n.intValue()));
        return c;
    }

    // ---------- theme files ----------

    /** A theme file of the current look: the style as "base", the colour as "accent", the effects and colours changed. */
    static String themeFile(String name, String base, String colour, ClassicCustom c) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", ""));
        t.put("name", name);
        t.put("base", base);
        if (ClassicLook.isCustom(colour)) t.put("accent", colour);
        Map<String, Object> m = c.toMap();
        for (String k : new String[] { "effects", "light", "dark" }) if (m.containsKey(k)) t.put(k, m.get(k));
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("version", 1.0);
        file.put("themes", List.of(t));
        return Mods.Json.write(file);
    }

    /** What a theme file asks for: its base style, an accent (or null) and the changes. */
    record Imported(String name, String base, String accent, ClassicCustom custom) { }

    /** Reads and checks a whole theme file before anything is applied; the first theme in it is taken. */
    static Imported read(Path file) throws IOException {
        Map<String, Object> top;
        try {
            top = Mods.Json.object(Mods.Json.parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (RuntimeException e) {
            throw new IOException("This is not a theme file (it is not JSON).");
        }
        List<Object> themes = top.get("themes") == null ? List.of() : Mods.Json.array(top.get("themes"));
        if (themes.isEmpty()) throw new IOException("The file has no theme in it.");
        Map<String, Object> t = Mods.Json.object(themes.get(0));
        String base = String.valueOf(t.getOrDefault("base", "bevel"));
        String resolved = ClassicLook.themeId(base);
        if (!ClassicLook.themes().stream().anyMatch(x -> x.id().equals(base)) && !java.util.Set.of("classic", "luna", "aero").contains(base))
            throw new IOException("The base theme \"" + base + "\" is not known here.");
        String accent = t.get("accent") == null ? null : String.valueOf(t.get("accent"));
        if (accent != null && !ClassicLook.isCustom(accent)) throw new IOException("The accent \"" + accent + "\" is not a #rrggbb colour.");
        ClassicCustom c;
        try {
            c = fromMap(t, true);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage());
        }
        // a colour must be one of the palette's own tokens
        for (boolean dark : new boolean[] { false, true }) {
            ClassicLook.Palette p = ClassicLook.palette(resolved, dark, "default");
            for (String key : c.colours(dark).keySet())
                if (p.get(key) == null) throw new IOException("Unknown colour name \"" + key + "\" in " + (dark ? "dark" : "light") + ".");
        }
        String name = String.valueOf(t.getOrDefault("name", t.getOrDefault("id", file.getFileName().toString())));
        return new Imported(name, resolved, accent == null ? null : accent.toLowerCase(Locale.ROOT), c);
    }
}

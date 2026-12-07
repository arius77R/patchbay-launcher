import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/**
 * The Patchbay panel through Patchbay's own files and its launch-bitwig script, the way Patchbay's window does it
 * (BmlService.launch): ticks in enabled-mods.properties, the IDs to load in state/launch-enabled-mods.txt, the
 * script's output in state/launch-console.log and its progress in state/prepare-progress.properties.
 * The script isn't an official interface of Patchbay's: its next versions may change it.
 */
final class ScriptBackend implements PatchbayBackend {
    private final Path root;

    ScriptBackend(Path root) { this.root = root; }

    @Override public String name() { return "script"; }
    @Override public boolean supportsDebug() { return false; }
    @Override public Path root() { return root; }

    @Override public State read() throws IOException {
        if (root == null || !Files.isDirectory(root)) throw new IOException(PatchbayLauncher.t("Patchbay isn't installed."));
        String bitwig = Platform.bitwigVersion();
        Compat.Target map = Compat.target(root, bitwig, Platform.suffix());
        Set<String> bundled = Mods.bundled(root), disabled = Mods.disabledInPatchbay();
        List<ModRow> rows = new ArrayList<>();
        Path mods = root.resolve("mods");
        if (Files.isDirectory(mods)) {
            try (Stream<Path> s = Files.list(mods)) {
                for (Path dir : s.filter(Files::isDirectory).sorted().toList()) {
                    if (dir.getFileName().toString().startsWith(".")) continue;
                    Map<String, Object> manifest = Mods.readManifest(dir.resolve("mod.json"));
                    if (manifest == null || !(manifest.get("mod") instanceof Map)) continue;
                    Map<String, Object> mod = Mods.Json.object(manifest.get("mod"));
                    String id = Mods.Json.text(mod, "id");
                    if (id == null) continue;
                    String name = Mods.Json.text(mod, "name"), version = Mods.Json.text(mod, "version");
                    Compat.Verdict v = Mods.verdict(map, bitwig, Mods.infoOf(manifest));
                    boolean off = disabled.contains(id);
                    boolean unavailable = map != null && v.state() == Compat.State.UNAVAILABLE;
                    rows.add(new ModRow(id, name == null ? id : name, version == null ? "" : version,
                        !off && Mods.enabledOrDefault(id, manifest, unavailable), bundled.contains(id), off, v.state(), v.reason()));
                }
            }
        }
        rows.sort(Comparator.comparing((ModRow r) -> r.name().toLowerCase(Locale.ROOT)));
        String version = root.getFileName().toString().replaceFirst("^BML-", "").replaceFirst("-" + Platform.suffix() + "$", "");
        return new State(root, version, Platform.bitwigForLaunch(), bitwig, map, List.copyOf(rows),
            Platform.bitwigRunning(), Platform.patchbayRunning(), Files.isRegularFile(Platform.launchScript(root)));
    }

    @Override public Result launch(Map<String, Boolean> ticks, boolean debug, Listener listener) throws IOException {
        if (Platform.bitwigRunning()) throw new IOException(PatchbayLauncher.t("Bitwig is already running. Close it, then press Load again."));
        List<String> ids = Mods.writeLaunchSelection(root, ticks);
        Path console = console(root);
        listener.log("Preparing and launching Bitwig with " + ids.size() + " enabled mod(s)" + (ids.isEmpty() ? "" : ": " + String.join(", ", ids)));
        listener.stage(PatchbayLauncher.t("Preparing mods…"), -1);
        Process p = Platform.launchBitwig(root, Platform.bitwigForLaunch(), Mods.selectionFile(root), ids, debug, console);
        int shown = 0;
        String lastStage = null;
        try {
            while (true) {
                boolean done = p.waitFor(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                shown = tail(console, shown, listener);
                Progress pr = progress(root);
                if (pr != null && "running".equals(pr.state())) {
                    listener.stage(stageLabel(pr), pr.fraction());
                    lastStage = pr.label();
                } else if (pr != null && lastStage != null) {
                    listener.stage(PatchbayLauncher.t("Starting Bitwig…"), -1);
                }
                if (done) break;
            }
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
        try { Thread.sleep(150); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        tail(console, shown, listener);
        int exit = p.exitValue();
        keepInLog(console, exit);
        return new Result(exit, Platform.launchExitMeaning(exit), lastLines(console, 20));
    }

    static Path console(Path root) { return root.resolve("state").resolve("launch-console.log"); }

    /** The new lines of the script's output since the last look; Windows may refuse a read while cmd.exe writes: tried again next time. */
    private static int tail(Path console, int shown, Listener listener) {
        if (!Files.isRegularFile(console)) return shown;
        try {
            List<String> lines = Files.readAllLines(console, StandardCharsets.UTF_8);
            if (shown > lines.size()) shown = 0;
            for (int i = shown; i < lines.size(); i++) listener.log(lines.get(i));
            return lines.size();
        } catch (IOException | java.io.UncheckedIOException busy) {
            return shown;
        }
    }

    static List<String> lastLines(Path console, int n) {
        try {
            List<String> all = Files.readAllLines(console, StandardCharsets.UTF_8);
            return List.copyOf(all.subList(Math.max(0, all.size() - n), all.size()));
        } catch (IOException | java.io.UncheckedIOException none) {
            return List.of();
        }
    }

    /** The run's output added to the launcher's patchbay.log, for "Report a problem". */
    private static void keepInLog(Path console, int exit) {
        try {
            Path log = PatchbayLauncher.logFile();
            Files.createDirectories(log.getParent());
            String text = "\n=== Load from the launcher " + java.time.LocalDateTime.now().withNano(0) + " (exit " + exit + ") ===\n"
                + (Files.isRegularFile(console) ? Files.readString(console, StandardCharsets.UTF_8) : "");
            Files.writeString(log, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) { }
    }

    /** Patchbay's preparer's progress (state/prepare-progress.properties; internal to Patchbay, so read leniently). */
    record Progress(String state, String label, double fraction, int modsDone, int modsTotal, long remainingMs) { }

    static Progress progress(Path root) {
        Path f = root.resolve("state").resolve("prepare-progress.properties");
        if (!Files.isRegularFile(f)) return null;
        try {
            Map<String, String> m = new HashMap<>();
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) m.put(line.substring(0, eq).strip(), line.substring(eq + 1).strip());
            }
            if (m.isEmpty()) return null;
            return new Progress(m.getOrDefault("state", ""), m.getOrDefault("label", ""),
                Math.max(0, Math.min(1, Double.parseDouble(m.getOrDefault("fraction", "-1")))),
                Integer.parseInt(m.getOrDefault("mods_done", "0")), Integer.parseInt(m.getOrDefault("mods_total", "0")),
                Long.parseLong(m.getOrDefault("remaining_ms", "-1")));
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    /** "Patching Bitwig classes · 3 / 7 mods · about 40 s left", in the launcher's language. */
    static String stageLabel(Progress p) {
        StringBuilder b = new StringBuilder(p.label().isBlank() ? PatchbayLauncher.t("Preparing mods…") : PatchbayLauncher.t(p.label()));
        if (p.modsTotal() > 0) b.append(" · ").append(p.modsDone()).append(" / ").append(p.modsTotal()).append(' ').append(PatchbayLauncher.t("mods"));
        if (p.remainingMs() > 0) b.append(" · ").append(PatchbayLauncher.t("about ")).append(Math.max(1, Math.round(p.remainingMs() / 1000.0))).append(PatchbayLauncher.t(" s left"));
        return b.toString();
    }
}

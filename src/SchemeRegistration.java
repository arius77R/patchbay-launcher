import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registers or unregisters the {@code patchbay://} URL scheme, only when the user has agreed
 * (Settings switch / first-run question). Windows: HKCU URL Protocol. Linux: .desktop MimeType +
 * xdg-mime. macOS: CFBundleURLTypes stay in Info.plist; Launch Services is refreshed when enabled.
 *
 * <p>Windows writes through {@code powershell -EncodedCommand} (Base64 UTF-16LE) so quotes around
 * the exe path and {@code %1} survive ProcessBuilder / cmd parsing. After every write the value is
 * read back and compared; a mismatch fails the registration instead of reporting success.
 */
final class SchemeRegistration {
    private SchemeRegistration() { }

    static final String SETTING = "openPatchbayLinks";
    static final String ASKED = "patchbaySchemeAsked";

    /** Optional test hook: when set, Windows register/read/unregister go through it instead of PowerShell. */
    static WindowsRegistryIO windowsIo;

    /** Test / production bridge for the Windows registry command key. */
    interface WindowsRegistryIO {
        void writeCommand(String commandValue) throws IOException, InterruptedException;
        String readCommand() throws IOException, InterruptedException;
        void remove() throws IOException, InterruptedException;
    }

    static boolean enabled() { return "true".equals(I18n.setting(SETTING)); }

    static void setEnabled(boolean on) throws IOException, InterruptedException {
        I18n.remember(SETTING, String.valueOf(on));
        I18n.remember(ASKED, "true");
        if (on) register(); else unregister();
    }

    /**
     * Exact registry / protocol command value Windows must store:
     * {@code "<absolute exe>" "%1"} (quotes required when the path has spaces).
     */
    static String windowsCommandValue(Path exe) {
        return "\"" + exe.toAbsolutePath().normalize() + "\" \"%1\"";
    }

    /** True when {@code registered} is exactly the expected quoted command for {@code exe}. */
    static boolean windowsCommandMatches(String registered, Path exe) {
        if (registered == null || exe == null) return false;
        return windowsCommandValue(exe).equals(registered.strip());
    }

    /**
     * True when a stored command is missing required quotes, points at another file, or the exe is gone.
     * Used by selftest with an injected “bad” read — no live registry needed.
     */
    static boolean windowsCommandBroken(String registered, Path exe) {
        if (exe == null) return true;
        if (!Files.isRegularFile(exe)) return true;
        return !windowsCommandMatches(registered, exe);
    }

    /**
     * PowerShell that writes HKCU\Software\Classes\patchbay for the given exe.
     * Builds quotes with {@code [char]34} so the value stays correct even if someone reuses the
     * script under {@code -Command}; production calls go through {@link #runPowershellEncoded}.
     */
    static String windowsRegCommand(Path exe) {
        String path = exe.toAbsolutePath().normalize().toString().replace("'", "''");
        return "$p = 'HKCU:\\Software\\Classes\\patchbay'; "
            + "New-Item -Path $p -Force | Out-Null; "
            + "Set-ItemProperty -Path $p -Name '(default)' -Value 'URL:Patchbay Protocol'; "
            + "New-ItemProperty -Path $p -Name 'URL Protocol' -Value '' -PropertyType String -Force | Out-Null; "
            + "New-Item -Path ($p + '\\shell\\open\\command') -Force | Out-Null; "
            + "$q = [char]34; $v = $q + '" + path + "' + $q + ' ' + $q + '%1' + $q; "
            + "Set-ItemProperty -Path ($p + '\\shell\\open\\command') -Name '(default)' -Value $v";
    }

    static String windowsUnregCommand() {
        return "Remove-Item -Path 'HKCU:\\Software\\Classes\\patchbay' -Recurse -Force -ErrorAction SilentlyContinue";
    }

    static String windowsReadCommandScript() {
        return "$p = 'HKCU:\\Software\\Classes\\patchbay\\shell\\open\\command'; "
            + "if (-not (Test-Path -LiteralPath $p)) { exit 2 }; "
            + "Write-Output ((Get-ItemProperty -LiteralPath $p).'(default)')";
    }

    /** Base64 UTF-16LE payload for {@code powershell -EncodedCommand}. */
    static String windowsEncodedCommand(String script) {
        return Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
    }

    /** Desktop entry with {@code MimeType=x-scheme-handler/patchbay;} and {@code %u} in Exec. */
    static String linuxDesktopWithScheme(Path script, Path icon) {
        String quoted = "\"" + script.toAbsolutePath().normalize().toString().replace("%", "%%")
            .replace("\\", "\\\\").replace("\"", "\\\"").replace("`", "\\`").replace("$", "\\$") + "\" %u";
        return "[Desktop Entry]\nType=Application\nName=Patchbay Launcher\n"
            + "Comment=Install, update and open Patchbay for Bitwig Studio\n"
            + "Exec=" + quoted.replace("\\", "\\\\") + "\nIcon=" + icon.toAbsolutePath() + "\nTerminal=false\n"
            + "Categories=AudioVideo;Audio;\nStartupWMClass=PatchbayLauncher\n"
            + "MimeType=x-scheme-handler/patchbay;\n";
    }

    /** True when a .desktop body has a quoted Exec path for {@code script} plus {@code %u}. */
    static boolean linuxDesktopMatches(String desktop, Path script) {
        if (desktop == null || script == null) return false;
        String expected = linuxDesktopWithScheme(script, Path.of("/i/p.png"));
        String wantExec = execLine(expected);
        String gotExec = execLine(desktop);
        if (wantExec == null || gotExec == null) return false;
        // Icon path may differ; compare only Exec (and MimeType presence).
        return wantExec.equals(gotExec) && desktop.contains("MimeType=x-scheme-handler/patchbay;");
    }

    private static String execLine(String desktop) {
        for (String line : desktop.split("\n")) {
            if (line.startsWith("Exec=")) return line;
        }
        return null;
    }

    /** Fragment documenting the macOS URL types (also written into Info.plist). */
    static String macosUrlTypesPlistFragment() {
        return "\t<key>CFBundleURLTypes</key>\n"
            + "\t<array>\n"
            + "\t\t<dict>\n"
            + "\t\t\t<key>CFBundleURLName</key>\n"
            + "\t\t\t<string>Patchbay Install Link</string>\n"
            + "\t\t\t<key>CFBundleURLSchemes</key>\n"
            + "\t\t\t<array>\n"
            + "\t\t\t\t<string>patchbay</string>\n"
            + "\t\t\t</array>\n"
            + "\t\t</dict>\n"
            + "\t</array>\n";
    }

    static void register() throws IOException, InterruptedException {
        if (Platform.WINDOWS) {
            Path exe = Platform.launcherExe();
            if (exe == null) throw new IOException("launcher.exe");
            writeWindowsCommand(windowsCommandValue(exe));
            String read = readWindowsCommand();
            if (windowsCommandBroken(read, exe)) {
                throw new IOException(PatchbayLauncher.t("Could not register patchbay:// — registry value is wrong: ")
                    + (read == null ? "(empty)" : read));
            }
            return;
        }
        if (Platform.LINUX) {
            Path script = Platform.launcherExe();
            if (script == null) throw new IOException("patchbay-launcher");
            Files.createDirectories(Platform.desktopIcon().getParent());
            try (InputStream in = Platform.class.getResourceAsStream("/icon-256.png")) {
                if (in != null) Files.copy(in, Platform.desktopIcon(), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.createDirectories(Platform.desktopFile().getParent());
            String body = linuxDesktopWithScheme(script, Platform.desktopIcon());
            Files.writeString(Platform.desktopFile(), body);
            Platform.desktopFile().toFile().setExecutable(true, false);
            String written = Files.readString(Platform.desktopFile());
            if (!linuxDesktopMatches(written, script)) {
                throw new IOException(PatchbayLauncher.t("Could not register patchbay:// — desktop Exec is wrong: ")
                    + execLine(written));
            }
            try { run("update-desktop-database", Platform.desktopFile().getParent().toString()); }
            catch (IOException | InterruptedException ignored) { }
            try { run("xdg-mime", "default", "patchbay-launcher.desktop", "x-scheme-handler/patchbay"); }
            catch (IOException | InterruptedException ignored) { }
            return;
        }
        Path app = Platform.appBundle();
        if (app != null) {
            String ls = "/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister";
            if (Files.isExecutable(Path.of(ls))) run(ls, "-f", app.toString());
            Path plist = app.resolve("Contents/Info.plist");
            if (Files.isRegularFile(plist)) {
                String text = Files.readString(plist);
                if (!text.contains("<string>patchbay</string>") || !text.contains("CFBundleURLSchemes")) {
                    throw new IOException(PatchbayLauncher.t("Could not register patchbay:// — Info.plist is missing the patchbay URL type."));
                }
            }
        }
    }

    /**
     * Path of the app macOS would open for {@code patchbay://}, or null when unknown / not macOS.
     * Uses Launch Services (same answer as {@code open patchbay://…}).
     */
    static Path macosDefaultHandler() {
        if (!Platform.MAC) return null;
        try {
            Process p = new ProcessBuilder("/usr/bin/swift", "-e",
                "import Foundation; import CoreServices; "
                    + "let u = URL(string: \"patchbay://install\")!; "
                    + "var err: Unmanaged<CFError>?; "
                    + "if let app = LSCopyDefaultApplicationURLForURL(u as CFURL, .all, &err)?.takeRetainedValue() as URL? { "
                    + "print(app.path) }").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            if (p.waitFor() != 0 || out.isEmpty()) return null;
            Path path = Path.of(out);
            return Files.isDirectory(path) ? path : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Settings note when another .app (or a missing one) owns {@code patchbay://}.
     * Null when this copy is the default, or when we cannot tell (non-macOS / not in an .app).
     */
    static String otherHandlerMessage() {
        Path mine = Platform.appBundle();
        if (mine == null) {
            if (Platform.MAC) {
                return PatchbayLauncher.t("This copy is not inside a Patchbay Launcher.app, so macOS will not open patchbay:// links here. Use the app in Applications, or turn the switch on from that copy.");
            }
            return null;
        }
        Path def = macosDefaultHandler();
        if (def == null) return null;
        Path a = mine.toAbsolutePath().normalize();
        Path b = def.toAbsolutePath().normalize();
        if (a.equals(b)) return null;
        return PatchbayLauncher.t("Another app handles patchbay:// links (") + b + ")";
    }

    static void unregister() throws IOException, InterruptedException {
        if (Platform.WINDOWS) {
            removeWindows();
            return;
        }
        if (Platform.LINUX) {
            Path script = Platform.launcherExe();
            if (script != null && Files.isRegularFile(Platform.desktopFile())) {
                Files.writeString(Platform.desktopFile(), Platform.desktopEntry(script, Platform.desktopIcon()));
                Platform.desktopFile().toFile().setExecutable(true, false);
                try { run("update-desktop-database", Platform.desktopFile().getParent().toString()); }
                catch (IOException | InterruptedException ignored) { }
            }
        }
        // macOS: handling is gated in Java; Info.plist keeps CFBundleURLTypes for Launch Services delivery
    }

    /**
     * True when Install links is ON but the OS registration is missing, unquoted, or points elsewhere.
     * Safe to call on every OS; returns false when there is nothing to check (e.g. no launcher.exe yet).
     */
    static boolean needsRepair() {
        if (!enabled()) return false;
        try {
            if (Platform.WINDOWS) {
                Path exe = Platform.launcherExe();
                if (exe == null) return false;
                return windowsCommandBroken(readWindowsCommandQuiet(), exe);
            }
            if (Platform.LINUX) {
                Path script = Platform.launcherExe();
                if (script == null || !Files.isRegularFile(Platform.desktopFile())) return true;
                return !linuxDesktopMatches(Files.readString(Platform.desktopFile()), script)
                    || !Files.isRegularFile(script);
            }
            if (Platform.MAC) {
                Path app = Platform.appBundle();
                if (app == null) return false;
                Path plist = app.resolve("Contents/Info.plist");
                if (!Files.isRegularFile(plist)) return true;
                String text = Files.readString(plist);
                return !text.contains("<string>patchbay</string>") || !text.contains("CFBundleURLSchemes");
            }
        } catch (Exception e) {
            return true;
        }
        return false;
    }

    /**
     * Re-write the OS registration for the current exe/script/app.
     * Used for silent fix on startup / Settings, and by the “Install links: repair” button.
     */
    static void repair() throws IOException, InterruptedException {
        if (!enabled()) return;
        register();
    }

    /**
     * When Install links is ON and registration is wrong: try a silent rewrite.
     * @return null when healthy or repaired; a short status line when still broken (Settings can show a button).
     */
    static String ensureHealthyQuiet() {
        if (!enabled() || !needsRepair()) return null;
        try {
            repair();
            return needsRepair() ? PatchbayLauncher.t("Install links: repair") : null;
        } catch (Exception e) {
            return PatchbayLauncher.t("Install links: repair");
        }
    }

    private static void writeWindowsCommand(String commandValue) throws IOException, InterruptedException {
        if (windowsIo != null) {
            windowsIo.writeCommand(commandValue);
            return;
        }
        // Prefer EncodedCommand with a script that sets the value from Java via [char]34 construction.
        Path exe = Path.of(unwrapQuotedExe(commandValue));
        runPowershellEncoded(windowsRegCommand(exe));
    }

    private static String unwrapQuotedExe(String commandValue) {
        // "path" "%1" → path
        Matcher m = Pattern.compile("^\"(.*)\" \"%1\"$").matcher(commandValue);
        if (!m.matches()) throw new IllegalArgumentException(commandValue);
        return m.group(1);
    }

    private static String readWindowsCommand() throws IOException, InterruptedException {
        if (windowsIo != null) return windowsIo.readCommand();
        ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
            "-EncodedCommand", windowsEncodedCommand(windowsReadCommandScript()));
        Process p = pb.redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        int code = p.waitFor();
        if (code != 0) throw new IOException(out.isEmpty() ? "registry read failed" : out);
        return out;
    }

    private static String readWindowsCommandQuiet() {
        try { return readWindowsCommand(); }
        catch (Exception e) { return null; }
    }

    private static void removeWindows() throws IOException, InterruptedException {
        if (windowsIo != null) {
            windowsIo.remove();
            return;
        }
        runPowershellEncoded(windowsUnregCommand());
    }

    private static void runPowershellEncoded(String script) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
            "-EncodedCommand", windowsEncodedCommand(script));
        Process p = pb.redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IOException(out.strip().isEmpty() ? "powershell failed" : out.strip());
    }

    private static void run(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IOException(out.strip());
    }
}

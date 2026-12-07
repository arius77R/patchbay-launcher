import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * How the launcher's Patchbay panel talks to Patchbay: reads its state (mods, ticks, the Bitwig and its map) and runs
 * Load. Today that is ScriptBackend (Patchbay's files and its launch-bitwig script, what its own window uses); a
 * CliBackend (Patchbay's coming command line, "--json") can take its place without the panel changing.
 */
interface PatchbayBackend {
    /** For logs and reports: "script", later "cli". */
    String name();

    /** Patchbay's state as its window would show it. Blocks (Bitwig's version can take a moment): call it off the event thread. */
    State read() throws IOException;

    /**
     * Load: saves the ticks, prepares the ticked mods and starts Bitwig with them, as Load in Patchbay's window does.
     * Blocks until Patchbay's script ends; progress and its output go to the listener as they come.
     */
    Result launch(Map<String, Boolean> ticks, boolean debug, Listener listener) throws IOException;

    /** Debug Mode (traces) from the launcher: not yet. */
    boolean supportsDebug();

    /** The Patchbay install this backend works on; null when there is none. */
    default Path root() { return null; }

    /** One mod in Patchbay's mods folder. disabledInPatchbay: set aside with its "Disable Mod" (never loaded). */
    record ModRow(String id, String name, String version, boolean ticked, boolean bundled,
                  boolean disabledInPatchbay, Compat.State compat, String why) { }

    /** root: the Patchbay in use; bitwigExe null when the script's default is used; bitwig null when its version is unknown; map null without a map for it. */
    record State(Path root, String patchbay, Path bitwigExe, String bitwig, Compat.Target map,
                 List<ModRow> mods, boolean bitwigRunning, boolean windowOpen, boolean scriptPresent) { }

    interface Listener {
        /** A stage of the preparation; fraction 0..1, or below 0 when Patchbay says nothing about how far it got. */
        void stage(String label, double fraction);
        void log(String line);
    }

    /** exit: launch-bitwig's exit code; problem: what it means in words (null when it worked); log: its output's last lines. */
    record Result(int exit, String problem, List<String> log) {
        boolean ok() { return exit == 0; }
    }

    /**
     * The backend for a Patchbay install. Patchbay's command line isn't out yet: when it is, this asks it for
     * "version --json" and uses it when its format is one the launcher knows, the script otherwise.
     */
    static PatchbayBackend detect(Path root) {
        return new ScriptBackend(root);
    }
}

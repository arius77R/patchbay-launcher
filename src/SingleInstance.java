import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.Consumer;

/**
 * One launcher window: a loopback socket + lock file under the data folder. A second start that
 * carries a {@code patchbay://} link forwards it and exits; without a link it still forwards a
 * focus ping so the running window comes forward.
 */
final class SingleInstance implements Closeable {
    private SingleInstance() { }

    private static final String LOCK_NAME = "instance.lock";
    private static ServerSocket server;
    private static Path lockFile;

    /**
     * Tries to become the primary instance. When another instance holds the lock, sends
     * {@code message} (may be empty) and returns false. When this process is primary, starts a
     * listener that calls {@code onMessage} on each line received.
     */
    static synchronized boolean tryPrimary(Consumer<String> onMessage) {
        Path dir = PatchbayLauncher.data().resolve("run");
        try {
            Files.createDirectories(dir);
            lockFile = dir.resolve(LOCK_NAME);
            if (Files.isRegularFile(lockFile)) {
                String saved = Files.readString(lockFile).strip();
                int port = Integer.parseInt(saved);
                if (ping(port, "")) {
                    // lock is live — caller should forward and exit
                    return false;
                }
                Files.deleteIfExists(lockFile);
            }
            server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            Files.writeString(lockFile, String.valueOf(server.getLocalPort()));
            Thread t = new Thread(() -> acceptLoop(onMessage), "single-instance");
            t.setDaemon(true);
            t.start();
            return true;
        } catch (Exception e) {
            System.err.println("single-instance: " + e);
            return true; // fail open: allow start
        }
    }

    /** Forwards a message to the primary instance. Empty string = focus only. */
    static boolean forward(String message) {
        try {
            Path lock = PatchbayLauncher.data().resolve("run").resolve(LOCK_NAME);
            if (!Files.isRegularFile(lock)) return false;
            int port = Integer.parseInt(Files.readString(lock).strip());
            return ping(port, message == null ? "" : message);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean ping(int port, String message) {
        try (Socket s = new Socket(InetAddress.getByName("127.0.0.1"), port);
             OutputStream out = s.getOutputStream()) {
            out.write((message + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void acceptLoop(Consumer<String> onMessage) {
        while (server != null && !server.isClosed()) {
            try (Socket s = server.accept();
                 BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
                String line = in.readLine();
                if (onMessage != null) onMessage.accept(line == null ? "" : line);
            } catch (IOException closed) {
                if (server == null || server.isClosed()) break;
            }
        }
    }

    static synchronized void shutdown() {
        try {
            if (server != null) server.close();
        } catch (IOException ignored) { }
        server = null;
        try {
            if (lockFile != null) Files.deleteIfExists(lockFile);
        } catch (IOException ignored) { }
    }

    @Override public void close() { shutdown(); }
}

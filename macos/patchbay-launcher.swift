import AppKit
import Darwin
import Foundation

/**
 Native MacOS stub for Patchbay Launcher.

 A shell-script CFBundleExecutable + `java -jar` ends up as bundle id com.azul.zulu.java, so
 Launch Services / browsers activate the Dock tile without delivering patchbay:// (OpenURI never
 fires, and a second start exits before installing an OpenURI handler). This process keeps
 io.github.patchbay-launcher, receives URLs, starts start-jar (Java) as a child, and forwards
 further links through the launcher's single-instance socket.
 */
final class AppDelegate: NSObject, NSApplicationDelegate {
    private var child: Process?
    private var pending: [String] = []
    private var started = false
    private let macOSDir: URL

    init(macOSDir: URL) {
        self.macOSDir = macOSDir
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        for arg in CommandLine.arguments.dropFirst() where arg.lowercased().hasPrefix("patchbay:") {
            pending.append(arg)
        }
        // Launch Services often delivers patchbay:// after didFinishLaunching. Wait briefly so
        // application(_:open:) can fill pending before we forward-or-start (otherwise a second
        // start exits with an empty focus ping and the link is lost).
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) { [weak self] in
            self?.finishLaunch()
        }
    }

    func application(_ application: NSApplication, open urls: [URL]) {
        let links = urls.map(\.absoluteString).filter { $0.lowercased().hasPrefix("patchbay:") }
        guard !links.isEmpty else { return }
        if let child, child.isRunning {
            for link in links { _ = Self.forward(link) }
            NSApp.activate(ignoringOtherApps: true)
            return
        }
        pending.append(contentsOf: links)
        if started {
            if forwardExisting(pending) {
                NSApp.terminate(nil)
                return
            }
            startJava(args: pending)
            pending.removeAll()
        }
    }

    private func finishLaunch() {
        if forwardExisting(pending) {
            NSApp.terminate(nil)
            return
        }
        started = true
        startJava(args: pending)
        pending.removeAll()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        false
    }

    private func forwardExisting(_ links: [String]) -> Bool {
        if links.isEmpty {
            return Self.forward("")
        }
        var ok = false
        for link in links {
            if Self.forward(link) { ok = true }
        }
        return ok
    }

    private func startJava(args: [String]) {
        let startJar = macOSDir.appendingPathComponent("start-jar")
        guard FileManager.default.isExecutableFile(atPath: startJar.path) else {
            Self.alert("start-jar is missing from the application.")
            NSApp.terminate(nil)
            return
        }
        let process = Process()
        process.executableURL = startJar
        process.arguments = args
        process.environment = ProcessInfo.processInfo.environment.merging(
            ["PATCHBAY_LAUNCHER_HOSTED": "1"]
        ) { _, new in new }
        process.terminationHandler = { [weak self] _ in
            DispatchQueue.main.async {
                self?.child = nil
                NSApp.terminate(nil)
            }
        }
        do {
            try process.run()
            child = process
            NSApp.activate(ignoringOtherApps: true)
        } catch {
            Self.alert("Could not start Patchbay Launcher: \(error.localizedDescription)")
            NSApp.terminate(nil)
        }
    }

    /// Talks to Java SingleInstance (port in run/instance.lock). Empty message = focus only.
    @discardableResult
    static func forward(_ message: String) -> Bool {
        let lock = FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent("Library/Application Support/PatchbayLauncher/run/instance.lock")
        guard let portText = try? String(contentsOf: lock, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines),
              let port = UInt16(portText), port > 0 else { return false }
        var addr = sockaddr_in()
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = port.bigEndian
        addr.sin_addr = in_addr(s_addr: inet_addr("127.0.0.1"))
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return false }
        defer { close(fd) }
        let ok = withUnsafePointer(to: &addr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) == 0
            }
        }
        guard ok else { return false }
        let line = message + "\n"
        guard let data = line.data(using: .utf8) else { return true }
        data.withUnsafeBytes { raw in
            guard let base = raw.bindMemory(to: UInt8.self).baseAddress else { return }
            _ = send(fd, base, data.count, 0)
        }
        return true
    }

    static func alert(_ message: String) {
        let logDir = FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent("Library/Application Support/PatchbayLauncher/logs")
        try? FileManager.default.createDirectory(at: logDir, withIntermediateDirectories: true)
        let line = "\(ISO8601DateFormatter().string(from: Date())) ERROR: \(message)\n"
        let log = logDir.appendingPathComponent("launcher.log")
        if let handle = try? FileHandle(forWritingTo: log) {
            defer { try? handle.close() }
            _ = try? handle.seekToEnd()
            if let data = line.data(using: .utf8) { try? handle.write(contentsOf: data) }
        } else {
            try? line.write(to: log, atomically: true, encoding: .utf8)
        }
        let alert = NSAlert()
        alert.messageText = "Patchbay Launcher"
        alert.informativeText = message
        alert.alertStyle = .critical
        alert.runModal()
    }
}

@main
enum PatchbayLauncherStub {
    static func main() {
        let macOSDir = URL(fileURLWithPath: CommandLine.arguments[0]).resolvingSymlinksInPath().deletingLastPathComponent()
        let app = NSApplication.shared
        let delegate = AppDelegate(macOSDir: macOSDir)
        app.delegate = delegate
        // The Dock tile and the menu belong to the Java child (start-jar passes -Xdock).
        // A regular stub plus a regular JVM is the second Dock icon beside Patchbay Launcher.
        app.setActivationPolicy(.accessory)
        app.run()
    }
}

import UIKit

@UIApplicationMain
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        ensureDirectories()

        let nav = UINavigationController(rootViewController: LibraryViewController())
        nav.navigationBar.barStyle = .black
        nav.navigationBar.isTranslucent = false
        nav.navigationBar.barTintColor = UIColor(red: 0.14, green: 0.10, blue: 0.18, alpha: 1.0)
        nav.navigationBar.tintColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0)
        nav.navigationBar.titleTextAttributes = [
            .foregroundColor: UIColor(red: 1.0, green: 0.98, blue: 0.94, alpha: 1.0),
            .font: UIFont.boldSystemFont(ofSize: 18),
        ]

        let win = UIWindow(frame: UIScreen.main.bounds)
        win.backgroundColor = UIColor(red: 0.10, green: 0.08, blue: 0.13, alpha: 1.0)
        win.rootViewController = nav
        win.makeKeyAndVisible()
        self.window = win
        return true
    }

    func application(_ app: UIApplication, open url: URL, options: [UIApplication.OpenURLOptionsKey: Any] = [:]) -> Bool {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        let ext = url.pathExtension.lowercased()
        guard ["nds", "gba", "gb", "gbc", "sav", "dsv"].contains(ext) else { return false }
        let destDir = (ext == "sav" || ext == "dsv") ? AppPaths.savesDir : AppPaths.romsDir
        let dest = destDir.appendingPathComponent(url.lastPathComponent)
        try? FileManager.default.removeItem(at: dest)
        try? FileManager.default.copyItem(at: url, to: dest)
        NotificationCenter.default.post(name: .pfLibraryChanged, object: nil)
        return true
    }

    private func ensureDirectories() {
        let fm = FileManager.default
        try? fm.createDirectory(at: AppPaths.romsDir, withIntermediateDirectories: true, attributes: nil)
        try? fm.createDirectory(at: AppPaths.savesDir, withIntermediateDirectories: true, attributes: nil)
        try? fm.createDirectory(at: AppPaths.statesDir, withIntermediateDirectories: true, attributes: nil)
    }
}

enum AppPaths {
    static var docsDir: URL {
        FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }
    static var romsDir: URL { docsDir.appendingPathComponent("roms", isDirectory: true) }
    static var savesDir: URL { docsDir.appendingPathComponent("saves", isDirectory: true) }
    static var statesDir: URL { docsDir.appendingPathComponent("states", isDirectory: true) }

    static func saveURL(for romURL: URL) -> URL {
        let base = romURL.deletingPathExtension().lastPathComponent
        let beside = romURL.deletingPathExtension().appendingPathExtension("sav")
        if FileManager.default.fileExists(atPath: beside.path) { return beside }
        return savesDir.appendingPathComponent(base).appendingPathExtension("sav")
    }

    static func stateURL(for romURL: URL, coreTag: String) -> URL {
        let base = romURL.deletingPathExtension().lastPathComponent
        return statesDir.appendingPathComponent("\(base).\(coreTag).state")
    }
}

extension Notification.Name {
    static let pfLibraryChanged = Notification.Name("pfLibraryChanged")
}

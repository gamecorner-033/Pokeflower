import UIKit

final class LibraryViewController: UIViewController, UITableViewDataSource, UITableViewDelegate, UIDocumentPickerDelegate {
    private let tableView = UITableView(frame: .zero, style: .plain)
    private let coreSegment = UISegmentedControl(items: ["DSperate (Fast)", "melonDS"])
    private let emptyLabel = UILabel()
    private var roms: [URL] = []

    private let corePrefKey = "pf12.dsCore"
    private let validExtensions: Set<String> = ["nds", "gba", "gb", "gbc"]

    private var selectedDsCore: Int32 {
        return coreSegment.selectedSegmentIndex == 1 ? PK_NDS_CORE_MELONDS : PK_NDS_CORE_DSPERATE
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "POKEFLOWER"
        view.backgroundColor = UIColor(red: 0.10, green: 0.08, blue: 0.13, alpha: 1.0)

        navigationItem.leftBarButtonItem = UIBarButtonItem(
            title: "Online Hub",
            style: .plain,
            target: self,
            action: #selector(openOnlineHub)
        )
        navigationItem.rightBarButtonItem = UIBarButtonItem(
            barButtonSystemItem: .add,
            target: self,
            action: #selector(importRom)
        )

        setupHeaderAndTable()
        NotificationCenter.default.addObserver(self, selector: #selector(reloadRoms), name: .pfLibraryChanged, object: nil)
        reloadRoms()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        reloadRoms()
    }

    private func setupHeaderAndTable() {
        let bar = UIView()
        bar.backgroundColor = UIColor(red: 0.16, green: 0.12, blue: 0.21, alpha: 1.0)
        bar.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(bar)

        let lbl = UILabel()
        lbl.text = "DS Core:"
        lbl.textColor = UIColor(white: 0.85, alpha: 1.0)
        lbl.font = UIFont.systemFont(ofSize: 14, weight: .semibold)
        lbl.translatesAutoresizingMaskIntoConstraints = false
        bar.addSubview(lbl)

        coreSegment.selectedSegmentIndex = UserDefaults.standard.integer(forKey: corePrefKey)
        coreSegment.tintColor = UIColor(red: 0.91, green: 0.26, blue: 0.23, alpha: 1.0)
        coreSegment.addTarget(self, action: #selector(coreChanged), for: .valueChanged)
        coreSegment.translatesAutoresizingMaskIntoConstraints = false
        bar.addSubview(coreSegment)

        tableView.backgroundColor = .clear
        tableView.separatorColor = UIColor(white: 1.0, alpha: 0.10)
        tableView.dataSource = self
        tableView.delegate = self
        tableView.tableFooterView = UIView()
        tableView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(tableView)

        emptyLabel.text = "No ROMs found.\n\nTap + to import .nds / .gba / .gbc files,\nor drop them into Files → On My iPad → PokeFlower → roms."
        emptyLabel.textColor = UIColor(white: 0.65, alpha: 1.0)
        emptyLabel.font = UIFont.systemFont(ofSize: 15)
        emptyLabel.numberOfLines = 0
        emptyLabel.textAlignment = .center
        emptyLabel.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(emptyLabel)

        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            bar.topAnchor.constraint(equalTo: safe.topAnchor),
            bar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            bar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            bar.heightAnchor.constraint(equalToConstant: 48),

            lbl.leadingAnchor.constraint(equalTo: bar.leadingAnchor, constant: 16),
            lbl.centerYAnchor.constraint(equalTo: bar.centerYAnchor),

            coreSegment.leadingAnchor.constraint(equalTo: lbl.trailingAnchor, constant: 12),
            coreSegment.trailingAnchor.constraint(lessThanOrEqualTo: bar.trailingAnchor, constant: -16),
            coreSegment.centerYAnchor.constraint(equalTo: bar.centerYAnchor),

            tableView.topAnchor.constraint(equalTo: bar.bottomAnchor),
            tableView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            tableView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            tableView.bottomAnchor.constraint(equalTo: view.bottomAnchor),

            emptyLabel.centerXAnchor.constraint(equalTo: tableView.centerXAnchor),
            emptyLabel.centerYAnchor.constraint(equalTo: tableView.centerYAnchor),
            emptyLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 32),
            emptyLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -32),
        ])
    }

    @objc private func coreChanged() {
        UserDefaults.standard.set(coreSegment.selectedSegmentIndex, forKey: corePrefKey)
    }

    @objc private func reloadRoms() {
        let fm = FileManager.default
        var found: [URL] = []
        for dir in [AppPaths.romsDir, AppPaths.docsDir] {
            if let items = try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.fileSizeKey], options: [.skipsHiddenFiles]) {
                for url in items where validExtensions.contains(url.pathExtension.lowercased()) {
                    if !found.contains(where: { $0.lastPathComponent == url.lastPathComponent }) {
                        found.append(url)
                    }
                }
            }
        }
        roms = found.sorted { $0.lastPathComponent.localizedCaseInsensitiveCompare($1.lastPathComponent) == .orderedAscending }
        emptyLabel.isHidden = !roms.isEmpty
        tableView.reloadData()
    }

    @objc private func importRom() {
        // iOS 12 native document picker (no UniformTypeIdentifiers / UTType needed).
        let picker = UIDocumentPickerViewController(documentTypes: ["public.data", "public.item"], in: .import)
        picker.delegate = self
        picker.allowsMultipleSelection = true
        present(picker, animated: true, completion: nil)
    }

    @objc private func openOnlineHub() {
        let hub = OnlineHubViewController()
        let nav = UINavigationController(rootViewController: hub)
        nav.navigationBar.barStyle = .black
        nav.navigationBar.isTranslucent = false
        nav.navigationBar.barTintColor = UIColor(red: 0.14, green: 0.10, blue: 0.18, alpha: 1.0)
        nav.navigationBar.tintColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0)
        present(nav, animated: true, completion: nil)
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        let fm = FileManager.default
        for url in urls {
            let ext = url.pathExtension.lowercased()
            let destDir = (ext == "sav" || ext == "dsv") ? AppPaths.savesDir : AppPaths.romsDir
            let dest = destDir.appendingPathComponent(url.lastPathComponent)
            try? fm.removeItem(at: dest)
            try? fm.copyItem(at: url, to: dest)
        }
        reloadRoms()
    }

    func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
        return roms.count
    }

    func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = tableView.dequeueReusableCell(withIdentifier: "rom") ?? UITableViewCell(style: .subtitle, reuseIdentifier: "rom")
        let url = roms[indexPath.row]
        let ext = url.pathExtension.uppercased()
        let sizeMB = ((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) / (1024 * 1024)
        cell.backgroundColor = .clear
        cell.textLabel?.text = url.deletingPathExtension().lastPathComponent
        cell.textLabel?.textColor = UIColor(red: 1.0, green: 0.98, blue: 0.94, alpha: 1.0)
        cell.textLabel?.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        cell.detailTextLabel?.text = "\(ext) • \(max(1, sizeMB)) MB"
        cell.detailTextLabel?.textColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 0.9)
        cell.accessoryType = .disclosureIndicator
        return cell
    }

    func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        tableView.deselectRow(at: indexPath, animated: true)
        let rom = roms[indexPath.row]
        let vc = GameViewController(romURL: rom, dsCore: selectedDsCore)
        vc.modalPresentationStyle = .fullScreen
        present(vc, animated: true, completion: nil)
    }
}

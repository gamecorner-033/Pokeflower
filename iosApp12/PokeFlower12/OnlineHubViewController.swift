import UIKit

final class OnlineHubViewController: UIViewController, UITableViewDataSource, UITableViewDelegate {
    private let hubBase = "http://150.136.49.161"
    private let onClose: (() -> Void)?

    private let session: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 8
        cfg.timeoutIntervalForResource = 10
        cfg.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: cfg)
    }()

    private var activeTask: URLSessionDataTask?
    private let statusLabel = UILabel()
    private let tabSegment = UISegmentedControl(items: ["Lobby", "E4 / Board", "GTS", "PokeStore"])
    private let gameSegment = UISegmentedControl(items: ["HG Reloaded", "Boundless B2", "Quetzal", "All"])
    private let tableView = UITableView(frame: .zero, style: .plain)
    private let refresh = UIRefreshControl()

    private struct HubRow {
        let title: String
        let subtitle: String
        let playerId: String?
        let trainerName: String?
    }
    private var rows: [HubRow] = []

    private var myPlayerId: String {
        let key = "pf12_player_id"
        if let saved = UserDefaults.standard.string(forKey: key), !saved.isEmpty { return saved }
        let fresh = "ios12_" + String(UUID().uuidString.prefix(8)).lowercased()
        UserDefaults.standard.set(fresh, forKey: key)
        return fresh
    }

    private var myTrainerName: String {
        get { UserDefaults.standard.string(forKey: "pf12_trainer_name") ?? "iPad Trainer" }
        set { UserDefaults.standard.set(newValue, forKey: "pf12_trainer_name") }
    }

    init(onClose: (() -> Void)? = nil) {
        self.onClose = onClose
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) not supported") }

    deinit {
        activeTask?.cancel()
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "POKEFLOWER ONLINE"
        view.backgroundColor = UIColor(red: 0.10, green: 0.08, blue: 0.13, alpha: 1.0)
        navigationItem.leftBarButtonItem = UIBarButtonItem(title: "Name", style: .plain, target: self, action: #selector(editNameTapped))
        navigationItem.rightBarButtonItem = UIBarButtonItem(barButtonSystemItem: .done, target: self, action: #selector(closeTapped))

        statusLabel.text = "Connecting to PokeFlower Hub..."
        statusLabel.textColor = UIColor(red: 0.65, green: 0.90, blue: 0.72, alpha: 1.0)
        statusLabel.font = UIFont.systemFont(ofSize: 12, weight: .medium)
        statusLabel.textAlignment = .center
        statusLabel.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(statusLabel)

        tabSegment.selectedSegmentIndex = 0
        tabSegment.tintColor = UIColor(red: 0.90, green: 0.27, blue: 0.27, alpha: 1.0)
        tabSegment.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        tabSegment.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(tabSegment)

        gameSegment.selectedSegmentIndex = 3
        gameSegment.tintColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0)
        gameSegment.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        gameSegment.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(gameSegment)

        tableView.backgroundColor = .clear
        tableView.separatorColor = UIColor(white: 1.0, alpha: 0.12)
        tableView.dataSource = self
        tableView.delegate = self
        tableView.tableFooterView = UIView()
        refresh.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        tableView.refreshControl = refresh
        tableView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(tableView)

        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            statusLabel.topAnchor.constraint(equalTo: safe.topAnchor, constant: 6),
            statusLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 12),
            statusLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -12),

            tabSegment.topAnchor.constraint(equalTo: statusLabel.bottomAnchor, constant: 6),
            tabSegment.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 12),
            tabSegment.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -12),

            gameSegment.topAnchor.constraint(equalTo: tabSegment.bottomAnchor, constant: 8),
            gameSegment.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 12),
            gameSegment.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -12),

            tableView.topAnchor.constraint(equalTo: gameSegment.bottomAnchor, constant: 8),
            tableView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            tableView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            tableView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])

        sendHeartbeat { [weak self] in
            self?.reloadData()
        }
    }

    @objc private func closeTapped() {
        activeTask?.cancel()
        dismiss(animated: true) { [weak self] in self?.onClose?() }
    }

    @objc private func editNameTapped() {
        let alert = UIAlertController(title: "Trainer Name", message: "Shown to other players in the Online Lobby", preferredStyle: .alert)
        alert.addTextField { [weak self] tf in
            tf.text = self?.myTrainerName
            tf.placeholder = "Trainer Name"
        }
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        alert.addAction(UIAlertAction(title: "Save", style: .default) { [weak self] _ in
            guard let self = self else { return }
            let raw = alert.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !raw.isEmpty {
                self.myTrainerName = String(raw.prefix(12))
                self.sendHeartbeat { self.reloadData() }
            }
        })
        present(alert, animated: true)
    }

    private func sendHeartbeat(done: (() -> Void)? = nil) {
        guard let url = URL(string: "\(hubBase)/api/v1/heartbeat") else { done?(); return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let payload: [String: Any] = [
            "player_id": myPlayerId,
            "trainer_name": myTrainerName,
            "game_id": "hgreloaded",
            "status": "ONLINE",
            "platform": "ios12",
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)
        session.dataTask(with: req) { _, _, _ in
            DispatchQueue.main.async { done?() }
        }.resume()
    }

    @objc private func reloadData() {
        // Capture all UIKit state on the MAIN THREAD (touching UISegmentedControl off-main freezes iOS 12!)
        let tab = tabSegment.selectedSegmentIndex
        let gameIdx = gameSegment.selectedSegmentIndex
        let pid = myPlayerId
        let tname = myTrainerName

        let gameParam: String
        switch gameIdx {
        case 0: gameParam = "hgreloaded"
        case 1: gameParam = "boundless_black2"
        case 2: gameParam = "quetzal"
        default: gameParam = "all"
        }

        let endpoint: String
        switch tab {
        case 0: endpoint = "\(hubBase)/api/v1/lobby?player_id=\(pid)&game=\(gameParam)"
        case 1: endpoint = "\(hubBase)/api/v1/leaderboard?game=\(gameParam)&sort=e4"
        case 2: endpoint = "\(hubBase)/api/v1/gts"
        default: endpoint = "\(hubBase)/api/v1/bank?player_id=\(pid)"
        }

        activeTask?.cancel()
        statusLabel.text = "Syncing (\(tname))..."

        guard let url = URL(string: endpoint) else { return }
        let task = session.dataTask(with: url) { [weak self] data, resp, err in
            if let urlErr = err as? URLError, urlErr.code == .cancelled { return }
            var parsed: [HubRow] = []
            var banner = "Connected • \(tname)"

            if let data = data,
               let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] {
                if tab == 2 {
                    let list = (obj["listings"] as? [[String: Any]]) ?? []
                    for item in list {
                        let sp = (item["offer_species"] as? Int) ?? 0
                        let lv = (item["offer_level"] as? Int) ?? 1
                        let sh = ((item["offer_shiny"] as? Bool) ?? false) ? " ★" : ""
                        let tr = (item["trainer_name"] as? String) ?? "Trainer"
                        let want = (item["want_species"] as? Int) ?? 0
                        let src = (item["source_game"] as? String) ?? "hgreloaded"
                        parsed.append(HubRow(
                            title: "Species #\(sp) Lv.\(lv)\(sh)  [\(src)]",
                            subtitle: "Trainer: \(tr) • Wants: \(want > 0 ? "#\(want)" : "Any")",
                            playerId: nil, trainerName: nil
                        ))
                    }
                    if parsed.isEmpty {
                        parsed.append(HubRow(title: "No GTS listings yet", subtitle: "Deposit Pokémon from HG Reloaded or Boundless Black 2", playerId: nil, trainerName: nil))
                    }
                } else if tab == 3 {
                    let list = (obj["mons"] as? [[String: Any]]) ?? []
                    for item in list {
                        let sp = (item["species"] as? Int) ?? 0
                        let lv = (item["level"] as? Int) ?? 1
                        let sh = ((item["shiny"] as? Bool) ?? false) ? " ★" : ""
                        let src = (item["source_game"] as? String) ?? "hgreloaded"
                        let legal = (item["legal_status"] as? String) ?? "LEGAL"
                        parsed.append(HubRow(
                            title: "Species #\(sp) Lv.\(lv)\(sh)  [\(src)]",
                            subtitle: "PokeStore Cloud • Status: \(legal)",
                            playerId: nil, trainerName: nil
                        ))
                    }
                    if parsed.isEmpty {
                        parsed.append(HubRow(title: "PokeStore is empty", subtitle: "Deposit or generate Pokémon from PokeFlower to see them here", playerId: nil, trainerName: nil))
                    }
                } else {
                    let list = (obj["players"] as? [[String: Any]])
                        ?? (obj["leaderboard"] as? [[String: Any]])
                        ?? (obj["entries"] as? [[String: Any]]) ?? []
                    for item in list {
                        let name = (item["trainer_name"] as? String) ?? (item["name"] as? String) ?? "Trainer"
                        let pId = (item["player_id"] as? String)
                        let game = (item["game_id"] as? String) ?? (item["game"] as? String) ?? ""
                        let badges = (item["badge_count"] as? Int) ?? (item["badges"] as? Int) ?? 0
                        let wins = (item["battle_wins"] as? Int) ?? (item["wins"] as? Int) ?? 0
                        let e4 = (item["elite4_clears"] as? Int) ?? 0
                        let e4mv = (item["elite4_best_moves"] as? Int) ?? 0
                        let tapHint = (tab == 0 && pId != nil && pId != pid) ? " • Tap to Challenge" : ""
                        parsed.append(HubRow(
                            title: "\(name) [\(game)]",
                            subtitle: "E4: \(e4) (\(e4mv) mv) • Badges: \(badges) • Wins: \(wins)\(tapHint)",
                            playerId: pId, trainerName: name
                        ))
                    }
                    if parsed.isEmpty {
                        parsed.append(HubRow(title: "No trainers listed yet", subtitle: "Connect from HeartGold Reloaded or Boundless Black 2", playerId: nil, trainerName: nil))
                    }
                }
            } else {
                let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                banner = "Offline (HTTP \(code))"
                parsed.append(HubRow(title: "Hub unreachable", subtitle: err?.localizedDescription ?? "Check Wi-Fi connection", playerId: nil, trainerName: nil))
            }

            DispatchQueue.main.async {
                guard let self = self else { return }
                self.statusLabel.text = banner
                self.rows = parsed
                self.refresh.endRefreshing()
                self.tableView.reloadData()
            }
        }
        activeTask = task
        task.resume()
    }

    func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int { return rows.count }

    func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = tableView.dequeueReusableCell(withIdentifier: "hub") ?? UITableViewCell(style: .subtitle, reuseIdentifier: "hub")
        let row = rows[indexPath.row]
        cell.backgroundColor = .clear
        cell.textLabel?.text = row.title
        cell.textLabel?.textColor = UIColor(red: 1.0, green: 0.98, blue: 0.94, alpha: 1.0)
        cell.textLabel?.font = UIFont.systemFont(ofSize: 15, weight: .semibold)
        cell.detailTextLabel?.text = row.subtitle
        cell.detailTextLabel?.textColor = UIColor(red: 0.65, green: 0.90, blue: 0.72, alpha: 0.95)
        cell.selectionStyle = (row.playerId != nil && row.playerId != myPlayerId) ? .gray : .none
        return cell
    }

    func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        tableView.deselectRow(at: indexPath, animated: true)
        guard tabSegment.selectedSegmentIndex == 0 else { return }
        let row = rows[indexPath.row]
        guard let targetId = row.playerId, targetId != myPlayerId, let targetName = row.trainerName else { return }
        guard let url = URL(string: "\(hubBase)/api/v1/battle/challenge") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let payload: [String: Any] = [
            "from_id": myPlayerId,
            "to_id": targetId,
            "game_id": "hgreloaded",
            "format": "SINGLES",
            "level_rule": "LV50",
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)
        statusLabel.text = "Challenging \(targetName)..."
        session.dataTask(with: req) { [weak self] _, _, err in
            DispatchQueue.main.async {
                self?.statusLabel.text = (err == nil) ? "Challenge sent to \(targetName)!" : "Challenge failed"
            }
        }.resume()
    }
}

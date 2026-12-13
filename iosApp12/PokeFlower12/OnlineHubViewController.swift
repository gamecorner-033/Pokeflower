import UIKit

final class OnlineHubViewController: UIViewController, UITableViewDataSource {
    private let hubBase = "http://150.136.49.161:8788"
    private let onClose: (() -> Void)?

    private let tabSegment = UISegmentedControl(items: ["Lobby", "Leaderboard"])
    private let gameSegment = UISegmentedControl(items: ["HG Reloaded", "Boundless B2", "All"])
    private let tableView = UITableView(frame: .zero, style: .plain)
    private let refresh = UIRefreshControl()
    private var rows: [(title: String, subtitle: String)] = []

    init(onClose: (() -> Void)? = nil) {
        self.onClose = onClose
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) not supported") }

    override func viewDidLoad() {
        super.viewDidLoad()
        title = "ONLINE HUB"
        view.backgroundColor = UIColor(red: 0.10, green: 0.08, blue: 0.13, alpha: 1.0)
        navigationItem.rightBarButtonItem = UIBarButtonItem(barButtonSystemItem: .done, target: self, action: #selector(closeTapped))

        tabSegment.selectedSegmentIndex = 0
        tabSegment.tintColor = UIColor(red: 0.25, green: 0.78, blue: 0.45, alpha: 1.0)
        tabSegment.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        tabSegment.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(tabSegment)

        gameSegment.selectedSegmentIndex = 0
        gameSegment.tintColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0)
        gameSegment.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        gameSegment.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(gameSegment)

        tableView.backgroundColor = .clear
        tableView.separatorColor = UIColor(white: 1.0, alpha: 0.12)
        tableView.dataSource = self
        tableView.tableFooterView = UIView()
        refresh.addTarget(self, action: #selector(reloadData), for: .valueChanged)
        tableView.refreshControl = refresh
        tableView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(tableView)

        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            tabSegment.topAnchor.constraint(equalTo: safe.topAnchor, constant: 10),
            tabSegment.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 16),
            tabSegment.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -16),

            gameSegment.topAnchor.constraint(equalTo: tabSegment.bottomAnchor, constant: 8),
            gameSegment.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 16),
            gameSegment.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -16),

            tableView.topAnchor.constraint(equalTo: gameSegment.bottomAnchor, constant: 8),
            tableView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            tableView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            tableView.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])

        reloadData()
    }

    @objc private func closeTapped() {
        dismiss(animated: true) { [weak self] in self?.onClose?() }
    }

    @objc private func reloadData() {
        let gameParam: String
        switch gameSegment.selectedSegmentIndex {
        case 0: gameParam = "hgreloaded"
        case 1: gameParam = "boundless_black2"
        default: gameParam = "all"
        }
        let endpoint = tabSegment.selectedSegmentIndex == 0
            ? "\(hubBase)/api/v1/lobby?game=\(gameParam)"
            : "\(hubBase)/api/v1/leaderboard?game=\(gameParam)&sort=badges"

        guard let url = URL(string: endpoint) else { return }
        URLSession.shared.dataTask(with: url) { [weak self] data, _, err in
            var parsed: [(String, String)] = []
            if let data = data,
               let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] {
                let list = (obj["players"] as? [[String: Any]]) ?? (obj["entries"] as? [[String: Any]]) ?? []
                for item in list {
                    let name = (item["trainer_name"] as? String) ?? (item["name"] as? String) ?? "Trainer"
                    let game = (item["game_id"] as? String) ?? (item["game"] as? String) ?? ""
                    let badges = (item["badges"] as? Int) ?? 0
                    let wins = (item["wins"] as? Int) ?? 0
                    let dex = (item["dex_caught"] as? Int) ?? (item["dex"] as? Int) ?? 0
                    parsed.append(("\(name) [\(game)]", "Badges: \(badges) • Wins: \(wins) • Dex: \(dex)"))
                }
                if parsed.isEmpty {
                    parsed.append(("No trainers listed yet", "Connect from HeartGold Reloaded or Boundless Black 2"))
                }
            } else {
                parsed.append(("Offline / Hub unreachable", err?.localizedDescription ?? "Check Wi-Fi connection"))
            }
            DispatchQueue.main.async {
                self?.rows = parsed
                self?.refresh.endRefreshing()
                self?.tableView.reloadData()
            }
        }.resume()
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
        cell.selectionStyle = .none
        return cell
    }
}

import AVFoundation
import GameController
import UIKit

final class GameViewController: UIViewController {
    private let romURL: URL
    private let saveURL: URL
    private let dsCore: Int32
    private var isNds = false

    private let topScreenView = UIView()
    private let bottomScreenView = UIView()
    private let statusLabel = UILabel()
    private let ffButton = UIButton(type: .system)

    private var emuThread: Thread?
    private var running = false
    private var paused = false
    private var fastForward = false
    private var pendingSaveState = false
    private var pendingLoadState = false

    private let inputLock = NSLock()
    private var touchKeys: UInt32 = 0
    private var stylusDown = false
    private var stylusX: Int32 = 0
    private var stylusY: Int32 = 0

    // Audio (iOS 12 native AVAudioEngine)
    private let audioEngine = AVAudioEngine()
    private let playerNode = AVAudioPlayerNode()
    private let audioFormat = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 48000, channels: 2, interleaved: false)!

    init(romURL: URL, dsCore: Int32) {
        self.romURL = romURL
        self.saveURL = AppPaths.saveURL(for: romURL)
        self.dsCore = dsCore
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) not supported") }

    override var prefersStatusBarHidden: Bool { return true }
    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { return .all }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        isNds = romURL.pathExtension.lowercased() == "nds"
        setupUI()
        setupAudio()
        startEmulation()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        stopEmulation()
    }

    private func setupUI() {
        let topBar = UIView()
        topBar.backgroundColor = UIColor(red: 0.12, green: 0.09, blue: 0.16, alpha: 0.95)
        topBar.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(topBar)

        let closeBtn = makeBarButton("Close", action: #selector(closeGame))
        ffButton.setTitle("1x", for: .normal)
        ffButton.setTitleColor(UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0), for: .normal)
        ffButton.titleLabel?.font = UIFont.boldSystemFont(ofSize: 14)
        ffButton.addTarget(self, action: #selector(toggleFF), for: .touchUpInside)
        let saveBtn = makeBarButton("Save", action: #selector(requestSaveState))
        let loadBtn = makeBarButton("Load", action: #selector(requestLoadState))
        let hubBtn = makeBarButton("Online", action: #selector(openHub))

        statusLabel.text = romURL.deletingPathExtension().lastPathComponent
        statusLabel.textColor = UIColor(white: 0.85, alpha: 1.0)
        statusLabel.font = UIFont.systemFont(ofSize: 13, weight: .medium)
        statusLabel.lineBreakMode = .byTruncatingTail

        let barStack = UIStackView(arrangedSubviews: [closeBtn, statusLabel, ffButton, saveBtn, loadBtn, hubBtn])
        barStack.axis = .horizontal
        barStack.spacing = 12
        barStack.alignment = .center
        barStack.translatesAutoresizingMaskIntoConstraints = false
        topBar.addSubview(barStack)

        for screen in [topScreenView, bottomScreenView] {
            screen.backgroundColor = .black
            screen.layer.magnificationFilter = .nearest
            screen.layer.minificationFilter = .linear
            screen.contentMode = .scaleAspectFit
            screen.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(screen)
        }
        bottomScreenView.isHidden = !isNds
        bottomScreenView.isUserInteractionEnabled = isNds

        let controlsView = buildTouchControls()
        controlsView.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(controlsView)

        let safe = view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            topBar.topAnchor.constraint(equalTo: safe.topAnchor),
            topBar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            topBar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            topBar.heightAnchor.constraint(equalToConstant: 40),

            barStack.leadingAnchor.constraint(equalTo: topBar.leadingAnchor, constant: 12),
            barStack.trailingAnchor.constraint(equalTo: topBar.trailingAnchor, constant: -12),
            barStack.topAnchor.constraint(equalTo: topBar.topAnchor),
            barStack.bottomAnchor.constraint(equalTo: topBar.bottomAnchor),

            controlsView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            controlsView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            controlsView.bottomAnchor.constraint(equalTo: safe.bottomAnchor),
            controlsView.heightAnchor.constraint(equalToConstant: 190),
        ])

        if isNds {
            let screenStack = UIStackView(arrangedSubviews: [topScreenView, bottomScreenView])
            screenStack.axis = .vertical
            screenStack.distribution = .fillEqually
            screenStack.spacing = 4
            screenStack.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(screenStack)
            NSLayoutConstraint.activate([
                screenStack.topAnchor.constraint(equalTo: topBar.bottomAnchor, constant: 4),
                screenStack.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 8),
                screenStack.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -8),
                screenStack.bottomAnchor.constraint(equalTo: controlsView.topAnchor, constant: -4),
            ])
        } else {
            NSLayoutConstraint.activate([
                topScreenView.topAnchor.constraint(equalTo: topBar.bottomAnchor, constant: 8),
                topScreenView.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 8),
                topScreenView.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -8),
                topScreenView.bottomAnchor.constraint(equalTo: controlsView.topAnchor, constant: -8),
            ])
        }
    }

    private func makeBarButton(_ title: String, action: Selector) -> UIButton {
        let b = UIButton(type: .system)
        b.setTitle(title, for: .normal)
        b.setTitleColor(UIColor(red: 1.0, green: 0.98, blue: 0.94, alpha: 1.0), for: .normal)
        b.titleLabel?.font = UIFont.boldSystemFont(ofSize: 14)
        b.addTarget(self, action: action, for: .touchUpInside)
        return b
    }

    private func buildTouchControls() -> UIView {
        let container = UIView()
        container.backgroundColor = UIColor(red: 0.08, green: 0.06, blue: 0.10, alpha: 0.92)

        // Left D-Pad + L
        let leftBase = UIView()
        leftBase.translatesAutoresizingMaskIntoConstraints = false
        container.addSubview(leftBase)
        let rightBase = UIView()
        rightBase.translatesAutoresizingMaskIntoConstraints = false
        container.addSubview(rightBase)
        let midBase = UIView()
        midBase.translatesAutoresizingMaskIntoConstraints = false
        container.addSubview(midBase)

        NSLayoutConstraint.activate([
            leftBase.leadingAnchor.constraint(equalTo: container.leadingAnchor, constant: 16),
            leftBase.centerYAnchor.constraint(equalTo: container.centerYAnchor),
            leftBase.widthAnchor.constraint(equalToConstant: 156),
            leftBase.heightAnchor.constraint(equalToConstant: 170),

            rightBase.trailingAnchor.constraint(equalTo: container.trailingAnchor, constant: -16),
            rightBase.centerYAnchor.constraint(equalTo: container.centerYAnchor),
            rightBase.widthAnchor.constraint(equalToConstant: 156),
            rightBase.heightAnchor.constraint(equalToConstant: 170),

            midBase.centerXAnchor.constraint(equalTo: container.centerXAnchor),
            midBase.bottomAnchor.constraint(equalTo: container.bottomAnchor, constant: -14),
            midBase.widthAnchor.constraint(equalToConstant: 160),
            midBase.heightAnchor.constraint(equalToConstant: 36),
        ])

        func addBtn(to host: UIView, _ title: String, key: UInt32, frame: CGRect) {
            let b = KeyButton(title: title, keyMask: key) { [weak self] mask, down in
                guard let self = self else { return }
                self.inputLock.lock()
                if down { self.touchKeys |= mask } else { self.touchKeys &= ~mask }
                self.inputLock.unlock()
            }
            b.frame = frame
            host.addSubview(b)
        }

        addBtn(to: leftBase, "L", key: UInt32(PK_API_KEY_L), frame: CGRect(x: 4, y: 0, width: 64, height: 30))
        addBtn(to: leftBase, "▲", key: UInt32(PK_API_KEY_UP), frame: CGRect(x: 52, y: 36, width: 50, height: 42))
        addBtn(to: leftBase, "▼", key: UInt32(PK_API_KEY_DOWN), frame: CGRect(x: 52, y: 122, width: 50, height: 42))
        addBtn(to: leftBase, "◀", key: UInt32(PK_API_KEY_LEFT), frame: CGRect(x: 4, y: 78, width: 50, height: 44))
        addBtn(to: leftBase, "▶", key: UInt32(PK_API_KEY_RIGHT), frame: CGRect(x: 100, y: 78, width: 50, height: 44))

        addBtn(to: rightBase, "R", key: UInt32(PK_API_KEY_R), frame: CGRect(x: 88, y: 0, width: 64, height: 30))
        addBtn(to: rightBase, "X", key: UInt32(PK_API_KEY_X), frame: CGRect(x: 52, y: 36, width: 50, height: 42))
        addBtn(to: rightBase, "B", key: UInt32(PK_API_KEY_B), frame: CGRect(x: 52, y: 122, width: 50, height: 42))
        addBtn(to: rightBase, "Y", key: UInt32(PK_API_KEY_Y), frame: CGRect(x: 4, y: 78, width: 50, height: 44))
        addBtn(to: rightBase, "A", key: UInt32(PK_API_KEY_A), frame: CGRect(x: 100, y: 78, width: 50, height: 44))

        addBtn(to: midBase, "SEL", key: UInt32(PK_API_KEY_SELECT), frame: CGRect(x: 0, y: 0, width: 72, height: 34))
        addBtn(to: midBase, "START", key: UInt32(PK_API_KEY_START), frame: CGRect(x: 84, y: 0, width: 76, height: 34))

        return container
    }

    // DS Stylus Touch handling on bottomScreenView
    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) { updateStylus(touches, down: true) }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) { updateStylus(touches, down: true) }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { updateStylus(touches, down: false) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { updateStylus(touches, down: false) }

    private func updateStylus(_ touches: Set<UITouch>, down: Bool) {
        guard isNds, let t = touches.first else { return }
        let pt = t.location(in: bottomScreenView)
        let bounds = bottomScreenView.bounds
        guard bounds.width > 1, bounds.height > 1 else { return }
        let inside = bounds.contains(pt)
        inputLock.lock()
        if down && inside {
            stylusDown = true
            stylusX = Int32(max(0, min(255, Int((pt.x / bounds.width) * 256.0))))
            stylusY = Int32(max(0, min(191, Int((pt.y / bounds.height) * 192.0))))
        } else if !down {
            stylusDown = false
        }
        inputLock.unlock()
    }

    private func setupAudio() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
        try? session.setActive(true, options: [])
        audioEngine.attach(playerNode)
        audioEngine.connect(playerNode, to: audioEngine.mainMixerNode, format: audioFormat)
        try? audioEngine.start()
        playerNode.play()
    }

    private func startEmulation() {
        running = true
        let t = Thread { [weak self] in self?.emulationLoop() }
        t.stackSize = 4 * 1024 * 1024
        t.qualityOfService = .userInteractive
        t.name = "pokeflower-emu"
        emuThread = t
        t.start()
    }

    private func stopEmulation() {
        running = false
        playerNode.stop()
        audioEngine.stop()
    }

    private func pollControllerKeys() -> UInt32 {
        var mask: UInt32 = 0
        for c in GCController.controllers() {
            guard let pad = c.extendedGamepad else { continue }
            if pad.buttonA.isPressed { mask |= UInt32(PK_API_KEY_A) }
            if pad.buttonB.isPressed { mask |= UInt32(PK_API_KEY_B) }
            if pad.buttonX.isPressed { mask |= UInt32(PK_API_KEY_X) }
            if pad.buttonY.isPressed { mask |= UInt32(PK_API_KEY_Y) }
            if pad.leftShoulder.isPressed { mask |= UInt32(PK_API_KEY_L) }
            if pad.rightShoulder.isPressed { mask |= UInt32(PK_API_KEY_R) }
            if pad.dpad.up.isPressed || pad.leftThumbstick.yAxis.value > 0.4 { mask |= UInt32(PK_API_KEY_UP) }
            if pad.dpad.down.isPressed || pad.leftThumbstick.yAxis.value < -0.4 { mask |= UInt32(PK_API_KEY_DOWN) }
            if pad.dpad.left.isPressed || pad.leftThumbstick.xAxis.value < -0.4 { mask |= UInt32(PK_API_KEY_LEFT) }
            if pad.dpad.right.isPressed || pad.leftThumbstick.xAxis.value > 0.4 { mask |= UInt32(PK_API_KEY_RIGHT) }
        }
        return mask
    }

    private func emulationLoop() {
        let romC = romURL.path
        let savC = saveURL.path
        let ok: Bool
        if isNds {
            pk_nds_set_core(dsCore)
            ok = pk_nds_init(romC, savC, PK_API_SAMPLE_RATE)
        } else {
            ok = pk_api_init(romC, savC)
        }
        guard ok else {
            DispatchQueue.main.async { [weak self] in
                self?.statusLabel.text = "Failed to load ROM"
            }
            return
        }

        let coreTag = isNds ? (dsCore == PK_NDS_CORE_MELONDS ? "melonds" : "dsperate") : "mgba"
        let statePath = AppPaths.stateURL(for: romURL, coreTag: coreTag).path
        var audioBuf = [Int16](repeating: 0, count: 4096)
        let frameNanos: UInt64 = 16_666_667

        while running {
            if paused {
                Thread.sleep(forTimeInterval: 0.02)
                continue
            }
            let t0 = DispatchTime.now().uptimeNanoseconds

            if pendingSaveState {
                pendingSaveState = false
                let saved = isNds ? pk_nds_save_state(statePath) : pk_api_save_state(statePath)
                DispatchQueue.main.async { [weak self] in self?.statusLabel.text = saved ? "State saved" : "Save failed" }
            }
            if pendingLoadState {
                pendingLoadState = false
                let loaded = isNds ? pk_nds_load_state(statePath) : pk_api_load_state(statePath)
                DispatchQueue.main.async { [weak self] in self?.statusLabel.text = loaded ? "State loaded" : "No state found" }
            }

            inputLock.lock()
            let keys = touchKeys | pollControllerKeys()
            let sDown = stylusDown
            let sx = stylusX
            let sy = stylusY
            inputLock.unlock()

            let steps = fastForward ? 2 : 1
            for _ in 0..<steps {
                if isNds {
                    pk_nds_set_keys(keys)
                    pk_nds_touch(sDown, sx, sy)
                    pk_nds_run_frame()
                } else {
                    pk_api_set_keys(keys)
                    pk_api_run_frame()
                }
            }

            // Audio push (skip extra FF frame audio to keep pitch smooth)
            if isNds {
                let frames = Int(pk_nds_read_audio(&audioBuf, 2048))
                if frames > 0 { enqueueAudio(samples: audioBuf, frames: frames) }
                if let topPtr = pk_nds_top(), let botPtr = pk_nds_bottom() {
                    let topImg = makeCGImage(ptr: topPtr, width: Int(PK_NDS_W), height: Int(PK_NDS_H))
                    let botImg = makeCGImage(ptr: botPtr, width: Int(PK_NDS_W), height: Int(PK_NDS_H))
                    DispatchQueue.main.async { [weak self] in
                        self?.topScreenView.layer.contents = topImg
                        self?.bottomScreenView.layer.contents = botImg
                    }
                }
            } else {
                var count: Int32 = 0
                if let aPtr = pk_api_audio(&count), count > 0 {
                    let frames = Int(count) / 2
                    let arr = Array(UnsafeBufferPointer(start: aPtr, count: Int(count)))
                    enqueueAudio(samples: arr, frames: frames)
                }
                if let vPtr = pk_api_video() {
                    let w = Int(pk_api_video_width())
                    let h = Int(pk_api_video_height())
                    if w > 0 && h > 0 {
                        let img = makeCGImage(ptr: vPtr, width: w, height: h)
                        DispatchQueue.main.async { [weak self] in self?.topScreenView.layer.contents = img }
                    }
                }
            }

            let elapsed = DispatchTime.now().uptimeNanoseconds - t0
            if !fastForward && elapsed < frameNanos {
                Thread.sleep(forTimeInterval: Double(frameNanos - elapsed) / 1_000_000_000.0)
            }
        }

        if isNds {
            _ = pk_nds_finish_save(120)
            pk_nds_deinit()
        } else {
            _ = pk_api_finish_save(120)
            pk_api_deinit()
        }
    }

    private func enqueueAudio(samples: [Int16], frames: Int) {
        guard frames > 0, let buf = AVAudioPCMBuffer(pcmFormat: audioFormat, frameCapacity: AVAudioFrameCount(frames)) else { return }
        buf.frameLength = AVAudioFrameCount(frames)
        guard let ch = buf.floatChannelData else { return }
        let left = ch[0]
        let right = ch[1]
        let scale: Float = 1.0 / 32768.0
        for i in 0..<frames {
            left[i] = Float(samples[i * 2]) * scale
            right[i] = Float(samples[i * 2 + 1]) * scale
        }
        playerNode.scheduleBuffer(buf, completionHandler: nil)
    }

    private func makeCGImage(ptr: UnsafeRawPointer, width: Int, height: Int) -> CGImage? {
        let bytesPerRow = width * 4
        let data = Data(bytes: ptr, count: bytesPerRow * height)
        guard let provider = CGDataProvider(data: data as CFData) else { return nil }
        return CGImage(
            width: width,
            height: height,
            bitsPerComponent: 8,
            bitsPerPixel: 32,
            bytesPerRow: bytesPerRow,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )
    }

    @objc private func toggleFF() {
        fastForward.toggle()
        ffButton.setTitle(fastForward ? "2x FF" : "1x", for: .normal)
    }

    @objc private func requestSaveState() { pendingSaveState = true }
    @objc private func requestLoadState() { pendingLoadState = true }

    @objc private func openHub() {
        paused = true
        let hub = OnlineHubViewController { [weak self] in self?.paused = false }
        let nav = UINavigationController(rootViewController: hub)
        nav.navigationBar.barStyle = .black
        nav.navigationBar.isTranslucent = false
        nav.navigationBar.barTintColor = UIColor(red: 0.14, green: 0.10, blue: 0.18, alpha: 1.0)
        nav.navigationBar.tintColor = UIColor(red: 0.96, green: 0.65, blue: 0.26, alpha: 1.0)
        present(nav, animated: true, completion: nil)
    }

    @objc private func closeGame() {
        stopEmulation()
        dismiss(animated: true, completion: nil)
    }
}

private final class KeyButton: UIButton {
    private let keyMask: UInt32
    private let onState: (UInt32, Bool) -> Void

    init(title: String, keyMask: UInt32, onState: @escaping (UInt32, Bool) -> Void) {
        self.keyMask = keyMask
        self.onState = onState
        super.init(frame: .zero)
        setTitle(title, for: .normal)
        setTitleColor(UIColor(white: 0.92, alpha: 1.0), for: .normal)
        titleLabel?.font = UIFont.boldSystemFont(ofSize: 15)
        backgroundColor = UIColor(white: 1.0, alpha: 0.14)
        layer.cornerRadius = 10
        layer.borderWidth = 1
        layer.borderColor = UIColor(white: 1.0, alpha: 0.25).cgColor
        addTarget(self, action: #selector(down), for: [.touchDown, .touchDragEnter])
        addTarget(self, action: #selector(up), for: [.touchUpInside, .touchUpOutside, .touchCancel, .touchDragExit])
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) not supported") }

    @objc private func down() {
        backgroundColor = UIColor(red: 0.91, green: 0.26, blue: 0.23, alpha: 0.7)
        onState(keyMask, true)
    }

    @objc private func up() {
        backgroundColor = UIColor(white: 1.0, alpha: 0.14)
        onState(keyMask, false)
    }
}

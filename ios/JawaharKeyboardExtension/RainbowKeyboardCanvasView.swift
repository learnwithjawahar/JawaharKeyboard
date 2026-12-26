import UIKit

enum KeyboardPage { case alpha, symbols1, symbols2, numeric }
enum ShiftState { case off, on, capsLock }

protocol RainbowKeyboardActionDelegate: AnyObject {
    func didCommitText(_ text: String)
    func didDeleteChar()
    func didEnter()
    func didMoveCursor(steps: Int)
    func didToggleEmoji()
    func didAdvanceInputMode()
    func didToggleLanguage(_ next: KeyboardLang)
}

private struct IOSKeyDef {
    let rect: CGRect
    let label: String
    let action: String
    let isSpecial: Bool
    let isLetter: Bool
    let index: Int
}

private final class ActiveIOSTouch {
    var key: IOSKeyDef?
    let downPoint: CGPoint
    let downTime: TimeInterval
    var lastCursorX: CGFloat
    var cursorMode = false
    var committed = false
    var longPressFired = false
    var commaTimer: Timer?

    init(key: IOSKeyDef?, downPoint: CGPoint, downTime: TimeInterval) {
        self.key = key
        self.downPoint = downPoint
        self.downTime = downTime
        self.lastCursorX = downPoint.x
    }
}

private struct IOSRipple {
    let x: CGFloat
    let y: CGFloat
    let start: TimeInterval
    let color: UIColor
    let maxR: CGFloat
    let seed: CGFloat
}

private struct IOSParticle {
    var x: CGFloat
    var y: CGFloat
    var vx: CGFloat
    var vy: CGFloat
    let color: UIColor
    let size: CGFloat
    let start: TimeInterval
    let life: TimeInterval
}

/// Lightweight CADisplayLink + CoreGraphics Liquid Glass rainbow keyboard view for iOS.
/// Supports true-stop Animation OFF, 4-layer accuracy (N/M fix, dead-zone, touch-lock, multi-touch rollover).
final class RainbowKeyboardCanvasView: UIView {

    weak var actionDelegate: RainbowKeyboardActionDelegate?
    var borderTieProvider: ((Character, Character) -> Int)?

    var settings: KeyboardSettings = KeyboardConfigStore.load() {
        didSet {
            if oldValue != settings {
                let layoutChanged = oldValue.showNumberRow != settings.showNumberRow ||
                    oldValue.language != settings.language ||
                    oldValue.englishDialect != settings.englishDialect ||
                    oldValue.splitMode != settings.splitMode ||
                    oldValue.leftSplitSpacePct != settings.leftSplitSpacePct ||
                    oldValue.rightSplitSpacePct != settings.rightSplitSpacePct ||
                    oldValue.splitGapPct != settings.splitGapPct ||
                    oldValue.splitLeftWidthPct != settings.splitLeftWidthPct ||
                    oldValue.splitRightWidthPct != settings.splitRightWidthPct
                if !settings.animationsEnabled {
                    ripples.removeAll()
                    particles.removeAll()
                    flashes.removeAll()
                    stopLoop()
                } else {
                    if !settings.animWaveRipple { ripples.removeAll() }
                    if !settings.animSparkles { particles.removeAll() }
                    if !settings.animKeyPop && !settings.animLiquidWobble && !settings.animWaterRipple { flashes.removeAll() }
                    if needsAnimationLoop() { startLoop() } else { stopLoop() }
                }
                if layoutChanged { buildKeys() }
                setNeedsDisplay()
            }
        }
    }
    var page: KeyboardPage = .alpha {
        didSet {
            if oldValue != page {
                buildKeys()
                setNeedsDisplay()
            }
        }
    }
    var shiftState: ShiftState = .off {
        didSet {
            if oldValue != shiftState {
                buildKeys()
                setNeedsDisplay()
            }
        }
    }
    var hindiPage: Int = 0
    var enterLabel: String = "↵"
    var showGlobeKey: Bool = false {
        didSet {
            if oldValue != showGlobeKey {
                buildKeys()
                setNeedsDisplay()
            }
        }
    }

    private var keys: [IOSKeyDef] = []
    private var ripples: [IOSRipple] = []
    private var particles: [IOSParticle] = []
    private var flashes: [Int: (color: UIColor, start: TimeInterval, tapX: CGFloat, tapY: CGFloat)] = [:]

    private var displayLink: CADisplayLink?
    private var animTime: CGFloat = 0
    private var lastFrame: TimeInterval = CACurrentMediaTime()
    private var targetHueShift: CGFloat = 0
    private var shownHueShift: CGFloat = 0
    private var lastTapNx: CGFloat = 0.5
    private var lastTapNy: CGFloat = 0.5
    private var lastShiftTap: TimeInterval = 0
    private var activeTouches: [ObjectIdentifier: ActiveIOSTouch] = [:]
    private let touchSlop: CGFloat = 12.0
    private var delTimer: Timer?
    private let impact = UIImpactFeedbackGenerator(style: .light)

    private let seeds: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }
    private let seeds2: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }
    private let seeds3: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isMultipleTouchEnabled = true
        isOpaque = false
        backgroundColor = .clear
        if needsAnimationLoop() { startLoop() }
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        isMultipleTouchEnabled = true
        isOpaque = false
        backgroundColor = .clear
        if needsAnimationLoop() { startLoop() }
    }

    deinit {
        displayLink?.invalidate()
        delTimer?.invalidate()
    }

    private func needsAnimationLoop() -> Bool {
        guard settings.animationsEnabled else { return false }
        let hasBg = settings.animBgMotion && settings.animSpeed > 0.01 && settings.animIntensity > 0
        let hasTransient = !ripples.isEmpty || !particles.isEmpty || !flashes.isEmpty || abs(targetHueShift - shownHueShift) > 0.2
        return hasBg || hasTransient
    }

    func startLoop() {
        guard needsAnimationLoop() else {
            stopLoop()
            return
        }
        guard displayLink == nil else { return }
        lastFrame = CACurrentMediaTime()
        let link = CADisplayLink(target: self, selector: #selector(onTick))
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    func stopLoop() {
        displayLink?.invalidate()
        displayLink = nil
        delTimer?.invalidate()
        delTimer = nil
    }

    func demoSplash() {
        guard bounds.width > 10, bounds.height > 10 else { return }
        spawnSplash(at: CGPoint(x: bounds.midX + CGFloat.random(in: -70...70), y: bounds.midY + CGFloat.random(in: -40...40)), key: nil)
    }

    @objc private func onTick() {
        let now = CACurrentMediaTime()
        let dt = min(0.05, max(0.0, now - lastFrame))
        lastFrame = now
        let bgOn = settings.animationsEnabled && settings.animBgMotion && settings.animIntensity > 0
        if bgOn {
            animTime += CGFloat(dt) * settings.animSpeed
        }
        let delta = targetHueShift - shownHueShift
        if bgOn && abs(delta) > 0.2 {
            shownHueShift += delta * CGFloat(min(1.0, dt * 11.0))
        } else {
            shownHueShift = targetHueShift
        }
        setNeedsDisplay()
        if !needsAnimationLoop() {
            stopLoop()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        buildKeys()
    }

    private func isLandscapeOrientation() -> Bool {
        if let sz = window?.windowScene?.screen.bounds.size {
            return sz.width > sz.height
        }
        return traitCollection.verticalSizeClass == .compact || (bounds.width > bounds.height * 2.45)
    }

    private func isSplitActive() -> Bool {
        let w = bounds.width, h = bounds.height
        guard w > 20 && h > 20 else { return false }
        switch settings.splitMode {
        case .on: return true
        case .off: return false
        case .autoLandscape: return isLandscapeOrientation()
        }
    }

    private func splitHalves() -> (left: (CGFloat, CGFloat), right: (CGFloat, CGFloat)) {
        let w = bounds.width
        let gapFrac: CGFloat = isLandscapeOrientation()
            ? max(0.10, min(0.46, CGFloat(settings.splitGapPct) / 100.0))
            : 0.14
        let gapW = w * gapFrac
        let usable = w - gapW - 6
        let lw = usable * 0.5
        return ((3, 3 + lw), (3 + lw + gapW, w - 3))
    }

    private func buildKeys() {
        keys.removeAll()
        let w = bounds.width
        let h = bounds.height
        guard w > 20, h > 20 else { return }

        let split = isSplitActive()
        let halves = splitHalves()
        let padX: CGFloat = split ? 2.1 : 2.6
        let padY: CGFloat = 3.2
        let topPad: CGFloat = 4
        let botPad: CGFloat = 4

        if page == .numeric {
            if split {
                let leftGrid: [[(String, String)]] = [[("1", "TXT:1"), ("2", "TXT:2")], [("4", "TXT:4"), ("5", "TXT:5")], [("7", "TXT:7"), ("8", "TXT:8")], [("ABC", "PAGE:ALPHA"), ("␣", "SPACE")]]
                let rightGrid: [[(String, String)]] = [[("3", "TXT:3"), ("⌫", "DEL")], [("6", "TXT:6"), ("-", "TXT:-")], [("9", "TXT:9"), (".", "TXT:.")], [("0", "TXT:0"), (enterLabel, "ENTER")]]
                let rh = (h - topPad - botPad) / 4
                var idx = 0
                for (boundsX, grid) in [(halves.left, leftGrid), (halves.right, rightGrid)] {
                    let cw = (boundsX.1 - boundsX.0) / 2
                    for (r, row) in grid.enumerated() {
                        for (c, item) in row.enumerated() {
                            let rect = CGRect(x: boundsX.0 + CGFloat(c) * cw + padX, y: topPad + CGFloat(r) * rh + padY, width: cw - padX * 2, height: rh - padY * 2)
                            keys.append(IOSKeyDef(rect: rect, label: item.0, action: item.1, isSpecial: ["DEL", "ENTER", "PAGE:ALPHA", "SPACE"].contains(item.1), isLetter: false, index: idx))
                            idx += 1
                        }
                    }
                }
                return
            }
            let grid: [[(String, String)]] = [
                [("1", "TXT:1"), ("2", "TXT:2"), ("3", "TXT:3"), ("⌫", "DEL")],
                [("4", "TXT:4"), ("5", "TXT:5"), ("6", "TXT:6"), ("-", "TXT:-")],
                [("7", "TXT:7"), ("8", "TXT:8"), ("9", "TXT:9"), (".", "TXT:.")],
                [("ABC", "PAGE:ALPHA"), ("0", "TXT:0"), ("␣", "SPACE"), (enterLabel, "ENTER")]
            ]
            let rh = (h - topPad - botPad) / 4
            let cw = w / 4
            var idx = 0
            for (r, row) in grid.enumerated() {
                for (c, item) in row.enumerated() {
                    let rect = CGRect(x: CGFloat(c) * cw + padX, y: topPad + CGFloat(r) * rh + padY, width: cw - padX * 2, height: rh - padY * 2)
                    let special = ["DEL", "ENTER", "PAGE:ALPHA", "SPACE"].contains(item.1)
                    keys.append(IOSKeyDef(rect: rect, label: item.0, action: item.1, isSpecial: special, isLetter: false, index: idx))
                    idx += 1
                }
            }
            return
        }

        var rows: [([String], CGFloat)] = []
        if settings.showNumberRow {
            let nums = (page == .alpha && settings.language == .hindi && hindiPage == 1)
                ? ["१", "२", "३", "४", "५", "६", "७", "८", "९", "०"]
                : ["1", "2", "3", "4", "5", "6", "7", "8", "9", "0"]
            rows.append((nums, 0.78))
        }
        let isLatin = settings.language != .hindi
        switch page {
        case .alpha:
            if isLatin {
                rows.append((["q", "w", "e", "r", "t", "y", "u", "i", "o", "p"], 1.0))
                rows.append((["a", "s", "d", "f", "g", "h", "j", "k", "l"], 1.0))
                rows.append((["SHIFT", "z", "x", "c", "v", "b", "n", "m", "DEL"], 1.0))
            } else if hindiPage == 0 {
                rows.append((["क", "ख", "ग", "घ", "च", "छ", "ज", "झ", "ट", "ठ"], 1.0))
                rows.append((["त", "थ", "द", "ध", "न", "प", "फ", "ब", "भ", "म"], 1.0))
                rows.append((["HIMORE", "य", "र", "ल", "व", "श", "स", "ह", "DEL"], 1.0))
            } else {
                rows.append((["अ", "आ", "इ", "ई", "उ", "ऊ", "ए", "ऐ", "ओ", "औ"], 1.0))
                rows.append((["ा", "ि", "ी", "ु", "ू", "े", "ै", "ो", "ौ", "्"], 1.0))
                rows.append((["HIMORE", "ं", "ँ", "ः", "ड", "ढ", "ष", "क्ष", "DEL"], 1.0))
            }
        case .symbols1:
            rows.append((["@", "#", "₹", "_", "&", "-", "+", "(", ")", "/"], 1.0))
            rows.append((["*", "\"", "'", ":", ";", "!", "?", ".", "~", "%"], 1.0))
            rows.append((["SYM2", "\\", "|", "[", "]", "{", "}", "<", "DEL"], 1.0))
        case .symbols2:
            rows.append((["`", "•", "√", "π", "÷", "×", "§", "Δ", "°", "^"], 1.0))
            rows.append((["€", "£", "$", "¢", "¥", "©", "®", "™", "✓", "★"], 1.0))
            rows.append((["SYM1", "♥", "♦", "♪", "→", "←", "↑", "↓", "DEL"], 1.0))
        case .numeric: break
        }

        let totalW = rows.reduce(0) { $0 + $1.1 } + 1.22
        let usableH = h - topPad - botPad
        var curY = topPad
        var idx = 0

        func emit(_ tok: String, rect: CGRect) {
            switch tok {
            case "SHIFT":
                keys.append(IOSKeyDef(rect: rect, label: "⇧", action: "SHIFT", isSpecial: true, isLetter: false, index: idx))
            case "HIMORE":
                keys.append(IOSKeyDef(rect: rect, label: hindiPage == 0 ? "अआ" : "कख", action: "HIMORE", isSpecial: true, isLetter: false, index: idx))
            case "DEL":
                keys.append(IOSKeyDef(rect: rect, label: "⌫", action: "DEL", isSpecial: true, isLetter: false, index: idx))
            case "SYM1":
                keys.append(IOSKeyDef(rect: rect, label: "?123", action: "PAGE:SYM1", isSpecial: true, isLetter: false, index: idx))
            case "SYM2":
                keys.append(IOSKeyDef(rect: rect, label: "=\\<", action: "PAGE:SYM2", isSpecial: true, isLetter: false, index: idx))
            default:
                let disp = (page == .alpha && isLatin && shiftState != .off) ? tok.uppercased() : tok
                let letter = page == .alpha && tok.count == 1 && (tok.first?.isLetter == true || settings.language == .hindi)
                keys.append(IOSKeyDef(rect: rect, label: disp, action: "TXT:\(disp)", isSpecial: false, isLetter: letter, index: idx))
            }
            idx += 1
        }

        for (tokens, weight) in rows {
            let rh = usableH * (weight / totalW)
            let isBottomEn = page == .alpha && isLatin && tokens.count == 9 && tokens.first == "SHIFT"
            func unit(_ tok: String) -> CGFloat {
                if split && tok == "SHIFT" { return 1.25 }
                if split && tok == "DEL" { return 1.55 }
                if isBottomEn && tok == "SHIFT" { return 1.35 }
                if isBottomEn && tok == "DEL" { return 1.65 }
                if isBottomEn { return 1.00 }
                if tok == "DEL" { return 1.65 }
                return ["SHIFT", "SYM1", "SYM2", "HIMORE"].contains(tok) ? 1.35 : 1.0
            }
            if split {
                let mid = (tokens.count + 1) / 2
                let leftToks = Array(tokens[0..<mid])
                let rightToks = Array(tokens[mid..<tokens.count])
                let lUnits = leftToks.reduce(CGFloat(0)) { $0 + unit($1) }
                var lx = halves.left.0
                let lw = halves.left.1 - halves.left.0
                for tok in leftToks {
                    let kw = lw * (unit(tok) / lUnits)
                    emit(tok, rect: CGRect(x: lx + padX, y: curY + padY, width: kw - padX * 2, height: rh - padY * 2))
                    lx += kw
                }
                let rUnits = rightToks.reduce(CGFloat(0)) { $0 + unit($1) }
                var rx = halves.right.0
                let rw = halves.right.1 - halves.right.0
                for tok in rightToks {
                    let kw = rw * (unit(tok) / rUnits)
                    emit(tok, rect: CGRect(x: rx + padX, y: curY + padY, width: kw - padX * 2, height: rh - padY * 2))
                    rx += kw
                }
            } else {
                let isHome = page == .alpha && isLatin && tokens.count == 9 && tokens.first == "a"
                let inset = isHome ? w * 0.050 : 0
                let units = tokens.reduce(CGFloat(0)) { $0 + unit($1) }
                var curX = inset
                for tok in tokens {
                    let kw = (w - inset * 2) * (unit(tok) / units)
                    emit(tok, rect: CGRect(x: curX + padX, y: curY + padY, width: kw - padX * 2, height: rh - padY * 2))
                    curX += kw
                }
            }
            curY += rh
        }

        let spaceTitle: String
        switch settings.language {
        case .english: spaceTitle = settings.englishDialect == .uk ? "English (UK)" : "English (US)"
        case .hinglish: spaceTitle = "Hinglish (EN→हि)"
        case .hindi: spaceTitle = "हिन्दी"
        }
        if split {
            // Dual-thumb split bottom row: customizable Spacebar widths (Right larger by default!) + empty gap!
            let lsp = max(0.35, min(0.72, CGFloat(settings.leftSplitSpacePct) / 100.0))
            let lRest = max(0.28, 1.0 - lsp)
            var leftBottom: [(String, String, CGFloat)] = [
                (page == .alpha ? "?123" : "ABC", page == .alpha ? "PAGE:SYM1" : "PAGE:ALPHA", lRest * 0.56),
                (",", "TXT:,", lRest * 0.44)
            ]
            if showGlobeKey {
                leftBottom.append(("🌐", "GLOBE", lRest * 0.36))
                leftBottom.append(("Space", "SPACE", lsp))
            } else {
                leftBottom.append(("Space", "SPACE", lsp))
            }
            let rsp = max(0.40, min(0.78, CGFloat(settings.rightSplitSpacePct) / 100.0))
            let rRest = max(0.22, 1.0 - rsp)
            let rightBottom: [(String, String, CGFloat)] = [
                (settings.language == .hinglish ? "EN→हि" : "Space", "SPACE", rsp),
                (enterLabel, "ENTER", rRest)
            ]
            let lU = leftBottom.reduce(CGFloat(0)) { $0 + $1.2 }
            var lx = halves.left.0
            let lw = halves.left.1 - halves.left.0
            for (lbl, act, u) in leftBottom {
                let bw = lw * (u / lU)
                keys.append(IOSKeyDef(rect: CGRect(x: lx + padX, y: curY + padY, width: bw - padX * 2, height: (h - botPad) - (curY + padY)), label: lbl, action: act, isSpecial: act != "TXT:,", isLetter: false, index: idx))
                idx += 1; lx += bw
            }
            let rU = rightBottom.reduce(CGFloat(0)) { $0 + $1.2 }
            var rx = halves.right.0
            let rw = halves.right.1 - halves.right.0
            for (lbl, act, u) in rightBottom {
                let bw = rw * (u / rU)
                keys.append(IOSKeyDef(rect: CGRect(x: rx + padX, y: curY + padY, width: bw - padX * 2, height: (h - botPad) - (curY + padY)), label: lbl, action: act, isSpecial: true, isLetter: false, index: idx))
                idx += 1; rx += bw
            }
            return
        }
        // Clean spacious bottom row: [?123] [ , (☺ long-press -> Emoji) ] [ === WIDE + TALL SPACE === ] [Enter]
        // Globe shown ONLY if Apple strictly requires needsInputModeSwitchKey (hidden on Face ID iPhones!).
        var bottom: [(String, String, CGFloat)] = [
            (page == .alpha ? "?123" : "ABC", page == .alpha ? "PAGE:SYM1" : "PAGE:ALPHA", 1.35),
            (",", "TXT:,", 1.00)
        ]
        if showGlobeKey {
            bottom.append(("🌐", "GLOBE", 0.85))
            bottom.append((spaceTitle, "SPACE", 4.55))
        } else {
            bottom.append((spaceTitle, "SPACE", 5.40))
        }
        bottom.append((enterLabel, "ENTER", 1.75))
        let bUnits = bottom.reduce(CGFloat(0)) { $0 + $1.2 }
        var bx: CGFloat = 0
        for (lbl, act, u) in bottom {
            let bw = w * (u / bUnits)
            let rect = CGRect(x: bx + padX, y: curY + padY, width: bw - padX * 2, height: (h - botPad) - (curY + padY))
            let special = act != "TXT:,"
            keys.append(IOSKeyDef(rect: rect, label: lbl, action: act, isSpecial: special, isLetter: false, index: idx))
            idx += 1
            bx += bw
        }
    }

    private func findKey(at pt: CGPoint, useBias: Bool = true) -> IOSKeyDef? {
        guard !keys.isEmpty else { return nil }
        if isSplitActive() {
            let halves = splitHalves()
            if pt.x > halves.left.1 && pt.x < halves.right.0 { return nil }
        }
        if !settings.precisionTouchMode {
            if let hit = keys.first(where: { $0.rect.contains(pt) }) { return hit }
            return keys.min(by: {
                hypot(pt.x - $0.rect.midX, pt.y - $0.rect.midY) < hypot(pt.x - $1.rect.midX, pt.y - $1.rect.midY)
            }).flatMap {
                (abs(pt.x - $0.rect.midX) <= $0.rect.width * 0.78 && abs(pt.y - $0.rect.midY) <= $0.rect.height * 0.78) ? $0 : nil
            }
        }
        // 1) Core hit inside 10% horizontal edge dead-zone wins immediately.
        if let core = keys.first(where: { k in
            let inset = k.rect.width * 0.10
            return pt.y >= k.rect.minY && pt.y <= k.rect.maxY && pt.x >= k.rect.minX + inset && pt.x <= k.rect.maxX - inset
        }) {
            return core
        }
        // 2) Border/gutter -> nearest 2 centers with subtle dictionary-prefix tie-break (fixes M<->N!).
        let cands = keys
            .filter { pt.y >= $0.rect.minY - $0.rect.height * 0.28 && pt.y <= $0.rect.maxY + $0.rect.height * 0.28 }
            .filter { abs(pt.x - $0.rect.midX) <= $0.rect.width * 0.90 }
            .sorted { a, b in
                let da = pow((pt.x - a.rect.midX) / max(1, a.rect.width * 0.5), 2) + pow((pt.y - a.rect.midY) / max(1, a.rect.height * 0.5), 2)
                let db = pow((pt.x - b.rect.midX) / max(1, b.rect.width * 0.5), 2) + pow((pt.y - b.rect.midY) / max(1, b.rect.height * 0.5), 2)
                return da < db
            }
        guard let first = cands.first else { return nil }
        if useBias && settings.smartProximityAutoCorrect, let second = cands.dropFirst().first,
           first.isLetter && second.isLetter, let tie = borderTieProvider {
            let d1 = abs(pt.x - first.rect.midX)
            let d2 = abs(pt.x - second.rect.midX)
            if abs(d1 - d2) / max(1, d1 + d2) <= 0.24,
               let c1 = first.label.lowercased().first, let c2 = second.label.lowercased().first, c1 != c2,
               tie(c1, c2) < 0 {
                return second
            }
        }
        return first
    }

    private func spawnSplash(at pt: CGPoint, key: IOSKeyDef?) {
        guard settings.animationsEnabled else {
            setNeedsDisplay()
            return
        }
        let now = CACurrentMediaTime()
        let effInt = CGFloat(settings.animIntensity) / 100.0
        lastTapNx = max(0, min(1, pt.x / max(1, bounds.width)))
        lastTapNy = max(0, min(1, pt.y / max(1, bounds.height)))
        if settings.tapColorShift && settings.animBgMotion { targetHueShift += settings.tapShiftStep }
        let color = RainbowColorEngine.keyColor(
            palette: settings.activePalette,
            waveStyle: settings.waveStyle,
            nx: lastTapNx, ny: lastTapNy,
            keyIndex: key?.index ?? Int.random(in: 0..<30),
            timeSec: animTime,
            tapHueShift: targetHueShift + 22,
            distinctKeys: settings.distinctKeyColors,
            lastTapNx: lastTapNx, lastTapNy: lastTapNy
        )
        if let k = key, (settings.animKeyPop || settings.animLiquidWobble || settings.animWaterRipple) {
            flashes[k.index] = (color, now, pt.x, pt.y)
        }
        if settings.animWaveRipple && effInt > 0.02 {
            ripples.append(IOSRipple(x: pt.x, y: pt.y, start: now, color: color, maxR: 115 * settings.splashIntensity * effInt, seed: CGFloat.random(in: 0...50)))
            if ripples.count > 7 { ripples.removeFirst() }
        }
        if settings.animSparkles && effInt > 0.02 {
            let count = Int(10 * settings.splashIntensity * effInt)
            for i in 0..<max(4, min(16, count)) {
                let ang = (2 * .pi * Double(i) / Double(max(1, count))) + Double.random(in: -0.2...0.2)
                let spd = CGFloat.random(in: 2.0...4.8) * settings.splashIntensity * effInt
                let pCol = (i % 3 == 0) ? color : RainbowColorEngine.shiftHue(color, degrees: CGFloat(i * 31))
                particles.append(IOSParticle(x: pt.x, y: pt.y, vx: CGFloat(cos(ang)) * spd, vy: CGFloat(sin(ang)) * spd - 1.6, color: pCol, size: CGFloat.random(in: 2.5...5.2), start: now, life: Double.random(in: 0.45...0.72)))
            }
            if particles.count > 72 { particles.removeFirst(particles.count - 72) }
        }
        if needsAnimationLoop() { startLoop() }
        setNeedsDisplay()
    }

    private func executeAction(_ k: IOSKeyDef) {
        if k.action.hasPrefix("TXT:") {
            let txt = String(k.action.dropFirst(4))
            actionDelegate?.didCommitText(txt)
            if shiftState == .on && txt.count == 1 { shiftState = .off }
        } else if k.action == "SPACE" {
            actionDelegate?.didCommitText(" ")
        } else if k.action == "ENTER" {
            actionDelegate?.didEnter()
        } else if k.action == "EMOJI" {
            actionDelegate?.didToggleEmoji()
        } else if k.action == "GLOBE" {
            actionDelegate?.didAdvanceInputMode()
        } else if k.action == "SHIFT" {
            let now = CACurrentMediaTime()
            if shiftState == .capsLock { shiftState = .off }
            else if shiftState == .on && now - lastShiftTap < 0.38 { shiftState = .capsLock }
            else if shiftState == .on { shiftState = .off }
            else { shiftState = .on }
            lastShiftTap = now
        } else if k.action == "HIMORE" {
            hindiPage = hindiPage == 0 ? 1 : 0
            buildKeys()
        } else if k.action == "PAGE:ALPHA" {
            page = .alpha
        } else if k.action == "PAGE:SYM1" {
            page = .symbols1
        } else if k.action == "PAGE:SYM2" {
            page = .symbols2
        }
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        let now = CACurrentMediaTime()
        // True multi-touch rollover: commit already-held text keys in exact press order!
        let existing = activeTouches.values
            .filter { !$0.committed && !$0.cursorMode && $0.key?.action.hasPrefix("TXT:") == true }
            .sorted { $0.downTime < $1.downTime }
        for prev in existing {
            prev.committed = true
            if let pk = prev.key { executeAction(pk) }
        }

        for t in touches {
            let pt = t.location(in: self)
            let hit = findKey(at: pt, useBias: true)
            if hit == nil && isSplitActive() { continue }
            let state = ActiveIOSTouch(key: hit, downPoint: pt, downTime: now)
            activeTouches[ObjectIdentifier(t)] = state
            spawnSplash(at: pt, key: hit)
            if let k = hit {
                if settings.hapticEnabled { impact.impactOccurred() }
                if k.action == "TXT:," {
                    // Dual-function comma: tap inserts ',', long-press (~0.37s) opens Emoji picker!
                    state.commaTimer = Timer.scheduledTimer(withTimeInterval: 0.37, repeats: false) { [weak self, weak state] _ in
                        guard let self = self, let st = state, !st.committed, !st.cursorMode else { return }
                        st.longPressFired = true
                        if self.settings.hapticEnabled { self.impact.impactOccurred() }
                        self.actionDelegate?.didToggleEmoji()
                    }
                } else if k.action == "DEL" {
                    actionDelegate?.didDeleteChar()
                    delTimer?.invalidate()
                    delTimer = Timer.scheduledTimer(withTimeInterval: 0.36, repeats: false) { [weak self] _ in
                        self?.delTimer = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { [weak self] _ in
                            self?.actionDelegate?.didDeleteChar()
                        }
                    }
                }
            }
        }
        setNeedsDisplay()
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            guard let state = activeTouches[ObjectIdentifier(t)], let k = state.key else { continue }
            let pt = t.location(in: self)
            if k.action == "SPACE" {
                if abs(pt.x - state.downPoint.x) > 12 {
                    state.cursorMode = true
                    let diff = pt.x - state.lastCursorX
                    if abs(diff) >= 14 {
                        let steps = Int(diff / 14)
                        actionDelegate?.didMoveCursor(steps: steps)
                        state.lastCursorX += CGFloat(steps) * 14
                    }
                }
            } else if !state.committed && k.action.hasPrefix("TXT:") &&
                        hypot(pt.x - state.downPoint.x, pt.y - state.downPoint.y) >= touchSlop {
                // Touch-lock: switch only on deliberate drag into another key's inner 72% core.
                if let cand = findKey(at: pt, useBias: false), cand.index != k.index {
                    let hx = cand.rect.width * 0.36
                    let hy = cand.rect.height * 0.36
                    if abs(pt.x - cand.rect.midX) <= hx && abs(pt.y - cand.rect.midY) <= hy {
                        state.key = cand
                        setNeedsDisplay()
                    }
                }
            }
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            guard let state = activeTouches.removeValue(forKey: ObjectIdentifier(t)) else { continue }
            state.commaTimer?.invalidate(); state.commaTimer = nil
            if state.key?.action == "DEL" { delTimer?.invalidate(); delTimer = nil }
            if !state.cursorMode && !state.committed && !state.longPressFired, let k = state.key, k.action != "DEL" {
                executeAction(k)
            }
        }
        setNeedsDisplay()
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            if let s = activeTouches.removeValue(forKey: ObjectIdentifier(t)) {
                s.commaTimer?.invalidate(); s.commaTimer = nil
                if s.key?.action == "DEL" { delTimer?.invalidate(); delTimer = nil }
            }
        }
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext() else { return }
        let w = bounds.width
        let h = bounds.height
        let now = CACurrentMediaTime()
        let palette = settings.activePalette

        // 1. Distinct translucent backdrop per theme (clips to left/right thumb panels when split!)
        let op = max(0.15, min(0.90, CGFloat(settings.glassOpacity) / 100.0))
        let drawPanels: [CGRect]
        if isSplitActive() {
            let halves = splitHalves()
            drawPanels = [
                CGRect(x: halves.left.0, y: 2, width: halves.left.1 - halves.left.0, height: h - 4),
                CGRect(x: halves.right.0, y: 2, width: halves.right.1 - halves.right.0, height: h - 4)
            ]
        } else {
            drawPanels = [bounds]
        }
        for panel in drawPanels {
            ctx.saveGState()
            if isSplitActive() {
                let pClip = UIBezierPath(roundedRect: panel, cornerRadius: 14)
                ctx.addPath(pClip.cgPath); ctx.clip()
            }
            switch settings.glassPreset {
            case .liquidGlass:
                // Pure crystal-clear iOS 26 optical glass container (no milky/dark fill!)
                let bgGrad = [UIColor.white.withAlphaComponent(0.04 + op * 0.06).cgColor,
                              UIColor.fromHex(0xB8E5FF, alpha: 0.03 + op * 0.04).cgColor,
                              UIColor.fromHex(0xFFD6F2, alpha: 0.04 + op * 0.05).cgColor] as CFArray
                if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: bgGrad, locations: [0, 0.5, 1]) {
                    ctx.drawLinearGradient(g, start: CGPoint(x: panel.minX, y: panel.minY), end: CGPoint(x: panel.maxX, y: panel.maxY), options: [])
                }
                let outer = UIBezierPath(roundedRect: panel.insetBy(dx: 1.0, dy: 1.0), cornerRadius: 16)
                ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.70).cgColor)
                ctx.setLineWidth(1.25); ctx.addPath(outer.cgPath); ctx.strokePath()
                let prism = UIBezierPath(roundedRect: panel.insetBy(dx: 2.1, dy: 2.1), cornerRadius: 15)
                ctx.setStrokeColor(UIColor.fromHex(0x64DCFF, alpha: 0.34).cgColor)
                ctx.setLineWidth(0.75); ctx.addPath(prism.cgPath); ctx.strokePath()
            case .frostedBlur:
                let bgGrad = [UIColor.fromHex(0xEEF2F7, alpha: 0.44 + op * 0.40).cgColor,
                              UIColor.fromHex(0xCBD5E3, alpha: 0.44 + op * 0.40).cgColor] as CFArray
                if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: bgGrad, locations: [0, 1]) {
                    ctx.drawLinearGradient(g, start: CGPoint(x: panel.minX, y: panel.minY), end: CGPoint(x: panel.minX, y: panel.maxY), options: [])
                }
            case .glossyCrystal:
                let bgGrad = [UIColor.fromHex(0x1A4380, alpha: 0.42 + op * 0.40).cgColor,
                              UIColor.fromHex(0x0C224A, alpha: 0.46 + op * 0.40).cgColor] as CFArray
                if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: bgGrad, locations: [0, 1]) {
                    ctx.drawLinearGradient(g, start: CGPoint(x: panel.minX, y: panel.minY), end: CGPoint(x: panel.minX, y: panel.maxY), options: [])
                }
            case .midnightDarkGlass:
                ctx.setFillColor(UIColor.fromHex(0x101526, alpha: 0.36 + op * 0.48).cgColor)
                ctx.fill(panel)
            case .rainbowWaveGlass:
                ctx.setFillColor(UIColor.fromHex(settings.theme.bgBaseHex, alpha: 0.22 + op * 0.38).cgColor)
                ctx.fill(panel)
            case .cleanMinimal:
                ctx.setFillColor(UIColor.fromHex(0x111422, alpha: 0.92).cgColor)
                ctx.fill(panel)
            }
            ctx.restoreGState()
        }
        if settings.glassPreset == .rainbowWaveGlass && settings.animationsEnabled && settings.animBgMotion && !isSplitActive() {
            drawAtmosphere(ctx, w: w, h: h, palette: palette)
        }

        // 2. Liquid Glass keycaps
        for k in keys {
            drawKey(ctx, k: k, w: w, h: h, palette: palette, now: now)
        }

        // 3. Undulating water splash ripples (gated cleanly)
        if settings.animationsEnabled && settings.animWaveRipple {
            ripples.removeAll { now - $0.start > 0.72 }
            for rp in ripples {
                let age = CGFloat((now - rp.start) / 0.72)
                for ring in 0..<3 {
                    let p = max(0, min(1, (age - CGFloat(ring) * 0.11) / 0.85))
                    if p <= 0 { continue }
                    let rad = rp.maxR * (1 - pow(1 - p, 2))
                    let col = RainbowColorEngine.shiftHue(rp.color, degrees: CGFloat(ring) * 52 + age * 120)
                    ctx.setStrokeColor(col.withAlphaComponent((1 - p) * 0.9).cgColor)
                    ctx.setLineWidth(max(1.0, (4.2 - CGFloat(ring)) * (1 - p * 0.55)))
                    if settings.splashStyle == .waterDrop || settings.splashStyle == .wavePulse {
                        let path = UIBezierPath()
                        let wobble = 3.2 * (1 - p) * settings.splashIntensity
                        for s in 0...24 {
                            let th = CGFloat(s) * 2 * .pi / 24
                            let rr = rad + sin(th * 6 + rp.seed + age * 10) * wobble
                            let pt = CGPoint(x: rp.x + cos(th) * rr, y: rp.y + sin(th) * rr)
                            if s == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
                        }
                        path.close()
                        ctx.addPath(path.cgPath)
                        ctx.strokePath()
                    } else {
                        ctx.strokeEllipse(in: CGRect(x: rp.x - rad, y: rp.y - rad, width: rad * 2, height: rad * 2))
                    }
                }
            }
        }

        // 4. Water droplets / sparkles (gated cleanly)
        if settings.animationsEnabled && settings.animSparkles {
            var nextParticles: [IOSParticle] = []
            for var p in particles {
                let age = CGFloat((now - p.start) / p.life)
                if age >= 1 { continue }
                p.x += p.vx; p.y += p.vy; p.vx *= 0.96; p.vy += 0.22
                ctx.setFillColor(p.color.withAlphaComponent(1 - age * age).cgColor)
                let r = p.size * (1 - age * 0.4)
                ctx.fillEllipse(in: CGRect(x: p.x - r, y: p.y - r, width: r * 2, height: r * 2))
                nextParticles.append(p)
            }
            particles = nextParticles
        }
        flashes = flashes.filter { now - $0.value.start < 0.44 }
    }

    private func drawAtmosphere(_ ctx: CGContext, w: CGFloat, h: CGFloat, palette: [UIColor]) {
        // 2 subtle aurora waves
        for layer in 0...1 {
            let path = UIBezierPath()
            let baseY = h * (0.36 + CGFloat(layer) * 0.30)
            let amp = h * 0.11
            path.move(to: CGPoint(x: 0, y: baseY))
            for s in 0...18 {
                let fx = CGFloat(s) / 18.0
                let py = baseY + sin(fx * .pi * 2.2 + animTime * (layer == 0 ? 1.4 : -1.1) + CGFloat(layer) * 1.8) * amp
                path.addLine(to: CGPoint(x: fx * w, y: py))
            }
            let c = RainbowColorEngine.shiftHue(RainbowColorEngine.sample(palette, rawT: animTime * 0.12 + CGFloat(layer) * 0.35), degrees: shownHueShift)
            ctx.setStrokeColor(c.withAlphaComponent(0.32).cgColor)
            ctx.setLineWidth(1.5)
            ctx.addPath(path.cgPath)
            ctx.strokePath()
            path.addLine(to: CGPoint(x: w, y: h))
            path.addLine(to: CGPoint(x: 0, y: h))
            path.close()
            ctx.setFillColor(c.withAlphaComponent(0.14).cgColor)
            ctx.addPath(path.cgPath)
            ctx.fillPath()
        }

        switch settings.theme.bgEffect {
        case .fire, .lava:
            for i in 0..<20 {
                let prog = (animTime * (0.28 + seeds2[i] * 0.32) + seeds[i]).truncatingRemainder(dividingBy: 1.0)
                let ex = seeds3[i] * w + sin(animTime * 2.2 + CGFloat(i)) * 12
                let ey = h * (1 - (prog < 0 ? prog + 1 : prog))
                let er = (1.6 + seeds2[i] * 3.0) * (1 - abs(prog) * 0.5)
                let col = i % 3 == 0 ? UIColor.fromHex(0xFFEA00) : (i % 2 == 0 ? UIColor.fromHex(0xFF6D00) : UIColor.fromHex(0xFF1700))
                ctx.setFillColor(col.withAlphaComponent(0.85 * (1 - abs(prog))).cgColor)
                ctx.fillEllipse(in: CGRect(x: ex - er, y: ey - er, width: er * 2, height: er * 2))
            }
        case .space:
            for i in 0..<28 {
                let tw = 0.35 + 0.65 * ((sin(animTime * (2.0 + seeds3[i] * 2.5) + CGFloat(i)) + 1) * 0.5)
                let r = 0.9 + seeds3[i] * 1.9
                ctx.setFillColor(UIColor.white.withAlphaComponent(tw * 0.85).cgColor)
                ctx.fillEllipse(in: CGRect(x: seeds[i] * w, y: seeds2[i] * h, width: r * 2, height: r * 2))
            }
            let mp = animTime.truncatingRemainder(dividingBy: 1.0)
            if mp >= 0 && mp < 0.25 {
                let k = mp / 0.25
                let mx = w * (0.15 + k * 0.78), my = h * (0.08 + k * 0.58)
                ctx.setStrokeColor(UIColor.white.withAlphaComponent(1 - k).cgColor)
                ctx.setLineWidth(2.0)
                ctx.move(to: CGPoint(x: mx, y: my))
                ctx.addLine(to: CGPoint(x: mx - 46, y: my - 26))
                ctx.strokePath()
            }
        case .matrix:
            for i in 0..<14 {
                let x = (CGFloat(i) + 0.5) * (w / 14)
                let y = ((animTime * (0.35 + seeds2[i] * 0.3) + seeds[i]).truncatingRemainder(dividingBy: 1.0)) * h
                ctx.setFillColor(UIColor.fromHex(0x00E676, alpha: 0.55).cgColor)
                ctx.fill(CGRect(x: x, y: max(0, y - 28), width: 2.2, height: 28))
            }
        case .sakura:
            for i in 0..<14 {
                let p = (animTime * 0.16 + seeds[i]).truncatingRemainder(dividingBy: 1.0)
                ctx.setFillColor(UIColor.fromHex(0xFF80AB, alpha: 0.68).cgColor)
                ctx.fillEllipse(in: CGRect(x: (seeds3[i] * w + p * 50).truncatingRemainder(dividingBy: w), y: p * h, width: 7, height: 4))
            }
        case .snow:
            for i in 0..<20 {
                let p = (animTime * 0.15 + seeds[i]).truncatingRemainder(dividingBy: 1.0)
                ctx.setFillColor(UIColor.fromHex(0xE1F5FE, alpha: 0.75).cgColor)
                ctx.fillEllipse(in: CGRect(x: seeds3[i] * w, y: p * h, width: 4, height: 4))
            }
        case .bubbles:
            for i in 0..<12 {
                let p = (animTime * 0.16 + seeds[i]).truncatingRemainder(dividingBy: 1.0)
                ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.35).cgColor)
                ctx.setLineWidth(1.1)
                let r = 4 + seeds2[i] * 6
                ctx.strokeEllipse(in: CGRect(x: seeds3[i] * w - r, y: h * (1 - p) - r, width: r * 2, height: r * 2))
            }
        case .waves: break
        }
    }

    private func drawKey(_ ctx: CGContext, k: IOSKeyDef, w: CGFloat, h: CGFloat, palette: [UIColor], now: TimeInterval) {
        let nx = k.rect.midX / w
        let ny = k.rect.midY / h
        var col = RainbowColorEngine.keyColor(
            palette: palette, waveStyle: settings.waveStyle,
            nx: nx, ny: ny, keyIndex: k.index, timeSec: animTime,
            tapHueShift: shownHueShift, distinctKeys: settings.distinctKeyColors,
            lastTapNx: lastTapNx, lastTapNy: lastTapNy
        )
        var flashStr: CGFloat = 0
        var flashAgeSec: TimeInterval = 1.0
        var flashTapPt = CGPoint(x: k.rect.midX, y: k.rect.midY)
        if let f = flashes[k.index] {
            flashAgeSec = max(0, now - f.start)
            flashTapPt = CGPoint(x: f.tapX, y: f.tapY)
            let age = CGFloat(flashAgeSec / 0.44)
            if age < 1 {
                flashStr = (1 - age) * (1 - age)
                col = RainbowColorEngine.lerp(col, f.color, t: flashStr * 0.85)
            }
        }
        let isPressed = activeTouches.values.contains { $0.key?.index == k.index && !$0.cursorMode && !$0.committed }
        let r = min(settings.keyCornerRadius, min(k.rect.width, k.rect.height) * 0.44)
        let path = UIBezierPath(roundedRect: k.rect, cornerRadius: r)
        let isMutedSpecial = k.isSpecial && k.action != "ENTER" && k.action != "SPACE" && !(k.action == "SHIFT" && shiftState != .off)
        let isActionKey = k.action == "ENTER"
        let glassOp = max(0.15, min(0.90, CGFloat(settings.glassOpacity) / 100.0))
        let gloss = max(0.0, min(1.0, CGFloat(settings.glossIntensity) / 100.0))
        let waveStr = max(0.0, min(1.0, CGFloat(settings.waveStrength) / 100.0))

        ctx.saveGState()
        if settings.animationsEnabled {
            var sx: CGFloat = 1.0
            var sy: CGFloat = 1.0
            if settings.animLiquidWobble && waveStr > 0.01 && flashAgeSec < 0.28 {
                let env = exp(-9.5 * flashAgeSec)
                let osc = cos(24.0 * flashAgeSec)
                let amp = 0.14 * Double(waveStr)
                sx = CGFloat(1.0 + amp * env * osc)
                sy = CGFloat(1.0 - amp * env * osc)
            } else if settings.animKeyPop && isPressed {
                sx = 0.94
                sy = 0.94
            }
            if sx != 1.0 || sy != 1.0 {
                ctx.translateBy(x: k.rect.midX, y: k.rect.midY)
                ctx.scaleBy(x: sx, y: sy)
                ctx.translateBy(x: -k.rect.midX, y: -k.rect.midY)
            }
        }

        let textColor: UIColor
        if settings.glassPreset == .cleanMinimal {
            let fill = isPressed ? RainbowColorEngine.lerp(UIColor.fromHex(0x283052), col, t: 0.35)
                : (isMutedSpecial ? UIColor.fromHex(0x13172A) : UIColor.fromHex(0x1E2440))
            ctx.setFillColor(fill.withAlphaComponent(0.72 + glassOp * 0.25).cgColor)
            ctx.addPath(path.cgPath); ctx.fillPath()
            ctx.setStrokeColor(UIColor.white.withAlphaComponent(isPressed ? 0.9 : 0.22).cgColor)
            ctx.setLineWidth(0.75)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = .white
        } else if settings.glassPreset == .liquidGlass {
            // Pure Apple iOS 26 clear optical Liquid Glass pill (transparent lens body + prismatic rim + caustic bounce + tap water ripple)
            let pillR = min(r + 5.0, min(k.rect.width, k.rect.height) * 0.48)
            let pPath = UIBezierPath(roundedRect: k.rect, cornerRadius: pillR)
            // Soft outer drop rim (no muddy solid lip)
            let shadowLip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 1.4), cornerRadius: pillR)
            ctx.setFillColor(UIColor.black.withAlphaComponent(0.14).cgColor)
            ctx.addPath(shadowLip.cgPath); ctx.fillPath()

            let gradColors: CFArray
            if isActionKey {
                let a = min(0.56, 0.28 + glassOp * 0.24)
                gradColors = [
                    UIColor.fromHex(0x64C8FF, alpha: a).cgColor,
                    UIColor.fromHex(0x748BFF, alpha: a - 0.04).cgColor,
                    UIColor.fromHex(0xB478FF, alpha: a - 0.02).cgColor
                ] as CFArray
            } else {
                let baseA = min(0.24, (isMutedSpecial ? 0.08 : 0.05) + glassOp * 0.11 + (isPressed ? 0.10 : 0))
                gradColors = [
                    UIColor.white.withAlphaComponent(baseA + 0.08 * gloss).cgColor,
                    UIColor.fromHex(0xD8F2FF, alpha: baseA * 0.45).cgColor,
                    UIColor.fromHex(0xFFE6FA, alpha: baseA * 0.85).cgColor
                ] as CFArray
            }
            ctx.saveGState()
            ctx.addPath(pPath.cgPath); ctx.clip()
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: gradColors, locations: [0, 0.52, 1]) {
                ctx.drawLinearGradient(g, start: CGPoint(x: k.rect.minX, y: k.rect.minY), end: CGPoint(x: k.rect.maxX, y: k.rect.maxY), options: [])
            }
            if gloss > 0.04 {
                // Curved top specular arc highlight
                let sheenH = k.rect.height * 0.36
                if let sg = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [UIColor.white.withAlphaComponent((isActionKey ? 0.48 : 0.42) * gloss).cgColor, UIColor.clear.cgColor] as CFArray, locations: [0, 1]) {
                    ctx.drawLinearGradient(sg, start: CGPoint(x: 0, y: k.rect.minY), end: CGPoint(x: 0, y: k.rect.minY + sheenH), options: [])
                }
                // Subtle caustic inner light bounce at bottom edge
                if let cg = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [UIColor.clear.cgColor, UIColor.fromHex(0xB8F0FF, alpha: 0.24 * gloss).cgColor] as CFArray, locations: [0, 1]) {
                    ctx.drawLinearGradient(cg, start: CGPoint(x: 0, y: k.rect.maxY - k.rect.height * 0.28), end: CGPoint(x: 0, y: k.rect.maxY), options: [])
                }
            }
            // Refractive tap water-ripple ring + specular splash flash inside the glass key
            if settings.animationsEnabled && settings.animWaterRipple && waveStr > 0.01 && flashAgeSec < 0.42 {
                let prog = CGFloat(flashAgeSec / 0.42)
                let maxRad = hypot(k.rect.width, k.rect.height) * 0.85
                let curRad = max(4, maxRad * (1 - pow(1 - prog, 2)))
                let fade = (1 - prog) * waveStr
                ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.75 * fade).cgColor)
                ctx.setLineWidth(max(1.0, 2.8 * (1 - prog)))
                ctx.strokeEllipse(in: CGRect(x: flashTapPt.x - curRad, y: flashTapPt.y - curRad, width: curRad * 2, height: curRad * 2))
                ctx.setStrokeColor(UIColor.fromHex(0x6CE8FF, alpha: 0.55 * fade).cgColor)
                ctx.setLineWidth(1.4)
                let innerR = max(2, curRad * 0.72)
                ctx.strokeEllipse(in: CGRect(x: flashTapPt.x - innerR, y: flashTapPt.y - innerR, width: innerR * 2, height: innerR * 2))
                let bloomR = max(6, k.rect.height * 0.46 * (1 - prog * 0.4))
                ctx.setFillColor(UIColor.white.withAlphaComponent(0.32 * fade).cgColor)
                ctx.fillEllipse(in: CGRect(x: flashTapPt.x - bloomR, y: flashTapPt.y - bloomR, width: bloomR * 2, height: bloomR * 2))
            }
            ctx.restoreGState()

            // Prismatic chromatic dispersion rim (bright top-left white/cyan -> bottom-right magenta tint)
            let outerLayer = UIBezierPath(roundedRect: k.rect, cornerRadius: pillR)
            ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.68 + 0.28 * gloss).cgColor)
            ctx.setLineWidth(isPressed ? 1.45 : 1.0)
            ctx.addPath(outerLayer.cgPath); ctx.strokePath()
            let cyanRim = UIBezierPath(roundedRect: k.rect.insetBy(dx: 0.9, dy: 0.9), cornerRadius: max(3, pillR - 0.9))
            ctx.setStrokeColor(UIColor.fromHex(0x6CE8FF, alpha: 0.28 * (0.4 + 0.6 * gloss)).cgColor)
            ctx.setLineWidth(0.75)
            ctx.addPath(cyanRim.cgPath); ctx.strokePath()
            let magRim = UIBezierPath(roundedRect: k.rect.insetBy(dx: 1.6, dy: 1.6), cornerRadius: max(2.5, pillR - 1.6))
            ctx.setStrokeColor(UIColor.fromHex(0xFF7CE8, alpha: 0.22 * (0.4 + 0.6 * gloss)).cgColor)
            ctx.setLineWidth(0.65)
            ctx.addPath(magRim.cgPath); ctx.strokePath()
            textColor = .white
        } else if settings.glassPreset == .frostedBlur {
            // Matte sandblasted Frosted Glass: dense velvety diffusion, zero glossy top streak!
            let fr = min(r, min(k.rect.width, k.rect.height) * 0.34)
            let fPath = UIBezierPath(roundedRect: k.rect, cornerRadius: fr)
            let lip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 1.4), cornerRadius: fr)
            ctx.setFillColor(UIColor.fromHex(0x2B3A52, alpha: 0.15).cgColor)
            ctx.addPath(lip.cgPath); ctx.fillPath()
            let fa = min(0.92, (isMutedSpecial ? 0.56 : 0.65) + glassOp * 0.26)
            let topC = isActionKey ? UIColor.fromHex(0x607899, alpha: 0.85) : UIColor.fromHex(isPressed ? 0xFFFFFF : (isMutedSpecial ? 0xD9E1EB : 0xF5F7FA), alpha: fa)
            let botC = isActionKey ? UIColor.fromHex(0x4A6182, alpha: 0.88) : UIColor.fromHex(isPressed ? 0xE6ECF5 : (isMutedSpecial ? 0xCDD6E3 : 0xE6ECF3), alpha: fa)
            ctx.saveGState(); ctx.addPath(fPath.cgPath); ctx.clip()
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [topC.cgColor, botC.cgColor] as CFArray, locations: [0, 1]) {
                ctx.drawLinearGradient(g, start: CGPoint(x: 0, y: k.rect.minY), end: CGPoint(x: 0, y: k.rect.maxY), options: [])
            }
            ctx.restoreGState()
            ctx.setStrokeColor(UIColor.white.withAlphaComponent(isPressed ? 0.68 : 0.40).cgColor)
            ctx.setLineWidth(0.8)
            ctx.addPath(fPath.cgPath); ctx.strokePath()
            textColor = isActionKey ? .white : UIColor.fromHex(0x222C3D)
        } else if settings.glassPreset == .glossyCrystal {
            // High-shine wet sapphire lacquer Glossy Effect: hard-edged curved mirror reflection dome!
            let lip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 2.6), cornerRadius: r)
            ctx.setFillColor(UIColor.fromHex(0x000818, alpha: 0.50).cgColor)
            ctx.addPath(lip.cgPath); ctx.fillPath()
            let a = min(0.96, 0.66 + glassOp * 0.30)
            let topC = isActionKey ? UIColor.fromHex(0x1EE2FF, alpha: a) : UIColor.fromHex(isPressed ? 0x4CA4FF : (isMutedSpecial ? 0x1C3A6E : 0x3372CC), alpha: a)
            let botC = isActionKey ? UIColor.fromHex(0x006EFF, alpha: a) : UIColor.fromHex(isPressed ? 0x1C56BF : (isMutedSpecial ? 0x0B1C3D : 0x10326E), alpha: a)
            ctx.saveGState(); ctx.addPath(path.cgPath); ctx.clip()
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [topC.cgColor, botC.cgColor] as CFArray, locations: [0, 1]) {
                ctx.drawLinearGradient(g, start: CGPoint(x: 0, y: k.rect.minY), end: CGPoint(x: 0, y: k.rect.maxY), options: [])
            }
            if gloss > 0.04 {
                let splitY = k.rect.minY + k.rect.height * 0.47
                let dome = UIBezierPath()
                dome.move(to: CGPoint(x: k.rect.minX - 2, y: k.rect.minY - 2))
                dome.addLine(to: CGPoint(x: k.rect.maxX + 2, y: k.rect.minY - 2))
                dome.addLine(to: CGPoint(x: k.rect.maxX + 2, y: splitY - 2))
                dome.addQuadCurve(to: CGPoint(x: k.rect.minX - 2, y: splitY - 2), controlPoint: CGPoint(x: k.rect.midX, y: splitY + 4.5))
                dome.close()
                ctx.saveGState(); ctx.addPath(dome.cgPath); ctx.clip()
                if let sg = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [UIColor.white.withAlphaComponent(0.86 * gloss).cgColor, UIColor.white.withAlphaComponent(0.28 * gloss).cgColor] as CFArray, locations: [0, 1]) {
                    ctx.drawLinearGradient(sg, start: CGPoint(x: 0, y: k.rect.minY), end: CGPoint(x: 0, y: splitY), options: [])
                }
                ctx.restoreGState()
            }
            ctx.restoreGState()
            ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.75 + 0.22 * gloss).cgColor)
            ctx.setLineWidth(isPressed ? 1.4 : 1.05)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = .white
        } else if settings.glassPreset == .midnightDarkGlass {
            let lip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 2.0), cornerRadius: r)
            ctx.setFillColor(UIColor.black.withAlphaComponent(0.35).cgColor)
            ctx.addPath(lip.cgPath); ctx.fillPath()
            let topC = isActionKey ? UIColor.fromHex(0x3E68E6, alpha: 0.72 + glassOp * 0.22) : UIColor.fromHex(isMutedSpecial ? 0x1E2438 : 0x313954, alpha: 0.48 + glassOp * 0.44)
            let botC = isActionKey ? UIColor.fromHex(0x213C9E, alpha: 0.78 + glassOp * 0.18) : UIColor.fromHex(isMutedSpecial ? 0x121626 : 0x1E253A, alpha: 0.56 + glassOp * 0.40)
            ctx.saveGState(); ctx.addPath(path.cgPath); ctx.clip()
            if let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [topC.cgColor, botC.cgColor] as CFArray, locations: [0, 1]) {
                ctx.drawLinearGradient(g, start: CGPoint(x: 0, y: k.rect.minY), end: CGPoint(x: 0, y: k.rect.maxY), options: [])
            }
            ctx.restoreGState()
            ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.46 * (0.45 + 0.55 * gloss)).cgColor)
            ctx.setLineWidth(0.9)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = .white
        } else {
            switch settings.keyColorMode {
            case .distinctFill:
                let lip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 2.0), cornerRadius: r)
                ctx.setFillColor(UIColor.black.withAlphaComponent(0.38).cgColor)
                ctx.addPath(lip.cgPath); ctx.fillPath()

                let baseFill = isMutedSpecial ? RainbowColorEngine.lerp(UIColor.fromHex(0x1B203B), col, t: isPressed ? 0.45 : 0.16) : col
                ctx.setFillColor(baseFill.withAlphaComponent(min(0.92, 0.46 + glassOp * 0.44)).cgColor)
                ctx.addPath(path.cgPath); ctx.fillPath()

                if gloss > 0.04 {
                    let sheenH = k.rect.height * 0.40
                    let sheenRect = CGRect(x: k.rect.minX + 1.5, y: k.rect.minY + 1.2, width: k.rect.width - 3, height: sheenH)
                    let sheenPath = UIBezierPath(roundedRect: sheenRect, cornerRadius: r * 0.8)
                    ctx.saveGState()
                    ctx.addPath(sheenPath.cgPath); ctx.clip()
                    if let grad = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [UIColor.white.withAlphaComponent(0.45 * gloss).cgColor, UIColor.clear.cgColor] as CFArray, locations: [0, 1]) {
                        ctx.drawLinearGradient(grad, start: CGPoint(x: 0, y: sheenRect.minY), end: CGPoint(x: 0, y: sheenRect.maxY), options: [])
                    }
                    ctx.restoreGState()
                }

                ctx.setStrokeColor(UIColor.white.withAlphaComponent(isPressed ? 0.95 : (0.38 + 0.35 * gloss)).cgColor)
                ctx.setLineWidth(isPressed ? 1.35 : 0.85)
                ctx.addPath(path.cgPath); ctx.strokePath()
                textColor = isMutedSpecial ? .white : RainbowColorEngine.contrastText(on: baseFill)

            case .glowGlass:
                ctx.setFillColor(UIColor.fromHex(0x0A0D1E, alpha: 0.44 + glassOp * 0.38).cgColor)
                ctx.addPath(path.cgPath); ctx.fillPath()
                ctx.setFillColor(col.withAlphaComponent((isMutedSpecial ? 0.18 : 0.28) + flashStr * 0.38).cgColor)
                ctx.addPath(path.cgPath); ctx.fillPath()
                ctx.setStrokeColor(UIColor.white.withAlphaComponent(0.35 + 0.35 * gloss).cgColor)
                ctx.setLineWidth(1.0 + flashStr * 0.5)
                ctx.addPath(path.cgPath); ctx.strokePath()
                textColor = .white

            case .neonOutline:
                ctx.setFillColor((flashStr > 0.3 ? col.withAlphaComponent(0.45 + flashStr * 0.4) : UIColor.fromHex(0x060711, alpha: 0.52 + glassOp * 0.32)).cgColor)
                ctx.addPath(path.cgPath); ctx.fillPath()
                ctx.setStrokeColor(col.withAlphaComponent(0.42 + flashStr * 0.4).cgColor)
                ctx.setLineWidth(3.6)
                ctx.addPath(path.cgPath); ctx.strokePath()
                ctx.setStrokeColor(col.withAlphaComponent(0.98).cgColor)
                ctx.setLineWidth(1.4)
                ctx.addPath(path.cgPath); ctx.strokePath()
                textColor = flashStr > 0.3 ? .white : RainbowColorEngine.lerp(col, .white, t: 0.45)
            }
        }

        // Draw crisp label (with tight dark shadow ONLY behind glyph on Liquid Glass so white letters pop everywhere!)
        let fontSize: CGFloat = k.action == "SPACE" ? 11.5 : (k.label.count >= 4 ? 11.5 : 17.5)
        var attrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: fontSize, weight: .bold),
            .foregroundColor: textColor
        ]
        if settings.glassPreset == .liquidGlass {
            let sh = NSShadow()
            sh.shadowColor = UIColor.black.withAlphaComponent(0.72)
            sh.shadowBlurRadius = 3.0
            sh.shadowOffset = CGSize(width: 0, height: 1.0)
            attrs[.shadow] = sh
        }
        let sz = (k.label as NSString).size(withAttributes: attrs)
        (k.label as NSString).draw(at: CGPoint(x: k.rect.midX - sz.width / 2, y: k.rect.midY - sz.height / 2), withAttributes: attrs)

        // Subtle ☺ emoji long-press hint on dual-function comma key
        if k.action == "TXT:," {
            let hAttrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 9.5, weight: .bold),
                .foregroundColor: textColor.withAlphaComponent(0.75)
            ]
            ("☺" as NSString).draw(at: CGPoint(x: k.rect.maxX - 12, y: k.rect.minY + 3), withAttributes: hAttrs)
        }
        ctx.restoreGState()
    }
}

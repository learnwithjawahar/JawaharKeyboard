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
    let index: Int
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

/// Lightweight CADisplayLink + CoreGraphics rainbow wave & water splash keyboard view for iOS.
/// Tuned for iOS Keyboard Extension ~48MB RAM cap (bounded particles, no heavy offscreen caches).
final class RainbowKeyboardCanvasView: UIView {

    weak var actionDelegate: RainbowKeyboardActionDelegate?

    var settings: KeyboardSettings = KeyboardConfigStore.load() {
        didSet {
            if oldValue != settings {
                buildKeys()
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

    private var keys: [IOSKeyDef] = []
    private var ripples: [IOSRipple] = []
    private var particles: [IOSParticle] = []
    private var flashes: [Int: (color: UIColor, start: TimeInterval)] = [:]

    private var displayLink: CADisplayLink?
    private var animTime: CGFloat = 0
    private var lastFrame: TimeInterval = CACurrentMediaTime()
    private var targetHueShift: CGFloat = 0
    private var shownHueShift: CGFloat = 0
    private var lastTapNx: CGFloat = 0.5
    private var lastTapNy: CGFloat = 0.5
    private var lastShiftTap: TimeInterval = 0
    private var activeKey: IOSKeyDef?
    private var downPoint: CGPoint = .zero
    private var lastCursorX: CGFloat = 0
    private var cursorMode = false
    private var delTimer: Timer?
    private let impact = UIImpactFeedbackGenerator(style: .light)

    private let seeds: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }
    private let seeds2: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }
    private let seeds3: [CGFloat] = (0..<36).map { _ in CGFloat.random(in: 0...1) }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isMultipleTouchEnabled = true
        backgroundColor = .black
        startLoop()
    }

    required init?(coder: NSCoder) {
        super.init(coder: coder)
        isMultipleTouchEnabled = true
        startLoop()
    }

    deinit {
        displayLink?.invalidate()
        delTimer?.invalidate()
    }

    func startLoop() {
        displayLink?.invalidate()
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
        animTime += CGFloat(dt) * settings.waveSpeed
        let delta = targetHueShift - shownHueShift
        if abs(delta) > 0.2 {
            shownHueShift += delta * CGFloat(min(1.0, dt * 11.0))
        } else {
            shownHueShift = targetHueShift
        }
        if settings.waveSpeed > 0.01 || !ripples.isEmpty || !particles.isEmpty || !flashes.isEmpty || abs(delta) > 0.2 {
            setNeedsDisplay()
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        buildKeys()
    }

    private func buildKeys() {
        keys.removeAll()
        let w = bounds.width
        let h = bounds.height
        guard w > 20, h > 20 else { return }

        let padX: CGFloat = 2.6
        let padY: CGFloat = 3.2
        let topPad: CGFloat = 4
        let botPad: CGFloat = 4

        if page == .numeric {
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
                    keys.append(IOSKeyDef(rect: rect, label: item.0, action: item.1, isSpecial: special, index: idx))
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
            rows.append((["*", "\"", "'", ":", ";", "!", "?", "=", "~", "%"], 1.0))
            rows.append((["SYM2", "\\", "|", "[", "]", "{", "}", "<", "DEL"], 1.0))
        case .symbols2:
            rows.append((["`", "•", "√", "π", "÷", "×", "§", "Δ", "°", "^"], 1.0))
            rows.append((["€", "£", "$", "¢", "¥", "©", "®", "™", "✓", "★"], 1.0))
            rows.append((["SYM1", "♥", "♦", "♪", "→", "←", "↑", "↓", "DEL"], 1.0))
        case .numeric: break
        }

        let totalW = rows.reduce(0) { $0 + $1.1 } + 1.02
        let usableH = h - topPad - botPad
        var curY = topPad
        var idx = 0

        for (tokens, weight) in rows {
            let rh = usableH * (weight / totalW)
            let isHome = page == .alpha && isLatin && tokens.count == 9 && tokens.first == "a"
            let inset = isHome ? w * 0.048 : 0
            let units = tokens.reduce(CGFloat(0)) { $0 + (["SHIFT", "DEL", "SYM1", "SYM2", "HIMORE"].contains($1) ? 1.48 : 1.0) }
            var curX = inset
            for tok in tokens {
                let u: CGFloat = ["SHIFT", "DEL", "SYM1", "SYM2", "HIMORE"].contains(tok) ? 1.48 : 1.0
                let kw = (w - inset * 2) * (u / units)
                let rect = CGRect(x: curX + padX, y: curY + padY, width: kw - padX * 2, height: rh - padY * 2)
                switch tok {
                case "SHIFT":
                    keys.append(IOSKeyDef(rect: rect, label: "⇧", action: "SHIFT", isSpecial: true, index: idx))
                case "HIMORE":
                    keys.append(IOSKeyDef(rect: rect, label: hindiPage == 0 ? "अआ" : "कख", action: "HIMORE", isSpecial: true, index: idx))
                case "DEL":
                    keys.append(IOSKeyDef(rect: rect, label: "⌫", action: "DEL", isSpecial: true, index: idx))
                case "SYM1":
                    keys.append(IOSKeyDef(rect: rect, label: "?123", action: "PAGE:SYM1", isSpecial: true, index: idx))
                case "SYM2":
                    keys.append(IOSKeyDef(rect: rect, label: "=\\<", action: "PAGE:SYM2", isSpecial: true, index: idx))
                default:
                    let disp = (page == .alpha && isLatin && shiftState != .off) ? tok.uppercased() : tok
                    keys.append(IOSKeyDef(rect: rect, label: disp, action: "TXT:\(disp)", isSpecial: false, index: idx))
                }
                idx += 1
                curX += kw
            }
            curY += rh
        }

        let spaceTitle: String
        switch settings.language {
        case .english: spaceTitle = settings.englishDialect == .uk ? "English (UK)" : "English (US)"
        case .hinglish: spaceTitle = "Hinglish (EN→हि)"
        case .hindi: spaceTitle = "हिन्दी"
        }
        let bottom: [(String, String, CGFloat)] = [
            (page == .alpha ? "?123" : "ABC", page == .alpha ? "PAGE:SYM1" : "PAGE:ALPHA", 1.35),
            (",", "TXT:,", 0.85),
            ("😊", "EMOJI", 0.90),
            (spaceTitle, "SPACE", 3.65),
            ("🌐", "GLOBE", 0.85),
            (settings.language == .hindi ? "।" : ".", settings.language == .hindi ? "TXT:।" : "TXT:.", 0.85),
            (enterLabel, "ENTER", 1.45)
        ]
        let bUnits = bottom.reduce(CGFloat(0)) { $0 + $1.2 }
        var bx: CGFloat = 0
        for (lbl, act, u) in bottom {
            let bw = w * (u / bUnits)
            let rect = CGRect(x: bx + padX, y: curY + padY, width: bw - padX * 2, height: (h - botPad) - (curY + padY))
            let special = !["TXT:,", "TXT:.", "TXT:।"].contains(act)
            keys.append(IOSKeyDef(rect: rect, label: lbl, action: act, isSpecial: special, index: idx))
            idx += 1
            bx += bw
        }
    }

    private func findKey(at pt: CGPoint) -> IOSKeyDef? {
        if let hit = keys.first(where: { $0.rect.contains(pt) }) { return hit }
        return keys.min(by: {
            hypot(pt.x - $0.rect.midX, pt.y - $0.rect.midY) < hypot(pt.x - $1.rect.midX, pt.y - $1.rect.midY)
        }).flatMap {
            (abs(pt.x - $0.rect.midX) <= $0.rect.width * 0.78 && abs(pt.y - $0.rect.midY) <= $0.rect.height * 0.78) ? $0 : nil
        }
    }

    private func spawnSplash(at pt: CGPoint, key: IOSKeyDef?) {
        let now = CACurrentMediaTime()
        lastTapNx = max(0, min(1, pt.x / max(1, bounds.width)))
        lastTapNy = max(0, min(1, pt.y / max(1, bounds.height)))
        if settings.tapColorShift { targetHueShift += settings.tapShiftStep }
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
        if let k = key { flashes[k.index] = (color, now) }
        ripples.append(IOSRipple(x: pt.x, y: pt.y, start: now, color: color, maxR: 115 * settings.splashIntensity, seed: CGFloat.random(in: 0...50)))
        if ripples.count > 7 { ripples.removeFirst() }

        let count = Int(10 * settings.splashIntensity)
        for i in 0..<max(6, min(16, count)) {
            let ang = (2 * .pi * Double(i) / Double(max(1, count))) + Double.random(in: -0.2...0.2)
            let spd = CGFloat.random(in: 2.0...4.8) * settings.splashIntensity
            let pCol = (i % 3 == 0) ? color : RainbowColorEngine.shiftHue(color, degrees: CGFloat(i * 31))
            particles.append(IOSParticle(x: pt.x, y: pt.y, vx: CGFloat(cos(ang)) * spd, vy: CGFloat(sin(ang)) * spd - 1.6, color: pCol, size: CGFloat.random(in: 2.5...5.2), start: now, life: Double.random(in: 0.45...0.72)))
        }
        if particles.count > 72 { particles.removeFirst(particles.count - 72) }
        setNeedsDisplay()
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first else { return }
        let pt = t.location(in: self)
        downPoint = pt
        lastCursorX = pt.x
        cursorMode = false
        let hit = findKey(at: pt)
        activeKey = hit
        spawnSplash(at: pt, key: hit)
        if let k = hit {
            if settings.hapticEnabled { impact.impactOccurred() }
            if k.action == "DEL" {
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

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = touches.first, let k = activeKey, k.action == "SPACE" else { return }
        let pt = t.location(in: self)
        if abs(pt.x - downPoint.x) > 12 {
            cursorMode = true
            let diff = pt.x - lastCursorX
            if abs(diff) >= 14 {
                let steps = Int(diff / 14)
                actionDelegate?.didMoveCursor(steps: steps)
                lastCursorX += CGFloat(steps) * 14
            }
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        delTimer?.invalidate()
        delTimer = nil
        defer { activeKey = nil; cursorMode = false }
        guard !cursorMode, let k = activeKey, k.action != "DEL" else { return }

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

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        delTimer?.invalidate()
        delTimer = nil
        activeKey = nil
        cursorMode = false
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext() else { return }
        let w = bounds.width
        let h = bounds.height
        let now = CACurrentMediaTime()
        let palette = settings.activePalette

        // 1. Deep cosmic base + theme atmospheric effects
        ctx.setFillColor(UIColor.fromHex(settings.theme.bgBaseHex).cgColor)
        ctx.fill(bounds)
        drawAtmosphere(ctx, w: w, h: h, palette: palette)

        // 2. Sculpted 3D rainbow / glass / neon keycaps
        for k in keys {
            drawKey(ctx, k: k, w: w, h: h, palette: palette, now: now)
        }

        // 3. Undulating water splash ripples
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

        // 4. Water droplets / sparkles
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
        if let f = flashes[k.index] {
            let age = CGFloat((now - f.start) / 0.44)
            if age < 1 {
                flashStr = (1 - age) * (1 - age)
                col = RainbowColorEngine.lerp(col, f.color, t: flashStr * 0.85)
            }
        }
        let r = min(settings.keyCornerRadius, min(k.rect.width, k.rect.height) * 0.44)
        let path = UIBezierPath(roundedRect: k.rect, cornerRadius: r)
        let isMutedSpecial = k.isSpecial && k.action != "ENTER" && k.action != "SPACE" && !(k.action == "SHIFT" && shiftState != .off)

        let textColor: UIColor
        switch settings.keyColorMode {
        case .distinctFill:
            let lip = UIBezierPath(roundedRect: k.rect.offsetBy(dx: 0, dy: 2.2), cornerRadius: r)
            ctx.setFillColor((isMutedSpecial ? UIColor.black.withAlphaComponent(0.65) : RainbowColorEngine.vividShade(col, hueDelta: 14, valueScale: 0.42)).cgColor)
            ctx.addPath(lip.cgPath); ctx.fillPath()

            let fill = isMutedSpecial ? RainbowColorEngine.lerp(UIColor.fromHex(0x141830), col, t: 0.22) : col
            ctx.setFillColor(fill.withAlphaComponent(0.92).cgColor)
            ctx.addPath(path.cgPath); ctx.fillPath()

            ctx.setStrokeColor((isMutedSpecial ? col : UIColor.white).withAlphaComponent(flashStr > 0.2 ? 0.95 : 0.42).cgColor)
            ctx.setLineWidth(flashStr > 0.2 ? 1.8 : 1.0)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = isMutedSpecial ? .white : RainbowColorEngine.contrastText(on: fill)

        case .glowGlass:
            ctx.setFillColor(UIColor.fromHex(0x0A0D1E, alpha: 0.86).cgColor)
            ctx.addPath(path.cgPath); ctx.fillPath()
            ctx.setFillColor(col.withAlphaComponent((isMutedSpecial ? 0.22 : 0.34) + flashStr * 0.4).cgColor)
            ctx.addPath(path.cgPath); ctx.fillPath()
            ctx.setStrokeColor(col.withAlphaComponent(0.85).cgColor)
            ctx.setLineWidth(1.5 + flashStr)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = .white

        case .neonOutline:
            ctx.setFillColor((flashStr > 0.3 ? col.withAlphaComponent(0.45 + flashStr * 0.4) : UIColor.fromHex(0x060711, alpha: 0.88)).cgColor)
            ctx.addPath(path.cgPath); ctx.fillPath()
            ctx.setStrokeColor(col.withAlphaComponent(0.42 + flashStr * 0.4).cgColor)
            ctx.setLineWidth(4.0)
            ctx.addPath(path.cgPath); ctx.strokePath()
            ctx.setStrokeColor(col.withAlphaComponent(0.98).cgColor)
            ctx.setLineWidth(1.6)
            ctx.addPath(path.cgPath); ctx.strokePath()
            textColor = flashStr > 0.3 ? .white : RainbowColorEngine.lerp(col, .white, t: 0.45)
        }

        // Draw crisp label
        let fontSize: CGFloat = k.action == "SPACE" ? 11.5 : (k.label.count >= 4 ? 11.5 : 17.5)
        let attrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: fontSize, weight: .bold),
            .foregroundColor: textColor
        ]
        let sz = (k.label as NSString).size(withAttributes: attrs)
        (k.label as NSString).draw(at: CGPoint(x: k.rect.midX - sz.width / 2, y: k.rect.midY - sz.height / 2), withAttributes: attrs)
    }
}

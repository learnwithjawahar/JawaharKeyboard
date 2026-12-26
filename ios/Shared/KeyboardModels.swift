import Foundation
import UIKit

enum BgEffect: String, Codable {
    case waves, fire, space, matrix, sakura, snow, bubbles, lava
}

enum KbTheme: String, CaseIterable, Codable, Identifiable {
    case rainbowWave, fireBurn, spaceGalaxy, lavaMagma, neonCyber, oceanSplash
    case matrixRain, sakuraBreeze, iceCrystal, royalGold, auroraBorealis, sunsetFlame
    case candyPastel, popChrome, midnightViolet, customMaker

    var id: String { rawValue }

    var label: String {
        switch self {
        case .rainbowWave: return "Rainbow Wave"
        case .fireBurn: return "Fire Burn"
        case .spaceGalaxy: return "Space Galaxy"
        case .lavaMagma: return "Lava Magma"
        case .neonCyber: return "Neon Cyber"
        case .oceanSplash: return "Ocean Splash"
        case .matrixRain: return "Matrix Code"
        case .sakuraBreeze: return "Sakura Pink"
        case .iceCrystal: return "Ice Snow"
        case .royalGold: return "Royal Gold"
        case .auroraBorealis: return "Aurora Glow"
        case .sunsetFlame: return "Sunset Flame"
        case .candyPastel: return "Candy Pastel"
        case .popChrome: return "Pop Chrome"
        case .midnightViolet: return "Violet Nebula"
        case .customMaker: return "Color Maker"
        }
    }

    var hexColors: [UInt32] {
        switch self {
        case .rainbowWave: return [0xFF1E78, 0xFF6D00, 0xFFD600, 0x00E676, 0x00E5FF, 0x2979FF, 0xAA00FF]
        case .fireBurn: return [0xFF1700, 0xFF5E00, 0xFF9100, 0xFFD600, 0xFF3D00]
        case .spaceGalaxy: return [0x5E35B1, 0x3949AB, 0x00E5FF, 0xD500F9, 0x7C4DFF]
        case .lavaMagma: return [0xD50000, 0xFF3D00, 0xFF6D00, 0xFFAB00, 0x8E0000]
        case .neonCyber: return [0x00F0FF, 0x0091FF, 0x7C4DFF, 0xE040FB, 0xFF1E8E, 0x18FFFF]
        case .oceanSplash: return [0x2979FF, 0x00B8D4, 0x00F5FF, 0x64FFDA, 0x40C4FF]
        case .matrixRain: return [0x00E676, 0x00C853, 0x69F0AE, 0x1DE9B6, 0x00A152]
        case .sakuraBreeze: return [0xFF4081, 0xFF80AB, 0xF48FB1, 0xEA80FC, 0xFF5C8D]
        case .iceCrystal: return [0x80D8FF, 0x40C4FF, 0x00E5FF, 0xE1F5FE, 0x448AFF]
        case .royalGold: return [0xFFD700, 0xFFC107, 0xFFAB00, 0xFFE57F, 0xFF8F00]
        case .auroraBorealis: return [0x00F5A0, 0x00D9F5, 0x4FACFE, 0x7F00FF, 0xE100FF]
        case .sunsetFlame: return [0xFFEA00, 0xFF9100, 0xFF3D00, 0xFF006E, 0xB5179E]
        case .candyPastel: return [0xFF75B5, 0xFFB86C, 0xFFF275, 0x72EFB2, 0x70E4FF, 0xC792EA]
        case .popChrome: return [0xFF007F, 0xFFD000, 0x52FF00, 0x00F0FF, 0x7A00FF]
        case .midnightViolet: return [0x7C4DFF, 0x9C27B0, 0xE040FB, 0x651FFF, 0xFF4081]
        case .customMaker: return [0xFF2A85, 0xFFA800, 0x00E676, 0x00E5FF, 0x9C27FF]
        }
    }

    var bgBaseHex: UInt32 {
        switch self {
        case .rainbowWave: return 0x060714
        case .fireBurn: return 0x140502
        case .spaceGalaxy: return 0x040310
        case .lavaMagma: return 0x120303
        case .neonCyber: return 0x050A1B
        case .oceanSplash: return 0x04111D
        case .matrixRain: return 0x020C06
        case .sakuraBreeze: return 0x170812
        case .iceCrystal: return 0x050E1C
        case .royalGold: return 0x110D04
        case .auroraBorealis: return 0x051118
        case .sunsetFlame: return 0x14070D
        case .candyPastel: return 0x120E20
        case .popChrome: return 0x0C0717
        case .midnightViolet: return 0x0B0518
        case .customMaker: return 0x070816
        }
    }

    var bgEffect: BgEffect {
        switch self {
        case .fireBurn, .sunsetFlame: return .fire
        case .spaceGalaxy, .royalGold, .midnightViolet: return .space
        case .lavaMagma: return .lava
        case .matrixRain: return .matrix
        case .sakuraBreeze: return .sakura
        case .iceCrystal: return .snow
        case .oceanSplash, .candyPastel: return .bubbles
        default: return .waves
        }
    }
}

enum WaveStyle: String, CaseIterable, Codable {
    case horizontal, diagonal, plasma, radial, keyByKey
    var label: String {
        switch self {
        case .horizontal: return "Wave Flow"
        case .diagonal: return "Diagonal RGB"
        case .plasma: return "Liquid Wave"
        case .radial: return "Pulse Ripple"
        case .keyByKey: return "Rainbow Keys"
        }
    }
}

enum KeyColorMode: String, CaseIterable, Codable {
    case distinctFill, glowGlass, neonOutline
    var label: String {
        switch self {
        case .distinctFill: return "Full Color"
        case .glowGlass: return "Glow Glass"
        case .neonOutline: return "Neon Border"
        }
    }
}

enum GlassPreset: String, CaseIterable, Codable {
    case liquidGlass, frostedBlur, glossyCrystal, rainbowWaveGlass, midnightDarkGlass, cleanMinimal
    var label: String {
        switch self {
        case .liquidGlass: return "Liquid Glass"
        case .frostedBlur: return "Frosted"
        case .glossyCrystal: return "Glossy Effect"
        case .rainbowWaveGlass: return "Rainbow Glass"
        case .midnightDarkGlass: return "Midnight Glass"
        case .cleanMinimal: return "Clean Minimal"
        }
    }
    var subtitle: String {
        switch self {
        case .liquidGlass: return "Clear iOS 26 lens"
        case .frostedBlur: return "Matte • Grain • Blur"
        case .glossyCrystal: return "Wet shine • Mirror"
        case .rainbowWaveGlass: return "Liquid rainbow tint"
        case .midnightDarkGlass: return "Dark smoky + silver"
        case .cleanMinimal: return "Flat zero-blur"
        }
    }
}

enum SplashStyle: String, CaseIterable, Codable {
    case waterDrop, wavePulse, rainbowRing, neonBurst
    var label: String {
        switch self {
        case .waterDrop: return "Water Splash"
        case .wavePulse: return "Wave Pulse"
        case .rainbowRing: return "Rainbow Ring"
        case .neonBurst: return "Sparkle Burst"
        }
    }
}

enum KeyboardLang: String, CaseIterable, Codable {
    case english, hinglish, hindi
    var label: String {
        switch self {
        case .english: return "English"
        case .hinglish: return "Hinglish (अ)"
        case .hindi: return "हिन्दी"
        }
    }
    var shortLabel: String {
        switch self {
        case .english: return "EN"
        case .hinglish: return "EN→हि"
        case .hindi: return "हि"
        }
    }
}

enum EnglishDialect: String, CaseIterable, Codable {
    case us, uk
    var label: String { self == .uk ? "English (UK)" : "English (US)" }
}

enum SplitMode: String, CaseIterable, Codable {
    case autoLandscape, on, off
    var label: String {
        switch self {
        case .autoLandscape: return "Auto Landscape"
        case .on: return "Always Split"
        case .off: return "Off"
        }
    }
}

enum FontStyle: String, CaseIterable, Codable {
    case normal, bold, italic, boldItalic, sansBold, sansItalic, script, boldScript
    case doubleStruck, monospace, fraktur, bubble, wide, smallCaps

    var label: String {
        switch self {
        case .normal: return "Normal"
        case .bold: return "Bold"
        case .italic: return "Italic"
        case .boldItalic: return "Bold Italic"
        case .sansBold: return "Sans Bold"
        case .sansItalic: return "Sans Italic"
        case .script: return "Script"
        case .boldScript: return "Fancy"
        case .doubleStruck: return "Outline"
        case .monospace: return "Mono"
        case .fraktur: return "Gothic"
        case .bubble: return "Bubble"
        case .wide: return "Wide"
        case .smallCaps: return "Small"
        }
    }

    func transform(_ input: String) -> String {
        if self == .normal || input.isEmpty { return input }
        var out = ""
        for ch in input {
            out += mapChar(ch)
        }
        return out
    }

    private func scalar(_ v: UInt32) -> String {
        guard let u = UnicodeScalar(v) else { return "" }
        return String(u)
    }

    private func mapChar(_ c: Character) -> String {
        guard let ascii = c.asciiValue else { return String(c) }
        let isUpper = ascii >= 65 && ascii <= 90
        let isLower = ascii >= 97 && ascii <= 122
        let isDigit = ascii >= 48 && ascii <= 57
        let uIdx = UInt32(ascii) - 65
        let lIdx = UInt32(ascii) - 97
        let dIdx = UInt32(ascii) - 48

        switch self {
        case .normal: return String(c)
        case .bold:
            if isUpper { return scalar(0x1D400 + uIdx) }
            if isLower { return scalar(0x1D41A + lIdx) }
            if isDigit { return scalar(0x1D7CE + dIdx) }
        case .italic:
            if isUpper { return scalar(0x1D434 + uIdx) }
            if c == "h" { return "\u{210E}" }
            if isLower { return scalar(0x1D44E + lIdx) }
        case .boldItalic:
            if isUpper { return scalar(0x1D468 + uIdx) }
            if isLower { return scalar(0x1D482 + lIdx) }
        case .sansBold:
            if isUpper { return scalar(0x1D5D4 + uIdx) }
            if isLower { return scalar(0x1D5EE + lIdx) }
            if isDigit { return scalar(0x1D7EC + dIdx) }
        case .sansItalic:
            if isUpper { return scalar(0x1D608 + uIdx) }
            if isLower { return scalar(0x1D622 + lIdx) }
        case .script:
            let map: [Character: String] = ["B": "ℬ", "E": "ℰ", "F": "ℱ", "H": "ℋ", "I": "ℐ", "L": "ℒ", "M": "ℳ", "R": "ℛ", "e": "ℯ", "g": "ℊ", "o": "ℴ"]
            if let hit = map[c] { return hit }
            if isUpper { return scalar(0x1D49C + uIdx) }
            if isLower { return scalar(0x1D4B6 + lIdx) }
        case .boldScript:
            if isUpper { return scalar(0x1D4D0 + uIdx) }
            if isLower { return scalar(0x1D4EA + lIdx) }
        case .doubleStruck:
            let map: [Character: String] = ["C": "ℂ", "H": "ℍ", "N": "ℕ", "P": "ℙ", "Q": "ℚ", "R": "ℝ", "Z": "ℤ"]
            if let hit = map[c] { return hit }
            if isUpper { return scalar(0x1D538 + uIdx) }
            if isLower { return scalar(0x1D552 + lIdx) }
            if isDigit { return scalar(0x1D7D8 + dIdx) }
        case .monospace:
            if isUpper { return scalar(0x1D670 + uIdx) }
            if isLower { return scalar(0x1D68A + lIdx) }
            if isDigit { return scalar(0x1D7F6 + dIdx) }
        case .fraktur:
            let map: [Character: String] = ["C": "ℭ", "H": "ℌ", "I": "ℑ", "R": "ℜ", "Z": "ℨ"]
            if let hit = map[c] { return hit }
            if isUpper { return scalar(0x1D504 + uIdx) }
            if isLower { return scalar(0x1D51E + lIdx) }
        case .bubble:
            if isUpper { return scalar(0x24B6 + uIdx) }
            if isLower { return scalar(0x24D0 + lIdx) }
            if c == "0" { return "⓪" }
            if isDigit { return scalar(0x2460 + dIdx - 1) }
        case .wide:
            if ascii >= 33 && ascii <= 126 { return scalar(0xFF01 + UInt32(ascii) - 33) }
            if c == " " { return "\u{3000}" }
        case .smallCaps:
            let chars = Array("ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ")
            if isUpper { return String(chars[Int(uIdx)]) }
            if isLower { return String(chars[Int(lIdx)]) }
        }
        return String(c)
    }
}

struct KeyboardSettings: Codable, Equatable {
    var theme: KbTheme = .rainbowWave
    var customColorsHex: [UInt32] = KbTheme.customMaker.hexColors
    var waveStyle: WaveStyle = .diagonal
    var keyColorMode: KeyColorMode = .distinctFill
    var splashStyle: SplashStyle = .waterDrop
    var waveSpeed: CGFloat = 1.0
    var splashIntensity: CGFloat = 1.0
    var tapColorShift: Bool = true
    var tapShiftStep: CGFloat = 26.0
    var distinctKeyColors: Bool = true
    var keyCornerRadius: CGFloat = 10.0
    var heightPercent: Int = 100
    var showNumberRow: Bool = true
    var showSuggestions: Bool = true
    var autoCorrect: Bool = true
    var grammarCheck: Bool = true
    var autoCapitalize: Bool = true
    var doubleSpacePeriod: Bool = true
    var hapticEnabled: Bool = true
    var language: KeyboardLang = .english
    var englishDialect: EnglishDialect = .us
    var splitMode: SplitMode = .autoLandscape
    var leftSplitSpacePct: Int = 56
    var rightSplitSpacePct: Int = 68
    var splitGapPct: Int = 28
    var splitLeftWidthPct: Int = 36
    var splitRightWidthPct: Int = 36
    var splitOffsetY: Int = 0
    var splitSyncSize: Bool = false
    var fontStyle: FontStyle = .normal
    // Liquid Glass & Frosted Blur controls (default active on fresh install & upgrade)
    var glassPreset: GlassPreset = .liquidGlass
    var blurStrength: Int = 75
    var glassOpacity: Int = 55
    var glossIntensity: Int = 80
    // Complete animation controls (master OFF truly stops CADisplayLink)
    var animationsEnabled: Bool = true
    var animWaveRipple: Bool = true
    var animLiquidWobble: Bool = true
    var animWaterRipple: Bool = true
    var waveStrength: Int = 80
    var animSparkles: Bool = true
    var animBgMotion: Bool = true
    var animKeyPop: Bool = true
    var animSpeed: CGFloat = 1.0
    var animIntensity: Int = 85
    // Precision typing accuracy controls
    var precisionTouchMode: Bool = true
    var smartProximityAutoCorrect: Bool = true
    var updatedAt: TimeInterval = 0

    var activePalette: [UIColor] {
        let src = (theme == .customMaker && customColorsHex.count >= 2) ? customColorsHex : theme.hexColors
        return src.map { UIColor.fromHex($0) }
    }
}

final class KeyboardConfigStore {
    static let appGroup = "group.com.richainfotech.jawaharkeyboard"
    private static let keySettings = "jawahar_kb_settings_v4" // Auto-activates Clear iOS 26 Liquid Glass & Jelly physics!

    static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroup) ?? .standard
    }

    private static func decode(from ud: UserDefaults?) -> KeyboardSettings? {
        guard let data = ud?.data(forKey: keySettings) else { return nil }
        return try? JSONDecoder().decode(KeyboardSettings.self, from: data)
    }

    /// Reads newest settings between App Group and local UserDefaults.standard so free
    /// Sideloadly installs (which may strip App Groups) always persist in-keyboard changes!
    static func load() -> KeyboardSettings {
        let local = decode(from: .standard)
        let shared = decode(from: UserDefaults(suiteName: appGroup))
        switch (local, shared) {
        case let (l?, s?): return l.updatedAt >= s.updatedAt ? l : s
        case let (l?, nil): return l
        case let (nil, s?): return s
        case (nil, nil): return KeyboardSettings()
        }
    }

    static func save(_ s: KeyboardSettings) {
        var stamped = s
        stamped.updatedAt = Date().timeIntervalSince1970
        guard let data = try? JSONEncoder().encode(stamped) else { return }
        UserDefaults.standard.set(data, forKey: keySettings)
        UserDefaults(suiteName: appGroup)?.set(data, forKey: keySettings)
    }
}

extension UIColor {
    static func fromHex(_ hex: UInt32, alpha: CGFloat = 1.0) -> UIColor {
        UIColor(
            red: CGFloat((hex >> 16) & 0xFF) / 255.0,
            green: CGFloat((hex >> 8) & 0xFF) / 255.0,
            blue: CGFloat(hex & 0xFF) / 255.0,
            alpha: alpha
        )
    }

    func toHex() -> UInt32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        getRed(&r, green: &g, blue: &b, alpha: &a)
        return (UInt32(max(0, min(255, Int(r * 255)))) << 16) |
               (UInt32(max(0, min(255, Int(g * 255)))) << 8) |
               UInt32(max(0, min(255, Int(b * 255))))
    }
}

enum RainbowColorEngine {
    static func lerp(_ a: UIColor, _ b: UIColor, t: CGFloat) -> UIColor {
        let f = max(0, min(1, t))
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        a.getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        b.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return UIColor(red: r1 + (r2 - r1) * f, green: g1 + (g2 - g1) * f, blue: b1 + (b2 - b1) * f, alpha: 1.0)
    }

    static func sample(_ palette: [UIColor], rawT: CGFloat) -> UIColor {
        guard !palette.isEmpty else { return .cyan }
        if palette.count == 1 { return palette[0] }
        let mod = rawT.truncatingRemainder(dividingBy: 1.0)
        let t = mod < 0 ? mod + 1.0 : mod
        let scaled = t * CGFloat(palette.count)
        let idx = Int(scaled) % palette.count
        let next = (idx + 1) % palette.count
        let frac = scaled - floor(scaled)
        let smooth = frac * frac * (3 - 2 * frac)
        return lerp(palette[idx], palette[next], t: smooth)
    }

    static func shiftHue(_ color: UIColor, degrees: CGFloat) -> UIColor {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        let nh = (h + degrees / 360.0).truncatingRemainder(dividingBy: 1.0)
        return UIColor(hue: nh < 0 ? nh + 1.0 : nh, saturation: s, brightness: b, alpha: a)
    }

    static func vividShade(_ color: UIColor, hueDelta: CGFloat, valueScale: CGFloat, satFloor: CGFloat = 0.78) -> UIColor {
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        let nh = (h + hueDelta / 360.0).truncatingRemainder(dividingBy: 1.0)
        return UIColor(
            hue: nh < 0 ? nh + 1.0 : nh,
            saturation: max(s, satFloor),
            brightness: max(0.18, min(1.0, b * valueScale)),
            alpha: a
        )
    }

    static func keyColor(
        palette: [UIColor],
        waveStyle: WaveStyle,
        nx: CGFloat,
        ny: CGFloat,
        keyIndex: Int,
        timeSec: CGFloat,
        tapHueShift: CGFloat,
        distinctKeys: Bool,
        lastTapNx: CGFloat = 0.5,
        lastTapNy: CGFloat = 0.5
    ) -> UIColor {
        let phase = timeSec * 0.16
        let rawT: CGFloat
        switch waveStyle {
        case .horizontal:
            rawT = nx * 0.85 + sin(ny * .pi * 1.4 + timeSec * 1.8) * 0.08 - phase
        case .diagonal:
            rawT = nx * 0.62 + ny * 0.48 - phase
        case .plasma:
            let w1 = sin(nx * 4.5 + timeSec * 1.7)
            let w2 = cos(ny * 3.8 - timeSec * 1.3)
            let w3 = sin((nx + ny) * 3.2 + timeSec * 1.1)
            rawT = 0.5 + (w1 + w2 + w3) * 0.18 + phase * 0.55
        case .radial:
            let dist = hypot(nx - lastTapNx, (ny - lastTapNy) * 0.72)
            rawT = dist * 1.25 - phase * 1.5
        case .keyByKey:
            rawT = CGFloat(keyIndex) * 0.173 + nx * 0.25 + ny * 0.12 - phase * 0.65
        }
        let t = distinctKeys ? rawT + CGFloat(keyIndex % 11) * 0.041 : rawT
        let base = sample(palette, rawT: t)
        return tapHueShift == 0 ? base : shiftHue(base, degrees: tapHueShift)
    }

    static func contrastText(on bg: UIColor) -> UIColor {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        bg.getRed(&r, green: &g, blue: &b, alpha: &a)
        let lum = 0.299 * r + 0.587 * g + 0.114 * b
        return lum > 0.66 ? UIColor.fromHex(0x0E101E) : .white
    }
}

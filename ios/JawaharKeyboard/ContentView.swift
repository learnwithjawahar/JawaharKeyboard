import SwiftUI
import UIKit

struct PreviewKeyboardRepresentable: UIViewRepresentable {
    let settings: KeyboardSettings
    let onCommit: (String) -> Void
    let onDelete: () -> Void
    let onLang: (KeyboardLang) -> Void
    @Binding var triggerSplash: Int

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> RainbowKeyboardCanvasView {
        let v = RainbowKeyboardCanvasView()
        v.settings = settings
        v.actionDelegate = context.coordinator
        return v
    }

    func updateUIView(_ v: RainbowKeyboardCanvasView, context: Context) {
        context.coordinator.parent = self
        if v.settings != settings { v.settings = settings }
        if context.coordinator.lastSplash != triggerSplash {
            context.coordinator.lastSplash = triggerSplash
            v.demoSplash()
        }
    }

    final class Coordinator: NSObject, RainbowKeyboardActionDelegate {
        var parent: PreviewKeyboardRepresentable
        var lastSplash: Int = 0
        init(_ parent: PreviewKeyboardRepresentable) { self.parent = parent }
        func didCommitText(_ text: String) { parent.onCommit(text) }
        func didDeleteChar() { parent.onDelete() }
        func didEnter() { parent.onCommit(" ") }
        func didMoveCursor(steps: Int) {}
        func didToggleEmoji() { parent.onCommit("🌈") }
        func didAdvanceInputMode() {}
        func didToggleLanguage(_ next: KeyboardLang) { parent.onLang(next) }
    }
}

struct ContentView: View {
    @State private var settings = KeyboardConfigStore.load()
    @State private var tab = 0
    @State private var previewText = "Tap keys to splash! "
    @State private var splashCounter = 0
    @State private var testChat = ""
    @State private var testEmail = ""
    @State private var translatePair = GameTranslatorEngine.shared.loadPair()

    private var paletteGradient: LinearGradient {
        LinearGradient(colors: settings.activePalette.map { Color(uiColor: $0) }, startPoint: .leading, endPoint: .trailing)
    }

    private func update(_ next: KeyboardSettings) {
        settings = next
        KeyboardConfigStore.save(next)
    }

    var body: some View {
        ZStack {
            Color(red: 0.035, green: 0.043, blue: 0.082).ignoresSafeArea()
            VStack(spacing: 10) {
                // Header
                HStack(spacing: 10) {
                    if let img = Bundle.main.url(forResource: "richa_logo", withExtension: "png")
                        .flatMap({ UIImage(contentsOfFile: $0.path) }) ?? UIImage(named: "richa_logo") {
                        Image(uiImage: img)
                            .resizable()
                            .scaledToFill()
                            .frame(width: 46, height: 46)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(paletteGradient, lineWidth: 1.5))
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Jawahar Keyboard")
                            .font(.system(size: 20, weight: .heavy))
                            .foregroundStyle(paletteGradient)
                        Text("Richa Infotech • Made by Jawahar with ❤")
                            .font(.system(size: 11))
                            .foregroundColor(Color(white: 0.72))
                    }
                    Spacer()
                    Button("Splash!") { splashCounter += 1 }
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .background(paletteGradient)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                }
                .padding(.horizontal, 14)

                // Live preview card
                VStack(spacing: 0) {
                    HStack {
                        Text(previewText.isEmpty ? "Tap keys below…" : previewText)
                            .font(.system(size: 13))
                            .foregroundColor(previewText.isEmpty ? .gray : .white)
                            .lineLimit(1)
                        Spacer()
                        Button("Reset") { previewText = "" }
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(Color(red: 0.5, green: 0.87, blue: 0.92))
                    }
                    .padding(.horizontal, 12).padding(.vertical, 7)

                    PreviewKeyboardRepresentable(
                        settings: settings,
                        onCommit: { txt in
                            let out = (settings.language == .english && settings.fontStyle != .normal) ? settings.fontStyle.transform(txt) : txt
                            previewText = String((previewText + out).suffix(60))
                        },
                        onDelete: { if !previewText.isEmpty { previewText.removeLast() } },
                        onLang: { l in var n = settings; n.language = l; update(n) },
                        triggerSplash: $splashCounter
                    )
                    .frame(height: 210)
                }
                .background(
                    settings.splitMode == .on
                        ? AnyShapeStyle(Color.clear)
                        : AnyShapeStyle(LinearGradient(
                            colors: settings.glassPreset == .liquidGlass
                                ? [Color(red: 0.09, green: 0.24, blue: 0.44), Color(red: 0.19, green: 0.15, blue: 0.36), Color(red: 0.07, green: 0.26, blue: 0.38)]
                                : (settings.glassPreset == .frostedBlur
                                    ? [Color(red: 0.91, green: 0.93, blue: 0.95), Color(red: 0.77, green: 0.81, blue: 0.87)]
                                    : (settings.glassPreset == .glossyCrystal
                                        ? [Color(red: 0.05, green: 0.16, blue: 0.35), Color(red: 0.11, green: 0.31, blue: 0.58), Color(red: 0.04, green: 0.11, blue: 0.23)]
                                        : (settings.glassPreset == .midnightDarkGlass
                                            ? [Color(red: 0.08, green: 0.11, blue: 0.18), Color(red: 0.16, green: 0.21, blue: 0.34)]
                                            : (settings.glassPreset == .cleanMinimal
                                                ? [Color(red: 0.07, green: 0.08, blue: 0.15), Color(red: 0.07, green: 0.08, blue: 0.15)]
                                                : [Color(red: 0.24, green: 0.39, blue: 0.65), Color(red: 0.48, green: 0.30, blue: 0.66), Color(red: 0.12, green: 0.50, blue: 0.64)])))),
                            startPoint: .topLeading, endPoint: .bottomTrailing
                        ))
                )
                .clipShape(RoundedRectangle(cornerRadius: 18))
                .overlay(RoundedRectangle(cornerRadius: 18).stroke(settings.splitMode == .on ? Color.clear : Color.white.opacity(0.65), lineWidth: 1.2))
                .padding(.horizontal, 12)

                // Unmissable Visual Theme Selector Gallery right on Home Screen (Top Section)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(GlassPreset.allCases, id: \.self) { gp in
                            let sel = settings.glassPreset == gp
                            let isLight = (gp == .frostedBlur)
                            Button {
                                var n = settings; n.glassPreset = gp; update(n)
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(sel ? "✓ \(gp.label)" : gp.label)
                                        .font(.system(size: 11.5, weight: .heavy))
                                        .foregroundColor(isLight ? Color(red: 0.12, green: 0.24, blue: 0.39) : .white)
                                        .lineLimit(1)
                                    Text(gp.subtitle)
                                        .font(.system(size: 9.5))
                                        .foregroundColor(isLight ? Color(red: 0.16, green: 0.27, blue: 0.43).opacity(0.8) : Color.white.opacity(0.8))
                                        .lineLimit(1)
                                }
                                .frame(width: 136, alignment: .leading)
                                .padding(.horizontal, 10).padding(.vertical, 8)
                                .background(
                                    LinearGradient(
                                        colors: gp == .liquidGlass ? [Color(red: 0.11, green: 0.30, blue: 0.56), Color(red: 0.24, green: 0.16, blue: 0.46), Color(red: 0.08, green: 0.32, blue: 0.44)]
                                            : gp == .frostedBlur ? [Color(red: 0.94, green: 0.95, blue: 0.97), Color(red: 0.81, green: 0.85, blue: 0.89)]
                                            : gp == .glossyCrystal ? [Color(red: 0.18, green: 0.45, blue: 0.82), Color(red: 0.05, green: 0.18, blue: 0.42)]
                                            : gp == .rainbowWaveGlass ? [Color.pink, Color.cyan]
                                            : gp == .midnightDarkGlass ? [Color(red: 0.16, green: 0.19, blue: 0.28), Color(red: 0.05, green: 0.06, blue: 0.13)]
                                            : [Color(red: 0.12, green: 0.14, blue: 0.25), Color(red: 0.07, green: 0.09, blue: 0.16)],
                                        startPoint: .topLeading, endPoint: .bottomTrailing
                                    )
                                )
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                                .overlay(RoundedRectangle(cornerRadius: 14).stroke(sel ? Color.white : Color.white.opacity(0.35), lineWidth: sel ? 2.2 : 1))
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                }

                // Tabs
                HStack(spacing: 8) {
                    ForEach([(0, "🎨 Themes"), (1, "⌨ Features"), (2, "📱 Setup")], id: \.0) { idx, title in
                        Button {
                            tab = idx
                        } label: {
                            Text(title)
                                .font(.system(size: 12, weight: .bold))
                                .foregroundColor(.white)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 9)
                                .background(tab == idx ? AnyShapeStyle(paletteGradient) : AnyShapeStyle(Color(red: 0.10, green: 0.12, blue: 0.21)))
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                        }
                    }
                }
                .padding(.horizontal, 12)

                ScrollView {
                    VStack(spacing: 12) {
                        if tab == 0 {
                            themesTab
                        } else if tab == 1 {
                            featuresTab
                        } else {
                            setupTab
                        }
                    }
                    .padding(.horizontal, 14).padding(.bottom, 20)
                }
            }
            .padding(.top, 8)
        }
    }

    private var themesTab: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Preset Themes (16 Styles • Fire, Space, Matrix & more)")
                .font(.system(size: 14, weight: .bold)).foregroundColor(.white)
            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                ForEach(KbTheme.allCases) { t in
                    let isSel = settings.theme == t
                    Button {
                        var n = settings; n.theme = t; update(n)
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            RoundedRectangle(cornerRadius: 8)
                                .fill(LinearGradient(colors: t.hexColors.map { Color(uiColor: UIColor.fromHex($0)) }, startPoint: .leading, endPoint: .trailing))
                                .frame(height: 18)
                            Text(isSel ? "✓ \(t.label)" : t.label)
                                .font(.system(size: 12, weight: isSel ? .bold : .medium))
                                .foregroundColor(.white)
                        }
                        .padding(9)
                        .background(Color(red: 0.10, green: 0.12, blue: 0.22))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(isSel ? Color.white : Color.white.opacity(0.16), lineWidth: isSel ? 2 : 1))
                    }
                }
            }

            Group {
                Text("Liquid Glass & Frosted Blur").font(.caption).foregroundColor(.cyan)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(GlassPreset.allCases, id: \.self) { gp in
                            chip(gp.label, active: settings.glassPreset == gp) { var n = settings; n.glassPreset = gp; update(n) }
                        }
                    }
                }
                VStack(alignment: .leading) {
                    Text("Blur Intensity: \(settings.blurStrength)%").font(.caption).foregroundColor(.white)
                    Slider(value: Binding(get: { Double(settings.blurStrength) }, set: { var n = settings; n.blurStrength = Int($0); update(n) }), in: 0...100, step: 1)
                }
                VStack(alignment: .leading) {
                    Text("Frosted Opacity: \(settings.glassOpacity)%").font(.caption).foregroundColor(.white)
                    Slider(value: Binding(get: { Double(settings.glassOpacity) }, set: { var n = settings; n.glassOpacity = Int($0); update(n) }), in: 15...90, step: 1)
                }
                VStack(alignment: .leading) {
                    Text("Liquid Gloss / Rim Shine: \(settings.glossIntensity)%").font(.caption).foregroundColor(.white)
                    Slider(value: Binding(get: { Double(settings.glossIntensity) }, set: { var n = settings; n.glossIntensity = Int($0); update(n) }), in: 0...100, step: 1)
                }

                Divider().background(Color.white.opacity(0.15))
                Toggle("Enable Animations (Master OFF)", isOn: Binding(get: { settings.animationsEnabled }, set: { var n = settings; n.animationsEnabled = $0; update(n) })).foregroundColor(.white)
                if settings.animationsEnabled {
                    Toggle("Liquid Splash Wobble (Jelly)", isOn: Binding(get: { settings.animLiquidWobble }, set: { var n = settings; n.animLiquidWobble = $0; update(n) })).foregroundColor(.white)
                    Toggle("Water Ripple Wave", isOn: Binding(get: { settings.animWaterRipple }, set: { var n = settings; n.animWaterRipple = $0; update(n) })).foregroundColor(.white)
                    VStack(alignment: .leading) {
                        Text("Wave / Wobble Strength: \(settings.waveStrength)%").font(.caption).foregroundColor(.white)
                        Slider(value: Binding(get: { Double(settings.waveStrength) }, set: { var n = settings; n.waveStrength = Int($0); update(n) }), in: 0...100, step: 1)
                    }
                    Toggle("Tap Wave / Ripple", isOn: Binding(get: { settings.animWaveRipple }, set: { var n = settings; n.animWaveRipple = $0; update(n) })).foregroundColor(.white)
                    Toggle("Sparkles / Particles", isOn: Binding(get: { settings.animSparkles }, set: { var n = settings; n.animSparkles = $0; update(n) })).foregroundColor(.white)
                    Toggle("Background Rainbow Motion", isOn: Binding(get: { settings.animBgMotion }, set: { var n = settings; n.animBgMotion = $0; update(n) })).foregroundColor(.white)
                    Toggle("Key Press Pop / Glow", isOn: Binding(get: { settings.animKeyPop }, set: { var n = settings; n.animKeyPop = $0; update(n) })).foregroundColor(.white)
                    VStack(alignment: .leading) {
                        Text("Animation Speed: \(String(format: "%.2fx", settings.animSpeed))").font(.caption).foregroundColor(.white)
                        Slider(value: Binding(get: { Double(settings.animSpeed) }, set: { var n = settings; n.animSpeed = CGFloat($0); update(n) }), in: 0.25...2.0)
                    }
                    VStack(alignment: .leading) {
                        Text("Animation Intensity: \(settings.animIntensity)%").font(.caption).foregroundColor(.white)
                        Slider(value: Binding(get: { Double(settings.animIntensity) }, set: { var n = settings; n.animIntensity = Int($0); update(n) }), in: 0...100, step: 1)
                    }
                }

                Divider().background(Color.white.opacity(0.15))
                Text("Wave Pattern").font(.caption).foregroundColor(.gray)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(WaveStyle.allCases, id: \.self) { ws in
                            chip(ws.label, active: settings.waveStyle == ws) { var n = settings; n.waveStyle = ws; update(n) }
                        }
                    }
                }
                Text("Key Color Mode").font(.caption).foregroundColor(.gray)
                HStack {
                    ForEach(KeyColorMode.allCases, id: \.self) { km in
                        chip(km.label, active: settings.keyColorMode == km) { var n = settings; n.keyColorMode = km; update(n) }
                    }
                }
                Text("Splash Effect").font(.caption).foregroundColor(.gray)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(SplashStyle.allCases, id: \.self) { sp in
                            chip(sp.label, active: settings.splashStyle == sp) { var n = settings; n.splashStyle = sp; update(n) }
                        }
                    }
                }
                Toggle("Tap Changes Color", isOn: Binding(get: { settings.tapColorShift }, set: { var n = settings; n.tapColorShift = $0; update(n) })).foregroundColor(.white)
                VStack(alignment: .leading) {
                    Text("Wave Speed: \(String(format: "%.1fx", settings.waveSpeed))").font(.caption).foregroundColor(.white)
                    Slider(value: Binding(get: { Double(settings.waveSpeed) }, set: { var n = settings; n.waveSpeed = CGFloat($0); update(n) }), in: 0...2.4)
                }
                VStack(alignment: .leading) {
                    Text("Keyboard Height: \(settings.heightPercent)%").font(.caption).foregroundColor(.white)
                    Slider(value: Binding(get: { Double(settings.heightPercent) }, set: { var n = settings; n.heightPercent = Int($0); update(n) }), in: 68...135, step: 1)
                }
            }
        }
        .padding(14).background(Color(red: 0.075, green: 0.086, blue: 0.165)).clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private var featuresTab: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Language & Fonts").font(.system(size: 14, weight: .bold)).foregroundColor(.white)
            HStack {
                ForEach(KeyboardLang.allCases, id: \.self) { l in
                    chip(l.label, active: settings.language == l) { var n = settings; n.language = l; update(n) }
                }
            }
            HStack {
                ForEach(EnglishDialect.allCases, id: \.self) { d in
                    chip(d.label, active: settings.englishDialect == d) { var n = settings; n.englishDialect = d; update(n) }
                }
            }
            Text("Live Game Translator (EN / Hinglish → Urdu)").font(.caption).foregroundColor(.cyan)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    ForEach(TranslatePair.allCases, id: \.self) { p in
                        chip(p.label, active: translatePair == p) {
                            translatePair = p
                            GameTranslatorEngine.shared.savePair(p)
                        }
                    }
                }
            }
            Text("Tap 'UR' on the keyboard toolbar to open the translucent Mini Translator Strip or ⇄ to replace chat text directly. Turn ON 'Allow Full Access' for live online Hinglish/sentence translation (common gaming phrases work offline!).")
                .font(.system(size: 11)).foregroundColor(Color(white: 0.72))
            Text("Split Keyboard (Landscape / Gaming)").font(.caption).foregroundColor(.cyan)
            HStack {
                ForEach(SplitMode.allCases, id: \.self) { sm in
                    chip(sm.label, active: settings.splitMode == sm) { var n = settings; n.splitMode = sm; update(n) }
                }
            }
            VStack(alignment: .leading) {
                Text("Left Spacebar: \(settings.leftSplitSpacePct)%").font(.caption).foregroundColor(.white)
                Slider(value: Binding(get: { Double(settings.leftSplitSpacePct) }, set: { var n = settings; n.leftSplitSpacePct = Int($0); update(n) }), in: 35...72, step: 1)
            }
            VStack(alignment: .leading) {
                Text("Right Spacebar: \(settings.rightSplitSpacePct)%").font(.caption).foregroundColor(.white)
                Slider(value: Binding(get: { Double(settings.rightSplitSpacePct) }, set: { var n = settings; n.rightSplitSpacePct = Int($0); update(n) }), in: 40...78, step: 1)
            }
            VStack(alignment: .leading) {
                Text("Split Center Gap: \(settings.splitGapPct)%").font(.caption).foregroundColor(.white)
                Slider(value: Binding(get: { Double(settings.splitGapPct) }, set: { var n = settings; n.splitGapPct = Int($0); update(n) }), in: 10...46, step: 1)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    ForEach(FontStyle.allCases, id: \.self) { fs in
                        chip("\(fs.label) (\(fs.transform("Abc")))", active: settings.fontStyle == fs) { var n = settings; n.fontStyle = fs; update(n) }
                    }
                }
            }
            Toggle("Precision Touch Mode (Fix M↔N)", isOn: Binding(get: { settings.precisionTouchMode }, set: { var n = settings; n.precisionTouchMode = $0; update(n) })).foregroundColor(.white)
            Toggle("Smart Proximity Auto-Correct", isOn: Binding(get: { settings.smartProximityAutoCorrect }, set: { var n = settings; n.smartProximityAutoCorrect = $0; update(n) })).foregroundColor(.white)
            Toggle("Number Row (1–0)", isOn: Binding(get: { settings.showNumberRow }, set: { var n = settings; n.showNumberRow = $0; update(n) })).foregroundColor(.white)
            Toggle("Auto-Correct (gile → file)", isOn: Binding(get: { settings.autoCorrect }, set: { var n = settings; n.autoCorrect = $0; update(n) })).foregroundColor(.white)
            Toggle("Grammar Check", isOn: Binding(get: { settings.grammarCheck }, set: { var n = settings; n.grammarCheck = $0; update(n) })).foregroundColor(.white)
            Toggle("Haptic Vibration", isOn: Binding(get: { settings.hapticEnabled }, set: { var n = settings; n.hapticEnabled = $0; update(n) })).foregroundColor(.white)
        }
        .padding(14).background(Color(red: 0.075, green: 0.086, blue: 0.165)).clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private var setupTab: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Enable on iPhone (Settings Steps)").font(.system(size: 14, weight: .bold)).foregroundColor(.white)
            Text("1. Open iPhone Settings → General → Keyboard → Keyboards\n2. Tap \"Add New Keyboard…\" → Select Jawahar Keyboard\n3. Tap Jawahar Keyboard → Turn ON \"Allow Full Access\" (for haptics, 48h text clipboard paste & email memory)\n4. Tap the 🌐 key on your keyboard to switch to Jawahar Keyboard, and use the EN / EN→हि / हि chip above the keys to switch languages!")
                .font(.system(size: 12.5)).foregroundColor(Color(white: 0.8))
            TextField("Test typing / Hinglish / Suggestions…", text: $testChat)
                .padding(10).background(Color(red: 0.10, green: 0.12, blue: 0.22)).cornerRadius(10).foregroundColor(.white)
            TextField("Test email (@gmail.com chips)…", text: $testEmail)
                .keyboardType(.emailAddress).textInputAutocapitalization(.never)
                .padding(10).background(Color(red: 0.10, green: 0.12, blue: 0.22)).cornerRadius(10).foregroundColor(.white)
            Text("Note: On iPhone, updates are distributed via TestFlight or the App Store (Apple prohibits self-updating IPA downloads).")
                .font(.system(size: 11)).foregroundColor(.gray)
        }
        .padding(14).background(Color(red: 0.075, green: 0.086, blue: 0.165)).clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func chip(_ label: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.system(size: 12, weight: active ? .bold : .medium))
                .foregroundColor(active ? .black : .white)
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(active ? Color.cyan : Color(red: 0.13, green: 0.15, blue: 0.26))
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
    }
}

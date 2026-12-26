import UIKit

/// Native iOS UIInputViewController for Jawahar Keyboard.
/// Includes: 54pt suggestion bar, front-row Paste chip (text + image when Full Access enabled),
/// smart @gmail.com / @hotmail.com email suggestions, Hinglish (karogi->करोगी, jawahar->जवाहर),
/// fat-finger autocorrect (gile->file), 14 fancy Unicode fonts, and "Made by Jawahar with ❤" footer.
final class KeyboardViewController: UIInputViewController, RainbowKeyboardActionDelegate {

    private var settings = KeyboardConfigStore.load()
    private var backdropBlurView = UIVisualEffectView()
    private var headerRow = UIStackView()
    private var langButton = UIButton(type: .system)
    private var settingsButton = UIButton(type: .system)
    private var topBar = UIStackView()
    private var canvas = RainbowKeyboardCanvasView()
    private var quickDrawer = UIScrollView()
    private var quickStack = UIStackView()
    private var showingQuickSettings = false
    private var footerLabel = UILabel()
    private var heightConstraint: NSLayoutConstraint?

    private var currentWord = ""
    private var lastAutoOrig: String?
    private var lastAutoRepl: String?
    private var lastSpaceTime: TimeInterval = 0

    override func viewDidLoad() {
        super.viewDidLoad()
        settings = KeyboardConfigStore.load()
        view.backgroundColor = .clear

        backdropBlurView.translatesAutoresizingMaskIntoConstraints = false
        applyBackdropMaterial()
        view.addSubview(backdropBlurView)

        headerRow.axis = .horizontal
        headerRow.spacing = 5
        headerRow.alignment = .fill
        headerRow.translatesAutoresizingMaskIntoConstraints = false

        langButton.titleLabel?.font = UIFont.systemFont(ofSize: 11.5, weight: .heavy)
        langButton.setTitleColor(.black, for: .normal)
        langButton.backgroundColor = UIColor.fromHex(0x00E5FF)
        langButton.layer.cornerRadius = 11
        langButton.widthAnchor.constraint(equalToConstant: 48).isActive = true
        langButton.addAction(UIAction { [weak self] _ in
            guard let self = self else { return }
            let vals = KeyboardLang.allCases
            let idx = vals.firstIndex(of: self.settings.language) ?? 0
            self.didToggleLanguage(vals[(idx + 1) % vals.count])
        }, for: .touchUpInside)

        settingsButton.setTitle("🎨", for: .normal)
        settingsButton.titleLabel?.font = UIFont.systemFont(ofSize: 15, weight: .bold)
        settingsButton.setTitleColor(.white, for: .normal)
        settingsButton.backgroundColor = UIColor.white.withAlphaComponent(0.18)
        settingsButton.layer.cornerRadius = 11
        settingsButton.layer.borderWidth = 0.8
        settingsButton.layer.borderColor = UIColor.white.withAlphaComponent(0.32).cgColor
        settingsButton.widthAnchor.constraint(equalToConstant: 36).isActive = true
        settingsButton.addAction(UIAction { [weak self] _ in
            self?.toggleQuickSettings()
        }, for: .touchUpInside)

        topBar.axis = .horizontal
        topBar.spacing = 5
        topBar.alignment = .fill
        topBar.distribution = .fillEqually

        headerRow.addArrangedSubview(langButton)
        headerRow.addArrangedSubview(topBar)
        headerRow.addArrangedSubview(settingsButton)

        canvas.settings = settings
        canvas.showGlobeKey = needsInputModeSwitchKey
        canvas.actionDelegate = self
        canvas.borderTieProvider = { [weak self] a, b in
            guard let self = self else { return 0 }
            return WordAndGrammarEngine.shared.borderPrefixTieScore(
                prefixRaw: self.currentWord, a: a, b: b,
                language: self.settings.language, dialect: self.settings.englishDialect
            )
        }
        canvas.translatesAutoresizingMaskIntoConstraints = false

        quickDrawer.isHidden = true
        quickDrawer.backgroundColor = UIColor.fromHex(0x0A0D1E, alpha: 0.90)
        quickDrawer.layer.cornerRadius = 14
        quickDrawer.translatesAutoresizingMaskIntoConstraints = false
        quickStack.axis = .vertical
        quickStack.spacing = 8
        quickStack.translatesAutoresizingMaskIntoConstraints = false
        quickDrawer.addSubview(quickStack)

        footerLabel.text = "Made by Jawahar with ❤"
        footerLabel.textAlignment = .center
        footerLabel.font = UIFont.systemFont(ofSize: 11, weight: .bold)
        footerLabel.textColor = UIColor.fromHex(0x00E5FF)
        footerLabel.translatesAutoresizingMaskIntoConstraints = false

        view.addSubview(headerRow)
        view.addSubview(canvas)
        view.addSubview(quickDrawer)
        view.addSubview(footerLabel)

        let bodyH = CGFloat(236 * settings.heightPercent / 100)
        let hc = canvas.heightAnchor.constraint(equalToConstant: max(165, min(330, bodyH)))
        heightConstraint = hc

        NSLayoutConstraint.activate([
            backdropBlurView.topAnchor.constraint(equalTo: view.topAnchor),
            backdropBlurView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            backdropBlurView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            backdropBlurView.bottomAnchor.constraint(equalTo: view.bottomAnchor),

            headerRow.topAnchor.constraint(equalTo: view.topAnchor, constant: 5),
            headerRow.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 6),
            headerRow.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -6),
            headerRow.heightAnchor.constraint(equalToConstant: 46),

            canvas.topAnchor.constraint(equalTo: headerRow.bottomAnchor, constant: 4),
            canvas.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            canvas.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            hc,

            quickDrawer.topAnchor.constraint(equalTo: canvas.topAnchor, constant: 2),
            quickDrawer.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 6),
            quickDrawer.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -6),
            quickDrawer.bottomAnchor.constraint(equalTo: canvas.bottomAnchor, constant: -2),

            quickStack.topAnchor.constraint(equalTo: quickDrawer.topAnchor, constant: 10),
            quickStack.leadingAnchor.constraint(equalTo: quickDrawer.leadingAnchor, constant: 10),
            quickStack.trailingAnchor.constraint(equalTo: quickDrawer.trailingAnchor, constant: -10),
            quickStack.bottomAnchor.constraint(equalTo: quickDrawer.bottomAnchor, constant: -10),
            quickStack.widthAnchor.constraint(equalTo: quickDrawer.widthAnchor, constant: -20),

            footerLabel.topAnchor.constraint(equalTo: canvas.bottomAnchor),
            footerLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            footerLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            footerLabel.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            footerLabel.heightAnchor.constraint(equalToConstant: 0)
        ])
        footerLabel.isHidden = true

        refreshBar()
        applyAutoShiftIfNeeded()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        settings = KeyboardConfigStore.load()
        view.backgroundColor = .clear
        inputView?.backgroundColor = .clear
        applyBackdropMaterial()
        canvas.showGlobeKey = needsInputModeSwitchKey
        canvas.settings = settings
        canvas.startLoop()
        heightConstraint?.constant = max(165, min(330, CGFloat(236 * settings.heightPercent / 100)))
        capturePasteboardIfAllowed()
        refreshBar()
    }

    private func applyBackdropMaterial() {
        let isSplit = settings.splitMode == .on ||
            (settings.splitMode == .autoLandscape && traitCollection.verticalSizeClass == .compact)
        backdropBlurView.isHidden = isSplit
        if isSplit { return }
        if #available(iOS 26.0, *),
           settings.glassPreset == .liquidGlass || settings.glassPreset == .rainbowWaveGlass {
            backdropBlurView.effect = UIGlassEffect(style: .regular)
        } else if settings.glassPreset == .cleanMinimal {
            backdropBlurView.effect = nil
        } else if settings.glassPreset == .midnightDarkGlass || settings.glassPreset == .glossyCrystal {
            backdropBlurView.effect = UIBlurEffect(style: .systemThinMaterialDark)
        } else {
            backdropBlurView.effect = UIBlurEffect(style: .systemUltraThinMaterial)
        }
        backdropBlurView.alpha = settings.glassPreset == .cleanMinimal
            ? 0.14
            : (settings.glassPreset == .frostedBlur ? 0.92 : CGFloat(0.45 + Double(settings.blurStrength) * 0.005))
    }

    private func saveAndApplySettings(_ next: KeyboardSettings) {
        settings = next
        KeyboardConfigStore.save(next)
        applyBackdropMaterial()
        canvas.settings = next
        refreshBar()
    }

    private func toggleQuickSettings() {
        showingQuickSettings.toggle()
        quickDrawer.isHidden = !showingQuickSettings
        canvas.isHidden = showingQuickSettings
        settingsButton.backgroundColor = showingQuickSettings
            ? UIColor.fromHex(0x00E5FF)
            : UIColor.white.withAlphaComponent(0.18)
        settingsButton.setTitleColor(showingQuickSettings ? .black : .white, for: .normal)
        if showingQuickSettings { rebuildQuickSettings() }
    }

    private func rebuildQuickSettings() {
        quickStack.arrangedSubviews.forEach { $0.removeFromSuperview() }

        func addToggle(_ title: String, isOn: Bool, onChange: @escaping (Bool) -> Void) {
            let row = UIStackView()
            row.axis = .horizontal
            row.alignment = .center
            let lbl = UILabel()
            lbl.text = title
            lbl.font = UIFont.systemFont(ofSize: 12.5, weight: .semibold)
            lbl.textColor = .white
            let sw = UISwitch()
            sw.isOn = isOn
            sw.onTintColor = UIColor.fromHex(0x00C8FF)
            sw.addAction(UIAction { [weak self] _ in
                onChange(sw.isOn)
                self?.rebuildQuickSettings()
            }, for: .valueChanged)
            row.addArrangedSubview(lbl)
            row.addArrangedSubview(sw)
            quickStack.addArrangedSubview(row)
        }

        func addSlider(_ title: String, value: Float, minVal: Float, maxVal: Float, onChange: @escaping (Float) -> Void) {
            let lbl = UILabel()
            lbl.text = title
            lbl.font = UIFont.systemFont(ofSize: 11.5, weight: .medium)
            lbl.textColor = UIColor(white: 0.85, alpha: 1)
            let sl = UISlider()
            sl.minimumValue = minVal
            sl.maximumValue = maxVal
            sl.value = value
            sl.minimumTrackTintColor = UIColor.fromHex(0x00E5FF)
            sl.addAction(UIAction { _ in onChange(sl.value) }, for: .valueChanged)
            quickStack.addArrangedSubview(lbl)
            quickStack.addArrangedSubview(sl)
        }

        let header = UILabel()
        header.text = "Quick Settings (Liquid Glass • Anim • Accuracy)"
        header.font = UIFont.systemFont(ofSize: 12.5, weight: .heavy)
        header.textColor = UIColor.fromHex(0x00E5FF)
        quickStack.addArrangedSubview(header)

        // Visual 2-column Glass Theme Picker (all 6 themes!)
        let pairs = stride(from: 0, to: GlassPreset.allCases.count, by: 2).map {
            Array(GlassPreset.allCases[$0..<min($0 + 2, GlassPreset.allCases.count)])
        }
        for pair in pairs {
            let gRow = UIStackView()
            gRow.axis = .horizontal
            gRow.spacing = 6
            gRow.distribution = .fillEqually
            for preset in pair {
                let sel = settings.glassPreset == preset
                let b = UIButton(type: .system)
                b.setTitle(sel ? "✓ \(preset.label)" : preset.label, for: .normal)
                b.titleLabel?.font = UIFont.systemFont(ofSize: 11.5, weight: .bold)
                b.setTitleColor(sel ? .black : .white, for: .normal)
                b.backgroundColor = sel ? UIColor.fromHex(0x00E5FF) : UIColor.white.withAlphaComponent(0.16)
                b.layer.cornerRadius = 10
                b.layer.borderWidth = sel ? 1.5 : 0.8
                b.layer.borderColor = (sel ? UIColor.white : UIColor.white.withAlphaComponent(0.32)).cgColor
                b.heightAnchor.constraint(equalToConstant: 34).isActive = true
                b.addAction(UIAction { [weak self] _ in
                    guard let self = self else { return }
                    var n = self.settings; n.glassPreset = preset
                    self.saveAndApplySettings(n)
                    self.rebuildQuickSettings()
                }, for: .touchUpInside)
                gRow.addArrangedSubview(b)
            }
            quickStack.addArrangedSubview(gRow)
        }

        addToggle("Enable Animations (Master)", isOn: settings.animationsEnabled) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.animationsEnabled = v; self.saveAndApplySettings(n)
        }
        let splitRow = UIStackView()
        splitRow.axis = .horizontal; splitRow.spacing = 6; splitRow.distribution = .fillEqually
        for sm in SplitMode.allCases {
            let sel = settings.splitMode == sm
            let b = UIButton(type: .system)
            b.setTitle(sm.label, for: .normal)
            b.titleLabel?.font = UIFont.systemFont(ofSize: 10.5, weight: .bold)
            b.setTitleColor(sel ? .black : .white, for: .normal)
            b.backgroundColor = sel ? UIColor.fromHex(0x00E5FF) : UIColor.white.withAlphaComponent(0.16)
            b.layer.cornerRadius = 10
            b.heightAnchor.constraint(equalToConstant: 32).isActive = true
            b.addAction(UIAction { [weak self] _ in
                guard let self = self else { return }
                var n = self.settings; n.splitMode = sm
                self.saveAndApplySettings(n)
                self.rebuildQuickSettings()
            }, for: .touchUpInside)
            splitRow.addArrangedSubview(b)
        }
        quickStack.addArrangedSubview(splitRow)
        addSlider("Left Spacebar (\(settings.leftSplitSpacePct)%)", value: Float(settings.leftSplitSpacePct), minVal: 35, maxVal: 72) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.leftSplitSpacePct = Int(v); self.saveAndApplySettings(n)
        }
        addSlider("Right Spacebar (\(settings.rightSplitSpacePct)%)", value: Float(settings.rightSplitSpacePct), minVal: 40, maxVal: 78) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.rightSplitSpacePct = Int(v); self.saveAndApplySettings(n)
        }
        addSlider("Split Center Gap (\(settings.splitGapPct)%)", value: Float(settings.splitGapPct), minVal: 10, maxVal: 46) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.splitGapPct = Int(v); self.saveAndApplySettings(n)
        }
        let resetSplitBtn = UIButton(type: .system)
        resetSplitBtn.setTitle("↻ Reset Split Layout", for: .normal)
        resetSplitBtn.titleLabel?.font = UIFont.systemFont(ofSize: 11.5, weight: .bold)
        resetSplitBtn.setTitleColor(.white, for: .normal)
        resetSplitBtn.backgroundColor = UIColor.white.withAlphaComponent(0.16)
        resetSplitBtn.layer.cornerRadius = 10
        resetSplitBtn.heightAnchor.constraint(equalToConstant: 32).isActive = true
        resetSplitBtn.addAction(UIAction { [weak self] _ in
            guard let self = self else { return }
            var n = self.settings
            n.leftSplitSpacePct = 56; n.rightSplitSpacePct = 68; n.splitGapPct = 28
            n.splitLeftWidthPct = 36; n.splitRightWidthPct = 36; n.splitOffsetY = 0
            self.saveAndApplySettings(n)
            self.rebuildQuickSettings()
        }, for: .touchUpInside)
        quickStack.addArrangedSubview(resetSplitBtn)
        if settings.animationsEnabled {
            addToggle("Tap Wave / Ripple", isOn: settings.animWaveRipple) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animWaveRipple = v; self.saveAndApplySettings(n)
            }
            addToggle("Sparkles / Particles", isOn: settings.animSparkles) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animSparkles = v; self.saveAndApplySettings(n)
            }
            addToggle("Background Motion", isOn: settings.animBgMotion) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animBgMotion = v; self.saveAndApplySettings(n)
            }
            addToggle("Key Press Pop", isOn: settings.animKeyPop) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animKeyPop = v; self.saveAndApplySettings(n)
            }
            addSlider("Animation Speed (\(String(format: "%.2fx", settings.animSpeed)))", value: Float(settings.animSpeed), minVal: 0.25, maxVal: 2.0) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animSpeed = CGFloat(v); self.saveAndApplySettings(n)
            }
            addSlider("Animation Intensity (\(settings.animIntensity)%)", value: Float(settings.animIntensity), minVal: 0, maxVal: 100) { [weak self] v in
                guard let self = self else { return }
                var n = self.settings; n.animIntensity = Int(v); self.saveAndApplySettings(n)
            }
        }
        addSlider("Blur Intensity (\(settings.blurStrength)%)", value: Float(settings.blurStrength), minVal: 0, maxVal: 100) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.blurStrength = Int(v); self.saveAndApplySettings(n)
        }
        addSlider("Frosted Opacity (\(settings.glassOpacity)%)", value: Float(settings.glassOpacity), minVal: 15, maxVal: 90) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.glassOpacity = Int(v); self.saveAndApplySettings(n)
        }
        addSlider("Liquid Gloss / Rim Shine (\(settings.glossIntensity)%)", value: Float(settings.glossIntensity), minVal: 0, maxVal: 100) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.glossIntensity = Int(v); self.saveAndApplySettings(n)
        }
        addToggle("Precision Touch (Fix M↔N)", isOn: settings.precisionTouchMode) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.precisionTouchMode = v; self.saveAndApplySettings(n)
        }
        addToggle("Smart Proximity Auto-Correct", isOn: settings.smartProximityAutoCorrect) { [weak self] v in
            guard let self = self else { return }
            var n = self.settings; n.smartProximityAutoCorrect = v; self.saveAndApplySettings(n)
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        canvas.stopLoop()
    }

    private func capturePasteboardIfAllowed() {
        guard hasFullAccess else { return }
        if let txt = UIPasteboard.general.string {
            WordAndGrammarEngine.shared.saveClip(txt)
        }
    }

    private func makeChip(_ title: String, primary: Bool = false, action: @escaping () -> Void) -> UIButton {
        let btn = UIButton(type: .system)
        btn.setTitle(title, for: .normal)
        btn.setTitleColor(.white, for: .normal)
        btn.titleLabel?.font = UIFont.systemFont(ofSize: 13.5, weight: primary ? .bold : .semibold)
        btn.titleLabel?.lineBreakMode = .byTruncatingTail
        btn.titleLabel?.adjustsFontSizeToFitWidth = true
        btn.titleLabel?.minimumScaleFactor = 0.72
        btn.backgroundColor = primary ? UIColor.fromHex(0x00838F, alpha: 0.9) : UIColor.white.withAlphaComponent(0.14)
        btn.layer.cornerRadius = 11
        btn.layer.borderWidth = 1
        btn.layer.borderColor = (primary ? UIColor.fromHex(0x00E5FF) : UIColor.white.withAlphaComponent(0.28)).cgColor
        btn.addAction(UIAction { _ in action() }, for: .touchUpInside)
        return btn
    }

    private func isWordChar(_ ch: Character) -> Bool {
        if ch.isLetter || ch == "'" { return true }
        return ch.unicodeScalars.contains { s in
            (0x0900...0x0963).contains(s.value) || (0x0966...0x097F).contains(s.value)
        }
    }

    private func isWordText(_ text: String) -> Bool {
        !text.isEmpty && text.allSatisfy { isWordChar($0) }
    }

    private func saveEmailIfPresent(in before: String) {
        let lastTok = before.split(whereSeparator: { $0.isWhitespace }).last.map(String.init) ?? ""
        if lastTok.contains("@") {
            WordAndGrammarEngine.shared.saveEmail(lastTok)
        }
    }

    private func applyAutoShiftIfNeeded() {
        guard settings.autoCapitalize, settings.language != .hindi, canvas.shiftState != .capsLock else { return }
        let before = textDocumentProxy.documentContextBeforeInput ?? ""
        let trimmed = before.trimmingCharacters(in: .whitespaces)
        if trimmed.isEmpty || before.hasSuffix("\n") ||
            (before.hasSuffix(" ") && trimmed.last.map({ ".!?".contains($0) }) == true) {
            canvas.shiftState = .on
        }
    }

    private func refreshBar() {
        langButton.setTitle(settings.language.shortLabel, for: .normal)
        topBar.arrangedSubviews.forEach { $0.removeFromSuperview() }
        let before = textDocumentProxy.documentContextBeforeInput ?? ""
        let lastTok = before.split(separator: " ", omittingEmptySubsequences: false).last.map(String.init) ?? ""

        // Smart email domain bar
        if textDocumentProxy.keyboardType == .emailAddress || lastTok.contains("@") {
            for email in WordAndGrammarEngine.shared.savedEmails().prefix(1) {
                topBar.addArrangedSubview(makeChip(email, primary: true) { [weak self] in
                    guard let self = self else { return }
                    for _ in 0..<lastTok.count { self.textDocumentProxy.deleteBackward() }
                    self.textDocumentProxy.insertText(email)
                    self.currentWord = ""
                    self.refreshBar()
                })
            }
            for dom in ["@gmail.com", "@hotmail.com", "@yahoo.com"] {
                topBar.addArrangedSubview(makeChip(dom) { [weak self] in
                    guard let self = self else { return }
                    if let atIdx = lastTok.firstIndex(of: "@") {
                        let tailLen = lastTok.distance(from: atIdx, to: lastTok.endIndex)
                        for _ in 0..<tailLen { self.textDocumentProxy.deleteBackward() }
                    }
                    self.textDocumentProxy.insertText(dom)
                    self.currentWord = ""
                    self.refreshBar()
                })
            }
            return
        }

        // Grammar fix pill
        if settings.grammarCheck && currentWord.isEmpty && settings.language == .english,
           let g = WordAndGrammarEngine.shared.checkGrammar(before) {
            topBar.addArrangedSubview(makeChip("Fix: \"\(g.fix)\" (\(g.reason))", primary: true) { [weak self] in
                guard let self = self else { return }
                for _ in 0..<g.bad.count { self.textDocumentProxy.deleteBackward() }
                self.textDocumentProxy.insertText(g.fix)
                self.refreshBar()
            })
            return
        }

        // Front-row Paste chip (48h clipboard!) when not mid-word
        let clips = currentWord.isEmpty ? WordAndGrammarEngine.shared.loadClips() : []
        if let latest = clips.first {
            let short = latest.text.replacingOccurrences(of: "\n", with: " ")
            let label = "📋 \(short.prefix(14))\(short.count > 14 ? "…" : "")"
            topBar.addArrangedSubview(makeChip(label, primary: true) { [weak self] in
                self?.textDocumentProxy.insertText(latest.text)
                self?.refreshBar()
            })
        }

        let items: [String]
        if !currentWord.isEmpty {
            switch settings.language {
            case .hinglish: items = HinglishEngine.shared.candidates(currentWord, hindiDict: WordAndGrammarEngine.shared.hiDict)
            case .hindi: items = WordAndGrammarEngine.shared.suggestHindi(prefix: currentWord)
            case .english: items = WordAndGrammarEngine.shared.suggest(prefix: currentWord, dialect: settings.englishDialect)
            }
        } else {
            let prev = before.trimmingCharacters(in: .whitespaces).split(separator: " ").last.map(String.init)
            items = WordAndGrammarEngine.shared.continuousNext(prev, language: settings.language)
        }

        for (i, w) in items.prefix(!clips.isEmpty ? 2 : 3).enumerated() {
            topBar.addArrangedSubview(makeChip(w, primary: i == 0 && !currentWord.isEmpty) { [weak self] in
                guard let self = self else { return }
                for _ in 0..<self.currentWord.count { self.textDocumentProxy.deleteBackward() }
                self.textDocumentProxy.insertText("\(w) ")
                self.currentWord = ""
                self.refreshBar()
            })
        }
    }

    // MARK: RainbowKeyboardActionDelegate

    func didCommitText(_ text: String) {
        let now = CACurrentMediaTime()
        if settings.language == .english && settings.fontStyle != .normal &&
            text.count == 1 && text.first!.isASCII && (text.first!.isLetter || text.first!.isNumber) {
            textDocumentProxy.insertText(settings.fontStyle.transform(text))
            lastAutoOrig = nil; lastAutoRepl = nil
            currentWord = ""
            refreshBar()
            return
        }
        if text == " " && settings.doubleSpacePeriod && currentWord.isEmpty && now - lastSpaceTime < 0.36 {
            let before = textDocumentProxy.documentContextBeforeInput ?? ""
            if before.hasSuffix(" ") {
                textDocumentProxy.deleteBackward()
                textDocumentProxy.insertText(". ")
                lastSpaceTime = 0
                refreshBar()
                applyAutoShiftIfNeeded()
                return
            }
        }

        let isBoundary = [" ", ".", ",", "!", "?", ";", ":"].contains(text)
        let beforeBoundary = textDocumentProxy.documentContextBeforeInput ?? ""
        let curTok = beforeBoundary.split(whereSeparator: { $0.isWhitespace }).last.map(String.init) ?? ""
        let inEmailField = textDocumentProxy.keyboardType == .emailAddress || curTok.contains("@")
        if isBoundary {
            saveEmailIfPresent(in: beforeBoundary)
        }
        if isBoundary && !currentWord.isEmpty && !inEmailField {
            if settings.language == .hinglish {
                let dev = HinglishEngine.shared.primary(currentWord, smartProximity: settings.smartProximityAutoCorrect)
                if dev != currentWord {
                    for _ in 0..<currentWord.count { textDocumentProxy.deleteBackward() }
                    textDocumentProxy.insertText(dev + text)
                    lastAutoOrig = currentWord; lastAutoRepl = dev + text
                    currentWord = ""
                    refreshBar()
                    applyAutoShiftIfNeeded()
                    return
                }
            } else if settings.language == .english && settings.autoCorrect && settings.smartProximityAutoCorrect,
                      let fix = WordAndGrammarEngine.shared.bestAutoCorrect(currentWord, dialect: settings.englishDialect) {
                for _ in 0..<currentWord.count { textDocumentProxy.deleteBackward() }
                textDocumentProxy.insertText(fix + text)
                lastAutoOrig = currentWord; lastAutoRepl = fix + text
                currentWord = ""
                refreshBar()
                applyAutoShiftIfNeeded()
                return
            }
        }

        textDocumentProxy.insertText(text)
        lastAutoOrig = nil; lastAutoRepl = nil
        if text == " " {
            lastSpaceTime = now
            currentWord = ""
            applyAutoShiftIfNeeded()
        } else if isWordText(text) {
            currentWord += text
        } else {
            currentWord = ""
        }
        refreshBar()
    }

    func didDeleteChar() {
        if let orig = lastAutoOrig, let repl = lastAutoRepl,
           (textDocumentProxy.documentContextBeforeInput ?? "").hasSuffix(repl) {
            for _ in 0..<repl.count { textDocumentProxy.deleteBackward() }
            textDocumentProxy.insertText(orig)
            lastAutoOrig = nil; lastAutoRepl = nil
            currentWord = orig
            refreshBar()
            return
        }
        textDocumentProxy.deleteBackward()
        let before = textDocumentProxy.documentContextBeforeInput ?? ""
        var tail = ""
        for ch in before.reversed() {
            if isWordChar(ch) { tail.insert(ch, at: tail.startIndex) } else { break }
        }
        currentWord = tail
        refreshBar()
        applyAutoShiftIfNeeded()
    }

    func didEnter() {
        saveEmailIfPresent(in: textDocumentProxy.documentContextBeforeInput ?? "")
        if !currentWord.isEmpty && settings.language == .hinglish {
            let dev = HinglishEngine.shared.primary(currentWord, smartProximity: settings.smartProximityAutoCorrect)
            for _ in 0..<currentWord.count { textDocumentProxy.deleteBackward() }
            textDocumentProxy.insertText(dev)
            currentWord = ""
        }
        textDocumentProxy.insertText("\n")
        currentWord = ""
        refreshBar()
        applyAutoShiftIfNeeded()
    }

    func didMoveCursor(steps: Int) {
        textDocumentProxy.adjustTextPosition(byCharacterOffset: steps)
    }

    func didToggleEmoji() {
        // Opens Apple system emoji / next keyboard switcher cleanly inside iOS extension limits.
        advanceToNextInputMode()
    }

    func didAdvanceInputMode() {
        advanceToNextInputMode()
    }

    func didToggleLanguage(_ next: KeyboardLang) {
        settings.language = next
        canvas.settings = settings
        KeyboardConfigStore.save(settings)
        currentWord = ""
        refreshBar()
    }
}

import UIKit

/// Native iOS UIInputViewController for Jawahar Keyboard.
/// Includes: 54pt suggestion bar, front-row Paste chip (text + image when Full Access enabled),
/// smart @gmail.com / @hotmail.com email suggestions, Hinglish (karogi->करोगी, jawahar->जवाहर),
/// fat-finger autocorrect (gile->file), 14 fancy Unicode fonts, and "Made by Jawahar with ❤" footer.
final class KeyboardViewController: UIInputViewController, RainbowKeyboardActionDelegate {

    private var settings = KeyboardConfigStore.load()
    private var headerRow = UIStackView()
    private var langButton = UIButton(type: .system)
    private var topBar = UIStackView()
    private var canvas = RainbowKeyboardCanvasView()
    private var footerLabel = UILabel()
    private var heightConstraint: NSLayoutConstraint?

    private var currentWord = ""
    private var lastAutoOrig: String?
    private var lastAutoRepl: String?
    private var lastSpaceTime: TimeInterval = 0

    override func viewDidLoad() {
        super.viewDidLoad()
        settings = KeyboardConfigStore.load()
        view.backgroundColor = UIColor.fromHex(settings.theme.bgBaseHex)

        headerRow.axis = .horizontal
        headerRow.spacing = 5
        headerRow.alignment = .fill
        headerRow.translatesAutoresizingMaskIntoConstraints = false

        langButton.titleLabel?.font = UIFont.systemFont(ofSize: 11.5, weight: .heavy)
        langButton.setTitleColor(.black, for: .normal)
        langButton.backgroundColor = UIColor.fromHex(0x00E5FF)
        langButton.layer.cornerRadius = 11
        langButton.widthAnchor.constraint(equalToConstant: 50).isActive = true
        langButton.addAction(UIAction { [weak self] _ in
            guard let self = self else { return }
            let vals = KeyboardLang.allCases
            let idx = vals.firstIndex(of: self.settings.language) ?? 0
            let next = vals[(idx + 1) % vals.count]
            self.didToggleLanguage(next)
        }, for: .touchUpInside)

        topBar.axis = .horizontal
        topBar.spacing = 5
        topBar.alignment = .fill
        topBar.distribution = .fillEqually

        headerRow.addArrangedSubview(langButton)
        headerRow.addArrangedSubview(topBar)

        canvas.settings = settings
        canvas.actionDelegate = self
        canvas.translatesAutoresizingMaskIntoConstraints = false

        footerLabel.text = "Made by Jawahar with ❤"
        footerLabel.textAlignment = .center
        footerLabel.font = UIFont.systemFont(ofSize: 11, weight: .bold)
        footerLabel.textColor = UIColor.fromHex(0x00E5FF)
        footerLabel.translatesAutoresizingMaskIntoConstraints = false

        view.addSubview(headerRow)
        view.addSubview(canvas)
        view.addSubview(footerLabel)

        let bodyH = CGFloat(236 * settings.heightPercent / 100)
        let hc = canvas.heightAnchor.constraint(equalToConstant: max(165, min(330, bodyH)))
        heightConstraint = hc

        NSLayoutConstraint.activate([
            headerRow.topAnchor.constraint(equalTo: view.topAnchor, constant: 5),
            headerRow.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 6),
            headerRow.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -6),
            headerRow.heightAnchor.constraint(equalToConstant: 46),

            canvas.topAnchor.constraint(equalTo: headerRow.bottomAnchor, constant: 4),
            canvas.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            canvas.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            hc,

            footerLabel.topAnchor.constraint(equalTo: canvas.bottomAnchor, constant: 2),
            footerLabel.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            footerLabel.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            footerLabel.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -4),
            footerLabel.heightAnchor.constraint(equalToConstant: 20)
        ])

        refreshBar()
        applyAutoShiftIfNeeded()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        settings = KeyboardConfigStore.load()
        canvas.settings = settings
        canvas.startLoop()
        view.backgroundColor = UIColor.fromHex(settings.theme.bgBaseHex)
        heightConstraint?.constant = max(165, min(330, CGFloat(236 * settings.heightPercent / 100)))
        capturePasteboardIfAllowed()
        refreshBar()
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
                let dev = HinglishEngine.shared.primary(currentWord)
                if dev != currentWord {
                    for _ in 0..<currentWord.count { textDocumentProxy.deleteBackward() }
                    textDocumentProxy.insertText(dev + text)
                    lastAutoOrig = currentWord; lastAutoRepl = dev + text
                    currentWord = ""
                    refreshBar()
                    applyAutoShiftIfNeeded()
                    return
                }
            } else if settings.language == .english && settings.autoCorrect,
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
            let dev = HinglishEngine.shared.primary(currentWord)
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

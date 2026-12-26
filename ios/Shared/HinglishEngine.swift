import Foundation

/// Matra-accurate Hinglish Roman -> Devanagari engine matching Android.
/// Fixes word-final 'i' -> 'ी' (karogi -> करोगी, jaogi -> जाओगी) and never crashes on Devanagari backspace!
final class HinglishEngine {
    static let shared = HinglishEngine()

    private let builtIn: [String: [String]] = [
        "jawahar": ["जवाहर"], "richa": ["रिचा", "ऋचा"], "infotech": ["इन्फोटेक"],
        "kumar": ["कुमार"], "prajapati": ["प्रजापति"], "bharat": ["भारत"], "india": ["इंडिया", "भारत"],
        "namaste": ["नमस्ते"], "namaskar": ["नमस्कार"], "pranam": ["प्रणाम"],
        "karogi": ["करोगी"], "karoge": ["करोगे"], "karegi": ["करेगी"], "karega": ["करेगा"],
        "karenge": ["करेंगे"], "karunga": ["करूँगा"], "karungi": ["करूँगी"], "karo": ["करो"],
        "karna": ["करना"], "karne": ["करने"], "karni": ["करनी"], "karti": ["करती"],
        "karta": ["करता"], "karte": ["करते"], "kiya": ["किया"], "jaogi": ["जाओगी"],
        "jaoge": ["जाओगे"], "aaogi": ["आओगी"], "aaoge": ["आओगे"], "bologi": ["बोलोगी"],
        "sunogi": ["सुनोगी"], "dekhogi": ["देखोगी"], "dogi": ["दोगी"], "logi": ["लोगी"],
        "hogi": ["होगी"], "hoga": ["होगा"], "honge": ["होंगे"], "hota": ["होता"], "hoti": ["होती"],
        "milogi": ["मिलोगी"], "bhejogi": ["भेजोगी"], "bataogi": ["बताओगी"], "batao": ["बताओ"],
        "ladki": ["लड़की"], "ladka": ["लड़का"], "shadi": ["शादी"], "shaadi": ["शादी"],
        "gadi": ["गाड़ी"], "gaadi": ["गाड़ी"], "chalegi": ["चलेगी"], "jaldi": ["जल्दी"],
        "zindagi": ["ज़िन्दगी"], "dosti": ["दोस्ती"], "khushi": ["खुशी"], "pani": ["पानी"], "paani": ["पानी"],
        "kya": ["क्या"], "hai": ["है", "हैं"], "hain": ["हैं"], "hoon": ["हूँ"], "hun": ["हूँ"],
        "nahi": ["नहीं"], "nhi": ["नहीं"], "haan": ["हाँ"], "accha": ["अच्छा"], "achha": ["अच्छा"],
        "acchi": ["अच्छी"], "theek": ["ठीक"], "thik": ["ठीक"], "kaise": ["कैसे"], "kese": ["कैसे"],
        "kahan": ["कहाँ"], "kyun": ["क्यों"], "kaun": ["कौन"], "bhai": ["भाई"], "yaar": ["यार"],
        "dost": ["दोस्त"], "pyar": ["प्यार"], "pyaar": ["प्यार"], "dil": ["दिल"], "mast": ["मस्त"],
        "badhiya": ["बढ़िया"], "badiya": ["बढ़िया"], "shukriya": ["शुक्रिया"], "dhanyawad": ["धन्यवाद"],
        "mera": ["मेरा"], "meri": ["मेरी"], "mere": ["मेरे"], "tera": ["तेरा"], "teri": ["तेरी"],
        "hum": ["हम"], "tum": ["तुम"], "aap": ["आप"], "main": ["मैं"], "mein": ["में"],
        "aaj": ["आज"], "kal": ["कल"], "subah": ["सुबह"], "raat": ["रात"], "ghar": ["घर"],
        "kaam": ["काम"], "naam": ["नाम"], "paisa": ["पैसा"], "paise": ["पैसे"], "chai": ["चाय"],
        "chalo": ["चलो"], "bolo": ["बोलो"], "suno": ["सुनो"], "dekho": ["देखो"], "bahut": ["बहुत"]
    ]

    private var extraMap: [String: [String]] = [:]

    private init() {
        if let url = Bundle.main.url(forResource: "dict_hinglish", withExtension: "txt"),
           let raw = try? String(contentsOf: url, encoding: .utf8) {
            var map: [String: [String]] = [:]
            for line in raw.components(separatedBy: .newlines) {
                let parts = line.trimmingCharacters(in: .whitespaces).split(whereSeparator: { $0 == " " || $0 == "\t" })
                if parts.count >= 2 {
                    let rom = parts[0].lowercased()
                    let dev = String(parts[1])
                    if dev.unicodeScalars.contains(where: { $0.value >= 0x0900 && $0.value <= 0x097F }) {
                        map[rom, default: []].append(dev)
                    }
                }
            }
            extraMap = map
        }
    }

    private func lookup(_ w: String) -> [String]? {
        let a = builtIn[w]
        let b = extraMap[w]
        if let a = a, let b = b { return Array(NSOrderedSet(array: a + b)) as? [String] }
        return a ?? b
    }

    func hasExactOrPrefix(_ romanPrefix: String) -> Bool {
        let p = romanPrefix.lowercased()
        if builtIn[p] != nil || extraMap[p] != nil { return true }
        return builtIn.keys.contains(where: { $0.hasPrefix(p) }) || extraMap.keys.contains(where: { $0.hasPrefix(p) })
    }

    /// QWERTY-proximity correction for adjacent-key Hinglish mistypes (e.g. jarogi->karogi, namset->namaste).
    func proximityFix(_ raw: String) -> String? {
        let w = raw.lowercased().filter { $0 >= "a" && $0 <= "z" }
        guard w.count >= 3, lookup(w) == nil else { return nil }
        let wa = Array(w)
        var bestKey: String?
        var bestScore: CGFloat = 0
        for cand in builtIn.keys {
            if cand == w || abs(cand.count - w.count) > 1 { continue }
            let ca = Array(cand)
            var s: CGFloat = 0
            if ca.count == wa.count {
                let diffs = (0..<wa.count).filter { wa[$0] != ca[$0] }
                if diffs.count == 1 {
                    let d = WordAndGrammarEngine.keyDistance(wa[diffs[0]], ca[diffs[0]])
                    s = d <= 0.155 ? 6.0 : (d <= 0.25 ? 3.8 : 0)
                } else if diffs.count == 2 && diffs[1] == diffs[0] + 1 &&
                            wa[diffs[0]] == ca[diffs[1]] && wa[diffs[1]] == ca[diffs[0]] {
                    s = 5.2
                }
            } else if wa.count >= 4 {
                let (longer, shorter) = wa.count > ca.count ? (wa, ca) : (ca, wa)
                var i = 0, j = 0, edits = 0
                while i < longer.count && j < shorter.count {
                    if longer[i] == shorter[j] { i += 1; j += 1 }
                    else { edits += 1; i += 1; if edits > 1 { break } }
                }
                if edits <= 1 { s = 3.6 }
            }
            if s > bestScore {
                bestScore = s
                bestKey = cand
            }
        }
        return bestKey
    }

    private let indVowels: [(String, String)] = [
        ("aa", "आ"), ("ai", "ऐ"), ("au", "औ"), ("ee", "ई"), ("ii", "ई"),
        ("oo", "ऊ"), ("uu", "ऊ"), ("ei", "ए"), ("ou", "औ"), ("ri", "ऋ"),
        ("a", "अ"), ("i", "इ"), ("u", "उ"), ("e", "ए"), ("o", "ओ")
    ]
    private let matras: [(String, String)] = [
        ("aa", "ा"), ("ai", "ै"), ("au", "ौ"), ("ee", "ी"), ("ii", "ी"),
        ("oo", "ू"), ("uu", "ू"), ("ei", "े"), ("ou", "ौ"),
        ("a", ""), ("i", "ि"), ("u", "ु"), ("e", "े"), ("o", "ो")
    ]
    private let consonants: [(String, String)] = [
        ("ksh", "क्ष"), ("gya", "ज्ञ"), ("shr", "श्र"), ("chh", "छ"),
        ("kh", "ख"), ("gh", "घ"), ("ch", "च"), ("jh", "झ"),
        ("th", "थ"), ("dh", "ध"), ("ph", "फ"), ("bh", "भ"), ("sh", "श"),
        ("ng", "ंग"), ("ny", "ञ"), ("tr", "त्र"),
        ("k", "क"), ("g", "ग"), ("c", "क"), ("j", "ज"), ("t", "त"),
        ("d", "द"), ("n", "न"), ("p", "प"), ("f", "फ"), ("b", "ब"),
        ("m", "म"), ("y", "य"), ("r", "र"), ("l", "ल"), ("v", "व"),
        ("w", "व"), ("s", "स"), ("h", "ह"), ("z", "ज़"), ("q", "क"), ("x", "क्स")
    ]

    func candidates(_ raw: String, hindiDict: [String], maxResults: Int = 3) -> [String] {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }

        // Safe handling when backspacing a Devanagari word inside Hinglish mode.
        if trimmed.unicodeScalars.contains(where: { $0.value >= 0x0900 && $0.value <= 0x097F }) {
            var hiMatches: [String] = []
            for hw in hindiDict where hw.hasPrefix(trimmed) {
                hiMatches.append(hw)
                if hiMatches.count >= maxResults { break }
            }
            return hiMatches.isEmpty ? [trimmed] : hiMatches
        }

        let w = trimmed.lowercased().filter { $0 >= "a" && $0 <= "z" }
        guard !w.isEmpty else { return [] }

        var out: [String] = []
        let prox = lookup(w) == nil ? proximityFix(w) : nil
        if let hits = lookup(w) { out.append(contentsOf: hits) }
        if let p = prox, let ph = lookup(p) {
            for item in ph where !out.contains(item) { out.append(item) }
        }
        let phon = transliterate(w, wordFinalLongI: true)
        if !phon.isEmpty && !out.contains(phon) { out.append(phon) }

        if w.hasSuffix("i") && !w.hasSuffix("ee") && !w.hasSuffix("ii") && out.count < maxResults {
            let alt = transliterate(w, wordFinalLongI: false)
            if !alt.isEmpty && !out.contains(alt) { out.append(alt) }
        }
        if let base = out.first, out.count < maxResults {
            for hw in hindiDict where hw != base && hw.hasPrefix(base) && hw.count <= base.count + 5 {
                if !out.contains(hw) { out.append(hw) }
                if out.count >= maxResults { break }
            }
        }
        if out.count >= maxResults {
            var list = Array(out.prefix(maxResults))
            if !list.contains(trimmed) && maxResults >= 3 { list[maxResults - 1] = trimmed }
            return list
        }
        if !out.contains(trimmed) { out.append(trimmed) }
        return Array(out.prefix(maxResults))
    }

    func primary(_ raw: String, smartProximity: Bool = true) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty || trimmed.unicodeScalars.contains(where: { $0.value >= 0x0900 && $0.value <= 0x097F }) {
            return raw
        }
        let w = trimmed.lowercased().filter { $0 >= "a" && $0 <= "z" }
        if w.isEmpty { return raw }
        if let first = lookup(w)?.first { return first }
        if smartProximity, let fix = proximityFix(w), let hit = lookup(fix)?.first { return hit }
        let phon = transliterate(w, wordFinalLongI: true)
        return phon.isEmpty ? raw : phon
    }

    func transliterate(_ raw: String, wordFinalLongI: Bool = true) -> String {
        let chars = Array(raw.lowercased().filter { $0 >= "a" && $0 <= "z" })
        guard !chars.isEmpty else { return "" }
        var out = ""
        var i = 0
        var prevCons = false

        while i < chars.count {
            let slice = String(chars[i...])
            if !prevCons {
                if let m = indVowels.first(where: { slice.hasPrefix($0.0) }) {
                    out += m.1
                    i += m.0.count
                    prevCons = false
                    continue
                }
            } else {
                if let m = matras.first(where: { slice.hasPrefix($0.0) }) {
                    let atEnd = (i + m.0.count == chars.count)
                    if atEnd && m.0 == "a" && !out.isEmpty { out += "ा" }
                    else if atEnd && m.0 == "i" && wordFinalLongI { out += "ी" }
                    else if atEnd && m.0 == "u" && chars.count >= 3 { out += "ू" }
                    else { out += m.1 }
                    i += m.0.count
                    prevCons = false
                    continue
                }
            }
            if let c = consonants.first(where: { slice.hasPrefix($0.0) }) {
                if prevCons {
                    let prev = chars[i - 1]
                    if (["y", "r", "v"].contains(c.0) && i <= 3) || prev == c.0.first {
                        out += "्"
                    }
                }
                out += c.1
                i += c.0.count
                prevCons = true
                continue
            }
            i += 1
            prevCons = false
        }
        return out
    }
}

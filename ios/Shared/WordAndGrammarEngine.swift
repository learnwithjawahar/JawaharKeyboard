import Foundation
import UIKit

/// Shared dictionary (20k EN-US, 20k EN-UK, 12k Hindi), fat-finger proximity autocorrect (gile->file),
/// grammar checker, continuous sentence chains, and 48-hour persistent clipboard/email store.
final class WordAndGrammarEngine {
    static let shared = WordAndGrammarEngine()

    static let emailDomains = ["@gmail.com", "@hotmail.com", "@yahoo.com", "@outlook.com", "@icloud.com"]
    static let clipRetentionSec: TimeInterval = 48 * 60 * 60

    private(set) var enUs: [String] = []
    private(set) var enUk: [String] = []
    private(set) var enUsSet: Set<String> = []
    private(set) var enUkSet: Set<String> = []
    private(set) var hiDict: [String] = []

    /// Calibrated 2D QWERTY centers matching ergonomic row geometry (Z-M = 1.02u each, SHIFT/DEL = 1.43u).
    static let coords: [Character: (CGFloat, CGFloat)] = {
        var map: [Character: (CGFloat, CGFloat)] = [:]
        for (i, c) in "qwertyuiop".enumerated() { map[c] = ((CGFloat(i) + 0.5) / 10.0, 0.17) }
        for (i, c) in "asdfghjkl".enumerated() { map[c] = (0.05 + (CGFloat(i) + 0.5) * 0.90 / 9.0, 0.50) }
        for (i, c) in "zxcvbnm".enumerated() { map[c] = (0.143 + (CGFloat(i) + 0.5) * 0.714 / 7.0, 0.83) }
        return map
    }()

    static func keyDistance(_ a: Character, _ b: Character) -> CGFloat {
        guard let pa = coords[Character(a.lowercased())], let pb = coords[Character(b.lowercased())] else { return 1.0 }
        return hypot(pa.0 - pb.0, pa.1 - pb.1)
    }

    func borderPrefixTieScore(prefixRaw: String, a: Character, b: Character, language: KeyboardLang, dialect: EnglishDialect) -> Int {
        let p = prefixRaw.trimmingCharacters(in: .whitespaces).lowercased()
        guard !p.isEmpty else { return 0 }
        func score(_ cand: String) -> Int {
            if language == .hinglish && HinglishEngine.shared.hasExactOrPrefix(cand) { return 3 }
            let set = dialect == .uk ? enUkSet : enUsSet
            if set.contains(cand) { return 3 }
            let dict = dialect == .uk ? enUk : enUs
            if dict.prefix(6000).contains(where: { $0.lowercased().hasPrefix(cand) }) { return 2 }
            return 0
        }
        return score(p + a.lowercased()) - score(p + b.lowercased())
    }

    private let typos: [String: String] = [
        "teh": "the", "hte": "the", "adn": "and", "taht": "that", "waht": "what",
        "recieve": "receive", "beleive": "believe", "freind": "friend", "wierd": "weird",
        "thier": "their", "definately": "definitely", "seperate": "separate", "becuase": "because",
        "i": "I", "im": "I'm", "ive": "I've", "dont": "don't", "cant": "can't", "wont": "won't",
        "didnt": "didn't", "doesnt": "doesn't", "youre": "you're", "thats": "that's", "whats": "what's",
        "helo": "hello", "thnks": "thanks", "alot": "a lot", "thankyou": "thank you"
    ]

    private let nextMap: [String: [String]] = [
        "hello": ["how", "my", "bro"], "how": ["are", "is", "about"], "are": ["you", "we", "they"],
        "good": ["morning", "night", "evening"], "morning": ["have", "everyone", "bro"],
        "have": ["a", "to", "you"], "a": ["great", "nice", "good"], "nice": ["day", "to", "one"],
        "i": ["am", "will", "love"], "am": ["fine", "going", "coming"], "thank": ["you", "god", "so"],
        "आप": ["कैसे", "कहाँ", "क्या"], "कैसे": ["हैं", "हो", "रहा"], "क्या": ["करोगी", "हाल", "कर"],
        "करोगी": ["आज", "कल", "अब"], "मैं": ["ठीक", "घर", "अभी"], "ठीक": ["हूँ", "है", "था"]
    ]

    private let grammarRules: [(String, String, String)] = [
        ("\\bi\\s+(is|are)\\b", "I am", "Use I am"),
        ("\\b(you|we|they)\\s+is\\b", "$1 are", "Subject-verb"),
        ("\\b(he|she|it)\\s+are\\b", "$1 is", "Subject-verb"),
        ("\\b(didn'?t|did\\s+not)\\s+went\\b", "$1 go", "Use base verb"),
        ("\\bmore\\s+(better|faster|bigger)\\b", "$1", "Double comparative"),
        ("\\ba\\s+(apple|orange|egg|elephant|umbrella|hour|idea|email|app)\\b", "an $1", "Use an"),
        ("\\b([a-zA-Z]{2,})\\s+\\1\\b", "$1", "Repeated word")
    ]

    private let clipKey = "jawahar_ios_clips_v1"
    private let emailKey = "jawahar_ios_emails_v1"

    struct SavedClip: Codable {
        let text: String
        let ts: TimeInterval
    }

    private init() {
        enUs = loadLines("dict_en")
        enUk = loadLines("dict_en_uk")
        hiDict = loadLines("dict_hi")
        enUsSet = Set(enUs.map { $0.lowercased() })
        enUkSet = Set(enUk.map { $0.lowercased() })
    }

    private func loadLines(_ name: String) -> [String] {
        guard let url = Bundle.main.url(forResource: name, withExtension: "txt"),
              let raw = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        return raw.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }

    func suggest(prefix: String, dialect: EnglishDialect, maxResults: Int = 3) -> [String] {
        let p = prefix.lowercased()
        guard !p.isEmpty else { return [] }
        var out: [String] = []
        if let fix = typos[p] { out.append(fix) }

        let dict = dialect == .uk ? enUk : enUs
        let set = dialect == .uk ? enUkSet : enUsSet
        if !set.contains(p) && p.count >= 2 {
            for m in proximityMatches(p, dialect: dialect, maxResults: 3) where !out.contains(m) {
                out.append(m)
            }
        }
        for w in dict where w.lowercased().hasPrefix(p) {
            if !out.contains(w) { out.append(w) }
            if out.count >= maxResults { break }
        }
        return Array(out.prefix(maxResults))
    }

    func suggestHindi(prefix: String, maxResults: Int = 3) -> [String] {
        guard !prefix.isEmpty else { return [] }
        return Array(hiDict.filter { $0.hasPrefix(prefix) }.prefix(maxResults))
    }

    func continuousNext(_ prev: String?, language: KeyboardLang) -> [String] {
        if let p = prev?.lowercased(), let hit = nextMap[p] { return Array(hit.prefix(3)) }
        if let p = prev, let hit = nextMap[p] { return Array(hit.prefix(3)) }
        switch language {
        case .hindi: return ["नमस्ते", "कैसे", "क्या"]
        case .hinglish: return ["kya", "kaise", "accha"]
        case .english: return ["I", "How", "Good"]
        }
    }

    func bestAutoCorrect(_ raw: String, dialect: EnglishDialect) -> String? {
        let w = raw.lowercased()
        guard w.count >= 2, w.allSatisfy({ $0 >= "a" && $0 <= "z" }) else { return nil }
        if let t = typos[w] { return t }
        let set = dialect == .uk ? enUkSet : enUsSet
        if set.contains(w) || w.count < 3 { return nil }
        return proximityMatches(w, dialect: dialect, maxResults: 1).first
    }

    func proximityMatches(_ word: String, dialect: EnglishDialect, maxResults: Int = 3) -> [String] {
        let w = Array(word.lowercased())
        let dict = dialect == .uk ? enUk : enUs
        var scored: [(String, CGFloat)] = []
        for (idx, cand) in dict.prefix(12000).enumerated() {
            let cw = Array(cand.lowercased())
            if cw == w || abs(cw.count - w.count) > 1 { continue }
            if cw.count == w.count {
                let diffs = (0..<w.count).filter { w[$0] != cw[$0] }
                let freq = max(0, 1.0 - CGFloat(idx) / 14000.0) * 2.0
                if diffs.count == 1 {
                    let d = keyDist(w[diffs[0]], cw[diffs[0]])
                    scored.append((cand, (d <= 0.145 ? 6.0 : (d <= 0.25 ? 4.0 : 2.4)) + freq))
                } else if diffs.count == 2 && diffs[1] == diffs[0] + 1 && w[diffs[0]] == cw[diffs[1]] && w[diffs[1]] == cw[diffs[0]] {
                    scored.append((cand, 5.2 + freq))
                }
            }
        }
        return scored.sorted { $0.1 > $1.1 }.prefix(maxResults).map { $0.0 }
    }

    private func keyDist(_ a: Character, _ b: Character) -> CGFloat {
        Self.keyDistance(a, b)
    }

    func checkGrammar(_ tail: String) -> (bad: String, fix: String, reason: String)? {
        let trimmed = tail.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 4 else { return nil }
        let range = NSRange(trimmed.startIndex..., in: trimmed)
        for (pat, repl, reason) in grammarRules {
            guard let re = try? NSRegularExpression(pattern: pat, options: .caseInsensitive),
                  let m = re.matches(in: trimmed, range: range).last,
                  let r = Range(m.range, in: trimmed) else { continue }
            if m.range.location + m.range.length < trimmed.utf16.count - 14 { continue }
            let bad = String(trimmed[r])
            let fixed = re.stringByReplacingMatches(in: bad, range: NSRange(bad.startIndex..., in: bad), withTemplate: repl)
            if fixed != bad { return (bad, fixed, reason) }
        }
        return nil
    }

    // 48-hour persistent text clipboard cache (shared across App Group when Full Access is ON).
    func saveClip(_ text: String) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, clean.count <= 3000 else { return }
        if clean.contains("@") { saveEmail(clean) }
        var list = loadClips().filter { $0.text != clean }
        list.insert(SavedClip(text: clean, ts: Date().timeIntervalSince1970), at: 0)
        list = Array(list.prefix(25))
        if let data = try? JSONEncoder().encode(list) {
            KeyboardConfigStore.defaults.set(data, forKey: clipKey)
        }
    }

    func loadClips() -> [SavedClip] {
        guard let data = KeyboardConfigStore.defaults.data(forKey: clipKey),
              let arr = try? JSONDecoder().decode([SavedClip].self, from: data) else { return [] }
        let cutoff = Date().timeIntervalSince1970 - Self.clipRetentionSec
        return arr.filter { $0.ts >= cutoff }
    }

    func saveEmail(_ raw: String) {
        guard let re = try? NSRegularExpression(pattern: "[A-Za-z0-9._%+\\-]{2,}@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}"),
              let m = re.firstMatch(in: raw, range: NSRange(raw.startIndex..., in: raw)),
              let r = Range(m.range, in: raw) else { return }
        let em = String(raw[r]).lowercased()
        var list = savedEmails().filter { $0 != em }
        list.insert(em, at: 0)
        KeyboardConfigStore.defaults.set(Array(list.prefix(8)), forKey: emailKey)
    }

    func savedEmails() -> [String] {
        KeyboardConfigStore.defaults.stringArray(forKey: emailKey) ?? []
    }
}

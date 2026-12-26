import Foundation

enum TranslatePair: String, CaseIterable, Codable {
    case enUr, urEn, hiUr, enHi, enAr

    var label: String {
        switch self {
        case .enUr: return "EN→UR"
        case .urEn: return "UR→EN"
        case .hiUr: return "HI→UR"
        case .enHi: return "EN→HI"
        case .enAr: return "EN→AR"
        }
    }
    var srcCode: String {
        switch self {
        case .enUr, .enHi, .enAr: return "en"
        case .urEn: return "ur"
        case .hiUr: return "hi"
        }
    }
    var dstCode: String {
        switch self {
        case .enUr, .hiUr: return "ur"
        case .urEn: return "en"
        case .enHi: return "hi"
        case .enAr: return "ar"
        }
    }
    var isRtlDst: Bool { self == .enUr || self == .hiUr || self == .enAr }
}

/// Lightweight zero-paid-API EN/Hinglish -> Urdu Game-Chat Translator for iOS.
/// Works offline for gaming/Hinglish phrases and uses async URLSession fallback (requires Allow Full Access).
final class GameTranslatorEngine {
    static let shared = GameTranslatorEngine()
    private let keyPair = "jawahar_translate_pair_v1"
    private let keyCallouts = "jawahar_urdu_callouts_v1"
    private var cache: [String: String] = [:]

    static let defaultUrduCallouts: [String] = [
        "ریوائیو دو", "رک جاؤ", "دشمن آگے ہے", "شکریہ بھائی", "کور دو", "جلدی آؤ"
    ]

    static let offlineHinglishToUrdu: [String: String] = [
        "bhai revive do": "بھائی ریوائیو دو",
        "revive do": "ریوائیو دو",
        "revive me": "مجھے ریوائیو دو",
        "aage enemy hai": "آگے دشمن ہے",
        "enemy ahead": "دشمن آگے ہے",
        "enemy left": "دشمن بائیں طرف ہے",
        "enemy right": "دشمن دائیں طرف ہے",
        "enemy behind": "دشمن پیچھے ہے",
        "peeche enemy hai": "پیچھے دشمن ہے",
        "cover left": "بائیں طرف سے کور دو",
        "cover right": "دائیں طرف سے کور دو",
        "cover me": "مجھے کور دو",
        "cover do": "کور دو",
        "wait for me": "میرا انتظار کرو",
        "wait": "رک جاؤ",
        "ruko": "رکو",
        "ruk jao": "رک جاؤ",
        "jaldi aao": "جلدی آؤ",
        "come fast": "جلدی آؤ",
        "come here": "یہاں آؤ",
        "idhar aao": "ادھر آؤ",
        "shukriya bhai": "شکریہ بھائی",
        "thank you": "شکریہ",
        "thanks": "شکریہ",
        "thanks bro": "شکریہ بھائی",
        "sorry": "معاف کرنا",
        "good game": "اچھا کھیلا",
        "help me": "میری مدد کرو",
        "heal me": "مجھے ہیل دو",
        "need ammo": "گولیاں چاہئیں",
        "no ammo": "گولیاں ختم ہو گئیں",
        "bande hain": "بندے ہیں",
        "rush karo": "رش کرو",
        "hold karo": "ہولڈ کرو",
        "safe zone": "سیف زون",
        "bhai": "بھائی",
        "dost": "دوست",
        "haan": "ہاں",
        "nahi": "نہیں",
        "thik hai": "ٹھیک ہے",
        "theek hai": "ٹھیک ہے",
        "salam": "سلام",
        "allah hafiz": "اللہ حافظ",
        "ok": "ٹھیک ہے",
        "yes": "ہاں",
        "no": "نہیں",
        "go": "چلو",
        "chalo": "چلو",
        "enemy": "دشمن",
        "revive": "ریوائیو",
        "hello": "ہیلو",
        "hi": "سلام"
    ]

    static let offlineWordMap: [String: String] = [
        "bhai": "بھائی", "bro": "بھائی", "me": "مجھے", "my": "میرا", "i": "میں",
        "you": "آپ", "need": "چاہیے", "help": "مدد", "fast": "جلدی", "jaldi": "جلدی",
        "left": "بائیں", "right": "دائیں", "aage": "آگے", "peeche": "پیچھے",
        "come": "آؤ", "aao": "آؤ", "wait": "انتظار کرو", "cover": "کور",
        "enemy": "دشمن", "revive": "ریوائیو", "heal": "ہیل", "ammo": "گولیاں",
        "good": "اچھا", "nice": "بہت اچھا", "sorry": "معاف کرنا", "do": "دو",
        "hai": "ہے", "hain": "ہیں", "karo": "کرو", "nahi": "نہیں", "haan": "ہاں",
        "push": "رش", "rush": "رش", "thanks": "شکریہ", "shukriya": "شکریہ", "zone": "زون"
    ]

    func loadPair() -> TranslatePair {
        if let raw = UserDefaults.standard.string(forKey: keyPair), let p = TranslatePair(rawValue: raw) {
            return p
        }
        return .enUr
    }

    func savePair(_ pair: TranslatePair) {
        UserDefaults.standard.set(pair.rawValue, forKey: keyPair)
    }

    func loadCallouts() -> [String] {
        if let arr = UserDefaults.standard.stringArray(forKey: keyCallouts), !arr.isEmpty {
            return arr
        }
        return Self.defaultUrduCallouts
    }

    func offlineInstant(_ text: String, pair: TranslatePair) -> String? {
        let norm = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if norm.isEmpty { return "" }
        if (pair == .enUr || pair == .hiUr), let hit = Self.offlineHinglishToUrdu[norm] {
            return hit
        }
        return cache["\(pair.rawValue):\(norm)"]
    }

    func offlineWordFallback(_ text: String, pair: TranslatePair) -> String {
        guard pair == .enUr || pair == .hiUr else { return text }
        let parts = text.split(separator: " ")
        var matched = 0
        let mapped = parts.map { raw -> String in
            let k = raw.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: ",.!?;:"))
            if let hit = Self.offlineWordMap[k] {
                matched += 1
                return hit
            }
            return String(raw)
        }
        return matched > 0 ? mapped.joined(separator: " ") : text
    }

    func translateAsync(text: String, pair: TranslatePair, hasFullAccess: Bool, completion: @escaping (String, String) -> Void) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if clean.isEmpty { completion("", "ready"); return }
        if let hit = offlineInstant(clean, pair: pair) {
            completion(hit, "instant")
            return
        }
        if !hasFullAccess {
            let fb = offlineWordFallback(clean, pair: pair)
            completion(fb, fb == clean ? "allow-access" : "offline-dict")
            return
        }
        guard let q = clean.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) else {
            completion(offlineWordFallback(clean, pair: pair), "offline-dict")
            return
        }
        let sl = pair == .enUr ? "auto" : pair.srcCode
        guard let url = URL(string: "https://translate.googleapis.com/translate_a/single?client=gtx&sl=\(sl)&tl=\(pair.dstCode)&dt=t&q=\(q)") else {
            completion(offlineWordFallback(clean, pair: pair), "offline-dict")
            return
        }
        var req = URLRequest(url: url, timeoutInterval: 2.5)
        req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { [weak self] data, resp, _ in
            var result: String? = nil
            if let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
               let data = data,
               let arr = try? JSONSerialization.jsonObject(with: data) as? [Any],
               let segs = arr.first as? [[Any]] {
                let joined = segs.compactMap { $0.first as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
                if !joined.isEmpty { result = joined }
            }
            DispatchQueue.main.async {
                if let r = result {
                    self?.cache["\(pair.rawValue):\(clean.lowercased())"] = r
                    completion(r, "online")
                } else {
                    let fb = self?.offlineWordFallback(clean, pair: pair) ?? clean
                    completion(fb, fb == clean ? "offline" : "offline-dict")
                }
            }
        }.resume()
    }
}

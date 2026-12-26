package com.custom.rainbowwavekeyboard

import android.content.Context

/**
 * Gboard-style Hinglish Roman -> Devanagari transliterator with matra-accurate Hindi rules.
 * Fixes word-final 'i' -> 'ी' (e.g. "karogi" -> "करोगी", "jaogi" -> "जाओगी"),
 * loads assets/dict_hinglish.txt, and never leaves stray halants inside normal spoken words.
 */
object HinglishEngine {

    private val builtInMap: Map<String, List<String>> = mapOf(
        // Names & brand
        "jawahar" to listOf("जवाहर"), "richa" to listOf("रिचा", "ऋचा"), "infotech" to listOf("इन्फोटेक"),
        "kumar" to listOf("कुमार"), "prajapati" to listOf("प्रजापति"), "sharma" to listOf("शर्मा"),
        "verma" to listOf("वर्मा"), "singh" to listOf("सिंह"), "yadav" to listOf("यादव"),
        "patel" to listOf("पटेल"), "gupta" to listOf("गुप्ता"), "rajesh" to listOf("राजेश"),
        "suresh" to listOf("सुरेश"), "ramesh" to listOf("रमेश"), "mahesh" to listOf("महेश"),
        "amit" to listOf("अमित"), "rohit" to listOf("रोहित"), "mohit" to listOf("मोहित"),
        "ankit" to listOf("अंकित"), "vikash" to listOf("विकाश", "विकास"), "vikas" to listOf("विकास"),
        "priya" to listOf("प्रिया"), "pooja" to listOf("पूजा"), "neha" to listOf("नेहा"),
        "bharat" to listOf("भारत"), "india" to listOf("इंडिया", "भारत"),
        "ram" to listOf("राम"), "krishna" to listOf("कृष्ण"), "shankar" to listOf("शंकर"),
        "mahadev" to listOf("महादेव"), "ganesh" to listOf("गणेश"), "hanuman" to listOf("हनुमान"),
        "bhagwan" to listOf("भगवान"), "varanasi" to listOf("वाराणसी"), "banaras" to listOf("बनारस"),
        "lucknow" to listOf("लखनऊ"), "delhi" to listOf("दिल्ली"), "dilli" to listOf("दिल्ली"),
        "mumbai" to listOf("मुंबई"), "patna" to listOf("पटना"), "jaipur" to listOf("जयपुर"),
        "kolkata" to listOf("कोलकाता"),
        // Verb conjugations & matra-sensitive spoken Hindi!
        "karogi" to listOf("करोगी"), "karoge" to listOf("करोगे"), "karegi" to listOf("करेगी"),
        "karega" to listOf("करेगा"), "karenge" to listOf("करेंगे"), "karunga" to listOf("करूँगा", "करूंगा"),
        "karungi" to listOf("करूँगी", "करूंगी"), "karu" to listOf("करूँ", "करु"), "karo" to listOf("करो"),
        "karna" to listOf("करना"), "karne" to listOf("करने"), "karni" to listOf("करनी"),
        "karti" to listOf("करती"), "karta" to listOf("करता"), "karte" to listOf("करते"),
        "karke" to listOf("करके"), "kiya" to listOf("किया"), "kiye" to listOf("किये", "किए"),
        "jaogi" to listOf("जाओगी"), "jaoge" to listOf("जाओगे"), "jayegi" to listOf("जायेगी", "जाएगी"),
        "jayega" to listOf("जायेगा", "जाएगा"), "jayenge" to listOf("जायेंगे", "जाएंगे"),
        "jaunga" to listOf("जाऊँगा"), "jaungi" to listOf("जाऊँगी"), "jao" to listOf("जाओ"),
        "jana" to listOf("जाना"), "jane" to listOf("जाने"), "jani" to listOf("जानी"),
        "jaati" to listOf("जाती"), "jati" to listOf("जाती", "जाति"), "jata" to listOf("जाता"), "jate" to listOf("जाते"),
        "aaogi" to listOf("आओगी"), "aaoge" to listOf("आओगे"), "aayegi" to listOf("आयेगी", "आएगी"),
        "aayega" to listOf("आयेगा", "आएगा"), "aayenge" to listOf("आएंगे"), "aaunga" to listOf("आऊँगा"),
        "aaungi" to listOf("आऊँगी"), "aao" to listOf("आओ"), "aana" to listOf("आना"), "aane" to listOf("आने"),
        "aati" to listOf("आती"), "aata" to listOf("आता"), "aate" to listOf("आते"),
        "aaya" to listOf("आया"), "aayi" to listOf("आयी", "आई"), "aaye" to listOf("आये", "आए"),
        "dogi" to listOf("दोगी"), "doge" to listOf("दोगे"), "degi" to listOf("देगी"), "dega" to listOf("देगा"),
        "denge" to listOf("देंगे"), "dunga" to listOf("दूँगा"), "dungi" to listOf("दूँगी"),
        "dena" to listOf("देना"), "deti" to listOf("देती"), "deta" to listOf("देता"), "diya" to listOf("दिया"), "diyi" to listOf("दी"),
        "logi" to listOf("लोगी"), "loge" to listOf("लोगे"), "legi" to listOf("लेगी"), "lega" to listOf("लेगा"),
        "lenge" to listOf("लेंगे"), "lunga" to listOf("लूँगा"), "lungi" to listOf("लूँगी"),
        "lena" to listOf("लेना"), "leti" to listOf("लेती"), "leta" to listOf("लेता"), "liya" to listOf("लिया"),
        "bologi" to listOf("बोलोगी"), "bologe" to listOf("बोलोगे"), "bolegi" to listOf("बोलेगी"),
        "bolega" to listOf("बोलेगा"), "bolunga" to listOf("बोलूँगा"), "bolungi" to listOf("बोलूँगी"),
        "bolo" to listOf("बोलो"), "bolna" to listOf("बोलना"), "boli" to listOf("बोली"), "bola" to listOf("बोला"),
        "sunogi" to listOf("सुनोगी"), "sunoge" to listOf("सुनोगे"), "suno" to listOf("सुनो"),
        "sunna" to listOf("सुनना"), "suni" to listOf("सुनी"), "suna" to listOf("सुना"),
        "dekhogi" to listOf("देखोगी"), "dekhoge" to listOf("देखोगे"), "dekho" to listOf("देखो"),
        "dekhna" to listOf("देखना"), "dekhi" to listOf("देखी"), "dekha" to listOf("देखा"),
        "rahogi" to listOf("रहोगी"), "rahoge" to listOf("रहोगे"), "rahegi" to listOf("रहेगी"), "rahega" to listOf("रहेगा"),
        "rahna" to listOf("रहना"), "rehna" to listOf("रहना"), "rehti" to listOf("रहती"), "rahti" to listOf("रहती"),
        "raha" to listOf("रहा"), "rahi" to listOf("रही"), "rahe" to listOf("रहे"),
        "milogi" to listOf("मिलोगी"), "miloge" to listOf("मिलोगे"), "milegi" to listOf("मिलेगी"),
        "milega" to listOf("मिलेगा"), "milenge" to listOf("मिलेंगे"), "milna" to listOf("मिलना"), "milte" to listOf("मिलते"),
        "khaogi" to listOf("खाओगी"), "khaoge" to listOf("खाओगे"), "khana" to listOf("खाना"), "khaya" to listOf("खाया"),
        "piyogi" to listOf("पियोगी"), "peena" to listOf("पीना"), "pina" to listOf("पीना"),
        "bhejogi" to listOf("भेजोगी"), "bhejoge" to listOf("भेजोगे"), "bhejo" to listOf("भेजो"), "bhejna" to listOf("भेजना"),
        "bheja" to listOf("भेजा"), "bheji" to listOf("भेजी"),
        "bataogi" to listOf("बताओगी"), "bataoge" to listOf("बताओगे"), "batao" to listOf("बताओ"),
        "batana" to listOf("बताना"), "bataya" to listOf("बताया"), "batayi" to listOf("बतायी", "बताई"),
        "likhogi" to listOf("लिखोगी"), "likho" to listOf("लिखो"), "likhna" to listOf("लिखना"), "likhi" to listOf("लिखी"),
        "padhogi" to listOf("पढ़ोगी"), "padho" to listOf("पढ़ो"), "padhna" to listOf("पढ़ना"), "padhai" to listOf("पढ़ाई"),
        "sochogi" to listOf("सोचोगी"), "sochna" to listOf("सोचना"), "socho" to listOf("सोचो"),
        "samjhogi" to listOf("समझोगी"), "samajh" to listOf("समझ"), "samjho" to listOf("समझो"), "samjhi" to listOf("समझी"),
        "hogi" to listOf("होगी"), "hoga" to listOf("होगा"), "honge" to listOf("होंगे"),
        "hota" to listOf("होता"), "hoti" to listOf("होती"), "hote" to listOf("होते"), "hona" to listOf("होना"),
        "hua" to listOf("हुआ"), "hui" to listOf("हुई"), "hue" to listOf("हुए"),
        "gaya" to listOf("गया"), "gayi" to listOf("गयी", "गई"), "gaye" to listOf("गये", "गए"),
        "banogi" to listOf("बनोगी"), "banegi" to listOf("बनेगी"), "banega" to listOf("बनेगा"), "banana" to listOf("बनाना"),
        "chalogi" to listOf("चलोगी"), "chalegi" to listOf("चलेगी"), "chalega" to listOf("चलेगा"), "chalo" to listOf("चलो"), "chal" to listOf("चल"),
        "bhool" to listOf("भूल"), "bhul" to listOf("भूल"), "bhulogi" to listOf("भूलोगी"),
        "manogi" to listOf("मानोगी"), "manoge" to listOf("मानोगे"), "manna" to listOf("मानना"),
        "nikli" to listOf("निकली"), "nikla" to listOf("निकला"), "niklo" to listOf("निकलो"),
        "pahunchi" to listOf("पहुँची"), "pahunch" to listOf("पहुँच"),
        "shadi" to listOf("शादी"), "shaadi" to listOf("शादी"), "ladki" to listOf("लड़की"), "ladka" to listOf("लड़का"),
        "gadi" to listOf("गाड़ी"), "gaadi" to listOf("गाड़ी"), "badi" to listOf("बड़ी"), "bada" to listOf("बड़ा"),
        "chhoti" to listOf("छोटी"), "chhota" to listOf("छोटा"), "pyari" to listOf("प्यारी"), "pyara" to listOf("प्यारा"),
        "accha" to listOf("अच्छा"), "achha" to listOf("अच्छा"), "acha" to listOf("अच्छा"),
        "acchi" to listOf("अच्छी"), "achhi" to listOf("अच्छी"), "achi" to listOf("अच्छी"),
        "acche" to listOf("अच्छे"), "achhe" to listOf("अच्छे"), "ache" to listOf("अच्छे"),
        "thodi" to listOf("थोड़ी"), "thoda" to listOf("थोड़ा"), "thode" to listOf("थोड़े"),
        "jaldi" to listOf("जल्दी"), "jldi" to listOf("जल्दी"), "abhi" to listOf("अभी"),
        "kabhi" to listOf("कभी"), "sabhi" to listOf("सभी"), "tabhi" to listOf("तभी"),
        "yahi" to listOf("यही"), "wahi" to listOf("वही"), "kisi" to listOf("किसी"),
        "aisi" to listOf("ऐसी"), "waisi" to listOf("वैसी"), "jaisi" to listOf("जैसी"), "kaisi" to listOf("कैसी"),
        "kaise" to listOf("कैसे"), "kese" to listOf("कैसे"), "kaisa" to listOf("कैसा"), "aise" to listOf("ऐसे"), "waise" to listOf("वैसे"), "jaise" to listOf("जैसे"),
        "khushi" to listOf("खुशी"), "dosti" to listOf("दोस्ती"), "zindagi" to listOf("ज़िन्दगी"), "jindagi" to listOf("जिन्दगी"),
        "hindi" to listOf("हिंदी", "हिन्दी"), "paani" to listOf("पानी"), "pani" to listOf("पानी"),
        "roti" to listOf("रोटी"), "sabzi" to listOf("सब्ज़ी"), "mithai" to listOf("मिठाई"), "dawai" to listOf("दवाई"),
        "tabiyat" to listOf("तबीयत"), "tbyt" to listOf("तबीयत"), "khabar" to listOf("ख़बर"), "matlab" to listOf("मतलब"),
        "zarurat" to listOf("ज़रूरत"), "koshish" to listOf("कोशिश"), "intezar" to listOf("इंतज़ार"), "intezaar" to listOf("इंतज़ार"),
        "pareshan" to listOf("परेशान"), "mohabbat" to listOf("मोहब्बत"), "yaad" to listOf("याद"), "khush" to listOf("खुश"),
        "didi" to listOf("दीदी"), "bhabhi" to listOf("भाभी"), "behen" to listOf("बहन"), "mummy" to listOf("मम्मी"),
        "papa" to listOf("पापा"), "dada" to listOf("दादा"), "dadi" to listOf("दादी"), "nana" to listOf("नाना"), "nani" to listOf("नानी"),
        "chacha" to listOf("चाचा"), "chachi" to listOf("चाची"), "mama" to listOf("मामा"), "mami" to listOf("मामी"),
        "beta" to listOf("बेटा"), "beti" to listOf("बेटी"), "pati" to listOf("पति"), "patni" to listOf("पत्नी"),
        // Core frequent words
        "namaste" to listOf("नमस्ते"), "namaskar" to listOf("नमस्कार"), "pranam" to listOf("प्रणाम"),
        "kya" to listOf("क्या"), "hai" to listOf("है", "हैं"), "hain" to listOf("हैं"),
        "hoon" to listOf("हूँ"), "hun" to listOf("हूँ"), "hu" to listOf("हूँ"),
        "tha" to listOf("था"), "thi" to listOf("थी"), "the" to listOf("थे"), "ho" to listOf("हो"),
        "nahi" to listOf("नहीं"), "nhi" to listOf("नहीं"), "na" to listOf("न", "ना"),
        "haan" to listOf("हाँ"), "han" to listOf("हाँ"), "ji" to listOf("जी"),
        "theek" to listOf("ठीक"), "thik" to listOf("ठीक"),
        "kahan" to listOf("कहाँ", "कहां"), "kaha" to listOf("कहाँ", "कहा"),
        "kab" to listOf("कब"), "kyun" to listOf("क्यों"), "kyu" to listOf("क्यों"), "kyon" to listOf("क्यों"),
        "kaun" to listOf("कौन"), "kon" to listOf("कौन"),
        "kitna" to listOf("कितना"), "kitne" to listOf("कितने"), "kitni" to listOf("कितनी"),
        "bhai" to listOf("भाई"), "bhaiya" to listOf("भैया"), "yaar" to listOf("यार"), "dost" to listOf("दोस्त"),
        "pyar" to listOf("प्यार"), "pyaar" to listOf("प्यार"), "dil" to listOf("दिल"),
        "mast" to listOf("मस्त"), "badiya" to listOf("बढ़िया"), "badhiya" to listOf("बढ़िया"),
        "zabardast" to listOf("ज़बरदस्त"), "shukriya" to listOf("शुक्रिया"), "dhanyawad" to listOf("धन्यवाद"),
        "maaf" to listOf("माफ़"), "mera" to listOf("मेरा"), "meri" to listOf("मेरी"), "mere" to listOf("मेरे"),
        "tera" to listOf("तेरा"), "teri" to listOf("तेरी"), "tere" to listOf("तेरे"),
        "apna" to listOf("अपना"), "apni" to listOf("अपनी"), "apne" to listOf("अपने"),
        "tumhari" to listOf("तुम्हारी"), "tumhara" to listOf("तुम्हारा"), "tumhare" to listOf("तुम्हारे"),
        "hamari" to listOf("हमारी"), "hamara" to listOf("हमारा"), "hamare" to listOf("हमारे"),
        "aapki" to listOf("आपकी"), "aapka" to listOf("आपका"), "aapke" to listOf("आपके"),
        "uski" to listOf("उसकी"), "uska" to listOf("उसका"), "uske" to listOf("उसके"),
        "iski" to listOf("इसकी"), "iska" to listOf("इसका"), "iske" to listOf("इसके"),
        "hum" to listOf("हम"), "ham" to listOf("हम"), "tum" to listOf("तुम"), "aap" to listOf("आप"),
        "main" to listOf("मैं"), "mai" to listOf("मैं"), "mein" to listOf("में"), "me" to listOf("में", "मैं"),
        "mujhe" to listOf("मुझे"), "tujhe" to listOf("तुझे"), "tumhe" to listOf("तुम्हें"),
        "aapko" to listOf("आपको"), "hume" to listOf("हमें"), "sab" to listOf("सब"), "kuch" to listOf("कुछ"),
        "koi" to listOf("कोई"), "yeh" to listOf("यह", "ये"), "ye" to listOf("ये", "यह"),
        "woh" to listOf("वह", "वो"), "wo" to listOf("वो", "वह"),
        "bahut" to listOf("बहुत"), "bohot" to listOf("बहुत"), "zyada" to listOf("ज़्यादा"), "jyada" to listOf("ज्यादा"),
        "ab" to listOf("अब"), "phir" to listOf("फिर"), "fir" to listOf("फिर"),
        "kal" to listOf("कल"), "aaj" to listOf("आज"), "aj" to listOf("आज"),
        "subah" to listOf("सुबह"), "shaam" to listOf("शाम"), "sham" to listOf("शाम"),
        "raat" to listOf("रात"), "din" to listOf("दिन"), "ghar" to listOf("घर"),
        "kaam" to listOf("काम"), "kam" to listOf("कम", "काम"), "naam" to listOf("नाम"),
        "paisa" to listOf("पैसा"), "paise" to listOf("पैसे"), "chai" to listOf("चाय"),
        "gaana" to listOf("गाना"), "gana" to listOf("गाना"), "rang" to listOf("रंग"),
        "sapna" to listOf("सपना"), "sapne" to listOf("सपने"), "duniya" to listOf("दुनिया"),
        "samay" to listOf("समय"), "waqt" to listOf("वक़्त"), "haal" to listOf("हाल"),
        "baat" to listOf("बात"), "log" to listOf("लोग"), "sach" to listOf("सच"), "jhoot" to listOf("झूठ"),
        "gaon" to listOf("गाँव"), "shehar" to listOf("शहर"), "aur" to listOf("और"),
        "lekin" to listOf("लेकिन"), "magar" to listOf("मगर"), "kyunki" to listOf("क्योंकि"),
        "agar" to listOf("अगर"), "jab" to listOf("जब"), "tab" to listOf("तब"),
        "bilkul" to listOf("बिल्कुल"), "zaroor" to listOf("ज़रूर"), "jarur" to listOf("जरूर"),
        "shayad" to listOf("शायद"), "bas" to listOf("बस"), "arre" to listOf("अरे"),
        "ke" to listOf("के"), "ki" to listOf("की", "कि"), "ka" to listOf("का"),
        "ko" to listOf("को"), "se" to listOf("से"), "par" to listOf("पर"), "pe" to listOf("पे"),
        "tak" to listOf("तक"), "bhi" to listOf("भी"), "hi" to listOf("ही"), "toh" to listOf("तो"), "to" to listOf("तो"),
        "saath" to listOf("साथ"), "sath" to listOf("साथ"), "bina" to listOf("बिना"), "liye" to listOf("लिए", "लिये"),
        "wala" to listOf("वाला"), "wali" to listOf("वाली"), "wale" to listOf("वाले"),
        "idhar" to listOf("इधर"), "udhar" to listOf("उधर"), "upar" to listOf("ऊपर"),
        "neeche" to listOf("नीचे"), "niche" to listOf("नीचे"), "andar" to listOf("अंदर"), "bahar" to listOf("बाहर"),
        "ek" to listOf("एक"), "do" to listOf("दो"), "teen" to listOf("तीन"), "char" to listOf("चार"),
        "paanch" to listOf("पाँच"), "das" to listOf("दस"), "sau" to listOf("सौ"),
        "hello" to listOf("हेलो"), "thanks" to listOf("थैंक्स"), "sorry" to listOf("सॉरी"),
        "please" to listOf("प्लीज़"), "ok" to listOf("ओके"), "okay" to listOf("ओके"),
        "good" to listOf("गुड"), "morning" to listOf("मॉर्निंग"), "night" to listOf("नाइट"),
        "happy" to listOf("हैप्पी"), "birthday" to listOf("बर्थडे"), "love" to listOf("लव"),
        "miss" to listOf("मिस"), "friend" to listOf("फ्रेंड"), "school" to listOf("स्कूल"),
        "college" to listOf("कॉलेज"), "office" to listOf("ऑफ़िस"), "mobile" to listOf("मोबाइल"),
        "phone" to listOf("फ़ोन"), "keyboard" to listOf("कीबोर्ड"), "video" to listOf("वीडियो"),
        "photo" to listOf("फ़ोटो"), "youtube" to listOf("यूट्यूब"), "whatsapp" to listOf("व्हाट्सऐप"),
        "instagram" to listOf("इंस्टाग्राम"), "google" to listOf("गूगल"), "message" to listOf("मैसेज"),
        "party" to listOf("पार्टी"), "time" to listOf("टाइम"), "number" to listOf("नंबर")
    )

    @Volatile private var extraMap: Map<String, List<String>> = emptyMap()

    fun loadFromAsset(ctx: Context) {
        runCatching {
            val map = HashMap<String, MutableList<String>>()
            ctx.assets.open("dict_hinglish.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    val parts = raw.trim().split(Regex("""[\t ]+"""))
                    if (parts.size >= 2) {
                        val rom = parts[0].lowercase()
                        val dev = parts[1]
                        if (rom.isNotEmpty() && dev.any { it in '\u0900'..'\u097F' }) {
                            val list = map.getOrPut(rom) { mutableListOf() }
                            if (dev !in list) list.add(dev)
                        }
                    }
                }
            }
            extraMap = map
        }
    }

    private fun lookup(w: String): List<String>? {
        val a = builtInMap[w]
        val b = extraMap[w]
        return when {
            a != null && b != null -> (a + b).distinct()
            a != null -> a
            else -> b
        }
    }

    fun hasExactOrPrefix(romanPrefix: String): Boolean {
        val p = romanPrefix.lowercase()
        if (builtInMap.containsKey(p) || extraMap.containsKey(p)) return true
        return builtInMap.keys.any { it.startsWith(p) } || extraMap.keys.any { it.startsWith(p) }
    }

    /** QWERTY-proximity correction for adjacent-key Hinglish mistypes (e.g. "jarogi" -> "karogi", "namset" -> "namaste"). */
    fun proximityFix(raw: String): String? {
        val w = raw.lowercase().filter { it in 'a'..'z' }
        if (w.length < 3 || lookup(w) != null) return null
        var bestKey: String? = null
        var bestScore = 0f
        val pool = builtInMap.keys
        for (cand in pool) {
            if (cand == w || kotlin.math.abs(cand.length - w.length) > 1) continue
            val s = if (cand.length == w.length) {
                val diffs = w.indices.filter { w[it] != cand[it] }
                when {
                    diffs.size == 1 -> {
                        val dk = TypingAccuracyEngine.keyDistance(w[diffs[0]], cand[diffs[0]])
                        if (dk <= 0.155f) 6.0f else if (dk <= 0.25f) 3.8f else 0f
                    }
                    diffs.size == 2 && diffs[1] == diffs[0] + 1 &&
                        w[diffs[0]] == cand[diffs[1]] && w[diffs[1]] == cand[diffs[0]] -> 5.2f
                    else -> 0f
                }
            } else if (w.length >= 4 && WordEngine.isEditDistanceOne(w, cand)) 3.6f else 0f
            if (s > bestScore) {
                bestScore = s
                bestKey = cand
            }
        }
        return bestKey
    }

    private val independentVowels = listOf(
        "aa" to "आ", "ai" to "ऐ", "au" to "औ", "ee" to "ई", "ii" to "ई",
        "oo" to "ऊ", "uu" to "ऊ", "ei" to "ए", "ou" to "औ", "ri" to "ऋ",
        "a" to "अ", "i" to "इ", "u" to "उ", "e" to "ए", "o" to "ओ"
    )

    private val matras = listOf(
        "aa" to "ा", "ai" to "ै", "au" to "ौ", "ee" to "ी", "ii" to "ी",
        "oo" to "ू", "uu" to "ू", "ei" to "े", "ou" to "ौ",
        "a" to "", "i" to "ि", "u" to "ु", "e" to "े", "o" to "ो"
    )

    private val consonants = listOf(
        "ksh" to "क्ष", "gya" to "ज्ञ", "shr" to "श्र", "chh" to "छ",
        "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ",
        "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ", "sh" to "श",
        "ng" to "ंग", "ny" to "ञ", "tr" to "त्र",
        "k" to "क", "g" to "ग", "c" to "क", "j" to "ज", "t" to "त",
        "d" to "द", "n" to "न", "p" to "प", "f" to "फ", "b" to "ब",
        "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "v" to "व",
        "w" to "व", "s" to "स", "h" to "ह", "z" to "ज़", "q" to "क", "x" to "क्स"
    )

    /** Returns Gboard-style Hinglish candidates: [best matra-accurate Devanagari, alternate/dict, raw Roman]. */
    fun candidates(romanRaw: String, hindiDict: List<String> = emptyList(), maxResults: Int = 3): List<String> {
        val trimmed = romanRaw.trim()
        if (trimmed.isEmpty()) return emptyList()
        // Never feed Devanagari back into the Roman transliterator (e.g., when backspacing "करोगी" -> "करोग").
        if (trimmed.any { it in '\u0900'..'\u097F' }) {
            val outHi = LinkedHashSet<String>()
            PersonalCacheStore.suggestPrefix(trimmed, maxResults = maxResults).forEach { outHi.add(it) }
            for (hw in hindiDict) {
                if (hw.startsWith(trimmed) && outHi.size < maxResults) outHi.add(hw)
                if (outHi.size >= maxResults) break
            }
            if (outHi.isEmpty()) outHi.add(trimmed)
            return outHi.toList().take(maxResults)
        }

        val w = trimmed.lowercase().filter { it in 'a'..'z' }
        if (w.isEmpty()) return emptyList()

        val out = LinkedHashSet<String>()
        val prox = if (lookup(w) == null) proximityFix(w) else null
        lookup(w)?.forEach { out.add(it) }
        if (prox != null) lookup(prox)?.forEach { out.add(it) }

        val primaryPhon = transliterate(w, wordFinalLongI = true)
        if (primaryPhon.isNotEmpty()) out.add(primaryPhon)

        // Offer short 'ि' alternate if word ends with single 'i' (in case user meant "pati", "gati", "rati", etc.)
        if (w.endsWith("i") && !w.endsWith("ee") && !w.endsWith("ii") && out.size < maxResults) {
            val altShort = transliterate(w, wordFinalLongI = false)
            if (altShort.isNotEmpty()) out.add(altShort)
        }

        // Prefix dictionary completions from 12k Hindi dict (e.g. typing "jawa" -> "जवाहर"!)
        val base = out.firstOrNull()
        if (base != null && hindiDict.isNotEmpty() && out.size < maxResults) {
            for (hw in hindiDict) {
                if (hw != base && hw.startsWith(base) && hw.length <= base.length + 5) {
                    out.add(hw)
                    if (out.size >= maxResults) break
                }
            }
        }

        // Keep original Roman option available as the last slot just like Gboard.
        if (out.size >= maxResults) {
            val list = out.take(maxResults).toMutableList()
            if (trimmed !in list && maxResults >= 3) list[maxResults - 1] = trimmed
            return list
        }
        out.add(trimmed)
        return out.take(maxResults)
    }

    fun primary(romanRaw: String, smartProximity: Boolean = true): String {
        val trimmed = romanRaw.trim()
        if (trimmed.isEmpty() || trimmed.any { it in '\u0900'..'\u097F' }) return romanRaw
        val w = trimmed.lowercase().filter { it in 'a'..'z' }
        if (w.isEmpty()) return romanRaw
        lookup(w)?.firstOrNull()?.let { return it }
        if (smartProximity) {
            proximityFix(w)?.let { fix -> lookup(fix)?.firstOrNull()?.let { return it } }
        }
        return transliterate(w, wordFinalLongI = true).ifEmpty { romanRaw }
    }

    /**
     * Rule-based phonetic Roman -> Devanagari converter tuned for natural spoken Hinglish:
     * - Word-final single 'i' defaults to badi 'ी' (karogi -> करोगी, jaogi -> जाओगी, bologi -> बोलोगी!)
     * - Word-final single 'a' defaults to 'ा' (mera -> मेरा, kya -> क्या, raha -> रहा!)
     * - Word-final single 'u' defaults to 'ू' when >= 3 chars (babu -> बाबू, raju -> राजू, karu -> करू!)
     * - Avoids spurious halants between normal spoken syllables (karne -> करने / karoge -> करोगे!)
     */
    fun transliterate(raw: String, wordFinalLongI: Boolean = true): String {
        val s = raw.lowercase().filter { it in 'a'..'z' }
        if (s.isEmpty()) return ""
        val sb = StringBuilder()
        var i = 0
        var prevWasConsonant = false

        while (i < s.length) {
            if (!prevWasConsonant) {
                val indMatch = independentVowels.firstOrNull { (k, _) -> s.startsWith(k, i) }
                if (indMatch != null) {
                    sb.append(indMatch.second)
                    i += indMatch.first.length
                    prevWasConsonant = false
                    continue
                }
            } else {
                val matraMatch = matras.firstOrNull { (k, _) -> s.startsWith(k, i) }
                if (matraMatch != null) {
                    val isWordEnd = i + matraMatch.first.length == s.length
                    val glyph = when {
                        isWordEnd && matraMatch.first == "a" && sb.isNotEmpty() -> "ा"
                        isWordEnd && matraMatch.first == "i" && wordFinalLongI -> "ी"
                        isWordEnd && matraMatch.first == "u" && s.length >= 3 -> "ू"
                        else -> matraMatch.second
                    }
                    sb.append(glyph)
                    i += matraMatch.first.length
                    prevWasConsonant = false
                    continue
                }
            }

            val consMatch = consonants.firstOrNull { (k, _) -> s.startsWith(k, i) }
            if (consMatch != null) {
                val isNasalCluster = consMatch.first == "n" && i > 0 && i + 1 < s.length &&
                    s[i + 1] in charArrayOf('k', 'g', 'c', 'j', 't', 'd', 'p', 'b', 's')
                if (isNasalCluster && !prevWasConsonant) {
                    sb.append("ं")
                    i++
                    prevWasConsonant = false
                    continue
                }
                // Only insert halant for real initial/mid-word consonant clusters (like pr, tr, kr, py, ky), NOT regular spoken syllables.
                if (prevWasConsonant) {
                    val prevChar = s[i - 1]
                    val isTrueCluster = (consMatch.first in listOf("y", "r", "v") && i <= 3) ||
                        prevChar == consMatch.first.first()
                    if (isTrueCluster) sb.append("्")
                }
                sb.append(consMatch.second)
                i += consMatch.first.length
                prevWasConsonant = true
                continue
            }

            i++
            prevWasConsonant = false
        }
        return sb.toString()
    }
}

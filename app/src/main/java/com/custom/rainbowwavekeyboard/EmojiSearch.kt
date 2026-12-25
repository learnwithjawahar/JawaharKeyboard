package com.custom.rainbowwavekeyboard

/** Offline English + Hinglish keyword index for instant Emoji Search inside the keyboard. */
object EmojiSearch {

    private val tags: List<Pair<List<String>, List<String>>> = listOf(
        listOf("love", "heart", "pyar", "pyaar", "dil", "kiss", "romantic") to listOf("❤️", "💖", "💘", "💝", "💕", "😍", "😘", "🥰", "💋", "🫶"),
        listOf("laugh", "happy", "haha", "funny", "joke", "hasna", "khush", "smile", "lol") to listOf("😂", "🤣", "😊", "😄", "😁", "😆", "🙂", "☺️", "😝", "😜"),
        listOf("sad", "cry", "tears", "rona", "dukhi", "miss", "sorry", "broken") to listOf("😢", "😭", "😔", "🥺", "💔", "😞", "😥", "🙁", "😫", "😩"),
        listOf("fire", "hot", "burn", "aag", "lit", "mast", "op", "swag", "cool") to listOf("🔥", "😎", "🤩", "⚡", "💥", "🚀", "💯", "👑", "😈", "🥵"),
        listOf("angry", "mad", "gussa", "hate", "fight") to listOf("😠", "😡", "🤬", "😤", "💢", "👊", "🙄", "😒"),
        listOf("namaste", "thanks", "thank", "pray", "please", "shukriya", "bhagwan", "god", "blessed") to listOf("🙏", "🙌", "🙇", "✨", "🕉️", "🌸", "🌺", "🪔", "🤲"),
        listOf("ok", "yes", "good", "nice", "thumbs", "done", "theek", "acha", "accha", "badiya") to listOf("👍", "👌", "🤝", "✅", "💪", "👏", "✌️", "🤞", "🫡", "👊"),
        listOf("party", "birthday", "celebrate", "gift", "cake", "music", "dance", "masti") to listOf("🎉", "🎊", "🎂", "🎁", "🎈", "🥳", "🎵", "🎶", "💃", "🕺"),
        listOf("food", "eat", "khana", "hungry", "pizza", "burger", "chai", "tea", "coffee", "sweet") to listOf("🍕", "🍔", "🍟", "🍜", "🍛", "☕", "🍵", "🍦", "🍩", "🍫"),
        listOf("water", "splash", "rain", "pani", "paani", "ocean", "wave", "rainbow", "color", "rang") to listOf("💧", "💦", "🌊", "🌈", "🎨", "🌧️", "☔", "🫧", "❄️", "⚡"),
        listOf("space", "star", "moon", "sun", "galaxy", "sky", "night", "morning", "subah", "raat") to listOf("🚀", "🌌", "⭐", "🌟", "✨", "🌙", "☀️", "🌅", "🌃", "🪐"),
        listOf("money", "rich", "cash", "paisa", "paise", "gold", "dollar", "business", "win") to listOf("💰", "💸", "🤑", "🪙", "💎", "🏆", "🥇", "📈", "💳"),
        listOf("flower", "rose", "phool", "nature", "tree", "green", "pink", "beauty") to listOf("🌹", "🌸", "🌺", "🌻", "🌷", "💐", "🌿", "🍃", "🦋"),
        listOf("animal", "dog", "cat", "lion", "tiger", "bird", "monkey", "cute") to listOf("🐶", "🐱", "🦁", "🐯", "🐒", "🦚", "🦋", "🐼", "🐰", "🦊"),
        listOf("car", "bike", "travel", "bus", "train", "flight", "home", "ghar", "india", "flag") to listOf("🇮🇳", "🚗", "🏍️", "✈️", "🚆", "🏠", "🌍", "📍", "🛵"),
        listOf("bye", "hi", "hello", "hey", "hand", "wave", "clap", "sleep", "tired") to listOf("👋", "✋", "👏", "🤝", "🫶", "😴", "🥱", "🛌", "💤"),
        listOf("no", "stop", "wrong", "danger", "warning", "alert", "check") to listOf("❌", "⛔", "⚠️", "🚫", "❓", "❗", "‼️", "✔️", "🔔")
    )

    fun search(queryRaw: String): List<String> {
        val q = queryRaw.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for ((keys, emojis) in tags) {
            if (keys.any { it.contains(q) || q.contains(it) }) {
                out.addAll(emojis)
            }
        }
        return out.toList()
    }
}

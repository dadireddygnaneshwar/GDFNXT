package com.focusscalpel.app.core

/**
 * Compact multi-language keyword dictionary for update-proof & locale-resilient
 * short-form feed detection and safe bottom-navigation tab escape.
 *
 * Covers: English, Hindi, Telugu, Tamil, Spanish, Portuguese, Indonesian.
 */
object LocaleKeywords {

    val HOME_LABELS: Set<String> = setOf(
        "home", "होम", "मुख्य पृष्ठ", "హోమ్", "முகப்பு",
        "inicio", "início", "beranda"
    )

    val DIRECT_LABELS: Set<String> = setOf(
        "direct", "direct messages", "messages", "messaging", "chats",
        "संदेश", "చాట్", "సందేశాలు",
        "செய்திகள்", "mensajes", "mensagens", "pesan"
    )

    val SUBSCRIPTIONS_LABELS: Set<String> = setOf(
        "subscriptions", "सब्सक्रिप्शन", "సబ్‌స్క్రిప్షన్‌లు", "சந்தாக்கள்",
        "suscripciones", "inscrições", "langganan"
    )

    val REELS_LABELS: Set<String> = setOf(
        "reels", "रील्स", "రీల్స్", "ரீல்ஸ்", "reels"
    )

    val SHORTS_LABELS: Set<String> = setOf(
        "shorts", "शॉर्ट्स", "షార్ట్స్", "ஷார்ட்ஸ்", "cortos"
    )

    val EXPLORE_LABELS: Set<String> = setOf(
        "explore", "search and explore", "एक्सप्लोर", "అన్వేషించు",
        "ஆராய்", "explorar", "jelajahi"
    )

    val SPOTLIGHT_LABELS: Set<String> = setOf(
        "spotlight", "स्पॉटलाइट", "స్పాట్‌లైట్", "ஸ்பாட்லைட்",
        "en primer plano", "destaques", "sorotan"
    )

    val LIKE_TOKENS: Set<String> = setOf(
        "like", "पसंद", "లైక్", "விருப்பம்", "me gusta", "curtir", "suka"
    )

    val COMMENT_TOKENS: Set<String> = setOf(
        "comment", "टिप्पणी", "కామెంట్", "கருத்து", "comentar", "komentar"
    )

    val REPOST_TOKENS: Set<String> = setOf(
        "repost", "दोबारा पोस्ट", "రీపోస్ట్", "மீண்டும் பதிவிடு", "compartir de nuevo", "posting ulang"
    )

    val SHARE_TOKENS: Set<String> = setOf(
        "share", "send", "reshare", "शेयर", "भेजें", "షేర్", "పంపు",
        "பகிர்", "compartir", "enviar", "compartilhar", "bagikan", "kirim"
    )

    val SAVE_TOKENS: Set<String> = setOf(
        "save", "bookmark", "सहेजें", "సేవ్", "சேமி", "guardar", "salvar", "simpan"
    )

    val FOLLOW_TOKENS: Set<String> = setOf(
        "follow", "फ़ॉलो करें", "फॉलो", "ఫాలో", "பின்தொடர்", "seguir", "ikuti"
    )

    val REMIX_TOKENS: Set<String> = setOf(
        "remix", "रीमिक्स", "రీమిక్స్", "ரீமிக்ஸ்", "mezclar"
    )

    val DISLIKE_TOKENS: Set<String> = setOf(
        "dislike", "नापसंद", "డిస్‌లైక్", "பிடிக்கவில்லை", "no me gusta", "não gostei", "tidak suka"
    )

    val SOUND_TOKENS: Set<String> = setOf(
        "sound", "use this sound", "audio", "ध्वनि", "ఆడియో", "ஒலி", "sonido", "som", "suara"
    )

    val FOR_YOU_TOKENS: Set<String> = setOf(
        "for you", "following", "आपके लिए", "మీ కోసం", "உங்களுக்காக", "para ti", "para você", "untuk anda"
    )

    fun matchesExactOrTab(normalized: String, candidates: Set<String>): Boolean {
        if (normalized.isEmpty()) return false
        return candidates.any { target ->
            normalized == target ||
                normalized == "$target tab" ||
                normalized.startsWith("$target,") ||
                normalized.startsWith("$target ·") ||
                normalized.startsWith("$target (") ||
                normalized.startsWith("$target -") ||
                (normalized.startsWith("$target ") && normalized.drop(target.length + 1).let { rest ->
                    rest.firstOrNull()?.isDigit() == true || rest.startsWith("unread") || rest.startsWith("new")
                })
        }
    }

    fun containsAnyToken(normalized: String, tokens: Set<String>): Boolean {
        if (normalized.isEmpty()) return false
        return tokens.any { normalized.contains(it) }
    }

    fun expandPreferredTargets(baseTargets: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        for (t in baseTargets) {
            when (val low = t.trim().lowercase()) {
                "home" -> out.addAll(HOME_LABELS)
                "direct", "messages" -> out.addAll(DIRECT_LABELS)
                "subscriptions" -> out.addAll(SUBSCRIPTIONS_LABELS)
                else -> if (low.isNotEmpty()) out.add(low)
            }
        }
        return out
    }
}

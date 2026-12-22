package com.sonara.app.ml

/** Match variable fields before splitting words. No raw digits or links in learned features. */
internal object MessageFeatures {
    private val url = Regex("""(?:https?://|www\.)\S+""")
    private val money = Regex("""(?:[₴$€£]\s*\d+(?:[.,]\d+)?|\d+(?:[ \u00a0\u202f]\d{3})*(?:[.,]\d+)?\s*(?:грн\p{L}*|грив\p{L}*|uah|usd|eur|[₴$€£]))""")
    private val date = Regex("""(?<!\d)(?:\d{4}[-./]\d{1,2}[-./]\d{1,2}|\d{1,2}[./-]\d{1,2}[./-]\d{2,4})(?!\d)""")
    private val time = Regex("""(?<!\d)\d{1,2}:\d{2}(?::\d{2})?(?!\d)""")
    private val card = Regex("""(?:[*•]{1,6}\s*\d{4}|(?<!\d)\d{4}(?:[ -]?\d{4}){3}(?!\d))""")
    private val phone = Regex("""(?<!\d)\+?\d(?:[ ()-]?\d){9,12}(?!\d)""")
    private val digits = Regex("""\p{N}+""")
    private val code = Regex("""(?<!\d)\d{4,8}(?!\d)""")
    private val otpContext = Regex("""\b(?:otp|2fa|одноразов\p{L}*\s+(?:код|пароль)|one[ .-]time (?:password|code)|(?:verification|security|login|access|confirmation) code|код (?:для |для вашого )?(?:підтвердж\p{L}*|входу|вхід|доступ\p{L}*|авторизац\p{L}*)|(?:ваш )?код\s*[:—-]?\s*\d{4,8}\b)""")
    private val promotion = Regex("""\b(?:промо\p{L}*|зниж\p{L}*|купон\p{L}*|discount|coupon|promo)\b""")
    private val token = Regex("""@[a-z]+|\p{L}+""")

    data class Message(val key: String?, val words: List<String>)

    fun parse(title: String, text: String, includeWords: Boolean = true): Message {
        val raw = (title.take(512).replace('\n', ' ') + "\n" + text.take(4096)).lowercase()
        val clean = if ("://" in raw || "www." in raw) url.replace(raw, " @url ") else raw
        // Most short messages do not contain a URL, currency, date or access code.
        // Skip irrelevant patterns without changing their matching order.
        var normalized = clean
        if (clean.any { it.isDigit() || it.isSurrogate() }) {
            val otp = code.containsMatchIn(clean) && otpContext.containsMatchIn(clean) &&
                !promotion.containsMatchIn(clean)
            if (clean.any { it == '₴' || it == '$' || it == '€' || it == '£' } ||
                "грн" in clean || "грив" in clean || "uah" in clean || "usd" in clean || "eur" in clean) {
                normalized = money.replace(normalized, " @amount ")
            }
            if (normalized.any { it == '-' || it == '.' || it == '/' }) normalized = date.replace(normalized, " @date ")
            if (':' in normalized) normalized = time.replace(normalized, " @time ")
            if (normalized.count { it.isDigit() || it.isSurrogate() } >= 4) {
                normalized = card.replace(normalized, " @card ")
                normalized = phone.replace(normalized, " @phone ")
            }
            if (otp) normalized = code.replace(normalized, " @code ")
        }
        normalized = digits.replace(normalized, " @number ")
        val parts = normalized.split('\n', limit = 2).map { part ->
            token.findAll(part).map { it.value }.take(100).toList()
        }
        val words = if (includeWords) parts.flatten().filter { it.length in 2..32 }.take(80) else emptyList()
        val key = if (title.length <= 512 && text.length <= 4096 &&
            parts.all { it.size < 100 } && (if (text.isBlank()) parts.first() else parts.last()).any { !it.startsWith('@') && it.length >= 2 })
            parts.joinToString("|") { it.joinToString(" ") } else null
        return Message(key, words)
    }
}

package com.sonara.legacy.ml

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
    private val security = Regex("""\b(?:новий вхід|вхід (?:з |у |в )|спроба входу|new (?:login|sign.in)|security alert|підозріл\p{L}* (?:вхід|активність|операц\p{L}*)|змінено пароль|пароль змінено|password changed|нікому не повідомляйте)\b""")
    private val transaction = Regex("""\b(?:списан\p{L}*|поповнен\p{L}*|зарахован\p{L}*|переказ\p{L}*|оплат\p{L}*|зняття|транзакц\p{L}*|платіж|debited|credited|withdrawal|payment received)\b""")
    private val reward = Regex("""\b(?:кешбек\p{L}*|cashback)\b""")
    private val token = Regex("""@[a-z]+|\p{L}+""")

    data class Message(val key: String?, val words: List<String>, val protection: String?)

    fun parse(title: String, text: String): Message {
        val raw = (title.take(512).replace('\n', ' ') + "\n" + text.take(4096)).lowercase()
        val clean = url.replace(raw, " @url ")
        val promo = promotion.containsMatchIn(clean)
        val otp = otpContext.containsMatchIn(clean) && code.containsMatchIn(clean) && !promo
        val reason = when {
            otp -> "Код доступу"
            security.containsMatchIn(clean) -> "Безпека облікового запису"
            !promo && !reward.containsMatchIn(clean) && transaction.containsMatchIn(clean) &&
                (money.containsMatchIn(clean) || card.containsMatchIn(clean)) -> "Банківська операція"
            else -> null
        }
        var normalized = money.replace(clean, " @amount ")
        normalized = date.replace(normalized, " @date ")
        normalized = time.replace(normalized, " @time ")
        normalized = card.replace(normalized, " @card ")
        normalized = phone.replace(normalized, " @phone ")
        if (otp) normalized = code.replace(normalized, " @code ")
        normalized = digits.replace(normalized, " @number ")
        val parts = normalized.split('\n', limit = 2).map { part ->
            token.findAll(part).map { it.value }.take(100).toList()
        }
        val words = parts.flatten().filter { it.length in 2..32 }.take(80)
        val key = if (title.length <= 512 && text.length <= 4096 &&
            parts.all { it.size < 100 } && (if (text.isBlank()) parts.first() else parts.last()).any { !it.startsWith('@') && it.length >= 2 })
            parts.joinToString("|") { it.joinToString(" ") } else null
        return Message(key, words, reason)
    }
}

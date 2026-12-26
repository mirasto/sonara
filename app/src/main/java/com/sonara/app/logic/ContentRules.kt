package com.sonara.app.logic

import com.sonara.app.choose
import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException
import com.sonara.app.data.*

internal enum class ContentMode(private val translated: () -> String) {
    PHRASE({ choose("Фраза", "Phrase") }), ANY({ choose("Будь-яке слово", "Any word") }), ALL({ choose("Усі слова", "All words") }),
    PREFIX({ choose("Початок", "Start") }), EXCLUDE({ choose("Без фрази", "Without phrase") }), REGEX({ choose("Шаблон RE2", "RE2 pattern") });

    val label: String get() = translated()
}

// An apostrophe inside a Ukrainian word does not split it.
private val word = Regex("[\\p{L}\\p{M}\\p{N}]+(?:'[\\p{L}\\p{M}\\p{N}]+)*")
private fun words(text: String) = word.findAll(text.lowercase()).mapTo(mutableSetOf()) { it.value }

/** Keyboards and apps use different characters for the same apostrophe. */
private fun plain(text: String) = text.replace('\u2019', '\'').replace('\u02BC', '\'').replace('`', '\'')

private fun compile(pattern: String) = try {
    Pattern.compile(pattern, Pattern.CASE_INSENSITIVE)
} catch (_: PatternSyntaxException) {
    null
}

internal fun SenderRule.validCondition(): Boolean {
    if (pattern.isBlank()) return false
    if (contentMode == null) return titleFilter == null
    if (inText) return false
    return when (ContentMode.entries.find { it.name == contentMode } ?: return false) {
        ContentMode.REGEX -> pattern.length <= 256 && compile(pattern) != null
        ContentMode.ANY, ContentMode.ALL -> words(plain(pattern)).isNotEmpty()
        else -> true
    }
}

internal fun SenderRule.explanation() = buildString {
    append(if (contentMode == null) {
        if (inText) choose("Заголовок або текст", "Title or text") else choose("Заголовок", "Title")
    } else choose("Вміст · ", "Content · ") + ContentMode.valueOf(contentMode).label)
    append(" «$pattern»")
    titleFilter?.let { append(choose("\nЗаголовок містить «$it»", "\nTitle contains “$it”")) }
    append("\n" + (pkg ?: choose("Усі застосунки", "All apps")))
}

private fun SenderRule.priority() = if (contentMode == null) 0 else
    1 + (if (pkg != null) 2 else 0) + (if (titleFilter != null) 1 else 0)

internal val ruleOrder = compareByDescending<SenderRule> { it.priority() }
    .thenBy { if (it.id == 0L) Long.MAX_VALUE else it.id }

internal class RuleMatcher(val rule: SenderRule) {
    private val mode = rule.contentMode?.let { ContentMode.valueOf(it) }
    private val regex = if (mode == ContentMode.REGEX) compile(rule.pattern) else null
    private val terms = if (mode == ContentMode.ANY || mode == ContentMode.ALL) words(plain(rule.pattern)) else emptySet()
    private val pattern = plain(rule.pattern)
    private val titleFilter = rule.titleFilter?.let(::plain)

    fun matches(pkg: String, title: String, text: String): Boolean {
        if (rule.pkg != null && rule.pkg != pkg) return false
        if (titleFilter != null && !plain(title).contains(titleFilter, true)) return false
        if (mode == null) {
            val source = if (rule.inText) "$title\n$text" else title
            return pattern.isNotBlank() && plain(source).contains(pattern, true)
        }
        if (text.isBlank() || rule.pattern.isBlank()) return false
        return when (mode) {
            ContentMode.PHRASE -> plain(text).contains(pattern, true)
            ContentMode.EXCLUDE -> !plain(text).contains(pattern, true)
            ContentMode.PREFIX -> plain(text).trimStart().startsWith(pattern, true)
            ContentMode.ANY -> words(plain(text)).any { it in terms }
            ContentMode.ALL -> terms.isNotEmpty() && words(plain(text)).containsAll(terms)
            ContentMode.REGEX -> regex?.matcher(text)?.find() == true
        }
    }
}

internal class RuleSet(rules: List<SenderRule>) {
    private val matchers = rules.sortedWith(ruleOrder).map(::RuleMatcher)

    fun winner(pkg: String, title: String, text: String) =
        matchers.firstOrNull { it.matches(pkg, title, text) }?.rule
}

internal data class RulePreview(
    val total: Int, val recent: Int, val overrides: Int, val loses: Int,
    val examples: List<Pair<PreviewRow, SenderRule>>
)

internal suspend fun previewRule(db: Db, draft: SenderRule): RulePreview {
    val matcher = RuleMatcher(draft)
    val others = RuleSet(db.ruleDao().senderRulesSnapshot().filter { it.id != draft.id })
    val apps = db.ruleDao().appRulesSnapshot().associateBy { it.pkg }
    val since = System.currentTimeMillis() - 30L * 86400000
    var total = 0
    var recent = 0
    var overrides = 0
    var loses = 0
    var before = Long.MAX_VALUE
    val examples = mutableListOf<Pair<PreviewRow, SenderRule>>()
    while (true) {
        val page = db.notifDao().previewPage(draft.pkg, before)
        if (page.isEmpty()) break
        for (r in page) {
            if (!matcher.matches(r.pkg, r.title, r.text)) continue
            total++
            if (r.postedAt >= since) recent++
            val other = others.winner(r.pkg, r.title, r.text)
            val winner = if (other != null && ruleOrder.compare(other, draft) < 0) other else draft
            val previous = other?.action ?: apps[r.pkg]?.action
            if (winner != draft) loses++
            else if (previous != null && previous != Action.ML && previous != Action.DEFAULT && previous != draft.action) overrides++
            if (examples.size < 20) examples.add(r to winner)
        }
        before = page.last().id
    }
    return RulePreview(total, recent, overrides, loses, examples)
}

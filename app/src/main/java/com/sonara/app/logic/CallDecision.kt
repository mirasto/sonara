package com.sonara.app.logic

import com.sonara.app.data.Action
import com.sonara.app.data.CallRule

enum class CallReason { ALLOWED_NUMBER, BLOCKED_NUMBER, CONTACT, NOT_ON_ALLOWED_LIST, NO_RULE }

data class CallDecision(val block: Boolean, val reason: CallReason, val rule: CallRule? = null)

/** Decide on an incoming call. The screening service and the number check share this logic. */
fun decideCall(
    number: String,
    rules: List<CallRule>,
    allowedOnly: Boolean,
    isContact: () -> Boolean = { false },
): CallDecision {
    fun match(action: String) = rules.firstOrNull { it.action == action && CallMatcher.matches(it.pattern, number) }
    // Allow rules take precedence over block rules.
    match(Action.ALLOW)?.let { return CallDecision(false, CallReason.ALLOWED_NUMBER, it) }
    val blocked = match(Action.BLOCK)
    return when {
        blocked != null -> CallDecision(true, CallReason.BLOCKED_NUMBER, blocked)
        // Look up contacts only when the answer matters.
        allowedOnly && isContact() -> CallDecision(false, CallReason.CONTACT)
        allowedOnly -> CallDecision(true, CallReason.NOT_ON_ALLOWED_LIST)
        else -> CallDecision(false, CallReason.NO_RULE)
    }
}

enum class NumberProblem { EMPTY, TOO_SHORT }

/** How a stored pattern reads to the user. */
enum class NumberMatch {
    EXACT, PREFIX, CONTAINS, CUSTOM;

    /**
     * Keep digits only and ignore extra ones. EXACT and PREFIX hold the part after +380,
     * so a pasted full or local number loses its leading 380 or 0.
     */
    fun clean(input: String): String {
        val digits = input.filter { it in '0'..'9' }
        if (this == CONTAINS) return digits.take(CONTAINS_DIGITS)
        val significant = digits.trimStart('0')
        // Do not turn a pasted foreign number into a Ukrainian one.
        val foreign = input.trim().let { it.startsWith("+") || it.startsWith("00") } &&
            !significant.startsWith(UKRAINE) && significant.length > NATIONAL_DIGITS
        if (foreign) return ""
        return significant.removePrefix(UKRAINE).trimStart('0').take(NATIONAL_DIGITS)
    }

    /** Check cleaned digits. Return null when they can be saved. */
    fun problem(digits: String): NumberProblem? = when {
        digits.isEmpty() -> NumberProblem.EMPTY
        digits.length < when (this) {
            EXACT -> NATIONAL_DIGITS
            PREFIX -> 2
            else -> 3
        } -> NumberProblem.TOO_SHORT
        else -> null
    }

    /** Build the stored pattern from cleaned digits. */
    fun pattern(digits: String): String? = if (problem(digits) != null) null else when (this) {
        EXACT -> "+$UKRAINE$digits"
        PREFIX -> "+$UKRAINE$digits*"
        CONTAINS -> "*$digits*"
        CUSTOM -> null
    }

    companion object {
        const val UKRAINE = "380"
        private const val NATIONAL_DIGITS = 9
        private const val CONTAINS_DIGITS = 15

        /** The form covers Ukrainian numbers and number parts. Other saved patterns keep working. */
        fun editable(pattern: String): Boolean {
            val kind = of(pattern)
            if (kind == CUSTOM) return false
            val digits = pattern.filter { it.isDigit() }
            return (kind == CONTAINS || digits.startsWith(UKRAINE) || digits.startsWith("0")) &&
                kind.problem(kind.clean(pattern)) == null
        }

        /** Compare rules by meaning, so formatting and older patterns do not hide duplicates. */
        fun same(first: String, second: String) =
            of(first) == of(second) && first.filter { it.isDigit() || it == '*' }.trim('*') ==
                second.filter { it.isDigit() || it == '*' }.trim('*') && of(first) != CUSTOM

        fun of(pattern: String): NumberMatch {
            val stars = pattern.count { it == '*' }
            return when {
                stars == 0 -> if (pattern.count { it.isDigit() } >= CallMatcher.FULL_NUMBER_DIGITS) EXACT else CONTAINS
                stars == 1 && pattern.endsWith('*') -> PREFIX
                stars == 2 && pattern.startsWith('*') && pattern.endsWith('*') -> CONTAINS
                else -> CUSTOM
            }
        }
    }
}

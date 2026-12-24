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

/** Digits in the form. For a foreign number they include the country code. */
data class NumberInput(val digits: String, val foreign: Boolean = false)

/** How a stored pattern reads to the user. */
enum class NumberMatch {
    EXACT, PREFIX, CONTAINS, CUSTOM;

    /**
     * Keep digits only and ignore extra ones. EXACT and PREFIX hold the part after +380,
     * so a pasted full or local number loses its leading 380 or 0.
     */
    fun clean(input: String, foreign: Boolean = false): String {
        val digits = input.filter { it in '0'..'9' }
        if (foreign && this != CONTAINS) return digits.take(FOREIGN_DIGITS)
        if (this == CONTAINS) return digits.take(CONTAINS_DIGITS)
        val significant = digits.trimStart('0')
        // Do not turn a pasted foreign number into a Ukrainian one.
        val foreign = input.trim().let { it.startsWith("+") || it.startsWith("00") } &&
            !significant.startsWith(UKRAINE) && significant.length > NATIONAL_DIGITS
        if (foreign) return ""
        return significant.removePrefix(UKRAINE).trimStart('0').take(NATIONAL_DIGITS)
    }

    /** Check cleaned digits. Return null when they can be saved. */
    fun problem(digits: String, foreign: Boolean = false): NumberProblem? = when {
        digits.isEmpty() -> NumberProblem.EMPTY
        digits.length < when (this) {
            EXACT -> if (foreign) FOREIGN_MIN_DIGITS else NATIONAL_DIGITS
            PREFIX -> 2
            else -> 3
        } -> NumberProblem.TOO_SHORT
        else -> null
    }

    /** Build the stored pattern from cleaned digits. */
    fun pattern(digits: String, foreign: Boolean = false): String? = if (problem(digits, foreign) != null) null else when (this) {
        EXACT -> "+${if (foreign) "" else UKRAINE}$digits"
        PREFIX -> "+${if (foreign) "" else UKRAINE}$digits*"
        CONTAINS -> "*$digits*"
        CUSTOM -> null
    }

    /**
     * Read what the user typed or pasted. A leading + switches to a foreign number,
     * where the digits hold the country code too. Typing 380 or clearing the field switches back.
     */
    fun read(input: String, previous: NumberInput): NumberInput {
        if (this == CONTAINS) return NumberInput(clean(input))
        val text = input.trim()
        val international = text.startsWith("+") || text.startsWith("00")
        if (!previous.foreign && !international) return NumberInput(clean(input))
        val digits = input.filter { it in '0'..'9' }.trimStart('0')
        return when {
            digits.startsWith(UKRAINE) -> NumberInput(clean("+$digits"))
            digits.isEmpty() && !international -> NumberInput("")
            else -> NumberInput(clean(digits, foreign = true), foreign = true)
        }
    }

    companion object {
        const val UKRAINE = "380"
        private const val FOREIGN_DIGITS = 15
        private const val FOREIGN_MIN_DIGITS = 8

        /** Whether a saved full number or prefix belongs to another country. */
        fun isForeign(pattern: String) = pattern.startsWith("+") && of(pattern).let { it == EXACT || it == PREFIX } &&
            !pattern.filter { it.isDigit() }.startsWith(UKRAINE)

        /**
         * Read a number from contacts or call history. Numbers without a clear country, such as
         * short service codes, become a visible "contains" match instead of a wrong exact number.
         */
        fun fromPhone(raw: String): Pair<NumberMatch, NumberInput>? {
            // Contacts may store an extension after a pause or wait character.
            val number = raw.trim().takeWhile { it !in ",;pPwWxX#*" }
            var digits = number.filter { it in '0'..'9' }
            var international = number.startsWith("+")
            if (!international && digits.startsWith("00")) { international = true; digits = digits.drop(2) }
            val national = when {
                digits.length == NATIONAL_DIGITS + 3 && digits.startsWith(UKRAINE) -> digits.drop(3)
                international -> null
                digits.length == NATIONAL_DIGITS + 2 && digits.startsWith("80") -> digits.drop(2)
                digits.length == NATIONAL_DIGITS + 1 && digits.startsWith("0") -> digits.drop(1)
                digits.length == NATIONAL_DIGITS && !digits.startsWith("0") -> digits
                else -> null
            }
            return when {
                national != null -> EXACT to NumberInput(national)
                international && !digits.startsWith(UKRAINE) && digits.length in FOREIGN_MIN_DIGITS..FOREIGN_DIGITS ->
                    EXACT to NumberInput(digits, foreign = true)
                CONTAINS.problem(CONTAINS.clean(digits)) == null -> CONTAINS to NumberInput(CONTAINS.clean(digits))
                else -> null
            }
        }
        private const val NATIONAL_DIGITS = 9
        private const val CONTAINS_DIGITS = 15

        /** The form covers full numbers, beginnings and parts. Other saved patterns keep working. */
        fun editable(pattern: String): Boolean {
            val kind = of(pattern)
            if (kind == CUSTOM) return false
            if (isForeign(pattern)) return kind.problem(kind.clean(pattern, foreign = true), foreign = true) == null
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

package io.github.xerootg.gemstone.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The four operators, each with the sign it shows. */
enum class Op(val sign: String) { Add("+"), Subtract("−"), Multiply("×"), Divide("÷") }

/** One part of a sum as typed: a number, kept as typed so "0." and "-" show as they are, or an operator. */
sealed interface Part {
    /**
     * A number as typed. A trailing percent sign takes a hundredth of it. An answer carried on
     * shows rounded in [text] but keeps its [exact] value, so a third times three is one; any
     * key that changes the number drops it.
     */
    data class Number(val text: String, val exact: BigDecimal? = null) : Part
    data class Operator(val op: Op) : Part
}

/** What working out a sum gives: a number, or the reason there is none. */
sealed interface Outcome {
    data class Value(val value: BigDecimal) : Outcome
    data object DivideByZero : Outcome
    data object TooLarge : Outcome
}

/** The keys, each standing for one thing the owner can press. */
sealed interface Key {
    data class Digit(val digit: Int) : Key
    data class Operator(val op: Op) : Key
    data object Point : Key
    data object Sign : Key
    data object Percent : Key
    data object Back : Key
    data object Clear : Key
    data object Equals : Key
}

/**
 * A sum being typed, worked out with multiplication and division before addition and
 * subtraction, as a phone's calculator does. Numbers are decimal, so 0.1 + 0.2 is 0.3. After
 * equals the answer stands alone: a digit starts a new sum, an operator carries the answer on.
 * A sum that cannot be worked out keeps what was typed and says why in [error].
 */
data class Sum(
    val parts: List<Part> = emptyList(),
    /** True while the answer to equals is shown, until the next key. */
    val answered: Boolean = false,
    /** Why the last equals gave no answer, until the next key. */
    val error: Outcome? = null,
) {
    fun press(key: Key): Sum {
        val fresh = copy(error = null)
        return when (key) {
            is Key.Digit -> fresh.digit(key.digit)
            is Key.Operator -> fresh.operator(key.op)
            Key.Point -> fresh.point()
            Key.Sign -> fresh.sign()
            Key.Percent -> fresh.percent()
            Key.Back -> fresh.back()
            Key.Clear -> Sum()
            Key.Equals -> fresh.equals()
        }
    }

    /** What the sum comes to as it stands, ignoring an operator left at its end; null while it is only a number. */
    val preview: Outcome?
        get() = if (parts.none { it is Part.Operator }) null else work(parts)

    private val last: Part? get() = parts.lastOrNull()

    private fun withLast(part: Part): Sum = copy(parts = parts.dropLast(1) + part, answered = false)

    private fun adding(part: Part): Sum = copy(parts = parts + part, answered = false)

    private fun digit(digit: Int): Sum {
        if (answered) return Sum().digit(digit)
        val number = last as? Part.Number ?: return adding(Part.Number(digit.toString()))
        val text = number.text
        if (text.endsWith('%')) return this
        if (text.count { it.isDigit() } >= MaxDigits) return this
        // A lone zero is replaced rather than followed, so 0 then 7 reads 7, not 07.
        val typed = when (text) {
            "0" -> digit.toString()
            "-0" -> "-$digit"
            else -> text + digit
        }
        return withLast(Part.Number(typed))
    }

    private fun point(): Sum {
        if (answered) return Sum().point()
        val number = last as? Part.Number ?: return adding(Part.Number("0."))
        val text = number.text
        if ('.' in text || text.endsWith('%')) return this
        return withLast(Part.Number(if (text == "-") "-0." else "$text."))
    }

    private fun operator(op: Op): Sum = when (val end = last) {
        null -> if (op == Op.Subtract) adding(Part.Number("-")) else Sum(listOf(Part.Number("0"), Part.Operator(op)))
        is Part.Operator -> withLast(Part.Operator(op))
        // A number still only a minus sign takes no operator after it.
        is Part.Number -> if (end.text == "-") this else adding(Part.Operator(op))
    }

    private fun sign(): Sum {
        val number = last as? Part.Number ?: return adding(Part.Number("-"))
        val text = number.text
        val flipped = if (text.startsWith('-')) text.drop(1) else "-$text"
        // A number that was only a minus sign leaves the sum altogether.
        return if (flipped.isEmpty()) copy(parts = parts.dropLast(1), answered = false) else withLast(Part.Number(flipped, number.exact?.negate()))
    }

    private fun percent(): Sum {
        val number = last as? Part.Number ?: return this
        if (number.text.endsWith('%') || parse(number) == null) return this
        return withLast(Part.Number(number.text + "%", number.exact?.divide(BigDecimal(100), Working)))
    }

    private fun back(): Sum {
        if (answered) return Sum()
        return when (val end = last) {
            null -> this
            is Part.Operator -> copy(parts = parts.dropLast(1))
            is Part.Number -> {
                val shorter = end.text.dropLast(1)
                if (shorter.isEmpty()) copy(parts = parts.dropLast(1)) else withLast(Part.Number(shorter))
            }
        }
    }

    private fun equals(): Sum = when (val outcome = work(parts)) {
        null -> this
        is Outcome.Value -> Sum(listOf(Part.Number(typedFrom(outcome.value), outcome.value)), answered = true)
        else -> copy(error = outcome)
    }

    companion object {
        /** The most digits one number takes, as on a phone's calculator. */
        const val MaxDigits = 15
    }
}

/** Every sum is worked out to this many significant digits, then shown to [Shown] of them, as many as can be typed. */
private val Working = MathContext(34, RoundingMode.HALF_EVEN)
private val Shown = MathContext(Sum.MaxDigits, RoundingMode.HALF_EVEN)

/** Beyond this the answer is too large to be worth showing. */
private val Largest = BigDecimal("1e1000")

/** A number's value: an answer's exact one, or what was typed, or null while it is not yet one ("-", "-."). */
internal fun parse(number: Part.Number): BigDecimal? {
    if (number.exact != null) return number.exact
    val text = number.text
    val percent = text.endsWith('%')
    val digits = text.removeSuffix("%").removeSuffix(".")
    if (digits.isEmpty() || digits == "-") return null
    val value = digits.toBigDecimalOrNull() ?: return null
    return if (percent) value.divide(BigDecimal(100), Working) else value
}

/**
 * Works the sum out, multiplication and division first. An operator left at the end is
 * ignored; a number not yet a number ("-") ends the sum there. Null when there is nothing to work out.
 */
internal fun work(parts: List<Part>): Outcome? {
    val trimmed = parts.dropLastWhile { it is Part.Operator || (it is Part.Number && parse(it) == null) }
    val first = (trimmed.firstOrNull() as? Part.Number)?.let(::parse) ?: return null
    // Terms to be added: each multiplication or division folds into the term before it.
    val terms = mutableListOf(first)
    var i = 1
    while (i + 1 < trimmed.size) {
        val op = (trimmed[i] as Part.Operator).op
        val value = parse(trimmed[i + 1] as Part.Number) ?: return null
        when (op) {
            Op.Add -> terms += value
            Op.Subtract -> terms += value.negate()
            Op.Multiply -> terms[terms.lastIndex] = terms.last().multiply(value, Working)
            Op.Divide -> {
                if (value.signum() == 0) return Outcome.DivideByZero
                terms[terms.lastIndex] = terms.last().divide(value, Working)
            }
        }
        if (terms.last().abs() > Largest) return Outcome.TooLarge
        i += 2
    }
    val total = terms.fold(BigDecimal.ZERO) { sum, term -> sum.add(term, Working) }
    return if (total.abs() > Largest) Outcome.TooLarge else Outcome.Value(total)
}

/** An answer as it is shown: [Shown] significant digits, written out unless very large or very small. */
fun shown(value: BigDecimal): String {
    val rounded = value.round(Shown).stripTrailingZeros()
    if (rounded.signum() == 0) return "0"
    val magnitude = rounded.precision() - rounded.scale() - 1
    if (magnitude in -6 until Sum.MaxDigits) return rounded.toPlainString().replace('-', '−')
    // Scientific: one digit before the point, the rest after it, and the power of ten.
    val digits = rounded.unscaledValue().abs().toString().trimEnd('0').ifEmpty { "0" }
    val mantissa = if (digits.length == 1) digits else digits[0] + "." + digits.drop(1)
    val sign = if (rounded.signum() < 0) "−" else ""
    return "${sign}${mantissa}e${magnitude.toString().replace('-', '−')}"
}

/**
 * An answer as a number to carry on typing from, and as it is copied: what [shown] gives,
 * written out in full, so another app can read it.
 */
fun typedFrom(value: BigDecimal): String {
    val rounded = value.round(Shown).stripTrailingZeros()
    return if (rounded.signum() == 0) "0" else rounded.toPlainString()
}

/** A part as it is shown in the sum line. */
fun Part.shown(): String = when (this) {
    is Part.Operator -> op.sign
    // An answer is shown as answers are, from its exact value; a number as typed is shown as typed.
    is Part.Number -> exact?.let { if (text.endsWith('%')) shown(it.movePointRight(2)) + "%" else shown(it) } ?: text.replace('-', '−')
}

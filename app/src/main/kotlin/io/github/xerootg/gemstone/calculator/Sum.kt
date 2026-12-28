package io.github.xerootg.gemstone.calculator

import ch.obermuhlner.math.big.BigDecimalMath
import com.ezylang.evalex.Expression
import com.ezylang.evalex.config.ExpressionConfiguration
import com.ezylang.evalex.data.EvaluationValue
import com.ezylang.evalex.functions.AbstractFunction
import com.ezylang.evalex.functions.FunctionParameter
import com.ezylang.evalex.functions.FunctionParameters
import com.ezylang.evalex.operators.AbstractOperator
import com.ezylang.evalex.operators.InfixOperator
import com.ezylang.evalex.operators.OperatorIfc
import com.ezylang.evalex.parser.Token
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.AbstractMap

/** The operators, each with the sign it shows. */
enum class Op(val sign: String) { Add("+"), Subtract("−"), Multiply("×"), Divide("÷"), Power("xʸ") }

/**
 * The unit angles are read in for the scientific functions, as on Windows Phone's calculator:
 * degrees to begin with, the angle key cycling through the three.
 */
enum class Angle(val label: String, val said: String) {
    Deg("deg", "degrees"), Rad("rad", "radians"), Grad("grad", "gradians");

    fun next(): Angle = entries[(ordinal + 1) % entries.size]
}

/**
 * The scientific functions, each wrapping the number or closed bracket group before it: how it
 * is shown in the sum line (an opening and a closing mark) and the name it takes in the
 * expression the evaluator works out.
 */
enum class Func(val said: String, val shownOpen: String, val shownClose: String, val expr: String) {
    Sin("sine", "sin(", ")", "gsin("),
    Cos("cosine", "cos(", ")", "gcos("),
    Tan("tangent", "tan(", ")", "gtan("),
    Ln("natural log", "ln(", ")", "gln("),
    Log("log base ten", "log(", ")", "glog("),
    TenPow("ten to the power of", "10^(", ")", "gtenpow("),
    Sqrt("square root", "√(", ")", "gsqrt("),
    Factorial("factorial", "", "!", "gfact("),
    Square("square", "", "²", "gsqr("),
}

/** One part of a sum as typed: a number, an operator, or the marks of a bracket group. */
sealed interface Part {
    /**
     * A number as typed. A trailing percent sign takes a hundredth of it. An answer carried on
     * shows rounded in [text] but keeps its [exact] value, so a third times three is one; any
     * key that changes the number drops it. Pi arrives as its own number, shown as [PI_TEXT].
     */
    data class Number(val text: String, val exact: BigDecimal? = null) : Part
    data class Operator(val op: Op) : Part

    /** An opening bracket, carrying the function it stands for when a function key opened it. */
    data class Open(val func: Func? = null) : Part
    data object Close : Part
}

/** What working out a sum gives: a number, or the reason there is none. */
sealed interface Outcome {
    data class Value(val value: BigDecimal) : Outcome
    data object DivideByZero : Outcome
    data object TooLarge : Outcome

    /** The sum asks for something outside a function's domain, or cannot be read at all. */
    data object Invalid : Outcome
}

/** The keys, each standing for one thing the owner can press. */
sealed interface Key {
    data class Digit(val digit: Int) : Key
    data class Operator(val op: Op) : Key
    data class Function(val func: Func) : Key
    data object Point : Key
    data object Sign : Key
    data object Percent : Key
    data object Back : Key
    data object Clear : Key
    data object Equals : Key
    data object BracketOpen : Key
    data object BracketClose : Key
    data object Pi : Key

    /** Cycles the angle unit the scientific functions read angles in. */
    data object AngleUnit : Key

    /** Puts a memory's value into the sum as a number. The memory itself lives in the screen. */
    data class Recall(val value: BigDecimal) : Key

    // Memory clear and add live in the screen's own state, so the sum does nothing with them.
    data object MemoryClear : Key
    data object MemoryAdd : Key
}

/**
 * A sum being typed, worked out by the EvalEx expression evaluator: it orders the operators
 * (powers before multiplication and division before addition and subtraction) and works out
 * the brackets, so the app writes none of that itself. Numbers are decimal, so 0.1 + 0.2 is
 * 0.3. After equals the answer stands alone: a digit starts a new sum, an operator carries the
 * answer on. A sum that cannot be worked out keeps what was typed and says why in [error].
 */
data class Sum(
    val parts: List<Part> = emptyList(),
    /** True while the answer to equals is shown, until the next key. */
    val answered: Boolean = false,
    /** Why the last equals gave no answer, until the next key. */
    val error: Outcome? = null,
    /** The unit the scientific functions read angles in, until the angle key cycles it. */
    val angle: Angle = Angle.Deg,
) {
    fun press(key: Key): Sum {
        val fresh = copy(error = null)
        return when (key) {
            is Key.Digit -> fresh.digit(key.digit)
            is Key.Operator -> fresh.operator(key.op)
            is Key.Function -> fresh.function(key.func)
            Key.Point -> fresh.point()
            Key.Sign -> fresh.sign()
            Key.Percent -> fresh.percent()
            Key.Back -> fresh.back()
            Key.Clear -> Sum()
            Key.Equals -> fresh.equals()
            Key.BracketOpen -> fresh.openBracket()
            Key.BracketClose -> fresh.closeBracket()
            Key.Pi -> fresh.pi()
            Key.AngleUnit -> fresh.copy(angle = angle.next())
            is Key.Recall -> fresh.recall(key.value)
            Key.MemoryClear, Key.MemoryAdd -> this
        }
    }

    /** What the sum comes to as it stands, ignoring an operator or open bracket left at its end; null while it is only a number. */
    val preview: Outcome? by lazy {
        if (parts.none { it is Part.Operator || it is Part.Close || (it is Part.Open && it.func != null) }) null else work(parts, angle)
    }

    private val last: Part? get() = parts.lastOrNull()

    private fun withLast(part: Part): Sum = copy(parts = parts.dropLast(1) + part, answered = false)

    private fun adding(part: Part): Sum = copy(parts = parts + part, answered = false)

    private fun digit(digit: Int): Sum {
        if (answered) return Sum(angle = angle).digit(digit)
        val number = last as? Part.Number ?: return adding(Part.Number(digit.toString()))
        val text = number.text
        if (text.endsWith('%') || text.endsWith(PI_TEXT)) return this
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
        if (answered) return Sum(angle = angle).point()
        val number = last as? Part.Number ?: return adding(Part.Number("0."))
        val text = number.text
        if ('.' in text || text.endsWith('%') || text.endsWith(PI_TEXT)) return this
        return withLast(Part.Number(if (text == "-") "-0." else "$text."))
    }

    private fun operator(op: Op): Sum = when (val end = last) {
        null -> if (op == Op.Subtract) adding(Part.Number("-")) else Sum(listOf(Part.Number("0"), Part.Operator(op)), angle = angle)
        is Part.Operator -> withLast(Part.Operator(op))
        // A number still only a minus sign takes no operator after it.
        is Part.Number -> if (end.text == "-") this else adding(Part.Operator(op))
        // Nor does an open bracket take one before anything is inside it.
        is Part.Open -> this
        Part.Close -> adding(Part.Operator(op))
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
        if (number.text.endsWith('%') || number.text.endsWith(PI_TEXT) || parse(number) == null) return this
        return withLast(Part.Number(number.text + "%", number.exact?.divide(BigDecimal(100), Working)))
    }

    private fun back(): Sum {
        if (answered) return Sum(angle = angle)
        return when (val end = last) {
            null -> this
            is Part.Operator, is Part.Open -> copy(parts = parts.dropLast(1))
            is Part.Number -> {
                val shorter = end.text.dropLast(1)
                if (shorter.isEmpty()) copy(parts = parts.dropLast(1)) else withLast(Part.Number(shorter))
            }
            Part.Close -> copy(parts = parts.dropLast(1))
        }
    }

    private fun equals(): Sum {
        val closed = copy(parts = parts + List(unclosedBrackets) { Part.Close })
        return when (val outcome = work(closed.parts, angle)) {
            null -> this
            is Outcome.Value -> Sum(listOf(Part.Number(typedFrom(outcome.value), outcome.value)), answered = true, angle = angle)
            else -> closed.copy(error = outcome)
        }
    }

    /**
     * A function key applies its function at once to the number or closed bracket group before
     * it, wrapping it in a bracket group of its own; with nothing before it, it opens a group
     * waiting for its number, which equals closes.
     */
    private fun function(func: Func): Sum {
        val fresh = copy(answered = false)
        return when (val end = last) {
            is Part.Number -> if (parse(end) == null) this else fresh.let { s ->
                s.copy(parts = s.parts.dropLast(1) + Part.Open(func) + end + Part.Close)
            }
            Part.Close -> {
                val open = openIndexOfLastGroup() ?: return this
                fresh.copy(parts = fresh.parts.subList(0, open) + Part.Open(func) + fresh.parts.subList(open, fresh.parts.size) + Part.Close)
            }
            is Part.Open, is Part.Operator, null -> fresh.adding(Part.Open(func))
        }
    }

    private fun openBracket(): Sum {
        // After equals a bracket starts a new sum, as a digit does.
        if (answered) return Sum(listOf(Part.Open()), angle = angle)
        return when (val end = last) {
            null, is Part.Operator, is Part.Open -> adding(Part.Open())
            else -> this
        }
    }

    private fun closeBracket(): Sum {
        if (answered || unclosedBrackets == 0) return this
        return when (last) {
            is Part.Open, is Part.Operator -> this
            else -> adding(Part.Close)
        }
    }

    private fun pi(): Sum {
        if (answered) return Sum(listOf(Part.Number(PI_TEXT, Pi)), angle = angle)
        return when (val end = last) {
            // A minus sign left on its own takes pi as its number, and keeps its sign.
            is Part.Number -> if (end.text == "-") withLast(Part.Number("-$PI_TEXT", Pi.negate())) else this
            null, is Part.Operator, is Part.Open -> adding(Part.Number(PI_TEXT, Pi))
            else -> this
        }
    }

    private fun recall(value: BigDecimal): Sum {
        if (answered) return Sum(listOf(Part.Number(value.toPlainString(), value)), angle = angle)
        return when (val end = last) {
            null, is Part.Operator, is Part.Open -> adding(Part.Number(value.toPlainString(), value))
            // A minus sign left on its own takes the memory as its number, and keeps its sign.
            is Part.Number -> if (end.text == "-") withLast(Part.Number(value.negate().toPlainString(), value.negate())) else this
            else -> this
        }
    }

    /** How many brackets have been opened and not closed. */
    private val unclosedBrackets: Int
        get() {
            var depth = 0
            parts.forEach { if (it is Part.Open) depth++ else if (it is Part.Close) depth-- }
            return depth.coerceAtLeast(0)
        }

    /** Where the bracket group that ends this sum was opened, or null if the sum ends outside one. */
    private fun openIndexOfLastGroup(): Int? {
        var depth = 0
        for (i in parts.indices.reversed()) {
            when (parts[i]) {
                is Part.Close -> depth++
                is Part.Open -> if (--depth == 0) return i
                else -> {}
            }
        }
        return null
    }

    companion object {
        /** The most digits one number takes, as on a phone's calculator. */
        const val MaxDigits = 15

        /** How pi shows in the sum line. */
        const val PI_TEXT = "π"
    }
}

/** Every sum is worked out to this many significant digits, then shown to [Shown] of them, as many as can be typed. */
internal val Working = MathContext(34, RoundingMode.HALF_EVEN)
private val Shown = MathContext(Sum.MaxDigits, RoundingMode.HALF_EVEN)

/** Beyond this the answer is too large to be worth showing. */
private val Largest = BigDecimal("1e1000")

/** A trig result whose size falls under this counts as exactly zero, so sin 180° is 0, not a whisper off it. */
private val Tiny = BigDecimal("1e-30")

/** The largest number a factorial takes: 450! is the first past the [Largest] limit. */
private val FactorialLimit = BigDecimal(450)

/** Pi to the working precision, for turning degrees and grads into radians. */
private val Pi = BigDecimalMath.pi(Working)

/** A function's own refusal to work, carrying the reason the sum will show. */
internal class CalcError(val outcome: Outcome) : ArithmeticException()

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
 * Works the sum out with the evaluator: the parts become an expression, open brackets closed
 * as equals does, and EvalEx parses it, orders the operators and works out the functions. An
 * operator or open bracket left at the end is ignored; a number not yet a number ("-") ends the
 * sum there. Null when there is nothing to work out.
 */
internal fun work(parts: List<Part>, angle: Angle): Outcome? {
    val trimmed = parts.dropLastWhile {
        it is Part.Operator || (it is Part.Number && parse(it) == null) || it is Part.Open
    }
    if (trimmed.isEmpty()) return null
    val expression = StringBuilder()
    var open = 0
    for (part in trimmed) {
        when (part) {
            is Part.Number -> expression.append(parse(part)?.toPlainString() ?: return null)
            is Part.Operator -> expression.append(part.op.expression)
            is Part.Open -> {
                expression.append(part.func?.expr ?: "(")
                open++
            }
            Part.Close -> {
                expression.append(')')
                open--
            }
        }
    }
    // Open brackets close, as equals closes them, so "sin(30" works out as it stands.
    repeat(open) { expression.append(')') }
    return evaluate(expression.toString(), angle)
}

private val Op.expression: String
    get() = when (this) {
        Op.Add -> "+"
        Op.Subtract -> "-"
        Op.Multiply -> "*"
        Op.Divide -> "/"
        Op.Power -> "^"
    }

/** Works an expression out, or says why it cannot be. */
private fun evaluate(expression: String, angle: Angle): Outcome =
    try {
        val result = Expression(expression, Evaluators.getValue(angle)).evaluate().numberValue
        if (result.abs() > Largest) Outcome.TooLarge else Outcome.Value(result)
    } catch (e: Exception) {
        when {
            e is CalcError -> e.outcome
            e.message?.contains("Division by zero") == true -> Outcome.DivideByZero
            else -> Outcome.Invalid
        }
    }

/** Degrees and grads become radians with pi at the working precision; radians stay as they are. */
private fun toRadians(x: BigDecimal, angle: Angle): BigDecimal = when (angle) {
    Angle.Deg -> x.multiply(Pi, Working).divide(BigDecimal(180), Working)
    Angle.Rad -> x
    Angle.Grad -> x.multiply(Pi, Working).divide(BigDecimal(200), Working)
}

/** A trig result whose size falls under [Tiny] is exactly zero. */
private fun trigZero(value: BigDecimal): BigDecimal = if (value.abs() < Tiny) BigDecimal.ZERO else value

/** The factorial of a whole number from zero up, refused for anything else or past the limit. */
private fun factorialOf(x: BigDecimal): BigDecimal {
    if (x.signum() < 0 || x.stripTrailingZeros().scale() > 0) throw CalcError(Outcome.Invalid)
    if (x >= FactorialLimit) throw CalcError(Outcome.TooLarge)
    return BigDecimalMath.factorial(x, Working)
}

/**
 * The evaluator's configuration, the same for every sum: the working precision, the functions
 * the calculator's keys stand for, each worked out by big-math at full decimal precision
 * (never through a double), and the power operator, worked out by big-math too where EvalEx's
 * own would fall back to one.
 */
/** One configuration for each angle unit, built once: nothing in it changes between sums. */
private val Evaluators: Map<Angle, ExpressionConfiguration> by lazy { Angle.entries.associateWith(::evaluator) }

private fun evaluator(angle: Angle): ExpressionConfiguration =
    ExpressionConfiguration.builder()
        .mathContext(Working)
        .build()
        .withAdditionalFunctions(
            AbstractMap.SimpleEntry("gsin", Func1 { trigZero(BigDecimalMath.sin(toRadians(it, angle), Working)) }),
            AbstractMap.SimpleEntry("gcos", Func1 { trigZero(BigDecimalMath.cos(toRadians(it, angle), Working)) }),
            AbstractMap.SimpleEntry("gtan", Func1 { x ->
                val radians = toRadians(x, angle)
                // Tangent has no value where cosine comes to nothing: 90°, 270° and their fellows.
                if (BigDecimalMath.cos(radians, Working).abs() < Tiny) throw CalcError(Outcome.Invalid)
                trigZero(BigDecimalMath.tan(radians, Working))
            }),
            AbstractMap.SimpleEntry("gln", Func1 { x ->
                if (x.signum() <= 0) throw CalcError(Outcome.Invalid)
                BigDecimalMath.log(x, Working)
            }),
            AbstractMap.SimpleEntry("glog", Func1 { x ->
                if (x.signum() <= 0) throw CalcError(Outcome.Invalid)
                BigDecimalMath.log10(x, Working)
            }),
            AbstractMap.SimpleEntry("gtenpow", Func1 { x ->
                if (x > BigDecimal(1000)) throw CalcError(Outcome.TooLarge)
                BigDecimalMath.pow(BigDecimal(10), x, Working)
            }),
            AbstractMap.SimpleEntry("gsqrt", Func1 { x ->
                if (x.signum() < 0) throw CalcError(Outcome.Invalid)
                BigDecimalMath.sqrt(x, Working)
            }),
            AbstractMap.SimpleEntry("gfact", Func1(::factorialOf)),
            AbstractMap.SimpleEntry("gsqr", Func1 { BigDecimalMath.pow(it, BigDecimal(2), Working) }),
            AbstractMap.SimpleEntry("gpi", PiFunction()),
        )
        .withAdditionalOperators(AbstractMap.SimpleEntry("^", PowerOperator()))

/** A function of one number, worked out however its [work] says. */
@FunctionParameters(FunctionParameter(name = "x"))
private class Func1(private val work: (BigDecimal) -> BigDecimal) : AbstractFunction() {
    override fun evaluate(expression: Expression, token: Token, vararg parameters: EvaluationValue): EvaluationValue =
        EvaluationValue.numberValue(work(parameters[0].numberValue))
}

/** Pi, to the working precision. */
@FunctionParameters
private class PiFunction : AbstractFunction() {
    override fun evaluate(expression: Expression, token: Token, vararg parameters: EvaluationValue): EvaluationValue =
        EvaluationValue.numberValue(BigDecimalMath.pi(Working))
}

/** The power operator, worked out by big-math at full precision for every pair of numbers. */
@InfixOperator(precedence = OperatorIfc.OPERATOR_PRECEDENCE_POWER, leftAssociative = false)
private class PowerOperator : AbstractOperator() {
    override fun evaluate(expression: Expression, token: Token, vararg operands: EvaluationValue): EvaluationValue {
        val base = operands[0].numberValue
        val exponent = operands[1].numberValue
        // Nothing to a negative power is one over nothing.
        if (base.signum() == 0 && exponent.signum() < 0) throw CalcError(Outcome.DivideByZero)
        // A power past the limit is too large to work out, before the library is asked for it.
        if (base.signum() != 0 && BigDecimalMath.log10(base.abs(), Working).multiply(exponent, Working) > BigDecimal(1000)) {
            throw CalcError(Outcome.TooLarge)
        }
        return EvaluationValue.numberValue(BigDecimalMath.pow(base, exponent, Working))
    }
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
    // Pi shows as its mark, not as the digits it stands for; other answers show from their exact value.
    is Part.Number -> if (text.endsWith(Sum.PI_TEXT)) text.replace('-', '−') else exact?.let { if (text.endsWith('%')) shown(it.movePointRight(2)) + "%" else shown(it) } ?: text.replace('-', '−')
    is Part.Open -> func?.shownOpen ?: "("
    Part.Close -> ")"
}

/**
 * The sum line for a whole list of parts: like the parts shown one after another, but a
 * function's opening mark takes no space before its number and its closing mark none after
 * the group, so a function reads "sin(30)", not "sin( 30 )".
 */
internal fun List<Part>.sumLine(): String {
    /** One written piece: whether it opens a group, closes one, or stands between the two. */
    class Token(val text: String, val opens: Boolean = false, val closes: Boolean = false)

    val openFunctions = ArrayDeque<Func?>()
    val tokens = map { part ->
        when (part) {
            is Part.Number -> Token(part.shown())
            is Part.Operator -> Token(part.op.sign)
            is Part.Open -> {
                openFunctions.addLast(part.func)
                Token(part.func?.shownOpen ?: "(", opens = true)
            }
            Part.Close -> Token(openFunctions.removeLastOrNull()?.shownClose ?: ")", closes = true)
        }
    }
    val line = StringBuilder()
    tokens.forEachIndexed { index, token ->
        val before = tokens.getOrNull(index - 1)
        if (index > 0 && !token.closes && before?.opens != true) line.append(' ')
        line.append(token.text)
    }
    return line.toString()
}

/** The value the sum stands at now: its preview, its answer, or the number being typed; null when there is none. */
internal fun currentValue(sum: Sum): BigDecimal? = when {
    sum.answered -> (sum.parts.singleOrNull() as? Part.Number)?.let(::parse)
    else -> when (val outcome = sum.preview) {
        is Outcome.Value -> outcome.value
        else -> (sum.parts.lastOrNull() as? Part.Number)?.let(::parse)
    }
}

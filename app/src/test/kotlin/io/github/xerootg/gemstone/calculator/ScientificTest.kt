package io.github.xerootg.gemstone.calculator

import androidx.compose.runtime.saveable.SaverScope
import ch.obermuhlner.math.big.BigDecimalMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** The calculator's scientific keys: the functions, the brackets, the angle unit and the memory. */
class ScientificTest {
    private val Working = MathContext(34, RoundingMode.HALF_EVEN)

    /** Presses keys written as they read: the digits and marks of [SumTest]'s writing, and q sine, w cosine, e tangent, l natural log, g log, t ten-to-the, v root, ! factorial, r square, y power, ( ), p pi, d angle unit. */
    private fun keys(typed: String, from: Sum = Sum()): Sum = typed.fold(from) { sum, ch ->
        sum.press(
            when (ch) {
                in '0'..'9' -> Key.Digit(ch - '0')
                '.' -> Key.Point
                '+' -> Key.Operator(Op.Add)
                '-' -> Key.Operator(Op.Subtract)
                'x' -> Key.Operator(Op.Multiply)
                '/' -> Key.Operator(Op.Divide)
                'y' -> Key.Operator(Op.Power)
                'q' -> Key.Function(Func.Sin)
                'w' -> Key.Function(Func.Cos)
                'e' -> Key.Function(Func.Tan)
                'l' -> Key.Function(Func.Ln)
                'g' -> Key.Function(Func.Log)
                't' -> Key.Function(Func.TenPow)
                'v' -> Key.Function(Func.Sqrt)
                '!' -> Key.Function(Func.Factorial)
                'r' -> Key.Function(Func.Square)
                '(' -> Key.BracketOpen
                ')' -> Key.BracketClose
                'p' -> Key.Pi
                'd' -> Key.AngleUnit
                '%' -> Key.Percent
                's' -> Key.Sign
                '<' -> Key.Back
                'c' -> Key.Clear
                '=' -> Key.Equals
                else -> error("no key for $ch")
            },
        )
    }

    private fun Sum.line(): String = parts.sumLine()

    private fun answer(typed: String): String {
        val sum = keys("$typed=")
        assertNull("expected an answer, got ${sum.error}", sum.error)
        return sum.line()
    }

    @Test
    fun sineCosineTangentInDegrees() {
        // A function applies at once to the number before it, and closes round it.
        assertEquals("sin(30)", keys("30q").line())
        assertEquals("0.5", answer("30q"))
        assertEquals("0.5", answer("w60"))
        assertEquals("1", answer("e45"))
        // Applied to the number before it, not to the whole sum: sin(30) + 2.
        assertEquals("2.5", answer("30q+2"))
        // A function key with nothing before it opens a group waiting for its number.
        assertEquals("sin(30", keys("q30").line())
        // Applied to the closed bracket group before it.
        assertEquals("(2 + 3)!", keys("(2+3)!").line())
        assertEquals("120", answer("(2+3)!"))
        assertEquals("(2 + 3)²", keys("(2+3)r").line())
        assertEquals("25", answer("(2+3)r"))
    }

    @Test
    fun aWhisperOffZeroCountsAsZero() {
        assertEquals("0", answer("q180"))
        assertEquals("0", answer("w90"))
        assertEquals("0", answer("e180"))
    }

    @Test
    fun tangentAtItsPolesIsInvalid() {
        assertEquals(Outcome.Invalid, keys("e90=").error)
        assertEquals(Outcome.Invalid, keys("e270=").error)
        // The sum stays, saying why, and the next key clears the reason.
        assertEquals("tan(90", keys("e90").line())
        assertNull(keys("e90=").press(Key.Back).error)
    }

    @Test
    fun theAngleKeyCyclesTheUnit() {
        assertEquals("rad", keys("d").angle.label)
        assertEquals("grad", keys("dd").angle.label)
        assertEquals("deg", keys("ddd").angle.label)
        // Sine of half pi, in radians.
        assertEquals("sin(π ÷ 2", keys("dqp/2").line())
        assertEquals("1", answer("dqp/2"))
        // A hundred grads is a right angle.
        assertEquals("1", answer("ddq100"))
        assertEquals("0.5", answer("dddq30"))
    }

    @Test
    fun logarithmsRootsAndPowers() {
        assertEquals("0", answer("l1"))
        assertEquals("3", answer("g1000"))
        assertEquals("100", answer("t2"))
        assertEquals("81", answer("9r"))
        assertEquals("2", answer("v4"))
        // The power binds tighter than times: 2 + 3 to the power 2 is 11, not 25.
        assertEquals("11", answer("2+3y2"))
        assertEquals("25", answer("(2+3)y2"))
        assertEquals(shown(BigDecimalMath.pow(BigDecimal(2), BigDecimal("0.5"), Working)), answer("2y0.5"))
    }

    @Test
    fun aFunctionAppliesToAnAnswer() {
        val answered = keys("2+2=")
        assertEquals("sin(4)", answered.press(Key.Function(Func.Sin)).line())
        // In radians, the angle key having moved the unit.
        assertEquals(shown(BigDecimalMath.sin(BigDecimal(4), Working)), keys("d2+2=q=").line())
    }

    @Test
    fun piIsItsOwnNumber() {
        assertEquals("π", keys("p").line())
        assertEquals(shown(BigDecimalMath.pi(Working)), answer("p"))
        // Pi times two.
        assertEquals(shown(BigDecimalMath.pi(Working).multiply(BigDecimal(2), Working)), answer("px2"))
    }

    @Test
    fun factorialsOfWhatFactorialTakes() {
        assertEquals("5!", keys("5!").line())
        assertEquals("120", answer("5!"))
        assertEquals("1", answer("0!"))
        assertEquals(Outcome.Invalid, keys("2.5!=").error)
        assertEquals(Outcome.Invalid, keys("5s!=").error)
        assertEquals(Outcome.TooLarge, keys("450!=").error)
        assertEquals("120", answer("(2+3)!"))
    }

    @Test
    fun domainErrorsAreInvalid() {
        assertEquals(Outcome.Invalid, keys("0l=").error)
        assertEquals(Outcome.Invalid, keys("5sl=").error)
        assertEquals(Outcome.Invalid, keys("0g=").error)
        // The root of a negative has no answer.
        assertEquals(Outcome.Invalid, keys("2sv=").error)
        assertEquals("invalid input", keys("2sv=").error?.let(::reasonFor))
    }

    @Test
    fun bracketsNest() {
        assertEquals("(2 + 3 × 4", keys("(2+3x4").line())
        // Equals closes what is open, so this is (2 + 3 × 4).
        assertEquals("14", answer("(2+3x4"))
        assertEquals("10", answer("((2+3))x2"))
        assertEquals("30", answer("2x((3+4)+8"))
        // A closed group takes an operator after it, and a bracket opens after an operator.
        assertEquals("(2 + 3) × 2", keys("(2+3)x2").line())
        assertEquals("2 × (", keys("2x(").line())
        // Nothing goes straight after an opening bracket, and a closed group closes before it shows.
        assertEquals("2 × (", keys("2x(+").line())
        assertEquals("2 × (3)", keys("2x(3)").line())
    }

    @Test
    fun equalsClosesOpenBrackets() {
        assertEquals("10", answer("2x(2+3"))
        // A function left open closes too.
        assertNull(keys("q30=").error)
        assertEquals("0.5", keys("q30=").line())
    }

    @Test
    fun tenToThePastTheLimitIsTooLarge() {
        assertEquals(shown(BigDecimal("1e1000")), answer("t1000"))
        assertEquals(Outcome.TooLarge, keys("t1001=").error)
    }

    @Test
    fun aNegativePowerOfANegativeBaseStaysNegative() {
        assertEquals("−8", answer("2sy3"))
        assertEquals(shown(BigDecimalMath.pow(BigDecimal(2), BigDecimal(10), Working)), answer("2y10"))
    }

    @Test
    fun memoryRecallPutsTheValueInTheSum() {
        val recalled = Sum().press(Key.Recall(BigDecimal("42.5")))
        assertEquals("42.5", recalled.line())
        val added = keys("5+").press(Key.Recall(BigDecimal("42.5")))
        assertEquals("5 + 42.5", added.line())
        assertEquals("47.5", added.press(Key.Equals).line())
    }

    @Test
    fun memoryAddAndClearAreTheScreensDecisions() {
        // The sum does nothing with them: the memory lives in the screen's saved state.
        assertEquals(Sum(), Sum().press(Key.MemoryClear))
        assertEquals(Sum(), Sum().press(Key.MemoryAdd))
        // What M+ takes is what the sum stands at now.
        assertEquals(BigDecimal("14"), currentValue(keys("2+3x4")))
        assertEquals(BigDecimal("14"), currentValue(keys("2+3x4=")))
        assertEquals(BigDecimal("0.5"), currentValue(keys("q30")))
        assertNull(currentValue(Sum()))
    }

    @Test
    fun theSaverCarriesTheNewPartsAndTheAngle() {
        val sum = keys("dq30+2x(")
        assertEquals("sin(30 + 2 × (", sum.line())
        assertEquals(sum, roundTrip(sum))
        val answered = keys("q30=", Sum(angle = Angle.Grad))
        assertEquals(answered, roundTrip(answered))
        assertEquals("grad", roundTrip(answered).angle.label)
        assertEquals(Sum(), roundTrip(Sum()))
    }

    @Test
    fun aLoneMinusKeepsItsSignForPiAndMemory() {
        assertEquals("−π", keys("sp").line())
        assertEquals("−3.14159265358979", answer("sp"))
        assertEquals("π", keys("sps").line())
        assertEquals("−2.5", keys("s").press(Key.Recall(BigDecimal("2.5"))).press(Key.Equals).line())
    }

    @Test
    fun zeroToANegativePowerIsDivisionByZero() {
        assertEquals(Outcome.DivideByZero, keys("0y1s=").error)
    }

    @Test
    fun aBracketAfterEqualsStartsANewSum() {
        assertEquals("(", keys("2+2=(").line())
        assertEquals("6", answer("2+2=(2+1)x2"))
    }

    @Test
    fun theSaverKeepsTheReasonShown() {
        val failed = keys("5/0=")
        assertEquals(Outcome.DivideByZero, failed.error)
        assertEquals(failed, roundTrip(failed))
    }

    private fun roundTrip(sum: Sum): Sum {
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(SumSaver) { with(scope) { save(sum) } } ?: error("save gave nothing")
        return SumSaver.restore(saved) ?: error("restore gave nothing")
    }
}

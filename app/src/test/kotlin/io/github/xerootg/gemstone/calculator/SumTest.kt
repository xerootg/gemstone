package io.github.xerootg.gemstone.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** The calculator's arithmetic and typing rules, key by key. */
class SumTest {
    /** Presses keys written as they read: digits, ".", "+-x/" , "%", "s" for sign, "<" back, "c" clear, "=". */
    private fun keys(typed: String, from: Sum = Sum()): Sum = typed.fold(from) { sum, ch ->
        sum.press(
            when (ch) {
                in '0'..'9' -> Key.Digit(ch - '0')
                '.' -> Key.Point
                '+' -> Key.Operator(Op.Add)
                '-' -> Key.Operator(Op.Subtract)
                'x' -> Key.Operator(Op.Multiply)
                '/' -> Key.Operator(Op.Divide)
                '%' -> Key.Percent
                's' -> Key.Sign
                '<' -> Key.Back
                'c' -> Key.Clear
                '=' -> Key.Equals
                else -> error("no key for $ch")
            },
        )
    }

    private fun Sum.line(): String = parts.joinToString(" ") { it.shown() }

    private fun answer(typed: String): String = keys("$typed=").line()

    @Test
    fun multiplicationComesBeforeAddition() {
        assertEquals("14", answer("2+3x4"))
        assertEquals("−10", answer("2-3x4"))
        assertEquals("5", answer("1+8/2"))
    }

    @Test
    fun decimalsAddExactly() {
        assertEquals("0.3", answer("0.1+0.2"))
    }

    @Test
    fun dividingByZeroKeepsTheSumAndSaysWhy() {
        val sum = keys("5/0=")
        assertEquals("5 ÷ 0", sum.line())
        assertEquals(Outcome.DivideByZero, sum.error)
        // The next key clears the reason.
        assertNull(sum.press(Key.Back).error)
    }

    @Test
    fun aThirdIsShownToFifteenDigits() {
        assertEquals("0.333333333333333", answer("1/3"))
        // and carried on from as shown, as a phone's calculator does
        assertEquals("1", answer("1/3=x3"))
    }

    @Test
    fun signAndPercentKeepAnAnswersExactValue() {
        assertEquals("−0.333333333333333", keys("1/3=s").line())
        assertEquals("−1", answer("1/3=sx3"))
        assertEquals("1", answer("1/3=%x300"))
        // A percent taken of an answer shows as the answer with its sign.
        assertEquals("50%", keys("100/2=%").line())
    }

    @Test
    fun answersAsLongAsCanBeTypedShowWhole() {
        assertEquals("123456789012345", answer("123456789012345"))
        assertEquals("1000000001233", answer("999999999999+1234"))
        assertEquals("123456789012345 +", keys("123456789012345=+").line())
    }

    @Test
    fun answersAreCopiedWrittenOut() {
        assertEquals("1000000000000000", typedFrom(BigDecimal("1e15")))
        assertEquals("0.333333333333333", typedFrom(BigDecimal.ONE.divide(BigDecimal(3), java.math.MathContext(34))))
    }

    @Test
    fun aDigitAfterAnAnswerStartsANewSum() {
        assertEquals("7", keys("2+2=7").line())
    }

    @Test
    fun anOperatorAfterAnAnswerCarriesItOn() {
        assertEquals("4 +", keys("2+2=+").line())
    }

    @Test
    fun aSecondOperatorReplacesTheFirst() {
        assertEquals("2 ×", keys("2+x").line())
    }

    @Test
    fun aLeadingZeroIsReplaced() {
        assertEquals("7", keys("07").line())
        assertEquals("0.5", keys("0.5").line())
        assertEquals("0.", keys(".").line())
        assertEquals("1.5", keys("1..5").line())
    }

    @Test
    fun minusFirstStartsANegativeNumber() {
        assertEquals("−5 + 2", keys("-5+2").line())
        assertEquals("−3", answer("-5+2"))
        // A lone minus sign takes no operator.
        assertEquals("−", keys("-x").line())
    }

    @Test
    fun otherOperatorsFirstStartFromZero() {
        assertEquals("0 ×", keys("x").line())
    }

    @Test
    fun signFlipsTheNumberBeingTyped() {
        assertEquals("2 + −3", keys("2+3s").line())
        assertEquals("2 + 3", keys("2+3ss").line())
        assertEquals("−1", answer("2+3sx1"))
        // On an operator it starts a negative number; flipped back, the number goes.
        assertEquals("2 + −", keys("2+s").line())
        assertEquals("2 +", keys("2+ss").line())
    }

    @Test
    fun percentTakesAHundredth() {
        assertEquals("50%", keys("50%").line())
        assertEquals("0.5", answer("50%"))
        assertEquals("10", answer("200x5%"))
        // No digits follow a percent.
        assertEquals("5%", keys("5%3").line())
    }

    @Test
    fun backTakesOffOneCharacterThenTheOperator() {
        assertEquals("12 +", keys("12+3<").line())
        assertEquals("12", keys("12+3<<").line())
        assertEquals("1", keys("12+3<<<").line())
        assertEquals("", keys("12+3<<<<").line())
        // After an answer, back clears it.
        assertEquals("", keys("2+2=<").line())
    }

    @Test
    fun clearEmptiesEverything() {
        assertEquals(Sum(), keys("12+3c"))
    }

    @Test
    fun previewIgnoresATrailingOperator() {
        assertEquals(Outcome.Value(BigDecimal("14")), (keys("2+3x4+").preview as Outcome.Value).let { Outcome.Value(it.value.stripTrailingZeros()) })
        assertNull(keys("23").preview)
    }

    @Test
    fun aNumberStopsAtFifteenDigits() {
        assertEquals("123456789012345", keys("1234567890123456").line())
    }

    @Test
    fun largeAndSmallAnswersAreScientific() {
        assertEquals("1e15", answer("100000000x10000000"))
        assertEquals("1.5e−7", shown(BigDecimal("0.00000015")))
        assertEquals("123456789012345", shown(BigDecimal("123456789012345")))
        assertEquals("1.23456789012346e15", shown(BigDecimal("1234567890123456")))
        assertEquals("−2.5e20", shown(BigDecimal("-2.5e20")))
    }

    @Test
    fun anAnswerTooLargeIsRefused() {
        var sum = keys("999999999999999")
        repeat(70) { sum = keys("x999999999999999", sum) }
        assertTrue(keys("=", sum).error == Outcome.TooLarge)
    }
}

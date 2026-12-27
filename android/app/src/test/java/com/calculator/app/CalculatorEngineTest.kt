package com.calculator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorEngineTest {

    private fun CalculatorEngine.type(keys: String): CalculatorEngine {
        for (c in keys) when (c) {
            in '0'..'9' -> digit(c)
            '.' -> dot()
            '+' -> operator(Op.ADD)
            '-' -> operator(Op.SUBTRACT)
            '*' -> operator(Op.MULTIPLY)
            '/' -> operator(Op.DIVIDE)
        }
        return this
    }

    @Test fun addsAndReturnsTypedDigitsAsCode() {
        val e = CalculatorEngine().type("12+30")
        assertEquals("1230", e.equals())
        assertEquals("42", e.display)
        assertEquals("12 + 30 =", e.expression)
    }

    @Test fun chainsOperators() {
        val e = CalculatorEngine().type("2+3*4")
        e.equals()
        assertEquals("20", e.display)
    }

    @Test fun hidesFloatingPointNoise() {
        val e = CalculatorEngine().type("0.1+0.2")
        e.equals()
        assertEquals("0.3", e.display)
    }

    @Test fun divideByZeroShowsMessageThenRecovers() {
        val e = CalculatorEngine().type("5/0")
        e.equals()
        assertEquals(CalculatorEngine.DIVIDE_BY_ZERO, e.display)
        e.type("7")
        assertEquals("7", e.display)
    }

    @Test fun groupsThousandsAndKeepsTypedFraction() {
        val e = CalculatorEngine().type("1234567.50")
        assertEquals("1,234,567.50", e.display)
    }

    @Test fun equalsWithNoDigitsReturnsNull() {
        assertNull(CalculatorEngine().equals())
    }

    @Test fun clearForgetsPasscodeDigits() {
        val e = CalculatorEngine().type("1234")
        e.clear()
        assertNull(e.equals())
    }

    @Test fun backspaceRemovesLastDigitFromCodeToo() {
        val e = CalculatorEngine().type("1235")
        e.backspace()
        e.type("4")
        assertEquals("1234", e.equals())
    }

    @Test fun squareRootOfNegativeIsRejected() {
        val e = CalculatorEngine().type("9")
        e.negate()
        assertEquals(CalculatorEngine.INVALID_INPUT, e.squareRoot())
        assertEquals("-9", e.display)
    }

    @Test fun memoryAddsAndRecalls() {
        val e = CalculatorEngine().type("5")
        e.memoryAdd()
        e.memoryAdd()
        e.clear()
        e.memoryRecall()
        assertEquals("10", e.display)
    }

    @Test fun largeResultsRoundWithoutOverflow() {
        val e = CalculatorEngine().type("999999999*999999")
        e.equals()
        assertEquals("999,998,999,000,001", e.display)
    }
}

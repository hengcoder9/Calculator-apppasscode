package com.calculator.app

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

enum class Op(val symbol: String) {
    ADD("+"), SUBTRACT("−"), MULTIPLY("×"), DIVIDE("÷")
}

/**
 * Calculator state, ported from the Windows app's src/calculator.js.
 *
 * Every digit and dot typed is also collected in [passcodeBuffer]; [equals] hands that
 * buffer back so it can be checked as the secret passcode.
 */
class CalculatorEngine {
    /** The number being shown, unformatted ("12.5", "0.", or an error message). */
    var displayValue = "0"
        private set
    /** The small line above the number, e.g. "12 +". */
    var expression = ""
        private set
    var memory = 0.0
        private set
    var passcodeBuffer = ""
        private set

    private var firstOperand: Double? = null
    private var operator: Op? = null
    private var waitingForSecond = false
    private var justCalculated = false

    /** [displayValue] as it should appear on screen, with thousands separators. */
    val display: String get() = formatTyped(displayValue)

    fun digit(d: Char) {
        require(d in '0'..'9')
        passcodeBuffer += d
        val next = when {
            waitingForSecond -> { waitingForSecond = false; d.toString() }
            justCalculated -> { justCalculated = false; expression = ""; d.toString() }
            displayValue == "0" || !isNumber(displayValue) -> d.toString()
            else -> displayValue + d
        }
        if (next.replace(".", "").replace("-", "").length > MAX_DIGITS) return
        displayValue = next
    }

    fun dot() {
        passcodeBuffer += '.'
        when {
            waitingForSecond -> { displayValue = "0."; waitingForSecond = false }
            justCalculated || !isNumber(displayValue) -> {
                displayValue = "0."; justCalculated = false; expression = ""
            }
            '.' !in displayValue -> displayValue += "."
        }
    }

    fun operator(op: Op) {
        val current = currentValue()
        val first = firstOperand
        val pending = operator
        if (first != null && pending != null && !waitingForSecond) {
            val result = calculate(first, current, pending)
            if (result == null) {
                showError(DIVIDE_BY_ZERO)
                return
            }
            displayValue = toRaw(result)
            firstOperand = result
        } else {
            firstOperand = current
        }
        expression = "${formatNumber(firstOperand!!)} ${op.symbol}"
        operator = op
        waitingForSecond = true
        justCalculated = false
    }

    /** Finishes any pending sum and returns the digits typed since the last = (null if none). */
    fun equals(): String? {
        val code = passcodeBuffer
        passcodeBuffer = ""
        val first = firstOperand
        val op = operator
        if (first != null && op != null && !waitingForSecond) {
            val current = currentValue()
            val result = calculate(first, current, op)
            expression = "${formatNumber(first)} ${op.symbol} ${formatNumber(current)} ="
            displayValue = result?.let(::toRaw) ?: DIVIDE_BY_ZERO
            firstOperand = null
            operator = null
            waitingForSecond = false
            justCalculated = true
        }
        return code.ifEmpty { null }
    }

    /** C: clears everything, including the passcode digits typed so far. */
    fun clear() {
        displayValue = "0"
        expression = ""
        firstOperand = null
        operator = null
        waitingForSecond = false
        justCalculated = false
        passcodeBuffer = ""
    }

    /** CE: clears only the number being entered. */
    fun clearEntry() {
        displayValue = "0"
    }

    fun backspace() {
        if (displayValue.length > 1 && isNumber(displayValue) && !justCalculated) {
            displayValue = displayValue.dropLast(1)
            if (displayValue == "-") displayValue = "0"
            passcodeBuffer = passcodeBuffer.dropLast(1)
        } else {
            displayValue = "0"
        }
    }

    fun percent() = setResult(currentValue() / 100)

    fun negate() = setResult(-currentValue())

    fun square() = setResult(currentValue() * currentValue())

    /** Returns an error message to show, or null. */
    fun reciprocal(): String? {
        val cur = currentValue()
        if (cur == 0.0) return DIVIDE_BY_ZERO
        setResult(1 / cur)
        return null
    }

    /** Returns an error message to show, or null. */
    fun squareRoot(): String? {
        val cur = currentValue()
        if (cur < 0) return INVALID_INPUT
        setResult(sqrt(cur))
        return null
    }

    fun memoryClear() { memory = 0.0 }
    fun memoryRecall() {
        displayValue = toRaw(memory)
        waitingForSecond = false
    }
    fun memoryAdd() { memory = round(memory + currentValue()) }
    fun memorySubtract() { memory = round(memory - currentValue()) }
    fun memoryStore() { memory = currentValue() }

    private fun setResult(value: Double) {
        displayValue = toRaw(round(value))
    }

    private fun showError(message: String) {
        displayValue = message
        expression = ""
        firstOperand = null
        operator = null
        waitingForSecond = false
        justCalculated = true
    }

    private fun currentValue(): Double = displayValue.toDoubleOrNull() ?: 0.0

    companion object {
        const val MAX_DIGITS = 15
        const val DIVIDE_BY_ZERO = "Cannot divide by 0"
        const val INVALID_INPUT = "Invalid input"

        /** Result of a op b, rounded like the Windows app, or null when dividing by zero. */
        fun calculate(a: Double, b: Double, op: Op): Double? = when (op) {
            Op.ADD -> round(a + b)
            Op.SUBTRACT -> round(a - b)
            Op.MULTIPLY -> round(a * b)
            Op.DIVIDE -> if (b == 0.0) null else round(a / b)
        }

        /** Rounds to 10 decimal places, hiding floating-point noise such as 0.1 + 0.2. */
        fun round(n: Double): Double =
            if (n.isFinite()) BigDecimal(n).setScale(10, RoundingMode.HALF_UP).toDouble() else n

        private fun isNumber(s: String) = s.toDoubleOrNull() != null

        /** A plain number string without exponent or trailing zeros ("3", "0.25"). */
        fun toRaw(n: Double): String {
            if (!n.isFinite()) return n.toString()
            if (n == 0.0) return "0"
            return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString()
        }

        private val symbols = DecimalFormatSymbols(Locale.US)

        /** A finished number, formatted like JavaScript's toLocaleString('en-US'). */
        fun formatNumber(n: Double): String {
            if (!n.isFinite()) return n.toString()
            if (abs(n) > 1e15) return String.format(Locale.US, "%.6e", n)
            return DecimalFormat("#,##0.##########", symbols).format(n)
        }

        /** A number being typed: groups the whole part but keeps the fraction as typed ("1,234.50"). */
        fun formatTyped(raw: String): String {
            val n = raw.toDoubleOrNull() ?: return raw
            if (abs(n) > 1e15) return formatNumber(n)
            val negative = raw.startsWith("-")
            val body = raw.removePrefix("-")
            val whole = body.substringBefore('.')
            val grouped = DecimalFormat("#,##0", symbols).format(whole.toBigInteger())
            val fraction = if ('.' in body) "." + body.substringAfter('.') else ""
            return (if (negative) "-" else "") + grouped + fraction
        }
    }
}

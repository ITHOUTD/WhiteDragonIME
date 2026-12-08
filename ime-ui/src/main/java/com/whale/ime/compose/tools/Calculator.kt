package com.whale.ime.compose.tools

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.*

private val precision = MathContext.DECIMAL128
private val hundred = BigDecimal(100)
private const val maxExpressionLength = 160

internal data class Calculator(
    val expression: String = "",
    val result: String? = null,
    val message: String? = null,
    private val repeat: CalculationStep? = null,
    val degrees: Boolean = true,
    val answer: String? = null,
    val history: List<Pair<String, String>> = emptyList(),
) {
    fun enter(key: Char): Calculator = enter(key.toString())

    fun enter(key: String): Calculator {
        val source = when {
            result == null -> expression
            key in setOf("+", "−", "×", "÷", "%", "^", "!", " mod ") -> result
            else -> ""
        }
        val next = if (key == "." && (source.isEmpty() || source.last() in "+−×÷(")) {
            source + "0."
        } else source + key
        return if (next.length <= maxExpressionLength) copy(expression = next, result = null, message = null, repeat = null)
        else copy(message = "算式过长")
    }

    fun delete(): Calculator = clear().copy(expression = (result ?: expression).dropLast(1))

    fun clear(): Calculator = copy(expression = "", result = null, message = null, repeat = null)

    fun evaluate(): Calculator {
        if (expression.isEmpty()) return this
        return try {
            val resolved = if (result != null && repeat != null) {
                val equation = result + (if (repeat.operator == 'm') " mod " else repeat.operator.toString()) + repeat.right.display()
                Triple(equation, repeat.applyTo(result.toBigDecimal()), repeat)
            } else {
                val evaluation = ExpressionParser(expression, degrees, answer?.toBigDecimal()).parse()
                Triple(expression, evaluation.operand.value, evaluation.lastOperation)
            }
            val output = resolved.second.display()
            copy(expression = resolved.first, result = output, message = null, repeat = resolved.third,
                answer = output, history = (history + (resolved.first to output)).takeLast(20))
        } catch (_: InvalidExpression) {
            copy(message = "请检查算式")
        } catch (_: ArithmeticException) {
            copy(message = "无法计算或结果过大")
        }
    }
}

internal data class CalculationStep(val operator: Char, val right: Operand) {
    fun applyTo(left: BigDecimal): BigDecimal {
        val amount = if (right.percent && operator in "+−") left.multiply(right.value, precision) else right.value
        return when (operator) {
            '+' -> left.add(amount, precision)
            '−' -> left.subtract(amount, precision)
            '×' -> left.multiply(amount, precision)
            '÷' -> left.divide(amount, precision)
            '^' -> power(left, amount)
            'm' -> left.remainder(amount, precision)
            else -> throw InvalidExpression()
        }
    }
}

internal data class Operand(val value: BigDecimal, val percent: Boolean = false) {
    fun display() = if (percent) value.multiply(hundred).display() + "%" else value.display()
}

private fun BigDecimal.display(): String {
    val cleaned = stripTrailingZeros()
    if (cleaned.precision().toLong() + kotlin.math.abs(cleaned.scale().toLong()) > maxExpressionLength) {
        throw ArithmeticException("Result outside display range")
    }
    return cleaned.toPlainString()
}

private data class Evaluation(val operand: Operand, val lastOperation: CalculationStep? = null)
private class InvalidExpression : Exception()

private class ExpressionParser(source: String, private val degrees: Boolean, private val answer: BigDecimal?) {
    private val text = source.replace(" mod ", "~")
    private var index = 0

    fun parse(): Evaluation {
        val value = sum()
        if (index != text.length) throw InvalidExpression()
        return value
    }

    private fun sum() = chain("+-−", ::product)
    private fun product() = chain("×*/÷~", ::factor)

    private fun chain(operators: String, term: () -> Evaluation): Evaluation {
        var left = term()
        while (peek() in operators) {
            val operator = when (val input = text[index++]) {
                '-' -> '−'
                '*' -> '×'
                '/' -> '÷'
                '~' -> 'm'
                else -> input
            }
            val step = CalculationStep(operator, term().operand)
            left = Evaluation(Operand(step.applyTo(left.operand.value)), step)
        }
        return left
    }

    private fun factor(): Evaluation {
        if (consume('+')) return factor()
        if (consume('−') || consume('-')) {
            val operand = factor().operand
            return Evaluation(operand.copy(value = operand.value.negate()))
        }
        val value = if (consume('(')) {
            sum().also { if (!consume(')')) throw InvalidExpression() }
        } else if (peek().isLetter()) {
            val start = index
            while (peek().isLetter()) index++
            val name = text.substring(start, index)
            Evaluation(Operand(when (name) {
                "π" -> PI.toBigDecimal()
                "e" -> E.toBigDecimal()
                "Ans" -> answer ?: throw InvalidExpression()
                else -> function(name)
            }))
        } else {
            val start = index
            while (peek() in '0'..'9' || peek() == '.') index++
            if (consume('E')) {
                consume('+') || consume('-') || consume('−')
                while (peek() in '0'..'9') index++
            }
            val number = text.substring(start, index).replace('−', '-').toBigDecimalOrNull() ?: throw InvalidExpression()
            if (abs(number.scale().toLong()) > 160) throw ArithmeticException()
            Evaluation(Operand(number))
        }
        val postfix = when {
            consume('%') -> Evaluation(Operand(value.operand.value.movePointLeft(2), percent = true))
            consume('!') -> Evaluation(Operand(factorial(value.operand.value)))
            else -> value
        }
        if (!consume('^')) return postfix
        val step = CalculationStep('^', factor().operand)
        return Evaluation(Operand(step.applyTo(postfix.operand.value)), step)
    }

    private fun function(name: String): BigDecimal {
        if (!consume('(')) throw InvalidExpression()
        val left = sum().operand.value
        val right = if (consume(',')) sum().operand.value else null
        if (!consume(')')) throw InvalidExpression()
        if (name in setOf("root", "logb") && right == null) throw InvalidExpression()
        if (name !in setOf("root", "logb") && right != null) throw InvalidExpression()
        val x = left.toDouble()
        val y = right?.toDouble() ?: 0.0
        val angle = if (degrees) Math.toRadians(x) else x
        fun inverse(value: Double) = if (degrees) Math.toDegrees(value) else value
        val value = when (name) {
            "sin" -> sin(angle)
            "cos" -> cos(angle)
            "tan" -> if (abs(cos(angle)) < 1e-14) throw ArithmeticException() else tan(angle)
            "asin" -> inverse(asin(x))
            "acos" -> inverse(acos(x))
            "atan" -> inverse(atan(x))
            "sqrt" -> return left.sqrt(precision)
            "cbrt" -> Math.cbrt(x)
            "root" -> when {
                y == 0.0 -> throw ArithmeticException()
                x < 0 && abs(y % 2.0) == 1.0 -> -(-x).pow(1.0 / y)
                else -> x.pow(1.0 / y)
            }
            "exp" -> exp(x)
            "ln" -> ln(x)
            "log" -> log10(x)
            "logb" -> if (y <= 0.0 || y == 1.0) throw ArithmeticException() else ln(x) / ln(y)
            "abs" -> return left.abs()
            else -> throw InvalidExpression()
        }
        return approximate(value)
    }

    private fun consume(expected: Char): Boolean {
        if (peek() != expected) return false
        index++
        return true
    }

    private fun peek(): Char = text.getOrElse(index) { '\u0000' }
}

private fun factorial(value: BigDecimal): BigDecimal {
    val n = value.intValueExact()
    if (n !in 0..95) throw ArithmeticException()
    return (2..n).fold(BigDecimal.ONE) { total, factor -> total.multiply(BigDecimal(factor)) }
}

private fun power(base: BigDecimal, exponent: BigDecimal): BigDecimal {
    val integral = runCatching { exponent.intValueExact() }.getOrNull()
    if (integral != null && integral in -512..512) return base.pow(integral, precision)
    return approximate(base.toDouble().pow(exponent.toDouble()))
}

private fun approximate(value: Double): BigDecimal {
    if (!value.isFinite()) throw ArithmeticException()
    return value.toBigDecimal().round(MathContext(15))
}

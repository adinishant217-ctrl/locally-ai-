package com.example.bitnetagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArithmeticEvaluatorTest {
    @Test fun evaluatesTheReportedMultiplicationError() {
        assertEquals("Calculator: 9,716", ArithmeticEvaluator.answerFor("What is 347 × 28?"))
    }

    @Test fun supportsAsciiOperatorsAndPrecedence() {
        assertEquals("Calculator: 14", ArithmeticEvaluator.answerFor("calculate 2 + 3 * 4"))
    }

    @Test fun supportsParenthesesAndDivision() {
        assertEquals("Calculator: 2.5", ArithmeticEvaluator.answerFor("(10 + 5) / 6"))
    }

    @Test fun supportsUnaryMinus() {
        assertEquals("Calculator: -12", ArithmeticEvaluator.answerFor("compute -3 * 4"))
    }

    @Test fun doesNotClaimToSolveWordProblems() {
        assertNull(ArithmeticEvaluator.answerFor("I have 5 apples and give 2 away."))
    }

    @Test fun rejectsDivisionByZero() {
        assertNull(ArithmeticEvaluator.answerFor("10 / 0"))
    }

    @Test fun rejectsMalformedExpressions() {
        assertNull(ArithmeticEvaluator.answerFor("calculate 2 + * 4"))
    }
}

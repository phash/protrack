package org.protrack.workflow.expression

import org.springframework.stereotype.Component

/**
 * Hand-written parser for the condition allowlist (concept 5.2). No library, no regular expressions.
 */
@Component
class AllowlistExpressionChecker : ExpressionChecker {

    override fun check(source: String): CheckResult =
        try {
            Parser(source, tokenize(source)).parseExpression()
        } catch (e: Reject) {
            CheckResult.Rejected(e.reason, e.position)
        }

    private class Reject(val reason: RejectionReason, val position: Int) : RuntimeException(null, null, false, false)

    private enum class Kind { TEXT, INT, NAME, DOT, LPAREN, RPAREN, COMMA, OP }

    private class Token(val kind: Kind, val start: Int, val end: Int, val text: String, val value: Any? = null)

    private fun tokenize(src: String): List<Token> {
        val tokens = ArrayList<Token>()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c == ' ' -> i++
                c == '\'' -> {
                    val close = src.indexOf('\'', i + 1)
                    if (close < 0) throw Reject(RejectionReason.SYNTAX, i)
                    tokens += Token(Kind.TEXT, i, close + 1, src.substring(i, close + 1), src.substring(i + 1, close))
                    i = close + 1
                }
                c.isAsciiDigit() || (c == '-' && i + 1 < src.length && src[i + 1].isAsciiDigit()) -> {
                    var j = i + 1
                    while (j < src.length && src[j].isAsciiDigit()) j++
                    tokens += Token(Kind.INT, i, j, src.substring(i, j), src.substring(i, j).toLong())
                    i = j
                }
                c.isNameStart() -> {
                    var j = i + 1
                    while (j < src.length && src[j].isNamePart()) j++
                    tokens += Token(Kind.NAME, i, j, src.substring(i, j))
                    i = j
                }
                c == '.' -> { tokens += Token(Kind.DOT, i, i + 1, "."); i++ }
                c == '(' -> { tokens += Token(Kind.LPAREN, i, i + 1, "("); i++ }
                c == ')' -> { tokens += Token(Kind.RPAREN, i, i + 1, ")"); i++ }
                c == ',' -> { tokens += Token(Kind.COMMA, i, i + 1, ","); i++ }
                c == '=' || c == '!' || c == '<' || c == '>' -> {
                    val two = i + 1 < src.length && src[i + 1] == '='
                    val op = when (c) {
                        '=' -> if (two) Op.EQ else throw Reject(RejectionReason.SYNTAX, i)
                        '!' -> if (two) Op.NE else throw Reject(RejectionReason.SYNTAX, i)
                        '<' -> if (two) Op.LE else Op.LT
                        else -> if (two) Op.GE else Op.GT
                    }
                    val end = if (two) i + 2 else i + 1
                    tokens += Token(Kind.OP, i, end, src.substring(i, end), op)
                    i = end
                }
                else -> throw Reject(RejectionReason.SYNTAX, i)
            }
        }
        return tokens
    }

    private class Parser(private val src: String, private val tokens: List<Token>) {
        private var pos = 0

        private fun peek(offset: Int = 0): Token? = tokens.getOrNull(pos + offset)
        private fun here(): Int = peek()?.start ?: src.length
        private fun syntax(at: Int = here()): Nothing = throw Reject(RejectionReason.SYNTAX, at)

        fun parseExpression(): CheckResult {
            val first = peek() ?: syntax()
            val expr = if (first.kind == Kind.NAME && first.text == "hasRole") parseRoleCheck() else parseComparison()
            if (peek() != null) syntax()
            return CheckResult.Accepted(expr)
        }

        private fun parseRoleCheck(): Expr {
            pos++
            expect(Kind.LPAREN)
            val text = peek()?.takeIf { it.kind == Kind.TEXT } ?: syntax()
            pos++
            expect(Kind.RPAREN)
            return Expr.RoleCheck(text.value as String)
        }

        private fun parseComparison(): Expr {
            val left = parseOperand()
            val op = peek()?.takeIf { it.kind == Kind.OP } ?: syntax()
            pos++
            val right = parseOperand()
            return Expr.Comparison(left, op.value as Op, right)
        }

        private fun parseOperand(): Operand {
            val t = peek() ?: syntax()
            pos++
            return when (t.kind) {
                Kind.TEXT, Kind.INT -> Operand.Literal(t.value)
                Kind.NAME -> when (t.text) {
                    "true" -> Operand.Literal(true)
                    "false" -> Operand.Literal(false)
                    "null" -> Operand.Literal(null)
                    "field" -> {
                        expect(Kind.DOT)
                        val name = peek()?.takeIf { it.kind == Kind.NAME } ?: syntax()
                        pos++
                        Operand.Field(name.text)
                    }
                    "now" -> { expect(Kind.LPAREN); expect(Kind.RPAREN); Operand.DateFunction(DateFn.NOW, emptyList()) }
                    "today" -> { expect(Kind.LPAREN); expect(Kind.RPAREN); Operand.DateFunction(DateFn.TODAY, emptyList()) }
                    "daysBetween" -> {
                        expect(Kind.LPAREN)
                        val a = parseOperand()
                        expect(Kind.COMMA)
                        val b = parseOperand()
                        expect(Kind.RPAREN)
                        Operand.DateFunction(DateFn.DAYS_BETWEEN, listOf(a, b))
                    }
                    else -> syntax(t.start)
                }
                else -> syntax(t.start)
            }
        }

        private fun expect(kind: Kind) {
            if (peek()?.kind != kind) syntax()
            pos++
        }
    }

    private companion object {
        fun Char.isAsciiDigit() = this in '0'..'9'
        fun Char.isNameStart() = this in 'a'..'z' || this in 'A'..'Z' || this == '_'
        fun Char.isNamePart() = isNameStart() || isAsciiDigit()
    }
}

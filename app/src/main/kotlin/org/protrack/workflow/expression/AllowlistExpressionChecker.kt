package org.protrack.workflow.expression

import org.springframework.stereotype.Component

/**
 * Hand-written parser for the condition allowlist (concept 5.2). No library, no regular expressions.
 *
 * Three phases, the first violation determines the result:
 * 1. whole input (empty, length, character range, template delimiters),
 * 2. tokenizing left to right (illegal characters, index access, arithmetic, logical operators),
 * 3. grammar (method calls, property navigation, functions, arguments, trailing input, syntax).
 */
@Component
class AllowlistExpressionChecker : ExpressionChecker {
    override fun check(source: String): CheckResult =
        try {
            checkWholeInput(source)
            Parser(source, tokenize(source)).parseExpression()
        } catch (e: Reject) {
            CheckResult.Rejected(e.reason, e.position)
        }

    private class Reject(
        val reason: RejectionReason,
        val position: Int,
    ) : RuntimeException(null, null, false, false)

    // Phase 1 -----------------------------------------------------------------------------------

    private fun checkWholeInput(src: String) {
        if (src.all { it == ' ' }) throw Reject(RejectionReason.EMPTY, 0)
        if (src.length > MAX_LENGTH) throw Reject(RejectionReason.TOO_LONG, MAX_LENGTH)
        for (i in src.indices) {
            if (src[i] < ' ' || src[i] > '~') throw Reject(RejectionReason.ILLEGAL_CHARACTER, i)
        }
        for (i in 0 until src.length - 1) {
            if ((src[i] == '$' || src[i] == '#') && src[i + 1] == '{') throw Reject(RejectionReason.TEMPLATE_DELIMITER, i)
        }
    }

    // Phase 2 -----------------------------------------------------------------------------------

    private enum class Kind { TEXT, INT, NAME, DOT, LPAREN, RPAREN, COMMA, OP }

    private class Token(
        val kind: Kind,
        val start: Int,
        val end: Int,
        val text: String,
        val value: Any? = null,
    ) {
        val isOperandEnd: Boolean get() = kind == Kind.TEXT || kind == Kind.INT || kind == Kind.NAME || kind == Kind.RPAREN
    }

    private fun tokenize(src: String): List<Token> {
        val tokens = ArrayList<Token>()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            val next = src.getOrNull(i + 1)
            when {
                c == ' ' -> {
                    i++
                }

                c == '\'' -> {
                    val close = src.indexOf('\'', i + 1)
                    if (close < 0) throw Reject(RejectionReason.SYNTAX, i)
                    for (j in i + 1 until close) {
                        if (src[j] == '\\') throw Reject(RejectionReason.ILLEGAL_CHARACTER, j)
                        if (src[j] == '[' || src[j] == ']') throw Reject(RejectionReason.INDEX_ACCESS, j)
                    }
                    tokens += Token(Kind.TEXT, i, close + 1, src.substring(i, close + 1), src.substring(i + 1, close))
                    i = close + 1
                }

                c in ILLEGAL_OUTSIDE_TEXT -> {
                    throw Reject(RejectionReason.ILLEGAL_CHARACTER, i)
                }

                c == '[' || c == ']' -> {
                    throw Reject(RejectionReason.INDEX_ACCESS, i)
                }

                c == '+' || c == '*' || c == '/' || c == '%' -> {
                    throw Reject(RejectionReason.ARITHMETIC, i)
                }

                c == '-' -> {
                    val afterOperand = tokens.lastOrNull()?.isOperandEnd == true
                    if (next == null || !next.isAsciiDigit() || afterOperand) throw Reject(RejectionReason.ARITHMETIC, i)
                    i = readInt(src, i, i + 1, tokens)
                }

                c.isAsciiDigit() -> {
                    i = readInt(src, i, i, tokens)
                }

                c == '&' || c == '|' -> {
                    throw Reject(RejectionReason.LOGICAL_OPERATOR, i)
                }

                c == '!' && next != '=' -> {
                    throw Reject(RejectionReason.LOGICAL_OPERATOR, i)
                }

                c.isNameStart() -> {
                    var j = i + 1
                    while (j < src.length && src[j].isNamePart()) j++
                    val word = src.substring(i, j)
                    val afterDot = i > 0 && src[i - 1] == '.'
                    if (word in LOGICAL_WORDS && !afterDot) throw Reject(RejectionReason.LOGICAL_OPERATOR, i)
                    tokens += Token(Kind.NAME, i, j, word)
                    i = j
                }

                c == '.' -> {
                    tokens += Token(Kind.DOT, i, i + 1, ".")
                    i++
                }

                c == '(' -> {
                    tokens += Token(Kind.LPAREN, i, i + 1, "(")
                    i++
                }

                c == ')' -> {
                    tokens += Token(Kind.RPAREN, i, i + 1, ")")
                    i++
                }

                c == ',' -> {
                    tokens += Token(Kind.COMMA, i, i + 1, ",")
                    i++
                }

                c == '=' || c == '!' || c == '<' || c == '>' -> {
                    val two = next == '='
                    val op =
                        when (c) {
                            '=' -> if (two) Op.EQ else throw Reject(RejectionReason.SYNTAX, i)
                            '!' -> Op.NE
                            '<' -> if (two) Op.LE else Op.LT
                            else -> if (two) Op.GE else Op.GT
                        }
                    val end = if (two) i + 2 else i + 1
                    tokens += Token(Kind.OP, i, end, src.substring(i, end), op)
                    i = end
                }

                else -> {
                    throw Reject(RejectionReason.ILLEGAL_CHARACTER, i)
                }
            }
        }
        return tokens
    }

    /** Reads an integer starting at [start] (sign included) whose digits begin at [digitsStart]. */
    private fun readInt(
        src: String,
        start: Int,
        digitsStart: Int,
        tokens: MutableList<Token>,
    ): Int {
        var j = digitsStart
        while (j < src.length && src[j].isAsciiDigit()) j++
        if (j - digitsStart > MAX_DIGITS) throw Reject(RejectionReason.SYNTAX, digitsStart)
        val text = src.substring(start, j)
        tokens += Token(Kind.INT, start, j, text, text.toLong())
        return j
    }

    // Phase 3 -----------------------------------------------------------------------------------

    private class Parser(
        private val src: String,
        private val tokens: List<Token>,
    ) {
        private var pos = 0

        private fun peek(offset: Int = 0): Token? = tokens.getOrNull(pos + offset)

        private fun here(): Int = peek()?.start ?: src.length

        private fun reject(
            reason: RejectionReason,
            at: Int,
        ): Nothing = throw Reject(reason, at)

        private fun syntax(at: Int = here()): Nothing = reject(RejectionReason.SYNTAX, at)

        fun parseExpression(): CheckResult {
            val first = peek() ?: syntax()
            val expr =
                if (first.kind == Kind.NAME && first.text == "hasRole" && peek(1)?.kind == Kind.LPAREN) {
                    parseRoleCheck()
                } else {
                    parseComparison()
                }
            peek()?.let { reject(RejectionReason.TRAILING_INPUT, it.start) }
            return CheckResult.Accepted(expr)
        }

        private fun parseRoleCheck(): Expr {
            val name = openCall()
            val text = peek()
            if (text?.kind != Kind.TEXT || peek(1)?.kind != Kind.RPAREN) reject(RejectionReason.WRONG_ARGUMENTS, name.start)
            pos += 2
            return Expr.RoleCheck(text!!.value as String)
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
            val operand =
                when (t.kind) {
                    Kind.TEXT, Kind.INT -> {
                        pos++
                        Operand.Literal(t.value)
                    }

                    Kind.NAME -> {
                        parseNameOperand(t)
                    }

                    else -> {
                        syntax(t.start)
                    }
                }
            rejectMemberAccess()
            return operand
        }

        private fun parseNameOperand(t: Token): Operand {
            if (peek(1)?.kind == Kind.LPAREN) return parseFunction(t)
            when (t.text) {
                "true" -> {
                    pos++
                    return Operand.Literal(true)
                }

                "false" -> {
                    pos++
                    return Operand.Literal(false)
                }

                "null" -> {
                    pos++
                    return Operand.Literal(null)
                }

                "field" -> {
                    if (peek(1)?.kind == Kind.DOT) return parseField(t)
                }
            }
            if (peek(1)?.kind == Kind.DOT) {
                pos++
                rejectMemberAccess()
            }
            syntax(t.start) // free name
        }

        private fun parseField(word: Token): Operand {
            val dot = peek(1)!!
            if (dot.start != word.end) syntax(word.end)
            pos += 2
            val name = peek() ?: syntax()
            if (name.kind != Kind.NAME) syntax(name.start)
            if (name.start != dot.end) syntax(dot.end)
            if (!isFieldName(name.text)) syntax(name.start)
            pos++
            return Operand.Field(name.text)
        }

        private fun parseFunction(name: Token): Operand {
            val fn =
                when (name.text) {
                    "now" -> {
                        DateFn.NOW
                    }

                    "today" -> {
                        DateFn.TODAY
                    }

                    "daysBetween" -> {
                        DateFn.DAYS_BETWEEN
                    }

                    "hasRole" -> {
                        if (peek(1)!!.start != name.end) syntax(name.end)
                        syntax(name.start) // hasRole(...) as an operand
                    }

                    else -> {
                        reject(RejectionReason.UNKNOWN_FUNCTION, name.start)
                    }
                }
            openCall()
            if (fn != DateFn.DAYS_BETWEEN) {
                if (peek()?.kind != Kind.RPAREN) reject(RejectionReason.WRONG_ARGUMENTS, name.start)
                pos++
                return Operand.DateFunction(fn, emptyList())
            }
            val args = ArrayList<Operand>()
            if (peek()?.kind != Kind.RPAREN) {
                while (true) {
                    args += parseOperand()
                    val sep = peek() ?: syntax()
                    if (sep.kind == Kind.RPAREN) break
                    if (sep.kind != Kind.COMMA) syntax(sep.start)
                    pos++
                }
            }
            pos++ // closing parenthesis
            if (args.size != 2) reject(RejectionReason.WRONG_ARGUMENTS, name.start)
            return Operand.DateFunction(fn, args)
        }

        /** Consumes `name(`; no whitespace allowed between the name and the parenthesis. Returns the name token. */
        private fun openCall(): Token {
            val name = peek()!!
            val paren = peek(1)!!
            if (paren.start != name.end) syntax(name.end)
            pos += 2
            return name
        }

        /** After a complete operand (or a non-`field` name): `.` or `(` is navigation or a method call. */
        private fun rejectMemberAccess() {
            val t = peek() ?: return
            when (t.kind) {
                Kind.LPAREN -> {
                    reject(RejectionReason.METHOD_CALL, t.start)
                }

                Kind.DOT -> {
                    val call = peek(1)?.kind == Kind.NAME && peek(2)?.kind == Kind.LPAREN
                    reject(if (call) RejectionReason.METHOD_CALL else RejectionReason.PROPERTY_NAVIGATION, t.start)
                }

                else -> {
                    Unit
                }
            }
        }

        private fun isFieldName(s: String): Boolean {
            if (s.isEmpty() || s.length > MAX_FIELD_NAME || s[0] !in 'a'..'z') return false
            return s.all { it in 'a'..'z' || it.isAsciiDigit() || it == '_' }
        }
    }

    private companion object {
        const val MAX_LENGTH = 500
        const val MAX_DIGITS = 18
        const val MAX_FIELD_NAME = 64
        val ILLEGAL_OUTSIDE_TEXT = setOf('\\', '"', ';', ':', '?', '@', '`', '~', '^', '$', '#', '{', '}')
        val LOGICAL_WORDS = setOf("and", "or", "not")

        fun Char.isAsciiDigit() = this in '0'..'9'

        fun Char.isNameStart() = this in 'a'..'z' || this in 'A'..'Z' || this == '_'

        fun Char.isNamePart() = isNameStart() || isAsciiDigit()
    }
}

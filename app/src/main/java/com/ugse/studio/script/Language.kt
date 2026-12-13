package com.ugse.studio.script

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * UGSE Script: a small, fully implemented Kotlin-like scripting language.
 *
 * This file contains the tokenizer, parser and AST. The evaluator lives in
 * Interpreter.kt, the host API in Builtins.kt. The supported grammar is
 * documented in docs/SCRIPTING.md and exercised by unit tests; anything not
 * documented is rejected by the parser with a line/column diagnostic rather
 * than silently ignored.
 */

// ---------------------------------------------------------------------------
// Diagnostics
// ---------------------------------------------------------------------------

enum class DiagnosticSeverity { Error, Warning, Info }

data class Diagnostic(
    val severity: DiagnosticSeverity,
    val message: String,
    val line: Int,
    val column: Int,
    val length: Int = 1
) {
    override fun toString(): String = "${severity.name.lowercase()}: $message ($line:$column)"
}

class ScriptError(
    message: String,
    val line: Int,
    val column: Int
) : Exception(message)

// ---------------------------------------------------------------------------
// Tokens
// ---------------------------------------------------------------------------

enum class Tok(val text: String) {
    EOF("end of file"),
    Ident("identifier"),
    Number("number"),
    String("string"),

    LParen("("), RParen(")"), LBrace("{"), RBrace("}"), LBracket("["), RBracket("]"),
    Comma(","), Dot("."), Colon(":"), Semicolon(";"),

    Plus("+"), Minus("-"), Star("*"), Slash("/"), Percent("%"),
    Assign("="), PlusAssign("+="), MinusAssign("-="), StarAssign("*="), SlashAssign("/="),
    Eq("=="), Neq("!="), Lt("<"), Lte("<="), Gt(">"), Gte(">="),
    And("&&"), Or("||"), Not("!"), Question("?"), Arrow("->"), Range(".."),

    Var("var"), Val("val"), Fun("fun"), If("if"), Else("else"), While("while"), For("for"),
    In("in"), Return("return"), Break("break"), Continue("continue"), True("true"), False("false"),
    Null("null"), And2("and"), Or2("or"), Not2("not"), This("this"), Step("step")
}

data class Token(
    val kind: Tok,
    val text: String,
    val line: Int,
    val column: Int,
    val numberValue: Double = 0.0
) {
    override fun toString() = "${kind.name}('$text')@$line:$column"
}

class Lexer(private val src: String) {
    private var pos = 0
    private var line = 1
    private var col = 1
    val tokens = ArrayList<Token>()
    val diagnostics = ArrayList<Diagnostic>()

    private val keywords = mapOf(
        "var" to Tok.Var, "val" to Tok.Val, "fun" to Tok.Fun, "if" to Tok.If, "else" to Tok.Else,
        "while" to Tok.While, "for" to Tok.For, "in" to Tok.In, "return" to Tok.Return,
        "break" to Tok.Break, "continue" to Tok.Continue, "true" to Tok.True, "false" to Tok.False,
        "null" to Tok.Null, "and" to Tok.And2, "or" to Tok.Or2, "not" to Tok.Not2,
        "this" to Tok.This, "step" to Tok.Step
    )

    fun tokenize(): List<Token> {
        while (pos < src.length) {
            val c = src[pos]
            when {
                c == '\n' -> { newline() }
                c == ' ' || c == '\t' || c == '\r' -> advance()
                c == '/' && peek(1) == '/' -> {
                    while (pos < src.length && src[pos] != '\n') advance()
                }
                c == '/' && peek(1) == '*' -> {
                    advance(); advance()
                    while (pos < src.length && !(src[pos] == '*' && peek(1) == '/')) {
                        if (src[pos] == '\n') newline() else advance()
                    }
                    if (pos < src.length) { advance(); advance() }
                    else diagnostics.add(Diagnostic(DiagnosticSeverity.Error, "Unterminated block comment", line, col))
                }
                c.isDigit() -> number()
                c == '"' -> string()
                c.isLetter() || c == '_' -> identifier()
                else -> operatorOrPunct()
            }
        }
        tokens.add(Token(Tok.EOF, "", line, col))
        return tokens
    }

    private fun peek(offset: Int): Char? = if (pos + offset < src.length) src[pos + offset] else null

    private fun advance() {
        pos++
        col++
    }

    private fun newline() {
        pos++
        line++
        col = 1
    }

    private fun number() {
        val startLine = line
        val startCol = col
        val sb = StringBuilder()
        while (pos < src.length && (src[pos].isDigit() || src[pos] == '_')) {
            if (src[pos] != '_') sb.append(src[pos])
            advance()
        }
        if (pos < src.length && src[pos] == '.' && peek(1)?.isDigit() == true) {
            sb.append('.')
            advance()
            while (pos < src.length && src[pos].isDigit()) { sb.append(src[pos]); advance() }
        }
        tokens.add(Token(Tok.Number, sb.toString(), startLine, startCol, sb.toString().toDoubleOrNull() ?: 0.0))
    }

    private fun string() {
        val startLine = line
        val startCol = col
        advance() // opening quote
        val sb = StringBuilder()
        while (pos < src.length && src[pos] != '"') {
            if (src[pos] == '\\' && pos + 1 < src.length) {
                advance()
                when (val e = src[pos]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'u' -> {
                        if (pos + 4 < src.length) {
                            val hex = src.substring(pos + 1, pos + 5)
                            hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            repeat(4) { advance() }
                        }
                    }
                    else -> sb.append('\\').append(e)
                }
                advance()
            } else {
                if (src[pos] == '\n') { newline() } else advance()
                sb.append(src[pos - 1])
            }
        }
        if (pos >= src.length) {
            diagnostics.add(Diagnostic(DiagnosticSeverity.Error, "Unterminated string literal", startLine, startCol))
        } else {
            advance() // closing quote
        }
        tokens.add(Token(Tok.String, sb.toString(), startLine, startCol))
    }

    private fun identifier() {
        val startLine = line
        val startCol = col
        val sb = StringBuilder()
        while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) {
            sb.append(src[pos]); advance()
        }
        val text = sb.toString()
        val kind = keywords[text] ?: Tok.Ident
        tokens.add(Token(kind, text, startLine, startCol))
    }

    private fun operatorOrPunct() {
        val startLine = line
        val startCol = col
        fun two(a: Char, b: Char, kind: Tok): Boolean {
            if (peek(0) == a && peek(1) == b) {
                advance(); advance()
                tokens.add(Token(kind, "" + a + b, startLine, startCol))
                return true
            }
            return false
        }
        if (two('=', '=', Tok.Eq)) return
        if (two('!', '=', Tok.Neq)) return
        if (two('<', '=', Tok.Lte)) return
        if (two('>', '=', Tok.Gte)) return
        if (two('&', '&', Tok.And)) return
        if (two('|', '|', Tok.Or)) return
        if (two('+', '=', Tok.PlusAssign)) return
        if (two('-', '=', Tok.MinusAssign)) return
        if (two('*', '=', Tok.StarAssign)) return
        if (two('/', '=', Tok.SlashAssign)) return
        if (two('-', '>', Tok.Arrow)) return
        if (two('.', '.', Tok.Range)) return

        val c = src[pos]
        val kind = when (c) {
            '(' -> Tok.LParen; ')' -> Tok.RParen
            '{' -> Tok.LBrace; '}' -> Tok.RBrace
            '[' -> Tok.LBracket; ']' -> Tok.RBracket
            ',' -> Tok.Comma; '.' -> Tok.Dot; ':' -> Tok.Colon; ';' -> Tok.Semicolon
            '+' -> Tok.Plus; '-' -> Tok.Minus; '*' -> Tok.Star; '/' -> Tok.Slash; '%' -> Tok.Percent
            '=' -> Tok.Assign; '<' -> Tok.Lt; '>' -> Tok.Gt; '!' -> Tok.Not; '?' -> Tok.Question
            else -> {
                diagnostics.add(Diagnostic(DiagnosticSeverity.Error, "Unexpected character '$c'", line, col))
                advance()
                return
            }
        }
        advance()
        tokens.add(Token(kind, c.toString(), startLine, startCol))
    }
}

// ---------------------------------------------------------------------------
// AST
// ---------------------------------------------------------------------------

sealed class Expr {
    abstract val line: Int
    abstract val column: Int

    data class NumLit(val value: Double, override val line: Int, override val column: Int) : Expr()
    data class StrLit(val value: String, override val line: Int, override val column: Int) : Expr()
    data class BoolLit(val value: Boolean, override val line: Int, override val column: Int) : Expr()
    data class NullLit(override val line: Int, override val column: Int) : Expr()
    data class Ident(val name: String, override val line: Int, override val column: Int) : Expr()
    data class Member(val target: Expr, val name: String, override val line: Int, override val column: Int) : Expr()
    data class Index(val target: Expr, val index: Expr, override val line: Int, override val column: Int) : Expr()
    data class Call(
        val callee: Expr,
        val args: List<Expr>,
        override val line: Int,
        override val column: Int
    ) : Expr()
    data class Unary(val op: Tok, val operand: Expr, override val line: Int, override val column: Int) : Expr()
    data class Binary(
        val op: Tok,
        val left: Expr,
        val right: Expr,
        override val line: Int,
        override val column: Int
    ) : Expr()
    data class Ternary(
        val condition: Expr,
        val a: Expr,
        val b: Expr,
        override val line: Int,
        override val column: Int
    ) : Expr()
    /** `a..b` or `a..b step c` - used by `for (i in 1..10)`. */
    /** `[1, 2, 3]` list literal. */
    data class ListLit(
        val items: List<Expr>,
        override val line: Int,
        override val column: Int
    ) : Expr()
    data class RangeExpr(
        val from: Expr,
        val to: Expr,
        val step: Expr?,
        override val line: Int,
        override val column: Int
    ) : Expr()
}

sealed class Stmt {
    abstract val line: Int
    abstract val column: Int

    data class VarDecl(
        val name: String,
        val value: Expr?,
        override val line: Int,
        override val column: Int
    ) : Stmt()
    data class Assign(
        val target: Expr,
        val op: Tok,
        val value: Expr,
        override val line: Int,
        override val column: Int,
        /**
         * True when the assignment came from a top-level/function *statement*,
         * where the language treats `obj.prop = v` as a `set()` call so any
         * property (including user state) is assignable. Assignments inside
         * expressions keep strict built-in property semantics.
         */
        val lastPosition: Boolean = false
    ) : Stmt()
    data class ExprStmt(val expr: Expr, override val line: Int, override val column: Int) : Stmt()
    data class If(
        val condition: Expr,
        val thenBranch: Stmt,
        val elseBranch: Stmt?,
        override val line: Int,
        override val column: Int
    ) : Stmt()
    data class While(val condition: Expr, val body: Stmt, override val line: Int, override val column: Int) : Stmt()
    data class ForEach(
        val name: String,
        val iterable: Expr,
        val body: Stmt,
        override val line: Int,
        override val column: Int
    ) : Stmt()
    data class Return(val value: Expr?, override val line: Int, override val column: Int) : Stmt()
    data class Break(override val line: Int, override val column: Int) : Stmt()
    data class Continue(override val line: Int, override val column: Int) : Stmt()
    data class Block(val statements: List<Stmt>, override val line: Int, override val column: Int) : Stmt()
}

data class Param(val name: String, val defaultValue: Expr?, val typeHint: String?, val hasType: Boolean)

data class FunctionDecl(
    val name: String,
    val params: List<Param>,
    val body: Stmt.Block,
    val line: Int,
    val column: Int
)

class Program(
    val functions: List<FunctionDecl>,
    /** Top-level statements; run once when the script instance starts. */
    val statements: List<Stmt>,
    val diagnostics: List<Diagnostic>,
    /** Tokens kept for editor tooling (highlighting, completion, hover). */
    val tokens: List<Token> = emptyList()
) {
    val hasErrors: Boolean get() = diagnostics.any { it.severity == DiagnosticSeverity.Error }
}

// ---------------------------------------------------------------------------
// Parser
// ---------------------------------------------------------------------------

class Parser(private val tokens: List<Token>) {
    private var current = 0
    private val functions = ArrayList<FunctionDecl>()
    private val statements = ArrayList<Stmt>()
    private val diagnostics = ArrayList<Diagnostic>()

    fun parse(): Program {
        var lastIndex = -1
        while (!check(Tok.EOF)) {
            // A parser must always make progress: if a statement could not be
            // parsed and recovery stopped on the same token, skip it. Without
            // this a malformed file could loop forever.
            if (current == lastIndex) {
                advance()
                continue
            }
            lastIndex = current
            try {
                if (check(Tok.Fun)) {
                    functions.add(parseFunction())
                } else {
                    statements.add(parseStatement())
                }
            } catch (e: ScriptError) {
                diagnostics.add(Diagnostic(DiagnosticSeverity.Error, e.message ?: "Syntax error", e.line, e.column))
                if (diagnostics.count { it.severity == DiagnosticSeverity.Error } > MAX_ERRORS) {
                    diagnostics.add(Diagnostic(DiagnosticSeverity.Error,
                        "Too many syntax errors - stopping at line ${e.line}", e.line, e.column))
                    break
                }
                synchronize()
            }
        }
        return Program(functions, statements, diagnostics)
    }

    companion object {
        const val MAX_ERRORS = 64
    }

    // ---- statements -------------------------------------------------------

    private fun parseFunction(): FunctionDecl {
        val kw = advance() // fun
        val nameToken = consume(Tok.Ident, "Expected a function name")
        consume(Tok.LParen, "Expected '(' after function name")
        val params = ArrayList<Param>()
        if (!check(Tok.RParen)) {
            do {
                val p = consume(Tok.Ident, "Expected a parameter name")
                var hasType = false
                var typeHint: String? = null
                if (check(Tok.Colon)) {
                    advance()
                    hasType = true
                    typeHint = if (check(Tok.Ident)) advance().text else null
                }
                var default: Expr? = null
                if (check(Tok.Assign)) {
                    advance()
                    default = parseExpression()
                }
                params.add(Param(p.text, default, typeHint, hasType))
            } while (match(Tok.Comma))
        }
        consume(Tok.RParen, "Expected ')' after parameters")
        // Optional return type annotation.
        if (check(Tok.Colon)) {
            advance()
            if (check(Tok.Ident)) advance()
        }
        val body = parseBlock()
        return FunctionDecl(nameToken.text, params, body, kw.line, kw.column)
    }

    private fun parseStatement(): Stmt {
        return when {
            check(Tok.LBrace) -> parseBlock()
            check(Tok.Var) || check(Tok.Val) -> parseVarDecl()
            check(Tok.If) -> parseIf()
            check(Tok.While) -> parseWhile()
            check(Tok.For) -> parseFor()
            check(Tok.Return) -> {
                val t = advance()
                val value = if (check(Tok.RBrace) || check(Tok.EOF) || check(Tok.Semicolon)) null else parseExpression()
                match(Tok.Semicolon)
                Stmt.Return(value, t.line, t.column)
            }
            check(Tok.Break) -> { val t = advance(); match(Tok.Semicolon); Stmt.Break(t.line, t.column) }
            check(Tok.Continue) -> { val t = advance(); match(Tok.Semicolon); Stmt.Continue(t.line, t.column) }
            check(Tok.Semicolon) -> { advance(); parseStatement() }
            else -> parseExpressionOrAssign()
        }
    }

    private fun parseBlock(): Stmt.Block {
        val open = consume(Tok.LBrace, "Expected '{'")
        val list = ArrayList<Stmt>()
        while (!check(Tok.RBrace) && !check(Tok.EOF)) {
            list.add(parseStatement())
        }
        consume(Tok.RBrace, "Expected '}'")
        return Stmt.Block(list, open.line, open.column)
    }

    private fun parseVarDecl(): Stmt {
        val kw = advance()
        val name = consume(Tok.Ident, "Expected a variable name")
        // Optional type annotation: `var x: Int = 0`
        if (check(Tok.Colon)) {
            advance()
            if (check(Tok.Ident)) advance()
        }
        var value: Expr? = null
        if (match(Tok.Assign)) value = parseExpression()
        match(Tok.Semicolon)
        return Stmt.VarDecl(name.text, value, kw.line, kw.column)
    }

    private fun parseIf(): Stmt {
        val kw = advance()
        consume(Tok.LParen, "Expected '(' after if")
        val cond = parseExpression()
        consume(Tok.RParen, "Expected ')' after condition")
        val thenBranch = parseStatement()
        var elseBranch: Stmt? = null
        if (match(Tok.Else)) {
            elseBranch = parseStatement()
        }
        return Stmt.If(cond, thenBranch, elseBranch, kw.line, kw.column)
    }

    private fun parseWhile(): Stmt {
        val kw = advance()
        consume(Tok.LParen, "Expected '(' after while")
        val cond = parseExpression()
        consume(Tok.RParen, "Expected ')' after condition")
        val body = parseStatement()
        return Stmt.While(cond, body, kw.line, kw.column)
    }

    private fun parseFor(): Stmt {
        val kw = advance()
        consume(Tok.LParen, "Expected '(' after for")
        val name = consume(Tok.Ident, "Expected a loop variable")
        consume(Tok.In, "Expected 'in' in for loop")
        val iterable = parseExpression()
        consume(Tok.RParen, "Expected ')' after for loop header")
        val body = parseStatement()
        return Stmt.ForEach(name.text, iterable, body, kw.line, kw.column)
    }

    /**
     * An ambiguous expression/assignment position. `x < 5` is a comparison while
     * `x = 5` starts an assignment: the first token is always a primary/prefix,
     * so we parse one unary operand and only fall back to a binary chain when the
     * next token cannot start an assignment.
     */
    private fun parseExpressionOrAssign(): Stmt {
        val start = peek()
        val left = parseUnary()
        if (check(Tok.Assign) || check(Tok.PlusAssign) || check(Tok.MinusAssign) ||
            check(Tok.StarAssign) || check(Tok.SlashAssign)
        ) {
            val op = advance()
            val value = parseExpression()
            match(Tok.Semicolon)
            if (left !is Expr.Ident && left !is Expr.Member && left !is Expr.Index) {
                throw ScriptError("Invalid assignment target", op.line, op.column)
            }
            return Stmt.Assign(left, op.kind, value, op.line, op.column, lastPosition = true)
        }
        val expr = parseBinaryFrom(left)
        match(Tok.Semicolon)
        return Stmt.ExprStmt(expr, start.line, start.column)
    }

    /** Continues a binary/ternary chain that started with an already-parsed [left]. */
    private fun parseBinaryFrom(left: Expr): Expr {
        var expr = left
        while (true) {
            expr = when {
                check(Tok.Star) || check(Tok.Slash) || check(Tok.Percent) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseUnary(), op.line, op.column)
                }
                check(Tok.Plus) || check(Tok.Minus) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseFactor(), op.line, op.column)
                }
                check(Tok.Range) -> {
                    val op = advance()
                    val to = parseTerm()
                    var step: Expr? = null
                    if (match(Tok.Step)) step = parseTerm()
                    Expr.RangeExpr(expr, to, step, op.line, op.column)
                }
                check(Tok.Lt) || check(Tok.Lte) || check(Tok.Gt) || check(Tok.Gte) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseRange(), op.line, op.column)
                }
                check(Tok.Eq) || check(Tok.Neq) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseComparison(), op.line, op.column)
                }
                check(Tok.And) || check(Tok.And2) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseEquality(), op.line, op.column)
                }
                check(Tok.Or) || check(Tok.Or2) -> {
                    val op = advance()
                    Expr.Binary(op.kind, expr, parseAnd(), op.line, op.column)
                }
                check(Tok.Question) -> {
                    val op = advance()
                    val a = parseExpression()
                    consume(Tok.Colon, "Expected ':' in conditional expression")
                    val b = parseExpression()
                    Expr.Ternary(expr, a, b, op.line, op.column)
                }
                else -> return expr
            }
        }
    }

    private fun parseExpressionStatement(): Stmt {
        val expr = parseExpression()
        if (check(Tok.Assign) || check(Tok.PlusAssign) || check(Tok.MinusAssign) ||
            check(Tok.StarAssign) || check(Tok.SlashAssign)
        ) {
            val op = advance()
            val value = parseExpression()
            match(Tok.Semicolon)
            val target = expr
            if (target !is Expr.Ident && target !is Expr.Member && target !is Expr.Index) {
                throw ScriptError("Invalid assignment target", op.line, op.column)
            }
            return Stmt.Assign(target, op.kind, value, op.line, op.column, lastPosition = true)
        }
        match(Tok.Semicolon)
        return Stmt.ExprStmt(expr, expr.line, expr.column)
    }

    // ---- expressions ------------------------------------------------------

    fun parseExpression(): Expr = parseOr()

    private fun parseOr(): Expr {
        var expr = parseAnd()
        while (check(Tok.Or) || check(Tok.Or2)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseAnd(), op.line, op.column)
        }
        return expr
    }

    private fun parseAnd(): Expr {
        var expr = parseEquality()
        while (check(Tok.And) || check(Tok.And2)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseEquality(), op.line, op.column)
        }
        return expr
    }

    private fun parseEquality(): Expr {
        var expr = parseComparison()
        while (check(Tok.Eq) || check(Tok.Neq)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseComparison(), op.line, op.column)
        }
        return expr
    }

    private fun parseComparison(): Expr {
        var expr = parseRange()
        while (check(Tok.Lt) || check(Tok.Lte) || check(Tok.Gt) || check(Tok.Gte)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseRange(), op.line, op.column)
        }
        return expr
    }

    private fun parseRange(): Expr {
        val expr = parseTerm()
        if (check(Tok.Range)) {
            val op = advance()
            val to = parseTerm()
            var step: Expr? = null
            if (match(Tok.Step)) step = parseTerm()
            return Expr.RangeExpr(expr, to, step, op.line, op.column)
        }
        return expr
    }

    private fun parseTerm(): Expr {
        var expr = parseFactor()
        while (check(Tok.Plus) || check(Tok.Minus)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseFactor(), op.line, op.column)
        }
        return expr
    }

    private fun parseFactor(): Expr {
        var expr = parseUnary()
        while (check(Tok.Star) || check(Tok.Slash) || check(Tok.Percent)) {
            val op = advance()
            expr = Expr.Binary(op.kind, expr, parseUnary(), op.line, op.column)
        }
        return expr
    }

    private fun parseUnary(): Expr {
        if (check(Tok.Not) || check(Tok.Minus) || check(Tok.Plus) || check(Tok.Not2)) {
            val op = advance()
            return Expr.Unary(op.kind, parseUnary(), op.line, op.column)
        }
        return parsePostfix()
    }

    private fun parsePostfix(): Expr {
        var expr = parsePrimary()
        while (true) {
            when {
                check(Tok.LParen) -> {
                    val open = advance()
                    val args = ArrayList<Expr>()
                    if (!check(Tok.RParen)) {
                        do { args.add(parseExpression()) } while (match(Tok.Comma))
                    }
                    consume(Tok.RParen, "Expected ')' after arguments")
                    expr = Expr.Call(expr, args, open.line, open.column)
                }
                check(Tok.Dot) -> {
                    val dot = advance()
                    val name = consume(Tok.Ident, "Expected a member name after '.'")
                    expr = Expr.Member(expr, name.text, dot.line, dot.column)
                }
                check(Tok.LBracket) -> {
                    val open = advance()
                    val idx = parseExpression()
                    consume(Tok.RBracket, "Expected ']' after index")
                    expr = Expr.Index(expr, idx, open.line, open.column)
                }
                check(Tok.Question) -> {
                    val q = advance()
                    val a = parseExpression()
                    consume(Tok.Colon, "Expected ':' in conditional expression")
                    val b = parseExpression()
                    expr = Expr.Ternary(expr, a, b, q.line, q.column)
                }
                else -> return expr
            }
        }
    }

    private fun parsePrimary(): Expr {
        val t = peek()
        return when (t.kind) {
            Tok.Number -> { advance(); Expr.NumLit(t.numberValue, t.line, t.column) }
            Tok.String -> { advance(); Expr.StrLit(t.text, t.line, t.column) }
            Tok.True -> { advance(); Expr.BoolLit(true, t.line, t.column) }
            Tok.False -> { advance(); Expr.BoolLit(false, t.line, t.column) }
            Tok.Null -> { advance(); Expr.NullLit(t.line, t.column) }
            Tok.This -> { advance(); Expr.Ident("self", t.line, t.column) }
            Tok.Ident -> { advance(); Expr.Ident(t.text, t.line, t.column) }
            Tok.LParen -> {
                advance()
                val expr = parseExpression()
                consume(Tok.RParen, "Expected ')' after expression")
                expr
            }
            Tok.LBracket -> {
                // List literal: [1, 2, 3]
                advance()
                val items = ArrayList<Expr>()
                if (!check(Tok.RBracket)) {
                    do { items.add(parseExpression()) } while (match(Tok.Comma))
                }
                consume(Tok.RBracket, "Expected ']' after list literal")
                Expr.ListLit(items, t.line, t.column)
            }
            else -> throw ScriptError("Expected an expression but found ${describe(t)}", t.line, t.column)
        }
    }

    // ---- helpers ----------------------------------------------------------

    private fun peek(offset: Int = 0): Token = tokens[min(current + offset, tokens.size - 1)]
    private fun advance(): Token = tokens[min(current++, tokens.size - 1)]
    private fun check(kind: Tok): Boolean = peek().kind == kind
    private fun match(kind: Tok): Boolean {
        if (check(kind)) { advance(); return true }
        return false
    }

    private fun consume(kind: Tok, message: String): Token {
        if (check(kind)) return advance()
        val t = peek()
        throw ScriptError("$message (found ${describe(t)})", t.line, t.column)
    }

    private fun describe(t: Token): String =
        if (t.kind == Tok.EOF) "end of file" else if (t.kind == Tok.Ident) "'${t.text}'" else "'${t.kind.text}'"

    /**
     * Skips tokens until a plausible statement boundary. Always consumes at
     * least one token so callers make progress.
     */
    private fun synchronize() {
        if (check(Tok.EOF)) return
        advance()
        while (!check(Tok.EOF)) {
            if (check(Tok.RBrace) || check(Tok.Fun) || check(Tok.If) || check(Tok.Var) || check(Tok.While) ||
                check(Tok.For) || check(Tok.Return)
            ) return
            advance()
        }
    }
}

// ---------------------------------------------------------------------------
// Static analysis used by the editor (lint while typing)
// ---------------------------------------------------------------------------

object ScriptAnalyzer {
    /** Parses and returns diagnostics without executing anything. */
    fun compile(source: String): Program {
        val lexer = Lexer(source)
        val tokens = lexer.tokenize()
        val parser = Parser(tokens)
        val program = parser.parse()
        val all = ArrayList<Diagnostic>(lexer.diagnostics)
        all.addAll(program.diagnostics)
        all.addAll(lint(program))
        return Program(program.functions, program.statements, all, tokens)
    }

    fun diagnostics(source: String): List<Diagnostic> = compile(source).diagnostics

    fun hasErrors(source: String): Boolean =
        compile(source).diagnostics.any { it.severity == DiagnosticSeverity.Error }

    /** Cheap semantic checks: known globals, arity, duplicate functions. */
    private fun lint(program: Program): List<Diagnostic> {
        val out = ArrayList<Diagnostic>()
        val seen = HashSet<String>()
        for (f in program.functions) {
            if (!seen.add(f.name)) {
                out.add(Diagnostic(DiagnosticSeverity.Warning, "Function '${f.name}' is defined more than once", f.line, f.column))
            }
        }
        val eventNames = setOf(
            "onStart", "onUpdate", "onCollision", "onTouch", "onKey", "onDestroy",
            "onButton", "onTimer", "onTriggerEnter", "onTriggerExit", "onUiButton"
        )
        // Unused event handler hint (only when a script has no handlers at all).
        if (program.functions.none { it.name in eventNames } && program.functions.isNotEmpty()) {
            out.add(
                Diagnostic(
                    DiagnosticSeverity.Info,
                    "No event handlers found. Define onStart() or onUpdate(dt) to run code.",
                    1, 1
                )
            )
        }
        checkBlock(program.statements, out, ::lintExpr)
        for (f in program.functions) checkBlock(listOf(f.body), out, ::lintExpr)
        return out
    }

    private fun checkBlock(statements: List<Stmt>, out: MutableList<Diagnostic>, expr: (Expr, MutableList<Diagnostic>) -> Unit) {
        for (s in statements) walk(s, out, expr)
    }

    private fun walk(s: Stmt, out: MutableList<Diagnostic>, expr: (Expr, MutableList<Diagnostic>) -> Unit) {
        when (s) {
            is Stmt.VarDecl -> s.value?.let { expr(it, out) }
            is Stmt.Assign -> { expr(s.value, out) }
            is Stmt.ExprStmt -> expr(s.expr, out)
            is Stmt.If -> {
                expr(s.condition, out)
                walk(s.thenBranch, out, expr)
                s.elseBranch?.let { walk(it, out, expr) }
            }
            is Stmt.While -> { expr(s.condition, out); walk(s.body, out, expr) }
            is Stmt.ForEach -> { expr(s.iterable, out); walk(s.body, out, expr) }
            is Stmt.Block -> s.statements.forEach { walk(it, out, expr) }
            else -> {}
        }
    }

    private fun lintExpr(e: Expr, out: MutableList<Diagnostic>) {
        when (e) {
            is Expr.Call -> {
                val calleeName = (e.callee as? Expr.Ident)?.name
                if (calleeName != null && calleeName in Builtins.functionArities) {
                    val (minArity, maxArity) = Builtins.functionArities.getValue(calleeName)
                    if (e.args.size < minArity || (maxArity in 0..e.args.size - 1)) {
                        out.add(
                            Diagnostic(
                                DiagnosticSeverity.Error,
                                "'$calleeName' expects ${arityText(minArity, maxArity)} argument(s) but got ${e.args.size}",
                                e.line, e.column, calleeName.length
                            )
                        )
                    }
                }
                e.args.forEach { lintExpr(it, out) }
                lintExpr(e.callee, out)
            }
            is Expr.Binary -> { lintExpr(e.left, out); lintExpr(e.right, out) }
            is Expr.Unary -> lintExpr(e.operand, out)
            is Expr.Member -> lintExpr(e.target, out)
            is Expr.Index -> { lintExpr(e.target, out); lintExpr(e.index, out) }
            is Expr.Ternary -> { lintExpr(e.condition, out); lintExpr(e.a, out); lintExpr(e.b, out) }
            is Expr.RangeExpr -> { lintExpr(e.from, out); lintExpr(e.to, out); e.step?.let { lintExpr(it, out) } }
            is Expr.ListLit -> e.items.forEach { lintExpr(it, out) }
            else -> {}
        }
    }

    private fun arityText(min: Int, max: Int) = if (min == max) "$min" else "$min..$max"

    // ---- formatting -------------------------------------------------------

    /** Minimal, safe auto-formatter: normalises indentation and blank lines. */
    fun format(source: String): String {
        val lines = source.replace("\r\n", "\n").split('\n')
        val sb = StringBuilder()
        var indent = 0
        for (raw in lines) {
            var line = raw.trim()
            if (line.isEmpty()) {
                if (sb.isNotEmpty() && !sb.endsWith("\n\n")) sb.append('\n')
                continue
            }
            val closesFirst = line.startsWith("}") || line.startsWith(")") || line.startsWith("]")
            if (closesFirst) indent = max(0, indent - 1)
            repeat(indent) { sb.append("    ") }
            sb.append(line).append('\n')
            val opens = line.count { it == '{' || it == '(' } - line.count { it == '}' || it == ')' }
            indent = max(0, indent + opens)
            if (line.startsWith("}") && !closesFirst) indent = max(0, indent)
        }
        return sb.toString().trimEnd('\n')
    }
}

// ---------------------------------------------------------------------------
// Numeric helpers shared with the interpreter
// ---------------------------------------------------------------------------

internal object Numbers {
    fun truthy(v: Double) = abs(v) > 1e-12
    fun toIntString(d: Double): String =
        if (d == floor(d) && abs(d) < 1e15) d.roundToLong().toString() else d.toString()
    fun clamp(v: Double, lo: Double, hi: Double) = max(lo, min(hi, v))
    fun pow(a: Double, b: Double) = a.pow(b)
    fun sinDeg(a: Double) = sin(Math.toRadians(a))
    fun cosDeg(a: Double) = cos(Math.toRadians(a))
    fun tanDeg(a: Double) = tan(Math.toRadians(a))
    fun sqrtSafe(a: Double) = if (a < 0) 0.0 else sqrt(a)
}

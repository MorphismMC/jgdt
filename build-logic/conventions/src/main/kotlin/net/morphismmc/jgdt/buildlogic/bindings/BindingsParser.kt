package net.morphismmc.jgdt.buildlogic.bindings

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Lexer and recursive-descent parser for JGDT Binding Language (JBL, `.jgdt`) specs.
 */
object BindingsParser {

    fun parse(file: File): BindingsModel =
        parse(file.readText(StandardCharsets.UTF_8), file.path)

    fun parse(source: String, sourceName: String = "<memory>"): BindingsModel {
        val lexed = Lexer(source, sourceName).tokenize()
        return Parser(lexed.tokens, lexed.headerDoc, sourceName).parseFile()
    }

    internal fun deriveCSymbol(cPrefix: String, javaName: String): String {
        val base = javaName.removePrefix("native").ifEmpty { javaName }
        val snake = base
            .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1_$2")
            .replace(Regex("([a-z0-9])([A-Z])"), "$1_$2")
            .lowercase(Locale.ROOT)
        return cPrefix + snake
    }

    private enum class TokenKind {
        IDENT,
        INT,
        STRING,
        AT,
        COLON,
        COMMA,
        LPAREN,
        RPAREN,
        LT,
        GT,
        EQ,
        QUESTION,
        ARROW,
        EOF,
    }

    private data class Token(
        val kind: TokenKind,
        val text: String,
        val line: Int,
        val col: Int,
    )

    private data class LexResult(
        val headerDoc: String?,
        val tokens: List<Token>,
    )

    private class Lexer(
        private val src: String,
        private val sourceName: String,
    ) {
        private var pos = 0
        private var line = 1
        private var col = 1

        fun tokenize(): LexResult {
            val docLines = mutableListOf<String>()
            var collectingLeadingDoc = true
            val tokens = mutableListOf<Token>()

            while (pos < src.length) {
                val ch = src[pos]
                when {
                    ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n' -> advance()
                    ch == '/' && peek(1) == '/' -> {
                        val isDoc = peek(2) == '/'
                        val text = readCommentLine(isDoc)
                        if (isDoc) {
                            if (!collectingLeadingDoc) {
                                fail(line, col, "/// doc comments are only allowed at the top of the file before declarations")
                            }
                            docLines += text
                        }
                    }
                    else -> {
                        collectingLeadingDoc = false
                        tokens += nextToken()
                    }
                }
            }
            tokens += Token(TokenKind.EOF, "", line, col)

            val headerDoc = if (docLines.isEmpty()) {
                null
            } else {
                docLines.joinToString("\n").trim().takeIf { it.isNotEmpty() }
            }
            return LexResult(headerDoc, tokens)
        }

        private fun readCommentLine(isDoc: Boolean): String {
            advance(if (isDoc) 3 else 2)
            if (isDoc && pos < src.length && src[pos] == ' ') {
                advance()
            }
            val start = pos
            while (pos < src.length && src[pos] != '\n' && src[pos] != '\r') {
                advance()
            }
            return src.substring(start, pos)
        }

        private fun nextToken(): Token {
            val startLine = line
            val startCol = col
            val ch = src[pos]
            return when {
                ch == '@' -> {
                    advance()
                    Token(TokenKind.AT, "@", startLine, startCol)
                }
                ch == ':' -> {
                    advance()
                    Token(TokenKind.COLON, ":", startLine, startCol)
                }
                ch == ',' -> {
                    advance()
                    Token(TokenKind.COMMA, ",", startLine, startCol)
                }
                ch == '(' -> {
                    advance()
                    Token(TokenKind.LPAREN, "(", startLine, startCol)
                }
                ch == ')' -> {
                    advance()
                    Token(TokenKind.RPAREN, ")", startLine, startCol)
                }
                ch == '<' -> {
                    advance()
                    Token(TokenKind.LT, "<", startLine, startCol)
                }
                ch == '>' -> {
                    advance()
                    Token(TokenKind.GT, ">", startLine, startCol)
                }
                ch == '=' -> {
                    advance()
                    Token(TokenKind.EQ, "=", startLine, startCol)
                }
                ch == '?' -> {
                    advance()
                    Token(TokenKind.QUESTION, "?", startLine, startCol)
                }
                ch == '-' && peek(1) == '>' -> {
                    advance(2)
                    Token(TokenKind.ARROW, "->", startLine, startCol)
                }
                ch == '"' -> Token(TokenKind.STRING, readStringLiteral(startLine, startCol), startLine, startCol)
                ch.isDigit() -> {
                    val start = pos
                    while (pos < src.length && src[pos].isDigit()) {
                        advance()
                    }
                    Token(TokenKind.INT, src.substring(start, pos), startLine, startCol)
                }
                ch.isLetter() || ch == '_' -> {
                    val start = pos
                    while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_')) {
                        advance()
                    }
                    Token(TokenKind.IDENT, src.substring(start, pos), startLine, startCol)
                }
                else -> fail(startLine, startCol, "Unexpected character '$ch'")
            }
        }

        private fun readStringLiteral(startLine: Int, startCol: Int): String {
            advance() // opening quote
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos]
                when (ch) {
                    '"' -> {
                        advance()
                        return sb.toString()
                    }
                    '\n', '\r' -> fail(startLine, startCol, "Unterminated string literal")
                    '\\' -> {
                        advance()
                        if (pos >= src.length) {
                            fail(startLine, startCol, "Unterminated string escape")
                        }
                        val esc = src[pos]
                        advance()
                        when (esc) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            else -> fail(line, col, "Unsupported escape sequence '\\$esc'")
                        }
                    }
                    else -> {
                        sb.append(ch)
                        advance()
                    }
                }
            }
            fail(startLine, startCol, "Unterminated string literal")
        }

        private fun peek(offset: Int): Char? {
            val idx = pos + offset
            return if (idx < src.length) src[idx] else null
        }

        private fun advance(count: Int = 1) {
            repeat(count) {
                if (pos < src.length) {
                    if (src[pos] == '\n') {
                        line++
                        col = 1
                    } else {
                        col++
                    }
                    pos++
                }
            }
        }

        private fun fail(errLine: Int, errCol: Int, message: String): Nothing =
            throw IllegalArgumentException("$sourceName:$errLine:$errCol: $message")
    }

    private class Parser(
        private val tokens: List<Token>,
        private val headerDoc: String?,
        private val sourceName: String,
    ) {
        private var index = 0

        fun parseFile(): BindingsModel {
            var nativesClass: String? = null
            var cPrefix: String? = null
            var postLoadProperty: String? = null
            var postLoadMethod: String? = null
            val functions = mutableListOf<BindingFnModel>()

            while (!at(TokenKind.EOF)) {
                val tok = peek()
                when {
                    tok.kind == TokenKind.IDENT && tok.text == "class" -> {
                        if (functions.isNotEmpty()) {
                            fail(tok, "'class' directive must appear before function declarations")
                        }
                        if (nativesClass != null) {
                            fail(tok, "Duplicate 'class' directive")
                        }
                        advance()
                        nativesClass = expectIdent("class name").text
                    }
                    tok.kind == TokenKind.IDENT && tok.text == "c_prefix" -> {
                        if (functions.isNotEmpty()) {
                            fail(tok, "'c_prefix' directive must appear before function declarations")
                        }
                        if (cPrefix != null) {
                            fail(tok, "Duplicate 'c_prefix' directive")
                        }
                        advance()
                        cPrefix = expectIdent("C symbol prefix").text
                    }
                    tok.kind == TokenKind.AT || (tok.kind == TokenKind.IDENT && tok.text == "fn") -> {
                        val parsed = parseFunction(cPrefix)
                        if (parsed.postLoadProp != null) {
                            if (postLoadProperty != null) {
                                fail(tok, "Duplicate @post_load annotation (already set on '$postLoadMethod')")
                            }
                            postLoadProperty = parsed.postLoadProp
                            postLoadMethod = parsed.fn.name
                        }
                        functions += parsed.fn
                    }
                    else -> fail(tok, "Expected directive ('class', 'c_prefix') or function declaration ('fn'), found '${tok.text}'")
                }
            }

            if (nativesClass == null) {
                fail(peek(), "Missing required 'class <NativesClass>' declaration")
            }

            return try {
                BindingsModel(
                    nativesClass = nativesClass,
                    postLoadProperty = postLoadProperty,
                    postLoadMethod = postLoadMethod,
                    functions = functions,
                    headerDoc = headerDoc,
                ).validate()
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("$sourceName: ${e.message}", e)
            }
        }

        private data class ParsedFunction(
            val fn: BindingFnModel,
            val postLoadProp: String?,
        )

        private fun parseFunction(cPrefix: String?): ParsedFunction {
            var callMode: CallMode? = null
            var explicitCSymbol: String? = null
            var postLoadProp: String? = null

            while (at(TokenKind.AT)) {
                val atTok = advance()
                val attrNameTok = expectIdent("annotation name")
                when (attrNameTok.text) {
                    "critical" -> {
                        rejectAttrArgs(attrNameTok)
                        if (callMode != null) {
                            fail(atTok, "Conflicting or duplicate call mode annotation '@critical'")
                        }
                        callMode = CallMode.CRITICAL
                    }
                    "critical_heap" -> {
                        rejectAttrArgs(attrNameTok)
                        if (callMode != null) {
                            fail(atTok, "Conflicting or duplicate call mode annotation '@critical_heap'")
                        }
                        callMode = CallMode.CRITICAL_HEAP
                    }
                    "post_load" -> {
                        val arg = expectSingleStringArg(attrNameTok)
                        if (postLoadProp != null) {
                            fail(atTok, "Duplicate '@post_load' annotation on function")
                        }
                        postLoadProp = arg
                    }
                    "c" -> {
                        val arg = expectSingleStringArg(attrNameTok)
                        if (explicitCSymbol != null) {
                            fail(atTok, "Duplicate '@c' annotation on function")
                        }
                        explicitCSymbol = arg
                    }
                    else -> fail(attrNameTok, "Unknown annotation '@${attrNameTok.text}'")
                }
            }

            val fnKw = expectIdent("'fn'")
            if (fnKw.text != "fn") {
                fail(fnKw, "Expected 'fn' after annotations, found '${fnKw.text}'")
            }
            val javaNameTok = expectIdent("Java method name")
            val params = parseParamList()
            val returns = if (match(TokenKind.ARROW)) parseReturnType() else ScalarReturn.VOID

            val cSymbol = explicitCSymbol ?: run {
                if (cPrefix == null) {
                    fail(
                        javaNameTok,
                        "Function '${javaNameTok.text}' has no @c(\"...\") annotation and no 'c_prefix' was declared",
                    )
                }
                deriveCSymbol(cPrefix, javaNameTok.text)
            }

            return ParsedFunction(
                fn = BindingFnModel(
                    name = javaNameTok.text,
                    cSymbol = cSymbol,
                    returns = returns,
                    callMode = callMode ?: CallMode.STANDARD,
                    params = params,
                ),
                postLoadProp = postLoadProp,
            )
        }

        private fun rejectAttrArgs(attrTok: Token) {
            if (at(TokenKind.LPAREN)) {
                fail(peek(), "Annotation '@${attrTok.text}' does not accept arguments")
            }
        }

        private fun expectSingleStringArg(attrTok: Token): String {
            expect(TokenKind.LPAREN, "'(' after @${attrTok.text}")
            val strTok = expect(TokenKind.STRING, "string literal argument for @${attrTok.text}")
            expect(TokenKind.RPAREN, "')' after @${attrTok.text} argument")
            return strTok.text
        }

        private fun parseParamList(): List<BindingParamModel> {
            expect(TokenKind.LPAREN, "'('")
            val params = mutableListOf<BindingParamModel>()
            if (!at(TokenKind.RPAREN)) {
                while (true) {
                    val paramName = expectIdent("parameter name").text
                    expect(TokenKind.COLON, "':' after parameter '$paramName'")
                    val paramType = parseParamType()
                    params += BindingParamModel(paramName, paramType)
                    if (!match(TokenKind.COMMA)) break
                    if (at(TokenKind.RPAREN)) break
                }
            }
            expect(TokenKind.RPAREN, "')'")
            return params
        }

        private fun parseParamType(): ParamType {
            val typeTok = expectIdent("parameter type")
            return when (typeTok.text) {
                "handle" -> rejectModifiers(typeTok, ScalarType.HANDLE)
                "bool" -> rejectModifiers(typeTok, ScalarType.BOOL)
                "u8" -> rejectModifiers(typeTok, ScalarType.U8)
                "i16" -> rejectModifiers(typeTok, ScalarType.I16)
                "i32" -> rejectModifiers(typeTok, ScalarType.I32)
                "u32" -> rejectModifiers(typeTok, ScalarType.U32)
                "i64" -> rejectModifiers(typeTok, ScalarType.I64)
                "u64" -> rejectModifiers(typeTok, ScalarType.U64)
                "f32" -> rejectModifiers(typeTok, ScalarType.F32)
                "f64" -> rejectModifiers(typeTok, ScalarType.F64)
                "utf8" -> parseStringParam(typeTok, StringEncoding.UTF8)
                "utf16" -> parseStringParam(typeTok, StringEncoding.UTF16)
                "os_path" -> parseStringParam(typeTok, StringEncoding.OS_PATH)
                "in" -> parseInSpan(typeTok)
                "out" -> parseOutSpan(typeTok)
                "buffer" -> parseDirectBuffer(typeTok)
                else -> fail(typeTok, "Unknown parameter type '${typeTok.text}'")
            }
        }

        private fun <T : ParamType> rejectModifiers(typeTok: Token, value: T): T {
            if (at(TokenKind.LT) || at(TokenKind.LPAREN) || at(TokenKind.QUESTION)) {
                fail(peek(), "Type '${typeTok.text}' does not support type arguments, options, or '?'")
            }
            return value
        }

        private fun parseStringParam(typeTok: Token, encoding: StringEncoding): StringParam {
            if (at(TokenKind.LT) || at(TokenKind.LPAREN)) {
                fail(peek(), "String type '${typeTok.text}' does not accept '<...>' or '(...)'")
            }
            val nullable = match(TokenKind.QUESTION)
            return StringParam(encoding = encoding, nullable = nullable)
        }

        private fun parseInSpan(typeTok: Token): InSpan {
            expect(TokenKind.LT, "'<' after 'in'")
            val elem = parseArrayElem()
            expect(TokenKind.GT, "'>' after in<${elem.name.lowercase(Locale.ROOT)}>")

            var countArg = false
            var stackMax: Int? = null
            if (match(TokenKind.LPAREN)) {
                if (at(TokenKind.RPAREN)) {
                    fail(peek(), "Empty option list '()' on 'in<...>'")
                }
                while (true) {
                    val optTok = expectIdent("in<...> option ('count' or 'stack = N')")
                    when (optTok.text) {
                        "count" -> {
                            if (countArg) fail(optTok, "Duplicate 'count' option on '${typeTok.text}'")
                            countArg = true
                        }
                        "stack" -> {
                            if (stackMax != null) fail(optTok, "Duplicate 'stack' option on '${typeTok.text}'")
                            expect(TokenKind.EQ, "'=' after 'stack'")
                            val lenTok = expect(TokenKind.INT, "positive integer for 'stack'")
                            val parsed = lenTok.text.toIntOrNull()
                                ?: fail(lenTok, "Integer out of range: '${lenTok.text}'")
                            stackMax = parsed
                        }
                        else -> fail(optTok, "Unknown option '${optTok.text}' on 'in<...>' (expected 'count' or 'stack = N')")
                    }
                    if (!match(TokenKind.COMMA)) break
                    if (at(TokenKind.RPAREN)) break
                }
                expect(TokenKind.RPAREN, "')'")
            }

            val nullable = match(TokenKind.QUESTION)
            return InSpan(elem = elem, countArg = countArg, nullable = nullable, stackMax = stackMax)
        }

        private fun parseOutSpan(typeTok: Token): OutSpan {
            expect(TokenKind.LT, "'<' after 'out'")
            val elem = parseArrayElem()
            expect(TokenKind.COMMA, "',' between element type and fixed length in 'out<elem, len>'")
            val lenTok = expect(TokenKind.INT, "positive fixed length integer in 'out<elem, len>'")
            val fixedLen = lenTok.text.toIntOrNull()
                ?: fail(lenTok, "Integer out of range: '${lenTok.text}'")
            expect(TokenKind.GT, "'>' after 'out<elem, len>'")
            if (at(TokenKind.LPAREN)) {
                fail(peek(), "'${typeTok.text}<...>' does not accept '(...)' options")
            }
            val nullable = match(TokenKind.QUESTION)
            return OutSpan(elem = elem, fixedLen = fixedLen, nullable = nullable)
        }

        private fun parseDirectBuffer(typeTok: Token): DirectBufferParam {
            if (at(TokenKind.LT)) {
                fail(peek(), "'${typeTok.text}' does not accept '<...>' type arguments")
            }
            var capacityArg = false
            if (match(TokenKind.LPAREN)) {
                if (at(TokenKind.RPAREN)) {
                    fail(peek(), "Empty option list '()' on 'buffer'")
                }
                while (true) {
                    val optTok = expectIdent("buffer option ('capacity')")
                    when (optTok.text) {
                        "capacity" -> {
                            if (capacityArg) fail(optTok, "Duplicate 'capacity' option on 'buffer'")
                            capacityArg = true
                        }
                        else -> fail(optTok, "Unknown option '${optTok.text}' on 'buffer' (expected 'capacity')")
                    }
                    if (!match(TokenKind.COMMA)) break
                    if (at(TokenKind.RPAREN)) break
                }
                expect(TokenKind.RPAREN, "')'")
            }
            val nullable = match(TokenKind.QUESTION)
            return DirectBufferParam(nullable = nullable, capacityArg = capacityArg)
        }

        private fun parseArrayElem(): ArrayElem {
            val tok = expectIdent("array element type (u8, i32, f32, u64)")
            return when (tok.text) {
                "u8" -> ArrayElem.U8
                "i32" -> ArrayElem.I32
                "f32" -> ArrayElem.F32
                "u64" -> ArrayElem.U64
                else -> fail(tok, "Unsupported array element type '${tok.text}' (expected u8, i32, f32, or u64)")
            }
        }

        private fun parseReturnType(): ReturnType {
            val tok = expectIdent("return type")
            return when (tok.text) {
                "void" -> ScalarReturn.VOID
                "bool" -> ScalarReturn.BOOL
                "i32" -> ScalarReturn.I32
                "u32" -> ScalarReturn.U32
                "i64" -> ScalarReturn.I64
                "u64" -> ScalarReturn.U64
                "handle" -> ScalarReturn.HANDLE
                "f32" -> ScalarReturn.F32
                "f64" -> ScalarReturn.F64
                "borrowed" -> {
                    expect(TokenKind.LT, "'<' after 'borrowed'")
                    val inner = expectIdent("utf8")
                    if (inner.text != "utf8") {
                        fail(inner, "Unsupported borrowed return type '${inner.text}' (expected 'utf8')")
                    }
                    expect(TokenKind.GT, "'>' after 'borrowed<utf8>'")
                    BorrowedUtf8
                }
                "owned" -> {
                    expect(TokenKind.LT, "'<' after 'owned'")
                    val inner = expectIdent("utf8")
                    if (inner.text != "utf8") {
                        fail(inner, "Unsupported owned return type '${inner.text}' (expected 'utf8')")
                    }
                    expect(TokenKind.GT, "'>' after 'owned<utf8>'")
                    expect(TokenKind.LPAREN, "'(' with free symbol after 'owned<utf8>'")
                    val freeSym = expectIdent("C free symbol").text
                    expect(TokenKind.RPAREN, "')' after free symbol")
                    OwnedUtf8(freeSym)
                }
                else -> fail(tok, "Unknown return type '${tok.text}'")
            }
        }

        private fun at(kind: TokenKind): Boolean = peek().kind == kind

        private fun peek(): Token = tokens[index]

        private fun advance(): Token = tokens[index++]

        private fun match(kind: TokenKind): Boolean {
            if (!at(kind)) return false
            advance()
            return true
        }

        private fun expect(kind: TokenKind, description: String): Token {
            val tok = peek()
            if (tok.kind != kind) {
                fail(tok, "Expected $description, found '${tok.text.ifEmpty { "EOF" }}'")
            }
            return advance()
        }

        private fun expectIdent(description: String): Token =
            expect(TokenKind.IDENT, description)

        private fun fail(tok: Token, message: String): Nothing =
            throw IllegalArgumentException("$sourceName:${tok.line}:${tok.col}: $message")
    }
}

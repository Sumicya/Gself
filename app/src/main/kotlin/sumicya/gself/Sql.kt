package sumicya.gself

internal enum class SqlTokenKind { WORD, OPERATOR, PLACEHOLDER, NUMBER, PUNCTUATION }

internal data class SqlToken(val kind: SqlTokenKind, val start: Int, val end: Int, val text: String)

internal fun tokenizeSql(sql: String): List<SqlToken> {
    val tokens = ArrayList<SqlToken>()
    var index = 0
    while (index < sql.length) {
        val char = sql[index]
        val next = sql.getOrNull(index + 1)
        when {
            char.isWhitespace() -> index++
            char == '-' && next == '-' -> {
                index += 2
                while (index < sql.length && sql[index] != '\n') index++
            }
            char == '/' && next == '*' -> {
                index += 2
                while (index < sql.length && !(sql[index] == '*' && sql.getOrNull(index + 1) == '/')) index++
                if (index < sql.length) index += 2
            }
            char == '\'' || char == '"' || char == '`' -> index = skipQuoted(sql, index, char)
            char == '[' -> index = skipBracketIdentifier(sql, index)
            char.isIdentifierChar() -> {
                val start = index
                while (index < sql.length && sql[index].isIdentifierChar()) index++
                tokens += SqlToken(SqlTokenKind.WORD, start, index, sql.substring(start, index))
            }
            char.isDigit() -> {
                val start = index
                while (index < sql.length && (sql[index].isDigit() || sql[index] == '.')) index++
                tokens += SqlToken(SqlTokenKind.NUMBER, start, index, sql.substring(start, index))
            }
            char == '?' -> {
                tokens += SqlToken(SqlTokenKind.PLACEHOLDER, index, index + 1, "?")
                index++
            }
            char == '>' || char == '<' || char == '=' || char == '!' -> {
                val start = index
                index++
                if (sql.getOrNull(index) == '=') index++
                tokens += SqlToken(SqlTokenKind.OPERATOR, start, index, sql.substring(start, index))
            }
            else -> {
                tokens += SqlToken(SqlTokenKind.PUNCTUATION, index, index + 1, char.toString())
                index++
            }
        }
    }
    return tokens
}

private fun skipQuoted(sql: String, start: Int, quote: Char): Int {
    var index = start + 1
    while (index < sql.length) {
        if (sql[index] == quote) {
            if (sql.getOrNull(index + 1) == quote) index += 2
            else return index + 1
        } else index++
    }
    return sql.length
}

private fun skipBracketIdentifier(sql: String, start: Int): Int {
    var index = start + 1
    while (index < sql.length) {
        if (sql[index] == ']') return index + 1
        index++
    }
    return sql.length
}

private fun Char.isIdentifierChar(): Boolean = isLetterOrDigit() || this == '_' || this == '$'

internal fun sqlTokenIndexOutsideQuotes(sql: String, token: String, ignoreCase: Boolean = false): Int {
    if (token.isEmpty()) return -1
    val phrase = tokenizeSql(token)
    if (phrase.isEmpty()) return -1
    val tokens = tokenizeSql(sql)
    outer@ for (index in 0..tokens.size - phrase.size) {
        for (offset in phrase.indices) {
            val actual = tokens[index + offset]
            val expected = phrase[offset]
            if (actual.kind != expected.kind || !actual.text.equals(expected.text, ignoreCase)) {
                continue@outer
            }
        }
        val start = tokens[index].start
        val end = tokens[index + phrase.size - 1].end
        val previous = sql.getOrNull(start - 1)
        val next = sql.getOrNull(end)
        if ((previous == null || !previous.isIdentifierChar()) &&
            (next == null || !next.isIdentifierChar())
        ) return start
    }
    return -1
}

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int =
    tokenizeSql(sql).count { it.kind == SqlTokenKind.PLACEHOLDER && it.start < endExclusive }

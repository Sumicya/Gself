package sumicya.gself

internal fun sqlCodeMask(sql: String): BooleanArray {
    val mask = BooleanArray(sql.length)
    scanSql(sql) { index, _ ->
        mask[index] = true
        true
    }
    return mask
}

// SQL literals and comments may contain predicate text; only executable SQL is visited.
private inline fun scanSql(sql: String, endExclusive: Int = sql.length, onCode: (Int, Char) -> Boolean) {
    var quote: Char? = null
    var lineComment = false
    var blockComment = false
    var index = 0
    while (index < endExclusive && index < sql.length) {
        val char = sql[index]
        val next = sql.getOrNull(index + 1)
        when {
            lineComment -> {
                if (char == '\n') lineComment = false
                index++
            }
            blockComment -> {
                if (char == '*' && next == '/') {
                    blockComment = false
                    index += 2
                } else index++
            }
            quote != null -> {
                if (char == quote) {
                    if (next == quote && index + 1 < endExclusive) index += 2
                    else { quote = null; index++ }
                } else index++
            }
            char == '-' && next == '-' -> {
                lineComment = true
                index += 2
            }
            char == '/' && next == '*' -> {
                blockComment = true
                index += 2
            }
            char == '\'' || char == '"' || char == '`' -> {
                quote = char
                index++
            }
            else -> {
                if (!onCode(index, char)) return
                index++
            }
        }
    }
}

internal fun sqlTokenIndexOutsideQuotes(sql: String, token: String, ignoreCase: Boolean = false): Int {
    if (token.isEmpty()) return -1
    var found = -1
    scanSql(sql) { index, _ ->
        val previous = sql.getOrNull(index - 1)
        val next = sql.getOrNull(index + token.length)
        val boundedBefore = previous == null || !previous.isIdentifierChar()
        val boundedAfter = next == null || !next.isIdentifierChar()
        if (boundedBefore && boundedAfter &&
            sql.regionMatches(index, token, 0, token.length, ignoreCase)
        ) {
            found = index
            false
        } else {
            true
        }
    }
    return found
}

private fun Char.isIdentifierChar(): Boolean = isLetterOrDigit() || this == '_' || this == '$'

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int {
    var count = 0
    scanSql(sql, endExclusive) { _, char ->
        if (char == '?') count++
        true
    }
    return count
}

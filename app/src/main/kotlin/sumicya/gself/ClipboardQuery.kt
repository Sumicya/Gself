package sumicya.gself

private const val CLIPBOARD_TIME_FLOOR = Long.MIN_VALUE

internal fun rewriteClipboardQueryArgs(args: List<Any?>): Array<Any?>? {
    if (args.size < 5) return null
    val forwarded = args.toTypedArray()
    var changed = false

    val selection = args[2] as? String ?: ""
    val selectionArgs = args[3] as? Array<String>
    val marker = sqlTokenIndexOutsideQuotes(selection, "timestamp >= ?")
    if (marker >= 0 && selectionArgs != null) {
        val placeholderIndex = sqlPlaceholderCount(selection, marker)
        if (placeholderIndex in selectionArgs.indices) {
            forwarded[3] = selectionArgs.copyOf().also {
                it[placeholderIndex] = CLIPBOARD_TIME_FLOOR.toString()
            }
            changed = true
        }
    }

    if (args[4] == "timestamp DESC limit 5") {
        forwarded[4] = "timestamp DESC"
        changed = true
    }

    return if (changed) forwarded else null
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

internal fun sqlTokenIndexOutsideQuotes(sql: String, token: String): Int {
    if (token.isEmpty()) return -1
    var found = -1
    scanSql(sql) { index, _ ->
        val previous = sql.getOrNull(index - 1)
        val startsInsideIdentifier = previous?.let {
            it.isLetterOrDigit() || it == '_' || it == '$'
        } == true
        if (!startsInsideIdentifier && sql.regionMatches(index, token, 0, token.length)) {
            found = index
            false
        } else {
            true
        }
    }
    return found
}

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int {
    var count = 0
    scanSql(sql, endExclusive) { _, char ->
        if (char == '?') count++
        true
    }
    return count
}

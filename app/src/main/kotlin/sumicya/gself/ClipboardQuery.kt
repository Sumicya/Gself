package sumicya.gself

// SQLite INTEGER minimum: replacing Gboard's cutoff with this removes the time window.
private val NO_TIME_FLOOR = Long.MIN_VALUE.toString()
private const val TIMESTAMP = "timestamp"

internal data class ClipboardQueryRewrite(
    val selectionArgs: Array<String>?,
    val sortOrder: String?,
    val limit: String?,
    val changed: Boolean,
)

@Suppress("UNCHECKED_CAST")
internal fun rewriteClipboardQueryArgs(args: List<Any?>): Array<Any?>? {
    if (args.size < 5) return null
    val rewrite = rewriteClipboardQuery(
        selection = args[2] as? String,
        selectionArgs = args[3] as? Array<String>,
        sortOrder = args[4] as? String,
        limit = null,
    )
    if (!rewrite.changed) return null
    val forwarded = args.toTypedArray()
    rewrite.selectionArgs?.let { forwarded[3] = it }
    rewrite.sortOrder?.let { forwarded[4] = it }
    return forwarded
}

internal fun rewriteClipboardQuery(
    selection: String?,
    selectionArgs: Array<String>?,
    sortOrder: String?,
    limit: String?,
): ClipboardQueryRewrite {
    var nextArgs = selectionArgs
    var nextSortOrder = sortOrder
    var nextLimit = limit
    var changed = false

    if (selection != null && selectionArgs != null) {
        relaxTimestampLowerBound(selection, selectionArgs)?.let {
            nextArgs = it
            changed = true
        }
    }
    if (sortOrder != null) {
        val stripped = stripLimitClause(sortOrder)
        if (stripped != sortOrder) {
            nextSortOrder = stripped
            changed = true
        }
    }
    if (!limit.isNullOrEmpty()) {
        nextLimit = null
        changed = true
    }
    return ClipboardQueryRewrite(nextArgs, nextSortOrder, nextLimit, changed)
}

internal fun stripLimitClause(sortOrder: String): String {
    val index = sqlTokenIndexOutsideQuotes(sortOrder, "LIMIT", ignoreCase = true)
    return if (index < 0) sortOrder else sortOrder.substring(0, index).trimEnd()
}

internal fun relaxTimestampLowerBound(selection: String, selectionArgs: Array<String>): Array<String>? {
    val tokens = tokenizeSql(selection)
    val timestampIndex = tokens.indexOfFirst {
        it.kind == SqlTokenKind.WORD && it.text.equals(TIMESTAMP, ignoreCase = true)
    }
    if (timestampIndex < 0) return null

    val operator = tokens.getOrNull(timestampIndex + 1) ?: return null
    val isLowerBound = when {
        operator.kind == SqlTokenKind.OPERATOR && (operator.text == ">=" || operator.text == ">") -> true
        operator.kind == SqlTokenKind.WORD && operator.text.equals("BETWEEN", ignoreCase = true) -> true
        else -> false
    }
    if (!isLowerBound) return null

    val placeholder = tokens.getOrNull(timestampIndex + 2) ?: return null
    if (placeholder.kind != SqlTokenKind.PLACEHOLDER) return null
    val placeholderIndex = sqlPlaceholderCount(selection, placeholder.start)
    if (placeholderIndex !in selectionArgs.indices) return null
    if (selectionArgs[placeholderIndex] == NO_TIME_FLOOR) return null
    return selectionArgs.copyOf().also { it[placeholderIndex] = NO_TIME_FLOOR }
}

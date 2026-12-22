package sumicya.gself

// SQLite INTEGER minimum: replacing Gboard's cutoff with this removes the time window.
private val NO_TIME_FLOOR = Long.MIN_VALUE.toString()
private const val TIMESTAMP = "timestamp"

internal fun rewriteClipboardQueryArgs(args: List<Any?>): Array<Any?>? {
    if (args.size < 5) return null
    val forwarded = args.toTypedArray()
    var changed = false

    val selection = args[2] as? String
    val selectionArgs = args[3] as? Array<String>
    if (selection != null && selectionArgs != null) {
        relaxTimestampLowerBound(selection, selectionArgs)?.let {
            forwarded[3] = it
            changed = true
        }
    }

    val sortOrder = args[4] as? String
    if (sortOrder != null) {
        val stripped = stripLimitClause(sortOrder)
        if (stripped != sortOrder) {
            forwarded[4] = stripped
            changed = true
        }
    }

    return if (changed) forwarded else null
}

internal fun stripLimitClause(sortOrder: String): String {
    val index = sqlTokenIndexOutsideQuotes(sortOrder, "LIMIT", ignoreCase = true)
    return if (index < 0) sortOrder else sortOrder.substring(0, index).trimEnd()
}

internal fun relaxTimestampLowerBound(selection: String, selectionArgs: Array<String>): Array<String>? {
    val mask = sqlCodeMask(selection)
    val start = sqlTokenIndexOutsideQuotes(selection, TIMESTAMP, ignoreCase = true)
    if (start < 0) return null

    var index = start + TIMESTAMP.length
    while (index < selection.length && selection[index].isWhitespace()) index++
    index = when {
        selection.regionMatches(index, ">=", 0, 2, ignoreCase = true) -> index + 2
        selection.regionMatches(index, ">", 0, 1, ignoreCase = true) -> index + 1
        selection.regionMatches(index, "BETWEEN", 0, 7, ignoreCase = true) -> index + 7
        else -> return null
    }
    while (index < selection.length && selection[index].isWhitespace()) index++
    if (index >= selection.length || selection[index] != '?' || !mask[index]) return null

    val placeholderIndex = sqlPlaceholderCount(selection, index)
    if (placeholderIndex !in selectionArgs.indices) return null
    if (selectionArgs[placeholderIndex] == NO_TIME_FLOOR) return null
    return selectionArgs.copyOf().also { it[placeholderIndex] = NO_TIME_FLOOR }
}

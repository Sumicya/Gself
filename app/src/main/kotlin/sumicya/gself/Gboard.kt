package sumicya.gself

import android.net.Uri
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

private const val CLIPBOARD_LIMIT = 10
private const val CLIPBOARD_TIME_FLOOR = Long.MIN_VALUE
private const val CLIPBOARD_PROVIDER =
    "com.google.android.apps.inputmethod.libs.clipboard.ClipboardContentProvider"
private val CLIPBOARD_FLAGS = setOf(
    "enable_clipboard_entity_extraction",
    "enable_clipboard_query_refactoring",
)

internal object GboardHooks {
    fun installQuery(runtime: HookRuntime) {
        val provider = runtime.type(CLIPBOARD_PROVIDER)
        val target = runtime.method(provider, "query") {
            it.parameterTypes.contentEquals(
                arrayOf(
                    Uri::class.java, Array<String>::class.java, String::class.java,
                    Array<String>::class.java, String::class.java,
                ),
            )
        }
        runtime.hook(target) { chain ->
            val rewritten = rewriteClipboardQueryArgs(chain.args)
            if (rewritten == null) chain.proceed() else chain.proceed(rewritten)
        }
    }

    fun installConfig(runtime: HookRuntime) {
        DexKitLibrary.load()
        DexKitBridge.create(runtime.loader, true).use { bridge ->
            val matches = bridge.findMethod(
                FindMethod.create().matcher(
                    MethodMatcher.create().usingStrings("Invalid flag: ").returnType(Any::class.java),
                ),
            )
            check(matches.size == 1) { "Gboard readConfig 候选数为 ${matches.size}，拒绝猜测" }
            val target = matches.single().getMethodInstance(runtime.loader)
            val flagField = runtime.field(target.declaringClass, "a")
            check(flagField.type == String::class.java) { "Gboard flag 字段类型变化：${flagField.type.name}" }
            runtime.hook(target) { chain ->
                val flag = chain.thisObject?.let { flagField.get(it) as? String }
                if (flag != null && flag in CLIPBOARD_FLAGS) false else chain.proceed()
            }
        }
    }
}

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
        forwarded[4] = "timestamp DESC limit $CLIPBOARD_LIMIT"
        changed = true
    }
    return if (changed) forwarded else null
}

// SQL literals may contain the predicate text; only match executable SQL outside quotes.
internal fun sqlTokenIndexOutsideQuotes(sql: String, token: String): Int {
    if (token.isEmpty()) return -1
    var quote: Char? = null
    var lineComment = false
    var blockComment = false
    var index = 0
    while (index < sql.length) {
        val char = sql[index]
        val next = sql.getOrNull(index + 1)
        if (lineComment) {
            if (char == '\n') lineComment = false
            index++
        } else if (blockComment) {
            if (char == '*' && next == '/') { blockComment = false; index += 2 } else index++
        } else if (quote != null) {
            if (char == quote) {
                if (next == quote) index += 2
                else { quote = null; index++ }
            } else index++
        } else if (char == '-' && next == '-') {
            lineComment = true
            index += 2
        } else if (char == '/' && next == '*') {
            blockComment = true
            index += 2
        } else if (char.code == 39 || char.code == 34 || char.code == 96) {
            quote = char
            index++
        } else {
            val previous = sql.getOrNull(index - 1)
            val startsInsideIdentifier = previous?.let { it.isLetterOrDigit() || it == '_' || it == '
            index++
        }
    }
    return -1
}

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int {
    var count = 0
    var quote: Char? = null
    var lineComment = false
    var blockComment = false
    var i = 0
    while (i < endExclusive && i < sql.length) {
        val char = sql[i]
        val next = sql.getOrNull(i + 1)
        if (lineComment) {
            if (char == '\n') lineComment = false
        } else if (blockComment) {
            if (char == '*' && next == '/') { blockComment = false; i++ }
        } else if (quote != null) {
            if (char == quote) {
                if (next == quote && i + 1 < endExclusive) i++ else quote = null
            }
        } else if (char == '-' && next == '-') {
            lineComment = true
            i++
        } else if (char == '/' && next == '*') {
            blockComment = true
            i++
        } else {
            when (char) {
                '\'', '"', '`' -> quote = char
                '?' -> count++
            }
        }
        i++
    }
    return count
}
 } == true
            if (!startsInsideIdentifier && sql.regionMatches(index, token, 0, token.length)) return index
            index++
        }
    }
    return -1
}

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int {
    var count = 0
    var quote: Char? = null
    var lineComment = false
    var blockComment = false
    var i = 0
    while (i < endExclusive && i < sql.length) {
        val char = sql[i]
        val next = sql.getOrNull(i + 1)
        if (lineComment) {
            if (char == '\n') lineComment = false
        } else if (blockComment) {
            if (char == '*' && next == '/') { blockComment = false; i++ }
        } else if (quote != null) {
            if (char == quote) {
                if (next == quote && i + 1 < endExclusive) i++ else quote = null
            }
        } else if (char == '-' && next == '-') {
            lineComment = true
            i++
        } else if (char == '/' && next == '*') {
            blockComment = true
            i++
        } else {
            when (char) {
                '\'', '"', '`' -> quote = char
                '?' -> count++
            }
        }
        i++
    }
    return count
}

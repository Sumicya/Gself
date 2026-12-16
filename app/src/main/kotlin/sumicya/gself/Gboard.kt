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
    val marker = selection.indexOf("timestamp >= ?")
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

internal fun sqlPlaceholderCount(sql: String, endExclusive: Int): Int {
    var count = 0
    var quote: Char? = null
    var i = 0
    while (i < endExclusive && i < sql.length) {
        val char = sql[i]
        if (quote != null) {
            if (char == quote) {
                if (i + 1 < endExclusive && sql[i + 1] == quote) i++ else quote = null
            }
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

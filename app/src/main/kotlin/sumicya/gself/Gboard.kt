package sumicya.gself

import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicInteger

private const val CLIPBOARD_PROVIDER =
    "com.google.android.apps.inputmethod.libs.clipboard.ClipboardContentProvider"
private const val QUERY_ARG_SQL_SELECTION = "android:query-arg-sql-selection"
private const val QUERY_ARG_SQL_SELECTION_ARGS = "android:query-arg-sql-selection-args"
private const val QUERY_ARG_SQL_SORT_ORDER = "android:query-arg-sql-sort-order"
private const val QUERY_ARG_SQL_LIMIT = "android:query-arg-sql-limit"
private const val QUERY_ARG_LIMIT = "android:query-arg-limit"
private const val CANCELLATION_SIGNAL = "android.os.CancellationSignal"
private val CLIPBOARD_FLAGS = setOf(
    "enable_clipboard_entity_extraction",
    "enable_clipboard_query_refactoring",
)
private val gboardQueryLog = AtomicInteger()
private val gboardRewriteLog = AtomicInteger()
private val gboardCursorLog = AtomicInteger()
private val gboardUiLog = AtomicInteger()
private val gboardLayoutLog = AtomicInteger()
private val gboardConfigLog = AtomicInteger()

internal fun HookRuntime.installGboardQuery() {
    val provider = type(CLIPBOARD_PROVIDER)
    val targets = methods(provider, "query") { isClipboardQuery(it.parameterTypes) }
    check(targets.isNotEmpty()) { "Gboard ClipboardContentProvider 可识别的 query 重载为空" }
    hookAll(targets) { executable, chain ->
        val method = executable as Method
        val source = if (method.parameterTypes.size == 4) "bundle" else "${method.parameterTypes.size}"
        val rewritten = if (method.parameterTypes.size == 4) {
            val bundle = chain.args.getOrNull(2) as? Bundle
            logGboardQuery(
                "bundle",
                bundle?.getString(QUERY_ARG_SQL_SELECTION),
                bundle?.getString(QUERY_ARG_SQL_SORT_ORDER),
                bundle?.getString(QUERY_ARG_SQL_LIMIT) ?: bundle?.getString(QUERY_ARG_LIMIT),
            )
            val args = chain.args.toMutableList()
            val copy = rewriteClipboardQueryBundle(bundle)
            if (copy == null) null else args.also { it[2] = copy }.toTypedArray()
        } else {
            logGboardQuery(
                source,
                chain.args.getOrNull(2) as? String,
                chain.args.getOrNull(4) as? String,
                null,
            )
            rewriteClipboardQueryArgs(chain.args)
        }
        if (rewritten != null && method.parameterTypes.size != 4) {
            logGboardRewrite(source, rewritten)
        }
        val result = if (rewritten == null) chain.proceed() else chain.proceed(rewritten)
        if (result is Cursor) logGboardCursor(source, result)
        result
    }
    bootLog(api, "Gboard query 重载：${targets.size} 个")
}

private fun isClipboardQuery(types: Array<Class<*>>): Boolean {
    val five = types.size >= 5 &&
        types[0] == Uri::class.java &&
        types[1] == Array<String>::class.java &&
        types[2] == String::class.java &&
        types[3] == Array<String>::class.java &&
        types[4] == String::class.java
    if (five && (types.size == 5 || (types.size == 6 && types[5].name == CANCELLATION_SIGNAL))) {
        return true
    }
    return types.size == 4 &&
        types[0] == Uri::class.java &&
        types[1] == Array<String>::class.java &&
        types[2] == Bundle::class.java &&
        types[3].name == CANCELLATION_SIGNAL
}

private fun rewriteClipboardQueryBundle(bundle: Bundle?): Bundle? {
    if (bundle == null) return null
    val rewrite = rewriteClipboardQuery(
        selection = bundle.getString(QUERY_ARG_SQL_SELECTION),
        selectionArgs = bundle.getStringArray(QUERY_ARG_SQL_SELECTION_ARGS),
        sortOrder = bundle.getString(QUERY_ARG_SQL_SORT_ORDER),
        limit = bundle.getString(QUERY_ARG_SQL_LIMIT) ?: bundle.getString(QUERY_ARG_LIMIT),
    )
    if (!rewrite.changed) return null
    return Bundle(bundle).apply {
        rewrite.selectionArgs?.let { putStringArray(QUERY_ARG_SQL_SELECTION_ARGS, it) }
        rewrite.sortOrder?.let { putString(QUERY_ARG_SQL_SORT_ORDER, it) }
        remove(QUERY_ARG_SQL_LIMIT)
        remove(QUERY_ARG_LIMIT)
    }
}

private fun HookRuntime.logGboardQuery(
    source: String,
    selection: String?,
    sortOrder: String?,
    limit: String?,
) {
    if (gboardQueryLog.incrementAndGet() > 8) return
    bootLog(api, "Gboard query[$source]：selection=$selection；sortOrder=$sortOrder；limit=$limit")
}

private fun HookRuntime.logGboardRewrite(source: String, args: Array<Any?>) {
    if (gboardRewriteLog.incrementAndGet() > 8) return
    bootLog(api, "Gboard rewrite[$source]：selection=${args.getOrNull(2)}；sortOrder=${args.getOrNull(4)}")
}

private fun HookRuntime.logGboardCursor(source: String, cursor: Cursor) {
    if (gboardCursorLog.incrementAndGet() > 8) return
    bootLog(api, "Gboard cursor[$source]：count=${cursor.count}")
}

internal fun HookRuntime.installGboardUiProbe(apkPaths: List<String>) {
    val candidates = findMethodsByName(apkPaths, setOf("getItemCount", "getCount"))
        .filter { it.parameterTypes.isEmpty() && it.returnType == "I" }
    val preferred = candidates.filter {
        it.className.contains("clipboard", ignoreCase = true) ||
            it.className.contains("adapter", ignoreCase = true)
    }
    val selected = (if (preferred.isNotEmpty()) preferred else candidates).take(40)
    var installed = 0
    for (ref in selected) {
        runCatchingNonFatal {
            val target = resolveMethod(loader, ref)
            if (!Modifier.isAbstract(target.modifiers)) {
                hook(target) { chain ->
                    val count = chain.proceed()
                    if (count is Int) {
                        if (gboardUiLog.incrementAndGet() <= 40) {
                            bootLog(api, "Gboard UI[${ref.className}#${ref.methodName}]：count=$count")
                        }
                    }
                    count
                }
                installed++
            }
        }.onFailure {
            bootLog(api, "Gboard UI 跳过：${ref.className}#${ref.methodName}")
        }
    }
    check(installed > 0) { "Gboard UI 候选 ${candidates.size} 个，可安装 0 个" }
    bootLog(api, "Gboard UI 探针：${installed}/${candidates.size} 个")
}

internal fun HookRuntime.installGboardLayoutProbe(apkPaths: List<String>) {
    val refs = findMethodsByName(apkPaths, setOf("getView", "getItemViewType", "getViewTypeCount"))
        .filter { it.className == "ainc" || it.className.endsWith(".ainc") }
    if (refs.isEmpty()) {
        bootLog(api, "Gboard layout 跳过：未找到 ainc 布局方法")
        return
    }
    var installed = 0
    for (ref in refs.take(12)) {
        runCatchingNonFatal {
            val target = resolveMethod(loader, ref)
            if (!Modifier.isAbstract(target.modifiers)) {
                hook(target) { chain ->
                    val result = chain.proceed()
                    if (gboardLayoutLog.incrementAndGet() <= 60) {
                        val position = chain.args.getOrNull(0) as? Int
                        bootLog(
                            api,
                            "Gboard layout[${ref.className}#${ref.methodName}]：" +
                                "arg0=$position result=${result?.javaClass?.name ?: "null"}",
                        )
                    }
                    result
                }
                installed++
            }
        }.onFailure {
            bootLog(api, "Gboard layout 跳过：${ref.className}#${ref.methodName}")
        }
    }
    bootLog(api, "Gboard layout 探针：${installed}/${refs.size} 个")
}

internal fun HookRuntime.installGboardConfig(apkPaths: List<String>) {
    val matches = findMethods(apkPaths, setOf("Invalid flag: ")) {
        it.returnType == "Ljava/lang/Object;"
    }
    check(matches.size == 1) { "Gboard readConfig 候选数为 ${matches.size}，拒绝猜测" }
    val target = resolveMethod(loader, matches.single())
    val flagField = field(target.declaringClass, "a")
    check(flagField.type == String::class.java) { "Gboard flag 字段类型变化：${flagField.type.name}" }
    hook(target) { chain ->
        val flag = chain.thisObject?.let { flagField.get(it) as? String }
        val result = chain.proceed()
        if (flag != null && flag in CLIPBOARD_FLAGS && gboardConfigLog.incrementAndGet() <= 8) {
            bootLog(api, "Gboard config：$flag -> $result")
        }
        result
    }
}

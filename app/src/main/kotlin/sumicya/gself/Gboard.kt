package sumicya.gself

import android.net.Uri
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

private const val CLIPBOARD_PROVIDER =
    "com.google.android.apps.inputmethod.libs.clipboard.ClipboardContentProvider"
private val CLIPBOARD_FLAGS = setOf(
    "enable_clipboard_entity_extraction",
    "enable_clipboard_query_refactoring",
)

internal fun HookRuntime.installGboardQuery() {
    val provider = type(CLIPBOARD_PROVIDER)
    val target = method(provider, "query") {
        it.parameterTypes.contentEquals(
            arrayOf(
                Uri::class.java, Array<String>::class.java, String::class.java,
                Array<String>::class.java, String::class.java,
            ),
        )
    }
    hook(target) { chain ->
        val rewritten = rewriteClipboardQueryArgs(chain.args)
        if (rewritten == null) chain.proceed() else chain.proceed(rewritten)
    }
}

internal fun HookRuntime.installGboardConfig() {
    DexKitLibrary.load()
    DexKitBridge.create(loader, true).use { bridge ->
        val matches = bridge.findMethod(
            FindMethod.create().matcher(
                MethodMatcher.create().usingStrings("Invalid flag: ").returnType(Any::class.java),
            ),
        )
        check(matches.size == 1) { "Gboard readConfig 候选数为 ${matches.size}，拒绝猜测" }
        val target = matches.single().getMethodInstance(loader)
        val flagField = field(target.declaringClass, "a")
        check(flagField.type == String::class.java) { "Gboard flag 字段类型变化：${flagField.type.name}" }
        hook(target) { chain ->
            val flag = chain.thisObject?.let { flagField.get(it) as? String }
            if (flag != null && flag in CLIPBOARD_FLAGS) false else chain.proceed()
        }
    }
}

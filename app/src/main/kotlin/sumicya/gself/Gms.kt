package sumicya.gself

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.util.Collections
import java.util.WeakHashMap

internal object PasskeyHook {
    private val lock = Any()
    private val assertedOrigins = Collections.synchronizedMap(WeakHashMap<Any, String>())
    @Volatile private var installed = false

    fun install(runtime: HookRuntime, apkPath: String) = synchronized(lock) {
        if (installed) return
        require(apkPath.isNotBlank()) { "GMS APK 路径为空" }
        DexKitLibrary.load()

        val resolver = DexKitBridge.create(apkPath).use { bridge ->
            fun find(vararg strings: String) = bridge.findMethod(
                FindMethod.create().matcher(
                    MethodMatcher.create()
                        .returnType(String::class.java)
                        .paramTypes(String::class.java)
                        .usingStrings(*strings),
                ),
            )
            val matches = preferPrimaryDexCandidates(
                find("privilegedAllowlist", "apps", "cert_fingerprint_sha256"),
                find("privilegedAllowlist", "privilegedAllowlist must be formatted properly"),
            )
            check(matches.size == 1) { "允许列表来源解析器候选数为 ${matches.size}，拒绝猜测" }
            matches.single().getMethodInstance(runtime.loader).apply { isAccessible = true }
        }
        check(!java.lang.reflect.Modifier.isStatic(resolver.modifiers)) {
            "允许列表来源解析器不是实例方法，无法关联 origin"
        }

        val constructors = resolver.declaringClass.declaredConstructors.mapNotNull { constructor ->
            val index = originArgIndex(constructor.parameterTypes)
            if (index > 0) constructor.apply { isAccessible = true } to index else null
        }
        check(constructors.isNotEmpty()) { "来源解析器类中没有可识别的 origin 构造器" }

        val handles = ArrayList<io.github.libxposed.api.XposedInterface.HookHandle>(constructors.size + 1)
        try {
            handles += runtime.hook(resolver) { chain ->
                assertedOrigins[chain.thisObject] ?: chain.proceed()
            }
            for ((constructor, index) in constructors) {
                handles += runtime.hook(constructor) { chain ->
                    chain.proceed()
                    val instance = chain.thisObject
                    val origin = chain.args.getOrNull(index) as? String
                    if (instance != null && !origin.isNullOrEmpty()) assertedOrigins[instance] = origin
                    null
                }
            }
            installed = true
            bootLog(runtime.api, "通行密钥解限 Hook 已安装（origin 构造器 ${constructors.size} 个）")
        } catch (error: Throwable) {
            handles.forEach { runCatching { it.unhook() } }
            throw error
        }
    }
}

internal fun originArgIndex(parameterTypes: Array<out Class<*>>): Int {
    if (parameterTypes.firstOrNull() != String::class.java) return -1
    val candidates = parameterTypes.indices.filter { it > 0 && parameterTypes[it] == String::class.java }
    return candidates.singleOrNull() ?: -1
}

internal object DexKitLibrary {
    @Volatile private var loaded = false

    @Synchronized
    fun load() {
        if (loaded) return
        System.loadLibrary("dexkit")
        loaded = true
    }
}

internal fun <T> preferPrimaryDexCandidates(primary: List<T>, fallback: List<T>): List<T> =
    if (primary.isEmpty()) fallback else primary

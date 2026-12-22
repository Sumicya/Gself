package sumicya.gself

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher

private val passkeyLock = Any()
private val assertedOrigins = WeakIdentityMap<Any, String>()
@Volatile private var passkeyInstalled = false

internal fun HookRuntime.installPasskey(apkPath: String) = synchronized(passkeyLock) {
    if (passkeyInstalled) return
    require(apkPath.isNotBlank()) { "GMS APK 路径为空" }
    DexKitLibrary.load()

    val resolver = locatePasskeyResolver(apkPath)
    check(!Modifier.isStatic(resolver.modifiers)) {
        "允许列表来源解析器不是实例方法，无法关联 origin"
    }
    val constructors = resolver.declaringClass.declaredConstructors.mapNotNull { constructor ->
        val index = originArgIndex(constructor.parameterTypes)
        if (index > 0) constructor.apply { isAccessible = true } to index else null
    }
    check(constructors.isNotEmpty()) { "来源解析器类中没有可识别的 origin 构造器" }

    transaction {
        hook(resolver) { chain ->
            chain.thisObject?.let { assertedOrigins[it] } ?: chain.proceed()
        }
        for ((constructor, index) in constructors) {
            hook(constructor) { chain ->
                chain.proceed()
                val instance = chain.thisObject
                val origin = chain.args.getOrNull(index) as? String
                if (instance != null && !origin.isNullOrEmpty()) assertedOrigins.put(instance, origin)
                null
            }
        }
    }
    passkeyInstalled = true
    bootLog(api, "通行密钥解限 Hook 已安装（origin 构造器 ${constructors.size} 个）")
}

private fun HookRuntime.locatePasskeyResolver(apkPath: String): Method =
    DexKitBridge.create(apkPath).use { bridge ->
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
        matches.single().getMethodInstance(loader).apply { isAccessible = true }
    }

internal fun originArgIndex(parameterTypes: Array<out Class<*>>): Int {
    if (parameterTypes.firstOrNull() != String::class.java) return -1
    val candidates = parameterTypes.indices.filter { it > 0 && parameterTypes[it] == String::class.java }
    return candidates.singleOrNull() ?: -1
}

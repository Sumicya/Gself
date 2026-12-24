package sumicya.gself

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

private val passkeyLock = Any()
private val assertedOrigins = WeakIdentityMap<Any, String>()
private val passkeyHitLog = AtomicBoolean()
@Volatile private var passkeyInstalled = false

private val PASSKEY_PRIMARY = setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256")
private val PASSKEY_ALT = setOf("privilegedAllowlist", "cert_fingerprint_sha256")
private val PASSKEY_FALLBACK =
    setOf("privilegedAllowlist", "privilegedAllowlist must be formatted properly")
private val PASSKEY_ERROR = setOf("privilegedAllowlist must be formatted properly")
private val PASSKEY_SIGNATURE: (DexMethodRef) -> Boolean = {
    it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
}

internal fun HookRuntime.installPasskey(apkPaths: List<String>) = synchronized(passkeyLock) {
    if (passkeyInstalled) return
    require(apkPaths.isNotEmpty()) { "GMS APK 路径为空" }

    val (resolver, label) = locatePasskeyResolver(apkPaths)
    check(!Modifier.isStatic(resolver.modifiers)) {
        "允许列表来源解析器不是实例方法，无法关联 origin"
    }
    // error 标签只找到错误字符串，无法区分同类里的哪个方法；把同类同签名的实例方法一起挂上。
    val resolvers = if (label == "error") {
        passkeyClassResolvers(apkPaths, resolver.declaringClass.name).ifEmpty { listOf(resolver) }
    } else {
        listOf(resolver)
    }
    bootLog(api, "通行密钥候选方法：${resolvers.size} 个")
    val constructors = resolver.declaringClass.declaredConstructors.mapNotNull { constructor ->
        val index = originArgIndex(constructor.parameterTypes)
        if (index > 0) constructor.apply { isAccessible = true } to index else null
    }
    check(constructors.isNotEmpty()) { "来源解析器类中可识别的 origin 构造器为空" }
    bootLog(api, "通行密钥 origin 构造器：${constructors.size} 个")

    transaction {
        for (candidate in resolvers) {
            hook(candidate) { chain ->
                val origin = chain.thisObject?.let { assertedOrigins[it] }
                if (origin == null) {
                    chain.proceed()
                } else {
                    if (passkeyHitLog.compareAndSet(false, true)) {
                        bootLog(api, "通行密钥解析器首次命中")
                    }
                    origin
                }
            }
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

private fun HookRuntime.passkeyClassResolvers(apkPaths: List<String>, className: String): List<Method> =
    findMethods(apkPaths, emptySet()) {
        it.className == className &&
            it.returnType == "Ljava/lang/String;" &&
            it.parameterTypes == listOf("Ljava/lang/String;")
    }.mapNotNull { ref ->
        runCatchingNonFatal { resolveMethod(loader, ref) }.getOrNull()
    }.filter { !Modifier.isAbstract(it.modifiers) }

private fun HookRuntime.locatePasskeyResolver(apkPaths: List<String>): Pair<Method, String> {
    val primary = findMethods(apkPaths, PASSKEY_PRIMARY, PASSKEY_SIGNATURE)
    val alt = if (primary.isEmpty()) {
        findMethods(apkPaths, PASSKEY_ALT, PASSKEY_SIGNATURE)
    } else {
        emptyList()
    }
    val first = preferPrimaryDexCandidates(primary, alt)
    val fallback = if (first.isEmpty()) {
        findMethods(apkPaths, PASSKEY_FALLBACK, PASSKEY_SIGNATURE)
    } else {
        emptyList()
    }
    val errorOnly = if (first.isEmpty() && fallback.isEmpty()) {
        findMethods(apkPaths, PASSKEY_ERROR, PASSKEY_SIGNATURE)
    } else {
        emptyList()
    }
    val matches = preferPrimaryDexCandidates(first, preferPrimaryDexCandidates(fallback, errorOnly))
    val label = when {
        primary.isNotEmpty() -> "primary"
        alt.isNotEmpty() -> "alt"
        fallback.isNotEmpty() -> "fallback"
        errorOnly.isNotEmpty() -> "error"
        else -> "none"
    }
    bootLog(api, "通行密钥 DEX 候选：$label=${matches.size}，APK=${apkPaths.size}")
    check(matches.size == 1) { "允许列表来源解析器候选数为 ${matches.size}（$label），拒绝猜测" }
    val resolver = resolveMethod(loader, matches.single())
    bootLog(api, "通行密钥解析器：${resolver.declaringClass.name}#${resolver.name}")
    return resolver to label
}

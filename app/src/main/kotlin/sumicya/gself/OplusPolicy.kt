package sumicya.gself

import java.lang.reflect.Method

internal const val FIREWALL_REJECT = 2

internal fun selectUnfreezeMethod(methods: Array<Method>, workSourceType: Class<*>): Method? {
    val intType = Int::class.javaPrimitiveType!!
    val four = methods.filter {
        it.name == "unfreezeIfNeed" &&
            it.parameterTypes.contentEquals(arrayOf(intType, workSourceType, String::class.java, String::class.java))
    }
    if (four.size == 1) return four.single()
    if (four.size > 1) return null
    val three = methods.filter {
        it.name == "unfreezeIfNeed" &&
            it.parameterTypes.contentEquals(arrayOf(intType, workSourceType, String::class.java))
    }
    return three.singleOrNull()
}

internal fun selectGoogleRestrictionChecks(methods: Array<Method>): List<Method> =
    methods.filter {
        it.name == "isGoogleRestricInfoOn" &&
            it.returnType == Boolean::class.javaPrimitiveType &&
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType!!))
    }

internal fun firewallRejectLogAllowed(gate: LogGate): Boolean = gate.hit() > 0

internal fun shouldDropGoogleFirewallReject(
    uid: Int,
    rule: Int,
    googleAppIds: Set<Int>,
    batterySwitchesUnavailable: Boolean,
): Boolean =
    batterySwitchesUnavailable && rule == FIREWALL_REJECT && uid >= 0 &&
        uid % ANDROID_USER_RANGE in googleAppIds

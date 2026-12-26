package sumicya.gself

import java.lang.reflect.Method

internal const val FIREWALL_REJECT = 2

internal fun selectUnfreezeMethod(methods: Array<Method>, workSourceType: Class<*>): Method? {
    val intType = Int::class.javaPrimitiveType!!
    val fourArgs = arrayOf(intType, workSourceType, String::class.java, String::class.java)
    val threeArgs = arrayOf(intType, workSourceType, String::class.java)
    var foundFour: Method? = null
    var foundThree: Method? = null
    var threeCount = 0
    for (method in methods) {
        if (method.name != "unfreezeIfNeed") continue
        val params = method.parameterTypes
        if (params.contentEquals(fourArgs)) {
            if (foundFour != null) return null
            foundFour = method
        } else if (params.contentEquals(threeArgs)) {
            threeCount++
            foundThree = method
        }
    }
    return foundFour ?: if (threeCount == 1) foundThree else null
}

internal fun selectGoogleRestrictionChecks(methods: Array<Method>): List<Method> {
    val expected = arrayOf<Class<*>>(Int::class.javaPrimitiveType!!)
    return methods.filter {
        it.name == "isGoogleRestricInfoOn" &&
            it.returnType == Boolean::class.javaPrimitiveType &&
            it.parameterTypes.contentEquals(expected)
    }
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

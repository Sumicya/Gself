package sumicya.gself

internal fun originArgIndex(parameterTypes: Array<out Class<*>>): Int {
    if (parameterTypes.firstOrNull() != String::class.java) return -1
    val candidates = parameterTypes.indices.filter { it > 0 && parameterTypes[it] == String::class.java }
    return candidates.singleOrNull() ?: -1
}

internal fun <T> preferPrimaryDexCandidates(primary: List<T>, fallback: List<T>): List<T> =
    if (primary.isEmpty()) fallback else primary

package sumicya.gself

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

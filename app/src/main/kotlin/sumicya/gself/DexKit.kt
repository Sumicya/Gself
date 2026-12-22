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

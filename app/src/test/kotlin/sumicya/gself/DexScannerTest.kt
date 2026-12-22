package sumicya.gself

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DexScannerTest {
    private val dex: ByteArray by lazy {
        javaClass.getResourceAsStream("/passkey-test.dex")!!.use { it.readBytes() }
    }

    @Test
    fun findsPasskeyResolverByStringsAndSignature() {
        val matches = findMethodsInDex(
            dex,
            setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256"),
        ) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
        assertEquals("test.Resolver", matches.single().className)
        assertEquals("resolve", matches.single().methodName)
    }

    @Test
    fun findsGboardFlagReaderByStringAndReturnType() {
        val matches = findMethodsInDex(dex, setOf("Invalid flag: ")) {
            it.returnType == "Ljava/lang/Object;"
        }
        assertEquals(1, matches.size)
        assertEquals("readConfig", matches.single().methodName)
    }
}

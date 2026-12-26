package sumicya.gself

import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DexScannerTest {
    private val dex: ByteArray by lazy {
        javaClass.getResourceAsStream("/passkey-test.dex")!!.use { it.readBytes() }
    }

    private fun withZip(vararg entries: Pair<String, ByteArray>, block: (String) -> Unit) {
        val zip = Files.createTempFile("gself-dex", ".apk").toFile()
        try {
            ZipOutputStream(zip.outputStream()).use { out ->
                for ((name, bytes) in entries) {
                    out.putNextEntry(ZipEntry(name))
                    out.write(bytes)
                    out.closeEntry()
                }
            }
            block(zip.absolutePath)
        } finally {
            zip.delete()
        }
    }

    private fun scanDex(
        requiredStrings: Set<String>,
        accept: (DexMethodRef) -> Boolean = { true },
    ): List<DexMethodRef> {
        var found: List<DexMethodRef> = emptyList()
        withZip("classes.dex" to dex) { path ->
            found = findMethodsByTiers(listOf(path), listOf(requiredStrings), accept).single()
        }
        return found
    }

    @Test
    fun findsPasskeyResolverByStringsAndSignature() {
        val matches = scanDex(setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256")) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
        assertEquals("test.Resolver", matches.single().className)
        assertEquals("resolve", matches.single().methodName)
    }

    @Test
    fun findsMethodByStringAndReturnType() {
        val matches = scanDex(setOf("Invalid flag: ")) {
            it.returnType == "Ljava/lang/Object;"
        }
        assertEquals(1, matches.size)
        assertEquals("readConfig", matches.single().methodName)
    }

    @Test
    fun findsMethodsByNameWithoutStringFilter() {
        val matches = scanDex(emptySet()) { it.methodName == "readConfig" }
        assertEquals(1, matches.size)
        assertEquals("readConfig", matches.single().methodName)
    }

    @Test
    fun returnsEmptyWhenRequiredStringMissing() {
        assertTrue(scanDex(setOf("not-present")).isEmpty())
    }

    @Test
    fun findsMethodsInZipAndSkipsMissingPath() {
        withZip("classes.dex" to dex) { path ->
            val matches = findMethodsByTiers(
                listOf(path, "/definitely/missing.apk"),
                listOf(setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256")),
            ) {
                it.returnType == "Ljava/lang/String;" &&
                    it.parameterTypes == listOf("Ljava/lang/String;")
            }.single()
            assertEquals(1, matches.size)
            assertEquals("test.Resolver", matches.single().className)
        }
    }

    @Test
    fun deduplicatesTheSameDexAcrossSplitEntries() {
        withZip("classes.dex" to dex, "classes2.dex" to dex) { path ->
            val matches = findMethodsByTiers(
                listOf(path),
                listOf(setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256")),
            ) {
                it.returnType == "Ljava/lang/String;" &&
                    it.parameterTypes == listOf("Ljava/lang/String;")
            }.single()
            assertEquals(1, matches.size)
        }
    }

    @Test
    fun findsPasskeyResolverWithoutTheAppsString() {
        val matches = scanDex(setOf("privilegedAllowlist", "cert_fingerprint_sha256")) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
    }

    @Test
    fun findsPasskeyResolverByErrorStringAlone() {
        val matches = scanDex(setOf("privilegedAllowlist must be formatted properly")) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
    }

    @Test
    fun prefersHigherTierAcrossTiersInSinglePass() {
        withZip("classes.dex" to dex) { path ->
            val tiers = findMethodsByTiers(
                listOf(path),
                listOf(
                    setOf("not-present"),
                    setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256"),
                    setOf("privilegedAllowlist must be formatted properly"),
                ),
            ) {
                it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
            }
            assertTrue(tiers[0].isEmpty())
            assertEquals(1, tiers[1].size)
            assertTrue(tiers[2].isEmpty())
        }
    }

    @Test
    fun rejectsSubstringThatIsNotStandaloneDexString() {
        assertTrue(scanDex(setOf("privilegedAllow")).isEmpty())
    }

    @Test
    fun resolvesMethodByDescriptor() {
        val method = resolveMethod(
            SampleTarget::class.java.classLoader!!,
            DexMethodRef(
                "sumicya.gself.SampleTarget",
                "resolve",
                "Ljava/lang/String;",
                listOf("Ljava/lang/String;"),
            ),
        )
        assertEquals("resolve", method.name)
        assertEquals(String::class.java, method.returnType)
    }
}

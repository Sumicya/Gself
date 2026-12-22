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

    @Test
    fun findsMethodsByNameWithoutStringFilter() {
        val matches = findMethodsInDex(dex, emptySet()) { it.methodName == "readConfig" }
        assertEquals(1, matches.size)
        assertEquals("readConfig", matches.single().methodName)
    }

    @Test
    fun returnsEmptyWhenRequiredStringMissing() {
        assertTrue(findMethodsInDex(dex, setOf("not-present")).isEmpty())
    }

    @Test
    fun findsMethodsInZipAndSkipsMissingPath() {
        val zip = Files.createTempFile("gself-dex", ".apk").toFile()
        try {
            ZipOutputStream(zip.outputStream()).use { out ->
                out.putNextEntry(ZipEntry("classes.dex"))
                out.write(dex)
                out.closeEntry()
            }
            val matches = findMethods(
                listOf(zip.absolutePath, "/definitely/missing.apk"),
                setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256"),
            ) {
                it.returnType == "Ljava/lang/String;" &&
                    it.parameterTypes == listOf("Ljava/lang/String;")
            }
            assertEquals(1, matches.size)
            assertEquals("test.Resolver", matches.single().className)
        } finally {
            zip.delete()
        }
    }

    @Test
    fun deduplicatesTheSameDexAcrossSplitEntries() {
        val zip = Files.createTempFile("gself-dex-dup", ".apk").toFile()
        try {
            ZipOutputStream(zip.outputStream()).use { out ->
                for (name in listOf("classes.dex", "classes2.dex")) {
                    out.putNextEntry(ZipEntry(name))
                    out.write(dex)
                    out.closeEntry()
                }
            }
            val matches = findMethods(
                listOf(zip.absolutePath),
                setOf("privilegedAllowlist", "apps", "cert_fingerprint_sha256"),
            ) {
                it.returnType == "Ljava/lang/String;" &&
                    it.parameterTypes == listOf("Ljava/lang/String;")
            }
            assertEquals(1, matches.size)
        } finally {
            zip.delete()
        }
    }

    @Test
    fun findsPasskeyResolverWithoutTheAppsString() {
        val matches = findMethodsInDex(
            dex,
            setOf("privilegedAllowlist", "cert_fingerprint_sha256"),
        ) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
    }

    @Test
    fun findsPasskeyResolverByErrorStringAlone() {
        val matches = findMethodsInDex(
            dex,
            setOf("privilegedAllowlist must be formatted properly"),
        ) {
            it.returnType == "Ljava/lang/String;" && it.parameterTypes == listOf("Ljava/lang/String;")
        }
        assertEquals(1, matches.size)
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

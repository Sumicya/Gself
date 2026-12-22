package sumicya.gself

import java.lang.reflect.Method
import java.util.zip.ZipFile

private val CLASS_DEX = Regex("classes\\d*\\.dex")

internal data class DexMethodRef(
    val className: String,
    val methodName: String,
    val returnType: String,
    val parameterTypes: List<String>,
)

internal fun findMethods(
    apkPaths: List<String>,
    requiredStrings: Set<String>,
    accept: (DexMethodRef) -> Boolean = { true },
): List<DexMethodRef> {
    val result = ArrayList<DexMethodRef>()
    for (apkPath in apkPaths.distinct()) {
        try {
            ZipFile(apkPath).use { zip ->
                val entries = zip.entries().asSequence()
                    .filter { it.name.matches(CLASS_DEX) }
                    .sortedBy { it.name }
                    .toList()
                for (entry in entries) {
                    val dex = zip.getInputStream(entry).use { it.readBytes() }
                    result += try {
                        findMethodsInDex(dex, requiredStrings, accept)
                    } catch (error: Throwable) {
                        if (error is VirtualMachineError || error is ThreadDeath) throw error
                        emptyList()
                    }
                }
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
        }
    }
    return result.distinct()
}

internal fun findMethodsByName(
    apkPaths: List<String>,
    names: Set<String>,
): List<DexMethodRef> = findMethods(apkPaths, emptySet()) { it.methodName in names }

internal fun findMethodsInDex(
    dex: ByteArray,
    requiredStrings: Set<String>,
    accept: (DexMethodRef) -> Boolean = { true },
): List<DexMethodRef> {
    if (dex.size < 112 || !dex.hasDexMagic()) return emptyList()
    if (requiredStrings.any { !dex.containsAscii(it) }) return emptyList()

    // DEX header offsets: string_ids(0x38), type_ids(0x40), proto_ids(0x48),
    // method_ids(0x58), class_defs(0x60); 112 bytes is the fixed header size.
    val stringIdsSize = dex.u4(0x38)
    val stringIdsOff = dex.u4(0x3C)
    val typeIdsSize = dex.u4(0x40)
    val typeIdsOff = dex.u4(0x44)
    val protoIdsSize = dex.u4(0x48)
    val protoIdsOff = dex.u4(0x4C)
    val methodIdsSize = dex.u4(0x58)
    val methodIdsOff = dex.u4(0x5C)
    val classDefsSize = dex.u4(0x60)
    val classDefsOff = dex.u4(0x64)

    val strings = Array(stringIdsSize) { index -> dex.readString(dex.u4(stringIdsOff + index * 4)) }

    val types = Array(typeIdsSize) { index -> strings[dex.u4(typeIdsOff + index * 4)] }
    val protos = arrayOfNulls<DexProto>(protoIdsSize)
    for (index in 0 until protoIdsSize) {
        val base = protoIdsOff + index * 12
        val returnType = types[dex.u4(base + 4)]
        val parametersOff = dex.u4(base + 8)
        val parameters = if (parametersOff == 0) emptyList() else {
            val count = dex.u4(parametersOff)
            (0 until count).map { types[dex.u2(parametersOff + 4 + it * 2)] }
        }
        protos[index] = DexProto(returnType, parameters)
    }
    val methodIds = Array(methodIdsSize) { index ->
        val base = methodIdsOff + index * 8
        DexMethodId(dex.u2(base), dex.u2(base + 2), strings[dex.u4(base + 4)])
    }

    val result = ArrayList<DexMethodRef>()
    for (classIndex in 0 until classDefsSize) {
        val base = classDefsOff + classIndex * 32
        val classDataOff = dex.u4(base + 24)
        if (classDataOff == 0) continue
        var cursor = classDataOff
        val staticFields = dex.uleb128(cursor).also { cursor = it.next }.value
        val instanceFields = dex.uleb128(cursor).also { cursor = it.next }.value
        val directMethods = dex.uleb128(cursor).also { cursor = it.next }.value
        val virtualMethods = dex.uleb128(cursor).also { cursor = it.next }.value

        repeat(staticFields) {
            cursor = dex.uleb128(cursor).next
            cursor = dex.uleb128(cursor).next
        }
        repeat(instanceFields) {
            cursor = dex.uleb128(cursor).next
            cursor = dex.uleb128(cursor).next
        }
        var methodIndex = 0
        repeat(directMethods) {
            val diff = dex.uleb128(cursor)
            cursor = diff.next
            methodIndex += diff.value
            cursor = dex.uleb128(cursor).next
            val codeOff = dex.uleb128(cursor)
            cursor = codeOff.next
            if (codeOff.value != 0) {
                collectMethod(
                    dex, methodIndex, codeOff.value,
                    strings, types, protos, methodIds, requiredStrings, accept, result,
                )
            }
        }
        methodIndex = 0
        repeat(virtualMethods) {
            val diff = dex.uleb128(cursor)
            cursor = diff.next
            methodIndex += diff.value
            cursor = dex.uleb128(cursor).next
            val codeOff = dex.uleb128(cursor)
            cursor = codeOff.next
            if (codeOff.value != 0) {
                collectMethod(
                    dex, methodIndex, codeOff.value,
                    strings, types, protos, methodIds, requiredStrings, accept, result,
                )
            }
        }
    }
    return result
}

private fun collectMethod(
    dex: ByteArray,
    methodIndex: Int,
    codeOff: Int,
    strings: Array<String>,
    types: Array<String>,
    protos: Array<DexProto?>,
    methodIds: Array<DexMethodId>,
    requiredStrings: Set<String>,
    accept: (DexMethodRef) -> Boolean,
    result: MutableList<DexMethodRef>,
) {
    val method = methodIds.getOrNull(methodIndex) ?: return
    val proto = protos.getOrNull(method.protoIdx) ?: return
    val className = types.getOrNull(method.classIdx)?.let(::descriptorToClassName) ?: return
    val ref = DexMethodRef(className, method.name, proto.returnType, proto.parameters)
    if (!accept(ref)) return
    if (requiredStrings.isNotEmpty()) {
        val usedStrings = dex.constStringIndices(codeOff).mapNotNullTo(HashSet()) { strings.getOrNull(it) }
        if (!usedStrings.containsAll(requiredStrings)) return
    }
    result += ref
}

internal fun resolveMethod(loader: ClassLoader, ref: DexMethodRef): Method {
    val owner = Class.forName(ref.className, false, loader)
    val parameters = ref.parameterTypes.map { descriptorToClass(it, loader) }.toTypedArray()
    val method = owner.getDeclaredMethod(ref.methodName, *parameters)
    method.isAccessible = true
    return method
}

private fun descriptorToClass(descriptor: String, loader: ClassLoader): Class<*> = when (descriptor) {
    "V" -> Void.TYPE
    "Z" -> Boolean::class.javaPrimitiveType!!
    "B" -> Byte::class.javaPrimitiveType!!
    "S" -> Short::class.javaPrimitiveType!!
    "C" -> Char::class.javaPrimitiveType!!
    "I" -> Int::class.javaPrimitiveType!!
    "J" -> Long::class.javaPrimitiveType!!
    "F" -> Float::class.javaPrimitiveType!!
    "D" -> Double::class.javaPrimitiveType!!
    else -> Class.forName(
        if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
            descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        } else {
            descriptor.replace('/', '.')
        },
        false,
        loader,
    )
}

private fun descriptorToClassName(descriptor: String): String =
    if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
        descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    } else {
        descriptor
    }

private data class DexProto(val returnType: String, val parameters: List<String>)
private data class DexMethodId(val classIdx: Int, val protoIdx: Int, val name: String)
private data class Uleb(val value: Int, val next: Int)

private fun ByteArray.containsAscii(target: String): Boolean {
    if (target.isEmpty()) return true
    val bytes = target.toByteArray(Charsets.UTF_8)
    outer@ for (index in 0..size - bytes.size) {
        if (this[index] != bytes[0]) continue@outer
        for (offset in 1 until bytes.size) {
            if (this[index + offset] != bytes[offset]) continue@outer
        }
        return true
    }
    return false
}

private fun ByteArray.hasDexMagic(): Boolean =
    this[0] == 'd'.code.toByte() && this[1] == 'e'.code.toByte() &&
        this[2] == 'x'.code.toByte() && this[3] == '\n'.code.toByte()

private fun ByteArray.u2(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.u4(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)

private fun ByteArray.uleb128(offset: Int): Uleb {
    var result = 0
    var shift = 0
    var cursor = offset
    while (cursor < size) {
        val byte = this[cursor].toInt() and 0xFF
        result = result or ((byte and 0x7F) shl shift)
        cursor++
        if (byte and 0x80 == 0) break
        shift += 7
    }
    return Uleb(result, cursor)
}

// DEX strings are MUTF-8. Class names and target strings are ASCII, so UTF-8
// decoding preserves every value this scanner compares.
private fun ByteArray.readString(offset: Int): String {
    var cursor = uleb128(offset).next
    val start = cursor
    while (cursor < size && this[cursor] != 0.toByte()) cursor++
    return String(this, start, cursor - start, Charsets.UTF_8)
}

// Scans every code unit; callers require a unique signature match, so operand
// bytes that happen to look like const-string cannot silently pick a wrong method.
private fun ByteArray.constStringIndices(codeOff: Int): Set<Int> {
    if (codeOff + 16 > size) return emptySet()
    val insnsSize = u4(codeOff + 12)
    val insnsOff = codeOff + 16
    if (insnsSize < 0 || insnsOff + insnsSize * 2 > size) return emptySet()
    val result = HashSet<Int>()
    var index = 0
    while (index < insnsSize) {
        when (u2(insnsOff + index * 2) and 0xFF) {
            0x1A -> if (index + 1 < insnsSize) result += u2(insnsOff + (index + 1) * 2)
            0x1B -> if (index + 2 < insnsSize) {
                result += u2(insnsOff + (index + 1) * 2) or
                    (u2(insnsOff + (index + 2) * 2) shl 16)
            }
        }
        index++
    }
    return result
}

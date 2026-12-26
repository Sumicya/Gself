package sumicya.gself

import java.lang.reflect.Method

// DEX 格式层：字节原语、ULEB128、字符串表读取、const-string 校验、描述符还原与候选方法反射还原。
// 不做扫描策略；分级扫描管线见 Dex.kt。

internal data class DexMethodRef(
    val className: String,
    val methodName: String,
    val returnType: String,
    val parameterTypes: List<String>,
)

internal data class DexProto(val returnType: String, val parameters: List<String>)

internal class DexCursor(private val dex: ByteArray) {
    var pos: Int = 0

    fun uleb128(): Int {
        var result = 0
        var shift = 0
        while (pos < dex.size) {
            val byte = dex[pos].toInt() and 0xFF
            result = result or ((byte and 0x7F) shl shift)
            pos++
            if (byte and 0x80 == 0) break
            shift += 7
        }
        return result
    }

    fun skipUleb128() {
        pos = dex.skipUleb128(pos)
    }
}

internal fun resolveMethod(loader: ClassLoader, ref: DexMethodRef): Method {
    val owner = Class.forName(ref.className, false, loader)
    val parameters = ref.parameterTypes.map { descriptorToClass(it, loader) }.toTypedArray()
    val method = owner.getDeclaredMethod(ref.methodName, *parameters)
    method.isAccessible = true
    return method
}

// 参数还原与 descriptorToClassName 不能合并：Class.forName 的数组二进制名是
// 「[Ljava.lang.String;」点号形式（JVM 21 实测），而 DEX 字符串比对要保留斜杠形式。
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

internal fun descriptorToClassName(descriptor: String): String =
    if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
        descriptor.substring(1, descriptor.length - 1).replace('/', '.')
    } else {
        descriptor
    }

internal fun ByteArray.containsBytes(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return true
    outer@ for (index in 0..size - bytes.size) {
        if (this[index] != bytes[0]) continue@outer
        for (offset in 1 until bytes.size) {
            if (this[index + offset] != bytes[offset]) continue@outer
        }
        return true
    }
    return false
}

internal fun ByteArray.matchesNullTerminated(offset: Int, target: ByteArray): Boolean {
    val end = offset + target.size
    if (end >= size || this[end] != 0.toByte()) return false
    for (i in target.indices) {
        if (this[offset + i] != target[i]) return false
    }
    return true
}

internal fun ByteArray.hasDexMagic(): Boolean =
    this[0] == 'd'.code.toByte() && this[1] == 'e'.code.toByte() &&
        this[2] == 'x'.code.toByte() && this[3] == '\n'.code.toByte()

internal fun ByteArray.u2(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

internal fun ByteArray.u4(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)

internal fun ByteArray.skipUleb128(offset: Int): Int {
    var cursor = offset
    while (cursor < size) {
        val byte = this[cursor].toInt() and 0xFF
        cursor++
        if (byte and 0x80 == 0) break
    }
    return cursor
}

// DEX strings are MUTF-8. Class names and target strings are ASCII, so UTF-8
// decoding preserves every value this scanner compares.
internal fun ByteArray.readString(offset: Int): String {
    val start = skipUleb128(offset)
    var cursor = start
    while (cursor < size && this[cursor] != 0.toByte()) cursor++
    return String(this, start, cursor - start, Charsets.UTF_8)
}

// Scans every code unit; callers require a unique signature match, so operand
// bytes that happen to look like const-string cannot silently pick a wrong method.
internal fun ByteArray.hasAllStringIds(codeOff: Int, targetIds: IntArray): Boolean {
    if (targetIds.isEmpty()) return true
    if (codeOff + 16 > size) return false
    val insnsSize = u4(codeOff + 12)
    val insnsOff = codeOff + 16
    if (insnsSize < 0 || insnsOff + insnsSize * 2 > size) return false
    val count = targetIds.size
    if (count == 1) {
        val target = targetIds[0]
        var index = 0
        while (index < insnsSize) {
            if (constStringIdAt(insnsOff, index, insnsSize) == target) return true
            index++
        }
        return false
    }
    if (count <= 31) {
        var seen = 0
        val full = (1 shl count) - 1
        var index = 0
        while (index < insnsSize) {
            val sid = constStringIdAt(insnsOff, index, insnsSize)
            if (sid >= 0) {
                for (i in 0 until count) {
                    if (targetIds[i] == sid) {
                        seen = seen or (1 shl i)
                        if (seen == full) return true
                    }
                }
            }
            index++
        }
        return false
    }
    val remaining = targetIds.toHashSet()
    var index = 0
    while (index < insnsSize) {
        val sid = constStringIdAt(insnsOff, index, insnsSize)
        if (sid >= 0 && remaining.remove(sid) && remaining.isEmpty()) return true
        index++
    }
    return false
}

private fun ByteArray.constStringIdAt(insnsOff: Int, index: Int, insnsSize: Int): Int =
    when (u2(insnsOff + index * 2) and 0xFF) {
        0x1A -> if (index + 1 < insnsSize) u2(insnsOff + (index + 1) * 2) else -1
        0x1B -> if (index + 2 < insnsSize) {
            u2(insnsOff + (index + 1) * 2) or (u2(insnsOff + (index + 2) * 2) shl 16)
        } else -1
        else -> -1
    }

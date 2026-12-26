package sumicya.gself

import java.lang.reflect.Method
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

private val CLASS_DEX = Regex("classes\\d*\\.dex")

internal data class DexMethodRef(
    val className: String,
    val methodName: String,
    val returnType: String,
    val parameterTypes: List<String>,
)

internal fun findMethodsByTiers(
    apkPaths: List<String>,
    tiers: List<Set<String>>,
    accept: (DexMethodRef) -> Boolean = { true },
): List<List<DexMethodRef>> {
    if (tiers.isEmpty()) return emptyList()
    val query = TierQuery(tiers)
    val tierResults = Array(tiers.size) { ArrayList<DexMethodRef>() }
    var bestTier = tiers.size
    for (apkPath in apkPaths.distinct()) {
        try {
            ZipFile(apkPath).use { zip ->
                val entries = zip.entries().asSequence()
                    .filter { it.name.matches(CLASS_DEX) }
                    .sortedBy { it.name }
                    .toList()
                for (entry in entries) {
                    val dex = readEntryBytes(zip, entry)
                    bestTier = try {
                        scanDexTiers(dex, query, accept, tierResults, bestTier)
                    } catch (error: Throwable) {
                        if (error is VirtualMachineError || error is ThreadDeath) throw error
                        bestTier
                    }
                }
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
        }
    }
    return tierResults.map { it.distinct() }
}

private class TierQuery(tiers: List<Set<String>>) {
    val uniqueBytes: Array<ByteArray>
    val tierStringSlots: Array<IntArray>

    init {
        val bytesList = ArrayList<ByteArray>()
        val slotByValue = HashMap<String, Int>()
        tierStringSlots = Array(tiers.size) { tierIndex ->
            val tier = tiers[tierIndex]
            val slots = IntArray(tier.size)
            var out = 0
            for (value in tier) {
                val existing = slotByValue[value]
                val slot = if (existing != null) {
                    existing
                } else {
                    val next = bytesList.size
                    bytesList += value.toByteArray(Charsets.UTF_8)
                    slotByValue[value] = next
                    next
                }
                slots[out++] = slot
            }
            slots
        }
        uniqueBytes = bytesList.toTypedArray()
    }
}

private fun scanDexTiers(
    dex: ByteArray,
    query: TierQuery,
    accept: (DexMethodRef) -> Boolean,
    tierResults: Array<ArrayList<DexMethodRef>>,
    currentBest: Int,
): Int {
    if (dex.size < 112 || !dex.hasDexMagic()) return currentBest
    val limit = minOf(currentBest, query.tierStringSlots.lastIndex)
    val tierActive = BooleanArray(limit + 1)
    val neededString = BooleanArray(query.uniqueBytes.size)
    val byteState = ByteArray(query.uniqueBytes.size)
    var anyActive = false
    for (t in 0..limit) {
        val slots = query.tierStringSlots[t]
        var ok = true
        for (slot in slots) {
            var state = byteState[slot]
            if (state == 0.toByte()) {
                state = if (dex.containsBytes(query.uniqueBytes[slot])) 2 else 1
                byteState[slot] = state
            }
            if (state != 2.toByte()) {
                ok = false
                break
            }
        }
        if (ok) {
            tierActive[t] = true
            anyActive = true
            for (slot in slots) neededString[slot] = true
        }
    }
    if (!anyActive) return currentBest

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

    val foundId = IntArray(query.uniqueBytes.size) { -1 }
    var remaining = neededString.count { it }
    if (remaining > 0) {
        for (idx in 0 until stringIdsSize) {
            val start = dex.skipUleb128(dex.u4(stringIdsOff + idx * 4))
            for (slot in neededString.indices) {
                if (neededString[slot] && foundId[slot] < 0 && dex.matchesNullTerminated(start, query.uniqueBytes[slot])) {
                    foundId[slot] = idx
                    remaining--
                }
            }
            if (remaining == 0) break
        }
    }

    val tierTargetIds = Array(limit + 1) { t ->
        if (!tierActive[t]) {
            IntArray(0)
        } else {
            val slots = query.tierStringSlots[t]
            val ids = IntArray(slots.size)
            for (i in slots.indices) {
                val id = foundId[slots[i]]
                if (id < 0) {
                    tierActive[t] = false
                    break
                }
                ids[i] = id
            }
            ids
        }
    }
    if (tierActive.none { it }) return currentBest

    val strings = arrayOfNulls<String>(stringIdsSize)
    val types = arrayOfNulls<String>(typeIdsSize)
    val protos = arrayOfNulls<DexProto>(protoIdsSize)

    fun getString(idx: Int): String =
        strings[idx] ?: dex.readString(dex.u4(stringIdsOff + idx * 4)).also { strings[idx] = it }

    fun getType(idx: Int): String =
        types[idx] ?: getString(dex.u4(typeIdsOff + idx * 4)).also { types[idx] = it }

    fun getProto(idx: Int): DexProto = protos[idx] ?: run {
        val base = protoIdsOff + idx * 12
        val returnType = getType(dex.u4(base + 4))
        val parametersOff = dex.u4(base + 8)
        val parameters = if (parametersOff == 0) emptyList() else {
            val count = dex.u4(parametersOff)
            List(count) { getType(dex.u2(parametersOff + 4 + it * 2)) }
        }
        DexProto(returnType, parameters).also { protos[idx] = it }
    }

    var bestTier = currentBest
    val cursor = DexCursor(dex)
    for (classIndex in 0 until classDefsSize) {
        val classDataOff = dex.u4(classDefsOff + classIndex * 32 + 24)
        if (classDataOff == 0) continue
        cursor.pos = classDataOff
        val staticFields = cursor.uleb128()
        val instanceFields = cursor.uleb128()
        val directMethods = cursor.uleb128()
        val virtualMethods = cursor.uleb128()

        repeat(staticFields + instanceFields) {
            cursor.skipUleb128()
            cursor.skipUleb128()
        }
        repeat(2) { listIndex ->
            val count = if (listIndex == 0) directMethods else virtualMethods
            var methodIndex = 0
            repeat(count) {
                methodIndex += cursor.uleb128()
                cursor.skipUleb128()
                val codeOff = cursor.uleb128()
                if (codeOff == 0 || methodIndex !in 0 until methodIdsSize) return@repeat
                val mBase = methodIdsOff + methodIndex * 8
                val classIdx = dex.u2(mBase)
                val protoIdx = dex.u2(mBase + 2)
                val nameIdx = dex.u4(mBase + 4)
                if (classIdx !in 0 until typeIdsSize || protoIdx !in 0 until protoIdsSize || nameIdx !in 0 until stringIdsSize) {
                    return@repeat
                }
                val proto = getProto(protoIdx)
                val ref = DexMethodRef(descriptorToClassName(getType(classIdx)), getString(nameIdx), proto.returnType, proto.parameters)
                if (!accept(ref)) return@repeat
                val maxTier = minOf(bestTier, limit)
                for (t in 0..maxTier) {
                    if (!tierActive[t]) continue
                    if (dex.hasAllStringIds(codeOff, tierTargetIds[t])) {
                        tierResults[t] += ref
                        if (t < bestTier) {
                            bestTier = t
                            break
                        }
                    }
                }
            }
        }
    }
    return bestTier
}

private fun readEntryBytes(zip: ZipFile, entry: ZipEntry): ByteArray {
    val expected = entry.size
    return zip.getInputStream(entry).use { input ->
        if (expected in 1L..Int.MAX_VALUE.toLong()) {
            val size = expected.toInt()
            val buffer = ByteArray(size)
            var offset = 0
            while (offset < size) {
                val read = input.read(buffer, offset, size - offset)
                if (read < 0) break
                offset += read
            }
            if (offset == size) {
                val tail = input.read()
                if (tail < 0) buffer else buffer + byteArrayOf(tail.toByte()) + input.readBytes()
            } else {
                buffer.copyOf(offset)
            }
        } else {
            input.readBytes()
        }
    }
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

private class DexCursor(private val dex: ByteArray) {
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

private fun ByteArray.containsBytes(bytes: ByteArray): Boolean {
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

private fun ByteArray.matchesNullTerminated(offset: Int, target: ByteArray): Boolean {
    val end = offset + target.size
    if (end >= size || this[end] != 0.toByte()) return false
    for (i in target.indices) {
        if (this[offset + i] != target[i]) return false
    }
    return true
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

private fun ByteArray.skipUleb128(offset: Int): Int {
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
private fun ByteArray.readString(offset: Int): String {
    val start = skipUleb128(offset)
    var cursor = start
    while (cursor < size && this[cursor] != 0.toByte()) cursor++
    return String(this, start, cursor - start, Charsets.UTF_8)
}

// Scans every code unit; callers require a unique signature match, so operand
// bytes that happen to look like const-string cannot silently pick a wrong method.
private fun ByteArray.hasAllStringIds(codeOff: Int, targetIds: IntArray): Boolean {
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

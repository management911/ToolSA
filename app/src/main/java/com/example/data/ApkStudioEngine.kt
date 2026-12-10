package com.example.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// ==================== 1. DALVIK DEX DISASSEMBLER & ASSEMBLY PATCHER ====================

data class DexMethodDetail(
    val methodIdx: Int,
    val classDescriptor: String,
    val className: String,
    val methodName: String,
    val signature: String,
    val accessFlags: Int,
    val isDirect: Boolean,
    val codeOffset: Int,
    val insnsOffset: Int,
    val insnsSizeUnits: Int,
    val registersSize: Int,
    val insSize: Int,
    val outsSize: Int,
    val disassemblyLines: List<String>,
    val rawCodeHex: String
) {
    val displayTitle: String
        get() = "$className.$methodName$signature"
}

enum class DalvikPatchPreset(val labelAr: String, val labelEn: String) {
    FORCE_TRUE("إرجاع true دائماً", "Force Return true"),
    FORCE_FALSE("إرجاع false دائماً", "Force Return false"),
    FORCE_VOID("إفراغ الدالة (return-void)", "Bypass (return-void)"),
    FORCE_NULL("إرجاع null دائماً", "Force Return null"),
    NOP_METHOD("تصفير الأوامر (NOP + return)", "NOP Method"),
    FLIP_FIRST_BRANCH("عكس أول شرط (if-eqz ↔ if-nez)", "Flip First Branch")
}

data class DexStringItem(
    val index: Int,
    val dataOffset: Int,
    val value: String
)

object DexAssemblyEngine {

    private data class ParsedDexTables(
        val strings: List<String>,
        val stringOffsets: IntArray,
        val types: List<String>,
        val protos: List<String>,
        val fields: List<String>,
        val methods: List<String>
    )

    fun loadDexStrings(dexBytes: ByteArray, filter: String = "", limit: Int = 500): List<DexStringItem> {
        if (dexBytes.size < 112 || !isValidDexMagic(dexBytes)) return emptyList()
        val buf = ByteBuffer.wrap(dexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getInt(56).coerceIn(0, 120_000)
        val offset = buf.getInt(60).coerceAtLeast(0)
        val out = mutableListOf<DexStringItem>()
        for (i in 0 until count) {
            val ptrOff = offset + i * 4
            if (ptrOff + 4 > dexBytes.size) break
            val dataOff = buf.getInt(ptrOff)
            if (dataOff !in 0 until dexBytes.size) continue
            val value = readMutf8String(dexBytes, dataOff)
            if (filter.isBlank() || value.contains(filter, ignoreCase = true)) {
                out.add(DexStringItem(i, dataOff, value))
                if (out.size >= limit) break
            }
        }
        return out
    }

    fun patchDexStringInPlace(dexBytes: ByteArray, stringIndex: Int, newValue: String): Result<ByteArray> {
        if (dexBytes.size < 112 || !isValidDexMagic(dexBytes)) {
            return Result.failure(IllegalArgumentException("ملف DEX غير صالح."))
        }
        val buf = ByteBuffer.wrap(dexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getInt(56)
        val offset = buf.getInt(60)
        if (stringIndex !in 0 until count) {
            return Result.failure(IllegalArgumentException("فهرس النص خارج النطاق."))
        }
        val dataOff = buf.getInt(offset + stringIndex * 4)
        if (dataOff !in 0 until dexBytes.size) {
            return Result.failure(IllegalArgumentException("موضع النص غير صالح."))
        }

        var pos = dataOff
        while (pos < dexBytes.size) {
            val b = dexBytes[pos++].toInt() and 0xFF
            if ((b and 0x80) == 0) break
        }
        val textStart = pos
        while (pos < dexBytes.size && dexBytes[pos] != 0.toByte()) pos++
        val oldEnd = pos
        val availableUtf8Slot = (oldEnd - textStart).coerceAtLeast(0)
        val oldUlebLen = textStart - dataOff

        val newUtf8 = newValue.toByteArray(Charsets.UTF_8)
        val newUleb = encodeUleb128(newValue.length)
        val totalOldCapacity = oldUlebLen + availableUtf8Slot + 1
        val totalNewRequired = newUleb.size + newUtf8.size + 1

        if (totalNewRequired > totalOldCapacity) {
            return Result.failure(
                IllegalArgumentException(
                    "النص الجديد أطول من السعة المتاحة داخل DEX ($totalNewRequired > $totalOldCapacity بايت). " +
                        "استخدم نصاً بنفس الطول أو أقصر للحفاظ على سلامة العناوين."
                )
            )
        }

        val patched = dexBytes.copyOf()
        // Zero out old slot, write new ULEB128 + UTF-8 bytes + null terminator
        for (k in dataOff until (dataOff + totalOldCapacity).coerceAtMost(patched.size)) {
            patched[k] = 0
        }
        System.arraycopy(newUleb, 0, patched, dataOff, newUleb.size)
        System.arraycopy(newUtf8, 0, patched, dataOff + newUleb.size, newUtf8.size)
        val repaired = DexParser.repairDexHeader(patched) ?: patched
        return Result.success(repaired)
    }

    fun inspectDexMethods(
        dexBytes: ByteArray,
        filter: String = "",
        maxMethods: Int = 250
    ): List<DexMethodDetail> {
        if (dexBytes.size < 112 || !isValidDexMagic(dexBytes)) return emptyList()
        val buf = ByteBuffer.wrap(dexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val tables = parseTables(dexBytes, buf)

        val classDefsSize = buf.getInt(96).coerceIn(0, 50_000)
        val classDefsOff = buf.getInt(100).coerceAtLeast(0)
        val results = mutableListOf<DexMethodDetail>()

        for (cIdx in 0 until classDefsSize) {
            val base = classDefsOff + cIdx * 32
            if (base + 32 > dexBytes.size) break
            val classTypeIdx = buf.getInt(base)
            val classDataOff = buf.getInt(base + 24)
            if (classDataOff !in 1 until dexBytes.size) continue

            val classDesc = tables.types.getOrElse(classTypeIdx) { "Lunknown/C$cIdx;" }
            val classSimple = DexParser.dexDescriptorToJava(classDesc)

            if (filter.isNotBlank() && !filter.contains(".") &&
                !classSimple.contains(filter, ignoreCase = true)
            ) {
                // Quick check: still allow matching by method name if filter doesn't look package-qualified
            }

            var cursor = classDataOff
            fun nextUleb(): Int {
                var res = 0
                var shift = 0
                while (cursor < dexBytes.size && shift <= 28) {
                    val b = dexBytes[cursor++].toInt() and 0xFF
                    res = res or ((b and 0x7F) shl shift)
                    if ((b and 0x80) == 0) break
                    shift += 7
                }
                return res
            }

            val staticFields = nextUleb()
            val instanceFields = nextUleb()
            val directMethods = nextUleb()
            val virtualMethods = nextUleb()

            // Skip field entries
            repeat(staticFields + instanceFields) {
                nextUleb()
                nextUleb()
            }

            fun readMethodGroup(count: Int, isDirect: Boolean) {
                var runningMethodIdx = 0
                for (m in 0 until count) {
                    val diff = nextUleb()
                    val accessFlags = nextUleb()
                    val codeOff = nextUleb()
                    runningMethodIdx += diff
                    if (codeOff !in 16 until dexBytes.size) continue

                    val methodInfo = parseMethodEntry(dexBytes, buf, runningMethodIdx, tables)
                    val fullSignature = "$classSimple.${methodInfo.first}${methodInfo.second}"
                    if (filter.isNotBlank() &&
                        !fullSignature.contains(filter, ignoreCase = true) &&
                        !classDesc.contains(filter, ignoreCase = true)
                    ) {
                        continue
                    }

                    val regs = buf.getShort(codeOff).toInt() and 0xFFFF
                    val ins = buf.getShort(codeOff + 2).toInt() and 0xFFFF
                    val outs = buf.getShort(codeOff + 4).toInt() and 0xFFFF
                    val insnsSize = buf.getInt(codeOff + 12).coerceAtLeast(0)
                    val insnsOff = codeOff + 16
                    if (insnsOff + insnsSize * 2 > dexBytes.size || insnsSize <= 0) continue

                    val disasm = disassembleMethodInsns(dexBytes, insnsOff, insnsSize, tables)
                    val rawHex = (0 until minOf(insnsSize * 2, 128)).joinToString(" ") { bIdx ->
                        "%02X".format(Locale.US, dexBytes[insnsOff + bIdx].toInt() and 0xFF)
                    }

                    results.add(
                        DexMethodDetail(
                            methodIdx = runningMethodIdx,
                            classDescriptor = classDesc,
                            className = classSimple,
                            methodName = methodInfo.first,
                            signature = methodInfo.second,
                            accessFlags = accessFlags,
                            isDirect = isDirect,
                            codeOffset = codeOff,
                            insnsOffset = insnsOff,
                            insnsSizeUnits = insnsSize,
                            registersSize = regs,
                            insSize = ins,
                            outsSize = outs,
                            disassemblyLines = disasm,
                            rawCodeHex = rawHex
                        )
                    )
                    if (results.size >= maxMethods) return
                }
            }

            readMethodGroup(directMethods, true)
            if (results.size >= maxMethods) break
            readMethodGroup(virtualMethods, false)
            if (results.size >= maxMethods) break
        }
        return results
    }

    fun disassembleMethodInsns(
        dexBytes: ByteArray,
        insnsOff: Int,
        insnsSizeUnits: Int,
        tables: Any? = null
    ): List<String> {
        val buf = ByteBuffer.wrap(dexBytes).order(ByteOrder.LITTLE_ENDIAN)
        val parsed = (tables as? ParsedDexTables) ?: parseTables(dexBytes, buf)
        val lines = mutableListOf<String>()
        var pc = 0

        while (pc < insnsSizeUnits) {
            val bytePos = insnsOff + pc * 2
            if (bytePos + 2 > dexBytes.size) break
            val unit0 = buf.getShort(bytePos).toInt() and 0xFFFF
            val op = unit0 and 0xFF
            val hiByte = (unit0 ushr 8) and 0xFF

            // Handle Dalvik pseudo-payloads
            if (unit0 == 0x0100 && pc + 2 < insnsSizeUnits) {
                val size = buf.getShort(bytePos + 2).toInt() and 0xFFFF
                val width = (size * 2 + 4).coerceAtLeast(1)
                lines.add("%04X: .packed-switch (%d cases)".format(Locale.US, pc, size))
                pc += width
                continue
            } else if (unit0 == 0x0200 && pc + 2 < insnsSizeUnits) {
                val size = buf.getShort(bytePos + 2).toInt() and 0xFFFF
                val width = (size * 4 + 2).coerceAtLeast(1)
                lines.add("%04X: .sparse-switch (%d cases)".format(Locale.US, pc, size))
                pc += width
                continue
            } else if (unit0 == 0x0300 && pc + 4 < insnsSizeUnits) {
                val elemWidth = buf.getShort(bytePos + 2).toInt() and 0xFFFF
                val size = buf.getInt(bytePos + 4).coerceAtLeast(0)
                val width = ((size * elemWidth + 1) / 2 + 4).coerceAtLeast(1)
                lines.add("%04X: .array-data (%d elements)".format(Locale.US, pc, size))
                pc += width
                continue
            }

            val width = opcodeWidthUnits(op).coerceAtLeast(1)
            val u1 = if (pc + 1 < insnsSizeUnits && bytePos + 4 <= dexBytes.size) {
                buf.getShort(bytePos + 2).toInt() and 0xFFFF
            } else 0
            val u2 = if (pc + 2 < insnsSizeUnits && bytePos + 6 <= dexBytes.size) {
                buf.getShort(bytePos + 4).toInt() and 0xFFFF
            } else 0

            val vA4 = hiByte and 0x0F
            val vB4 = (hiByte ushr 4) and 0x0F

            val mnemonic = when (op) {
                0x00 -> "nop"
                0x01 -> "move v$vA4, v$vB4"
                0x02 -> "move/from16 v$hiByte, v$u1"
                0x04 -> "move-wide v$vA4, v$vB4"
                0x07 -> "move-object v$vA4, v$vB4"
                0x08 -> "move-object/from16 v$hiByte, v$u1"
                0x0A -> "move-result v$hiByte"
                0x0B -> "move-result-wide v$hiByte"
                0x0C -> "move-result-object v$hiByte"
                0x0D -> "move-exception v$hiByte"
                0x0E -> "return-void"
                0x0F -> "return v$hiByte"
                0x10 -> "return-wide v$hiByte"
                0x11 -> "return-object v$hiByte"
                0x12 -> {
                    val lit = ((vB4 shl 28) shr 28)
                    "const/4 v$vA4, $lit"
                }
                0x13 -> "const/16 v$hiByte, ${u1.toShort()}"
                0x14 -> {
                    val imm32 = (u2 shl 16) or u1
                    "const v$hiByte, 0x${imm32.toString(16)}"
                }
                0x15 -> "const/high16 v$hiByte, 0x${u1.toString(16)}0000"
                0x1A -> {
                    val s = parsed.strings.getOrElse(u1) { "str@$u1" }.replace("\n", "\\n").take(64)
                    "const-string v$hiByte, \"$s\""
                }
                0x1B -> {
                    val idx32 = (u2 shl 16) or u1
                    val s = parsed.strings.getOrElse(idx32) { "str@$idx32" }.replace("\n", "\\n").take(64)
                    "const-string/jumbo v$hiByte, \"$s\""
                }
                0x1C -> "const-class v$hiByte, ${parsed.types.getOrElse(u1) { "type@$u1" }}"
                0x1D -> "monitor-enter v$hiByte"
                0x1E -> "monitor-exit v$hiByte"
                0x1F -> "check-cast v$hiByte, ${parsed.types.getOrElse(u1) { "type@$u1" }}"
                0x20 -> "instance-of v$vA4, v$vB4, ${parsed.types.getOrElse(u1) { "type@$u1" }}"
                0x21 -> "array-length v$vA4, v$vB4"
                0x22 -> "new-instance v$hiByte, ${parsed.types.getOrElse(u1) { "type@$u1" }}"
                0x23 -> "new-array v$vA4, v$vB4, ${parsed.types.getOrElse(u1) { "type@$u1" }}"
                0x27 -> "throw v$hiByte"
                0x28 -> "goto ${formatSignedRel(hiByte.toByte().toInt())}"
                0x29 -> "goto/16 ${formatSignedRel(u1.toShort().toInt())}"
                0x2A -> "goto/32 ${formatSignedRel((u2 shl 16) or u1)}"
                0x32 -> "if-eq v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x33 -> "if-ne v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x34 -> "if-lt v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x35 -> "if-ge v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x36 -> "if-gt v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x37 -> "if-le v$vA4, v$vB4, ${formatSignedRel(u1.toShort().toInt())}"
                0x38 -> "if-eqz v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                0x39 -> "if-nez v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                0x3A -> "if-ltz v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                0x3B -> "if-gez v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                0x3C -> "if-gtz v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                0x3D -> "if-lez v$hiByte, ${formatSignedRel(u1.toShort().toInt())}"
                in 0x52..0x5F -> {
                    val fName = parsed.fields.getOrElse(u1) { "field@$u1" }
                    "${opcodeName(op)} v$vA4, v$vB4, $fName"
                }
                in 0x60..0x6D -> {
                    val fName = parsed.fields.getOrElse(u1) { "field@$u1" }
                    "${opcodeName(op)} v$hiByte, $fName"
                }
                in 0x6E..0x72 -> {
                    val argCount = (hiByte ushr 4) and 0x0F
                    val argG = hiByte and 0x0F
                    val args = listOf(
                        u2 and 0xF,
                        (u2 ushr 4) and 0xF,
                        (u2 ushr 8) and 0xF,
                        (u2 ushr 12) and 0xF,
                        argG
                    ).take(argCount.coerceIn(0, 5)).joinToString(", ") { "v$it" }
                    val mTarget = parsed.methods.getOrElse(u1) { "method@$u1" }
                    "${opcodeName(op)} {$args}, $mTarget"
                }
                in 0x74..0x78 -> {
                    val mTarget = parsed.methods.getOrElse(u1) { "method@$u1" }
                    val startReg = u2
                    val endReg = (startReg + hiByte - 1).coerceAtLeast(startReg)
                    val rangeStr = if (hiByte == 0) "" else "v$startReg .. v$endReg"
                    "${opcodeName(op)} {$rangeStr}, $mTarget"
                }
                else -> {
                    val name = opcodeName(op)
                    when (width) {
                        1 -> "$name v$vA4, v$vB4"
                        2 -> "$name v$hiByte, 0x${u1.toString(16)}"
                        else -> "$name 0x${u1.toString(16)}, 0x${u2.toString(16)}"
                    }
                }
            }

            lines.add("%04X: %s".format(Locale.US, pc, mnemonic))
            pc += width
        }
        return lines
    }

    fun applyAssemblyPreset(
        dexBytes: ByteArray,
        method: DexMethodDetail,
        preset: DalvikPatchPreset
    ): Result<ByteArray> {
        val units: ShortArray = when (preset) {
            DalvikPatchPreset.FORCE_TRUE -> shortArrayOf(
                encodeConst4(0, 1),
                encodeReturn(0x0F, 0)
            )
            DalvikPatchPreset.FORCE_FALSE -> shortArrayOf(
                encodeConst4(0, 0),
                encodeReturn(0x0F, 0)
            )
            DalvikPatchPreset.FORCE_VOID -> shortArrayOf(0x000E)
            DalvikPatchPreset.FORCE_NULL -> shortArrayOf(
                encodeConst4(0, 0),
                encodeReturn(0x11, 0)
            )
            DalvikPatchPreset.NOP_METHOD -> {
                val arr = ShortArray(method.insnsSizeUnits) { 0x0000 }
                if (arr.isNotEmpty()) {
                    arr[arr.lastIndex] = 0x000E // return-void
                }
                arr
            }
            DalvikPatchPreset.FLIP_FIRST_BRANCH -> {
                val buf = ByteBuffer.wrap(dexBytes).order(ByteOrder.LITTLE_ENDIAN)
                val unitsCopy = ShortArray(method.insnsSizeUnits) { idx ->
                    buf.getShort(method.insnsOffset + idx * 2)
                }
                var flipped = false
                var pc = 0
                while (pc < unitsCopy.size) {
                    val u = unitsCopy[pc].toInt() and 0xFFFF
                    val op = u and 0xFF
                    val flippedOp = when (op) {
                        0x32 -> 0x33
                        0x33 -> 0x32
                        0x34 -> 0x35
                        0x35 -> 0x34
                        0x36 -> 0x37
                        0x37 -> 0x36
                        0x38 -> 0x39
                        0x39 -> 0x38
                        0x3A -> 0x3B
                        0x3B -> 0x3A
                        0x3C -> 0x3D
                        0x3D -> 0x3C
                        else -> null
                    }
                    if (flippedOp != null) {
                        unitsCopy[pc] = ((u and 0xFF00) or flippedOp).toShort()
                        flipped = true
                        break
                    }
                    pc += opcodeWidthUnits(op).coerceAtLeast(1)
                }
                if (!flipped) {
                    return Result.failure(IllegalStateException("لم يتم العثور على تعليمة شرط (if-*) في هذه الدالة."))
                }
                unitsCopy
            }
        }
        return writeMethodInsns(dexBytes, method, units)
    }

    fun assembleAndPatchMethod(
        dexBytes: ByteArray,
        method: DexMethodDetail,
        assemblySource: String
    ): Result<ByteArray> {
        val assembled = assembleSmaliLines(
            source = assemblySource,
            registersSize = method.registersSize,
            insSize = method.insSize
        ) ?: return Result.failure(
            IllegalArgumentException(
                "تعذر تجميع شيفرة الاسمبلي. تأكد من صيغة الأوامر (مثل: const/4 v0, 1 أو return v0 أو return-void أو if-eqz v0, +2 أو .word 0x000E)."
            )
        )
        if (assembled.isEmpty()) {
            return Result.failure(IllegalArgumentException("قائمة أوامر الاسمبلي فارغة."))
        }
        return writeMethodInsns(dexBytes, method, assembled)
    }

    fun assembleSmaliLines(
        source: String,
        registersSize: Int = 4,
        insSize: Int = 0
    ): ShortArray? {
        val out = mutableListOf<Short>()
        val rawLines = source.lines()
        for (rawLine in rawLines) {
            var line = rawLine.substringBefore('#').substringBefore("//").trim()
            if (line.isEmpty()) continue
            // Strip optional disassembly offset prefix like "0000: "
            line = line.replace(Regex("^[0-9a-fA-F]{4}:\\s*"), "").trim()
            if (line.isEmpty()) continue

            val spaceIdx = line.indexOfAny(charArrayOf(' ', '\t'))
            val opToken = (if (spaceIdx < 0) line else line.substring(0, spaceIdx)).lowercase(Locale.US)
            val argsRaw = if (spaceIdx < 0) "" else line.substring(spaceIdx + 1).trim()
            val args = if (argsRaw.isEmpty()) emptyList() else argsRaw.split(',').map { it.trim() }

            fun reg(token: String): Int? {
                val t = token.trim().lowercase(Locale.US)
                return when {
                    t.startsWith("v") -> t.removePrefix("v").toIntOrNull()
                    t.startsWith("p") -> {
                        val pIdx = t.removePrefix("p").toIntOrNull() ?: return null
                        (registersSize - insSize).coerceAtLeast(0) + pIdx
                    }
                    else -> null
                }
            }

            fun parseImm(token: String): Int? {
                val clean = token.trim().removePrefix("#").lowercase(Locale.US)
                return when {
                    clean.startsWith("-0x") -> -clean.removePrefix("-0x").toLong(16).toInt()
                    clean.startsWith("0x") -> clean.removePrefix("0x").toLong(16).toInt()
                    else -> clean.toIntOrNull()
                }
            }

            when (opToken) {
                "nop" -> out.add(0x0000)
                "return-void" -> out.add(0x000E)
                "return" -> {
                    val v = reg(args.getOrNull(0) ?: return null) ?: return null
                    out.add(encodeReturn(0x0F, v))
                }
                "return-wide" -> {
                    val v = reg(args.getOrNull(0) ?: return null) ?: return null
                    out.add(encodeReturn(0x10, v))
                }
                "return-object" -> {
                    val v = reg(args.getOrNull(0) ?: return null) ?: return null
                    out.add(encodeReturn(0x11, v))
                }
                "throw" -> {
                    val v = reg(args.getOrNull(0) ?: return null) ?: return null
                    out.add(encodeReturn(0x27, v))
                }
                "move" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val b = reg(args.getOrNull(1) ?: return null) ?: return null
                    if (a in 0..15 && b in 0..15) {
                        out.add((0x01 or (a shl 8) or (b shl 12)).toShort())
                    } else {
                        out.add((0x02 or ((a and 0xFF) shl 8)).toShort())
                        out.add((b and 0xFFFF).toShort())
                    }
                }
                "move-object" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val b = reg(args.getOrNull(1) ?: return null) ?: return null
                    if (a in 0..15 && b in 0..15) {
                        out.add((0x07 or (a shl 8) or (b shl 12)).toShort())
                    } else {
                        out.add((0x08 or ((a and 0xFF) shl 8)).toShort())
                        out.add((b and 0xFFFF).toShort())
                    }
                }
                "const/4" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val imm = parseImm(args.getOrNull(1) ?: return null) ?: return null
                    if (a !in 0..15 || imm !in -8..7) return null
                    out.add(encodeConst4(a, imm))
                }
                "const/16" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val imm = parseImm(args.getOrNull(1) ?: return null) ?: return null
                    out.add((0x13 or ((a and 0xFF) shl 8)).toShort())
                    out.add((imm and 0xFFFF).toShort())
                }
                "const/high16" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val imm = parseImm(args.getOrNull(1) ?: return null) ?: return null
                    val top16 = if ((imm and 0xFFFF) == 0 && (imm ushr 16) != 0) imm ushr 16 else imm
                    out.add((0x15 or ((a and 0xFF) shl 8)).toShort())
                    out.add((top16 and 0xFFFF).toShort())
                }
                "const" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val imm = parseImm(args.getOrNull(1) ?: return null) ?: return null
                    out.add((0x14 or ((a and 0xFF) shl 8)).toShort())
                    out.add((imm and 0xFFFF).toShort())
                    out.add(((imm ushr 16) and 0xFFFF).toShort())
                }
                "goto" -> {
                    val off = parseImm(args.getOrNull(0)?.removePrefix("+") ?: return null) ?: return null
                    if (off in -128..127) {
                        out.add((0x28 or ((off and 0xFF) shl 8)).toShort())
                    } else {
                        out.add(0x0029)
                        out.add((off and 0xFFFF).toShort())
                    }
                }
                "goto/16" -> {
                    val off = parseImm(args.getOrNull(0)?.removePrefix("+") ?: return null) ?: return null
                    out.add(0x0029)
                    out.add((off and 0xFFFF).toShort())
                }
                "if-eqz", "if-nez", "if-ltz", "if-gez", "if-gtz", "if-lez" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val off = parseImm(args.getOrNull(1)?.removePrefix("+") ?: return null) ?: return null
                    val op = when (opToken) {
                        "if-eqz" -> 0x38
                        "if-nez" -> 0x39
                        "if-ltz" -> 0x3A
                        "if-gez" -> 0x3B
                        "if-gtz" -> 0x3C
                        else -> 0x3D
                    }
                    out.add((op or ((a and 0xFF) shl 8)).toShort())
                    out.add((off and 0xFFFF).toShort())
                }
                "if-eq", "if-ne", "if-lt", "if-ge", "if-gt", "if-le" -> {
                    val a = reg(args.getOrNull(0) ?: return null) ?: return null
                    val b = reg(args.getOrNull(1) ?: return null) ?: return null
                    val off = parseImm(args.getOrNull(2)?.removePrefix("+") ?: return null) ?: return null
                    if (a !in 0..15 || b !in 0..15) return null
                    val op = when (opToken) {
                        "if-eq" -> 0x32
                        "if-ne" -> 0x33
                        "if-lt" -> 0x34
                        "if-ge" -> 0x35
                        "if-gt" -> 0x36
                        else -> 0x37
                    }
                    out.add((op or (a shl 8) or (b shl 12)).toShort())
                    out.add((off and 0xFFFF).toShort())
                }
                ".word", ".short" -> {
                    for (token in args) {
                        val v = parseImm(token) ?: return null
                        out.add((v and 0xFFFF).toShort())
                    }
                }
                else -> return null
            }
        }
        return out.toShortArray()
    }

    private fun writeMethodInsns(
        dexBytes: ByteArray,
        method: DexMethodDetail,
        units: ShortArray
    ): Result<ByteArray> {
        if (units.size > method.insnsSizeUnits) {
            return Result.failure(
                IllegalArgumentException(
                    "حجم الأوامر الجديدة (${units.size} units) أكبر من مساحة الدالة (${method.insnsSizeUnits} units). " +
                        "قلل عدد التعليمات أو استخدم تعديل NOP / Return."
                )
            )
        }
        val patched = dexBytes.copyOf()
        val buf = ByteBuffer.wrap(patched).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until method.insnsSizeUnits) {
            val unit = if (i < units.size) units[i] else 0x0000 // trailing NOP padding
            buf.putShort(method.insnsOffset + i * 2, unit)
        }
        val repaired = DexParser.repairDexHeader(patched) ?: patched
        return Result.success(repaired)
    }

    private fun encodeConst4(reg: Int, imm: Int): Short =
        (0x12 or ((reg and 0x0F) shl 8) or ((imm and 0x0F) shl 12)).toShort()

    private fun encodeReturn(op: Int, reg: Int): Short =
        (op or ((reg and 0xFF) shl 8)).toShort()

    private fun formatSignedRel(delta: Int): String = if (delta >= 0) "+$delta" else "$delta"

    private fun isValidDexMagic(bytes: ByteArray): Boolean =
        bytes.size >= 112 &&
            bytes[0] == 'd'.code.toByte() &&
            bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte() &&
            bytes[3] == '\n'.code.toByte()

    private fun readMutf8String(bytes: ByteArray, dataOff: Int): String {
        var pos = dataOff
        while (pos < bytes.size) {
            val b = bytes[pos++].toInt() and 0xFF
            if ((b and 0x80) == 0) break
        }
        val start = pos
        while (pos < bytes.size && bytes[pos] != 0.toByte()) pos++
        return String(bytes, start, (pos - start).coerceAtLeast(0), Charsets.UTF_8)
    }

    private fun encodeUleb128(value: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (true) {
            val b = v and 0x7F
            v = v ushr 7
            if (v == 0) {
                out.write(b)
                break
            } else {
                out.write(b or 0x80)
            }
        }
        return out.toByteArray()
    }

    private fun parseTables(bytes: ByteArray, buf: ByteBuffer): ParsedDexTables {
        val strSize = buf.getInt(56).coerceIn(0, 60_000)
        val strOff = buf.getInt(60).coerceAtLeast(0)
        val typeSize = buf.getInt(64).coerceIn(0, 30_000)
        val typeOff = buf.getInt(68).coerceAtLeast(0)
        val fieldSize = buf.getInt(80).coerceIn(0, 30_000)
        val fieldOff = buf.getInt(84).coerceAtLeast(0)
        val methodSize = buf.getInt(88).coerceIn(0, 40_000)
        val methodOff = buf.getInt(92).coerceAtLeast(0)

        val strOffsets = IntArray(strSize)
        val strings = ArrayList<String>(strSize)
        for (i in 0 until strSize) {
            val ptr = strOff + i * 4
            if (ptr + 4 > bytes.size) break
            val dOff = buf.getInt(ptr)
            strOffsets[i] = dOff
            strings.add(if (dOff in 0 until bytes.size) readMutf8String(bytes, dOff) else "")
        }

        val types = ArrayList<String>(typeSize)
        for (i in 0 until typeSize) {
            val ptr = typeOff + i * 4
            if (ptr + 4 > bytes.size) break
            types.add(strings.getOrElse(buf.getInt(ptr)) { "" })
        }

        val fields = ArrayList<String>(fieldSize)
        for (i in 0 until fieldSize) {
            val base = fieldOff + i * 8
            if (base + 8 > bytes.size) break
            val clsIdx = buf.getShort(base).toInt() and 0xFFFF
            val typeIdx = buf.getShort(base + 2).toInt() and 0xFFFF
            val nameIdx = buf.getInt(base + 4)
            fields.add(
                "${types.getOrElse(clsIdx) { "?" }}->${strings.getOrElse(nameIdx) { "?" }}:${types.getOrElse(typeIdx) { "?" }}"
            )
        }

        val methods = ArrayList<String>(methodSize)
        for (i in 0 until methodSize) {
            val base = methodOff + i * 8
            if (base + 8 > bytes.size) break
            val clsIdx = buf.getShort(base).toInt() and 0xFFFF
            val nameIdx = buf.getInt(base + 4)
            methods.add("${types.getOrElse(clsIdx) { "?" }}->${strings.getOrElse(nameIdx) { "?" }}()")
        }

        return ParsedDexTables(strings, strOffsets, types, emptyList(), fields, methods)
    }

    private fun parseMethodEntry(
        bytes: ByteArray,
        buf: ByteBuffer,
        methodIdx: Int,
        tables: ParsedDexTables
    ): Pair<String, String> {
        val methodSize = buf.getInt(88)
        val methodOff = buf.getInt(92)
        if (methodIdx !in 0 until methodSize) return "method@$methodIdx" to "()"
        val base = methodOff + methodIdx * 8
        if (base + 8 > bytes.size) return "method@$methodIdx" to "()"
        val protoIdx = buf.getShort(base + 2).toInt() and 0xFFFF
        val nameIdx = buf.getInt(base + 4)
        val name = tables.strings.getOrElse(nameIdx) { "m$methodIdx" }

        val protoSize = buf.getInt(72)
        val protoOff = buf.getInt(76)
        val sig = if (protoIdx in 0 until protoSize && protoOff + protoIdx * 12 + 12 <= bytes.size) {
            val pBase = protoOff + protoIdx * 12
            val shortyIdx = buf.getInt(pBase)
            val retIdx = buf.getInt(pBase + 4)
            val shorty = tables.strings.getOrElse(shortyIdx) { "" }
            val retType = tables.types.getOrElse(retIdx) { "V" }
            val paramsHint = if (shorty.length > 1) shorty.substring(1) else ""
            "($paramsHint)$retType"
        } else "()"
        return name to sig
    }

    private fun opcodeWidthUnits(op: Int): Int = when (op) {
        0x00, 0x01, 0x04, 0x07, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F,
        0x10, 0x11, 0x12, 0x1D, 0x1E, 0x21, 0x27, 0x28,
        in 0x3E..0x43,
        in 0x7B..0x8F,
        in 0xB0..0xCF -> 1
        0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1A, 0x1C, 0x1F,
        0x20, 0x22, 0x23, 0x29, 0x2D, 0x2E, 0x2F, 0x30, 0x31,
        in 0x32..0x3D,
        in 0x44..0x6D,
        in 0x90..0xAF,
        in 0xD0..0xE2 -> 2
        0x03, 0x06, 0x09, 0x14, 0x17, 0x1B, 0x24, 0x25, 0x26, 0x2A,
        0x2B, 0x2C,
        in 0x6E..0x72,
        in 0x74..0x78,
        0xFA, 0xFB, 0xFE, 0xFF -> 3
        0x18 -> 5
        0xFC, 0xFD -> 4
        else -> 1
    }

    private fun opcodeName(op: Int): String = when (op) {
        0x52 -> "iget"
        0x53 -> "iget-wide"
        0x54 -> "iget-object"
        0x55 -> "iget-boolean"
        0x56 -> "iget-byte"
        0x57 -> "iget-char"
        0x58 -> "iget-short"
        0x59 -> "iput"
        0x5A -> "iput-wide"
        0x5B -> "iput-object"
        0x5C -> "iput-boolean"
        0x5D -> "iput-byte"
        0x5E -> "iput-char"
        0x5F -> "iput-short"
        0x60 -> "sget"
        0x61 -> "sget-wide"
        0x62 -> "sget-object"
        0x63 -> "sget-boolean"
        0x64 -> "sget-byte"
        0x65 -> "sget-char"
        0x66 -> "sget-short"
        0x67 -> "sput"
        0x68 -> "sput-wide"
        0x69 -> "sput-object"
        0x6A -> "sput-boolean"
        0x6B -> "sput-byte"
        0x6C -> "sput-char"
        0x6D -> "sput-short"
        0x6E -> "invoke-virtual"
        0x6F -> "invoke-super"
        0x70 -> "invoke-direct"
        0x71 -> "invoke-static"
        0x72 -> "invoke-interface"
        0x74 -> "invoke-virtual/range"
        0x75 -> "invoke-super/range"
        0x76 -> "invoke-direct/range"
        0x77 -> "invoke-static/range"
        0x78 -> "invoke-interface/range"
        in 0x90..0xAF -> "binop"
        in 0xB0..0xCF -> "binop/2addr"
        in 0xD0..0xE2 -> "binop/lit"
        else -> "op_0x%02X".format(Locale.US, op)
    }
}

// ==================== 2. ARSC & AXML BINARY STRING POOL REBUILDER ====================

data class StringPoolEntry(
    val index: Int,
    val value: String
)

data class AxmlMetadataSummary(
    val packageName: String = "",
    val versionCode: Int? = null,
    val versionName: String = "",
    val minSdkVersion: Int? = null,
    val targetSdkVersion: Int? = null,
    val debuggable: Boolean? = null,
    val allowBackup: Boolean? = null,
    val usesCleartextTraffic: Boolean? = null,
    val stringCount: Int = 0
)

object BinaryStringPoolEditor {

    private const val CHUNK_STRING_POOL_TYPE = 0x0001
    private const val CHUNK_AXML_FILE = 0x00080003
    private const val CHUNK_RES_TABLE_TYPE = 0x0002

    fun readArscStringPool(arscBytes: ByteArray, filter: String = "", limit: Int = 500): List<StringPoolEntry> {
        val chunkOff = findStringPoolChunkOffset(arscBytes, isAxml = false) ?: return emptyList()
        return readPoolEntriesAt(arscBytes, chunkOff, filter, limit)
    }

    fun readAxmlStringPool(axmlBytes: ByteArray, filter: String = "", limit: Int = 500): List<StringPoolEntry> {
        val chunkOff = findStringPoolChunkOffset(axmlBytes, isAxml = true) ?: return emptyList()
        return readPoolEntriesAt(axmlBytes, chunkOff, filter, limit)
    }

    fun replaceArscString(arscBytes: ByteArray, index: Int, newValue: String): Result<ByteArray> {
        val chunkOff = findStringPoolChunkOffset(arscBytes, isAxml = false)
            ?: return Result.failure(IllegalArgumentException("لم يتم العثور على StringPool داخل resources.arsc"))
        return rebuildFileWithEditedStringPool(arscBytes, chunkOff, index, newValue, totalSizeHeaderOffset = 4)
    }

    fun replaceAxmlString(axmlBytes: ByteArray, index: Int, newValue: String): Result<ByteArray> {
        val chunkOff = findStringPoolChunkOffset(axmlBytes, isAxml = true)
            ?: return Result.failure(IllegalArgumentException("ملف AndroidManifest.xml ليس بصيغة AXML ثنائية."))
        return rebuildFileWithEditedStringPool(axmlBytes, chunkOff, index, newValue, totalSizeHeaderOffset = 4)
    }

    fun inspectAxmlMetadata(axmlBytes: ByteArray): AxmlMetadataSummary {
        if (axmlBytes.size < 8) return AxmlMetadataSummary()
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.getInt(0) != CHUNK_AXML_FILE) return AxmlMetadataSummary()

        var strings = emptyList<String>()
        var pkg = ""
        var verCode: Int? = null
        var verName = ""
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var debuggable: Boolean? = null
        var allowBackup: Boolean? = null
        var cleartext: Boolean? = null

        var pos = 8
        while (pos + 8 <= axmlBytes.size) {
            val chunkType = buf.getInt(pos)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 8 || pos + chunkSize > axmlBytes.size) break
            if (chunkType == 0x001C0001) {
                strings = readPoolEntriesAt(axmlBytes, pos, "", 50_000).map { it.value }
            } else if (chunkType == 0x00100102 && pos + 36 <= axmlBytes.size) {
                val tagName = strings.getOrNull(buf.getInt(pos + 20)).orEmpty()
                val attrCount = buf.getShort(pos + 28).toInt() and 0xFFFF
                var attrPos = pos + 36
                for (a in 0 until attrCount) {
                    if (attrPos + 20 > pos + chunkSize) break
                    val attrName = strings.getOrNull(buf.getInt(attrPos + 4)).orEmpty()
                    val rawStrIdx = buf.getInt(attrPos + 8)
                    val vType = axmlBytes[attrPos + 15].toInt() and 0xFF
                    val vData = buf.getInt(attrPos + 16)
                    val strVal = if (rawStrIdx >= 0) strings.getOrNull(rawStrIdx) else if (vType == 0x03) strings.getOrNull(vData) else null

                    when {
                        tagName == "manifest" && attrName == "package" && strVal != null -> pkg = strVal
                        tagName == "manifest" && attrName == "versionName" && strVal != null -> verName = strVal
                        tagName == "manifest" && attrName == "versionCode" && (vType == 0x10 || vType == 0x11) -> verCode = vData
                        tagName == "uses-sdk" && attrName == "minSdkVersion" && (vType == 0x10 || vType == 0x11) -> minSdk = vData
                        tagName == "uses-sdk" && attrName == "targetSdkVersion" && (vType == 0x10 || vType == 0x11) -> targetSdk = vData
                        tagName == "application" && attrName == "debuggable" && vType == 0x12 -> debuggable = (vData != 0)
                        tagName == "application" && attrName == "allowBackup" && vType == 0x12 -> allowBackup = (vData != 0)
                        tagName == "application" && attrName == "usesCleartextTraffic" && vType == 0x12 -> cleartext = (vData != 0)
                    }
                    attrPos += 20
                }
            }
            pos += chunkSize
        }

        return AxmlMetadataSummary(
            packageName = pkg,
            versionCode = verCode,
            versionName = verName,
            minSdkVersion = minSdk,
            targetSdkVersion = targetSdk,
            debuggable = debuggable,
            allowBackup = allowBackup,
            usesCleartextTraffic = cleartext,
            stringCount = strings.size
        )
    }

    fun patchAxmlAttributeIntOrBool(
        axmlBytes: ByteArray,
        targetTag: String,
        targetAttrName: String,
        newIntValue: Int
    ): Result<ByteArray> {
        if (axmlBytes.size < 8) return Result.failure(IllegalArgumentException("بيانات AXML غير صالحة."))
        val copy = axmlBytes.copyOf()
        val buf = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.getInt(0) != CHUNK_AXML_FILE) {
            return Result.failure(IllegalArgumentException("الملف ليس AXML ثنائي."))
        }
        var strings = emptyList<String>()
        var pos = 8
        var patchedAny = false

        while (pos + 8 <= copy.size) {
            val chunkType = buf.getInt(pos)
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize < 8 || pos + chunkSize > copy.size) break
            if (chunkType == 0x001C0001) {
                strings = readPoolEntriesAt(copy, pos, "", 50_000).map { it.value }
            } else if (chunkType == 0x00100102 && pos + 36 <= copy.size) {
                val tagName = strings.getOrNull(buf.getInt(pos + 20)).orEmpty()
                if (tagName == targetTag) {
                    val attrCount = buf.getShort(pos + 28).toInt() and 0xFFFF
                    var attrPos = pos + 36
                    for (a in 0 until attrCount) {
                        if (attrPos + 20 > pos + chunkSize) break
                        val attrName = strings.getOrNull(buf.getInt(attrPos + 4)).orEmpty()
                        if (attrName == targetAttrName) {
                            buf.putInt(attrPos + 16, newIntValue)
                            patchedAny = true
                        }
                        attrPos += 20
                    }
                }
            }
            pos += chunkSize
        }

        return if (patchedAny) {
            Result.success(copy)
        } else {
            Result.failure(IllegalStateException("الوسم $targetTag لا يحتوي على الخاصية $targetAttrName في هذا المانيفست."))
        }
    }

    private fun findStringPoolChunkOffset(bytes: ByteArray, isAxml: Boolean): Int? {
        if (bytes.size < 12) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val startPos: Int
        if (isAxml) {
            if (buf.getInt(0) != CHUNK_AXML_FILE) return null
            startPos = 8
        } else {
            val tableType = buf.getShort(0).toInt() and 0xFFFF
            if (tableType != CHUNK_RES_TABLE_TYPE) return null
            startPos = buf.getShort(2).toInt() and 0xFFFF
        }
        var pos = startPos
        while (pos + 28 <= bytes.size) {
            val cType = buf.getShort(pos).toInt() and 0xFFFF
            val cSize = buf.getInt(pos + 4)
            if (cSize < 8 || pos + cSize > bytes.size) break
            if (cType == CHUNK_STRING_POOL_TYPE) return pos
            pos += cSize
        }
        return null
    }

    private fun readPoolEntriesAt(
        bytes: ByteArray,
        chunkOff: Int,
        filter: String,
        limit: Int
    ): List<StringPoolEntry> {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(chunkOff + 2).toInt() and 0xFFFF
        val chunkSize = buf.getInt(chunkOff + 4)
        if (headerSize < 28 || chunkOff + chunkSize > bytes.size) return emptyList()

        val stringCount = buf.getInt(chunkOff + 8).coerceIn(0, 100_000)
        val flags = buf.getInt(chunkOff + 16)
        val stringsStart = buf.getInt(chunkOff + 20)
        val isUtf8 = (flags and (1 shl 8)) != 0
        val offsetsBase = chunkOff + headerSize
        val dataBase = chunkOff + stringsStart
        val chunkEnd = chunkOff + chunkSize

        val out = mutableListOf<StringPoolEntry>()
        for (i in 0 until stringCount) {
            if (offsetsBase + i * 4 + 4 > chunkEnd) break
            val relOff = buf.getInt(offsetsBase + i * 4)
            val abs = dataBase + relOff
            if (abs !in dataBase until chunkEnd) continue
            val text = decodePoolString(bytes, abs, chunkEnd, isUtf8)
            if (filter.isBlank() || text.contains(filter, ignoreCase = true)) {
                out.add(StringPoolEntry(i, text))
                if (out.size >= limit) break
            }
        }
        return out
    }

    private fun rebuildFileWithEditedStringPool(
        original: ByteArray,
        chunkOff: Int,
        targetIndex: Int,
        newValue: String,
        totalSizeHeaderOffset: Int
    ): Result<ByteArray> {
        val buf = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(chunkOff + 2).toInt() and 0xFFFF
        val oldChunkSize = buf.getInt(chunkOff + 4)
        val stringCount = buf.getInt(chunkOff + 8)
        val styleCount = buf.getInt(chunkOff + 12)
        val flags = buf.getInt(chunkOff + 16)
        val oldStringsStart = buf.getInt(chunkOff + 20)
        val oldStylesStart = buf.getInt(chunkOff + 24)
        val isUtf8 = (flags and (1 shl 8)) != 0

        if (targetIndex !in 0 until stringCount) {
            return Result.failure(IllegalArgumentException("فهرس النص غير موجود ($targetIndex)."))
        }

        val chunkEnd = chunkOff + oldChunkSize
        val allStrings = readPoolEntriesAt(original, chunkOff, "", stringCount).map { it.value }.toMutableList()
        if (allStrings.size != stringCount) {
            return Result.failure(IllegalStateException("فشل فك جميع نصوص StringPool."))
        }
        allStrings[targetIndex] = newValue

        // Preserve style offsets and style data verbatim if present
        val oldStyleTableAndData = if (styleCount > 0 && oldStylesStart in oldStringsStart until oldChunkSize) {
            original.copyOfRange(chunkOff + oldStylesStart, chunkEnd)
        } else {
            ByteArray(0)
        }
        val styleOffsetsLen = styleCount * 4
        val oldHeaderMidTable = original.copyOfRange(
            chunkOff + headerSize + stringCount * 4,
            chunkOff + headerSize + stringCount * 4 + styleOffsetsLen
        )

        val strOffsets = IntArray(stringCount)
        val strDataBaos = ByteArrayOutputStream()
        for (i in 0 until stringCount) {
            strOffsets[i] = strDataBaos.size()
            strDataBaos.write(encodePoolString(allStrings[i], isUtf8))
        }
        // Align string data to 4 bytes
        while (strDataBaos.size() % 4 != 0) strDataBaos.write(0)
        val newStringData = strDataBaos.toByteArray()

        val newStringsStart = headerSize + stringCount * 4 + styleOffsetsLen
        val newStylesStart = if (styleCount > 0 && oldStyleTableAndData.isNotEmpty()) {
            newStringsStart + newStringData.size
        } else 0
        val unpaddedChunkSize = newStringsStart + newStringData.size + oldStyleTableAndData.size
        val paddedChunkSize = (unpaddedChunkSize + 3) and 3.inv()
        val padBytes = paddedChunkSize - unpaddedChunkSize

        val newChunk = ByteArrayOutputStream(paddedChunkSize)
        val hdr = ByteBuffer.allocate(headerSize).order(ByteOrder.LITTLE_ENDIAN)
        // Copy any extra header bytes if headerSize > 28
        hdr.put(original, chunkOff, headerSize)
        hdr.putInt(4, paddedChunkSize)
        hdr.putInt(8, stringCount)
        hdr.putInt(12, styleCount)
        hdr.putInt(16, flags)
        hdr.putInt(20, newStringsStart)
        hdr.putInt(24, newStylesStart)
        newChunk.write(hdr.array())

        val offBuf = ByteBuffer.allocate(stringCount * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (off in strOffsets) offBuf.putInt(off)
        newChunk.write(offBuf.array())
        if (oldHeaderMidTable.isNotEmpty()) newChunk.write(oldHeaderMidTable)
        newChunk.write(newStringData)
        if (oldStyleTableAndData.isNotEmpty()) newChunk.write(oldStyleTableAndData)
        repeat(padBytes) { newChunk.write(0) }

        val chunkBytes = newChunk.toByteArray()
        val delta = chunkBytes.size - oldChunkSize
        val finalOut = ByteArrayOutputStream(original.size + delta)
        finalOut.write(original, 0, chunkOff)
        finalOut.write(chunkBytes)
        finalOut.write(original, chunkEnd, original.size - chunkEnd)
        val resultBytes = finalOut.toByteArray()
        ByteBuffer.wrap(resultBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(totalSizeHeaderOffset, resultBytes.size)
        return Result.success(resultBytes)
    }

    private fun decodePoolString(bytes: ByteArray, start: Int, limit: Int, isUtf8: Boolean): String {
        return try {
            if (isUtf8) {
                var p = start
                if (p >= limit) return ""
                p += if ((bytes[p].toInt() and 0x80) != 0) 2 else 1
                if (p >= limit) return ""
                var len = bytes[p++].toInt() and 0xFF
                if ((len and 0x80) != 0 && p < limit) {
                    len = ((len and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
                }
                val safeLen = len.coerceIn(0, (limit - p).coerceAtLeast(0))
                String(bytes, p, safeLen, Charsets.UTF_8)
            } else {
                if (start + 2 > limit) return ""
                var p = start
                val first = (bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8)
                val charLen: Int
                if ((first and 0x8000) != 0 && p + 4 <= limit) {
                    val second = (bytes[p + 2].toInt() and 0xFF) or ((bytes[p + 3].toInt() and 0xFF) shl 8)
                    charLen = ((first and 0x7FFF) shl 16) or second
                    p += 4
                } else {
                    charLen = first
                    p += 2
                }
                val byteLen = (charLen * 2).coerceIn(0, (limit - p).coerceAtLeast(0))
                String(bytes, p, byteLen, Charsets.UTF_16LE)
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun encodePoolString(value: String, isUtf8: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (isUtf8) {
            val charLen = value.length
            val utf8 = value.toByteArray(Charsets.UTF_8)
            writeUtf8Length(out, charLen)
            writeUtf8Length(out, utf8.size)
            out.write(utf8)
            out.write(0)
        } else {
            val charLen = value.length
            if (charLen > 0x7FFF) {
                val hi = ((charLen ushr 16) and 0x7FFF) or 0x8000
                val lo = charLen and 0xFFFF
                out.write(hi and 0xFF)
                out.write((hi ushr 8) and 0xFF)
                out.write(lo and 0xFF)
                out.write((lo ushr 8) and 0xFF)
            } else {
                out.write(charLen and 0xFF)
                out.write((charLen ushr 8) and 0xFF)
            }
            out.write(value.toByteArray(Charsets.UTF_16LE))
            out.write(0)
            out.write(0)
        }
        return out.toByteArray()
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, len: Int) {
        if (len > 0x7F) {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len and 0x7F)
        }
    }
}

// ==================== 3. X.509 CERTIFICATE GENERATOR & APK SIGNER ====================

data class ApkCertificateSummary(
    val entryName: String,
    val subject: String,
    val issuer: String,
    val serialHex: String,
    val sigAlg: String,
    val validFrom: String,
    val validTo: String,
    val md5: String,
    val sha1: String,
    val sha256: String
)

object ApkCertificateManager {

    private const val KEY_DIR = "mt_keystore"
    private const val PRIV_FILE = "mt_signing_pkcs8.der"
    private const val PUB_FILE = "mt_signing_x509.der"
    private const val CERT_FILE = "mt_signing_cert.der"

    fun inspectApkCertificates(apkFile: File): List<ApkCertificateSummary> {
        if (!apkFile.exists() || !apkFile.isFile) return emptyList()
        val list = mutableListOf<ApkCertificateSummary>()
        val cf = CertificateFactory.getInstance("X.509")
        try {
            ZipFile(apkFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (ze.isDirectory) continue
                    val upper = ze.name.uppercase(Locale.US)
                    if (upper.startsWith("META-INF/") &&
                        (upper.endsWith(".RSA") || upper.endsWith(".DSA") ||
                            upper.endsWith(".EC") || upper.endsWith(".CER") ||
                            upper.endsWith(".CRT"))
                    ) {
                        val raw = zip.getInputStream(ze).use { it.readBytes() }
                        val parsedCerts = try {
                            cf.generateCertificates(ByteArrayInputStream(raw))
                                .filterIsInstance<X509Certificate>()
                        } catch (_: Exception) {
                            emptyList()
                        }
                        for (cert in parsedCerts) {
                            list.add(summarizeX509(ze.name, cert))
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        if (list.isEmpty()) {
            val v2 = ApkSignatureSchemeV2.verifyV2Signature(apkFile)
            for (cert in v2.certificates) {
                list.add(summarizeX509("APK Signature Scheme v2", cert))
            }
        }
        return list
    }

    fun getOrCreateDefaultKeystoreCertificate(
        keystoreRootDir: File,
        commonName: String = "toolsSA Signer",
        org: String = "mastoor alharbi",
        orgUnit: String = "APK Studio",
        country: String = "SA",
        validityYears: Int = 25
    ): ApkCertificateSummary? {
        val dir = File(keystoreRootDir, KEY_DIR).apply { mkdirs() }
        val privFile = File(dir, PRIV_FILE)
        val certFile = File(dir, CERT_FILE)

        return try {
            val certBytes = if (privFile.exists() && certFile.exists() && certFile.length() > 0) {
                certFile.readBytes()
            } else {
                generateCustomCertificate(
                    keystoreRootDir = keystoreRootDir,
                    commonName = commonName,
                    org = org,
                    orgUnit = orgUnit,
                    country = country,
                    validityYears = validityYears
                )
                certFile.readBytes()
            }
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
            summarizeX509("Active KeyStore (RSA-2048)", cert)
        } catch (_: Exception) {
            null
        }
    }

    fun generateCustomCertificate(
        keystoreRootDir: File,
        commonName: String,
        org: String,
        orgUnit: String,
        country: String,
        validityYears: Int = 25
    ): Result<ApkCertificateSummary> {
        return try {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val pair = kpg.generateKeyPair()

            val cleanCountry = country.trim().uppercase(Locale.US)
                .filter { it in 'A'..'Z' }
                .take(2)
                .ifBlank { "SA" }

            val certDer = buildSelfSignedX509Der(
                publicKeyEncoded = pair.public.encoded,
                privateKey = pair.private,
                commonName = commonName.ifBlank { "toolsSA Signer" },
                org = org.ifBlank { "mastoor alharbi" },
                orgUnit = orgUnit.ifBlank { "APK Studio" },
                country = cleanCountry,
                validityYears = validityYears.coerceIn(1, 50)
            )

            val dir = File(keystoreRootDir, KEY_DIR).apply { mkdirs() }
            File(dir, PRIV_FILE).writeBytes(pair.private.encoded)
            File(dir, PUB_FILE).writeBytes(pair.public.encoded)
            File(dir, CERT_FILE).writeBytes(certDer)

            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
            Result.success(summarizeX509("Active KeyStore (RSA-2048)", cert))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun signApkWithCustomKeystoreFile(
        keystoreBytes: ByteArray,
        storePassword: String,
        alias: String?,
        keyPassword: String?,
        inputApk: File,
        outputApk: File,
        zipAlignStored: Boolean = true
    ): ApkSignResult {
        if (!inputApk.exists() || !inputApk.isFile) {
            return ApkSignResult(false, message = "ملف APK غير موجود.")
        }
        return try {
            val types = listOf("PKCS12", "BKS", KeyStore.getDefaultType())
            var loadedKs: KeyStore? = null
            for (ksType in types) {
                try {
                    val ks = KeyStore.getInstance(ksType)
                    ks.load(ByteArrayInputStream(keystoreBytes), storePassword.toCharArray())
                    loadedKs = ks
                    break
                } catch (_: Exception) {
                }
            }
            val ks = loadedKs ?: return ApkSignResult(false, message = "تعذر فتح ملف KeyStore (تحقق من كلمة المرور أو الصيغة).")
            val resolvedAlias = alias?.takeIf { it.isNotBlank() && ks.containsAlias(it) }
                ?: ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) }
                ?: return ApkSignResult(false, message = "لم يتم العثور على Alias مفتاح داخل KeyStore.")
            val kPass = (keyPassword?.takeIf { it.isNotEmpty() } ?: storePassword).toCharArray()
            val privKey = ks.getKey(resolvedAlias, kPass) as? PrivateKey
                ?: return ApkSignResult(false, message = "تعذر استخراج المفتاح الخاص للـ Alias: $resolvedAlias")
            val chain = ks.getCertificateChain(resolvedAlias)
                ?.filterIsInstance<X509Certificate>()
                ?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(ks.getCertificate(resolvedAlias) as? X509Certificate)
            if (chain.isEmpty()) {
                return ApkSignResult(false, message = "لم يتم العثور على شهادة X.509 صالحة للـ Alias: $resolvedAlias")
            }
            signWithKeyAndCert(privKey, chain, inputApk, outputApk, zipAlignStored)
        } catch (e: Exception) {
            ApkSignResult(false, message = "فشل التوقيع بملف KeyStore: ${e.localizedMessage}")
        }
    }

    fun signApkWithActiveCertificate(
        keystoreRootDir: File,
        inputApk: File,
        outputApk: File,
        zipAlignStored: Boolean = true,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkSignResult {
        return try {
            getOrCreateDefaultKeystoreCertificate(keystoreRootDir)
            val dir = File(keystoreRootDir, KEY_DIR)
            val privBytes = File(dir, PRIV_FILE).readBytes()
            val privKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(privBytes))
            val certBytes = File(dir, CERT_FILE).takeIf { it.exists() }?.readBytes()
                ?: return ApkSignResult(false, message = "تعذر قراءة شهادة التوقيع النشطة.")
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
            signWithKeyAndCert(privKey, listOf(cert), inputApk, outputApk, zipAlignStored, onProgress)
        } catch (e: Exception) {
            ApkSignResult(false, message = "فشل التوقيع بالشهادة النشطة: ${e.localizedMessage}")
        }
    }

    private fun isOldSignatureFile(entryName: String): Boolean {
        val upper = entryName.uppercase(Locale.US)
        if (!upper.startsWith("META-INF/")) return false
        val rel = upper.removePrefix("META-INF/")
        if ('/' in rel) return false // Preserve META-INF/services/*, META-INF/com/*, etc.
        return rel == "MANIFEST.MF" ||
            rel.endsWith(".SF") ||
            rel.endsWith(".RSA") ||
            rel.endsWith(".DSA") ||
            rel.endsWith(".EC") ||
            rel.endsWith(".SIG") ||
            rel.endsWith(".IDSIG")
    }

    /**
     * Wraps a single JAR manifest attribute line ("Key: Value") cleanly at <= 72 UTF-8 bytes
     * without splitting multi-byte UTF-8 characters.
     */
    private fun wrapManifestLine(line: String): String {
        val utf8 = line.toByteArray(Charsets.UTF_8)
        if (utf8.size <= 70) return "$line\r\n" // 70 + "\r\n" = 72 bytes max
        val sb = StringBuilder()
        var currentLineBytes = 0
        var isFirstLine = true
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val charCount = Character.charCount(cp)
            val chBytes = line.substring(i, i + charCount).toByteArray(Charsets.UTF_8).size
            val maxContentBytes = if (isFirstLine) 70 else 69 // " " continuation takes 1 byte + 69 + "\r\n" = 72
            if (currentLineBytes + chBytes > maxContentBytes && currentLineBytes > 0) {
                sb.append("\r\n ")
                isFirstLine = false
                currentLineBytes = 0
            }
            sb.append(line, i, i + charCount)
            currentLineBytes += chBytes
            i += charCount
        }
        sb.append("\r\n")
        return sb.toString()
    }

    private fun signWithKeyAndCert(
        privateKey: PrivateKey,
        certChain: List<X509Certificate>,
        inputArchive: File,
        outputArchive: File,
        zipAlignStored: Boolean = true,
        onProgress: (done: Int, total: Int, entryName: String) -> Unit = { _, _, _ -> }
    ): ApkSignResult {
        if (!inputArchive.exists() || !inputArchive.isFile) {
            return ApkSignResult(false, message = "ملف الحزمة غير موجود.")
        }
        if (certChain.isEmpty()) {
            return ApkSignResult(false, message = "شهادة التوقيع غير موجودة.")
        }
        val parentDir = outputArchive.parentFile ?: inputArchive.parentFile
        parentDir?.mkdirs()
        val v1Temp = File(parentDir, ".${outputArchive.name}.${System.currentTimeMillis()}.v1tmp")
        return try {
            val mainAttributes = wrapManifestLine("Manifest-Version: 1.0") +
                wrapManifestLine("Created-By: toolsSA APK Studio Signer") +
                "\r\n"
            val manifestSb = StringBuilder(mainAttributes)
            val sfBodySb = StringBuilder()

            val entryList = mutableListOf<ZipEntry>()
            val seenNames = HashSet<String>()
            ZipFile(inputArchive).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (!ze.isDirectory && !isOldSignatureFile(ze.name) && seenNames.add(ze.name)) {
                        entryList.add(ze)
                    }
                }
                val total = entryList.size.coerceAtLeast(1)
                val countingOut = CountingOutputStream(FileOutputStream(v1Temp))
                ZipOutputStream(countingOut).use { zout ->
                    val sha256 = MessageDigest.getInstance("SHA-256")
                    for ((idx, ze) in entryList.withIndex()) {
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val digestB64 = ApkSignerEngine.base64Encode(sha256.digest(bytes))
                        val shouldStore = ze.method == ZipEntry.STORED ||
                            ze.name.equals("resources.arsc", ignoreCase = true)
                        val outEntry = ApkBuilderEngine.prepareAlignedEntry(
                            name = ze.name,
                            bytes = bytes,
                            stored = shouldStore,
                            zipAlign = zipAlignStored,
                            zout = zout,
                            countingOut = countingOut
                        )
                        zout.putNextEntry(outEntry)
                        zout.write(bytes)
                        zout.closeEntry()

                        val entrySection = wrapManifestLine("Name: ${ze.name}") +
                            wrapManifestLine("SHA-256-Digest: $digestB64") +
                            "\r\n"
                        manifestSb.append(entrySection)
                        val sectionHash = ApkSignerEngine.base64Encode(sha256.digest(entrySection.toByteArray(Charsets.UTF_8)))
                        sfBodySb.append(wrapManifestLine("Name: ${ze.name}"))
                        sfBodySb.append(wrapManifestLine("SHA-256-Digest: $sectionHash"))
                        sfBodySb.append("\r\n")
                        onProgress(idx + 1, total, ze.name)
                    }

                    val manifestBytes = manifestSb.toString().toByteArray(Charsets.UTF_8)
                    zout.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
                    zout.write(manifestBytes)
                    zout.closeEntry()

                    val manifestDigest = ApkSignerEngine.base64Encode(sha256.digest(manifestBytes))
                    val mainAttrDigest = ApkSignerEngine.base64Encode(
                        sha256.digest(mainAttributes.toByteArray(Charsets.UTF_8))
                    )
                    val sfHeader = wrapManifestLine("Signature-Version: 1.0") +
                        wrapManifestLine("Created-By: toolsSA APK Studio Signer") +
                        wrapManifestLine("SHA-256-Digest-Manifest: $manifestDigest") +
                        wrapManifestLine("SHA-256-Digest-Manifest-Main-Attributes: $mainAttrDigest") +
                        wrapManifestLine("X-Android-APK-Signed: 2") +
                        "\r\n"
                    val sfBytes = (sfHeader + sfBodySb.toString()).toByteArray(Charsets.UTF_8)
                    zout.putNextEntry(ZipEntry("META-INF/CERT.SF"))
                    zout.write(sfBytes)
                    zout.closeEntry()

                    val (_, jcaSigAlg, sigExt) = ApkSignatureSchemeV2.resolveAlgorithmIds(privateKey)
                    val sig = Signature.getInstance(jcaSigAlg).apply {
                        initSign(privateKey)
                        update(sfBytes)
                    }
                    val sigBytes = sig.sign()
                    val pkcs7Block = buildPkcs7SignedData(certChain, privateKey, sigBytes)
                    zout.putNextEntry(ZipEntry("META-INF/CERT.$sigExt"))
                    zout.write(pkcs7Block)
                    zout.closeEntry()
                }
            }

            // Append APK Signature Scheme v2 Signing Block (required for Android 11+ / targetSdk >= 30)
            val v2Result = ApkSignatureSchemeV2.signZipWithV2(
                inputZip = v1Temp,
                outputApk = outputArchive,
                privateKey = privateKey,
                certChain = certChain
            )
            v2Result.getOrThrow()

            ApkSignResult(
                success = true,
                signedFilePath = outputArchive.absolutePath,
                entriesSigned = entryList.size,
                message = "تم توقيع الحزمة بنجاح (V1 JAR + V2 APK Sig Block) ومحاذاة Zipalign لـ ${entryList.size} ملف في: ${outputArchive.name}"
            )
        } catch (e: Exception) {
            if (outputArchive.exists() && outputArchive.canonicalPath != inputArchive.canonicalPath) {
                outputArchive.delete()
            }
            ApkSignResult(false, message = "فشل التوقيع: ${e.localizedMessage}")
        } finally {
            if (v1Temp.exists()) v1Temp.delete()
        }
    }

    private fun summarizeX509(entryName: String, cert: X509Certificate): ApkCertificateSummary {
        val der = cert.encoded
        fun digest(alg: String): String = MessageDigest.getInstance(alg).digest(der)
            .joinToString(":") { "%02X".format(Locale.US, it) }
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return ApkCertificateSummary(
            entryName = entryName,
            subject = cert.subjectX500Principal.name,
            issuer = cert.issuerX500Principal.name,
            serialHex = cert.serialNumber.toString(16).uppercase(Locale.US),
            sigAlg = cert.sigAlgName,
            validFrom = df.format(cert.notBefore),
            validTo = df.format(cert.notAfter),
            md5 = digest("MD5"),
            sha1 = digest("SHA-1"),
            sha256 = digest("SHA-256")
        )
    }

    // ---- Pure Kotlin ASN.1 DER X.509 v3 & PKCS#7 Builders ----

    fun buildSelfSignedX509Der(
        publicKeyEncoded: ByteArray,
        privateKey: PrivateKey,
        commonName: String,
        org: String,
        orgUnit: String,
        country: String,
        validityYears: Int
    ): ByteArray {
        val serial = BigInteger(63, SecureRandom()).abs().max(BigInteger.ONE)
        val sigAlgId = derSeq(derOid(1, 2, 840, 113549, 1, 1, 11), derNull()) // sha256WithRSAEncryption
        val safeCountry = country.uppercase(Locale.US).filter { it in 'A'..'Z' }.take(2).ifBlank { "SA" }
        val name = derSeq(
            derRdn(intArrayOf(2, 5, 4, 6), safeCountry, printable = true), // C
            derRdn(intArrayOf(2, 5, 4, 10), org), // O
            derRdn(intArrayOf(2, 5, 4, 11), orgUnit), // OU
            derRdn(intArrayOf(2, 5, 4, 3), commonName) // CN
        )

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.add(Calendar.DAY_OF_YEAR, -1) // buffer against minor device clock skew
        val notBefore = cal.time
        cal.add(Calendar.YEAR, validityYears)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val notAfter = cal.time

        val tbsCert = derSeq(
            derTag(0xA0, derInt(BigInteger.valueOf(2))), // version v3 (2)
            derInt(serial),
            sigAlgId,
            name,
            derSeq(derTime(notBefore), derTime(notAfter)),
            name,
            publicKeyEncoded // already SubjectPublicKeyInfo DER SEQUENCE
        )

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(tbsCert)
        val sigBytes = signer.sign()

        return derSeq(tbsCert, sigAlgId, derBitString(sigBytes))
    }

    private fun buildPkcs7SignedData(
        certChain: List<X509Certificate>,
        privateKey: PrivateKey,
        signatureBytes: ByteArray
    ): ByteArray {
        val signerCert = certChain.first()
        val sha256Alg = derSeq(derOid(2, 16, 840, 1, 101, 3, 4, 2, 1), derNull())
        val keyAlgUpper = privateKey.algorithm.uppercase(Locale.US)
        val sigAlgIdentifier = when {
            keyAlgUpper.contains("EC") -> derSeq(derOid(1, 2, 840, 10045, 4, 3, 2)) // ecdsa-with-SHA256
            keyAlgUpper.contains("DSA") -> derSeq(derOid(2, 16, 840, 1, 101, 3, 4, 3, 2)) // dsa-with-sha256
            else -> derSeq(derOid(1, 2, 840, 113549, 1, 1, 1), derNull()) // rsaEncryption
        }
        val contentInfoData = derSeq(derOid(1, 2, 840, 113549, 1, 7, 1))
        val issuerDer = signerCert.issuerX500Principal.encoded
        val serialDer = derInt(signerCert.serialNumber)
        val signerInfo = derSeq(
            derInt(BigInteger.ONE),
            derSeq(issuerDer, serialDer),
            sha256Alg,
            sigAlgIdentifier,
            derOctetString(signatureBytes)
        )
        val certChunks = certChain.map { it.encoded }.toTypedArray()
        val signedData = derSeq(
            derInt(BigInteger.ONE),
            derSet(sha256Alg),
            contentInfoData,
            derTag(0xA0, *certChunks),
            derSet(signerInfo)
        )
        return derSeq(
            derOid(1, 2, 840, 113549, 1, 7, 2),
            derTag(0xA0, signedData)
        )
    }

    private fun derTag(tag: Int, vararg chunks: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        for (c in chunks) body.write(c)
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(tag)
        writeDerLength(out, bodyBytes.size)
        out.write(bodyBytes)
        return out.toByteArray()
    }

    private fun derSeq(vararg chunks: ByteArray) = derTag(0x30, *chunks)
    private fun derSet(vararg chunks: ByteArray) = derTag(0x31, *chunks)
    private fun derNull() = byteArrayOf(0x05, 0x00)
    private fun derOctetString(bytes: ByteArray) = derTag(0x04, bytes)
    private fun derInt(v: BigInteger) = derTag(0x02, v.toByteArray())

    private fun derBitString(bytes: ByteArray): ByteArray {
        val padded = ByteArray(bytes.size + 1)
        System.arraycopy(bytes, 0, padded, 1, bytes.size)
        return derTag(0x03, padded)
    }

    private fun derRdn(oid: IntArray, value: String, printable: Boolean = false): ByteArray {
        val strTag = if (printable) 0x13 else 0x0C // PrintableString vs UTF8String
        val valBytes = value.toByteArray(Charsets.UTF_8)
        return derSet(derSeq(derOid(*oid), derTag(strTag, valBytes)))
    }

    private fun derTime(date: Date): ByteArray {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = date }
        val year = cal.get(Calendar.YEAR)
        return if (year in 1950..2049) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun derOid(vararg arcs: Int): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            val parts = mutableListOf<Int>()
            parts.add(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                parts.add((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            for (j in parts.lastIndex downTo 0) body.write(parts[j])
        }
        return derTag(0x06, body.toByteArray())
    }

    private fun writeDerLength(out: ByteArrayOutputStream, len: Int) {
        if (len < 128) {
            out.write(len)
        } else {
            val bytes = mutableListOf<Int>()
            var n = len
            while (n > 0) {
                bytes.add(n and 0xFF)
                n = n ushr 8
            }
            out.write(0x80 or bytes.size)
            for (i in bytes.lastIndex downTo 0) out.write(bytes[i])
        }
    }
}

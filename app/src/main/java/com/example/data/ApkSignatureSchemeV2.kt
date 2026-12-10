package com.example.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec

data class ApkV2VerificationResult(
    val hasV2Block: Boolean,
    val hasV3Block: Boolean = false,
    val isValid: Boolean = false,
    val certificates: List<X509Certificate> = emptyList(),
    val error: String? = null
)

object ApkSignatureSchemeV2 {

    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
    private const val APK_SIGNATURE_SCHEME_V2_BLOCK_ID = 0x7109871a
    private const val APK_SIGNATURE_SCHEME_V3_BLOCK_ID = 0xf05368c0.toInt()
    private const val APK_SIGNATURE_SCHEME_V31_BLOCK_ID = 0x1b93ad61
    private const val VERITY_PADDING_BLOCK_ID = 0x42726577
    private const val CONTENT_DIGEST_CHUNK_SIZE = 1024 * 1024

    private const val SIG_RSA_PKCS1_V15_WITH_SHA256 = 0x0103
    private const val SIG_ECDSA_WITH_SHA256 = 0x0201
    private const val SIG_DSA_WITH_SHA256 = 0x0301

    data class ZipSections(
        val fileLength: Long,
        val cdOffset: Long,
        val cdSize: Long,
        val eocdOffset: Long,
        val eocdBytes: ByteArray
    )

    fun resolveAlgorithmIds(privateKey: PrivateKey): Triple<Int, String, String> {
        val alg = privateKey.algorithm.uppercase()
        return when {
            alg.contains("EC") -> Triple(SIG_ECDSA_WITH_SHA256, "SHA256withECDSA", "EC")
            alg.contains("DSA") -> Triple(SIG_DSA_WITH_SHA256, "SHA256withDSA", "DSA")
            else -> Triple(SIG_RSA_PKCS1_V15_WITH_SHA256, "SHA256withRSA", "RSA")
        }
    }

    /**
     * Inserts a spec-compliant APK Signature Scheme v2 Signing Block into [inputZip] and writes to [outputApk].
     * Zip entries stay untouched at their exact byte offsets before Central Directory, preserving Zipalign.
     */
    fun signZipWithV2(
        inputZip: File,
        outputApk: File,
        privateKey: PrivateKey,
        certChain: List<X509Certificate>
    ): Result<Unit> {
        if (!inputZip.exists() || !inputZip.isFile) {
            return Result.failure(IllegalArgumentException("ملف الحزمة المؤقت غير موجود."))
        }
        if (certChain.isEmpty()) {
            return Result.failure(IllegalArgumentException("شهادة X.509 مطلوبة لتوقيع APK v2."))
        }
        return try {
            val tmpOut = if (inputZip.canonicalPath == outputApk.canonicalPath) {
                File(outputApk.parentFile, ".${outputApk.name}.v2tmp")
            } else {
                outputApk
            }
            tmpOut.parentFile?.mkdirs()

            RandomAccessFile(inputZip, "r").use { raf ->
                val zip = findZipSections(raf)
                // If input somehow already had an APK Signing Block, fail safe using cdOffset directly
                // (fresh ZipOutputStream output never has a signing block before cdOffset).
                val eocdForDigest = zip.eocdBytes.copyOf()
                putUInt32LE(eocdForDigest, 16, zip.cdOffset)

                val contentDigest = computeChunkedSha256Digest(
                    raf = raf,
                    section1End = zip.cdOffset,
                    cdOffset = zip.cdOffset,
                    eocdOffset = zip.eocdOffset,
                    eocdForDigest = eocdForDigest
                )

                val (sigAlgId, jcaSigAlg, _) = resolveAlgorithmIds(privateKey)
                val signedData = buildSignedData(sigAlgId, contentDigest, certChain)

                val sigBytes = Signature.getInstance(jcaSigAlg).run {
                    initSign(privateKey)
                    update(signedData)
                    sign()
                }

                val pubKeyBytes = certChain.first().publicKey.encoded
                val signerBytes = buildSignerBytes(signedData, sigAlgId, sigBytes, pubKeyBytes)
                val v2BlockValue = lengthPrefixed32(lengthPrefixed32(signerBytes))
                val signingBlock = buildApkSigningBlock(v2BlockValue)

                FileOutputStream(tmpOut).use { fos ->
                    // 1. Copy ZIP entries section [0 .. cdOffset)
                    copyRange(raf, fos, 0L, zip.cdOffset)
                    // 2. Write APK Signing Block
                    fos.write(signingBlock)
                    // 3. Copy Central Directory [cdOffset .. eocdOffset)
                    copyRange(raf, fos, zip.cdOffset, zip.eocdOffset - zip.cdOffset)
                    // 4. Write patched EOCD with updated Central Directory offset
                    val patchedEocd = zip.eocdBytes.copyOf()
                    putUInt32LE(patchedEocd, 16, zip.cdOffset + signingBlock.size.toLong())
                    fos.write(patchedEocd)
                }
            }

            if (tmpOut != outputApk) {
                if (outputApk.exists() && !outputApk.delete()) {
                    throw IllegalStateException("تعذر استبدال ملف APK الناتج.")
                }
                if (!tmpOut.renameTo(outputApk)) {
                    tmpOut.copyTo(outputApk, overwrite = true)
                    tmpOut.delete()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Verifies APK Signature Scheme v2 block integrity, cryptographic signature, and 1MB chunked SHA-256 content digest.
     */
    fun verifyV2Signature(apkFile: File): ApkV2VerificationResult {
        if (!apkFile.exists() || !apkFile.isFile) {
            return ApkV2VerificationResult(hasV2Block = false, error = "الملف غير موجود")
        }
        return try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val zip = findZipSections(raf)
                if (zip.cdOffset < 32L) {
                    return ApkV2VerificationResult(hasV2Block = false)
                }

                val magicBuf = ByteArray(16)
                raf.seek(zip.cdOffset - 16L)
                raf.readFully(magicBuf)
                if (!magicBuf.contentEquals(APK_SIG_BLOCK_MAGIC)) {
                    return ApkV2VerificationResult(hasV2Block = false)
                }

                val sizeBuf = ByteArray(8)
                raf.seek(zip.cdOffset - 24L)
                raf.readFully(sizeBuf)
                val bottomSize = ByteBuffer.wrap(sizeBuf).order(ByteOrder.LITTLE_ENDIAN).long
                if (bottomSize < 24L || bottomSize > zip.cdOffset - 8L) {
                    return ApkV2VerificationResult(hasV2Block = true, isValid = false, error = "حجم كتلة التوقيع v2 غير صالح")
                }

                val blockStart = zip.cdOffset - bottomSize - 8L
                raf.seek(blockStart)
                raf.readFully(sizeBuf)
                val topSize = ByteBuffer.wrap(sizeBuf).order(ByteOrder.LITTLE_ENDIAN).long
                if (topSize != bottomSize) {
                    return ApkV2VerificationResult(hasV2Block = true, isValid = false, error = "عدم تطابق حجم كتلة التوقيع v2")
                }

                val pairsLen = (zip.cdOffset - 24L - (blockStart + 8L)).toInt()
                if (pairsLen <= 0 || pairsLen > 32 * 1024 * 1024) {
                    return ApkV2VerificationResult(hasV2Block = true, isValid = false, error = "طول أزواج كتلة التوقيع غير صالح")
                }
                val pairsBytes = ByteArray(pairsLen)
                raf.seek(blockStart + 8L)
                raf.readFully(pairsBytes)

                val pb = ByteBuffer.wrap(pairsBytes).order(ByteOrder.LITTLE_ENDIAN)
                var v2Value: ByteArray? = null
                var hasV3 = false
                while (pb.remaining() >= 12) {
                    val pairLen = pb.long
                    if (pairLen < 4L || pairLen > pb.remaining()) break
                    val pairId = pb.int
                    val valBytes = ByteArray((pairLen - 4L).toInt())
                    pb.get(valBytes)
                    when (pairId) {
                        APK_SIGNATURE_SCHEME_V2_BLOCK_ID -> v2Value = valBytes
                        APK_SIGNATURE_SCHEME_V3_BLOCK_ID, APK_SIGNATURE_SCHEME_V31_BLOCK_ID -> hasV3 = true
                    }
                }

                if (v2Value == null) {
                    return ApkV2VerificationResult(hasV2Block = false, hasV3Block = hasV3, isValid = hasV3)
                }

                val eocdForDigest = zip.eocdBytes.copyOf()
                putUInt32LE(eocdForDigest, 16, blockStart)
                val expectedDigest = computeChunkedSha256Digest(
                    raf = raf,
                    section1End = blockStart,
                    cdOffset = zip.cdOffset,
                    eocdOffset = zip.eocdOffset,
                    eocdForDigest = eocdForDigest
                )

                val parsed = verifyV2BlockValue(v2Value, expectedDigest)
                ApkV2VerificationResult(
                    hasV2Block = true,
                    hasV3Block = hasV3,
                    isValid = parsed.first,
                    certificates = parsed.second,
                    error = parsed.third
                )
            }
        } catch (e: Exception) {
            ApkV2VerificationResult(hasV2Block = false, isValid = false, error = e.localizedMessage)
        }
    }

    private fun verifyV2BlockValue(
        v2Value: ByteArray,
        expectedContentDigest: ByteArray
    ): Triple<Boolean, List<X509Certificate>, String?> {
        val buf = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
        val signersSlice = readLengthPrefixedSlice(buf) ?: return Triple(false, emptyList(), "بيانات الموقّعين فارغة")
        val cf = CertificateFactory.getInstance("X.509")
        val allCerts = mutableListOf<X509Certificate>()
        var verifiedSignerCount = 0

        while (signersSlice.hasRemaining()) {
            val signerSlice = readLengthPrefixedSlice(signersSlice)
                ?: return Triple(false, allCerts, "سجل موقّع v2 تالف")
            val signedDataBytes = readLengthPrefixedBytes(signerSlice)
                ?: return Triple(false, allCerts, "بيانات signedData مفقودة")
            val sigsSlice = readLengthPrefixedSlice(signerSlice)
                ?: return Triple(false, allCerts, "قائمة التوقيعات v2 مفقودة")
            val pubKeyBytes = readLengthPrefixedBytes(signerSlice)
                ?: return Triple(false, allCerts, "المفتاح العام v2 مفقود")

            val signaturesList = mutableListOf<Pair<Int, ByteArray>>()
            while (sigsSlice.hasRemaining()) {
                val sigItem = readLengthPrefixedSlice(sigsSlice)
                    ?: return Triple(false, allCerts, "عنصر توقيع v2 تالف")
                if (sigItem.remaining() < 8) return Triple(false, allCerts, "عنصر توقيع v2 قصير")
                val algId = sigItem.int
                val sigBytes = readLengthPrefixedBytes(sigItem)
                    ?: return Triple(false, allCerts, "بايتات التوقيع v2 مفقودة")
                signaturesList.add(algId to sigBytes)
            }
            if (signaturesList.isEmpty()) return Triple(false, allCerts, "لا توجد تواقيع داخل v2")

            val sdBuf = ByteBuffer.wrap(signedDataBytes).order(ByteOrder.LITTLE_ENDIAN)
            val digestsSlice = readLengthPrefixedSlice(sdBuf)
                ?: return Triple(false, allCerts, "قائمة البصمات v2 مفقودة")
            val certsSlice = readLengthPrefixedSlice(sdBuf)
                ?: return Triple(false, allCerts, "قائمة الشهادات v2 مفقودة")

            val digestMap = linkedMapOf<Int, ByteArray>()
            while (digestsSlice.hasRemaining()) {
                val dItem = readLengthPrefixedSlice(digestsSlice)
                    ?: return Triple(false, allCerts, "عنصر بصمة v2 تالف")
                if (dItem.remaining() < 8) return Triple(false, allCerts, "عنصر بصمة v2 قصير")
                val algId = dItem.int
                val dBytes = readLengthPrefixedBytes(dItem)
                    ?: return Triple(false, allCerts, "قيمة بصمة v2 مفقودة")
                digestMap[algId] = dBytes
            }

            val signerCerts = mutableListOf<X509Certificate>()
            while (certsSlice.hasRemaining()) {
                val cBytes = readLengthPrefixedBytes(certsSlice)
                    ?: return Triple(false, allCerts, "شهادة v2 تالفة")
                val x509 = cf.generateCertificate(ByteArrayInputStream(cBytes)) as X509Certificate
                signerCerts.add(x509)
            }
            if (signerCerts.isEmpty()) return Triple(false, allCerts, "لم يتم تضمين شهادة في v2")
            if (!signerCerts.first().publicKey.encoded.contentEquals(pubKeyBytes)) {
                return Triple(false, allCerts, "عدم تطابق المفتاح العام للشهادة مع توقيع v2")
            }
            allCerts.addAll(signerCerts)

            // Verify strongest supported signature + content digest
            val chosen = signaturesList.firstOrNull { (alg, _) ->
                alg == SIG_RSA_PKCS1_V15_WITH_SHA256 || alg == SIG_ECDSA_WITH_SHA256 || alg == SIG_DSA_WITH_SHA256
            } ?: return Triple(false, allCerts, "خوارزمية توقيع v2 غير مدعومة")

            val (algId, sigBytes) = chosen
            val (keyFactoryAlg, jcaSigAlg) = when (algId) {
                SIG_ECDSA_WITH_SHA256 -> "EC" to "SHA256withECDSA"
                SIG_DSA_WITH_SHA256 -> "DSA" to "SHA256withDSA"
                else -> "RSA" to "SHA256withRSA"
            }
            val pubKey = KeyFactory.getInstance(keyFactoryAlg).generatePublic(X509EncodedKeySpec(pubKeyBytes))
            val sigOk = Signature.getInstance(jcaSigAlg).run {
                initVerify(pubKey)
                update(signedDataBytes)
                verify(sigBytes)
            }
            if (!sigOk) {
                return Triple(false, allCerts, "التوقيع التشفيري لكتلة v2 غير صالح")
            }

            val digestInBlock = digestMap[algId]
                ?: return Triple(false, allCerts, "بصمة المحتوى لخوارزمية $algId غير موجودة")
            if (!digestInBlock.contentEquals(expectedContentDigest)) {
                return Triple(false, allCerts, "تطابق SHA-256 لمحتوى APK في v2 مكسور (تم تعديل الملف)")
            }
            verifiedSignerCount++
        }

        return if (verifiedSignerCount > 0) {
            Triple(true, allCerts, null)
        } else {
            Triple(false, allCerts, "لا يوجد موقّع v2")
        }
    }

    fun findZipSections(raf: RandomAccessFile): ZipSections {
        val len = raf.length()
        if (len < 22L) throw IllegalArgumentException("ملف ZIP قصير جداً ($len بايت)")
        val maxTail = minOf(len, 65535L + 22L).toInt()
        val tailStart = len - maxTail
        val tail = ByteArray(maxTail)
        raf.seek(tailStart)
        raf.readFully(tail)

        val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        var eocdPosInTail = -1
        for (i in (maxTail - 22) downTo 0) {
            if (buf.getInt(i) == 0x06054b50) {
                val commentLen = buf.getShort(i + 20).toInt() and 0xFFFF
                if (i + 22 + commentLen == maxTail) {
                    eocdPosInTail = i
                    break
                }
            }
        }
        if (eocdPosInTail < 0) throw IllegalArgumentException("لم يتم العثور على EOCD في أرشيف APK")

        val cdSize = buf.getInt(eocdPosInTail + 12).toLong() and 0xFFFFFFFFL
        val cdOffset = buf.getInt(eocdPosInTail + 16).toLong() and 0xFFFFFFFFL
        val eocdOffset = tailStart + eocdPosInTail.toLong()
        if (cdOffset + cdSize > eocdOffset) {
            throw IllegalArgumentException("إزاحة الدليل المركزي لملف ZIP غير صالحة")
        }
        val eocdBytes = tail.copyOfRange(eocdPosInTail, maxTail)
        return ZipSections(
            fileLength = len,
            cdOffset = cdOffset,
            cdSize = cdSize,
            eocdOffset = eocdOffset,
            eocdBytes = eocdBytes
        )
    }

    private fun computeChunkedSha256Digest(
        raf: RandomAccessFile,
        section1End: Long,
        cdOffset: Long,
        eocdOffset: Long,
        eocdForDigest: ByteArray
    ): ByteArray {
        val chunkDigests = ByteArrayOutputStream()
        var chunkCount = 0
        val sha = MessageDigest.getInstance("SHA-256")
        val prefix = ByteArray(5)
        val ioBuf = ByteArray(CONTENT_DIGEST_CHUNK_SIZE)

        fun digestRange(start: Long, length: Long) {
            var remaining = length
            raf.seek(start)
            while (remaining > 0L) {
                val toRead = minOf(remaining, CONTENT_DIGEST_CHUNK_SIZE.toLong()).toInt()
                raf.readFully(ioBuf, 0, toRead)
                prefix[0] = 0xA5.toByte()
                putUInt32LE(prefix, 1, toRead.toLong())
                sha.reset()
                sha.update(prefix)
                sha.update(ioBuf, 0, toRead)
                chunkDigests.write(sha.digest())
                chunkCount++
                remaining -= toRead
            }
        }

        digestRange(0L, section1End)
        digestRange(cdOffset, eocdOffset - cdOffset)

        // Section 3: EOCD (usually 22 bytes, chunked by 1MB)
        var eocdPos = 0
        while (eocdPos < eocdForDigest.size) {
            val toRead = minOf(eocdForDigest.size - eocdPos, CONTENT_DIGEST_CHUNK_SIZE)
            prefix[0] = 0xA5.toByte()
            putUInt32LE(prefix, 1, toRead.toLong())
            sha.reset()
            sha.update(prefix)
            sha.update(eocdForDigest, eocdPos, toRead)
            chunkDigests.write(sha.digest())
            chunkCount++
            eocdPos += toRead
        }

        val topPrefix = ByteArray(5)
        topPrefix[0] = 0x5A.toByte()
        putUInt32LE(topPrefix, 1, chunkCount.toLong())
        sha.reset()
        sha.update(topPrefix)
        sha.update(chunkDigests.toByteArray())
        return sha.digest()
    }

    private fun buildSignedData(
        sigAlgId: Int,
        contentDigest: ByteArray,
        certChain: List<X509Certificate>
    ): ByteArray {
        val digestEntry = ByteArrayOutputStream().apply {
            write(uint32LE(sigAlgId.toLong()))
            write(lengthPrefixed32(contentDigest))
        }.toByteArray()
        val digestsSeq = lengthPrefixed32(digestEntry)

        val certsOut = ByteArrayOutputStream()
        for (cert in certChain) {
            certsOut.write(lengthPrefixed32(cert.encoded))
        }

        return ByteArrayOutputStream().apply {
            write(lengthPrefixed32(digestsSeq))
            write(lengthPrefixed32(certsOut.toByteArray()))
            write(uint32LE(0L)) // additional attributes (empty)
        }.toByteArray()
    }

    private fun buildSignerBytes(
        signedData: ByteArray,
        sigAlgId: Int,
        signatureBytes: ByteArray,
        publicKeyEncoded: ByteArray
    ): ByteArray {
        val sigItem = ByteArrayOutputStream().apply {
            write(uint32LE(sigAlgId.toLong()))
            write(lengthPrefixed32(signatureBytes))
        }.toByteArray()
        val sigsSeq = lengthPrefixed32(sigItem)

        return ByteArrayOutputStream().apply {
            write(lengthPrefixed32(signedData))
            write(lengthPrefixed32(sigsSeq))
            write(lengthPrefixed32(publicKeyEncoded))
        }.toByteArray()
    }

    private fun buildApkSigningBlock(v2BlockValue: ByteArray): ByteArray {
        val v2Pair = ByteArrayOutputStream().apply {
            write(uint64LE(4L + v2BlockValue.size.toLong()))
            write(uint32LE(APK_SIGNATURE_SCHEME_V2_BLOCK_ID.toLong() and 0xFFFFFFFFL))
            write(v2BlockValue)
        }.toByteArray()

        // Align total signing block size to 4096-byte page boundary using Verity padding ID 0x42726577
        val unpaddedTotal = 8 + v2Pair.size + 8 + 16
        val rem = unpaddedTotal % 4096
        val padPair = if (rem != 0) {
            val needed = 4096 - rem
            val padValLen = if (needed >= 12) needed - 12 else needed + 4096 - 12
            ByteArrayOutputStream().apply {
                write(uint64LE(4L + padValLen.toLong()))
                write(uint32LE(VERITY_PADDING_BLOCK_ID.toLong()))
                write(ByteArray(padValLen))
            }.toByteArray()
        } else {
            ByteArray(0)
        }

        val sizeOfBlock = v2Pair.size.toLong() + padPair.size.toLong() + 8L + 16L
        return ByteArrayOutputStream(sizeOfBlock.toInt() + 8).apply {
            write(uint64LE(sizeOfBlock))
            write(v2Pair)
            write(padPair)
            write(uint64LE(sizeOfBlock))
            write(APK_SIG_BLOCK_MAGIC)
        }.toByteArray()
    }

    private fun copyRange(raf: RandomAccessFile, out: FileOutputStream, start: Long, length: Long) {
        val buf = ByteArray(64 * 1024)
        var remaining = length
        raf.seek(start)
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            raf.readFully(buf, 0, toRead)
            out.write(buf, 0, toRead)
            remaining -= toRead
        }
    }

    private fun readLengthPrefixedSlice(buf: ByteBuffer): ByteBuffer? {
        if (buf.remaining() < 4) return null
        val len = buf.int
        if (len < 0 || len > buf.remaining()) return null
        val slice = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
        slice.limit(len)
        buf.position(buf.position() + len)
        return slice
    }

    private fun readLengthPrefixedBytes(buf: ByteBuffer): ByteArray? {
        if (buf.remaining() < 4) return null
        val len = buf.int
        if (len < 0 || len > buf.remaining()) return null
        val arr = ByteArray(len)
        buf.get(arr)
        return arr
    }

    private fun lengthPrefixed32(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(data.size)
            .put(data)
            .array()
    }

    private fun uint32LE(v: Long): ByteArray {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()
    }

    private fun uint64LE(v: Long): ByteArray {
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
    }

    private fun putUInt32LE(arr: ByteArray, offset: Int, v: Long) {
        arr[offset] = (v and 0xFF).toByte()
        arr[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        arr[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        arr[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}

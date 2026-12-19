package cu.mitvplus.raat.data.portal

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class RangerMode(val route: String, val keySalt: String) {
    LIVE("/slb/v9/live", "93DDB237F6944625B0A1914C5ED4A15F"),
    VOD("/slb/v11/vod", "9B4F4CE2168E11EF8DCE000C297524BB")
}

/**
 * Native ARM64 Ranger SLB codec & header signer (libtitan / ranger-jni).
 *
 * Implements:
 * - Modified MD5 (custom Round 1 word permutation) key derivation & Live `sign_o3` resource signing
 * - MurmurHash3 x64 128-bit IV derivation (`http://encrypt.io?scheme=aes-cbc-128-o2&...`)
 * - AES-128-CBC (PKCS#7) + custom-alphabet Base64 transport for `/slb/v9/live` and `/slb/v11/vod`
 * - `Ranger-Id` request header generator (Murmur3 x86_32 checksum + nonce-rotated alphabet)
 * - `cdn_type = "1"` `/live/<playCode>.(ts|mp4)` SLB path builder
 */
object RangerCodec {

    private const val RANGER_ALPHABET =
        "jWB7YtC3n9iXbEkUcJl1VxF4STpQoOIaRmh2M-efAgLwPqGr6uyD5vNsdH_Kz0Z8"
    private const val RANGER_ID_BASE_ALPHABET =
        "B8oOvNYtn9RPijWXbcJqGyD5Eklmh21V_efAgLC3wxF4STpQr6usdHM-Kz0IaUZ7"
    private const val STANDARD_BASE64 =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private const val MAX_CIPHER_BYTES = 65536
    private const val IV_MURMUR_SEED = 1597135542L

    private val RANGER_STD_TO_CUSTOM = IntArray(128) { -1 }.apply {
        for (i in STANDARD_BASE64.indices) {
            this[STANDARD_BASE64[i].code] = RANGER_ALPHABET[i].code
        }
    }
    private val RANGER_CUSTOM_TO_STD = IntArray(128) { -1 }.apply {
        for (i in RANGER_ALPHABET.indices) {
            this[RANGER_ALPHABET[i].code] = STANDARD_BASE64[i].code
        }
    }

    private val MD5_TABLE = longArrayOf(
        0xd76aa478L, 0xe8c7b756L, 0x242070dbL, 0xc1bdceeeL,
        0xf57c0fafL, 0x4787c62aL, 0xa8304613L, 0xfd469501L,
        0x698098d8L, 0x8b44f7afL, 0xffff5bb1L, 0x895cd7beL,
        0x6b901122L, 0xfd987193L, 0xa679438eL, 0x49b40821L,
        0xf61e2562L, 0xc040b340L, 0x265e5a51L, 0xe9b6c7aaL,
        0xd62f105dL, 0x02441453L, 0xd8a1e681L, 0xe7d3fbc8L,
        0x21e1cde6L, 0xc33707d6L, 0xf4d50d87L, 0x455a14edL,
        0xa9e3e905L, 0xfcefa3f8L, 0x676f02d9L, 0x8d2a4c8aL,
        0xfffa3942L, 0x8771f681L, 0x6d9d6122L, 0xfde5380cL,
        0xa4beea44L, 0x4bdecfa9L, 0xf6bb4b60L, 0xbebfbc70L,
        0x289b7ec6L, 0xeaa127faL, 0xd46f3085L, 0x04881d05L,
        0xd9d4d039L, 0xe6bd99e5L, 0x1fa27cf8L, 0xc4ac5665L,
        0xf4292244L, 0x432aff97L, 0xab9423a7L, 0xfc93a039L,
        0x655b59c3L, 0x8f0ccc92L, 0xffecc47dL, 0x85845dd1L,
        0x6fa87e4fL, 0xfe2ce6e0L, 0xa3014314L, 0x4e0811a1L,
        0xf7537e82L, 0xbd3af235L, 0x2da7d2bbL, 0xeb86d391L
    )
    private val MD5_SHIFTS = intArrayOf(
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
    )
    private val MD5_ROUND1_WORDS = intArrayOf(10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5)
    private val LIVE_SIGN_SALT = byteArrayOf(
        0x73, 0x61, 0x6c, 0x74, 0x33, 0x33, 0x33, 0x33, 0x3d, 0x34,
        0x98.toByte(), 0x0d, 0x0a, 0x15, 0x32,
        0xc9.toByte(), 0xc3.toByte(), 0x82.toByte(), 0x17, 0x08, 0xc0.toByte()
    )

    private val HEX_DIGITS = "0123456789abcdef".toCharArray()

    fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_DIGITS[v ushr 4]
            out[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
        }
        return String(out)
    }

    fun fromHexOrNull(hex: String): ByteArray? {
        if (hex.length != 32) return null
        val out = ByteArray(16)
        for (i in 0 until 16) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun rotl32(value: Long, shift: Int): Long {
        val v = value and 0xFFFFFFFFL
        return ((v shl shift) or (v ushr (32 - shift))) and 0xFFFFFFFFL
    }

    fun modifiedMd5(input: ByteArray): ByteArray {
        val t = input.size
        val padZeroCount = (56 - ((t + 1) % 64) + 64) % 64
        val padded = ByteArray(t + 1 + padZeroCount + 8)
        System.arraycopy(input, 0, padded, 0, t)
        padded[t] = 0x80.toByte()
        val bitLen = t.toLong() * 8L
        for (i in 0 until 8) {
            padded[t + 1 + padZeroCount + i] = ((bitLen ushr (8 * i)) and 0xFFL).toByte()
        }

        val state = longArrayOf(0x67452301L, 0xefcdab89L, 0x98badcfeL, 0x10325476L)
        val words = LongArray(16)
        var blockOffset = 0
        while (blockOffset < padded.size) {
            for (i in 0 until 16) {
                val base = blockOffset + i * 4
                words[i] = ((padded[base].toLong() and 0xFFL) or
                    ((padded[base + 1].toLong() and 0xFFL) shl 8) or
                    ((padded[base + 2].toLong() and 0xFFL) shl 16) or
                    ((padded[base + 3].toLong() and 0xFFL) shl 24)) and 0xFFFFFFFFL
            }
            var a = state[0]
            var b = state[1]
            var c = state[2]
            var d = state[3]
            for (i in 0 until 64) {
                val f: Long
                val g: Int
                when {
                    i < 16 -> {
                        f = ((b and c) or ((b xor 0xFFFFFFFFL) and d)) and 0xFFFFFFFFL
                        g = MD5_ROUND1_WORDS[i]
                    }
                    i < 32 -> {
                        f = ((d and b) or ((d xor 0xFFFFFFFFL) and c)) and 0xFFFFFFFFL
                        g = (5 * i + 1) % 16
                    }
                    i < 48 -> {
                        f = (b xor c xor d) and 0xFFFFFFFFL
                        g = (3 * i + 5) % 16
                    }
                    else -> {
                        f = (c xor (b or (d xor 0xFFFFFFFFL))) and 0xFFFFFFFFL
                        g = (7 * i) % 16
                    }
                }
                val next = (b + rotl32((a + f + MD5_TABLE[i] + words[g]) and 0xFFFFFFFFL, MD5_SHIFTS[i])) and 0xFFFFFFFFL
                a = d
                d = c
                c = b
                b = next
            }
            state[0] = (state[0] + a) and 0xFFFFFFFFL
            state[1] = (state[1] + b) and 0xFFFFFFFFL
            state[2] = (state[2] + c) and 0xFFFFFFFFL
            state[3] = (state[3] + d) and 0xFFFFFFFFL
            blockOffset += 64
        }

        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = ((state[i / 4] ushr (8 * (i % 4))) and 0xFFL).toByte()
        }
        return out
    }

    private fun little64(data: ByteArray, offset: Int, count: Int): Long {
        var result = 0L
        for (i in 0 until count) {
            result = result or ((data[offset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return result
    }

    private fun fmix64(x: Long): Long {
        var k = x
        k = k xor (k ushr 33)
        k *= 0xff51afd7ed558ccdUL.toLong()
        k = k xor (k ushr 33)
        k *= 0xc4ceb9fe1a85ec53UL.toLong()
        return k xor (k ushr 33)
    }

    private fun murmur3X64_128(data: ByteArray, seed: Long = IV_MURMUR_SEED): ByteArray {
        val c1 = 0x87c37b91114253d5UL.toLong()
        val c2 = 0x4cf5ad432745937fL
        var h1 = seed
        var h2 = seed

        var i = 0
        while (i + 16 <= data.size) {
            val k1 = little64(data, i, 8)
            val k2 = little64(data, i + 8, 8)
            h1 = h1 xor (java.lang.Long.rotateLeft(k1 * c1, 31) * c2)
            h1 = java.lang.Long.rotateLeft(h1, 27)
            h1 = (h1 + h2) * 5L + 0x52dce729L
            h2 = h2 xor (java.lang.Long.rotateLeft(k2 * c2, 33) * c1)
            h2 = java.lang.Long.rotateLeft(h2, 31)
            h2 = (h2 + h1) * 5L + 0x38495ab5L
            i += 16
        }

        val rest = data.size % 16
        val tailOffset = (data.size / 16) * 16
        if (rest > 8) {
            h2 = h2 xor (java.lang.Long.rotateLeft(little64(data, tailOffset + 8, rest - 8) * c2, 33) * c1)
        }
        if (rest > 0) {
            h1 = h1 xor (java.lang.Long.rotateLeft(little64(data, tailOffset, minOf(8, rest)) * c1, 31) * c2)
        }

        val len = data.size.toLong()
        h1 = h1 xor len
        h2 = h2 xor len
        h1 += h2
        h2 += h1
        h1 = fmix64(h1)
        h2 = fmix64(h2)
        h1 += h2
        h2 += h1

        val out = ByteArray(16)
        for (idx in 0 until 8) {
            out[idx] = ((h1 ushr (idx * 8)) and 0xFFL).toByte()
            out[idx + 8] = ((h2 ushr (idx * 8)) and 0xFFL).toByte()
        }
        return out
    }

    fun rangerKeyHex(seed: String, mode: RangerMode): String {
        if (seed.length > 4096) return ""
        val input = (seed + mode.keySalt).toByteArray(StandardCharsets.UTF_8)
        return toHex(modifiedMd5(input))
    }

    fun rangerIvHex(keyHex: String, resource: String): String {
        if (fromHexOrNull(keyHex) == null || resource.length > 4096) return ""
        val input = "http://encrypt.io?scheme=aes-cbc-128-o2&key=$keyHex&resource=$resource"
            .toByteArray(StandardCharsets.UTF_8)
        return toHex(murmur3X64_128(input))
    }

    private fun deriveKeyAndIv(
        seed: String,
        mode: RangerMode,
        response: Boolean
    ): Pair<ByteArray, ByteArray>? {
        val keyHex = rangerKeyHex(seed, mode)
        val keyBytes = fromHexOrNull(keyHex) ?: return null
        val resource = (if (response) "resp:" else "req:") + mode.route
        val ivBytes = fromHexOrNull(rangerIvHex(keyHex, resource)) ?: return null
        return keyBytes to ivBytes
    }

    private fun encodeCustomBase64(bytes: ByteArray): String {
        val std = Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.NO_PADDING)
        val out = CharArray(std.length)
        for (i in std.indices) {
            val ch = std[i].code
            val mapped = if (ch < RANGER_STD_TO_CUSTOM.size) RANGER_STD_TO_CUSTOM[ch] else -1
            if (mapped < 0) return ""
            out[i] = mapped.toChar()
        }
        return String(out)
    }

    private fun decodeCustomBase64(wire: String): ByteArray? {
        val maxLen = ((MAX_CIPHER_BYTES + 2) / 3) * 4 + 4
        if (wire.isEmpty() || wire.length > maxLen) return null
        var canonical = wire
        if ('=' in canonical) {
            canonical = canonical.trimEnd('\r', '\n')
        }
        var padding = 0
        while (canonical.isNotEmpty() && canonical.last() == '=') {
            canonical = canonical.dropLast(1)
            padding += 1
        }
        if (padding > 0 && (padding > 2 || padding != (4 - (canonical.length % 4)) % 4)) {
            return null
        }
        if (canonical.isEmpty() || canonical.length % 4 == 1) return null

        val stdBuilder = StringBuilder(canonical.length + 3)
        for (ch in canonical) {
            val code = ch.code
            val mapped = if (code < RANGER_CUSTOM_TO_STD.size) RANGER_CUSTOM_TO_STD[code] else -1
            if (mapped < 0) return null
            stdBuilder.append(mapped.toChar())
        }
        while (stdBuilder.length % 4 != 0) {
            stdBuilder.append('=')
        }

        val bytes = try {
            Base64.decode(stdBuilder.toString(), Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.isEmpty() || bytes.size > MAX_CIPHER_BYTES || bytes.size % 16 != 0) return null
        if (encodeCustomBase64(bytes) != canonical) return null
        return bytes
    }

    fun encode(
        seed: String,
        mode: RangerMode,
        plain: String,
        response: Boolean = false
    ): String? {
        val plainBytes = plain.toByteArray(StandardCharsets.UTF_8)
        if (plainBytes.size >= MAX_CIPHER_BYTES) return null
        val (keyBytes, ivBytes) = deriveKeyAndIv(seed, mode, response) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            val encrypted = cipher.doFinal(plainBytes)
            encodeCustomBase64(encrypted).ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    fun decode(
        seed: String,
        mode: RangerMode,
        wire: String,
        response: Boolean = true
    ): String? {
        val cipherBytes = decodeCustomBase64(wire) ?: return null
        val (keyBytes, ivBytes) = deriveKeyAndIv(seed, mode, response) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
            val decrypted = cipher.doFinal(cipherBytes)
            if (decrypted.isEmpty()) return null
            val pad = decrypted.last().toInt() and 0xFF
            if (pad == 0 || pad > 16 || pad > decrypted.size) return null
            for (i in (decrypted.size - pad) until decrypted.size) {
                if ((decrypted[i].toInt() and 0xFF) != pad) return null
            }
            String(decrypted, 0, decrypted.size - pad, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates the native `Ranger-Id` request identifier header (Murmur3 x86_32(seed=42) checksum +
     * 24-byte big-endian payload encoded with a nonce-rotated custom alphabet).
     */
    fun rangerRequestId(
        userIdNum: Long,
        androidId64: Long,
        seconds: Long,
        nonce: Long
    ): String {
        val prefix = 0x40 or (nonce.toInt() and 63)
        val u32 = userIdNum and 0xFFFFFFFFL
        val s32 = seconds and 0xFFFFFFFFL
        val n32 = nonce and 0xFFFFFFFFL
        val sourceStr = String.format(
            Locale.US,
            "%02x%08x%016x%08x%08x",
            prefix,
            u32,
            androidId64,
            s32,
            n32
        )
        val src = sourceStr.toByteArray(StandardCharsets.US_ASCII) // exact 42 bytes
        var hash = 42L
        var i = 0
        while (i + 4 <= 40) {
            var k = ((src[i].toLong() and 0xFFL) or
                ((src[i + 1].toLong() and 0xFFL) shl 8) or
                ((src[i + 2].toLong() and 0xFFL) shl 16) or
                ((src[i + 3].toLong() and 0xFFL) shl 24)) and 0xFFFFFFFFL
            k = (rotl32((k * 0xcc9e2d51L) and 0xFFFFFFFFL, 15) * 0x1b873593L) and 0xFFFFFFFFL
            hash = (rotl32(hash xor k, 13) * 5L + 0xe6546b64L) and 0xFFFFFFFFL
            i += 4
        }
        val tail = ((src[40].toLong() and 0xFFL) or ((src[41].toLong() and 0xFFL) shl 8)) and 0xFFFFFFFFL
        hash = hash xor ((rotl32((tail * 0xcc9e2d51L) and 0xFFFFFFFFL, 15) * 0x1b873593L) and 0xFFFFFFFFL)
        hash = hash xor 42L
        hash = hash xor (hash ushr 16)
        hash = (hash * 0x85ebca6bL) and 0xFFFFFFFFL
        hash = hash xor (hash ushr 13)
        hash = (hash * 0xc2b2ae35L) and 0xFFFFFFFFL
        hash = hash xor (hash ushr 16)

        val fields = longArrayOf(
            hash,
            u32,
            (androidId64 ushr 32) and 0xFFFFFFFFL,
            androidId64 and 0xFFFFFFFFL,
            s32,
            n32
        )
        val payload = ByteArray(24)
        for (idx in fields.indices) {
            val f = fields[idx]
            payload[idx * 4] = ((f ushr 24) and 0xFFL).toByte()
            payload[idx * 4 + 1] = ((f ushr 16) and 0xFFL).toByte()
            payload[idx * 4 + 2] = ((f ushr 8) and 0xFFL).toByte()
            payload[idx * 4 + 3] = (f and 0xFFL).toByte()
        }

        val offset = (nonce and 63L).toInt()
        val rotated = RANGER_ID_BASE_ALPHABET.substring(offset) + RANGER_ID_BASE_ALPHABET.substring(0, offset)
        val std = Base64.encodeToString(payload, Base64.NO_WRAP)
        if (std.length != 32) return ""

        val out = StringBuilder(34)
        out.append(String.format(Locale.US, "%02x", prefix))
        for (ch in std) {
            val pos = STANDARD_BASE64.indexOf(ch)
            if (pos < 0) return ""
            out.append(rotated[pos])
        }
        return out.toString()
    }

    /**
     * Native `BuildReq` / `0x6752e0` signer: signs the unescaped suffix starting at the first `token=`
     * within `Uri::resource()` (`path + query + fragment`) before any `cdn_type = "1"` path rewrite.
     */
    fun rangerLiveContentAuth(
        resource: String,
        instance: Int = 0,
        momentMs: Long
    ): String {
        if (resource.isEmpty() || resource.length > 8192) return ""
        if (resource.any { it.code < 32 || it.code == 127 }) return ""
        val tokenIdx = resource.indexOf("token=")
        if (tokenIdx < 0 || tokenIdx + 6 == resource.length) return resource
        val extra = "&sign2_method=sign_o3&instance=$instance&start_moment=$momentMs"
        val prefixBytes = (resource.substring(tokenIdx) + extra).toByteArray(StandardCharsets.UTF_8)
        val signInput = ByteArray(prefixBytes.size + LIVE_SIGN_SALT.size)
        System.arraycopy(prefixBytes, 0, signInput, 0, prefixBytes.size)
        System.arraycopy(LIVE_SIGN_SALT, 0, signInput, prefixBytes.size, LIVE_SIGN_SALT.size)
        val sign2 = toHex(modifiedMd5(signInput))
        return "$resource$extra&sign2=$sign2"
    }

    /**
     * Native `0x480314` / `0x4804f4` Live SLB `cdn_type = "1"` path builder:
     * keeps `media_url`'s scheme, authority, and query, replacing only the path with
     * `/live/<playCode>.mp4` (when `AVFormat == "mp4"`) or `/live/<playCode>.ts` otherwise.
     */
    fun rangerSlbLivePath(playCode: String, avFormat: String): String {
        val code = playCode.trim()
        if (code.isEmpty() || code.length > 512 || code == "." || code == "..") return ""
        if (code.any { c ->
                c.code <= 32 || c.code >= 127 || c == '/' || c == '\\' || c == '?' || c == '#' || c == '"'
            }
        ) {
            return ""
        }
        val ext = if (avFormat.equals("mp4", ignoreCase = true)) ".mp4" else ".ts"
        return "/live/$code$ext"
    }

    fun rewriteSlbLiveMediaUrl(mediaUrl: String, playCode: String, avFormat: String): String {
        val newPath = rangerSlbLivePath(playCode, avFormat)
        if (newPath.isEmpty()) return ""
        val schemeEnd = mediaUrl.indexOf("://")
        if (schemeEnd < 0) return ""
        val authorityStart = schemeEnd + 3
        val pathStart = mediaUrl.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        if (pathStart < 0) return mediaUrl + newPath
        val suffixStart = mediaUrl.indexOfAny(charArrayOf('?', '#'), pathStart)
        val suffix = if (suffixStart >= 0) mediaUrl.substring(suffixStart) else ""
        return mediaUrl.substring(0, pathStart) + newPath + suffix
    }

    fun extractUriResource(url: String): String {
        val schemeEnd = url.indexOf("://")
        val authorityStart = if (schemeEnd >= 0) schemeEnd + 3 else 0
        val start = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        if (start < 0) return "/"
        val res = url.substring(start)
        return if (res.startsWith('/')) res else "/$res"
    }
}

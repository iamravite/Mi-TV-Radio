package cu.mitvplus.raat.data.portal

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Exact Kotlin port of XuperSwitch 0.14.1:
 * - packaging/runtime/switch/xuperswitch/service.template.json
 * - include/ranger_codec.hpp & source/ranger_codec.cpp
 * - source/codec.cpp
 * - source/catalog.cpp (valid_source, search_key)
 */
object XuperRangerCodec {

    // service.template.json constants (XuperSwitch 0.14.1)
    val PORTAL_HOSTS: List<String> = listOf(
        "fuxok.nguvmqhpk.com",
        "mptec.dhkrxuzcy.com"
    )
    const val KEY_BASE64: String = "568e194f-d170-4369-96e8-4a457f641880"
    const val APP_ID: String = "com.android.msandroid"
    const val APK_VERSION: String = "43404"
    const val VOD_APK_VERSION: String = "49920"
    const val MANIFEST_VERSION: String = "43500"
    const val ACCOUNT_TYPE: String = "auto"
    const val LOGIN_TYPE: String = "2"
    const val PASSWORD_SALT: String = "ntFT65w6itH!lHCPw7D=@qnsFC5adD28"
    const val PASSWORD_AES_KEY: String = "ntFT65w6itH!lHCP"
    const val LANGUAGE: String = "es"
    const val SPKG_VER: String = "Horizon homebrew"

    enum class RangerMode(val route: String, val businessTag: String, val keySalt: String) {
        LIVE(
            route = "/slb/v9/live",
            businessTag = "live",
            keySalt = "93DDB237F6944625B0A1914C5ED4A15F"
        ),
        VOD(
            route = "/slb/v11/vod",
            businessTag = "vod",
            keySalt = "9B4F4CE2168E11EF8DCE000C297524BB"
        )
    }

    private const val MAX_CIPHER: Int = 65536
    private const val MAX_BODY_ENCODE: Int = 8 * 1024 * 1024
    private const val MAX_BODY_DECODE: Int = 32 * 1024 * 1024

    private const val RANGER_ALPHABET =
        "jWB7YtC3n9iXbEkUcJl1VxF4STpQoOIaRmh2M-efAgLwPqGr6uyD5vNsdH_Kz0Z8"
    private const val RANGER_ID_BASE_ALPHABET =
        "B8oOvNYtn9RPijWXbcJqGyD5Eklmh21V_efAgLC3wxF4STpQr6usdHM-Kz0IaUZ7"
    private const val STANDARD_BASE64 =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val HEX_DIGITS = "0123456789abcdef"

    private val MODIFIED_MD5_TABLE = intArrayOf(
        0xd76aa478.toInt(), 0xe8c7b756.toInt(), 0x242070db.toInt(), 0xc1bdceee.toInt(),
        0xf57c0faf.toInt(), 0x4787c62a.toInt(), 0xa8304613.toInt(), 0xfd469501.toInt(),
        0x698098d8.toInt(), 0x8b44f7af.toInt(), 0xffff5bb1.toInt(), 0x895cd7be.toInt(),
        0x6b901122.toInt(), 0xfd987193.toInt(), 0xa679438e.toInt(), 0x49b40821.toInt(),
        0xf61e2562.toInt(), 0xc040b340.toInt(), 0x265e5a51.toInt(), 0xe9b6c7aa.toInt(),
        0xd62f105d.toInt(), 0x02441453.toInt(), 0xd8a1e681.toInt(), 0xe7d3fbc8.toInt(),
        0x21e1cde6.toInt(), 0xc33707d6.toInt(), 0xf4d50d87.toInt(), 0x455a14ed.toInt(),
        0xa9e3e905.toInt(), 0xfcefa3f8.toInt(), 0x676f02d9.toInt(), 0x8d2a4c8a.toInt(),
        0xfffa3942.toInt(), 0x8771f681.toInt(), 0x6d9d6122.toInt(), 0xfde5380c.toInt(),
        0xa4beea44.toInt(), 0x4bdecfa9.toInt(), 0xf6bb4b60.toInt(), 0xbebfbc70.toInt(),
        0x289b7ec6.toInt(), 0xeaa127fa.toInt(), 0xd46f3085.toInt(), 0x04881d05.toInt(),
        0xd9d4d039.toInt(), 0xe6bd99e5.toInt(), 0x1fa27cf8.toInt(), 0xc4ac5665.toInt(),
        0xf4292244.toInt(), 0x432aff97.toInt(), 0xab9423a7.toInt(), 0xfc93a039.toInt(),
        0x655b59c3.toInt(), 0x8f0ccc92.toInt(), 0xffecc47d.toInt(), 0x85845dd1.toInt(),
        0x6fa87e4f.toInt(), 0xfe2ce6e0.toInt(), 0xa3014314.toInt(), 0x4e0811a1.toInt(),
        0xf7537e82.toInt(), 0xbd3af235.toInt(), 0x2da7d2bb.toInt(), 0xeb86d391.toInt()
    )

    private val MODIFIED_MD5_SHIFTS = intArrayOf(
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
    )

    private val MODIFIED_MD5_FIRST = intArrayOf(
        10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5
    )

    private val LIVE_CONTENT_AUTH_SALT = byteArrayOf(
        0x73, 0x61, 0x6c, 0x74, 0x33, 0x33, 0x33, 0x33,
        0x3d, 0x34, 0x98.toByte(), 0x0d, 0x0a, 0x15, 0x32,
        0xc9.toByte(), 0xc3.toByte(), 0x82.toByte(), 0x17, 0x08, 0xc0.toByte()
    )

    // ─────────────────────────────────────────────────────────────────────────────
    // Hex & Bit Helpers
    // ─────────────────────────────────────────────────────────────────────────────

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_DIGITS[v ushr 4])
            sb.append(HEX_DIGITS[v and 0x0F])
        }
        return sb.toString()
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun unhex16(value: String): ByteArray? {
        if (value.length != 32) return null
        val out = ByteArray(16)
        for (i in 0 until 16) {
            val a = value[i * 2]
            val b = value[i * 2 + 1]
            val hi = if (a in '0'..'9') a - '0' else if (a in 'a'..'f') a - 'a' + 10 else return null
            val lo = if (b in '0'..'9') b - '0' else if (b in 'a'..'f') b - 'a' + 10 else return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun rot32(x: Int, n: Int): Int = (x shl n) or (x ushr (32 - n))
    private fun rot64(x: Long, n: Int): Long = (x shl n) or (x ushr (64 - n))

    private fun little(data: ByteArray, offset: Int, count: Int): Long {
        var result = 0L
        for (i in 0 until count) {
            result = result or ((data[offset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return result
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Modified MD5 & MurmurHash3 x64 128-bit
    // ─────────────────────────────────────────────────────────────────────────────

    internal fun modifiedMd5(data: ByteArray): ByteArray {
        val bitLen = data.size.toLong() * 8L
        val padLen = ((56 - ((data.size + 1) % 64)) + 64) % 64
        val padded = ByteArray(data.size + 1 + padLen + 8)
        System.arraycopy(data, 0, padded, 0, data.size)
        padded[data.size] = 0x80.toByte()
        val lenOffset = padded.size - 8
        for (i in 0 until 8) {
            padded[lenOffset + i] = ((bitLen ushr (8 * i)) and 0xFFL).toByte()
        }

        val state = intArrayOf(
            0x67452301.toInt(),
            0xefcdab89.toInt(),
            0x98badcfe.toInt(),
            0x10325476.toInt()
        )
        val words = IntArray(16)
        var block = 0
        while (block < padded.size) {
            for (i in 0 until 16) {
                words[i] = little(padded, block + i * 4, 4).toInt()
            }
            var a = state[0]
            var b = state[1]
            var c = state[2]
            var d = state[3]
            for (i in 0 until 64) {
                val f: Int
                val g: Int
                when {
                    i < 16 -> {
                        f = (b and c) or (b.inv() and d)
                        g = MODIFIED_MD5_FIRST[i]
                    }
                    i < 32 -> {
                        f = (d and b) or (d.inv() and c)
                        g = (5 * i + 1) % 16
                    }
                    i < 48 -> {
                        f = b xor c xor d
                        g = (3 * i + 5) % 16
                    }
                    else -> {
                        f = c xor (b or d.inv())
                        g = (7 * i) % 16
                    }
                }
                val next = b + rot32(a + f + MODIFIED_MD5_TABLE[i] + words[g], MODIFIED_MD5_SHIFTS[i])
                a = d
                d = c
                c = b
                b = next
            }
            state[0] += a
            state[1] += b
            state[2] += c
            state[3] += d
            block += 64
        }

        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = ((state[i / 4] ushr (8 * (i % 4))) and 0xFF).toByte()
        }
        return out
    }

    private fun mix64(input: Long): Long {
        var x = input
        x = x xor (x ushr 33)
        x *= -0x00ae502812aa7333L // 0xff51afd7ed558ccdULL
        x = x xor (x ushr 33)
        x *= -0x3b314601e57a13adL // 0xc4ceb9fe1a85ec53ULL
        return x xor (x ushr 33)
    }

    private fun murmur128(data: ByteArray): ByteArray {
        val c1 = -0x783c846eeebdac2bL // 0x87c37b91114253d5ULL
        val c2 = 0x4cf5ad432745937fL
        var h1 = 1597135542L
        var h2 = h1

        var i = 0
        while (i + 16 <= data.size) {
            val k1 = little(data, i, 8)
            val k2 = little(data, i + 8, 8)
            h1 = h1 xor (rot64(k1 * c1, 31) * c2)
            h1 = rot64(h1, 27)
            h1 = (h1 + h2) * 5L + 0x52dce729L
            h2 = h2 xor (rot64(k2 * c2, 33) * c1)
            h2 = rot64(h2, 31)
            h2 = (h2 + h1) * 5L + 0x38495ab5L
            i += 16
        }

        val rest = data.size % 16
        val tailOffset = (data.size / 16) * 16
        if (rest > 8) {
            h2 = h2 xor (rot64(little(data, tailOffset + 8, rest - 8) * c2, 33) * c1)
        }
        if (rest > 0) {
            h1 = h1 xor (rot64(little(data, tailOffset, minOf(8, rest)) * c1, 31) * c2)
        }

        h1 = h1 xor data.size.toLong()
        h2 = h2 xor data.size.toLong()
        h1 += h2
        h2 += h1
        h1 = mix64(h1)
        h2 = mix64(h2)
        h1 += h2
        h2 += h1

        val out = ByteArray(16)
        for (j in 0 until 8) {
            out[j] = ((h1 ushr (j * 8)) and 0xFFL).toByte()
            out[j + 8] = ((h2 ushr (j * 8)) and 0xFFL).toByte()
        }
        return out
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Base64 Helpers (Standard, Android-permissive key decoder, Ranger custom)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun standardBase64Encode(bytes: ByteArray, pad: Boolean = true): String {
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0

            sb.append(STANDARD_BASE64[b0 ushr 2])
            sb.append(STANDARD_BASE64[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (has1) {
                sb.append(STANDARD_BASE64[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            } else if (pad) {
                sb.append('=')
            }
            if (has2) {
                sb.append(STANDARD_BASE64[b2 and 0x3F])
            } else if (pad) {
                sb.append('=')
            }
            i += 3
        }
        return sb.toString()
    }

    private fun standardBase64DecodeStrict(input: String): ByteArray? {
        if (input.isEmpty() || input.length % 4 != 0) return null
        var padding = 0
        if (input.endsWith("==")) padding = 2
        else if (input.endsWith("=")) padding = 1

        val outLen = (input.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < input.length) {
            val c0 = STANDARD_BASE64.indexOf(input[i])
            val c1 = STANDARD_BASE64.indexOf(input[i + 1])
            if (c0 < 0 || c1 < 0) return null

            val ch2 = input[i + 2]
            val ch3 = input[i + 3]
            val c2 = if (ch2 == '=') {
                if (i + 4 != input.length) return null
                0
            } else {
                STANDARD_BASE64.indexOf(ch2).also { if (it < 0) return null }
            }
            val c3 = if (ch3 == '=') {
                if (i + 4 != input.length) return null
                0
            } else {
                if (ch2 == '=') return null
                STANDARD_BASE64.indexOf(ch3).also { if (it < 0) return null }
            }

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (ch2 != '=') out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (ch3 != '=') out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    /** Exact port of codec.cpp android_base64() used for decoding key_base64 into 3DES key. */
    private fun androidBase64DecodeKey(input: String): ByteArray {
        val clean = buildString(input.length) {
            for (c in input) {
                if (c != '\r' && c != '\n') append(c)
            }
        }
        val out = ArrayList<Byte>((clean.length * 3) / 4 + 3)
        var i = 0
        while (i + 1 < clean.length) {
            val v = IntArray(4) { -1 }
            for (j in 0 until 4) {
                if (i + j >= clean.length) break
                v[j] = STANDARD_BASE64.indexOf(clean[i + j])
            }
            out.add((((v[0] shl 2) and 252) or ((v[1] ushr 4) and 3)).toByte())
            if (i + 2 < clean.length && clean[i + 2] != '=') {
                out.add((((v[1] shl 4) and 240) or ((v[2] ushr 2) and 15)).toByte())
            }
            if (i + 3 < clean.length && clean[i + 3] != '=') {
                out.add((((v[2] shl 6) and 192) or (v[3] and 63)).toByte())
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun encode64(bytes: ByteArray): String {
        val std = standardBase64Encode(bytes, pad = false)
        val out = StringBuilder(std.length)
        for (c in std) {
            val idx = STANDARD_BASE64.indexOf(c)
            if (idx >= 0) out.append(RANGER_ALPHABET[idx])
        }
        return out.toString()
    }

    private fun decode64(wire: String): ByteArray? {
        val maxLen = ((MAX_CIPHER + 2) / 3) * 4 + 4
        if (wire.isEmpty() || wire.length > maxLen) return null
        var canonical = wire
        // Native decoder 0x6790ac accepts '='-terminated responses with optional trailing CRLF.
        if (canonical.contains('=')) {
            var end = canonical.length
            while (end > 0 && (canonical[end - 1] == '\r' || canonical[end - 1] == '\n')) {
                end--
            }
            canonical = canonical.substring(0, end)
        }
        var padding = 0
        while (canonical.isNotEmpty() && canonical.last() == '=') {
            canonical = canonical.dropLast(1)
            padding++
        }
        if (padding > 0 && (padding > 2 || padding != (4 - canonical.length % 4) % 4)) return null
        if (canonical.isEmpty() || canonical.length % 4 == 1) return null

        val std = StringBuilder(canonical.length + 3)
        for (c in canonical) {
            val idx = RANGER_ALPHABET.indexOf(c)
            if (idx < 0) return null
            std.append(STANDARD_BASE64[idx])
        }
        while (std.length % 4 != 0) std.append('=')
        val bytes = standardBase64DecodeStrict(std.toString()) ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_CIPHER || bytes.size % 16 != 0) return null
        if (encode64(bytes) != canonical) return null
        return bytes
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Ranger Public Primitives (1:1 with ranger_codec.cpp)
    // ─────────────────────────────────────────────────────────────────────────────

    fun rangerKeyHex(seed: String, mode: RangerMode): String {
        if (seed.length > 4096) return ""
        val input = (seed + mode.keySalt).toByteArray(StandardCharsets.UTF_8)
        return toHex(modifiedMd5(input))
    }

    fun rangerIvHex(keyHex: String, resource: String): String {
        if (unhex16(keyHex) == null || resource.length > 4096) return ""
        val uri = "http://encrypt.io?scheme=aes-cbc-128-o2&key=$keyHex&resource=$resource"
        return toHex(murmur128(uri.toByteArray(StandardCharsets.UTF_8)))
    }

    private fun material(seed: String, mode: RangerMode, response: Boolean): Pair<ByteArray, ByteArray>? {
        val keyHex = rangerKeyHex(seed, mode)
        val key = unhex16(keyHex) ?: return null
        val res = (if (response) "resp:" else "req:") + mode.route
        val ivHex = rangerIvHex(keyHex, res)
        val iv = unhex16(ivHex) ?: return null
        return key to iv
    }

    fun rangerEncode(seed: String, mode: RangerMode, plain: String, response: Boolean = false): String? {
        val plainBytes = plain.toByteArray(StandardCharsets.UTF_8)
        if (plainBytes.size >= MAX_CIPHER) return null
        val (key, iv) = material(seed, mode, response) ?: return null
        val pad = 16 - (plainBytes.size % 16)
        val padded = ByteArray(plainBytes.size + pad)
        System.arraycopy(plainBytes, 0, padded, 0, plainBytes.size)
        for (i in plainBytes.size until padded.size) {
            padded[i] = pad.toByte()
        }
        return runCatching {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val encrypted = cipher.doFinal(padded)
            encode64(encrypted).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun rangerDecode(seed: String, mode: RangerMode, wire: String, response: Boolean = true): String? {
        val encrypted = decode64(wire) ?: return null
        val (key, iv) = material(seed, mode, response) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            val decrypted = cipher.doFinal(encrypted)
            val padding = decrypted.last().toInt() and 0xFF
            if (padding == 0 || padding > 16 || padding > decrypted.size) return null
            for (i in (decrypted.size - padding) until decrypted.size) {
                if ((decrypted[i].toInt() and 0xFF) != padding) return null
            }
            String(decrypted, 0, decrypted.size - padding, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun rangerRequestId(user: UInt, androidId: ULong, seconds: UInt, nonce: UInt): String {
        val prefix = 0x40u or (nonce and 63u)
        val source = String.format(
            java.util.Locale.ROOT,
            "%02x%08x%016x%08x%08x",
            prefix.toInt(),
            user.toLong(),
            androidId.toLong(),
            seconds.toLong(),
            nonce.toLong()
        )
        val bytes = source.toByteArray(StandardCharsets.US_ASCII)
        var hash = 42
        var i = 0
        while (i < 40) {
            var k = little(bytes, i, 4).toInt()
            k = rot32(k * 0xcc9e2d51.toInt(), 15) * 0x1b873593
            hash = rot32(hash xor k, 13) * 5 + 0xe6546b64.toInt()
            i += 4
        }
        val tail = little(bytes, 40, 2).toInt()
        hash = hash xor (rot32(tail * 0xcc9e2d51.toInt(), 15) * 0x1b873593)
        hash = hash xor 42
        hash = hash xor (hash ushr 16)
        hash *= 0x85ebca6b.toInt()
        hash = hash xor (hash ushr 13)
        hash *= 0xc2b2ae35.toInt()
        hash = hash xor (hash ushr 16)

        val fields = intArrayOf(
            hash,
            user.toInt(),
            (androidId shr 32).toInt(),
            androidId.toInt(),
            seconds.toInt(),
            nonce.toInt()
        )
        val payload = ByteArray(24)
        var p = 0
        for (field in fields) {
            payload[p++] = ((field ushr 24) and 0xFF).toByte()
            payload[p++] = ((field ushr 16) and 0xFF).toByte()
            payload[p++] = ((field ushr 8) and 0xFF).toByte()
            payload[p++] = (field and 0xFF).toByte()
        }

        val offset = (nonce and 63u).toInt()
        val rotated = RANGER_ID_BASE_ALPHABET.substring(offset) + RANGER_ID_BASE_ALPHABET.substring(0, offset)
        val stdEncoded = standardBase64Encode(payload, pad = true)
        if (stdEncoded.length != 32) return ""
        val out = StringBuilder(34)
        out.append(String.format(java.util.Locale.ROOT, "%02x", prefix.toInt()))
        for (c in stdEncoded) {
            val idx = STANDARD_BASE64.indexOf(c)
            if (idx < 0) return ""
            out.append(rotated[idx])
        }
        return out.toString()
    }

    fun rangerLiveContentAuth(resource: String, instance: Int, momentMs: ULong): String {
        if (resource.isEmpty() || resource.length > 8192) return ""
        for (c in resource) {
            val code = c.code
            if (code < 32 || code == 127) return ""
        }
        val tokenIdx = resource.indexOf("token=")
        if (tokenIdx < 0 || tokenIdx + 6 == resource.length) return resource
        val extra = "&sign2_method=sign_o3&instance=$instance&start_moment=$momentMs"
        val prefixBytes = (resource.substring(tokenIdx) + extra).toByteArray(StandardCharsets.UTF_8)
        val payload = ByteArray(prefixBytes.size + LIVE_CONTENT_AUTH_SALT.size)
        System.arraycopy(prefixBytes, 0, payload, 0, prefixBytes.size)
        System.arraycopy(LIVE_CONTENT_AUTH_SALT, 0, payload, prefixBytes.size, LIVE_CONTENT_AUTH_SALT.size)
        return "$resource$extra&sign2=${toHex(modifiedMd5(payload))}"
    }

    fun rangerSlbLivePath(code: String, format: String): String {
        if (code.isEmpty() || code.length > 512 || code == "." || code == "..") return ""
        for (c in code) {
            val v = c.code
            if (v <= 32 || v >= 127 || c == '/' || c == '\\' || c == '?' || c == '#' || c == '"') {
                return ""
            }
        }
        return "/live/$code" + if (format == "mp4") ".mp4" else ".ts"
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Portal 3DES Codec & Device Serial Helpers (1:1 with codec.cpp)
    // ─────────────────────────────────────────────────────────────────────────────

    fun deriveDeviceSerial(token: String, salt: String = PASSWORD_SALT): String {
        if (token.isEmpty() || salt.isEmpty()) return ""
        val digest = MessageDigest.getInstance("MD5")
            .digest((token + salt).toByteArray(StandardCharsets.UTF_8))
        return toHex(digest)
    }

    private fun tripleDesKeySpec(keyBase64: String = KEY_BASE64): SecretKeySpec? {
        val decoded = androidBase64DecodeKey(keyBase64)
        if (decoded.size < 24) return null
        return SecretKeySpec(decoded, 0, 24, "DESede")
    }

    fun encodeRequest(plain: String, keyBase64: String = KEY_BASE64): String? {
        val raw = plain.toByteArray(StandardCharsets.UTF_8)
        if (raw.size > MAX_BODY_ENCODE) return null
        val keySpec = tripleDesKeySpec(keyBase64) ?: return null
        val pad = 8 - (raw.size % 8)
        val padded = ByteArray(raw.size + pad)
        System.arraycopy(raw, 0, padded, 0, raw.size)
        for (i in raw.size until padded.size) {
            padded[i] = pad.toByte()
        }
        return runCatching {
            val cipher = Cipher.getInstance("DESede/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec)
            val encrypted = cipher.doFinal(padded)
            val b64Bytes = standardBase64Encode(encrypted, pad = true).toByteArray(StandardCharsets.US_ASCII)
            toHex(b64Bytes)
        }.getOrNull()
    }

    fun decodeResponseData(encodedHex: String, keyBase64: String = KEY_BASE64): String? {
        if (encodedHex.isEmpty() || encodedHex.length % 2 != 0 || encodedHex.length > MAX_BODY_DECODE) return null
        val keySpec = tripleDesKeySpec(keyBase64) ?: return null
        val b64Chars = CharArray(encodedHex.length / 2)
        for (i in b64Chars.indices) {
            val a = hexDigit(encodedHex[i * 2])
            val b = hexDigit(encodedHex[i * 2 + 1])
            if (a < 0 || b < 0) return null
            b64Chars[i] = ((a shl 4) or b).toChar()
        }
        val encrypted = standardBase64DecodeStrict(String(b64Chars)) ?: return null
        if (encrypted.isEmpty() || encrypted.size % 8 != 0) return null
        return runCatching {
            val cipher = Cipher.getInstance("DESede/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec)
            val decrypted = cipher.doFinal(encrypted)
            val pad = decrypted.last().toInt() and 0xFF
            if (pad == 0 || pad > 8 || pad > decrypted.size) return null
            for (i in (decrypted.size - pad) until decrypted.size) {
                if ((decrypted[i].toInt() and 0xFF) != pad) return null
            }
            String(decrypted, 0, decrypted.size - pad, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // URL / Header / Search Validation (1:1 with service.cpp & catalog.cpp)
    // ─────────────────────────────────────────────────────────────────────────────

    fun isValidHeaderValue(value: String): Boolean {
        if (value.isEmpty() || value.length > 16384) return false
        for (c in value) {
            val code = c.code
            if (code < 32 || code == 127) return false
        }
        return true
    }

    fun isValidSource(source: String): Boolean {
        if (source.isEmpty() || source.length > 8192) return false
        for (c in source) {
            val code = c.code
            if (code < 32 || code == 127 || c == '"' || c == '\\') return false
        }
        val prefixLen = when {
            source.startsWith("https://", ignoreCase = false) -> 8
            source.startsWith("http://", ignoreCase = false) -> 7
            else -> return false
        }
        var end = source.length
        for (i in prefixLen until source.length) {
            val c = source[i]
            if (c == '/' || c == '?' || c == '#') {
                end = i
                break
            }
        }
        val host = source.substring(prefixLen, end)
        if (host.isEmpty() || '@' in host) return false
        for (c in source) {
            if (c.isWhitespace()) return false
        }
        return true
    }

    fun isValidLiveMediaHost(url: String): Boolean {
        if (!isValidSource(url)) return false
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "[::1]" || host == "::1" || host.startsWith("127.")) return false
        return true
    }

    fun slbUrl(baseInput: String, mode: RangerMode, encoded: String): String? {
        val base = if ("://" in baseInput) baseInput else "https://$baseInput"
        if (!isValidSource(base)) return null
        val schemeEnd = base.indexOf("://")
        if (schemeEnd < 0) return null
        val authEnd = base.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3)
        val origin = if (authEnd < 0) base else base.substring(0, authEnd)
        return "$origin${mode.route}?auth=$encoded"
    }

    /**
     * Extracts the URI resource (path + query + fragment), matching libcurl/Uri::resource()
     * behavior in service.cpp lines 33274-33276.
     */
    fun extractResource(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return "/"
        val start = url.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3)
        if (start < 0) return "/"
        val res = url.substring(start)
        return if (res.startsWith('/')) res else "/$res"
    }

    /**
     * Replaces only the path segment of an HTTP(S) URL while preserving scheme, authority,
     * query, and fragment — exact match to service.cpp lines 33268-33270.
     */
    fun replaceUrlPath(url: String, newPath: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val pathStart = url.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3)
        val prefix = if (pathStart < 0) url else url.substring(0, pathStart)
        val suffixStart = if (pathStart < 0) -1 else url.indexOfAny(charArrayOf('?', '#'), pathStart)
        val suffix = if (suffixStart < 0) "" else url.substring(suffixStart)
        return prefix + newPath + suffix
    }

    /** Exact port of service.cpp query_value() used by VOD Ranger app_id/tag matching. */
    fun queryValue(input: String, key: String): String {
        val qIdx = input.indexOf('?')
        var start = if (qIdx < 0) 0 else qIdx + 1
        while (start < input.length) {
            val end = input.indexOf('&', start)
            val eq = input.indexOf('=', start)
            if (eq >= 0 && (end < 0 || eq < end) && input.substring(start, eq) == key) {
                return if (end < 0) input.substring(eq + 1) else input.substring(eq + 1, end)
            }
            if (end < 0) break
            start = end + 1
        }
        return ""
    }

    fun searchKey(text: String): String {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        val out = StringBuilder(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val c = bytes[i].toInt() and 0xFF
            if (c == 0xC3 && i + 1 < bytes.size) {
                val d = bytes[++i].toInt() and 0xFF
                when (d) {
                    0x81, 0xa1, 0x80, 0xa0, 0x84, 0xa4 -> out.append('a')
                    0x89, 0xa9, 0x88, 0xa8 -> out.append('e')
                    0x8d, 0xad -> out.append('i')
                    0x93, 0xb3, 0x96, 0xb6 -> out.append('o')
                    0x9a, 0xba, 0x9c, 0xbc -> out.append('u')
                    0x91, 0xb1 -> out.append('n')
                }
            } else if (c < 128 && (c.toChar().isLetterOrDigit())) {
                out.append(c.toChar().lowercaseChar())
            }
            i++
        }
        return out.toString()
    }
}

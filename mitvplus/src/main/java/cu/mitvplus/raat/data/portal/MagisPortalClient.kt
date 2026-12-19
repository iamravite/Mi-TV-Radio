package cu.mitvplus.raat.data.portal

import android.content.Context
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.EpisodeItem
import cu.mitvplus.raat.data.model.HomeTab
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.MediaItem
import cu.mitvplus.raat.data.model.MediaKind
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.SeasonInfo
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

/**
 * Complete encrypted client for MagisTV / XuperTV portalCore endpoints, ported from magis.js.
 * Supports 3DES-ECB request/response encryption, custom sign_o3 live CDN signing (modified MD5 Round 1),
 * device fingerprint activation (v3/snToken -> v8/active), shared Kino login, seed rescue pool
 * (Kino backend -> GitHub -> bundled assets/seeds_fallback.json), VOD multi-track resolution,
 * and Live TV category/channel listing & stream resolution.
 */
class MagisPortalClient(
    private val context: Context? = null,
    private val client: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {
    class PortalException(val portalCode: String, message: String) : Exception(message)

    data class SeedEntry(
        val userId: String,
        val userToken: String,
        val sn: String,
        val exp: Long = 0L,
        val customer: String = "",
        val jwtToken: String = ""
    ) {
        fun identity(): String = "${sn.trim()}|${userToken.trim().takeLast(6)}"
    }

    data class PortalStatus(
        val ready: Boolean,
        val userId: String,
        val usesSeed: Boolean,
        val isShared: Boolean,
        val usableSeeds: Int,
        val totalSeeds: Int,
        val preferredHost: String,
        val lastError: String,
        val sn: String = "",
        val activeSeedId: String = "",
        val deadSeedsCount: Int = 0,
        val deviceSummary: String = "",
        val macAddress: String = "",
        val apkVersion: String = APK_VERSION,
        val sessionAgeMinutes: Long = -1L,
        val seedsUpdatedAgeMinutes: Long = -1L
    )

    private data class CachedValue<T>(val atMs: Long, val value: T)

    companion object {
        private const val KEY_HEX = "db5ddfdb869cff5e1beffe1cd37fdadb4f7fdfcdde69dd5b"
        private const val PORTAL_CODE = "masnew"
        private const val APP_ID = "com.android.msandroid"
        private const val APK_VERSION = "49920"
        private const val SPKG_VER = "2024-12-06 10:43:45_33_13_"
        private const val CLIENT_META_SALT = "213f24ac-14b7-4c03-a209-383ead1b014f"
        private const val USER_AGENT = "okhttp/3.12.12"
        private const val UA_CDN = "Ranger/4.9.4-17294ac0"
        private const val SNTOKEN_SALT = "ntFT65w6itH!lHCPw7D=@qnsFC5adD28"

        internal data class DeviceTemplate(
            val brand: String,
            val manufacturer: String,
            val model: String,
            val device: String,
            val product: String,
            val board: String,
            val hardware: String,
            val display: String,
            val fingerprint: String,
            val host: String,
            val cpuAbi: String,
            val sdkVer: Int,
            val ramSize: String,
            val romSize: String,
            val diskInfo: String
        )

        internal data class DeviceProfile(
            val brand: String,
            val manufacturer: String,
            val model: String,
            val device: String,
            val product: String,
            val board: String,
            val hardware: String,
            val display: String,
            val fingerprint: String,
            val host: String,
            val cpuAbi: String,
            val sdkVer: Int,
            val ramSize: String,
            val romSize: String,
            val diskInfo: String,
            val macAddr: String,
            val etheMac: String,
            val gatewayMac: String,
            val wifiMac: String,
            val androidId: String,
            val cpuId: String,
            val serialNumber: String,
            val drmId: String,
            val reserve1: String
        )

        private val DEVICE_TEMPLATES: List<DeviceTemplate> = listOf(
            DeviceTemplate(
                brand = "Amazon",
                manufacturer = "Amazon",
                model = "AFTKRT",
                device = "kara",
                product = "kara",
                board = "mt8696",
                hardware = "mt8696",
                display = "RS8126.2564N",
                fingerprint = "Amazon/kara/kara:11/RS8126.2564N/0028473921024:user/amz-p,release-keys",
                host = "amz-build-04",
                cpuAbi = "armeabi-v7a",
                sdkVer = 30,
                ramSize = "2GB",
                romSize = "8GB",
                diskInfo = "8GB"
            ),
            DeviceTemplate(
                brand = "Amazon",
                manufacturer = "Amazon",
                model = "AFTMM",
                device = "mantis",
                product = "mantis",
                board = "mt8695",
                hardware = "mt8695",
                display = "NS6712.4820N",
                fingerprint = "Amazon/mantis/mantis:7.1.2/NS6712.4820N/0025341192014:user/amz-p,release-keys",
                host = "amz-build-12",
                cpuAbi = "armeabi-v7a",
                sdkVer = 25,
                ramSize = "2GB",
                romSize = "8GB",
                diskInfo = "8GB"
            ),
            DeviceTemplate(
                brand = "Insignia",
                manufacturer = "Amazon",
                model = "AFTEAMR311",
                device = "eugene",
                product = "eugene",
                board = "mt5862",
                hardware = "mt5862",
                display = "PS7681.4256N",
                fingerprint = "Amazon/eugene/eugene:9/PS7681.4256N/0030184421010:user/amz-p,release-keys",
                host = "amz-tv-09",
                cpuAbi = "armeabi-v7a",
                sdkVer = 28,
                ramSize = "2GB",
                romSize = "8GB",
                diskInfo = "8GB"
            ),
            DeviceTemplate(
                brand = "Xiaomi",
                manufacturer = "Xiaomi",
                model = "MiTV-AESP0",
                device = "aquaman",
                product = "aquaman",
                board = "amlogic",
                hardware = "amlogic",
                display = "PI.2055",
                fingerprint = "Xiaomi/aquaman/aquaman:9/PI/2055:user/release-keys",
                host = "mi-builder-02",
                cpuAbi = "armeabi-v7a",
                sdkVer = 28,
                ramSize = "2GB",
                romSize = "8GB",
                diskInfo = "8GB"
            ),
            DeviceTemplate(
                brand = "TCL",
                manufacturer = "TCL",
                model = "Smart TV Pro",
                device = "BeyondTV4",
                product = "BeyondTV4",
                board = "rtd2851a",
                hardware = "rtd2851a",
                display = "RTT2.220118.001",
                fingerprint = "TCL/BeyondTV4/BeyondTV4:11/RTT2.220118.001/V8-R51MT05:user/release-keys",
                host = "tcl-build-11",
                cpuAbi = "arm64-v8a",
                sdkVer = 30,
                ramSize = "2GB",
                romSize = "16GB",
                diskInfo = "16GB"
            ),
            DeviceTemplate(
                brand = "samsung",
                manufacturer = "samsung",
                model = "SM-A546E",
                device = "a54x",
                product = "a54xnsxx",
                board = "s5e8835",
                hardware = "s5e8835",
                display = "UP1A.231005.007",
                fingerprint = "samsung/a54xnsxx/a54x:14/UP1A.231005.007/A546EXXU6BXB1:user/release-keys",
                host = "SWDG8912",
                cpuAbi = "arm64-v8a",
                sdkVer = 34,
                ramSize = "8GB",
                romSize = "128GB",
                diskInfo = "128GB"
            ),
            DeviceTemplate(
                brand = "motorola",
                manufacturer = "motorola",
                model = "moto g54 5G",
                device = "cancunf",
                product = "cancunf_g",
                board = "mt6855",
                hardware = "mt6855",
                display = "U1TDS34.94-12-7-2",
                fingerprint = "motorola/cancunf_g/cancunf:14/U1TDS34.94-12-7-2/4f8a12:user/release-keys",
                host = "ilclbld84",
                cpuAbi = "arm64-v8a",
                sdkVer = 34,
                ramSize = "8GB",
                romSize = "128GB",
                diskInfo = "128GB"
            ),
            DeviceTemplate(
                brand = "Redmi",
                manufacturer = "Xiaomi",
                model = "23124RA7EO",
                device = "emerald",
                product = "emerald_global",
                board = "mt6789",
                hardware = "mt6789",
                display = "UP1A.231005.007",
                fingerprint = "Redmi/emerald_global/emerald:14/UP1A.231005.007/V816.0.3.0:user/release-keys",
                host = "pangu-build-07",
                cpuAbi = "arm64-v8a",
                sdkVer = 34,
                ramSize = "6GB",
                romSize = "128GB",
                diskInfo = "128GB"
            )
        )

        internal fun generateRandomMac(rng: SecureRandom = SecureRandom()): String {
            val bytes = ByteArray(6)
            do {
                rng.nextBytes(bytes)
                // Locally-administered unicast address
                bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
            } while (bytes[1].toInt() == 0 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0 &&
                bytes[4].toInt() == 0 && bytes[5].toInt() == 0
            )
            return bytes.joinToString(":") { b -> String.format("%02x", b.toInt() and 0xFF) }
        }

        private fun generateRandomHex(rng: SecureRandom, bytesCount: Int): String {
            val b = ByteArray(bytesCount)
            rng.nextBytes(b)
            return b.toByteString().hex().lowercase()
        }

        private fun generateRandomBase64(rng: SecureRandom, bytesCount: Int): String {
            val b = ByteArray(bytesCount)
            rng.nextBytes(b)
            return b.toByteString().base64()
        }

        internal fun generateRandomDeviceProfile(rng: SecureRandom = SecureRandom()): DeviceProfile {
            val tpl = DEVICE_TEMPLATES[rng.nextInt(DEVICE_TEMPLATES.size)]
            return DeviceProfile(
                brand = tpl.brand,
                manufacturer = tpl.manufacturer,
                model = tpl.model,
                device = tpl.device,
                product = tpl.product,
                board = tpl.board,
                hardware = tpl.hardware,
                display = tpl.display,
                fingerprint = tpl.fingerprint,
                host = tpl.host,
                cpuAbi = tpl.cpuAbi,
                sdkVer = tpl.sdkVer,
                ramSize = tpl.ramSize,
                romSize = tpl.romSize,
                diskInfo = tpl.diskInfo,
                macAddr = generateRandomMac(rng),
                etheMac = generateRandomMac(rng),
                gatewayMac = generateRandomMac(rng),
                wifiMac = generateRandomMac(rng),
                androidId = generateRandomHex(rng, 8),
                cpuId = generateRandomHex(rng, 8),
                serialNumber = generateRandomHex(rng, 8),
                drmId = generateRandomBase64(rng, 32),
                reserve1 = generateRandomHex(rng, 24)
            )
        }

        private const val KINO_SEED_URL = "https://x.xkplugins.site/seed"
        private const val KINO_BEARER_DEFAULT = "UPdTgzYTsjit9K1MvT_KbCMnXOLOXeeWn3fYzluESfY"
        private const val SEED_URL =
            "https://raw.githubusercontent.com/cristianco7/XUPER-HYDRA-PORT-WEBOS/seeds/seeds.json"
        private const val SHARED_EMAIL = "kinoplayer@outlook.es"
        private const val SHARED_PASSWORD_RAW = "Cris2337677"
        private const val SHARED_PASSWORD_SALT = "cloudstream"

        private const val GEO_BLOCKED = "portal100024"
        private val SESSION_DEAD_CODES = setOf(
            "aaa100027", "aaa100028", "aaa100080", "aaa100082", "aaa100083", "portal200001"
        )

        private const val SESSION_MAX_AGE_MS = 21_600_000L // 6h
        private const val SESSION_FILE_MS = 5_400_000L // 90m
        private const val DEAD_SEED_MS = 21_600_000L // 6h
        private const val SEED_MIN_LIFE_MS = 300_000L
        private const val SEED_LOW_POOL = 10
        private const val SEED_POOL_FRESH_MS = 600_000L
        private const val SEED_MAX = 200
        private const val SLB_TTL_MS = 300_000L
        private const val LIVE_RESOLVE_CACHE_MS = 120_000L
        private const val CARRIED_LIVE_SEED_TTL_MS = 3_600_000L // 1h
        private const val PLAY_TTL_MS = 60_000L
        private const val TREE_TTL_MS = 600_000L
        private const val SEARCH_TTL_MS = 180_000L

        val ROOT_CODES = mapOf(
            "featured" to "masnew_featured",
            "movies" to "masnew_movies",
            "series" to "masnew_series",
            "anime" to "masnew_anime",
            "kids" to "masnew_kids",
            "free" to "masnew_free"
        )

        val INITIAL_HOSTS = listOf(
            "edastu.udigkkrc.com",
            "brkhzs.udigkkrc.com",
            "mptec.dhkrxuzcy.com",
            "ftmrmy.jdfey0cd.com",
            "fuxok.nguvmqhpk.com",
            "eajmnp.hcgv1dt8.com",
            "hinumz.a878kkoyc.com",
            "krdwvd.swcaw7qx.com",
            "osuhk.m3x8o50te.com",
            "oogoy.f30c96w8.com"
        )

        // Custom signO3 tables from magis.js (MD5 with custom Round 1 permutation LIVE_ROUND1)
        private val LIVE_K = longArrayOf(
            3614090360L, 3905402710L, 606105819L, 3250441966L, 4118548399L, 1200080426L,
            2821735955L, 4249261313L, 1770035416L, 2336552879L, 4294925233L, 2304563134L,
            1804603682L, 4254626195L, 2792965006L, 1236535329L, 4129170786L, 3225465664L,
            643717713L, 3921069994L, 3593408605L, 38016083L, 3634488961L, 3889429448L,
            568446438L, 3275163606L, 4107603335L, 1163531501L, 2850285829L, 4243563512L,
            1735328473L, 2368359562L, 4294588738L, 2272392833L, 1839030562L, 4259657740L,
            2763975236L, 1272893353L, 4139469664L, 3200236656L, 681279174L, 3936430074L,
            3564056709L, 76029189L, 3654602809L, 3871185381L, 530742520L, 3299628645L,
            4096336452L, 1126891415L, 2878612391L, 4237533241L, 1700485571L, 2399980690L,
            4293706877L, 2240044497L, 1873313359L, 4264355552L, 2734768916L, 1309151649L,
            4149444226L, 3174756917L, 765973179L, 3951481745L
        )
        private val LIVE_S = intArrayOf(
            7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
            5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
            4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
            6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21
        )
        private val LIVE_ROUND1 = intArrayOf(10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5)
        private val LIVE_G = IntArray(64) { idx ->
            when {
                idx < 16 -> LIVE_ROUND1[idx]
                idx < 32 -> (5 * idx + 1) % 16
                idx < 48 -> (3 * idx + 5) % 16
                else -> (7 * idx) % 16
            }
        }
        private val LIVE_SALT = byteArrayOf(
            115, 97, 108, 116, 51, 51, 51, 51, 61, 52,
            152.toByte(), 13, 10, 21, 50,
            201.toByte(), 195.toByte(), 130.toByte(), 23, 8, 192.toByte()
        )

        private val KEY_SPEC: SecretKeySpec by lazy {
            SecretKeySpec(KEY_HEX.decodeHex().toByteArray(), "DESede")
        }

        fun encryptBody(jsonUtf8: String): String {
            val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, KEY_SPEC)
            val encrypted = cipher.doFinal(jsonUtf8.toByteArray(Charsets.UTF_8))
            val b64Ascii = encrypted.toByteString().base64().toByteArray(Charsets.US_ASCII)
            return b64Ascii.toByteString().hex().lowercase()
        }

        fun decryptBlob(hexBlob: String): String {
            val cleanHex = hexBlob.trim()
            val b64Ascii = cleanHex.decodeHex().utf8()
            val encrypted = b64Ascii.decodeBase64()?.toByteArray()
                ?: error("Respuesta 3DES con Base64 inválido")
            val cipher = Cipher.getInstance("DESede/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, KEY_SPEC)
            val decrypted = cipher.doFinal(encrypted)
            return String(decrypted, Charsets.UTF_8)
        }

        fun md5Hex(input: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            return digest.toByteString().hex().lowercase()
        }

        fun signO3(token: String, timestampMs: Long): String {
            val prefix = "token=$token&sign2_method=sign_o3&instance=0&start_moment=$timestampMs"
                .toByteArray(Charsets.UTF_8)
            val payload = ByteArray(prefix.size + LIVE_SALT.size)
            System.arraycopy(prefix, 0, payload, 0, prefix.size)
            System.arraycopy(LIVE_SALT, 0, payload, prefix.size, LIVE_SALT.size)
            return liveDigestHex(payload)
        }

        private fun rotl32(value: Long, shift: Int): Long {
            val v = value and 0xFFFFFFFFL
            return ((v shl shift) or (v ushr (32 - shift))) and 0xFFFFFFFFL
        }

        private fun liveCompress(state: LongArray, block: ByteArray, offset: Int) {
            val m = LongArray(16)
            for (s in 0 until 16) {
                val a = offset + 4 * s
                m[s] = ((block[a].toLong() and 0xFFL) or
                    ((block[a + 1].toLong() and 0xFFL) shl 8) or
                    ((block[a + 2].toLong() and 0xFFL) shl 16) or
                    ((block[a + 3].toLong() and 0xFFL) shl 24)) and 0xFFFFFFFFL
            }
            var o = state[0]
            var i = state[1]
            var l = state[2]
            var u = state[3]
            for (d in 0 until 64) {
                val f = when {
                    d < 16 -> ((i and l) or ((i xor 0xFFFFFFFFL) and u))
                    d < 32 -> ((u and i) or ((u xor 0xFFFFFFFFL) and l))
                    d < 48 -> (i xor l xor u)
                    else -> (l xor (i or (u xor 0xFFFFFFFFL)))
                } and 0xFFFFFFFFL
                val c = (f + o + LIVE_K[d] + m[LIVE_G[d]]) and 0xFFFFFFFFL
                o = u
                u = l
                l = i
                i = (i + rotl32(c, LIVE_S[d])) and 0xFFFFFFFFL
            }
            state[0] = (state[0] + o) and 0xFFFFFFFFL
            state[1] = (state[1] + i) and 0xFFFFFFFFL
            state[2] = (state[2] + l) and 0xFFFFFFFFL
            state[3] = (state[3] + u) and 0xFFFFFFFFL
        }

        fun liveDigestHex(input: ByteArray): String {
            val state = longArrayOf(1732584193L, 4023233417L, 2562383102L, 271733878L)
            val t = input.size
            val n = (56 - ((t + 1) % 64) + 64) % 64
            val padded = ByteArray(t + 1 + n + 8)
            System.arraycopy(input, 0, padded, 0, t)
            padded[t] = 0x80.toByte()
            val lowBits = (t.toLong() % 536870912L) * 8L
            val highBits = t.toLong() / 536870912L
            for (i in 0 until 4) {
                padded[t + 1 + n + i] = ((lowBits ushr (8 * i)) and 0xFFL).toByte()
                padded[t + 5 + n + i] = ((highBits ushr (8 * i)) and 0xFFL).toByte()
            }
            var offset = 0
            while (offset < padded.size) {
                liveCompress(state, padded, offset)
                offset += 64
            }
            val sb = StringBuilder(32)
            for (d in 0 until 4) {
                for (c in 0 until 4) {
                    val b = ((state[d] ushr (8 * c)) and 0xFFL).toInt()
                    if (b < 16) sb.append('0')
                    sb.append(b.toString(16))
                }
            }
            return sb.toString()
        }
    }

    private val random = SecureRandom()
    @Volatile
    private var activeDeviceProfile: DeviceProfile = generateRandomDeviceProfile(random)
    private val hosts = INITIAL_HOSTS.toMutableList()
    @Volatile
    private var preferredHost: String = ""

    // Session & SLB state
    private val sessionMutex = Mutex()
    private val seedMutex = Mutex()
    private val slbMutex = Mutex()
    @Volatile
    private var sn: String = ""
    @Volatile
    private var userId: String = ""
    @Volatile
    private var userToken: String = ""
    @Volatile
    private var snToken: String = ""
    @Volatile
    private var sessionReady: Boolean = false
    @Volatile
    private var usesSeed: Boolean = false
    @Volatile
    private var isShared: Boolean = false
    @Volatile
    private var activeSeed: SeedEntry? = null
    @Volatile
    private var carriedLiveSeed: SeedEntry? = null
    @Volatile
    private var carriedLiveSeedAtMs: Long = 0L
    @Volatile
    private var sessionAtMs: Long = 0L
    @Volatile
    private var lastError: String = ""

    private val seedPool = mutableListOf<SeedEntry>()
    @Volatile
    private var seedsAtMs: Long = 0L
    private val deadSeeds = ConcurrentHashMap<String, Long>()
    private var kinoBearer = KINO_BEARER_DEFAULT

    private var slbCache: CachedValue<JSONObject>? = null
    private val treeCache = ConcurrentHashMap<String, CachedValue<List<MediaItem>>>()
    private val searchCache = ConcurrentHashMap<String, CachedValue<List<MediaItem>>>()
    private val playCache = ConcurrentHashMap<String, CachedValue<JSONObject>>()
    private val liveResolveCache = ConcurrentHashMap<String, CachedValue<ResolvedStream>>()
    private val rangerLiveCache = ConcurrentHashMap<String, CachedValue<List<BackupStreamUrl>>>()
    private val rangerVodCache = ConcurrentHashMap<String, CachedValue<List<BackupStreamUrl>>>()
    private val liveChannelNameCache = ConcurrentHashMap<String, String>()
    private val preferredSchemeByHost = ConcurrentHashMap<String, String>()
    @Volatile
    private var liveCategoriesCache: List<LiveCategoryInfo>? = null
    @Volatile
    private var liveCategoriesAtMs: Long = 0L
    private val lastAutoResetAtMs = AtomicLong(0L)
    private val searchClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(3500L, TimeUnit.MILLISECONDS)
            .readTimeout(5000L, TimeUnit.MILLISECONDS)
            .callTimeout(5500L, TimeUnit.MILLISECONDS)
            .build()
    }
    private val portalPostClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(6000L, TimeUnit.MILLISECONDS)
            .readTimeout(6000L, TimeUnit.MILLISECONDS)
            .callTimeout(6000L, TimeUnit.MILLISECONDS)
            .build()
    }
    private val rangerSlbClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(4000L, TimeUnit.MILLISECONDS)
            .readTimeout(4500L, TimeUnit.MILLISECONDS)
            .callTimeout(5000L, TimeUnit.MILLISECONDS)
            .build()
    }

    init {
        loadLocalState()
    }

    fun status(): PortalStatus {
        val now = System.currentTimeMillis()
        val liveSeed = activeSeed ?: validCarriedLiveSeed(now)
        val dp = activeDeviceProfile
        return PortalStatus(
            ready = sessionReady && userId.isNotBlank() && userToken.isNotBlank(),
            userId = userId,
            usesSeed = usesSeed,
            isShared = isShared,
            usableSeeds = usableSeeds(includeExpired = false).size,
            totalSeeds = synchronized(seedPool) { seedPool.size },
            preferredHost = preferredHost.ifBlank { synchronized(hosts) { hosts.first() } },
            lastError = lastError,
            sn = sn,
            activeSeedId = liveSeed?.identity().orEmpty(),
            deadSeedsCount = deadSeeds.size,
            deviceSummary = "${dp.brand} ${dp.model} (SDK ${dp.sdkVer})",
            macAddress = dp.macAddr,
            apkVersion = APK_VERSION,
            sessionAgeMinutes = if (sessionAtMs > 0L && now >= sessionAtMs) (now - sessionAtMs) / 60_000L else -1L,
            seedsUpdatedAgeMinutes = if (seedsAtMs > 0L && now >= seedsAtMs) (now - seedsAtMs) / 60_000L else -1L
        )
    }

    private fun loadLocalState() {
        val ctx = context ?: return
        // Load stored session
        runCatching {
            val f = File(ctx.filesDir, "xuper_session.json")
            if (f.exists()) {
                val obj = JSONObject(f.readText())
                val uid = obj.optString("userId", "").trim()
                val tok = obj.optString("userToken", "").trim()
                val at = obj.optLong("at", 0L)
                if (uid.isNotEmpty() && tok.isNotEmpty() &&
                    System.currentTimeMillis() - at < SESSION_FILE_MS &&
                    uid !in SESSION_DEAD_CODES
                ) {
                    sn = obj.optString("sn", "").trim()
                    userId = uid
                    userToken = tok
                    snToken = obj.optString("snToken", "").trim()
                    isShared = obj.optBoolean("isShared", false)
                    usesSeed = false
                    activeSeed = null
                    sessionAtMs = at
                    sessionReady = true
                    obj.optJSONObject("deviceProfile")?.let { dpJson ->
                        parseDeviceProfile(dpJson)?.let { activeDeviceProfile = it }
                    }
                }
            }
        }
        // Load dead seeds
        runCatching {
            val f = File(ctx.filesDir, "xuper_dead_seeds.json")
            if (f.exists()) {
                val obj = JSONObject(f.readText())
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    deadSeeds[k] = obj.optLong(k, 0L)
                }
            }
        }
        // Load cached seeds or bundled seeds_fallback.json
        var loadedFromCache = false
        runCatching {
            val f = File(ctx.filesDir, "xuper_seeds.json")
            if (f.exists()) {
                val obj = JSONObject(f.readText())
                val arr = obj.optJSONArray("seeds")
                if (arr != null && arr.length() > 0) {
                    parseSeedsArray(arr).takeIf { it.isNotEmpty() }?.let { list ->
                        synchronized(seedPool) {
                            seedPool.clear()
                            seedPool.addAll(list)
                        }
                        seedsAtMs = obj.optLong("at", 0L)
                        loadedFromCache = true
                    }
                }
            }
        }
        if (!loadedFromCache) {
            runCatching {
                ctx.assets.open("seeds_fallback.json").bufferedReader().use { reader ->
                    val obj = JSONObject(reader.readText())
                    val arr = obj.optJSONArray("seeds")
                    if (arr != null) {
                        val list = parseSeedsArray(arr)
                        synchronized(seedPool) {
                            seedPool.clear()
                            seedPool.addAll(list)
                        }
                        seedsAtMs = 0L // Bundled fallback should still allow live refresh
                    }
                }
            }
        }
    }

    private fun parseSeedsArray(arr: JSONArray): List<SeedEntry> {
        val out = mutableListOf<SeedEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uid = o.optString("userId", "").trim()
            val tok = o.optString("userToken", "").trim()
            if (uid.isNotEmpty() && tok.isNotEmpty()) {
                out += SeedEntry(
                    userId = uid,
                    userToken = tok,
                    sn = o.optString("sn", "").trim().lowercase(),
                    exp = o.optLong("exp", 0L),
                    customer = o.optString("customer", "").trim(),
                    jwtToken = o.optString("jwtToken", "").trim()
                )
            }
        }
        return out
    }

    private fun parseDeviceProfile(obj: JSONObject): DeviceProfile? {
        val mac = obj.optString("macAddr", "").trim()
        val model = obj.optString("model", "").trim()
        val drmId = obj.optString("drmId", "").trim()
        val reserve1 = obj.optString("reserve1", "").trim()
        if (mac.isEmpty() || mac == "02:00:00:00:00:00" || model.isEmpty() || drmId.isEmpty() || reserve1.isEmpty()) {
            return null
        }
        return DeviceProfile(
            brand = obj.optString("brand", "").ifBlank { return null },
            manufacturer = obj.optString("manufacturer", "").ifBlank { return null },
            model = model,
            device = obj.optString("device", "").ifBlank { return null },
            product = obj.optString("product", "").ifBlank { return null },
            board = obj.optString("board", "").ifBlank { return null },
            hardware = obj.optString("hardware", "").ifBlank { return null },
            display = obj.optString("display", "").ifBlank { return null },
            fingerprint = obj.optString("fingerprint", "").ifBlank { return null },
            host = obj.optString("host", "").ifBlank { return null },
            cpuAbi = obj.optString("cpuAbi", "arm64-v8a"),
            sdkVer = obj.optInt("sdkVer", 30),
            ramSize = obj.optString("ramSize", "2GB"),
            romSize = obj.optString("romSize", "8GB"),
            diskInfo = obj.optString("diskInfo", "8GB"),
            macAddr = mac,
            etheMac = obj.optString("etheMac", mac).ifBlank { mac },
            gatewayMac = obj.optString("gatewayMac", mac).ifBlank { mac },
            wifiMac = obj.optString("wifiMac", mac).ifBlank { mac },
            androidId = obj.optString("androidId", "").ifBlank { generateRandomHex(random, 8) },
            cpuId = obj.optString("cpuId", "").ifBlank { generateRandomHex(random, 8) },
            serialNumber = obj.optString("serialNumber", "").ifBlank { generateRandomHex(random, 8) },
            drmId = drmId,
            reserve1 = reserve1
        )
    }

    private fun deviceProfileToJson(profile: DeviceProfile): JSONObject = JSONObject().apply {
        put("brand", profile.brand)
        put("manufacturer", profile.manufacturer)
        put("model", profile.model)
        put("device", profile.device)
        put("product", profile.product)
        put("board", profile.board)
        put("hardware", profile.hardware)
        put("display", profile.display)
        put("fingerprint", profile.fingerprint)
        put("host", profile.host)
        put("cpuAbi", profile.cpuAbi)
        put("sdkVer", profile.sdkVer)
        put("ramSize", profile.ramSize)
        put("romSize", profile.romSize)
        put("diskInfo", profile.diskInfo)
        put("macAddr", profile.macAddr)
        put("etheMac", profile.etheMac)
        put("gatewayMac", profile.gatewayMac)
        put("wifiMac", profile.wifiMac)
        put("androidId", profile.androidId)
        put("cpuId", profile.cpuId)
        put("serialNumber", profile.serialNumber)
        put("drmId", profile.drmId)
        put("reserve1", profile.reserve1)
    }

    private fun saveStoredSession() {
        val ctx = context ?: return
        if (userId.isBlank() || userToken.isBlank() || usesSeed) return
        runCatching {
            val obj = JSONObject().apply {
                put("sn", sn)
                put("userId", userId)
                put("userToken", userToken)
                put("snToken", snToken)
                put("isShared", isShared)
                put("at", sessionAtMs)
                put("deviceProfile", deviceProfileToJson(activeDeviceProfile))
            }
            File(ctx.filesDir, "xuper_session.json").writeText(obj.toString())
        }
    }

    private fun clearStoredSession() {
        val ctx = context ?: return
        runCatching { File(ctx.filesDir, "xuper_session.json").delete() }
    }

    private fun markSeedDead(seed: SeedEntry?) {
        seed ?: return
        val id = seed.identity()
        if (id == "|") return
        deadSeeds[id] = System.currentTimeMillis()
        val ctx = context ?: return
        runCatching {
            val obj = JSONObject()
            deadSeeds.entries.sortedByDescending { it.value }.take(SEED_MAX).forEach { (k, v) ->
                obj.put(k, v)
            }
            File(ctx.filesDir, "xuper_dead_seeds.json").writeText(obj.toString())
        }
    }

    private fun isSeedDead(seed: SeedEntry): Boolean {
        val ts = deadSeeds[seed.identity()] ?: return false
        return System.currentTimeMillis() - ts < DEAD_SEED_MS
    }

    private fun usableSeeds(includeExpired: Boolean): List<SeedEntry> {
        val now = System.currentTimeMillis()
        val valid = mutableListOf<SeedEntry>()
        val unrevoked = mutableListOf<SeedEntry>()
        synchronized(seedPool) {
            for (s in seedPool) {
                if (!isSeedDead(s)) {
                    unrevoked += s
                    if (s.exp <= 0L || s.exp * 1000L - now >= SEED_MIN_LIFE_MS) {
                        valid += s
                    }
                }
            }
        }
        return if (valid.isNotEmpty()) valid else if (includeExpired) unrevoked else emptyList()
    }

    private fun pickSeed(excludeIds: Set<String>): SeedEntry? {
        var candidates = usableSeeds(includeExpired = false)
        if (candidates.isEmpty()) candidates = usableSeeds(includeExpired = true)
        if (candidates.isEmpty() && synchronized(seedPool) { seedPool.isNotEmpty() }) {
            deadSeeds.clear()
            context?.let { runCatching { File(it.filesDir, "xuper_dead_seeds.json").delete() } }
            candidates = usableSeeds(includeExpired = true)
        }
        return candidates.shuffled(random).firstOrNull { it.identity() !in excludeIds }
    }

    private fun adoptSeed(seed: SeedEntry) {
        userId = seed.userId
        userToken = seed.userToken
        sn = seed.sn.lowercase()
        snToken = ""
        sessionReady = true
        activeSeed = seed
        usesSeed = true
        isShared = false
        sessionAtMs = System.currentTimeMillis()
        if (lastError.isBlank()) lastError = "activación por semilla"
    }

    private suspend fun refreshSeeds(): Boolean = seedMutex.withLock {
        val now = System.currentTimeMillis()
        if (synchronized(seedPool) { seedPool.isNotEmpty() } &&
            seedsAtMs > 0L && now - seedsAtMs < 10_000L
        ) {
            return@withLock false
        }
        // 1) Try Kino live seed backend
        val kinoSeed = runCatching { fetchKinoSeed() }
            .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
            .getOrNull()
        if (!kinoSeed.isNullOrEmpty()) {
            storeSeeds(kinoSeed)
            return@withLock true
        }
        // 2) Fallback to GitHub published seeds pool
        val ghSeeds = runCatching { fetchGithubSeeds() }
            .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
            .getOrNull()
        if (!ghSeeds.isNullOrEmpty()) {
            storeSeeds(ghSeeds)
            return@withLock true
        }
        false
    }

    private suspend fun fetchKinoSeed(): List<SeedEntry> {
        currentCoroutineContext().ensureActive()
        val req = Request.Builder()
            .url(KINO_SEED_URL)
            .header("Authorization", "Bearer $kinoBearer")
            .header("Content-Type", "application/json")
            .header("X-Plugin-Version", "3.1.1")
            .header("User-Agent", "okhttp/4.12.0")
            .build()
        DnsXResolver.executeCancellable(client, req).use { resp ->
            if (resp.code != 200) error("kino HTTP ${resp.code}")
            val json = JSONObject(resp.body?.string().orEmpty())
            val s = json.optJSONObject("seed") ?: error("seed inválido")
            val uid = s.optString("userId", "").trim()
            val tok = s.optString("userToken", "").trim()
            if (uid.isEmpty() || tok.isEmpty()) error("seed vacío")
            val expRaw = json.optLong("expires_at", 0L)
            val expSec = if (expRaw > 0L) expRaw / 1000L else (System.currentTimeMillis() / 1000L) + 28800L
            return listOf(
                SeedEntry(
                    userId = uid,
                    userToken = tok,
                    sn = s.optString("sn", "").trim().lowercase(),
                    exp = expSec,
                    customer = s.optString("customer", "").trim(),
                    jwtToken = s.optString("jwtToken", "").trim()
                )
            )
        }
    }

    private suspend fun fetchGithubSeeds(): List<SeedEntry> {
        currentCoroutineContext().ensureActive()
        val req = Request.Builder()
            .url("$SEED_URL?_t=${System.currentTimeMillis()}")
            .header("User-Agent", "MiTVPlus-TV/1.0")
            .build()
        DnsXResolver.executeCancellable(client, req).use { resp ->
            if (resp.code != 200) error("github seeds HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty().trim()
            val arr = if (body.startsWith("[")) JSONArray(body) else JSONObject(body).optJSONArray("seeds")
            return if (arr != null) parseSeedsArray(arr) else emptyList()
        }
    }

    private fun storeSeeds(newSeeds: List<SeedEntry>) {
        val now = System.currentTimeMillis()
        synchronized(seedPool) {
            val combined = newSeeds + seedPool
            val seen = HashSet<String>()
            val fresh = mutableListOf<SeedEntry>()
            val expired = mutableListOf<SeedEntry>()
            for (s in combined) {
                val key = "${s.userId}|${s.userToken.takeLast(6)}"
                if (!seen.add(key)) continue
                if (s.exp > 0L && s.exp * 1000L - now < SEED_MIN_LIFE_MS) expired += s else fresh += s
            }
            val merged = (if (fresh.size >= SEED_MAX) fresh else fresh + expired)
                .shuffled(random)
                .take(SEED_MAX)
            seedPool.clear()
            seedPool.addAll(merged)
            seedsAtMs = now
            context?.let { ctx ->
                runCatching {
                    val arr = JSONArray()
                    merged.forEach { s ->
                        arr.put(JSONObject().apply {
                            put("userId", s.userId)
                            put("userToken", s.userToken)
                            put("sn", s.sn)
                            if (s.exp > 0L) put("exp", s.exp)
                            if (s.customer.isNotEmpty()) put("customer", s.customer)
                        })
                    }
                    File(ctx.filesDir, "xuper_seeds.json").writeText(
                        JSONObject().apply {
                            put("at", seedsAtMs)
                            put("seeds", arr)
                        }.toString()
                    )
                }
            }
        }
    }

    private suspend fun rescueSeed(tried: MutableSet<String>): SeedEntry? {
        val poolFresh = synchronized(seedPool) { seedPool.isNotEmpty() } &&
            seedsAtMs > 0L &&
            System.currentTimeMillis() - seedsAtMs < SEED_POOL_FRESH_MS &&
            usableSeeds(false).size >= SEED_LOW_POOL
        if (!poolFresh) {
            refreshSeeds()
        }
        val picked = pickSeed(tried) ?: return null
        tried += picked.identity()
        adoptSeed(picked)
        return picked
    }

    private fun randomHex(bytesCount: Int): String {
        val b = ByteArray(bytesCount)
        random.nextBytes(b)
        return b.toByteString().hex().lowercase()
    }

    private fun randomMac(): String = generateRandomMac(random)

    private fun deviceDict(profile: DeviceProfile = activeDeviceProfile): JSONObject = JSONObject().apply {
        put("loginType", "2")
        put("appLanguage", "es")
        put("hardwareInfo", profile.hardware)
        put("model", profile.model)
        put("product", profile.product)
        put("cpu", profile.cpuAbi)
        put("B29", "")
        put("reserve1", profile.reserve1)
        put("deviceToken", "")
        put("drmId", profile.drmId)
        put("sdkVer", profile.sdkVer)
        put("apkVersion", APK_VERSION)
        put("sysVersion", SPKG_VER)
        put("appId", APP_ID)
        put("sn", sn)
    }

    internal fun currentDeviceProfileForTest(): DeviceProfile = activeDeviceProfile

    private fun hostOrder(): List<String> = synchronized(hosts) {
        val out = mutableListOf<String>()
        if (preferredHost.isNotBlank()) out += preferredHost
        hosts.filterTo(out) { it != preferredHost }
        out
    }

    private fun rotateHostToBack(host: String) {
        synchronized(hosts) {
            if (preferredHost == host) preferredHost = ""
            if (hosts.remove(host)) hosts.add(host)
        }
        DnsXResolver.clearCache(host)
    }

    private fun promoteHost(host: String) {
        synchronized(hosts) {
            preferredHost = host
            if (hosts.remove(host)) hosts.add(0, host)
        }
    }

    private suspend fun postEncrypted(
        method: String,
        payloadJson: JSONObject,
        fastSearch: Boolean = false
    ): JSONObject {
        val encrypted = encryptBody(payloadJson.toString())
        val hostLimit = if (fastSearch) 4 else INITIAL_HOSTS.size
        val orderedHosts = hostOrder().take(hostLimit)
        if (orderedHosts.isEmpty()) {
            throw PortalException("network", "$method: sin hosts")
        }
        val targetHttpClient = if (fastSearch) searchClient else portalPostClient
        val hostHedgeMs = 1_500L
        val httpFallbackDelayMs = 1_200L

        val winner = CompletableDeferred<Result<JSONObject>>()
        val pendingAttempts = AtomicInteger(0)
        val launchedHosts = AtomicInteger(0)
        val lastException = AtomicReference<Exception?>(null)

        fun tryFinishFailure() {
            if (!winner.isCompleted && launchedHosts.get() >= orderedHosts.size && pendingAttempts.get() <= 0) {
                winner.complete(
                    Result.failure(lastException.get() ?: PortalException("network", "$method: el portal no respondió"))
                )
            }
        }

        fun recordNonFatalError(ex: Exception, host: String) {
            val prev = lastException.get()
            if (prev !is PortalException) {
                lastException.set(ex)
            }
            rotateHostToBack(host)
        }

        return coroutineScope {
            val hedgeSupervisor = SupervisorJob(coroutineContext[Job])
            val hedgeScope = CoroutineScope(coroutineContext + hedgeSupervisor)

            fun launchSchemeAttempt(
                host: String,
                scheme: String,
                onHttpsEarlyFail: (() -> Unit)?
            ) {
                hedgeScope.launch {
                    try {
                        if (winner.isCompleted) return@launch
                        val traceId = UUID.randomUUID().toString().lowercase()
                        val clientMeta = md5Hex(traceId + CLIENT_META_SALT)
                        val req = Request.Builder()
                            .url("$scheme://$host/api/portalCore/$method")
                            .post(encrypted.toRequestBody("application/json;charset=utf-8".toMediaType()))
                            .header("apk", APP_ID)
                            .header("apkVer", APK_VERSION)
                            .header("spkgVer", SPKG_VER)
                            .header("X-Request-Trace", traceId)
                            .header("X-Client-Meta", clientMeta)
                            .header("User-Agent", USER_AGENT)
                            .build()

                        DnsXResolver.executeCancellable(targetHttpClient, req).use { resp ->
                            if (winner.isCompleted) return@launch
                            val raw = resp.body?.string().orEmpty()
                            val root = try {
                                JSONObject(raw)
                            } catch (_: Exception) {
                                throw PortalException("parse", "$method: respuesta no JSON (${resp.code}) en $host")
                            }

                            preferredSchemeByHost[host] = scheme
                            promoteHost(host)

                            val returnCode = if (root.isNull("returnCode")) "" else root.optString("returnCode", "")
                            if (returnCode.isNotEmpty() && returnCode != "0") {
                                val portalErr = PortalException(
                                    returnCode,
                                    "$method -> $returnCode ${root.optString("errorMessage", "")}".trim()
                                )
                                winner.complete(Result.failure(portalErr))
                                return@launch
                            }

                            val dataField = root.opt("data")
                            val parsed: JSONObject = if (dataField is String && dataField.isNotEmpty()) {
                                val decrypted = decryptBlob(dataField)
                                JSONObject(decrypted)
                            } else {
                                (dataField as? JSONObject) ?: root
                            }
                            winner.complete(Result.success(parsed))
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ex: Exception) {
                        if (!winner.isCompleted) {
                            recordNonFatalError(ex, host)
                            if (scheme == "https") {
                                onHttpsEarlyFail?.invoke()
                            }
                        }
                    } finally {
                        pendingAttempts.decrementAndGet()
                        tryFinishFailure()
                    }
                }
            }

            fun launchHost(host: String) {
                if (winner.isCompleted) return
                val httpStarted = AtomicBoolean(false)
                var fallbackTimer: Job? = null
                pendingAttempts.addAndGet(2)

                fun startHttpFallback() {
                    if (winner.isCompleted) {
                        if (httpStarted.compareAndSet(false, true)) {
                            pendingAttempts.decrementAndGet()
                            tryFinishFailure()
                        }
                        return
                    }
                    if (httpStarted.compareAndSet(false, true)) {
                        fallbackTimer?.cancel()
                        launchSchemeAttempt(host, "http", onHttpsEarlyFail = null)
                    }
                }

                fallbackTimer = hedgeScope.launch {
                    delay(httpFallbackDelayMs)
                    startHttpFallback()
                }
                launchSchemeAttempt(host, "https", onHttpsEarlyFail = { startHttpFallback() })
            }

            hedgeScope.launch {
                for (idx in orderedHosts.indices) {
                    if (winner.isCompleted) break
                    launchedHosts.incrementAndGet()
                    launchHost(orderedHosts[idx])
                    if (idx < orderedHosts.lastIndex && !winner.isCompleted) {
                        delay(hostHedgeMs)
                    }
                }
                tryFinishFailure()
            }

            try {
                val outcome = winner.await()
                hedgeSupervisor.cancel()
                outcome.getOrThrow()
            } finally {
                hedgeSupervisor.cancel()
            }
        }
    }

    private suspend fun loginSharedAccount(): Boolean {
        return runCatching {
            val passHash = md5Hex(SHARED_PASSWORD_RAW + SHARED_PASSWORD_SALT)
            val body = deviceDict().apply {
                put("accountType", "2")
                put("userName", SHARED_EMAIL)
                put("password", passHash)
                put("type", "1")
                put("macAddr", activeDeviceProfile.macAddr)
                put("areaCode", "")
                put("verificationCode", "")
                put("verificationToken", "")
                put("matadata", "")
                put("signdata", "")
                put("channel", "default")
            }
            val res = postEncrypted("v8/login", body)
            val uid = res.optString("userId", "").trim()
            val tok = res.optString("userToken", "").trim()
            if (uid.isEmpty() || tok.isEmpty()) return false
            userId = uid
            userToken = tok
            val respSn = res.optString("sn", "").trim().lowercase()
            if (respSn.isNotEmpty()) sn = respSn
            sessionReady = true
            activeSeed = null
            usesSeed = false
            isShared = true
            sessionAtMs = System.currentTimeMillis()
            lastError = ""
            saveStoredSession()
            true
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }.getOrDefault(false)
    }

    suspend fun ensureSession(): Boolean = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            ensureSessionLocked()
        }
    }

    suspend fun resetIdentity(): Boolean = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            clearStoredSession()
            deadSeeds.clear()
            context?.let { ctx ->
                runCatching { File(ctx.filesDir, "xuper_dead_seeds.json").delete() }
            }
            sessionReady = false
            userId = ""
            userToken = ""
            snToken = ""
            sn = ""
            activeSeed = null
            carriedLiveSeed = null
            carriedLiveSeedAtMs = 0L
            usesSeed = false
            isShared = false
            sessionAtMs = 0L
            lastError = ""
            slbCache = null
            treeCache.clear()
            searchCache.clear()
            playCache.clear()
            liveResolveCache.clear()
            rangerLiveCache.clear()
            rangerVodCache.clear()
            activeDeviceProfile = generateRandomDeviceProfile(random)
            DnsXResolver.clearCache()
            DnsXResolver.clearLiveServerPenalties()
            VodMediaCache.clearDegradedVodCdnHosts()
            ensureSessionLocked()
        }
    }

    suspend fun resetIdentityIfCooledDown(minIntervalMs: Long = 45_000L): Boolean {
        val now = System.currentTimeMillis()
        val prev = lastAutoResetAtMs.get()
        if (now - prev < minIntervalMs) return false
        if (!lastAutoResetAtMs.compareAndSet(prev, now)) return false
        return resetIdentity()
    }

    private suspend fun ensureSessionLocked(): Boolean {
        val now = System.currentTimeMillis()
        if (sessionReady && userId.isNotBlank() && userToken.isNotBlank() &&
            (sessionAtMs == 0L || now - sessionAtMs < SESSION_MAX_AGE_MS)
        ) {
            return true
        }
        sessionReady = false

        // 1) Try clean device activation (v3/snToken + v8/active) up to 2 attempts
        var activationErr: Exception? = null
        for (attempt in 0 until 2) {
            try {
                val profile = activeDeviceProfile
                val fp = deviceDict(profile).apply {
                    put("board", profile.board)
                    put("brand", profile.brand)
                    put("cpuAbi", profile.cpuAbi)
                    put("device", profile.device)
                    put("diskInfo", profile.diskInfo)
                    put("display", profile.display)
                    put("fingerprint", profile.fingerprint)
                    put("hardware", profile.hardware)
                    put("host", profile.host)
                    put("manufacturer", profile.manufacturer)
                    put("ramSize", profile.ramSize)
                    put("romSize", profile.romSize)
                    put("tags", "release-keys")
                    put("verId", "")
                    put("androidId", profile.androidId)
                    put("cpuId", profile.cpuId)
                    put("serialNumber", profile.serialNumber)
                    put("etheMac", profile.etheMac)
                    put("gatewayMac", profile.gatewayMac)
                    put("wifiMac", profile.wifiMac)
                }
                val snRes = postEncrypted("v3/snToken", fp)
                val tok = snRes.optString("snToken", "").trim()
                if (tok.isEmpty()) error("el portal no devolvió snToken")
                val computedSn = snRes.optString("sn", "").trim().ifEmpty {
                    md5Hex(tok + SNTOKEN_SALT)
                }.lowercase()
                snToken = tok
                sn = computedSn

                val actBean = deviceDict(profile).apply {
                    put("snToken", tok)
                    put("authVersion", "")
                    put("authCode", "")
                    put("preCode", "")
                    put("macAddr", profile.macAddr)
                    put("reserve1", "")
                    put("openNum", 4)
                    put("channel", "default")
                    put("matadata", "")
                    put("signdata", "")
                }
                val actRes = postEncrypted("v8/active", actBean)
                val uid = actRes.optString("userId", "").trim()
                val uTok = actRes.optString("userToken", "").trim()
                if (uTok.isEmpty()) error("el portal no activó el dispositivo")
                userId = uid
                userToken = uTok
                sessionReady = true
                activeSeed = null
                usesSeed = false
                isShared = false
                sessionAtMs = System.currentTimeMillis()
                lastError = ""
                saveStoredSession()
                return true
            } catch (ce: CancellationException) {
                throw ce
            } catch (pe: PortalException) {
                activationErr = pe
                lastError = pe.message.orEmpty()
                if (pe.portalCode == "network" || pe.portalCode == GEO_BLOCKED || pe.portalCode in SESSION_DEAD_CODES) {
                    break // Immediate fallback to shared login / seed rescue
                }
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                activationErr = ex
                lastError = ex.message.orEmpty()
            }
        }

        // 2) Fallback: shared Kino account
        if (loginSharedAccount()) {
            return true
        }

        // 3) Fallback: seed rescue pool (Kino backend -> GitHub -> assets/seeds_fallback.json)
        val tried = mutableSetOf<String>()
        if (rescueSeed(tried) != null) {
            return true
        }

        lastError = activationErr?.message ?: "No se pudo iniciar sesión en el portal"
        return false
    }

    private suspend fun callWithSession(
        method: String,
        params: JSONObject,
        fastSearch: Boolean = false
    ): JSONObject {
        val ready = if (fastSearch) {
            sessionReady || (withTimeoutOrNull(3500L) { ensureSession() } == true)
        } else {
            ensureSession()
        }
        if (!ready) {
            throw PortalException("session", lastError.ifBlank { "Servidor temporalmente no disponible" })
        }

        val triedSeeds = mutableSetOf<String>()
        var sharedRetried = false
        var cleanRetried = false
        val maxRounds = if (fastSearch) 1 else 4

        for (round in 0..maxRounds) {
            currentCoroutineContext().ensureActive()
            val body = deviceDict().apply {
                put("portalCode", PORTAL_CODE)
                put("userId", userId)
                put("userToken", userToken)
                val keys = params.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, params.get(k))
                }
            }
            try {
                return postEncrypted(method, body, fastSearch = fastSearch)
            } catch (pe: PortalException) {
                val code = pe.portalCode
                val isSessionErr = code == GEO_BLOCKED || code in SESSION_DEAD_CODES ||
                    pe.message.orEmpty().contains(Regex("login|token|sesi[oó]n", RegexOption.IGNORE_CASE))
                if (!isSessionErr) throw pe

                if (usesSeed && activeSeed != null) {
                    markSeedDead(activeSeed)
                    triedSeeds += activeSeed!!.identity()
                }
                sessionReady = false
                clearStoredSession()

                if (!cleanRetried && code != GEO_BLOCKED && code != "portal200001") {
                    cleanRetried = true
                    if (ensureSession()) continue
                }
                if (triedSeeds.size < 3 && rescueSeed(triedSeeds) != null) {
                    continue
                }
                if (!sharedRetried) {
                    sharedRetried = true
                    if (loginSharedAccount()) continue
                }
                throw pe
            }
        }
        throw PortalException("session", "No se pudo renovar la sesión")
    }

    private fun resetSessionAfterFailure() {
        sessionReady = false
        userId = ""
        userToken = ""
        snToken = ""
        activeSeed = null
        usesSeed = false
        sessionAtMs = 0L
        liveResolveCache.clear()
        rangerLiveCache.clear()
        rangerVodCache.clear()
        clearStoredSession()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // VOD Home, Search, Detail & Multi-Resolution Playback Resolution
    // ─────────────────────────────────────────────────────────────────────────────

    private data class HomePageResult(
        val items: List<MediaItem>,
        val columnCount: Int,
        val totalCount: Int
    )

    private suspend fun fetchHomePageWithMeta(rootKey: String, pageNum: Int): HomePageResult {
        val key = if (ROOT_CODES.containsKey(rootKey)) rootKey else "movies"
        val res = callWithSession(
            "getNextColumns",
            JSONObject().apply {
                put("columnCode", ROOT_CODES.getValue(key))
                put("pageNum", pageNum.coerceAtLeast(1))
                put("pageSize", 60)
                put("version", "")
            }
        )
        val recList = res.optJSONArray("recommendList")
        val colCount = recList?.length() ?: 0
        val totalCount = res.optInt("totalCount", res.optInt("total", -1))
        val items = itemsFromTree(res, key)
        return HomePageResult(items = items, columnCount = colCount, totalCount = totalCount)
    }

    suspend fun fetchHome(rootKey: String = "featured", pageNum: Int = 1): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = if (ROOT_CODES.containsKey(rootKey)) rootKey else "movies"
                val cacheKey = "$key:$pageNum"
                val now = System.currentTimeMillis()
                treeCache[cacheKey]?.takeIf { now - it.atMs < TREE_TTL_MS }?.let { return@runCatching it.value }

                val page = fetchHomePageWithMeta(key, pageNum)
                treeCache[cacheKey] = CachedValue(now, page.items)
                page.items
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    suspend fun fetchHomeAllPages(rootKey: String = "featured", maxPages: Int = 40): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = if (ROOT_CODES.containsKey(rootKey)) rootKey else "movies"
                val allKey = "$key:all"
                val now = System.currentTimeMillis()
                treeCache[allKey]?.takeIf { now - it.atMs < TREE_TTL_MS }?.let { return@runCatching it.value }

                val collected = mutableListOf<MediaItem>()
                val seenRailPairs = HashSet<Pair<String, String>>()
                var pageNum = 1
                while (pageNum <= maxPages) {
                    val page = if (pageNum == 1) {
                        fetchHomePageWithMeta(key, 1).also {
                            treeCache["$key:1"] = CachedValue(now, it.items)
                        }
                    } else {
                        runCatching { fetchHomePageWithMeta(key, pageNum) }
                            .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                            .getOrNull() ?: break
                    }

                    var added = 0
                    for (item in page.items) {
                        if (seenRailPairs.add(item.id to item.railName)) {
                            collected += item
                            added++
                        }
                    }
                    if (page.items.isEmpty() || added == 0 || page.columnCount <= 0) break

                    if (page.totalCount > 0 && (pageNum * page.columnCount) >= page.totalCount) break
                    pageNum++
                }
                val result = collected.toList()
                treeCache[allKey] = CachedValue(now, result)
                result
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    suspend fun search(query: String, pageNum: Int = 1): Result<List<MediaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val q = query.trim()
                if (q.isEmpty()) return@runCatching emptyList()
                val cacheKey = "${q.lowercase()}:p$pageNum"
                val now = System.currentTimeMillis()
                searchCache[cacheKey]?.takeIf { now - it.atMs < SEARCH_TTL_MS }?.let { return@runCatching it.value }

                val hasSession = sessionReady || (withTimeoutOrNull(3500L) { ensureSession() } == true)
                if (!hasSession) return@runCatching emptyList()

                suspend fun queryType(typeVal: String): JSONObject? = runCatching {
                    callWithSession(
                        "v3/searchByName",
                        JSONObject().apply {
                            put("value", q)
                            put("type", typeVal)
                            put("columnId", "")
                            put("filter", "")
                            put("pageNum", pageNum.coerceAtLeast(1))
                            put("pageSize", 50)
                        },
                        fastSearch = true
                    )
                }.getOrNull()

                val responses = listOf("1", "0").mapNotNull { t ->
                    val r = queryType(t)
                    kotlinx.coroutines.delay(45L)
                    r?.let { t to it }
                }

                val collected = linkedMapOf<String, MediaItem>()
                fun collectAsset(asset: JSONObject?, rootHint: String, groupTypeHint: String = "") {
                    if (asset == null) return
                    val hint = when {
                        groupTypeHint.contains("teleplay", true) ||
                            groupTypeHint.contains("serie", true) ||
                            groupTypeHint.contains("tv", true) -> "series"
                        groupTypeHint.contains("movie", true) ||
                            groupTypeHint.contains("pelicula", true) ||
                            groupTypeHint.contains("película", true) -> "movies"
                        else -> rootHint
                    }
                    val item = itemFromAsset(asset, rootKey = hint, rowName = "Resultados") ?: return
                    val existing = collected[item.id]
                    collected[item.id] = if (existing == null) {
                        item
                    } else {
                        cu.mitvplus.raat.data.M3uAndCatalogParser
                            .deduplicatePreservingFirstRow(listOf(existing, item))
                            .first()
                    }
                }
                responses.forEach { (typeVal, res) ->
                    val rootHint = if (typeVal == "0") "search_series" else "search_movies"
                    val searchList = res.optJSONArray("searchItemList")
                    if (searchList != null) {
                        for (i in 0 until searchList.length()) {
                            val groupObj = searchList.optJSONObject(i) ?: continue
                            val groupHint = listOf(
                                groupObj.optString("programType", ""),
                                groupObj.optString("type", ""),
                                groupObj.optString("name", ""),
                                groupObj.optString("title", "")
                            ).firstOrNull { it.isNotBlank() }.orEmpty()
                            val itemList = groupObj.optJSONArray("itemList")
                                ?: groupObj.optJSONArray("assetList")
                                ?: groupObj.optJSONArray("programList")
                                ?: groupObj.optJSONArray("list")
                            if (itemList != null) {
                                for (j in 0 until itemList.length()) {
                                    collectAsset(itemList.optJSONObject(j), rootHint, groupHint)
                                }
                            } else if (groupObj.has("contentId")) {
                                collectAsset(groupObj, rootHint, groupHint)
                            }
                        }
                    }
                    for (altKey in listOf("itemList", "assetList", "programList", "list", "contents", "items")) {
                        val altArr = res.optJSONArray(altKey) ?: continue
                        for (j in 0 until altArr.length()) {
                            collectAsset(altArr.optJSONObject(j), rootHint)
                        }
                    }
                }
                val out = cu.mitvplus.raat.data.M3uAndCatalogParser.normalizeCatalogItems(collected.values.toList())
                searchCache[cacheKey] = CachedValue(now, out)
                out
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    suspend fun fetchDetail(contentId: String, isSeriesHint: Boolean): Result<MediaItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val primaryType = if (isSeriesHint) "0" else "1"
                val res = try {
                    callGetItemData(contentId, primaryType)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    callGetItemData(contentId, if (primaryType == "0") "1" else "0")
                }

                val asset = res.optJSONObject("assetData") ?: error("Sin datos del título")
                val baseItem = itemFromAsset(asset, rootKey = if (isSeriesHint) "series" else "featured", rowName = "")
                    ?: error("Título inválido")

                val currentEpisodes = parseSimplePrograms(
                    asset.optJSONArray("simpleProgramList"),
                    seasonNumber = 1,
                    seriesId = contentId,
                    seriesTitle = baseItem.title
                )

                val sameSeasons = asset.optJSONArray("sameSeasonSeriesList")
                val hasSameSeasons = (sameSeasons?.length() ?: 0) > 0
                val rawProgType = asset.optString("programType", "").trim().lowercase()
                val isExplicitMovie = rawProgType in setOf("movie", "movies", "film", "trailer")
                val shouldTreatAsSeries = baseItem.isSeriesLike ||
                    hasSameSeasons ||
                    currentEpisodes.size > 1 ||
                    (!isExplicitMovie && currentEpisodes.isNotEmpty())

                val seasonsList = mutableListOf<SeasonInfo>()
                fun buildSeasonInfo(
                    seasonNum: Int,
                    seasonTitleOverride: String,
                    episodes: List<EpisodeItem>,
                    seasonAsset: JSONObject?,
                    fallbackRowName: String
                ): SeasonInfo {
                    val parsedSeasonItem = seasonAsset?.let {
                        itemFromAsset(it, rootKey = "series", rowName = fallbackRowName)
                    }
                    val rawDesc = seasonAsset?.let { s ->
                        s.optString("description").ifBlank { s.optString("synopsis") }
                    }?.trim().orEmpty()
                    val cleanSynopsis = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(rawDesc, "")
                    val rawDate = seasonAsset?.let { s ->
                        s.optString("releaseTime").ifBlank { s.optString("releaseDate") }
                    }?.trim().orEmpty()
                    val explicitYear = rawDate.take(4).toIntOrNull()?.takeIf { it in 1900..2100 } ?: 0
                    val explicitRating = seasonAsset?.optString("score", "")
                        ?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                    val rawDuration = seasonAsset?.optString("duration", "")?.trim().orEmpty()
                    val explicitDuration = if (rawDuration.isNotEmpty()) {
                        parseDurationMinutes(rawDuration)
                    } else {
                        episodes.firstOrNull { it.durationMinutes > 0 }?.durationMinutes ?: 0
                    }
                    val rawTags = seasonAsset?.optString("tags", "").orEmpty()
                    val explicitGenres = rawTags.split(',')
                        .map { cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(it, "") }
                        .filter { it.isNotEmpty() }
                    val explicitDirector = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(
                        seasonAsset?.optString("director", "").orEmpty(),
                        ""
                    )
                    val explicitCast = seasonAsset?.let { s ->
                        s.optString("actorDisplay").ifBlank { s.optString("actors") }
                    }.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

                    val seasonLabel = seasonTitleOverride.trim()
                        .takeIf { it.isNotEmpty() }
                        ?: "Temporada $seasonNum"

                    val explicitCountry = seasonAsset?.let { s ->
                        parseCountryFromAsset(s, fallbackRowName, explicitGenres)
                    }.orEmpty()

                    return SeasonInfo(
                        seasonNumber = seasonNum,
                        title = seasonLabel,
                        episodes = episodes,
                        synopsis = cleanSynopsis,
                        year = explicitYear,
                        rating = explicitRating,
                        durationMinutes = explicitDuration,
                        genres = explicitGenres,
                        director = explicitDirector,
                        cast = explicitCast,
                        posterUrl = parsedSeasonItem?.posterUrl.orEmpty(),
                        backdropUrl = parsedSeasonItem?.backdropUrl.orEmpty(),
                        landscapeUrl = parsedSeasonItem?.landscapeUrl.orEmpty(),
                        displayTitle = parsedSeasonItem?.title.orEmpty(),
                        country = explicitCountry
                    )
                }

                if (shouldTreatAsSeries && sameSeasons != null && sameSeasons.length() > 1) {
                    for (idx in 0 until sameSeasons.length()) {
                        val sObj = sameSeasons.optJSONObject(idx) ?: continue
                        val sId = sObj.optString("contentId", "").trim()
                        val sNum = sObj.optInt("seasonNumber", idx + 1).coerceAtLeast(1)
                        val sTitleHint = sObj.optString("seasonTitle")
                            .ifBlank { sObj.optString("title") }
                            .ifBlank { "Temporada $sNum" }
                        if (sId == contentId || sId.isEmpty()) {
                            if (currentEpisodes.isNotEmpty()) {
                                seasonsList += buildSeasonInfo(
                                    seasonNum = sNum,
                                    seasonTitleOverride = "Temporada $sNum",
                                    episodes = currentEpisodes.map { it.copy(seasonNumber = sNum) },
                                    seasonAsset = asset,
                                    fallbackRowName = baseItem.railName
                                )
                            }
                        } else {
                            val extraAsset = runCatching {
                                callGetItemData(sId, "0").optJSONObject("assetData")
                            }.also { r ->
                                if (r.exceptionOrNull() is CancellationException) throw r.exceptionOrNull()!!
                            }.getOrNull()
                            val extraEps = parseSimplePrograms(
                                extraAsset?.optJSONArray("simpleProgramList"),
                                seasonNumber = sNum,
                                seriesId = sId,
                                seriesTitle = baseItem.title
                            )
                            if (extraEps.isNotEmpty()) {
                                seasonsList += buildSeasonInfo(
                                    seasonNum = sNum,
                                    seasonTitleOverride = if (sTitleHint.contains("Temporada", true)) sTitleHint else "Temporada $sNum",
                                    episodes = extraEps,
                                    seasonAsset = extraAsset,
                                    fallbackRowName = baseItem.railName
                                )
                            }
                        }
                    }
                }

                if (shouldTreatAsSeries && seasonsList.isEmpty() && currentEpisodes.isNotEmpty()) {
                    seasonsList += buildSeasonInfo(
                        seasonNum = 1,
                        seasonTitleOverride = "Temporada 1",
                        episodes = currentEpisodes,
                        seasonAsset = asset,
                        fallbackRowName = baseItem.railName
                    )
                }

                cu.mitvplus.raat.data.M3uAndCatalogParser.ensureConsistentMediaClassification(
                    baseItem.copy(
                        seasons = if (shouldTreatAsSeries) seasonsList.sortedBy { it.seasonNumber } else emptyList(),
                        portalType = if (shouldTreatAsSeries) "teleplay" else "movie"
                    )
                )
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    private suspend fun callGetItemData(contentId: String, type: String): JSONObject {
        return callWithSession(
            "v4/getItemData",
            JSONObject().apply {
                put("contentId", contentId)
                put("type", type)
                put("sortType", "0")
                put("language", "en")
                put("macAddr", activeDeviceProfile.macAddr)
            }
        )
    }

    suspend fun resolveVod(
        contentId: String,
        seriesContentId: String? = null,
        preferredHeight: Int = 0,
        trackIndex: Int? = null,
        force: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        runCatching {
            ensureSession()
            val (playData, slb) = coroutineScope {
                val playDeferred = async { loadVodPlayData(contentId, seriesContentId.orEmpty(), forceRefresh = force) }
                val slbDeferred = async { getSlbInfo(forceRefresh = force) }
                playDeferred.await() to slbDeferred.await()
            }
            val episode = playData.optJSONObject("episode") ?: error("Sin episodio")
            val rawTracks = collectVodTracks(episode)
            if (rawTracks.isEmpty()) error("el portal no devolvió pistas de vídeo")

            val ranked = rankVodTracks(rawTracks, preferredHeight)
            val chosenIdx = if (trackIndex != null && trackIndex in ranked.indices) trackIndex else 0
            val chosenTrack = ranked[chosenIdx]
            val license = chosenTrack.optJSONArray("licenseList")?.optJSONObject(0)
                ?.optString("license", "").orEmpty().trim()
            if (license.isEmpty()) error("el portal no devolvió licencia de reproducción")

            val rawCdns = extractVodCdns(slb)
            val chosenContentId = chosenTrack.optString("contentId", "").trim()
            val hasHealthyDirectVod = rawCdns.any { cdn ->
                cdn.bases.any { !VodMediaCache.isVodCdnHostDegraded(it) }
            }
            val rangerVodMirrors = withTimeoutOrNull(if (!hasHealthyDirectVod) 4500L else 1800L) {
                resolveRangerVodBackups(
                    slb = slb,
                    mediaCode = chosenContentId,
                    license = license,
                    forceRefresh = force
                )
            }.orEmpty()
            if (rawCdns.isEmpty() && rangerVodMirrors.isEmpty()) {
                error("el portal no expuso CDN de vod libre")
            }

            val nonDegradedCdns = rawCdns.filter { cdn ->
                cdn.bases.any { !VodMediaCache.isVodCdnHostDegraded(it) }
            }
            val candidateVodCdns = if (nonDegradedCdns.isNotEmpty()) nonDegradedCdns else rawCdns
            val cdns = candidateVodCdns
                .map { cdn ->
                    val nonDegradedBases = cdn.bases.filterNot { VodMediaCache.isVodCdnHostDegraded(it) }
                    val basePool = if (nonDegradedBases.isNotEmpty()) nonDegradedBases else cdn.bases
                    val sortedBases = basePool.withIndex()
                        .sortedBy { (idx, base) -> VodMediaCache.vodHostTier(base) * 1000 + idx }
                        .map { it.value }
                    cdn.copy(bases = sortedBases)
                }
                .withIndex()
                .sortedBy { (idx, cdn) -> VodMediaCache.vodHostTier(cdn.bases.firstOrNull()) * 1000 + idx }
                .map { it.value }

            fun makeHeaders(auth: String, reqId: String = nextRangerId()) = buildMap {
                put("Content-Auth", auth)
                put("Content-License", license)
                put("User-Agent", UA_CDN)
                put("App", APP_ID)
                put("App-Version", APK_VERSION)
                if (reqId.isNotEmpty()) put("Ranger-Id", reqId)
                put("Pragma", "akamai-x-cache-on")
            }

            val fallbackVodPrimary = rangerVodMirrors.firstOrNull()
            // Build selectable multi-resolution variants for every track returned by the portal
            val variants = ranked.mapIndexed { idx, tr ->
                val fmt = tr.optString("videoFormat", "").trim().lowercase()
                val ext = if (fmt == "ts") "ts" else "mp4"
                val trContentId = tr.optString("contentId", "").trim()
                val directBase = cdns.firstOrNull()?.bases?.firstOrNull()
                val url = if (directBase != null) {
                    "$directBase/vod/${trContentId}_media.$ext"
                } else {
                    fallbackVodPrimary?.url.orEmpty()
                }
                val varHeaders = if (cdns.isNotEmpty()) {
                    makeHeaders(cdns.first().auth)
                } else {
                    fallbackVodPrimary?.headers ?: makeHeaders("")
                }
                val h = trackHeight(tr)
                val codec = tr.optString("encodeFormat", "").trim().uppercase().ifEmpty { "H264" }
                val audio = tr.optString("audioInfo", "").trim().ifEmpty { "Latino" }
                val qLabel = tr.optString("quality", "").trim()
                val displayHeight = if (h > 0) "${h}p" else qLabel.ifEmpty { "HD" }
                StreamQualityVariant(
                    label = "$displayHeight · $codec ($audio)",
                    heightPx = h.coerceAtLeast(360),
                    streamUrl = url,
                    headers = varHeaders,
                    trackIndex = idx,
                    audioInfo = audio,
                    codec = codec
                )
            }

            val selectedVariant = variants[chosenIdx]
            val selectedFmt = chosenTrack.optString("videoFormat", "").trim().lowercase()
            val selectedExt = if (selectedFmt == "ts") "ts" else "mp4"
            val pathSuffix = "/vod/${chosenContentId}_media.$selectedExt"

            val directMirrors = mutableListOf<BackupStreamUrl>()
            cdns.forEach { cdn ->
                cdn.bases.forEach { base ->
                    directMirrors += BackupStreamUrl(url = "$base$pathSuffix", headers = makeHeaders(cdn.auth))
                }
            }
            val promoteRangerVod = !hasHealthyDirectVod && rangerVodMirrors.isNotEmpty()
            val orderedVodPool = if (promoteRangerVod) {
                rangerVodMirrors + directMirrors
            } else {
                directMirrors + rangerVodMirrors
            }.distinctBy { it.url }

            val primaryVodUrl = if (promoteRangerVod) {
                orderedVodPool.first().url
            } else {
                selectedVariant.streamUrl.ifBlank { orderedVodPool.firstOrNull()?.url.orEmpty() }
            }
            val primaryVodHeaders = if (promoteRangerVod) {
                orderedVodPool.first().headers
            } else {
                selectedVariant.headers
            }
            val backups = orderedVodPool.filter { it.url.isNotBlank() && it.url != primaryVodUrl }

            val playRoot = playData.optJSONObject("play")
            val cdnBases = cdns.flatMap { it.bases }
            val subtitles = parseSubtitleList(
                episode = episode,
                playRoot = playRoot,
                track = chosenTrack,
                cdnBases = cdnBases
            )
            val resolvedMime = when {
                primaryVodUrl.contains(".m3u8", ignoreCase = true) -> "application/x-mpegurl"
                primaryVodUrl.contains(".ts", ignoreCase = true) -> "video/mp2t"
                selectedExt == "ts" -> "video/mp2t"
                else -> "video/mp4"
            }
            ResolvedStream(
                url = primaryVodUrl,
                headers = primaryVodHeaders,
                mimeType = resolvedMime,
                qualityVariants = variants,
                selectedTrackIndex = chosenIdx,
                subtitles = subtitles,
                backupUrls = backups,
                sourceLabel = "HD"
            )
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    private suspend fun loadVodPlayData(
        contentId: String,
        seriesContentId: String,
        forceRefresh: Boolean = false
    ): JSONObject {
        val cacheKey = "$contentId:$seriesContentId"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            playCache[cacheKey]?.takeIf { now - it.atMs < PLAY_TTL_MS }?.let { return it.value }
        }

        var lastErr: Exception? = null
        for (attempt in 0 until 3) {
            currentCoroutineContext().ensureActive()
            try {
                val res = callWithSession(
                    "v10/startPlayVOD",
                    JSONObject().apply {
                        put("contentId", contentId)
                        put("seriesContentId", seriesContentId)
                        put("startTime", 0)
                        put("type", "1")
                        put("columnId", 0)
                        put("authType", "")
                    }
                )
                val episode = res.optJSONArray("episodeList")?.optJSONObject(0)
                if (episode != null && collectVodTracks(episode).isNotEmpty()) {
                    val bundle = JSONObject().apply {
                        put("play", res)
                        put("episode", episode)
                    }
                    playCache[cacheKey] = CachedValue(now, bundle)
                    return bundle
                }
                lastErr = PortalException("empty", "el portal no devolvió pistas de vídeo")
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                lastErr = ex
            }
        }
        throw lastErr ?: PortalException("vod", "No se pudo resolver el título")
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Live TV Categories, Channels & sign_o3 Stream Resolution
    // ─────────────────────────────────────────────────────────────────────────────

    suspend fun getLiveCategories(forceRefresh: Boolean = false): Result<List<LiveCategoryInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            if (!forceRefresh && (now - liveCategoriesAtMs) < TREE_TTL_MS) {
                liveCategoriesCache?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
            }
            val res = callWithSession(
                "getNextColumns",
                JSONObject().apply {
                    put("columnCode", "masnew_live")
                    put("pageNum", 1)
                    put("pageSize", 200)
                    put("version", "")
                }
            )
            val list = res.optJSONArray("recommendList")
            val out = mutableListOf<LiveCategoryInfo>()
            if (list != null) {
                for (i in 0 until list.length()) {
                    val obj = list.optJSONObject(i) ?: continue
                    val colId = obj.optString("columnId", "").trim()
                    if (colId.isEmpty()) continue
                    var name = obj.optString("name", "").ifBlank {
                        obj.optString("title", "").ifBlank { obj.optString("alias", "Categoría ${i + 1}") }
                    }.trim()
                    if (name == "ChannelList" || colId == "76182") name = "Todos"
                    if (name.equals("Vivo gratis", true) || name.equals("En vivo gratis", true)) {
                        name = "Canales abiertos"
                    }
                    if (colId == "76208" || cu.mitvplus.raat.data.M3uAndCatalogParser.isProhibitedAdultText(name)) {
                        continue
                    }
                    out += LiveCategoryInfo(
                        id = colId,
                        name = name,
                        code = obj.optString("code", ""),
                        isDirectvEspn = false,
                        isAddon = false
                    )
                }
            }
            if (out.isNotEmpty()) {
                if (out.none { it.isDirectvEspn || it.id == "directv_espn_live" }) {
                    val insertIdx = if (out.size >= 2) 2 else out.size
                    out.add(
                        insertIdx,
                        LiveCategoryInfo(id = "directv_espn_live", name = "DirecTV / ESPN", isDirectvEspn = true)
                    )
                }
                out += LiveCategoryInfo(id = "addons", name = "Addons M3U", isAddon = true)
                liveCategoriesCache = out
                liveCategoriesAtMs = System.currentTimeMillis()
            }
            out
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    data class LiveChannelsPage(
        val channels: List<LiveChannel>,
        val rawCount: Int,
        val totalCount: Int,
        val hasMore: Boolean
    )

    suspend fun getLiveChannels(
        columnId: String = "76182",
        categoryLabel: String = "Todos",
        pageNum: Int = 1,
        pageSize: Int = 100
    ): Result<Pair<List<LiveChannel>, Boolean>> =
        getLiveChannelsPage(columnId, categoryLabel, pageNum, pageSize)
            .map { it.channels to it.hasMore }

    suspend fun getLiveChannelsPage(
        columnId: String = "76182",
        categoryLabel: String = "Todos",
        pageNum: Int = 1,
        pageSize: Int = 100
    ): Result<LiveChannelsPage> = withContext(Dispatchers.IO) {
        runCatching {
            val clampedPage = pageNum.coerceAtLeast(1)
            val clampedSize = pageSize.coerceIn(1, 250)
            val colVal: Any = columnId.toIntOrNull() ?: columnId
            val res = callWithSession(
                "v6/getLiveData",
                JSONObject().apply {
                    put("columnId", colVal)
                    put("dataVersion", "")
                    put("pageSize", clampedSize)
                    put("pageNum", clampedPage)
                    put("expireTimeStr", "")
                }
            )
            val arr = res.optJSONArray("channelList")
            val rawCount = arr?.length() ?: 0
            val totalCount = res.optInt("totalCount", res.optInt("total", -1))
            val out = mutableListOf<LiveChannel>()
            val seenCodes = HashSet<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val ch = arr.optJSONObject(i) ?: continue
                    val code = ch.optString("channelCode", "").trim()
                    if (code.isEmpty() || !seenCodes.add(code)) continue
                    val name = ch.optString("name", "").ifBlank {
                        ch.optString("alias", "Canal ${out.size + 1}")
                    }.trim()
                    val num = ch.optInt("channelNumber", ((clampedPage - 1) * clampedSize) + out.size + 1)
                    var logo = ch.optString("posterUrl", "").trim()
                    if (logo.isEmpty()) {
                        logo = ch.optJSONArray("posterList")?.optJSONObject(0)?.optString("fileUrl", "").orEmpty().trim()
                    }
                    val isAdultItem = columnId == "76208" ||
                        ch.optInt("isAdult", 0) == 1 ||
                        cu.mitvplus.raat.data.M3uAndCatalogParser.isProhibitedAdultEntry(name, categoryLabel)
                    if (isAdultItem) continue
                    liveChannelNameCache[code] = name
                    val resolvedCategory = cu.mitvplus.raat.data.M3uAndCatalogParser.inferChannelCategory(name, categoryLabel)
                    out += LiveChannel(
                        id = "portal_$code",
                        number = num,
                        name = name,
                        category = resolvedCategory,
                        logoUrl = logo,
                        streamUrl = "portal:$code",
                        is247 = resolvedCategory.contains("24/7") || name.contains("24/7"),
                        sourceId = "portal",
                        isAdult = false,
                        channelCode = code,
                        isPortal = true
                    )
                }
            }
            // Some portal nodes cap pageSize silently (e.g. 20 or 50 items even when requesting 100).
            // Continue paging whenever rawCount > 0 and totalCount (if reported) has not yet been reached.
            val hasMore = when {
                rawCount <= 0 -> false
                totalCount > 0 -> (clampedPage * rawCount) < totalCount
                else -> true
            }
            LiveChannelsPage(
                channels = out,
                rawCount = rawCount,
                totalCount = totalCount,
                hasMore = hasMore
            )
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    fun invalidateLiveResolveCache(channelCode: String? = null) {
        val clean = channelCode?.removePrefix("portal:")?.trim().orEmpty()
        if (clean.isEmpty()) {
            liveResolveCache.clear()
            rangerLiveCache.clear()
        } else {
            val prefix = "$clean:"
            liveResolveCache.keys.filter { it.startsWith(prefix) }.forEach {
                liveResolveCache.remove(it)
            }
            val rangerPrefix = "$clean|"
            rangerLiveCache.keys.filter { it.startsWith(rangerPrefix) }.forEach {
                rangerLiveCache.remove(it)
            }
        }
    }

    private fun liveCdnSchemeFor(cflHost: String): String =
        if (cflHost.trim().endsWith(":443")) "https" else "http"

    private fun validCarriedLiveSeed(nowMs: Long = System.currentTimeMillis()): SeedEntry? {
        val seed = carriedLiveSeed ?: return null
        if (nowMs - carriedLiveSeedAtMs >= CARRIED_LIVE_SEED_TTL_MS || isSeedDead(seed)) {
            carriedLiveSeed = null
            carriedLiveSeedAtMs = 0L
            return null
        }
        return seed
    }

    private suspend fun callStartPlayLiveWithSeed(seed: SeedEntry, bean: JSONObject): JSONObject {
        val body = deviceDict().apply {
            put("portalCode", PORTAL_CODE)
            put("userId", seed.userId)
            put("userToken", seed.userToken)
            put("sn", seed.sn.lowercase())
            val keys = bean.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, bean.get(k))
            }
        }
        return postEncrypted("v4/startPlayLive", body)
    }

    private suspend fun callStartPlayLiveDirect(bean: JSONObject): JSONObject {
        val body = deviceDict().apply {
            put("portalCode", PORTAL_CODE)
            put("userId", userId)
            put("userToken", userToken)
            val keys = bean.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, bean.get(k))
            }
        }
        return postEncrypted("v4/startPlayLive", body)
    }

    private fun isPortal200001Error(ex: Exception?): Boolean {
        val pe = ex as? PortalException ?: return false
        return pe.portalCode == "portal200001" ||
            pe.message.orEmpty().contains("200001") ||
            pe.message.orEmpty().contains("版本已停止使用")
    }

    private fun isLiveSessionFatal(pe: PortalException): Boolean =
        pe.portalCode == GEO_BLOCKED ||
            pe.portalCode in SESSION_DEAD_CODES ||
            isPortal200001Error(pe) ||
            pe.message.orEmpty().contains(Regex("login|token|sesi[oó]n", RegexOption.IGNORE_CASE))

    suspend fun resolveLive(
        channelCode: String,
        force: Boolean = false,
        quickProbe: Boolean = false,
        preferredHeight: Int = 720,
        trackIndex: Int? = null
    ): Result<ResolvedStream> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanCode = channelCode.removePrefix("portal:").trim()
                require(cleanCode.isNotEmpty()) { "channelCode vacío" }

                val cacheKey = "$cleanCode:$preferredHeight:${trackIndex ?: -1}"
                val now = System.currentTimeMillis()
                if (force) {
                    invalidateLiveResolveCache(cleanCode)
                } else {
                    liveResolveCache[cacheKey]?.takeIf { now - it.atMs < LIVE_RESOLVE_CACHE_MS }?.let { cached ->
                        val cachedUrl = cached.value.url
                        val penalizedPrimary = DnsXResolver.isLiveServerPenalized(cachedUrl)
                        val missingProvenPrimary = !DnsXResolver.isLiveServerProven(cachedUrl) &&
                            DnsXResolver.hasAnyProvenLiveServer()
                        if (!penalizedPrimary && !missingProvenPrimary) {
                            return@runCatching cached.value
                        }
                        liveResolveCache.remove(cacheKey)
                    }
                }

                if (quickProbe && lastError.contains(GEO_BLOCKED, ignoreCase = true)) {
                    throw PortalException(GEO_BLOCKED, lastError)
                }

                if (!ensureSession()) {
                    error("No se pudo conectar con TV")
                }

                coroutineScope {
                    val slbDeferred = if (!quickProbe) {
                        async(Dispatchers.IO) {
                            runCatching { getSlbInfo(forceRefresh = false) }
                        }
                    } else {
                        null
                    }
                    try {
                val triedSeeds = mutableSetOf<String>()
                if (usesSeed && activeSeed != null) {
                    triedSeeds += activeSeed!!.identity()
                }

                var playRes: JSONObject? = null
                var lastErr: Exception? = null
                val startBeans = if (quickProbe) {
                    listOf(
                        JSONObject().apply {
                            put("channelCode", cleanCode)
                            put("type", "1")
                        }
                    )
                } else {
                    listOf(
                        JSONObject().apply {
                            put("channelCode", cleanCode)
                            put("type", "1")
                        },
                        JSONObject().apply {
                            put("channelCode", cleanCode)
                            put("columnId", "76182")
                            put("type", "1")
                        },
                        JSONObject().apply {
                            put("channelCode", cleanCode)
                            put("columnId", 0)
                            put("type", "1")
                        }
                    )
                }

                val carriedSeed = if (!usesSeed) validCarriedLiveSeed(now) else null
                if (carriedSeed != null) {
                    var carriedFailedSession = false
                    for (bean in startBeans) {
                        currentCoroutineContext().ensureActive()
                        try {
                            val r = callStartPlayLiveWithSeed(carriedSeed, bean)
                            val addrList = r.optJSONArray("liveAddressList")
                            if (addrList != null && addrList.length() > 0) {
                                playRes = r
                                carriedLiveSeedAtMs = System.currentTimeMillis()
                                break
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (pe: PortalException) {
                            lastErr = pe
                            if (isLiveSessionFatal(pe)) {
                                carriedFailedSession = true
                                break
                            }
                            if (pe.portalCode == "network") break
                        } catch (ex: Exception) {
                            lastErr = ex
                        }
                    }
                    if (playRes == null && carriedFailedSession) {
                        markSeedDead(carriedSeed)
                        carriedLiveSeed = null
                        carriedLiveSeedAtMs = 0L
                    }
                }

                // Bounded direct firstCall loop (matches magis.js v3.1.83-v3.1.85):
                // avoids nesting callWithSession's 5-round retry inside startBeans × attempts.
                if (playRes == null) {
                    var seedRotations = 0
                    var triedShared = isShared
                    var sessionResetDone = false
                    val maxIterations = if (quickProbe) 1 else 6
                    for (iter in 0 until maxIterations) {
                        currentCoroutineContext().ensureActive()
                        var succeeded: JSONObject? = null
                        var iterFatalErr: PortalException? = null
                        for (bean in startBeans) {
                            currentCoroutineContext().ensureActive()
                            try {
                                val r = callStartPlayLiveDirect(bean)
                                val addrList = r.optJSONArray("liveAddressList")
                                if (addrList != null && addrList.length() > 0) {
                                    succeeded = r
                                    break
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (pe: PortalException) {
                                lastErr = pe
                                if (pe.portalCode == "network" || isLiveSessionFatal(pe)) {
                                    iterFatalErr = pe
                                    break
                                }
                            } catch (ex: Exception) {
                                lastErr = ex
                            }
                        }
                        if (succeeded != null) {
                            playRes = succeeded
                            if (usesSeed && activeSeed != null) {
                                carriedLiveSeed = activeSeed
                                carriedLiveSeedAtMs = System.currentTimeMillis()
                            }
                            break
                        }
                        if (quickProbe || iterFatalErr?.portalCode == "network") break
                        if (usesSeed && activeSeed != null) {
                            triedSeeds += activeSeed!!.identity()
                            val lastPe = iterFatalErr ?: (lastErr as? PortalException)
                            if (lastPe != null && isLiveSessionFatal(lastPe)) {
                                markSeedDead(activeSeed)
                                if (carriedLiveSeed?.identity() == activeSeed?.identity()) {
                                    carriedLiveSeed = null
                                    carriedLiveSeedAtMs = 0L
                                }
                            }
                        }
                        if (seedRotations < 3) {
                            val nextSeed = pickSeed(triedSeeds)
                            if (nextSeed != null) {
                                seedRotations += 1
                                triedSeeds += nextSeed.identity()
                                adoptSeed(nextSeed)
                                continue
                            }
                        }
                        if (!triedShared) {
                            triedShared = true
                            if (loginSharedAccount()) {
                                continue
                            }
                        }
                        if (!sessionResetDone) {
                            sessionResetDone = true
                            resetSessionAfterFailure()
                            if (ensureSession()) {
                                continue
                            }
                        }
                        break
                    }
                }

                if (playRes == null && isPortal200001Error(lastErr)) {
                    throw PortalException(
                        "portal200001",
                        "Señal temporalmente no disponible en el servidor. Reconectando..."
                    )
                }

                val addrList = playRes?.optJSONArray("liveAddressList")
                    ?: throw (lastErr ?: PortalException("live", "Señal temporalmente no disponible"))

                val validAddrs = mutableListOf<JSONObject>()
                val seenAddrKeys = HashSet<String>()
                for (i in 0 until addrList.length()) {
                    val item = addrList.optJSONObject(i) ?: continue
                    val pCode = item.optString("playCode", "").trim()
                    val lic = item.optString("license", "").trim()
                    if (pCode.isNotEmpty() && lic.isNotEmpty()) {
                        val dedupKey = "$pCode|${item.optString("quality")}|${item.optString("bitRate")}|$lic"
                        if (seenAddrKeys.add(dedupKey)) {
                            validAddrs += item
                        }
                    }
                }
                if (validAddrs.isEmpty()) {
                    addrList.optJSONObject(0)?.let { validAddrs += it }
                }
                val firstAddr = validAddrs.firstOrNull()
                val firstLicense = firstAddr?.optString("license", "")?.trim().orEmpty()
                if (firstLicense.isEmpty()) error("el portal no devolvió licencia para el canal")

                val initialSlb = slbDeferred?.await()?.getOrNull() ?: getSlbInfo(forceRefresh = false)
                var effectiveSlb = initialSlb
                var rawLiveCdns = extractLiveCdns(effectiveSlb)
                if (rawLiveCdns.isEmpty() && (effectiveSlb.optJSONArray("cdn_list")?.length() ?: 0) == 0) {
                    effectiveSlb = getSlbInfo(forceRefresh = true)
                    rawLiveCdns = extractLiveCdns(effectiveSlb)
                }

                val healthyLiveCdns = rawLiveCdns.filterNot { DnsXResolver.isLiveServerPenalized(it.cflHost) }
                val rangerLiveDeferred = if (!quickProbe) {
                    async(Dispatchers.IO) {
                        val rangerTimeoutMs = if (healthyLiveCdns.isEmpty()) 4500L else 1800L
                        withTimeoutOrNull(rangerTimeoutMs) {
                            resolveRangerLiveBackups(
                                slb = effectiveSlb,
                                addrs = validAddrs,
                                fallbackPlayCode = cleanCode,
                                fallbackLicense = firstLicense,
                                forceRefresh = force
                            )
                        }.orEmpty()
                    }
                } else {
                    null
                }

                if (rawLiveCdns.isEmpty()) {
                    val rangerOnly = rangerLiveDeferred?.await().orEmpty()
                    if (rangerOnly.isEmpty()) error("el portal no expuso CDN de vivo")
                    val primaryRanger = rangerOnly.first()
                    val resolvedRangerOnly = ResolvedStream(
                        url = primaryRanger.url,
                        headers = primaryRanger.headers,
                        mimeType = mimeTypeForLiveUrl(primaryRanger.url),
                        qualityVariants = emptyList(),
                        selectedTrackIndex = 0,
                        backupUrls = rangerOnly.drop(1),
                        sourceLabel = "TV HD"
                    )
                    liveResolveCache[cacheKey] = CachedValue(System.currentTimeMillis(), resolvedRangerOnly)
                    return@coroutineScope resolvedRangerOnly
                }

                val candidateLiveCdns = if (healthyLiveCdns.isNotEmpty()) healthyLiveCdns else rawLiveCdns
                val liveCdns = candidateLiveCdns.withIndex()
                    .sortedWith(
                        compareBy<IndexedValue<LiveCdn>> { (_, cdn) ->
                            when {
                                DnsXResolver.isLiveServerPenalized(cdn.cflHost) -> 2
                                DnsXResolver.isLiveServerProven(cdn.cflHost) -> 0
                                else -> 1
                            }
                        }.thenBy { (_, cdn) ->
                            if (DnsXResolver.isLiveServerProven(cdn.cflHost)) {
                                DnsXResolver.liveServerRttMs(cdn.cflHost)
                            } else {
                                0L
                            }
                        }.thenBy { it.index }
                    )
                    .map { it.value }

                val primary = liveCdns.first()
                for (cdn in liveCdns) {
                    DnsXResolver.prewarmMediaHostAsync(cdn.cflHost.substringBefore(':'))
                }
                val startMoment = System.currentTimeMillis()
                val contentAuth = buildLiveContentAuth(
                    authBase = primary.authBase,
                    requiresSignO3 = primary.requiresSignO3,
                    startMoment = startMoment
                )

                fun makeHeaders(auth: String, license: String, reqId: String = nextRangerId()) = buildMap {
                    put("Content-Auth", auth)
                    put("Content-License", license)
                    put("User-Agent", UA_CDN)
                    put("App", APP_ID)
                    put("App-Version", APK_VERSION)
                    if (reqId.isNotEmpty()) put("Ranger-Id", reqId)
                    put("Pragma", "akamai-x-cache-on")
                    put("X-Buffer", "0")
                }

                val rawVariants = validAddrs.mapIndexed { idx, addr ->
                    val pCode = addr.optString("playCode", "").trim().ifEmpty { cleanCode }
                    val lic = addr.optString("license", "").trim().ifEmpty { firstLicense }
                    val inferredH = inferLiveAddressHeight(addr, pCode)
                    val codec = addr.optString("encodeFormat", "").trim().uppercase()
                    val audio = addr.optString("audioInfo", "").trim()
                    val rawQualityName = addr.optString("name", "").ifBlank {
                        addr.optString("title", "").ifBlank {
                            addr.optString("definition", "").ifBlank { addr.optString("quality", "") }
                        }
                    }.trim()
                    val resText = when {
                        inferredH > 0 -> "${inferredH}p"
                        rawQualityName.isNotEmpty() && !rawQualityName.all { it.isDigit() } -> rawQualityName
                        else -> "Señal ${idx + 1}"
                    }
                    val suffixParts = listOfNotNull(
                        codec.takeIf { it.isNotEmpty() },
                        audio.takeIf { it.isNotEmpty() }
                    )
                    val label = if (suffixParts.isNotEmpty()) "$resText · ${suffixParts.joinToString(" · ")}" else resText
                    StreamQualityVariant(
                        label = label,
                        heightPx = inferredH,
                        streamUrl = "${liveCdnSchemeFor(primary.cflHost)}://${primary.cflHost}/live/$pCode.m3u8",
                        headers = makeHeaders(contentAuth, lic),
                        trackIndex = idx,
                        audioInfo = audio,
                        codec = codec
                    )
                }

                // Deduplicate functionally identical stream options, preferring H.264/AVC over H.265/HEVC at equal height
                val dedupedVariants = rawVariants
                    .distinctBy { "${it.streamUrl}|${it.heightPx}|${it.codec}|${it.audioInfo}" }
                    .sortedWith(
                        compareByDescending<StreamQualityVariant> { if (it.heightPx > 0) 1 else 0 }
                            .thenByDescending { it.heightPx }
                            .thenBy { v ->
                                val c = v.codec.uppercase()
                                when {
                                    "264" in c || "AVC" in c -> 0
                                    "265" in c || "HEVC" in c -> 2
                                    else -> 1
                                }
                            }
                    )
                val labelCounts = dedupedVariants.groupingBy { it.label }.eachCount()
                val seenLabels = mutableMapOf<String, Int>()
                val variants = dedupedVariants.mapIndexed { idx, variant ->
                    val count = labelCounts[variant.label] ?: 1
                    val finalLabel = if (count > 1) {
                        val ordinal = (seenLabels[variant.label] ?: 0) + 1
                        seenLabels[variant.label] = ordinal
                        "${variant.label} · Opción $ordinal"
                    } else {
                        variant.label
                    }
                    variant.copy(label = finalLabel, trackIndex = idx)
                }

                val effectiveResolveHeight = if (preferredHeight > 0) preferredHeight else 720
                val chosenIdx = if (trackIndex != null && trackIndex in variants.indices) {
                    trackIndex
                } else {
                    cu.mitvplus.raat.data.M3uAndCatalogParser.selectBestVariantIndex(variants, effectiveResolveHeight)
                }
                val chosenVariant = variants[chosenIdx]
                val chosenPlayCode = chosenVariant.streamUrl
                    .substringAfterLast("/live/", "")
                    .substringBefore(".m3u8")
                    .ifEmpty { cleanCode }
                val chosenLicense = chosenVariant.headers["Content-License"] ?: firstLicense

                fun buildCdnBackup(cdn: LiveCdn): BackupStreamUrl {
                    val bAuth = if (cdn.authBase != primary.authBase || cdn.requiresSignO3 != primary.requiresSignO3) {
                        buildLiveContentAuth(
                            authBase = cdn.authBase,
                            requiresSignO3 = cdn.requiresSignO3,
                            startMoment = startMoment
                        )
                    } else {
                        contentAuth
                    }
                    return BackupStreamUrl(
                        url = "${liveCdnSchemeFor(cdn.cflHost)}://${cdn.cflHost}/live/$chosenPlayCode.m3u8",
                        headers = makeHeaders(bAuth, chosenLicense)
                    )
                }
                val cflCdnBackups = liveCdns.drop(1).filter { it.isCfl || it.isPreferredType4 }.map(::buildCdnBackup)
                val otherCdnBackups = liveCdns.drop(1).filter { !it.isCfl && !it.isPreferredType4 }.map(::buildCdnBackup)
                val rangerLiveRaw = rangerLiveDeferred?.await().orEmpty()
                val healthyRangerBackups = rangerLiveRaw.filterNot { DnsXResolver.isLiveServerPenalized(it.url) }
                val penalizedRangerBackups = rangerLiveRaw.filter { DnsXResolver.isLiveServerPenalized(it.url) }

                val promoteRangerPrimary = healthyLiveCdns.isEmpty() && healthyRangerBackups.isNotEmpty()
                val finalPrimaryUrl = if (promoteRangerPrimary) healthyRangerBackups.first().url else chosenVariant.streamUrl
                val finalPrimaryHeaders = if (promoteRangerPrimary) healthyRangerBackups.first().headers else chosenVariant.headers
                val finalMimeType = if (promoteRangerPrimary) mimeTypeForLiveUrl(finalPrimaryUrl) else "application/x-mpegurl"

                val seenBackupUrls = HashSet<String>().apply { add(finalPrimaryUrl) }
                fun addUnique(items: List<BackupStreamUrl>): List<BackupStreamUrl> =
                    items.filter { it.url.isNotBlank() && seenBackupUrls.add(it.url) }

                val uniqueCflBackups = addUnique(cflCdnBackups)
                val uniqueVariantBackups = addUnique(
                    variants.filterIndexed { idx, _ -> idx != chosenIdx }
                        .map { v -> BackupStreamUrl(url = v.streamUrl, headers = v.headers) }
                )
                val uniqueOtherCdnBackups = addUnique(otherCdnBackups)
                val uniqueHealthyRanger = addUnique(healthyRangerBackups)
                val uniquePenalizedRanger = addUnique(penalizedRangerBackups)

                val backups = if (promoteRangerPrimary) {
                    uniqueHealthyRanger + uniqueCflBackups + uniqueVariantBackups + uniqueOtherCdnBackups + uniquePenalizedRanger
                } else {
                    uniqueCflBackups + uniqueVariantBackups + uniqueOtherCdnBackups + uniqueHealthyRanger + uniquePenalizedRanger
                }

                val resolved = ResolvedStream(
                    url = finalPrimaryUrl,
                    headers = finalPrimaryHeaders,
                    mimeType = finalMimeType,
                    qualityVariants = if (variants.size > 1) variants else emptyList(),
                    selectedTrackIndex = chosenIdx,
                    backupUrls = backups,
                    sourceLabel = "TV HD"
                )
                liveResolveCache[cacheKey] = CachedValue(System.currentTimeMillis(), resolved)
                resolved
                    } finally {
                        slbDeferred?.cancel()
                    }
                }
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    private fun inferLiveAddressHeight(addr: JSONObject, playCode: String): Int {
        val direct = trackHeight(addr)
        if (direct > 0) return direct
        val rawQ = addr.optString("quality", "").trim().lowercase()
        when (rawQ) {
            "4", "uhd", "4k" -> return 2160
            "3", "fhd" -> return 1080
            "2", "hd", "high" -> return 720
            "1", "sd", "fluent", "low" -> return 480
            "0" -> return 360
        }
        val descriptorText = listOf(
            addr.optString("definition"),
            addr.optString("clarity"),
            addr.optString("name"),
            addr.optString("title"),
            addr.optString("desc"),
            playCode
        ).filter { it.isNotBlank() }.joinToString(" ")
        val bitrate = addr.optLong("bitRate", addr.optLong("bitrate", 0L))
        return cu.mitvplus.raat.data.M3uAndCatalogParser.parseResolutionHeight(
            rawText = descriptorText,
            bitrateBps = bitrate
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Internal Helpers: SLB, CDNs, Track Scoring & JSON Mapping
    // ─────────────────────────────────────────────────────────────────────────────

    private fun slbBean(): JSONObject = JSONObject().apply {
        put("hasPay", "0")
        put("userIdentity", "1")
        put("type", "merge")
        put("appVer", APK_VERSION)
        put("lang", "es")
        put("encMediaSupported", 1)
        put("liveCodeList", JSONArray().apply { put("masnew_live") })
        put("appParams", "")
        put("reserve1", activeDeviceProfile.reserve1)
        put("pipFlag", "0")
    }

    private suspend fun getSlbInfo(forceRefresh: Boolean = false): JSONObject {
        val nowFast = System.currentTimeMillis()
        if (!forceRefresh) {
            slbCache?.takeIf { nowFast < it.atMs + SLB_TTL_MS }?.let { return it.value }
        }
        return slbMutex.withLock {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                slbCache?.takeIf { now < it.atMs + SLB_TTL_MS }?.let { return@withLock it.value }
            }
            val bean = slbBean()
            val res = runCatching { callWithSession("v14/getSlbInfo", bean) }
                .also { if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!! }
                .getOrElse { callWithSession("v15/getSlbInfo", bean) }
            slbCache = CachedValue(now, res)
            res
        }
    }

    private data class VodCdn(val bases: List<String>, val auth: String)
    private data class LiveCdn(
        val cflHost: String,
        val authBase: String,
        val isCfl: Boolean = false,
        val isPreferredType4: Boolean = false,
        val requiresSignO3: Boolean = true
    )

    private fun buildLiveContentAuth(
        authBase: String,
        requiresSignO3: Boolean,
        startMoment: Long
    ): String {
        val cleanAuth = authBase.trim()
        if (cleanAuth.isEmpty() || !requiresSignO3 || "sign2=" in cleanAuth) return cleanAuth
        val tokenHex = Regex("""token=([0-9a-fA-F]{32})""").find(cleanAuth)?.groupValues?.getOrNull(1).orEmpty()
        if (tokenHex.isEmpty()) return cleanAuth
        val sig = signO3(tokenHex, startMoment)
        return "$cleanAuth&sign2_method=sign_o3&instance=0&start_moment=$startMoment&sign2=$sig"
    }

    private fun withHttpsScheme(addr: String): String {
        val trimmed = addr.trim().trimEnd('/').replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        return if (trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    }

    private fun extractVodCdns(slb: JSONObject): List<VodCdn> {
        val out = mutableListOf<VodCdn>()
        val cdnList = slb.optJSONArray("cdn_list") ?: return out
        for (strictCfl in listOf(true, false)) {
            if (out.isNotEmpty()) break
            for (i in 0 until cdnList.length()) {
                val cdn = cdnList.optJSONObject(i) ?: continue
                if (cdn.optString("tag").trim() != "vod") continue
                if (cdn.optString("cdn_type").trim() == "1") continue
                val urls = cdn.optJSONArray("url_list") ?: continue
                for (j in 0 until urls.length()) {
                    val uObj = urls.optJSONObject(j) ?: continue
                    val uStr = uObj.optString("url", "").trim()
                    val uTag = uObj.optString("tag", "").trim()
                    val signType = uObj.optString("sign_type", "").trim()
                    val isCfl = signType == "cfl" || uStr.contains("sign_type=cfl")
                    val isFree = uTag == "free" || uStr.contains("tag=free")
                    val match = if (strictCfl) (isCfl && uTag == "free") else (uStr.isNotEmpty() && isFree)
                    if (match) {
                        val bases = mutableListOf(withHttpsScheme(cdn.optString("main_addr")))
                        val spared = cdn.optString("spared_addr", "").trim()
                        if (spared.isNotEmpty()) {
                            val sp = withHttpsScheme(spared)
                            if (sp !in bases) bases += sp
                        }
                        out += VodCdn(bases, uStr)
                        break
                    }
                }
            }
        }
        return out
    }

    private fun extractLiveCdns(slb: JSONObject): List<LiveCdn> {
        val out = mutableListOf<LiveCdn>()
        val seen = HashSet<String>()
        val cdnList = slb.optJSONArray("cdn_list") ?: return out

        fun addHost(
            addr: String,
            authBase: String,
            isCfl: Boolean,
            isPreferredType4: Boolean = false,
            requiresSignO3: Boolean = true
        ) {
            val host = addr.trim()
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
            if (host.isNotEmpty() && seen.add(host)) {
                out += LiveCdn(
                    cflHost = host,
                    authBase = authBase,
                    isCfl = isCfl,
                    isPreferredType4 = isPreferredType4,
                    requiresSignO3 = requiresSignO3
                )
            }
        }

        // 1) Prioridad: cdn_type = "4" (comportamiento nativo Roku + spared_addr)
        for (i in 0 until cdnList.length()) {
            val cdn = cdnList.optJSONObject(i) ?: continue
            if (cdn.optString("tag") != "live") continue
            if (cdn.optString("cdn_type").trim() != "4") continue
            val urls = cdn.optJSONArray("url_list") ?: continue
            if (urls.length() == 0) continue
            val firstObj = urls.optJSONObject(0) ?: continue
            val uStr = firstObj.optString("url", "").trim()
            if (uStr.isNotEmpty()) {
                val isCfl = firstObj.optString("sign_type") == "cfl" || uStr.contains("sign_type=cfl")
                addHost(
                    addr = cdn.optString("main_addr"),
                    authBase = uStr,
                    isCfl = isCfl,
                    isPreferredType4 = true,
                    requiresSignO3 = isCfl
                )
                addHost(
                    addr = cdn.optString("spared_addr"),
                    authBase = uStr,
                    isCfl = isCfl,
                    isPreferredType4 = true,
                    requiresSignO3 = isCfl
                )
            }
        }

        // 2) Respaldo: sign_type = "cfl" con firma sign_o3
        for (i in 0 until cdnList.length()) {
            val cdn = cdnList.optJSONObject(i) ?: continue
            if (cdn.optString("tag") != "live") continue
            val urls = cdn.optJSONArray("url_list") ?: continue
            for (j in 0 until urls.length()) {
                val uObj = urls.optJSONObject(j) ?: continue
                val uStr = uObj.optString("url", "")
                if (uObj.optString("sign_type") == "cfl" || uStr.contains("sign_type=cfl")) {
                    addHost(cdn.optString("main_addr"), uStr, isCfl = true)
                    addHost(cdn.optString("spared_addr"), uStr, isCfl = true)
                }
            }
        }

        // 3) Respaldo: entradas con token= y firma sign_o3 (excluyendo cdn_type=1 que requiere Ranger SLB)
        for (i in 0 until cdnList.length()) {
            val cdn = cdnList.optJSONObject(i) ?: continue
            if (cdn.optString("tag") != "live") continue
            if (cdn.optString("cdn_type").trim() == "1") continue
            val urls = cdn.optJSONArray("url_list") ?: continue
            for (j in 0 until urls.length()) {
                val uObj = urls.optJSONObject(j) ?: continue
                val uStr = uObj.optString("url", "")
                if (uStr.contains("token=")) {
                    addHost(cdn.optString("main_addr"), uStr, isCfl = false)
                    addHost(cdn.optString("spared_addr"), uStr, isCfl = false)
                }
            }
        }
        return out
    }

    private fun nextRangerId(): String {
        val uidNum = userId.trim().toULongOrNull()?.toLong() ?: 0L
        val androidNum = activeDeviceProfile.androidId.trim().toULongOrNull(16)?.toLong() ?: 0L
        val seconds = (System.currentTimeMillis() / 1000L) and 0xFFFFFFFFL
        val nonce = random.nextInt().toLong() and 0xFFFFFFFFL
        return RangerCodec.rangerRequestId(uidNum, androidNum, seconds, nonce)
    }

    private fun mimeTypeForLiveUrl(url: String): String = when {
        url.contains(".m3u8", ignoreCase = true) -> "application/x-mpegurl"
        url.contains(".mp4", ignoreCase = true) -> "video/mp4"
        else -> "video/mp2t"
    }

    private fun extractQueryParam(rawUrl: String, key: String): String {
        val qIdx = rawUrl.indexOf('?')
        var start = if (qIdx >= 0) qIdx + 1 else 0
        while (start < rawUrl.length) {
            val end = rawUrl.indexOf('&', start)
            val eq = rawUrl.indexOf('=', start)
            if (eq >= 0 && (end < 0 || eq < end) && rawUrl.substring(start, eq) == key) {
                return if (end < 0) rawUrl.substring(eq + 1) else rawUrl.substring(eq + 1, end)
            }
            if (end < 0) break
            start = end + 1
        }
        return ""
    }

    private fun preserveHttpOrDefaultHttps(addr: String): String {
        val trimmed = addr.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun buildRangerSlbEndpointUrl(baseAddr: String, mode: RangerMode, encodedAuth: String): String {
        val normalizedBase = preserveHttpOrDefaultHttps(baseAddr)
        if (normalizedBase.isEmpty()) return ""
        val parsed = normalizedBase.toHttpUrlOrNull() ?: return ""
        return parsed.newBuilder()
            .encodedPath(mode.route)
            .query(null)
            .encodedQuery("auth=$encodedAuth")
            .fragment(null)
            .build()
            .toString()
    }

    private fun isValidNonLoopbackHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        val host = trimmed.toHttpUrlOrNull()?.host?.lowercase()
            ?: runCatching { URI(trimmed).host?.lowercase() }.getOrNull()
            ?: return false
        return host.isNotEmpty() &&
            host != "localhost" &&
            host != "::1" &&
            host != "[::1]" &&
            !host.startsWith("127.")
    }

    private fun fetchRangerSlbJson(baseAddr: String, mode: RangerMode, encodedAuth: String, reqId: String): JSONObject? {
        val endpoint = buildRangerSlbEndpointUrl(baseAddr, mode, encodedAuth)
        if (endpoint.isEmpty()) return null
        val req = Request.Builder()
            .url(endpoint)
            .get()
            .header("Content-Type", "application/octet-stream")
            .header("App", APP_ID)
            .header("App-Version", APK_VERSION)
            .header("Ranger-Id", reqId)
            .header("User-Agent", USER_AGENT)
            .build()
        val rawBody = runCatching {
            rangerSlbClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                res.body?.string()
            }
        }.getOrNull()?.trim().orEmpty()
        if (rawBody.isEmpty()) return null
        val plain = RangerCodec.decode(CLIENT_META_SALT, mode, rawBody, response = true) ?: return null
        return runCatching { JSONObject(plain) }.getOrNull()
    }

    private suspend fun resolveRangerLiveBackups(
        slb: JSONObject,
        addrs: List<JSONObject>,
        fallbackPlayCode: String,
        fallbackLicense: String,
        forceRefresh: Boolean = false
    ): List<BackupStreamUrl> {
        val cdnList = slb.optJSONArray("cdn_list") ?: return emptyList()
        val firstAddr = addrs.firstOrNull()
        val primaryPlayCode = firstAddr?.optString("playCode", "")?.trim().orEmpty().ifEmpty { fallbackPlayCode }
        val cacheKey = "$fallbackPlayCode|$primaryPlayCode"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            rangerLiveCache[cacheKey]?.takeIf { now - it.atMs < 45_000L }?.let { cached ->
                if (cached.value.isNotEmpty()) return cached.value
            }
        }

        data class RangerLiveTask(
            val addrs: List<String>,
            val cdnType: String,
            val authUrl: String,
            val playCode: String,
            val avFormat: String,
            val license: String
        )

        val tasks = mutableListOf<RangerLiveTask>()
        val seenTaskKeys = HashSet<String>()
        val targetAddrs = if (addrs.isNotEmpty()) addrs else listOf(JSONObject())

        for (addr in targetAddrs) {
            val addrPlayCode = addr.optString("playCode", "").trim().ifEmpty { fallbackPlayCode }
            val addrLicense = addr.optString("license", "").trim().ifEmpty { fallbackLicense }
            val addrTag = addr.optString("tag", "").trim()
            val addrCdnType = addr.optString("cdnType", "").trim()
            val addrAvFormat = addr.optString("AVFormat", "").trim()
            if (addrPlayCode.isEmpty() || addrLicense.isEmpty()) continue

            for (i in 0 until cdnList.length()) {
                val cdn = cdnList.optJSONObject(i) ?: continue
                if (cdn.optString("tag").trim() != "live") continue
                val cdnType = cdn.optString("cdn_type").trim()
                val matchesCdnType = when {
                    cdnType == "1" -> true
                    addrCdnType.isNotEmpty() && addrCdnType != "4" -> cdnType == addrCdnType
                    else -> false
                }
                if (!matchesCdnType) continue

                val urls = cdn.optJSONArray("url_list") ?: continue
                val hostCandidates = listOf(
                    cdn.optString("main_addr", "").trim(),
                    cdn.optString("spared_addr", "").trim()
                ).filter { it.isNotEmpty() }.distinct()
                if (hostCandidates.isEmpty()) continue

                for (j in 0 until urls.length()) {
                    val uObj = urls.optJSONObject(j) ?: continue
                    val entryTag = uObj.optString("tag", "").trim()
                    val tagMatches = when {
                        addrTag.isNotEmpty() -> entryTag == addrTag
                        else -> entryTag == "free" || j == 0
                    }
                    if (!tagMatches) continue
                    val authUrl = uObj.optString("url", "").trim()
                    if (authUrl.isEmpty()) continue
                    val dedup = "${hostCandidates.first()}|$cdnType|$authUrl|$addrPlayCode|$addrAvFormat"
                    if (seenTaskKeys.add(dedup)) {
                        tasks += RangerLiveTask(
                            addrs = hostCandidates,
                            cdnType = cdnType,
                            authUrl = authUrl,
                            playCode = addrPlayCode,
                            avFormat = addrAvFormat,
                            license = addrLicense
                        )
                    }
                }
            }
        }

        if (tasks.isEmpty()) return emptyList()

        val collected = mutableListOf<BackupStreamUrl>()
        val seenMediaUrls = HashSet<String>()
        for (task in tasks.take(4)) {
            currentCoroutineContext().ensureActive()
            val encodedAuth = RangerCodec.encode(CLIENT_META_SALT, RangerMode.LIVE, task.authUrl, response = false)
                ?: continue
            val sortedAddrs = task.addrs.sortedBy { if (DnsXResolver.isLiveServerPenalized(it)) 1 else 0 }
            var decodedJson: JSONObject? = null
            var usedReqId = ""
            for (addr in sortedAddrs) {
                currentCoroutineContext().ensureActive()
                val reqId = nextRangerId()
                val parsed = fetchRangerSlbJson(addr, RangerMode.LIVE, encodedAuth, reqId)
                if (parsed != null) {
                    decodedJson = parsed
                    usedReqId = reqId
                    break
                }
            }
            val servers = decodedJson?.optJSONArray("servers") ?: continue
            for (sIdx in 0 until servers.length()) {
                val rawMediaUrl = servers.optJSONObject(sIdx)?.optString("media_url", "")?.trim().orEmpty()
                if (!isValidNonLoopbackHttpUrl(rawMediaUrl)) continue
                val effectiveUrl = if (task.cdnType == "1") {
                    RangerCodec.rewriteSlbLiveMediaUrl(rawMediaUrl, task.playCode, task.avFormat)
                } else {
                    rawMediaUrl
                }
                if (effectiveUrl.isEmpty() || !isValidNonLoopbackHttpUrl(effectiveUrl)) continue
                if (!seenMediaUrls.add(effectiveUrl)) continue

                // Native BuildReq signs original media_url Uri::resource() before cdn_type=1 path rewrite.
                val origResource = RangerCodec.extractUriResource(rawMediaUrl)
                val momentMs = System.currentTimeMillis()
                val contentAuth = RangerCodec.rangerLiveContentAuth(origResource, instance = 0, momentMs = momentMs)
                if (contentAuth.isEmpty()) continue

                val mediaHost = effectiveUrl.toHttpUrlOrNull()?.host.orEmpty()
                if (mediaHost.isNotEmpty() && !DnsXResolver.isIpv4(mediaHost)) {
                    DnsXResolver.prewarmMediaHostAsync(mediaHost)
                }
                val streamHeaders = buildMap {
                    put("Content-Auth", contentAuth)
                    put("Content-License", task.license)
                    put("User-Agent", UA_CDN)
                    put("App", APP_ID)
                    put("App-Version", APK_VERSION)
                    if (usedReqId.isNotEmpty()) put("Ranger-Id", usedReqId)
                    put("Pragma", "akamai-x-cache-on")
                    put("X-Buffer", "0")
                }
                collected += BackupStreamUrl(url = effectiveUrl, headers = streamHeaders)
            }
        }
        val ordered = collected.withIndex()
            .sortedWith(
                compareBy<IndexedValue<BackupStreamUrl>> { (_, b) ->
                    when {
                        DnsXResolver.isLiveServerPenalized(b.url) -> 2
                        DnsXResolver.isLiveServerProven(b.url) -> 0
                        else -> 1
                    }
                }.thenBy { (_, b) ->
                    if (DnsXResolver.isLiveServerProven(b.url)) DnsXResolver.liveServerRttMs(b.url) else 0L
                }.thenBy { it.index }
            )
            .map { it.value }
        if (ordered.isNotEmpty()) {
            rangerLiveCache[cacheKey] = CachedValue(System.currentTimeMillis(), ordered)
        }
        return ordered
    }

    private suspend fun resolveRangerVodBackups(
        slb: JSONObject,
        mediaCode: String,
        license: String,
        forceRefresh: Boolean = false
    ): List<BackupStreamUrl> {
        if (mediaCode.isEmpty() || license.isEmpty()) return emptyList()
        val cacheKey = "$mediaCode|${license.hashCode()}"
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            rangerVodCache[cacheKey]?.takeIf { now - it.atMs < 60_000L }?.let { cached ->
                if (cached.value.isNotEmpty()) return cached.value
            }
        }

        val cdnList = slb.optJSONArray("cdn_list") ?: return emptyList()
        val licAppId = extractQueryParam(license, "app_id")
        val licTag = extractQueryParam(license, "tag")

        data class RangerVodTask(
            val addrs: List<String>,
            val authUrl: String
        )

        val tasks = mutableListOf<RangerVodTask>()
        val seenTaskKeys = HashSet<String>()
        for (i in 0 until cdnList.length()) {
            val cdn = cdnList.optJSONObject(i) ?: continue
            if (cdn.optString("tag").trim() != "vod") continue
            val cdnType = cdn.optString("cdn_type").trim()
            if (cdnType != "1") continue
            val urls = cdn.optJSONArray("url_list") ?: continue
            val hostCandidates = listOf(
                cdn.optString("main_addr", "").trim(),
                cdn.optString("spared_addr", "").trim()
            ).filter { it.isNotEmpty() }.distinct()
            if (hostCandidates.isEmpty()) continue

            for (j in 0 until urls.length()) {
                val uObj = urls.optJSONObject(j) ?: continue
                val authUrl = uObj.optString("url", "").trim()
                if (authUrl.isEmpty()) continue
                if (licAppId.isNotEmpty() || licTag.isNotEmpty()) {
                    val authAppId = extractQueryParam(authUrl, "app_id")
                    val authTag = extractQueryParam(authUrl, "tag")
                    if (licAppId.isNotEmpty() && authAppId.isNotEmpty() && authAppId != licAppId) continue
                    if (licTag.isNotEmpty() && authTag.isNotEmpty() && authTag != licTag) continue
                } else if (uObj.optString("tag", "").trim() != "free") {
                    continue
                }
                val dedup = "${hostCandidates.first()}|$authUrl"
                if (seenTaskKeys.add(dedup)) {
                    tasks += RangerVodTask(addrs = hostCandidates, authUrl = authUrl)
                }
            }
        }

        if (tasks.isEmpty()) return emptyList()

        val collected = mutableListOf<BackupStreamUrl>()
        val seenMediaUrls = HashSet<String>()
        for (task in tasks.take(3)) {
            currentCoroutineContext().ensureActive()
            val reqJson = JSONArray().put(
                JSONObject().apply {
                    put("auth", task.authUrl)
                    put("license", license)
                    put("media_code", mediaCode)
                }
            ).toString()
            val encodedAuth = RangerCodec.encode(CLIENT_META_SALT, RangerMode.VOD, reqJson, response = false)
                ?: continue
            val sortedAddrs = task.addrs.sortedBy {
                if (VodMediaCache.isVodCdnHostDegraded(preserveHttpOrDefaultHttps(it))) 1 else 0
            }
            var decodedJson: JSONObject? = null
            var usedReqId = ""
            for (addr in sortedAddrs) {
                currentCoroutineContext().ensureActive()
                val reqId = nextRangerId()
                val parsed = fetchRangerSlbJson(addr, RangerMode.VOD, encodedAuth, reqId)
                if (parsed != null) {
                    decodedJson = parsed
                    usedReqId = reqId
                    break
                }
            }
            val playInfos = decodedJson?.optJSONArray("play_infos") ?: continue
            for (pIdx in 0 until playInfos.length()) {
                val info = playInfos.optJSONObject(pIdx) ?: continue
                if (info.optString("media_code", "").trim() != mediaCode) continue
                if (info.optString("status_code", "").trim() != "200") continue
                val servers = info.optJSONArray("servers") ?: continue
                for (sIdx in 0 until servers.length()) {
                    val mediaUrl = servers.optJSONObject(sIdx)?.optString("media_url", "")?.trim().orEmpty()
                    if (!isValidNonLoopbackHttpUrl(mediaUrl)) continue
                    if (!seenMediaUrls.add(mediaUrl)) continue
                    val mediaHost = mediaUrl.toHttpUrlOrNull()?.host.orEmpty()
                    if (mediaHost.isNotEmpty() && !DnsXResolver.isIpv4(mediaHost)) {
                        DnsXResolver.prewarmMediaHostAsync(mediaHost)
                    }
                    val streamHeaders = buildMap {
                        put("Content-Auth", task.authUrl)
                        put("Content-License", license)
                        put("User-Agent", UA_CDN)
                        put("App", APP_ID)
                        put("App-Version", APK_VERSION)
                        if (usedReqId.isNotEmpty()) put("Ranger-Id", usedReqId)
                        put("Pragma", "akamai-x-cache-on")
                    }
                    collected += BackupStreamUrl(url = mediaUrl, headers = streamHeaders)
                }
            }
        }
        val ordered = collected.withIndex()
            .sortedBy { (idx, b) -> VodMediaCache.vodHostTier(b.url) * 1000 + idx }
            .map { it.value }
        if (ordered.isNotEmpty()) {
            rangerVodCache[cacheKey] = CachedValue(System.currentTimeMillis(), ordered)
        }
        return ordered
    }

    private fun collectVodTracks(episode: JSONObject): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        val totalList = episode.optJSONArray("totalMovieList") ?: return out
        for (i in 0 until totalList.length()) {
            val movieList = totalList.optJSONObject(i)?.optJSONArray("movieList") ?: continue
            for (j in 0 until movieList.length()) {
                val tr = movieList.optJSONObject(j) ?: continue
                if (tr.optString("contentId", "").isNotBlank()) out += tr
            }
        }
        return out
    }

    private fun trackHeight(tr: JSONObject): Int {
        for (key in listOf("videoHeight", "height", "pixelHeight")) {
            val v = tr.optInt(key, 0)
            if (v > 0) return v
        }
        val res = listOf(
            tr.optString("resolution"),
            tr.optString("videoResolution"),
            tr.optString("definition"),
            tr.optString("quality")
        ).filter { it.isNotBlank() }.joinToString(" ")
        return cu.mitvplus.raat.data.M3uAndCatalogParser.parseResolutionHeight(rawText = res)
    }

    private fun rankVodTracks(tracks: List<JSONObject>, preferredHeight: Int): List<JSONObject> {
        fun audioPenalty(tr: JSONObject): Int {
            val a = tr.optString("audioInfo").ifBlank {
                tr.optString("audio").ifBlank { tr.optString("language") }
            }.lowercase()
            if (a.isEmpty()) return 0
            if (a.contains(Regex("""latino|latam|419|am[eé]rica latina"""))) return 0
            if (a.contains(Regex("""^(es|spa|esp)\b|español|spanish"""))) {
                return if (a.contains(Regex("""españa|espana|castellano"""))) 400 else 50
            }
            if (a.contains(Regex("""^(en|eng|ing)\b|english|ingl[eé]s"""))) return 250
            if (a.contains(Regex("""^(pt|por|bra)\b|portugu[eé]s|brasil"""))) return 1500
            return 300
        }

        fun score(tr: JSONObject): Int {
            val h = trackHeight(tr)
            val enc = tr.optString("encodeFormat").lowercase().replace(Regex("[^a-z0-9]"), "")
            val fmt = tr.optString("videoFormat").lowercase()
            var s = when {
                enc.contains("h264") || enc.contains("avc") -> 0
                enc.contains("h265") || enc.contains("hevc") -> 80
                else -> 160
            }
            if (fmt != "mp4") s += 2000
            val target = if (preferredHeight > 0) preferredHeight else 720
            if (target in 1..900) {
                s += when {
                    h in 1..900 && kotlin.math.abs(h - target) <= 60 -> kotlin.math.abs(h - target)
                    h in 1..900 -> 600 + kotlin.math.abs(target - h)
                    h == 0 -> 2_500
                    h in 1000..1999 -> 4_500 + (h - target)
                    else -> 9_000
                }
            } else {
                s += when {
                    h in 1..1999 && kotlin.math.abs(h - target) <= 60 -> kotlin.math.abs(h - target)
                    h in 1..1999 && h <= target -> 600 + (target - h)
                    h == 0 -> 2_500
                    else -> 3_500 + kotlin.math.abs(h - target)
                }
            }
            return s + audioPenalty(tr)
        }

        return tracks.sortedBy { score(it) }
    }

    private fun parseSubtitleList(
        episode: JSONObject,
        playRoot: JSONObject? = null,
        track: JSONObject? = null,
        cdnBases: List<String> = emptyList()
    ): List<SubtitleTrackInfo> {
        val out = mutableListOf<SubtitleTrackInfo>()
        val candidateArrays = buildList {
            for (container in listOfNotNull(track, episode, playRoot)) {
                for (key in listOf("subtitleList", "subtitles", "subList", "subtitle")) {
                    container.optJSONArray(key)?.let { add(it) }
                }
            }
        }
        val primaryCdnBase = cdnBases.firstOrNull { it.isNotBlank() }?.trimEnd('/').orEmpty()

        fun resolveSubUrl(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            return when {
                clean.startsWith("http://", ignoreCase = true) ||
                    clean.startsWith("https://", ignoreCase = true) -> clean
                clean.startsWith("//") -> "https:$clean"
                primaryCdnBase.isNotEmpty() && clean.startsWith("/") -> "$primaryCdnBase$clean"
                primaryCdnBase.isNotEmpty() -> "$primaryCdnBase/$clean"
                else -> clean
            }
        }

        for (subs in candidateArrays) {
            for (i in 0 until subs.length()) {
                val s = subs.optJSONObject(i) ?: continue
                val fileArr = s.optJSONArray("file")
                val fileObj = fileArr?.optJSONObject(0) ?: s.optJSONObject("file")
                val fileString = if (fileObj == null && fileArr == null) {
                    s.optString("file", "").takeIf { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("[") }
                } else {
                    null
                }
                val rawUrl = listOf(
                    fileObj?.optString("url").orEmpty(),
                    fileObj?.optString("fileUrl").orEmpty(),
                    fileString.orEmpty(),
                    s.optString("url"),
                    s.optString("fileUrl"),
                    s.optString("subtitleUrl"),
                    s.optString("subUrl"),
                    s.optString("src"),
                    s.optString("path"),
                    s.optString("trackUrl")
                ).firstOrNull { it.isNotBlank() }.orEmpty()
                val url = resolveSubUrl(rawUrl)
                if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                    val rawLang = listOf(
                        s.optString("languageName"),
                        s.optString("language"),
                        s.optString("subLanguage"),
                        s.optString("lang"),
                        s.optString("languageCode"),
                        s.optString("langCode"),
                        s.optString("name"),
                        s.optString("label"),
                        s.optString("title")
                    ).firstOrNull { it.isNotBlank() }?.trim().orEmpty().ifEmpty { "Español" }
                    val rawFormat = listOf(
                        fileObj?.optString("fileType").orEmpty(),
                        s.optString("fileType"),
                        s.optString("format"),
                        s.optString("ext"),
                        url.substringBefore('?').substringBefore('#').substringAfterLast('.', "srt")
                    ).firstOrNull { it.isNotBlank() }?.trim().orEmpty().ifEmpty { "srt" }
                    out += SubtitleTrackInfo(
                        language = rawLang,
                        url = url,
                        format = rawFormat
                    )
                }
            }
        }
        return out.distinctBy { it.url }
    }

    private fun parseSimplePrograms(
        arr: JSONArray?,
        seasonNumber: Int,
        seriesId: String,
        seriesTitle: String = ""
    ): List<EpisodeItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<EpisodeItem>()
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val epId = c.optString("contentId", "").trim()
            if (epId.isEmpty()) continue
            val epNum = if (!c.isNull("seriesNumber")) c.optInt("seriesNumber", i + 1) else i + 1
            val pic = c.optString("picture").ifBlank {
                c.optString("pic").ifBlank {
                    c.optString("image").ifBlank {
                        c.optString("cover").ifBlank { c.optString("posterUrl") }
                    }
                }
            }.trim()
            val rawDesc = c.optString("description").ifBlank {
                c.optString("desc").ifBlank {
                    c.optString("synopsis").ifBlank { c.optString("introduce") }
                }
            }.trim()
            val desc = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(rawDesc, "")
            val cleanEpTitle = cu.mitvplus.raat.data.M3uAndCatalogParser.cleanEpisodeTitle(
                rawEpisodeTitle = c.optString("name", ""),
                seriesTitle = seriesTitle,
                episodeNumber = epNum
            )

            out += EpisodeItem(
                id = epId,
                seasonNumber = seasonNumber,
                episodeNumber = epNum,
                title = cleanEpTitle,
                durationMinutes = parseDurationMinutes(c.optString("duration", "")),
                streamUrl = "",
                synopsis = desc,
                thumbnailUrl = pic,
                seriesId = seriesId
            )
        }
        return out
    }

    private fun itemsFromTree(res: JSONObject, rootKey: String): List<MediaItem> {
        val out = mutableListOf<MediaItem>()

        if (rootKey == "featured") {
            for (bannerKey in listOf("bannerList", "headList", "topRecommendList")) {
                val bannerArr = res.optJSONArray(bannerKey) ?: continue
                for (i in 0 until bannerArr.length()) {
                    val entry = bannerArr.optJSONObject(i) ?: continue
                    val nestedAssets = entry.optJSONArray("assetList")
                    if (nestedAssets != null) {
                        for (j in 0 until nestedAssets.length()) {
                            val asset = nestedAssets.optJSONObject(j) ?: continue
                            itemFromAsset(asset, rootKey, "Destacados")?.let { out += it }
                        }
                    } else if (entry.has("contentId") || entry.has("name") || entry.has("title")) {
                        itemFromAsset(entry, rootKey, "Destacados")?.let { out += it }
                    }
                }
            }
        }

        val recommendList = res.optJSONArray("recommendList") ?: return out
        for (i in 0 until recommendList.length()) {
            val col = recommendList.optJSONObject(i) ?: continue
            val rawRowName = col.optString("name", "")
                .ifBlank { col.optString("title", "") }
                .ifBlank { col.optString("alias", "") }
                .trim()
            val rowName = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(
                rawRowName,
                "Destacados"
            )
            val assets = col.optJSONArray("assetList") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                itemFromAsset(asset, rootKey, rowName)?.let { out += it }
            }
        }
        return out
    }

    private fun itemFromAsset(asset: JSONObject, rootKey: String, rowName: String): MediaItem? {
        val id = asset.optString("contentId", "").trim()
        if (id.isEmpty()) return null
        val rawTitle = asset.optString("name").ifBlank { asset.optString("title") }.trim()
        if (rawTitle.isEmpty()) return null
        val title = cu.mitvplus.raat.data.M3uAndCatalogParser.cleanVodProgramTitle(rawTitle)
        val rawAlias = asset.optString("alias").ifBlank { asset.optString("originalName") }.trim()
        val rawTags = asset.optString("tags", "")
        if (cu.mitvplus.raat.data.M3uAndCatalogParser.isProhibitedAdultEntry(rowName, title, rawAlias, rawTags)) {
            return null
        }

        val rawProgType = asset.optString("programType", "").trim().lowercase()
        val isExplicitMovieType = rawProgType in setOf("movie", "movies", "film", "trailer")
        val isExplicitSeriesType = rawProgType in setOf(
            "teleplay", "series", "serie", "tvshow", "tvshows", "tv",
            "serial", "drama", "novela", "miniseries", "mini-series",
            "variety", "episode"
        )
        val volCount = asset.optInt("volumnCount", asset.optInt("volumeCount", 0))
        val updateCount = asset.optInt("updateCount", 0)
        val seasonCount = asset.optInt(
            "seasonCount",
            asset.optInt("totalSeason", asset.optInt("seasonNumber", 0))
        )
        val episodeCount = asset.optInt("episodeCount", asset.optInt("episodesCount", 0))
        val hasSameSeasonSeries = (asset.optJSONArray("sameSeasonSeriesList")?.length() ?: 0) > 0
        val simpleProgramsLen = asset.optJSONArray("simpleProgramList")?.length() ?: 0
        val hasSeriesParent = asset.optString("seriesId", "").isNotBlank() ||
            asset.optString("seriesContentId", "").isNotBlank()
        val hasTitleSeriesMarker = cu.mitvplus.raat.data.M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(rawTitle) ||
            cu.mitvplus.raat.data.M3uAndCatalogParser.hasExplicitSeasonOrEpisodeMarker(rawAlias)
        val isSeriesRoot = rootKey in setOf("series", "search_series")
        val isSeries = when {
            isExplicitSeriesType -> true
            hasSameSeasonSeries || seasonCount > 0 || episodeCount > 1 || volCount > 1 || simpleProgramsLen > 1 || hasSeriesParent -> true
            hasTitleSeriesMarker -> true
            !isExplicitMovieType && (volCount == 1 || updateCount > 0 || episodeCount == 1 || isSeriesRoot) -> true
            else -> false
        }

        val iconUrl = imageFromAsset(asset, "icon")
        val posterUrl = imageFromAsset(asset, "poster")
        val explicitLandscapeUrl = imageFromAsset(asset, "landscape")
        val stageUrl = imageFromAsset(asset, "stage")

        val primaryPoster = iconUrl.ifEmpty { posterUrl }
        val primaryLandscape = explicitLandscapeUrl.ifEmpty {
            if (iconUrl.isNotEmpty() && posterUrl.isNotEmpty() && !posterUrl.equals(iconUrl, ignoreCase = true)) {
                posterUrl
            } else {
                ""
            }
        }
        val primaryBackdrop = stageUrl.ifEmpty { primaryLandscape.ifEmpty { posterUrl.ifEmpty { iconUrl } } }

        val rawDateCandidates = listOf(
            asset.optString("releaseTime"),
            asset.optString("releaseDate"),
            asset.optString("releaseYear"),
            asset.optString("publishYear"),
            asset.optString("year"),
            asset.optString("premiered")
        )
        val parsedAssetYear = rawDateCandidates.firstNotNullOfOrNull { raw ->
            Regex("""(19\d{2}|20\d{2})""").find(raw.trim())?.value?.toIntOrNull()?.takeIf { it in 1900..2100 }
        }
        val year = parsedAssetYear
            ?: Regex("""(202[4-7])""").find(rowName)?.value?.toIntOrNull()
            ?: 0
        val releaseDateMs = listOf(
            asset.optString("releaseTime"),
            asset.optString("releaseDate"),
            asset.optString("premiered"),
            asset.optString("datePublished")
        ).firstNotNullOfOrNull { raw ->
            cu.mitvplus.raat.data.M3uAndCatalogParser.parseCatalogDateMs(raw).takeIf { it > 0L }
        } ?: 0L
        val catalogPublishedAtMs = listOf(
            asset.optString("publishTime"),
            asset.optString("onlineTime"),
            asset.optString("createTime"),
            asset.optString("updateTime"),
            asset.optString("addTime"),
            asset.optString("createdAt"),
            asset.optString("updatedAt")
        ).firstNotNullOfOrNull { raw ->
            cu.mitvplus.raat.data.M3uAndCatalogParser.parseCatalogDateMs(raw).takeIf { it > 0L }
        } ?: 0L

        val rating = asset.optString("score", "").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 7.5
        val durationMin = parseDurationMinutes(asset.optString("duration", ""))
        val genres = asset.optString("tags", "")
            .split(',')
            .map { cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(it, "") }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(if (isSeries) "Serie" else "Cine") }
        val director = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(
            asset.optString("director", ""),
            "Mi TV +"
        )
        val cast = asset.optString("actorDisplay").ifBlank { asset.optString("actors") }
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val synopsis = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(
            asset.optString("description").ifBlank { asset.optString("synopsis") },
            "Disponible en Mi TV +."
        )

        val hasKidsHint = genres.any { it.contains("infantil", true) || it.contains("kids", true) } ||
            rawTags.contains("infantil", true) ||
            rawTags.contains("kids", true) ||
            rowName.contains("infantil", true) ||
            rowName.contains("kids", true)
        val hasAnimeHint = genres.any { it.contains("anime", true) } ||
            rawTags.contains("anime", true) ||
            rowName.contains("anime", true)

        val hasNovelaHint = genres.any {
            it.contains("novela", true) ||
                it.contains("turqu", true) ||
                it.contains("dorama", true) ||
                it.contains("kdrama", true)
        } ||
            rowName.contains("novela", true) ||
            rowName.contains("turqu", true) ||
            rowName.contains("corean", true) ||
            rowName.contains("dorama", true) ||
            rawTags.contains("novela", true)

        val sections = mutableSetOf<HomeTab>()
        when (rootKey) {
            "featured" -> sections += HomeTab.FEATURED
            "movies" -> sections += if (isSeries) HomeTab.SERIES else HomeTab.MOVIES
            "series" -> {
                sections += HomeTab.SERIES
                if (hasNovelaHint) sections += HomeTab.NOVELAS
            }
            "anime" -> sections += HomeTab.ANIME
            "kids" -> sections += HomeTab.KIDS
            "free" -> {
                if (hasKidsHint) sections += HomeTab.KIDS
                if (hasAnimeHint) sections += HomeTab.ANIME
                sections += if (isSeries) HomeTab.SERIES else HomeTab.MOVIES
            }
            else -> {
                if (hasKidsHint) sections += HomeTab.KIDS
                if (hasAnimeHint) sections += HomeTab.ANIME
                if (isSeries && HomeTab.ANIME !in sections && HomeTab.KIDS !in sections) {
                    sections += HomeTab.SERIES
                }
                if (!isSeries && HomeTab.MOVIES !in sections && HomeTab.ANIME !in sections && HomeTab.KIDS !in sections) {
                    sections += HomeTab.MOVIES
                }
                if (hasNovelaHint) {
                    sections += HomeTab.NOVELAS
                }
            }
        }

        val kind = when {
            HomeTab.ANIME in sections -> MediaKind.ANIME
            HomeTab.KIDS in sections -> MediaKind.KIDS
            HomeTab.NOVELAS in sections && rootKey !in setOf("featured", "series") -> MediaKind.NOVELA
            isSeries -> MediaKind.SERIES
            else -> MediaKind.MOVIE
        }

        val alias = asset.optString("alias").ifBlank { asset.optString("originalName") }.trim()
        val cleanRailName = cu.mitvplus.raat.data.M3uAndCatalogParser.sanitizeProviderText(rowName, "Catálogo")
        val country = parseCountryFromAsset(asset, cleanRailName, genres)

        return cu.mitvplus.raat.data.M3uAndCatalogParser.ensureConsistentMediaClassification(
            MediaItem(
                id = id,
                title = title,
                year = year,
                rating = rating,
                durationMinutes = durationMin,
                kind = kind,
                sections = sections,
                railName = cleanRailName,
                genres = genres,
                director = director,
                cast = cast,
                synopsis = synopsis,
                posterUrl = primaryPoster,
                backdropUrl = primaryBackdrop,
                streamUrl = "",
                is2026Release = year >= 2026 || rowName.contains("2026"),
                portalType = if (isSeries) "teleplay" else "movie",
                isPortal = true,
                isMovieZone = false,
                alias = alias,
                country = country,
                railNames = listOf(cleanRailName),
                landscapeUrl = primaryLandscape,
                releaseDateMs = releaseDateMs,
                catalogPublishedAtMs = catalogPublishedAtMs
            )
        )
    }

    private fun parseCountryFromAsset(asset: JSONObject, rowName: String, genres: List<String>): String {
        val candidateKeys = listOf(
            "area", "areaName", "country", "countryName", "originCountry",
            "originalCountry", "produceArea", "region", "countries", "areaList", "countryList"
        )
        for (key in candidateKeys) {
            val arr = asset.optJSONArray(key)
            if (arr != null) {
                val collected = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val elem = arr.opt(i)
                    val text = when (elem) {
                        is JSONObject -> listOf(
                            elem.optString("name"),
                            elem.optString("title"),
                            elem.optString("areaName"),
                            elem.optString("countryName")
                        ).firstOrNull { it.isNotBlank() }.orEmpty()
                        else -> elem?.toString().orEmpty()
                    }.trim()
                    if (text.isNotEmpty() && !text.equals("null", true)) {
                        collected += text
                    }
                }
                if (collected.isNotEmpty()) {
                    val normalized = cu.mitvplus.raat.data.M3uAndCatalogParser.normalizeCountryName(
                        collected.joinToString(", ")
                    )
                    if (normalized.isNotEmpty()) return normalized
                }
            }
            val rawStr = asset.optString(key, "").trim()
            if (rawStr.isNotEmpty() && !rawStr.equals("null", true)) {
                val normalized = cu.mitvplus.raat.data.M3uAndCatalogParser.normalizeCountryName(rawStr)
                if (normalized.isNotEmpty()) return normalized
            }
        }
        return cu.mitvplus.raat.data.M3uAndCatalogParser.inferCountryFromHint(rowName, genres)
    }

    private fun imageFromAsset(asset: JSONObject, targetType: String): String {
        fun normalizePortalImage(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            PosterRescueResolver.recordActiveMagisImageOriginFromUrl(clean)
            return PosterRescueResolver.rewriteToActiveMagisOrigin(clean) ?: clean
        }

        val posters = asset.optJSONArray("posterList")
        if (posters != null) {
            for (i in 0 until posters.length()) {
                val p = posters.optJSONObject(i) ?: continue
                if (p.optString("fileType") == targetType) {
                    val u = normalizePortalImage(p.optString("fileUrl", ""))
                    if (u.isNotEmpty()) return u
                }
            }
        }
        val fallback = when (targetType) {
            "icon" -> asset.optString("iconUrl").ifBlank {
                asset.optString("icon").ifBlank {
                    asset.optString("coverUrl").ifBlank {
                        asset.optString("posterUrl").ifBlank { asset.optString("imageUrl") }
                    }
                }
            }
            "poster" -> asset.optString("posterUrl").ifBlank {
                asset.optString("poster").ifBlank {
                    asset.optString("coverUrl").ifBlank { asset.optString("iconUrl") }
                }
            }
            "stage" -> asset.optString("backdropUrl").ifBlank {
                asset.optString("backdrop").ifBlank {
                    asset.optString("landscapeUrl").ifBlank { asset.optString("bannerImage") }
                }
            }
            "landscape" -> asset.optString("landscapeUrl").ifBlank {
                asset.optString("landscape").ifBlank { asset.optString("bannerImage") }
            }
            else -> ""
        }
        return normalizePortalImage(fallback)
    }

    internal fun parseDurationMinutes(raw: String): Int {
        val clean = raw.trim()
        if (clean.isEmpty()) return 95
        val hms = Regex("""^(\d{1,2}):(\d{2}):(\d{2})$""").find(clean)
        if (hms != null) {
            val h = hms.groupValues[1].toIntOrNull() ?: 0
            val m = hms.groupValues[2].toIntOrNull() ?: 0
            return (h * 60 + m).coerceAtLeast(1)
        }
        val num = Regex("""(\d+)""").find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return when {
            num == null -> 95
            num >= 60_000 -> (num / 60_000).coerceAtLeast(1)
            num > 1000 -> (num / 60).coerceAtLeast(1)
            else -> num.coerceAtLeast(1)
        }
    }
}

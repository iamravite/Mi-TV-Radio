package cu.mitvplus.raat.data.portal

import android.content.Context
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
import cu.mitvplus.raat.data.model.SubtitleTrackInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Exact Kotlin port of XuperSwitch 0.14.1's Live TV & VOD Ranger subsystem (`source/service.cpp`):
 * - Uses XuperSwitch config (`apk_version = "43404"`, `manifest_version = "43500"`,
 *   `app_id = "com.android.msandroid"`, `portal_hosts = [fuxok.nguvmqhpk.com, mptec.dhkrxuzcy.com]`).
 * - Maintains an isolated session (`xuper_switch_device_state.json`) with atomic writes.
 * - Resolves live channels via `v4/startPlayLive` -> `v15/getSlbInfo` -> `/slb/v9/live`
 *   and VOD via `v10/startPlayVOD` -> `v15/getSlbInfo` -> `/slb/v11/vod`, prioritizing `cdn_type == "1"`.
 */
class XuperSwitchLiveClient(
    private val context: Context? = null,
    baseHttpClient: OkHttpClient = DnsXResolver.portalOkHttpClient(),
    private val legacySlbProvider: (suspend (forceRefresh: Boolean) -> LegacySlbSnapshot?)? = null,
    private val legacyLiveAddressesProvider: (suspend (channelCode: String) -> JSONArray?)? = null
) {
    data class LegacySlbSnapshot(
        val metadata: JSONObject,
        val userId: String,
        val apkVersion: String
    )

    class LivePortalException(val portalCode: String, message: String) : Exception(message)

    data class LiveChannelsPage(
        val channels: List<LiveChannel>,
        val rawCount: Int,
        val totalCount: Int,
        val hasMore: Boolean
    )

    private data class ServiceSession(
        val portalHosts: List<String>,
        val keyBase64: String,
        val appId: String,
        val apkVersion: String,
        val language: String,
        val loginType: String,
        val passwordSalt: String,
        val deviceId: String,
        val installationSerial: String,
        val common: JSONObject,
        val identity: JSONObject,
        val portalCode: String,
        val liveCategoryIds: MutableList<Int> = mutableListOf(),
        val channelsByColumn: LinkedHashMap<Int, List<LiveChannel>> = LinkedHashMap()
    )

    private data class DeviceState(
        val sn: String,
        val openCount: Int,
        val deviceId: String,
        val installationSerial: String
    )

    private data class SourceResult(
        val ok: Boolean = false,
        val source: String = "",
        val headers: Map<String, String> = emptyMap(),
        val backups: List<BackupStreamUrl> = emptyList(),
        val status: String = "",
        val mimeType: String? = null,
        val cdnType: String = ""
    )

    companion object {
        private const val DEVICE_STATE_FILE = "xuper_switch_device_state.json"
        private const val MAX_CATEGORIES = 1000
        private const val MAX_CHANNELS_PER_CATEGORY = 3000
        private const val MAX_CACHED_CHANNELS = 12000
        private const val MAX_CACHED_CATEGORIES = 64
        private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
        private const val MAX_OPEN_COUNT = 2147483646
        private const val SLB_TTL_MS = 300_000L
        private const val PLAY_TTL_MS = 60_000L
        private const val GEO_BLOCKED = "portal100024"
        private const val OUTDATED_VERSION = "portal200001"
        private const val JSON_MEDIA_TYPE = "application/json;charset=utf-8"

        private fun formatMacFromBytes(bytes: ByteArray): String {
            bytes[0] = ((bytes[0].toInt() and 0xFE) or 0x02).toByte()
            return bytes.joinToString(":") { b -> String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF) }
        }

        private fun hexBytes(bytes: ByteArray): String =
            bytes.joinToString("") { b -> String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF) }

        internal fun safeStatusCode(raw: String): String {
            val clipped = raw.take(80)
            val sb = StringBuilder(clipped.length)
            for (c in clipped) {
                sb.append(if (c.code < 32 || c.code == 127) ' ' else c)
            }
            return sb.toString()
        }

        internal fun cleanTitle(item: JSONObject): String {
            var result = item.optString("name", "").ifBlank {
                item.optString("alias", "Sin nombre")
            }
            val sb = StringBuilder(result.length)
            for (c in result) {
                sb.append(if (c.code < 32 || c.code == 127) ' ' else c)
            }
            result = sb.toString().trim()
            if (result.length > 100) result = result.take(100)
            return result.ifEmpty { "Sin nombre" }
        }

        internal fun isProtectedItem(item: JSONObject): Boolean {
            for (key in listOf("restricted", "isLock")) {
                if (!item.has(key) || item.isNull(key)) continue
                val v = item.opt(key)
                if (v is Boolean && v) return true
                if (v?.toString()?.trim() == "1") return true
            }
            return false
        }

        internal fun parseColumnId(item: JSONObject): Int {
            val value = item.optString("id", "").ifBlank {
                item.optString("columnId", "")
            }.trim()
            if (value.isEmpty() || value.length > 10 || value.any { it !in '0'..'9' }) return -1
            val parsed = value.toLongOrNull() ?: return -1
            return if (parsed in 0L..Int.MAX_VALUE.toLong()) parsed.toInt() else -1
        }

        internal fun extractArtworkUrl(item: JSONObject): String {
            for (k in listOf("showIconUrl", "posterUrl", "showPosterUrl")) {
                val u = item.optString(k, "").trim()
                if (XuperRangerCodec.isValidSource(u) &&
                    (u.startsWith("http://") || u.startsWith("https://"))
                ) {
                    return u
                }
            }
            val list = item.optJSONArray("posterList")
            if (list != null) {
                for (i in 0 until list.length()) {
                    val poster = list.optJSONObject(i) ?: continue
                    val u = poster.optString("fileUrl", "").trim()
                    if (XuperRangerCodec.isValidSource(u) &&
                        (u.startsWith("http://") || u.startsWith("https://"))
                    ) {
                        return u
                    }
                }
            }
            return ""
        }

        internal fun queryValue(input: String, key: String): String {
            val qIdx = input.indexOf('?')
            var start = if (qIdx < 0) 0 else qIdx + 1
            while (start < input.length) {
                val end = input.indexOf('&', start)
                val equals = input.indexOf('=', start)
                val effectiveEnd = if (end < 0) input.length else end
                if (equals in start until effectiveEnd && input.substring(start, equals) == key) {
                    return input.substring(equals + 1, effectiveEnd)
                }
                if (end < 0) break
                start = end + 1
            }
            return ""
        }

        private fun jsonText(obj: JSONObject?, key: String, fallback: String = ""): String {
            if (obj == null || !obj.has(key) || obj.isNull(key)) return fallback
            val value = obj.opt(key) ?: return fallback
            return when (value) {
                is String -> value
                is Number -> value.toString()
                is Boolean -> fallback
                else -> fallback
            }
        }
    }

    private val random = SecureRandom()
    private val sessionMutex = Mutex()
    private val cacheLock = Any()

    // Dedicated OkHttp clients matching XuperSwitch curl settings:
    // - No redirects on portal POST or SLB GET (prevents forwarding encrypted auth tokens)
    // - HTTP/1.1 enforced for Ranger RequestSLB GET
    private val portalHttpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val slbHttpClient: OkHttpClient = baseHttpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    // Short-timeout client for probing non-CDN1 direct live edge URLs when /slb/v9/live returns 404.
    private val directProbeHttpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var session: ServiceSession? = null

    @Volatile
    private var cachedCategories: List<LiveCategoryInfo>? = null

    private data class CachedEntry<T>(val atMs: Long, val value: T)

    @Volatile
    private var lastStatus: String = ""

    @Volatile
    private var slbCache: CachedEntry<JSONObject>? = null

    private val slbMutex = Mutex()
    private val vodPlayCache = ConcurrentHashMap<String, CachedEntry<JSONObject>>()

    private var inMemoryDeviceState: DeviceState? = null

    // ─────────────────────────────────────────────────────────────────────────────
    // Atomic device_state.json persistence (.tmp -> .bak -> rename)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun readJsonFileWithBackup(file: File): JSONObject? {
        val candidates = listOf(file, File(file.parentFile, "${file.name}.bak"))
        for (candidate in candidates) {
            if (!candidate.exists() || !candidate.isFile) continue
            val parsed = runCatching {
                val raw = candidate.readText(Charsets.UTF_8)
                if (raw.isBlank()) null else JSONObject(raw)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun writeJsonFileAtomic(file: File, payload: JSONObject): Boolean {
        val dir = file.parentFile ?: return false
        if (!dir.exists() && !dir.mkdirs()) return false
        val tmp = File(dir, "${file.name}.tmp")
        val bak = File(dir, "${file.name}.bak")
        return runCatching {
            tmp.writeText(payload.toString(2), Charsets.UTF_8)
            if (file.exists()) {
                if (bak.exists()) bak.delete()
                if (!file.renameTo(bak)) {
                    runCatching { file.copyTo(bak, overwrite = true) }
                    file.delete()
                }
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            true
        }.getOrElse {
            runCatching { if (tmp.exists()) tmp.delete() }
            false
        }
    }

    private fun loadOrCreateDeviceState(): DeviceState {
        inMemoryDeviceState?.let { return it }
        val file = context?.filesDir?.let { File(it, DEVICE_STATE_FILE) }
        val saved = file?.let(::readJsonFileWithBackup)
        val savedSn = saved?.optString("sn", "").orEmpty().trim()
        val savedOpenCount = saved?.optInt("open_count", 0)?.coerceIn(0, MAX_OPEN_COUNT) ?: 0
        val savedDeviceId = saved?.optString("device_id", "").orEmpty().trim().ifEmpty {
            val macBytes = ByteArray(6)
            random.nextBytes(macBytes)
            formatMacFromBytes(macBytes)
        }
        val savedSerial = saved?.optString("installation_serial", "").orEmpty().trim().ifEmpty {
            val serialBytes = ByteArray(16)
            random.nextBytes(serialBytes)
            hexBytes(serialBytes)
        }
        return DeviceState(
            sn = savedSn,
            openCount = savedOpenCount,
            deviceId = savedDeviceId,
            installationSerial = savedSerial
        ).also { inMemoryDeviceState = it }
    }

    private fun saveDeviceState(state: DeviceState) {
        inMemoryDeviceState = state
        val file = context?.filesDir?.let { File(it, DEVICE_STATE_FILE) } ?: return
        val json = JSONObject().apply {
            put("sn", state.sn)
            put("open_count", state.openCount)
            put("device_id", state.deviceId)
            put("installation_serial", state.installationSerial)
        }
        writeJsonFileAtomic(file, json)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // HTTP Transport (exact port of service.cpp request() & api_post())
    // ─────────────────────────────────────────────────────────────────────────────

    private fun executeRequest(
        url: String,
        postBody: String? = null,
        rangerId: String = "",
        appVersion: String = XuperRangerCodec.APK_VERSION
    ): Result<String> {
        val isResolver = postBody == null && rangerId.isNotEmpty()
        if (!XuperRangerCodec.isValidSource(url) ||
            (!url.startsWith("https://") && !(isResolver && url.startsWith("http://")))
        ) {
            return Result.failure(LivePortalException("invalid_url", "El adaptador requiere HTTPS válido."))
        }

        val builder = Request.Builder().url(url)
        if (postBody != null) {
            builder.post(postBody.toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
            builder.header("Content-Type", JSON_MEDIA_TYPE)
            if (XuperRangerCodec.isValidHeaderValue(XuperRangerCodec.APP_ID)) {
                builder.header("apk", XuperRangerCodec.APP_ID)
            }
            if (XuperRangerCodec.isValidHeaderValue(appVersion)) {
                builder.header("apkVer", appVersion)
            }
            builder.header("spkgVer", XuperRangerCodec.SPKG_VER)
        } else {
            builder.get()
            if (rangerId.isNotEmpty()) {
                // Native Ranger RequestSLB sets Content-Type even on GET with no body.
                builder.header("Content-Type", "application/octet-stream")
                if (XuperRangerCodec.isValidHeaderValue(XuperRangerCodec.APP_ID)) {
                    builder.header("App", XuperRangerCodec.APP_ID)
                }
                if (XuperRangerCodec.isValidHeaderValue(appVersion)) {
                    builder.header("App-Version", appVersion)
                }
                if (XuperRangerCodec.isValidHeaderValue(rangerId)) {
                    builder.header("Ranger-Id", rangerId)
                }
            }
        }

        val targetClient = if (isResolver) slbHttpClient else portalHttpClient
        return try {
            targetClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(
                        LivePortalException("http_${resp.code}", "Servidor respondió HTTP ${resp.code}")
                    )
                }
                val body = resp.body ?: return Result.success("")
                val bytes = body.source().use { src ->
                    val limited = src.buffer
                    src.request((MAX_RESPONSE_BYTES + 1).toLong())
                    if (limited.size > MAX_RESPONSE_BYTES.toLong()) {
                        return Result.failure(LivePortalException("too_large", "Respuesta demasiado grande."))
                    }
                    src.readByteArray()
                }
                Result.success(String(bytes, Charsets.UTF_8))
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            Result.failure(LivePortalException("network", "Conexión fallida con el servicio de TV."))
        }
    }

    private fun apiPost(
        portalHosts: List<String>,
        keyBase64: String,
        common: JSONObject,
        route: String,
        payload: JSONObject
    ): JSONObject {
        val merged = JSONObject(payload.toString())
        val keys = common.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            merged.put(k, common.get(k))
        }
        val encoded = XuperRangerCodec.encodeRequest(merged.toString(), keyBase64)
            ?: throw LivePortalException("encode", "No se pudo preparar la solicitud.")

        var lastFailure: LivePortalException? = null
        var body: String? = null
        // Retry at most 2 hosts, and only on transport/HTTP failure (service.cpp line 33128).
        for (hostRaw in portalHosts.take(2)) {
            var base = hostRaw.trim().trimEnd('/')
            if (base.isEmpty()) continue
            if (!base.startsWith("https://")) base = "https://$base"
            val result = executeRequest(url = "$base$route", postBody = encoded)
            if (result.isSuccess) {
                body = result.getOrNull()
                break
            }
            lastFailure = result.exceptionOrNull() as? LivePortalException
                ?: LivePortalException("network", "No hay servidores válidos configurados.")
        }
        val rawBody = body ?: throw (lastFailure ?: LivePortalException("network", "Sin servidor configurado."))

        val response = runCatching { JSONObject(rawBody) }.getOrNull()
            ?: throw LivePortalException("parse", "Respuesta del servicio no reconocida.")

        val code = jsonText(response, "returnCode", "desconocido")
        if (code != "0") {
            val msg = when (code) {
                GEO_BLOCKED -> "Restricción regional del servicio (portal100024)."
                OUTDATED_VERSION -> "El servicio indica versión fuera de servicio (portal200001)."
                else -> "Servicio: rechazo ${safeStatusCode(code)}"
            }
            throw LivePortalException(code, msg)
        }

        if (!response.has("data") || response.isNull("data")) {
            throw LivePortalException("empty", "Respuesta sin data.")
        }
        val dataObj = when (val dataRaw = response.opt("data")) {
            is String -> {
                val plain = XuperRangerCodec.decodeResponseData(dataRaw, keyBase64)
                    ?: throw LivePortalException("decode", "No se pudo decodificar data.")
                runCatching { JSONObject(plain) }.getOrNull()
                    ?: throw LivePortalException("parse", "Datos de respuesta no reconocidos.")
            }
            is JSONObject -> dataRaw
            else -> throw LivePortalException("parse", "Datos de respuesta no reconocidos.")
        }
        return dataObj
    }

    private fun identityPayload(s: ServiceSession): JSONObject = JSONObject().apply {
        put("userId", jsonText(s.identity, "userId"))
        put("userToken", jsonText(s.identity, "userToken"))
        put("portalCode", s.portalCode)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Bootstrap (exact port of service.cpp service_bootstrap())
    // ─────────────────────────────────────────────────────────────────────────────

    private fun buildCommon(deviceId: String, sn: String): JSONObject = JSONObject().apply {
        put("loginType", XuperRangerCodec.LOGIN_TYPE)
        put("appLanguage", XuperRangerCodec.LANGUAGE)
        put("apkVersion", XuperRangerCodec.APK_VERSION)
        put("sysVersion", "Horizon")
        put("appId", XuperRangerCodec.APP_ID)
        put("hardwareInfo", "Tegra X1")
        put("model", "Nintendo Switch")
        put("product", XuperRangerCodec.SPKG_VER)
        put("cpu", "arm64-v8a")
        put("B29", "")
        put("reserve1", deviceId)
        put("portalCode", "")
        put("deviceToken", "")
        put("sn", sn)
        put("drmId", "")
        put("sdkVer", 0)
    }

    private fun bootstrapLocked(forceNew: Boolean = false): ServiceSession {
        if (!forceNew) {
            session?.let { return it }
        }
        val state = loadOrCreateDeviceState()
        val nextOpenCount = min(state.openCount, MAX_OPEN_COUNT) + 1
        val common = buildCommon(deviceId = state.deviceId, sn = if (forceNew) "" else state.sn)

        val device = JSONObject().apply {
            put("androidId", "")
            put("wifiMac", state.deviceId)
            put("etheMac", "")
            put("serialNumber", state.installationSerial)
            put("diskInfo", "")
            put("ramSize", "")
            put("romSize", "")
            put("gatewayMac", "")
            put("cpuId", "")
            put("display", "Horizon")
            put("brand", "Nintendo")
            put("verId", "Horizon")
            put("cpuAbi", "arm64-v8a")
            put("hardware", "Tegra X1")
            put("manufacturer", "Nintendo")
            put("fingerprint", "")
            put("host", "")
            put("device", "Nintendo Switch")
            put("board", "nx")
            put("tags", "homebrew")
        }

        val tokenData = apiPost(
            portalHosts = XuperRangerCodec.PORTAL_HOSTS,
            keyBase64 = XuperRangerCodec.KEY_BASE64,
            common = common,
            route = "/api/portalCore/v3/snToken",
            payload = device
        )
        val snToken = jsonText(tokenData, "snToken")
        val existing = jsonText(tokenData, "isNew") == "1"
        var serial = if (existing) jsonText(tokenData, "sn") else ""
        if (serial.isEmpty()) {
            serial = XuperRangerCodec.deriveDeviceSerial(snToken, XuperRangerCodec.PASSWORD_SALT)
        }
        if (serial.isEmpty()) {
            throw LivePortalException("sn", "El servicio no entregó identidad del dispositivo.")
        }

        saveDeviceState(state.copy(sn = serial, openCount = nextOpenCount))
        common.put("sn", serial)

        val activation = JSONObject().apply {
            put("snToken", if (existing) "" else snToken)
            put("authVersion", "")
            put("authCode", "")
            put("preCode", JSONObject.NULL)
            put("macAddr", state.deviceId)
            put("reserve1", state.deviceId)
            put("openNum", nextOpenCount)
            put("channel", "default")
            put("matadata", "")
            put("signdata", "")
        }

        val identity = apiPost(
            portalHosts = XuperRangerCodec.PORTAL_HOSTS,
            keyBase64 = XuperRangerCodec.KEY_BASE64,
            common = common,
            route = "/api/portalCore/v8/active",
            payload = activation
        )

        val userId = jsonText(identity, "userId")
        val userToken = jsonText(identity, "userToken")
        val portals = identity.optJSONArray("portalCodeList")
        val portalCode = if (portals != null && portals.length() > 0) {
            jsonText(portals.optJSONObject(0), "portalCode")
        } else {
            ""
        }
        if (userId.isEmpty() || userToken.isEmpty() || portalCode.isEmpty()) {
            throw LivePortalException(
                "activation",
                "Activación sin sesión completa. No se recibieron permisos del servicio."
            )
        }
        common.put("portalCode", portalCode)

        val created = ServiceSession(
            portalHosts = XuperRangerCodec.PORTAL_HOSTS,
            keyBase64 = XuperRangerCodec.KEY_BASE64,
            appId = XuperRangerCodec.APP_ID,
            apkVersion = XuperRangerCodec.APK_VERSION,
            language = XuperRangerCodec.LANGUAGE,
            loginType = XuperRangerCodec.LOGIN_TYPE,
            passwordSalt = XuperRangerCodec.PASSWORD_SALT,
            deviceId = state.deviceId,
            installationSerial = state.installationSerial,
            common = common,
            identity = identity,
            portalCode = portalCode
        )
        session = created
        lastStatus = ""
        return created
    }

    suspend fun ensureSession(forceNew: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            runCatching {
                bootstrapLocked(forceNew = forceNew)
                true
            }.onFailure { err ->
                if (err is CancellationException) throw err
                lastStatus = err.message.orEmpty()
            }.getOrDefault(false)
        }
    }

    fun resetSession() {
        session = null
        cachedCategories = null
        slbCache = null
        vodPlayCache.clear()
        lastStatus = ""
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Live Categories (exact port of service.cpp service_root() Live branch)
    // ─────────────────────────────────────────────────────────────────────────────

    suspend fun getLiveCategories(forceRefresh: Boolean = false): Result<List<LiveCategoryInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!forceRefresh) {
                    cachedCategories?.takeIf { it.isNotEmpty() }?.let { return@runCatching it }
                }
                val s = sessionMutex.withLock { bootstrapLocked(forceNew = false) }
                val payload = identityPayload(s).apply {
                    put("columnId", JSONObject.NULL)
                    put("specialFlag", JSONObject.NULL)
                    put("pageNum", 1)
                    put("pageSize", 1000)
                    put("numDisplay", JSONObject.NULL)
                    put("isAv1", "0")
                }
                val root = apiPost(
                    portalHosts = s.portalHosts,
                    keyBase64 = s.keyBase64,
                    common = s.common,
                    route = "/api/portalCore/v3/getColumnContents",
                    payload = payload
                )
                val rootChildren = root.optJSONArray("childColumnList")
                    ?: throw LivePortalException("catalog", "Catálogo: respuesta sin categorías reconocidas.")

                val liveCode = "${s.portalCode}_live"
                var liveId = -1
                for (i in 0 until rootChildren.length()) {
                    val item = rootChildren.optJSONObject(i) ?: continue
                    if (jsonText(item, "code") == liveCode && !isProtectedItem(item)) {
                        liveId = parseColumnId(item)
                        break
                    }
                }
                if (liveId < 0) {
                    throw LivePortalException("no_live", "Activación aceptada; no hay sección TV accesible.")
                }

                val livePayload = identityPayload(s).apply {
                    put("columnId", liveId)
                    put("specialFlag", "0")
                    put("pageNum", 1)
                    put("pageSize", 1000)
                    put("numDisplay", JSONObject.NULL)
                    put("isAv1", "0")
                }
                val categoriesResp = apiPost(
                    portalHosts = s.portalHosts,
                    keyBase64 = s.keyBase64,
                    common = s.common,
                    route = "/api/portalCore/v3/getColumnContents",
                    payload = livePayload
                )
                val children = categoriesResp.optJSONArray("childColumnList")
                    ?: throw LivePortalException("tv_categories", "TV: respuesta sin categorías reconocidas.")

                val out = mutableListOf<LiveCategoryInfo>()
                val liveIds = mutableListOf<Int>()
                for (i in 0 until children.length()) {
                    val item = children.optJSONObject(i) ?: continue
                    val id = parseColumnId(item)
                    if (id < 0 || isProtectedItem(item)) continue
                    if (out.size >= MAX_CATEGORIES) break
                    val rawTitle = cleanTitle(item)
                    if (M3uAndCatalogParser.isProhibitedAdultText(rawTitle)) continue
                    val title = if (rawTitle.equals("ChannelList", ignoreCase = true) ||
                        rawTitle.equals("channel list", ignoreCase = true) ||
                        rawTitle.equals("channel_list", ignoreCase = true)
                    ) {
                        "Todos"
                    } else {
                        rawTitle
                    }
                    liveIds += id
                    out += LiveCategoryInfo(
                        id = id.toString(),
                        name = title,
                        code = jsonText(item, "code"),
                        isDirectvEspn = false,
                        isAddon = false
                    )
                }
                synchronized(cacheLock) {
                    s.liveCategoryIds.clear()
                    s.liveCategoryIds.addAll(liveIds)
                }
                // Preserve user's custom M3U playlists entry at the bottom of the TV sidebar
                out += LiveCategoryInfo(id = "addons", name = "Addons M3U", isAddon = true)
                if (out.size > 1) {
                    cachedCategories = out
                }
                out
            }.also {
                if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
            }
        }

    // ─────────────────────────────────────────────────────────────────────────────
    // Live Channels (exact port of service.cpp service_channels())
    // ─────────────────────────────────────────────────────────────────────────────

    suspend fun getLiveChannelsPage(
        columnId: String,
        categoryLabel: String = "TV",
        pageNum: Int = 1,
        pageSize: Int = MAX_CHANNELS_PER_CATEGORY
    ): Result<LiveChannelsPage> = withContext(Dispatchers.IO) {
        runCatching {
            val colIdInt = columnId.trim().toIntOrNull()
            require(colIdInt != null && colIdInt >= 0) { "Categoría sin sesión válida." }
            val s = sessionMutex.withLock { bootstrapLocked(forceNew = false) }
            val clampedPage = pageNum.coerceAtLeast(1)
            val clampedSize = pageSize.coerceIn(1, MAX_CHANNELS_PER_CATEGORY)

            if (clampedPage == 1 && clampedSize >= MAX_CHANNELS_PER_CATEGORY) {
                synchronized(cacheLock) {
                    s.channelsByColumn[colIdInt]?.let { cached ->
                        return@runCatching LiveChannelsPage(
                            channels = cached,
                            rawCount = cached.size,
                            totalCount = cached.size,
                            hasMore = false
                        )
                    }
                }
            }

            val payload = identityPayload(s).apply {
                put("columnId", colIdInt)
                put("dataVersion", "")
                put("pageSize", clampedSize)
                put("pageNum", clampedPage)
                put("expireTimeStr", "")
            }
            val data = apiPost(
                portalHosts = s.portalHosts,
                keyBase64 = s.keyBase64,
                common = s.common,
                route = "/api/portalCore/v6/getLiveData",
                payload = payload
            )
            val channelsArr = data.optJSONArray("channelList")
                ?: throw LivePortalException("tv_channels", "TV: respuesta sin canales reconocidos.")

            val rawCount = channelsArr.length()
            val totalCount = data.optInt("totalCount", data.optInt("total", -1))
            val out = mutableListOf<LiveChannel>()
            for (i in 0 until channelsArr.length()) {
                val item = channelsArr.optJSONObject(i) ?: continue
                val code = jsonText(item, "channelCode").trim()
                if (code.isEmpty() || code.length > 512 || isProtectedItem(item)) continue
                val title = cleanTitle(item)
                if (M3uAndCatalogParser.isProhibitedAdultEntry(title, categoryLabel)) continue
                if (out.size >= MAX_CHANNELS_PER_CATEGORY) break
                val logo = extractArtworkUrl(item)
                val num = item.optInt("channelNumber", ((clampedPage - 1) * clampedSize) + out.size + 1)
                val resolvedCategory = M3uAndCatalogParser.inferChannelCategory(title, categoryLabel)
                out += LiveChannel(
                    id = "portal_$code",
                    number = num,
                    name = title,
                    category = resolvedCategory,
                    logoUrl = logo,
                    streamUrl = "portal:$code",
                    is247 = resolvedCategory.contains("24/7") || title.contains("24/7"),
                    sourceId = "portal",
                    isAdult = false,
                    channelCode = code,
                    isPortal = true
                )
            }

            if (clampedPage == 1 && clampedSize >= MAX_CHANNELS_PER_CATEGORY && out.isNotEmpty()) {
                synchronized(cacheLock) {
                    s.channelsByColumn[colIdInt] = out
                    var cachedCount = s.channelsByColumn.values.sumOf { it.size }
                    while (s.channelsByColumn.size > 1 &&
                        (cachedCount > MAX_CACHED_CHANNELS || s.channelsByColumn.size > MAX_CACHED_CATEGORIES)
                    ) {
                        val oldestKey = s.channelsByColumn.keys.firstOrNull { it != colIdInt } ?: break
                        cachedCount -= s.channelsByColumn.remove(oldestKey)?.size ?: 0
                    }
                }
            }

            val hasMore = when {
                rawCount <= 0 -> false
                totalCount > 0 -> (clampedPage * rawCount) < totalCount
                else -> clampedSize < MAX_CHANNELS_PER_CATEGORY && rawCount >= clampedSize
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

    // ─────────────────────────────────────────────────────────────────────────────
    // Live Playback Resolution (exact port of service.cpp service_source() & resolve_ranger())
    // ─────────────────────────────────────────────────────────────────────────────

    private fun isSlbOk(metadata: JSONObject?): Boolean {
        if (metadata == null) return false
        val errCode = jsonText(metadata, "error_code")
        return errCode.isEmpty() || errCode == "0"
    }

    private fun hasCompatibleLiveCdnRoute(
        metadata: JSONObject?,
        tag: String,
        cdnType: String
    ): Boolean {
        if (!isSlbOk(metadata)) return false
        val cdns = metadata?.optJSONArray("cdn_list") ?: return false
        for (i in 0 until cdns.length()) {
            val cdn = cdns.optJSONObject(i) ?: continue
            if (jsonText(cdn, "tag") != XuperRangerCodec.RangerMode.LIVE.businessTag) continue
            val itemCdnType = jsonText(cdn, "cdn_type")
            if (cdnType.isNotEmpty() && itemCdnType != cdnType) continue
            val hasAddr = jsonText(cdn, "main_addr").isNotBlank() || jsonText(cdn, "spared_addr").isNotBlank()
            if (!hasAddr) continue
            val auths = cdn.optJSONArray("url_list") ?: continue
            for (j in 0 until auths.length()) {
                val entry = auths.optJSONObject(j) ?: continue
                if (jsonText(entry, "tag") != tag) continue
                val auth = jsonText(entry, "url")
                if (XuperRangerCodec.isValidHeaderValue(auth)) return true
            }
        }
        return false
    }

    private fun resolveRangerLiveWithMetadata(
        keyBase64: String,
        appId: String,
        apkVersion: String,
        userId: String,
        metadata: JSONObject,
        code: String,
        license: String,
        tag: String,
        cdnType: String,
        format: String
    ): SourceResult {
        if (code.isEmpty() || code.length > 8192 || !XuperRangerCodec.isValidHeaderValue(license)) {
            return SourceResult(status = "Ranger: fuente sin identificador o licencia válida.")
        }

        if (!isSlbOk(metadata)) {
            return SourceResult(status = "Ranger: el servicio rechazó la configuración CDN.")
        }
        val cdns = metadata.optJSONArray("cdn_list")
            ?: return SourceResult(status = "Ranger: no se recibieron servidores CDN.")

        var lastStatus = "Ranger: no hay una ruta CDN compatible con la licencia de esta fuente."

        // Prioritize cdn_type == "1" first if cdnType is empty; otherwise match requested cdnType.
        val liveCdns = mutableListOf<JSONObject>()
        for (i in 0 until cdns.length()) {
            val cdn = cdns.optJSONObject(i) ?: continue
            val itemCdnType = jsonText(cdn, "cdn_type")
            if (jsonText(cdn, "tag") != XuperRangerCodec.RangerMode.LIVE.businessTag) continue
            if (cdnType.isNotEmpty() && itemCdnType != cdnType) continue
            liveCdns += cdn
        }
        val orderedLiveCdns = liveCdns.withIndex()
            .sortedBy { (idx, cdn) ->
                (if (jsonText(cdn, "cdn_type") == "1") 0 else 1) * 1000 + idx
            }
            .map { it.value }

        for (cdn in orderedLiveCdns) {
            val itemCdnType = jsonText(cdn, "cdn_type")
            val slbBases = buildList {
                jsonText(cdn, "main_addr").takeIf { it.isNotBlank() }?.let { add(it) }
                jsonText(cdn, "spared_addr").takeIf { it.isNotBlank() && it != firstOrNull() }?.let { add(it) }
            }
            if (slbBases.isEmpty()) continue

            val auths = cdn.optJSONArray("url_list") ?: continue
            for (j in 0 until auths.length()) {
                val entry = auths.optJSONObject(j) ?: continue
                if (jsonText(entry, "tag") != tag) continue
                val auth = jsonText(entry, "url")
                if (!XuperRangerCodec.isValidHeaderValue(auth)) continue

                val encoded = XuperRangerCodec.rangerEncode(
                    seed = keyBase64,
                    mode = XuperRangerCodec.RangerMode.LIVE,
                    plain = auth,
                    response = false
                ) ?: run {
                    lastStatus = "Ranger: no se pudo preparar la solicitud CDN."
                    continue
                }

                val uidLong = userId.toULongOrNull() ?: 0uL
                val nonce = random.nextInt().toUInt()
                val nowSec = (System.currentTimeMillis() / 1000L).toUInt()
                val rangerId = XuperRangerCodec.rangerRequestId(
                    user = uidLong.toUInt(),
                    androidId = 0uL,
                    seconds = nowSec,
                    nonce = nonce
                )
                if (rangerId.isEmpty()) {
                    lastStatus = "Ranger: no se pudo preparar el identificador de solicitud."
                    continue
                }

                var decoded: JSONObject? = null
                var sawHttp404 = false
                for (slbBase in slbBases) {
                    val endpoint = XuperRangerCodec.slbUrl(
                        baseInput = slbBase,
                        mode = XuperRangerCodec.RangerMode.LIVE,
                        encoded = encoded
                    ) ?: run {
                        lastStatus = "Ranger: servidor de resolución incompatible (HTTP/HTTPS requerido)."
                        continue
                    }

                    val bodyResult = executeRequest(
                        url = endpoint,
                        postBody = null,
                        rangerId = rangerId,
                        appVersion = apkVersion
                    )
                    val body = bodyResult.getOrElse { err ->
                        val portalErr = (err as? LivePortalException)?.portalCode.orEmpty()
                        if (portalErr == "http_404") sawHttp404 = true
                        val shortErr = err.message.orEmpty()
                            .replace("Servidor respondió ", "")
                            .ifBlank { "error de red" }
                        lastStatus = "CDN ${itemCdnType.ifEmpty { "?" }} ($apkVersion): $shortErr"
                        continue
                    }

                    val plain = XuperRangerCodec.rangerDecode(
                        seed = keyBase64,
                        mode = XuperRangerCodec.RangerMode.LIVE,
                        wire = body,
                        response = true
                    ) ?: run {
                        val trimmed = body.trimStart()
                        lastStatus = if (trimmed.startsWith('<') || trimmed.startsWith('{') || trimmed.startsWith('[')) {
                            "Ranger: CDN devolvió HTML/JSON en vez de la respuesta cifrada."
                        } else {
                            "Ranger: cifrado CDN no compatible."
                        }
                        continue
                    }

                    decoded = runCatching { JSONObject(plain) }.getOrNull()
                    if (decoded != null) break
                }

                // Non-CDN1 servers (e.g. CDN 4) may not implement /slb/v9/live.
                // When /slb/v9/live returns HTTP 404, try alternate SLB live routes and direct legacy edge playback.
                val rescueNotes = mutableListOf<String>()
                if (decoded == null && sawHttp404 && itemCdnType != "1") {
                    val altRoutes = listOf(
                        "/slb/v10/live" to "v10",
                        "/slb/v8/live" to "v8",
                        "/slb/v11/live" to "v11"
                    )
                    val primaryBase = slbBases.first()
                    for ((altRoute, tagLabel) in altRoutes) {
                        val altEndpoint = slbUrlWithRoute(primaryBase, altRoute, encoded) ?: continue
                        val altBodyResult = executeRequest(
                            url = altEndpoint,
                            postBody = null,
                            rangerId = rangerId,
                            appVersion = apkVersion
                        )
                        val altBody = altBodyResult.getOrElse { err ->
                            val codeTag = (err as? LivePortalException)?.portalCode
                                ?.removePrefix("http_")
                                .orEmpty()
                                .ifBlank { "err" }
                            rescueNotes += "$tagLabel:$codeTag"
                            continue
                        }
                        val altPlain = XuperRangerCodec.rangerDecode(
                            seed = keyBase64,
                            mode = XuperRangerCodec.RangerMode.LIVE,
                            wire = altBody,
                            response = true
                        ) ?: run {
                            rescueNotes += "$tagLabel:dec"
                            continue
                        }
                        val parsedAlt = runCatching { JSONObject(altPlain) }.getOrNull()
                        if (parsedAlt?.optJSONArray("servers") != null) {
                            decoded = parsedAlt
                            break
                        }
                        rescueNotes += "$tagLabel:srv"
                    }

                    if (decoded == null) {
                        val (directResult, directNote) = probeDirectLiveCdn(
                            bases = slbBases,
                            code = code,
                            format = format,
                            auth = auth,
                            license = license,
                            appId = appId,
                            apkVersion = apkVersion,
                            cdnType = itemCdnType,
                            rangerId = rangerId
                        )
                        if (directResult != null) {
                            return directResult
                        }
                        if (directNote.isNotBlank()) {
                            rescueNotes += directNote
                        }
                        if (rescueNotes.isNotEmpty()) {
                            lastStatus = "CDN ${itemCdnType.ifEmpty { "?" }} ($apkVersion): HTTP 404 · ${rescueNotes.joinToString(" · ")}"
                        }
                    }
                }

                val servers = decoded?.optJSONArray("servers") ?: continue

                var primaryUrl: String? = null
                var primaryHeaders: Map<String, String> = emptyMap()
                var primaryMime: String? = null
                val backupList = mutableListOf<BackupStreamUrl>()

                for (k in 0 until servers.length()) {
                    val server = servers.optJSONObject(k) ?: continue
                    val originalSource = jsonText(server, "media_url")
                    if (!XuperRangerCodec.isValidLiveMediaHost(originalSource)) continue

                    var playbackSource = originalSource
                    if (itemCdnType == "1") {
                        val path = XuperRangerCodec.rangerSlbLivePath(code, format)
                        if (path.isEmpty()) {
                            lastStatus = "Ranger: código de canal no compatible con la ruta SLB."
                            continue
                        }
                        playbackSource = XuperRangerCodec.replaceUrlPath(originalSource, path)
                        if (!XuperRangerCodec.isValidSource(playbackSource)) {
                            lastStatus = "Ranger: dirección de canal no válida."
                            continue
                        }
                    }

                    // Sign the ORIGINAL server resource (before cdn_type == "1" path rewrite),
                    // matching service.cpp lines 33274-33278.
                    val resource = XuperRangerCodec.extractResource(originalSource)
                    val momentMs = System.currentTimeMillis().toULong()
                    val contentAuth = XuperRangerCodec.rangerLiveContentAuth(resource, 0, momentMs)
                    if (!XuperRangerCodec.isValidHeaderValue(contentAuth)) {
                        lastStatus = "Ranger: no se pudo preparar la autorización del video."
                        continue
                    }

                    val headers = linkedMapOf(
                        "Content-Auth" to contentAuth,
                        "Content-License" to license,
                        "App" to appId,
                        "App-Version" to apkVersion,
                        "Ranger-Id" to rangerId,
                        "Pragma" to "akamai-x-cache-on"
                    )

                    val lowUrl = playbackSource.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
                    val mime = when {
                        lowUrl.endsWith(".m3u8") -> "application/x-mpegurl"
                        lowUrl.endsWith(".mp4") -> "video/mp4"
                        lowUrl.endsWith(".ts") -> "video/mp2t"
                        else -> null
                    }

                    if (primaryUrl == null) {
                        primaryUrl = playbackSource
                        primaryHeaders = headers
                        primaryMime = mime
                    } else {
                        backupList += BackupStreamUrl(
                            url = playbackSource,
                            headers = headers,
                            cdnType = itemCdnType
                        )
                    }
                }

                if (primaryUrl != null) {
                    return SourceResult(
                        ok = true,
                        source = primaryUrl,
                        headers = primaryHeaders,
                        backups = backupList,
                        status = "Ranger: fuente HTTP autorizada recibida.",
                        mimeType = primaryMime,
                        cdnType = itemCdnType
                    )
                }
                lastStatus = "Ranger: el CDN requiere un transporte o proxy de video aún no compatible."
            }
        }
        return SourceResult(status = lastStatus)
    }

    private fun slbUrlWithRoute(baseInput: String, route: String, encoded: String): String? {
        val base = if ("://" in baseInput) baseInput else "https://$baseInput"
        if (!XuperRangerCodec.isValidSource(base)) return null
        val schemeEnd = base.indexOf("://")
        if (schemeEnd < 0) return null
        val authEnd = base.indexOfAny(charArrayOf('/', '?', '#'), schemeEnd + 3)
        val origin = if (authEnd < 0) base else base.substring(0, authEnd)
        return "$origin$route?auth=$encoded"
    }

    private fun directLivePaths(code: String, format: String): List<String> {
        if (code.isEmpty() || code.length > 512 || code == "." || code == "..") return emptyList()
        for (c in code) {
            val v = c.code
            if (v <= 32 || v >= 127 || c == '/' || c == '\\' || c == '?' || c == '#' || c == '"') {
                return emptyList()
            }
        }
        val lowFmt = format.trim().lowercase(Locale.ROOT)
        return when (lowFmt) {
            "m3u8", "hls" -> listOf("/live/$code.m3u8", "/live/$code.ts")
            "mp4" -> listOf("/live/$code.mp4", "/live/$code.ts")
            else -> listOf("/live/$code.ts", "/live/$code.m3u8")
        }
    }

    private fun probeDirectLiveCdn(
        bases: List<String>,
        code: String,
        format: String,
        auth: String,
        license: String,
        appId: String,
        apkVersion: String,
        cdnType: String,
        rangerId: String
    ): Pair<SourceResult?, String> {
        val paths = directLivePaths(code, format)
        if (paths.isEmpty()) return null to "dir:codigo"

        val normalizedBases = bases.mapNotNull { raw ->
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return@mapNotNull null
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            withScheme.takeIf { XuperRangerCodec.isValidLiveMediaHost(it) }
        }.distinct()
        if (normalizedBases.isEmpty()) return null to "dir:host"

        val momentMs = System.currentTimeMillis().toULong()
        val signedAuth = if (auth.contains("token=")) {
            XuperRangerCodec.rangerLiveContentAuth(auth, 0, momentMs)
                .takeIf { it.isNotBlank() && it != auth && XuperRangerCodec.isValidHeaderValue(it) }
        } else {
            null
        }
        val authCandidates = listOfNotNull(auth, signedAuth)
        var lastProbeNote = ""

        for (path in paths) {
            val mime = when {
                path.endsWith(".m3u8") -> "application/x-mpegurl"
                path.endsWith(".mp4") -> "video/mp4"
                else -> "video/mp2t"
            }
            for (base in normalizedBases) {
                val url = "$base$path"
                for (authHeader in authCandidates) {
                    val headers = linkedMapOf(
                        "Content-Auth" to authHeader,
                        "Content-License" to license,
                        "User-Agent" to "Ranger/4.9.4-17294ac0",
                        "App" to appId,
                        "App-Version" to apkVersion,
                        "Ranger-Id" to rangerId,
                        "Pragma" to "akamai-x-cache-on"
                    )
                    val reqBuilder = Request.Builder().url(url).get()
                    headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                    val outcome = try {
                        directProbeHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                            val cType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                            val looksLikeErrorPage = cType.contains("text/html") || cType.contains("application/json")
                            when {
                                resp.isSuccessful && !looksLikeErrorPage -> "ok"
                                resp.isSuccessful -> "html"
                                else -> "http_${resp.code}"
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        "red"
                    }

                    if (outcome == "ok") {
                        val backups = normalizedBases.filter { it != base }.map { altBase ->
                            BackupStreamUrl(
                                url = "$altBase$path",
                                headers = headers,
                                cdnType = cdnType
                            )
                        }
                        return SourceResult(
                            ok = true,
                            source = url,
                            headers = headers,
                            backups = backups,
                            status = "directo",
                            mimeType = mime,
                            cdnType = cdnType
                        ) to ""
                    }
                    lastProbeNote = "dir:${outcome.removePrefix("http_")}"
                    // Only retry with signed Content-Auth if the raw auth header was rejected with 403/401.
                    if (outcome != "http_403" && outcome != "http_401") break
                }
                if (lastProbeNote == "dir:red") continue
            }
        }
        return null to lastProbeNote
    }

    private suspend fun resolveRangerLive(
        s: ServiceSession,
        code: String,
        license: String,
        tag: String,
        cdnType: String,
        format: String,
        forceSlbRefresh: Boolean = false
    ): SourceResult {
        val metadata = try {
            getSlbInfoCached(s, forceRefresh = forceSlbRefresh)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            return SourceResult(status = ex.message ?: "Ranger: no se pudo consultar getSlbInfo.")
        }
        return resolveRangerLiveWithMetadata(
            keyBase64 = s.keyBase64,
            appId = s.appId,
            apkVersion = s.apkVersion,
            userId = jsonText(s.identity, "userId"),
            metadata = metadata,
            code = code,
            license = license,
            tag = tag,
            cdnType = cdnType,
            format = format
        )
    }

    private enum class LiveRouteKind { DIRECT, SWITCH_43404, LEGACY_49920 }

    private fun isDirectHttpAddress(address: JSONObject?): Boolean {
        if (address == null) return false
        val c = jsonText(address, "playCode")
        val lic = jsonText(address, "license")
        return lic.isEmpty() && XuperRangerCodec.isValidSource(c) &&
            (c.startsWith("https://") || c.startsWith("http://"))
    }

    private fun directSourceResult(url: String): SourceResult {
        val lowUrl = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        return SourceResult(
            ok = true,
            source = url,
            headers = emptyMap(),
            status = "Fuente autorizada recibida.",
            mimeType = when {
                lowUrl.endsWith(".m3u8") -> "application/x-mpegurl"
                lowUrl.endsWith(".mp4") -> "video/mp4"
                lowUrl.endsWith(".ts") -> "video/mp2t"
                else -> null
            }
        )
    }

    private fun extractLiveAddressQuality(
        address: JSONObject?,
        idx: Int,
        hasMultiple: Boolean,
        isLegacy49920: Boolean = false
    ): Pair<String, Int> {
        if (address == null) return "Fuente ${idx + 1}" to 0
        var heightPx = address.optInt("height", 0)
            .takeIf { it in 144..2160 }
            ?: address.optInt("videoHeight", 0).takeIf { it in 144..2160 }
            ?: address.optInt("video_height", 0).takeIf { it in 144..2160 }
            ?: 0

        val rawCandidates = listOf(
            jsonText(address, "quality"),
            jsonText(address, "resolution"),
            jsonText(address, "definition"),
            jsonText(address, "videoQuality"),
            jsonText(address, "name"),
            jsonText(address, "label"),
            jsonText(address, "desc")
        ).filter { it.isNotBlank() }

        if (heightPx == 0) {
            val resRegex = Regex("""(?i)\b(2160|1440|1080|720|576|480|360|240)p?\b""")
            for (cand in rawCandidates) {
                val m = resRegex.find(cand)
                if (m != null) {
                    heightPx = m.groupValues[1].toIntOrNull() ?: 0
                    if (heightPx > 0) break
                }
                val low = cand.lowercase(Locale.ROOT)
                when {
                    "4k" in low || "uhd" in low -> {
                        heightPx = 2160
                        break
                    }
                    "fhd" in low || "full hd" in low || "fullhd" in low -> {
                        heightPx = 1080
                        break
                    }
                }
            }
        }

        val cdnType = jsonText(address, "cdnType")
        val cdnSuffix = if (hasMultiple) {
            buildString {
                if (cdnType.isNotEmpty()) append(" · CDN ").append(cdnType)
                if (isLegacy49920) append(" · 49920")
            }
        } else {
            ""
        }
        val label = when {
            heightPx > 0 -> "${heightPx}p$cdnSuffix"
            rawCandidates.isNotEmpty() -> {
                val clean = rawCandidates.first()
                val low = clean.lowercase(Locale.ROOT)
                val normalized = when {
                    low == "hd" -> "HD"
                    low == "sd" -> "SD"
                    low == "fhd" -> "1080p"
                    low == "uhd" || low == "4k" -> "4K"
                    else -> "Fuente ${idx + 1}"
                }
                "$normalized$cdnSuffix"
            }
            else -> "Fuente ${idx + 1}$cdnSuffix"
        }
        return label to heightPx
    }

    private suspend fun resolveViaLegacyAddresses(
        s: ServiceSession,
        cleanCode: String,
        legacyCtx: LegacySlbSnapshot,
        preferredCdnType: String? = null
    ): Pair<SourceResult, JSONObject?>? {
        val legacyAddrs = legacyLiveAddressesProvider?.invoke(cleanCode) ?: return null
        if (legacyAddrs.length() == 0) return null

        val candidateIndices = (0 until legacyAddrs.length()).filter { i ->
            val addr = legacyAddrs.optJSONObject(i) ?: return@filter false
            if (isDirectHttpAddress(addr)) return@filter true
            val lic = jsonText(addr, "license")
            if (lic.isEmpty()) return@filter false
            hasCompatibleLiveCdnRoute(
                metadata = legacyCtx.metadata,
                tag = jsonText(addr, "tag"),
                cdnType = jsonText(addr, "cdnType")
            )
        }
        if (candidateIndices.isEmpty()) return null

        val ordered = candidateIndices.sortedBy { i ->
            val addr = legacyAddrs.optJSONObject(i)
            val ct = jsonText(addr, "cdnType")
            when {
                !preferredCdnType.isNullOrEmpty() && ct == preferredCdnType -> 0
                ct == "1" -> 1
                else -> 2
            }
        }

        for (i in ordered) {
            val addr = legacyAddrs.optJSONObject(i) ?: continue
            if (isDirectHttpAddress(addr)) {
                return directSourceResult(jsonText(addr, "playCode")) to addr
            }
            val res = resolveRangerLiveWithMetadata(
                keyBase64 = s.keyBase64,
                appId = s.appId,
                apkVersion = legacyCtx.apkVersion,
                userId = legacyCtx.userId,
                metadata = legacyCtx.metadata,
                code = jsonText(addr, "playCode"),
                license = jsonText(addr, "license"),
                tag = jsonText(addr, "tag"),
                cdnType = jsonText(addr, "cdnType"),
                format = jsonText(addr, "AVFormat")
            )
            if (res.ok && res.source.isNotEmpty()) {
                return res to addr
            }
        }
        return null
    }

    suspend fun resolveLive(
        channelCode: String,
        trackIndex: Int? = null,
        force: Boolean = false
    ): Result<ResolvedStream> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCode = channelCode.removePrefix("portal:").trim()
            require(cleanCode.isNotEmpty()) { "Canal sin sesión válida." }

            val s = sessionMutex.withLock { bootstrapLocked(forceNew = false) }
            val payload = identityPayload(s).apply {
                put("type", "1")
                put("columnId", JSONObject.NULL)
                put("channelCode", cleanCode)
            }

            val primarySlb = runCatching { getSlbInfoCached(s, forceRefresh = force) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()

            val data = try {
                apiPost(
                    portalHosts = s.portalHosts,
                    keyBase64 = s.keyBase64,
                    common = s.common,
                    route = "/api/portalCore/v4/startPlayLive",
                    payload = payload
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                // If 43404 startPlayLive fails completely, try full 49920 fallback.
                val legacyCtx = legacySlbProvider?.invoke(force)
                val legacyHit = if (legacyCtx != null) {
                    resolveViaLegacyAddresses(s, cleanCode, legacyCtx)
                } else {
                    null
                }
                if (legacyHit != null) {
                    val (res, _) = legacyHit
                    return@runCatching ResolvedStream(
                        url = res.source,
                        headers = res.headers,
                        mimeType = res.mimeType,
                        qualityVariants = emptyList(),
                        selectedTrackIndex = 0,
                        backupUrls = res.backups,
                        sourceLabel = when {
                            res.cdnType == "1" -> "SLB Tipo 1 · 49920"
                            res.cdnType.isNotEmpty() -> "TV · CDN ${res.cdnType} · 49920"
                            else -> "TV · 49920"
                        },
                        cdnType = res.cdnType
                    )
                }
                throw ex
            }

            val addresses = data.optJSONArray("liveAddressList")
                ?: throw LivePortalException("no_addresses", "Fuente de TV no disponible.")
            if (addresses.length() == 0) {
                throw LivePortalException("no_addresses", "Fuente de TV no disponible.")
            }

            var legacySlbLoaded = false
            var legacySlbCache: LegacySlbSnapshot? = null
            suspend fun ensureLegacySlb(forceRefresh: Boolean = false): LegacySlbSnapshot? {
                if (!legacySlbLoaded || forceRefresh) {
                    legacySlbLoaded = true
                    legacySlbCache = legacySlbProvider?.invoke(forceRefresh)
                }
                return legacySlbCache
            }

            // Classify each entry by which SLB actually supports its (cdn_type, tag) route.
            // Drop any dead entry unsupported by both 43404 and 49920.
            data class PlannedLiveEntry(val origIdx: Int, val routeKind: LiveRouteKind)
            val plannedEntries = mutableListOf<PlannedLiveEntry>()
            for (idx in 0 until addresses.length()) {
                val addr = addresses.optJSONObject(idx) ?: continue
                if (isDirectHttpAddress(addr)) {
                    plannedEntries += PlannedLiveEntry(idx, LiveRouteKind.DIRECT)
                    continue
                }
                val lic = jsonText(addr, "license")
                if (lic.isEmpty()) continue
                val tag = jsonText(addr, "tag")
                val cdnType = jsonText(addr, "cdnType")
                when {
                    hasCompatibleLiveCdnRoute(primarySlb, tag, cdnType) -> {
                        plannedEntries += PlannedLiveEntry(idx, LiveRouteKind.SWITCH_43404)
                    }
                    hasCompatibleLiveCdnRoute(ensureLegacySlb(false)?.metadata, tag, cdnType) -> {
                        plannedEntries += PlannedLiveEntry(idx, LiveRouteKind.LEGACY_49920)
                    }
                    primarySlb == null -> {
                        // Keep entry if 43404 SLB query temporarily failed so resolution can retry.
                        plannedEntries += PlannedLiveEntry(idx, LiveRouteKind.SWITCH_43404)
                    }
                }
            }

            if (plannedEntries.isEmpty()) {
                val legacyCtx = ensureLegacySlb(force)
                val legacyHit = if (legacyCtx != null) {
                    resolveViaLegacyAddresses(s, cleanCode, legacyCtx)
                } else {
                    null
                }
                if (legacyHit != null) {
                    val (res, _) = legacyHit
                    return@runCatching ResolvedStream(
                        url = res.source,
                        headers = res.headers,
                        mimeType = res.mimeType,
                        qualityVariants = emptyList(),
                        selectedTrackIndex = 0,
                        backupUrls = res.backups,
                        sourceLabel = when {
                            res.cdnType == "1" -> "SLB Tipo 1 · 49920"
                            res.cdnType.isNotEmpty() -> "TV · CDN ${res.cdnType} · 49920"
                            else -> "TV · 49920"
                        },
                        cdnType = res.cdnType
                    )
                }
                throw LivePortalException("no_addresses", "Fuente de TV no disponible.")
            }

            val variantMeta = plannedEntries.map { entry ->
                entry to extractLiveAddressQuality(
                    address = addresses.optJSONObject(entry.origIdx),
                    idx = entry.origIdx,
                    hasMultiple = plannedEntries.size > 1,
                    isLegacy49920 = entry.routeKind == LiveRouteKind.LEGACY_49920
                )
            }

            val targetEntries = if (trackIndex != null) {
                val match = plannedEntries.firstOrNull { it.origIdx == trackIndex }
                    ?: throw LivePortalException("bad_variant", "Fuente de TV no disponible.")
                listOf(match)
            } else {
                // Prioritize cdn_type == "1" on 43404 first, then other 43404, then direct, then 49920.
                plannedEntries.withIndex()
                    .sortedBy { (pos, entry) ->
                        val addr = addresses.optJSONObject(entry.origIdx)
                        val isCdn1 = jsonText(addr, "cdnType") == "1"
                        val tier = when (entry.routeKind) {
                            LiveRouteKind.SWITCH_43404 -> if (isCdn1) 0 else 1
                            LiveRouteKind.DIRECT -> 2
                            LiveRouteKind.LEGACY_49920 -> if (isCdn1) 3 else 4
                        }
                        tier * 1000 + pos
                    }
                    .map { it.value }
            }

            var lastErrStatus = "Ranger: no se recibió una URL directa ni una licencia utilizable."
            for (entry in targetEntries) {
                val idx = entry.origIdx
                val address = addresses.optJSONObject(idx) ?: continue
                val code = jsonText(address, "playCode")
                val license = jsonText(address, "license")
                val tag = jsonText(address, "tag")
                val cdnType = jsonText(address, "cdnType")
                val format = jsonText(address, "AVFormat")
                var resolvedViaLegacy = false

                var res: SourceResult = when (entry.routeKind) {
                    LiveRouteKind.DIRECT -> directSourceResult(code)
                    LiveRouteKind.SWITCH_43404 -> {
                        var attempt = resolveRangerLive(
                            s = s,
                            code = code,
                            license = license,
                            tag = tag,
                            cdnType = cdnType,
                            format = format,
                            forceSlbRefresh = force
                        )
                        if ((!attempt.ok || attempt.source.isEmpty()) && !force) {
                            attempt = resolveRangerLive(
                                s = s,
                                code = code,
                                license = license,
                                tag = tag,
                                cdnType = cdnType,
                                format = format,
                                forceSlbRefresh = true
                            )
                        }
                        if (!attempt.ok || attempt.source.isEmpty()) {
                            // Hybrid fallback: retry non-CDN1 (or failed 43404) with 49920 SLB/session.
                            val primaryErr = attempt.status.ifBlank { "CDN ${cdnType.ifEmpty { "?" }} (43404): sin respuesta" }
                            var legacyNote = ""
                            val legacyCtx = ensureLegacySlb(false)
                            if (legacyCtx != null && hasCompatibleLiveCdnRoute(legacyCtx.metadata, tag, cdnType)) {
                                val legAttempt = resolveRangerLiveWithMetadata(
                                    keyBase64 = s.keyBase64,
                                    appId = s.appId,
                                    apkVersion = legacyCtx.apkVersion,
                                    userId = legacyCtx.userId,
                                    metadata = legacyCtx.metadata,
                                    code = code,
                                    license = license,
                                    tag = tag,
                                    cdnType = cdnType,
                                    format = format
                                )
                                if (legAttempt.ok && legAttempt.source.isNotEmpty()) {
                                    attempt = legAttempt
                                    resolvedViaLegacy = true
                                } else {
                                    legacyNote = legAttempt.status
                                }
                            } else {
                                legacyNote = if (legacyCtx == null) {
                                    "49920: sin sesión"
                                } else {
                                    "49920: sin ruta CDN ${cdnType.ifEmpty { "?" }}"
                                }
                            }
                            if ((!attempt.ok || attempt.source.isEmpty()) && legacyCtx != null) {
                                val legHit = resolveViaLegacyAddresses(
                                    s = s,
                                    cleanCode = cleanCode,
                                    legacyCtx = legacyCtx,
                                    preferredCdnType = cdnType.takeIf { it.isNotEmpty() }
                                )
                                if (legHit != null) {
                                    attempt = legHit.first
                                    resolvedViaLegacy = true
                                }
                            }
                            if (!attempt.ok || attempt.source.isEmpty()) {
                                val combined = if (legacyNote.isNotBlank() && legacyNote != primaryErr) {
                                    "$primaryErr · $legacyNote"
                                } else {
                                    primaryErr
                                }
                                attempt = attempt.copy(status = combined)
                            }
                        }
                        attempt
                    }
                    LiveRouteKind.LEGACY_49920 -> {
                        val legacyCtx = ensureLegacySlb(force)
                        var attempt = if (legacyCtx != null) {
                            resolveRangerLiveWithMetadata(
                                keyBase64 = s.keyBase64,
                                appId = s.appId,
                                apkVersion = legacyCtx.apkVersion,
                                userId = legacyCtx.userId,
                                metadata = legacyCtx.metadata,
                                code = code,
                                license = license,
                                tag = tag,
                                cdnType = cdnType,
                                format = format
                            )
                        } else {
                            SourceResult(status = "Sesión 49920 no disponible para este servidor.")
                        }
                        if ((!attempt.ok || attempt.source.isEmpty()) && legacyCtx != null) {
                            // License from 43404 startPlayLive may not match 49920 userId; fetch 49920 startPlayLive.
                            val legHit = resolveViaLegacyAddresses(
                                s = s,
                                cleanCode = cleanCode,
                                legacyCtx = legacyCtx,
                                preferredCdnType = cdnType.takeIf { it.isNotEmpty() }
                            )
                            if (legHit != null) {
                                attempt = legHit.first
                            }
                        }
                        resolvedViaLegacy = attempt.ok && attempt.source.isNotEmpty()
                        attempt
                    }
                }

                if (!res.ok || res.source.isEmpty()) {
                    if (res.status.isNotEmpty()) lastErrStatus = res.status
                    continue
                }

                val selectedListIdx = variantMeta.indexOfFirst { it.first.origIdx == idx }.coerceAtLeast(0)
                val variants = variantMeta.map { (planned, meta) ->
                    val (label, heightPx) = meta
                    StreamQualityVariant(
                        label = label,
                        heightPx = heightPx,
                        streamUrl = if (planned.origIdx == idx) res.source else "",
                        headers = if (planned.origIdx == idx) res.headers else emptyMap(),
                        trackIndex = planned.origIdx
                    )
                }

                val isDirectEdge = res.status == "directo"
                val label = when {
                    isDirectEdge && resolvedViaLegacy && res.cdnType.isNotEmpty() -> "TV · CDN ${res.cdnType} · Directo · 49920"
                    isDirectEdge && res.cdnType.isNotEmpty() -> "TV · CDN ${res.cdnType} · Directo"
                    resolvedViaLegacy && res.cdnType == "1" -> "SLB Tipo 1 · 49920"
                    resolvedViaLegacy && res.cdnType.isNotEmpty() -> "TV · CDN ${res.cdnType} · 49920"
                    resolvedViaLegacy -> "TV · 49920"
                    res.cdnType == "1" -> "SLB Tipo 1"
                    else -> "TV en vivo"
                }

                return@runCatching ResolvedStream(
                    url = res.source,
                    headers = res.headers,
                    mimeType = res.mimeType,
                    qualityVariants = if (variants.size > 1) variants else emptyList(),
                    selectedTrackIndex = selectedListIdx,
                    backupUrls = res.backups,
                    sourceLabel = label,
                    cdnType = res.cdnType
                )
            }

            throw LivePortalException("live_resolve", lastErrStatus)
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // VOD Playback Resolution (exact port of service.cpp vod_source() & resolve_ranger(Vod))
    // Prioritizes cdn_type == "1" while collecting all backup mirrors for resilient seeking.
    // ─────────────────────────────────────────────────────────────────────────────

    private suspend fun getSlbInfoCached(
        s: ServiceSession,
        forceRefresh: Boolean = false
    ): JSONObject {
        val nowFast = System.currentTimeMillis()
        if (!forceRefresh) {
            slbCache?.takeIf { nowFast < it.atMs + SLB_TTL_MS }?.let { return it.value }
        }
        return slbMutex.withLock {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                slbCache?.takeIf { now < it.atMs + SLB_TTL_MS }?.let { return@withLock it.value }
            }
            val slbPayload = identityPayload(s).apply {
                put("hasPay", jsonText(s.identity, "hasPay"))
                put("userIdentity", jsonText(s.identity, "userIdentity"))
                put("type", "merge")
                put("appVer", s.apkVersion)
                put("lang", s.language)
                put("encMediaSupported", 1)
                put("liveCodeList", JSONArray().apply { put("${s.portalCode}_live") })
                put("appParams", "")
                put("pipFlag", "0")
            }
            val metadata = apiPost(
                portalHosts = s.portalHosts,
                keyBase64 = s.keyBase64,
                common = s.common,
                route = "/api/portalCore/v15/getSlbInfo",
                payload = slbPayload
            )
            if (jsonText(metadata, "error_code") == "0") {
                slbCache = CachedEntry(now, metadata)
            }
            metadata
        }
    }

    private fun extractVodTrackHeight(tr: JSONObject): Int {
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
        return M3uAndCatalogParser.parseResolutionHeight(rawText = res)
    }

    private fun rankVodTracks(tracks: List<JSONObject>, preferredHeight: Int): List<JSONObject> {
        fun audioPenalty(tr: JSONObject): Int {
            val a = tr.optString("audioInfo").ifBlank {
                tr.optString("audio").ifBlank { tr.optString("language") }
            }.lowercase(Locale.ROOT)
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
            val h = extractVodTrackHeight(tr)
            val enc = tr.optString("encodeFormat").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
            val fmt = tr.optString("videoFormat").lowercase(Locale.ROOT)
            var sc = when {
                enc.contains("h264") || enc.contains("avc") -> 0
                enc.contains("h265") || enc.contains("hevc") -> 80
                else -> 160
            }
            if (fmt != "mp4") sc += 2000
            val target = if (preferredHeight > 0) preferredHeight else 720
            sc += if (target in 1..900) {
                when {
                    h in 1..900 && kotlin.math.abs(h - target) <= 60 -> kotlin.math.abs(h - target)
                    h in 1..900 -> 600 + kotlin.math.abs(target - h)
                    h == 0 -> 2_500
                    h in 1000..1999 -> 4_500 + (h - target)
                    else -> 9_000
                }
            } else {
                when {
                    h in 1..1999 && kotlin.math.abs(h - target) <= 60 -> kotlin.math.abs(h - target)
                    h in 1..1999 && h <= target -> 600 + (target - h)
                    h == 0 -> 2_500
                    else -> 3_500 + kotlin.math.abs(h - target)
                }
            }
            return sc + audioPenalty(tr)
        }

        return tracks.sortedBy { score(it) }
    }

    private fun parseVodSubtitles(episode: JSONObject, playRoot: JSONObject?, track: JSONObject?): List<SubtitleTrackInfo> {
        val out = mutableListOf<SubtitleTrackInfo>()
        val seen = HashSet<String>()
        for (container in listOfNotNull(track, episode, playRoot)) {
            for (key in listOf("subtitleList", "subtitles", "subList", "subtitle")) {
                val arr = container.optJSONArray(key) ?: continue
                for (i in 0 until arr.length()) {
                    if (out.size >= 32) return out
                    val sub = arr.optJSONObject(i) ?: continue
                    val files = sub.optJSONArray("file")
                    val fileObj = files?.optJSONObject(0) ?: sub.optJSONObject("file")
                    val url = listOf(
                        fileObj?.optString("url").orEmpty(),
                        fileObj?.optString("fileUrl").orEmpty(),
                        sub.optString("url"),
                        sub.optString("fileUrl"),
                        sub.optString("subtitleUrl")
                    ).firstOrNull { it.startsWith("https://", true) || it.startsWith("http://", true) }
                        .orEmpty().trim()
                    if (url.isEmpty() || !seen.add(url)) continue
                    val lang = listOf(
                        sub.optString("languageName"),
                        sub.optString("language"),
                        sub.optString("subLanguage"),
                        sub.optString("lang")
                    ).firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { "Subtítulo" }
                    val fmt = fileObj?.optString("fileType").orEmpty()
                        .ifBlank { url.substringBefore('?').substringAfterLast('.', "srt") }
                        .lowercase(Locale.ROOT)
                    out += SubtitleTrackInfo(language = lang, url = url, format = fmt)
                }
            }
        }
        return out
    }

    private suspend fun resolveRangerVod(
        s: ServiceSession,
        code: String,
        license: String,
        tag: String,
        forceSlbRefresh: Boolean = false
    ): SourceResult {
        if (code.isEmpty() || code.length > 8192 || !XuperRangerCodec.isValidHeaderValue(license)) {
            return SourceResult(status = "Ranger: fuente VOD sin identificador o licencia válida.")
        }

        val metadata = try {
            getSlbInfoCached(s, forceRefresh = forceSlbRefresh)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            return SourceResult(status = ex.message ?: "Ranger: no se pudo consultar getSlbInfo.")
        }

        if (jsonText(metadata, "error_code") != "0") {
            return SourceResult(status = "Ranger: el servicio rechazó la configuración CDN.")
        }
        val cdns = metadata.optJSONArray("cdn_list")
            ?: return SourceResult(status = "Ranger: no se recibieron servidores CDN.")

        // Prioritize cdn_type == "1" first (matching XuperSwitch 0.14.1 vod_source),
        // then non-degraded/proven hosts inside each group, falling back to other cdn_type entries only if needed.
        val vodCdns = mutableListOf<JSONObject>()
        for (i in 0 until cdns.length()) {
            val cdn = cdns.optJSONObject(i) ?: continue
            if (jsonText(cdn, "tag") == XuperRangerCodec.RangerMode.VOD.businessTag) {
                vodCdns += cdn
            }
        }
        val orderedCdns = vodCdns.withIndex()
            .sortedBy { (idx, cdn) ->
                val isType1 = jsonText(cdn, "cdn_type") == "1"
                val mainAddr = jsonText(cdn, "main_addr")
                val hostTier = VodMediaCache.vodHostTier(mainAddr)
                val typeRank = if (isType1) 0 else 10
                (typeRank + hostTier) * 1000 + idx
            }
            .map { it.value }

        val licenseAppId = XuperRangerCodec.queryValue(license, "app_id")
        val licenseTag = XuperRangerCodec.queryValue(license, "tag")
        val plain = JSONArray().put(
            JSONObject().apply {
                put("auth", "")
                put("license", license)
                put("media_code", code)
            }
        )

        val collectedMirrors = mutableListOf<BackupStreamUrl>()
        val seenUrls = HashSet<String>()
        var lastStatus = "Ranger: no hay una ruta CDN compatible con la licencia de este video."
        var hasType1Mirror = false

        for (cdn in orderedCdns) {
            val itemCdnType = jsonText(cdn, "cdn_type")
            // Once we have healthy cdn_type == "1" mirror(s), do not query non-"1" fallback CDNs.
            if (hasType1Mirror && itemCdnType != "1") break

            val auths = cdn.optJSONArray("url_list") ?: continue
            val slbBases = buildList {
                jsonText(cdn, "main_addr").takeIf { it.isNotBlank() }?.let { add(it) }
                jsonText(cdn, "spared_addr").takeIf { it.isNotBlank() && it != firstOrNull() }?.let { add(it) }
            }
            if (slbBases.isEmpty()) continue

            for (j in 0 until auths.length()) {
                val entry = auths.optJSONObject(j) ?: continue
                if (jsonText(entry, "tag") != tag) continue
                val auth = jsonText(entry, "url")
                if (!XuperRangerCodec.isValidHeaderValue(auth)) continue
                if (XuperRangerCodec.queryValue(auth, "app_id") != licenseAppId ||
                    XuperRangerCodec.queryValue(auth, "tag") != licenseTag
                ) {
                    continue
                }

                plain.getJSONObject(0).put("auth", auth)
                val encoded = XuperRangerCodec.rangerEncode(
                    seed = s.keyBase64,
                    mode = XuperRangerCodec.RangerMode.VOD,
                    plain = plain.toString(),
                    response = false
                ) ?: run {
                    lastStatus = "Ranger: no se pudo preparar la solicitud CDN."
                    continue
                }

                val uidLong = jsonText(s.identity, "userId").toULongOrNull() ?: 0uL
                val nonce = random.nextInt().toUInt()
                val nowSec = (System.currentTimeMillis() / 1000L).toUInt()
                val rangerId = XuperRangerCodec.rangerRequestId(
                    user = uidLong.toUInt(),
                    androidId = 0uL,
                    seconds = nowSec,
                    nonce = nonce
                )
                if (rangerId.isEmpty()) {
                    lastStatus = "Ranger: no se pudo preparar el identificador de solicitud."
                    continue
                }

                var decoded: JSONObject? = null
                for (slbBase in slbBases) {
                    val endpoint = XuperRangerCodec.slbUrl(
                        baseInput = slbBase,
                        mode = XuperRangerCodec.RangerMode.VOD,
                        encoded = encoded
                    ) ?: run {
                        lastStatus = "Ranger: servidor de resolución incompatible."
                        continue
                    }

                    val bodyResult = executeRequest(
                        url = endpoint,
                        postBody = null,
                        rangerId = rangerId
                    )
                    val body = bodyResult.getOrElse { err ->
                        lastStatus = "Ranger/CDN: ${err.message}"
                        continue
                    }

                    val responsePlain = XuperRangerCodec.rangerDecode(
                        seed = s.keyBase64,
                        mode = XuperRangerCodec.RangerMode.VOD,
                        wire = body,
                        response = true
                    ) ?: run {
                        val trimmed = body.trimStart()
                        lastStatus = if (trimmed.startsWith('<') || trimmed.startsWith('{') || trimmed.startsWith('[')) {
                            "Ranger: CDN devolvió HTML/JSON en vez de la respuesta cifrada."
                        } else {
                            "Ranger: cifrado CDN no compatible."
                        }
                        continue
                    }

                    decoded = runCatching { JSONObject(responsePlain) }.getOrNull()
                    if (decoded != null) break
                }

                val infos = decoded?.optJSONArray("play_infos") ?: continue
                var servers: JSONArray? = null
                for (p in 0 until infos.length()) {
                    val info = infos.optJSONObject(p) ?: continue
                    if (jsonText(info, "media_code") != code) continue
                    if (jsonText(info, "status_code") != "200") {
                        lastStatus = "Ranger: CDN rechazó la reproducción del video."
                        break
                    }
                    servers = info.optJSONArray("servers")
                    break
                }
                if (servers == null) continue

                for (k in 0 until servers.length()) {
                    val server = servers.optJSONObject(k) ?: continue
                    val mediaUrl = jsonText(server, "media_url")
                    if (!XuperRangerCodec.isValidLiveMediaHost(mediaUrl)) continue
                    if (!seenUrls.add(mediaUrl)) continue
                    collectedMirrors += BackupStreamUrl(
                        url = mediaUrl,
                        headers = emptyMap(),
                        cdnType = itemCdnType
                    )
                    if (itemCdnType == "1") {
                        hasType1Mirror = true
                    }
                }
                // Stop scanning url_list once this CDN already produced usable mirrors.
                if (collectedMirrors.isNotEmpty() && (itemCdnType != "1" || hasType1Mirror)) break
            }
        }

        if (collectedMirrors.isEmpty()) {
            return SourceResult(status = lastStatus)
        }

        val orderedMirrors = collectedMirrors.withIndex()
            .sortedBy { (idx, mirror) ->
                VodMediaCache.vodMirrorPriorityKey(mirror.url, mirror.cdnType) * 1000 + idx
            }
            .map { it.value }

        val primary = orderedMirrors.first()
        val lowUrl = primary.url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
        val mime = when {
            lowUrl.endsWith(".m3u8") -> "application/x-mpegurl"
            lowUrl.endsWith(".mp4") -> "video/mp4"
            lowUrl.endsWith(".ts") -> "video/mp2t"
            else -> null
        }

        return SourceResult(
            ok = true,
            source = primary.url,
            headers = primary.headers,
            backups = orderedMirrors.drop(1),
            status = "Ranger: fuente VOD autorizada recibida.",
            mimeType = mime,
            cdnType = primary.cdnType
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
            val cleanContentId = contentId.trim()
            require(cleanContentId.isNotEmpty()) { "Video sin sesión válida." }

            val s = sessionMutex.withLock { bootstrapLocked(forceNew = false) }
            val cacheKey = "$cleanContentId:${seriesContentId.orEmpty()}"
            val now = System.currentTimeMillis()
            val data = if (!force) {
                vodPlayCache[cacheKey]?.takeIf { now - it.atMs < PLAY_TTL_MS }?.value
            } else {
                null
            } ?: run {
                val payload = identityPayload(s).apply {
                    put("columnId", -1)
                    put("contentId", cleanContentId)
                    put(
                        "seriesContentId",
                        if (seriesContentId.isNullOrBlank()) JSONObject.NULL else seriesContentId.trim()
                    )
                    put("type", "1")
                    put("startTime", 0)
                    put("authType", JSONObject.NULL)
                    put("episodeNumberList", JSONObject.NULL)
                }
                apiPost(
                    portalHosts = s.portalHosts,
                    keyBase64 = s.keyBase64,
                    common = s.common,
                    route = "/api/portalCore/v10/startPlayVOD",
                    payload = payload
                ).also { fetched ->
                    vodPlayCache[cacheKey] = CachedEntry(now, fetched)
                }
            }

            val episodes = data.optJSONArray("episodeList")
                ?: throw LivePortalException("vod_empty", "Video autorizado sin fuentes reconocidas.")
            var chosenEpisode: JSONObject? = null
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                if (jsonText(ep, "programContentId") == cleanContentId) {
                    chosenEpisode = ep
                    break
                }
            }
            if (chosenEpisode == null && episodes.length() > 0) {
                chosenEpisode = episodes.optJSONObject(0)
            }
            val episode = chosenEpisode
                ?: throw LivePortalException("vod_empty", "Video autorizado sin fuentes reconocidas.")

            val rawTracks = mutableListOf<JSONObject>()
            val groups = episode.optJSONArray("totalMovieList")
            if (groups != null) {
                for (g in 0 until groups.length()) {
                    val movies = groups.optJSONObject(g)?.optJSONArray("movieList") ?: continue
                    for (m in 0 until movies.length()) {
                        val movie = movies.optJSONObject(m) ?: continue
                        val code = jsonText(movie, "contentId")
                        val licArr = movie.optJSONArray("licenseList")
                        if (code.isNotEmpty() && licArr != null && licArr.length() > 0) {
                            rawTracks += movie
                        }
                    }
                }
            }
            if (rawTracks.isEmpty()) {
                throw LivePortalException("vod_no_tracks", "El servicio no devolvió fuentes autorizadas para este video.")
            }

            val ranked = rankVodTracks(rawTracks, preferredHeight)
            val chosenIdx = if (trackIndex != null && trackIndex in ranked.indices) trackIndex else 0
            val chosenTrack = ranked[chosenIdx]
            val chosenCode = jsonText(chosenTrack, "contentId")
            val licenses = chosenTrack.optJSONArray("licenseList")
                ?: throw LivePortalException("vod_no_license", "El servicio no devolvió licencia de reproducción.")

            var resolved: SourceResult? = null
            var lastStatus = "El servicio no devolvió fuentes autorizadas para este video."
            for (l in 0 until licenses.length()) {
                val licObj = licenses.optJSONObject(l) ?: continue
                val license = jsonText(licObj, "license")
                val tag = jsonText(licObj, "tag")
                if (license.isEmpty()) continue

                val attempt = resolveRangerVod(
                    s = s,
                    code = chosenCode,
                    license = license,
                    tag = tag,
                    forceSlbRefresh = force && l == 0
                )
                if (attempt.ok && attempt.source.isNotEmpty()) {
                    resolved = attempt
                    break
                }
                if (attempt.status.isNotEmpty()) {
                    lastStatus = attempt.status
                }
            }

            val okRes = resolved ?: throw LivePortalException("vod_resolve", lastStatus)
            val variants = ranked.mapIndexed { idx, tr ->
                val h = extractVodTrackHeight(tr)
                val codec = tr.optString("encodeFormat", "").trim().uppercase(Locale.ROOT).ifEmpty { "H264" }
                val audio = tr.optString("audioInfo", "").trim().ifEmpty { "Latino" }
                val qLabel = tr.optString("quality", "").trim()
                val displayHeight = if (h > 0) "${h}p" else qLabel.ifEmpty { "HD" }
                StreamQualityVariant(
                    label = "$displayHeight · $codec ($audio)",
                    heightPx = h.coerceAtLeast(360),
                    streamUrl = if (idx == chosenIdx) okRes.source else "",
                    headers = if (idx == chosenIdx) okRes.headers else emptyMap(),
                    trackIndex = idx,
                    audioInfo = audio,
                    codec = codec
                )
            }
            val subtitles = parseVodSubtitles(episode = episode, playRoot = data, track = chosenTrack)

            ResolvedStream(
                url = okRes.source,
                headers = okRes.headers,
                mimeType = okRes.mimeType,
                qualityVariants = variants,
                selectedTrackIndex = chosenIdx,
                subtitles = subtitles,
                backupUrls = okRes.backups,
                sourceLabel = if (okRes.cdnType == "1") "SLB Tipo 1" else "VOD HD",
                cdnType = okRes.cdnType
            )
        }.also {
            if (it.exceptionOrNull() is CancellationException) throw it.exceptionOrNull()!!
        }
    }

    fun invalidateChannelsCache(columnId: Int? = null) {
        synchronized(cacheLock) {
            val s = session ?: return
            if (columnId == null) {
                s.channelsByColumn.clear()
            } else {
                s.channelsByColumn.remove(columnId)
            }
        }
    }
}

package cu.mitvplus.raat.data.portal

import android.content.Context
import cu.mitvplus.raat.data.M3uAndCatalogParser
import cu.mitvplus.raat.data.model.BackupStreamUrl
import cu.mitvplus.raat.data.model.LiveCategoryInfo
import cu.mitvplus.raat.data.model.LiveChannel
import cu.mitvplus.raat.data.model.ResolvedStream
import cu.mitvplus.raat.data.model.StreamQualityVariant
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
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Exact Kotlin port of XuperSwitch 0.14.1's Live TV subsystem (`source/service.cpp`):
 * - Uses XuperSwitch config (`apk_version = "43404"`, `manifest_version = "43500"`,
 *   `app_id = "com.android.msandroid"`, `portal_hosts = [fuxok.nguvmqhpk.com, mptec.dhkrxuzcy.com]`).
 * - Maintains an isolated Live TV session (`xuper_switch_device_state.json`) with atomic writes
 *   so VOD (`MagisPortalClient` `APK_VERSION = "49920"`) remains completely untouched.
 * - Resolves live channels via `v4/startPlayLive` -> `v15/getSlbInfo` -> `/slb/v9/live`
 *   with exact `cdn_type` (including `cdn_type == "1"` path rewriting to `/live/<code>.ts|.mp4`)
 *   and `tag` matching, `Ranger-Id`, original-resource `Content-Auth`, and `Pragma: akamai-x-cache-on`.
 */
class XuperSwitchLiveClient(
    private val context: Context? = null,
    baseHttpClient: OkHttpClient = DnsXResolver.portalOkHttpClient()
) {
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

    @Volatile
    private var session: ServiceSession? = null

    @Volatile
    private var cachedCategories: List<LiveCategoryInfo>? = null

    @Volatile
    private var lastStatus: String = ""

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
        rangerId: String = ""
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
            if (XuperRangerCodec.isValidHeaderValue(XuperRangerCodec.APK_VERSION)) {
                builder.header("apkVer", XuperRangerCodec.APK_VERSION)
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
                if (XuperRangerCodec.isValidHeaderValue(XuperRangerCodec.APK_VERSION)) {
                    builder.header("App-Version", XuperRangerCodec.APK_VERSION)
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
                    val title = cleanTitle(item)
                    if (M3uAndCatalogParser.isProhibitedAdultText(title)) continue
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

    private fun resolveRangerLive(
        s: ServiceSession,
        code: String,
        license: String,
        tag: String,
        cdnType: String,
        format: String
    ): SourceResult {
        if (code.isEmpty() || code.length > 8192 || !XuperRangerCodec.isValidHeaderValue(license)) {
            return SourceResult(status = "Ranger: fuente sin identificador o licencia válida.")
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

        val metadata = try {
            apiPost(
                portalHosts = s.portalHosts,
                keyBase64 = s.keyBase64,
                common = s.common,
                route = "/api/portalCore/v15/getSlbInfo",
                payload = slbPayload
            )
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

        var lastStatus = "Ranger: no hay una ruta CDN compatible con la licencia de esta fuente."

        // Exact XuperSwitch server-order loop:
        // matches tag == "live" AND (cdnType.isEmpty() || cdn.cdn_type == cdnType) AND entry.tag == tag.
        for (i in 0 until cdns.length()) {
            val cdn = cdns.optJSONObject(i) ?: continue
            val itemCdnType = jsonText(cdn, "cdn_type")
            if (jsonText(cdn, "tag") != XuperRangerCodec.RangerMode.LIVE.businessTag) continue
            if (cdnType.isNotEmpty() && itemCdnType != cdnType) continue

            val auths = cdn.optJSONArray("url_list") ?: continue
            for (j in 0 until auths.length()) {
                val entry = auths.optJSONObject(j) ?: continue
                if (jsonText(entry, "tag") != tag) continue
                val auth = jsonText(entry, "url")
                if (!XuperRangerCodec.isValidHeaderValue(auth)) continue

                val encoded = XuperRangerCodec.rangerEncode(
                    seed = s.keyBase64,
                    mode = XuperRangerCodec.RangerMode.LIVE,
                    plain = auth,
                    response = false
                ) ?: run {
                    lastStatus = "Ranger: no se pudo preparar la solicitud CDN."
                    continue
                }

                val endpoint = XuperRangerCodec.slbUrl(
                    baseInput = jsonText(cdn, "main_addr"),
                    mode = XuperRangerCodec.RangerMode.LIVE,
                    encoded = encoded
                ) ?: run {
                    lastStatus = "Ranger: servidor de resolución incompatible (HTTP/HTTPS requerido)."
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

                val bodyResult = executeRequest(url = endpoint, postBody = null, rangerId = rangerId)
                val body = bodyResult.getOrElse { err ->
                    lastStatus = "Ranger/CDN: ${err.message}"
                    continue
                }

                val plain = XuperRangerCodec.rangerDecode(
                    seed = s.keyBase64,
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

                val decoded = runCatching { JSONObject(plain) }.getOrNull() ?: continue
                val servers = decoded.optJSONArray("servers") ?: continue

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
                        "App" to s.appId,
                        "App-Version" to s.apkVersion,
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
                        backupList += BackupStreamUrl(url = playbackSource, headers = headers)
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

    suspend fun resolveLive(
        channelCode: String,
        trackIndex: Int? = null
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

            val data = apiPost(
                portalHosts = s.portalHosts,
                keyBase64 = s.keyBase64,
                common = s.common,
                route = "/api/portalCore/v4/startPlayLive",
                payload = payload
            )

            val addresses = data.optJSONArray("liveAddressList")
                ?: throw LivePortalException("no_addresses", "Fuente de TV no disponible.")
            if (addresses.length() == 0) {
                throw LivePortalException("no_addresses", "Fuente de TV no disponible.")
            }

            val variantLabels = (0 until addresses.length()).map { idx -> "Fuente ${idx + 1}" }
            val targetIndices = if (trackIndex != null) {
                if (trackIndex !in 0 until addresses.length()) {
                    throw LivePortalException("bad_variant", "Fuente de TV no disponible.")
                }
                listOf(trackIndex)
            } else {
                // Prioritize cdn_type == "1" first if multiple entries exist, preserving server order otherwise.
                (0 until addresses.length()).sortedBy { idx ->
                    val addr = addresses.optJSONObject(idx)
                    if (jsonText(addr, "cdnType") == "1") 0 else 1
                }
            }

            var lastErrStatus = "Ranger: no se recibió una URL directa ni una licencia utilizable."
            for (idx in targetIndices) {
                val address = addresses.optJSONObject(idx) ?: continue
                val code = jsonText(address, "playCode")
                val license = jsonText(address, "license")
                val tag = jsonText(address, "tag")
                val cdnType = jsonText(address, "cdnType")
                val format = jsonText(address, "AVFormat")

                val res: SourceResult = if (license.isNotEmpty()) {
                    resolveRangerLive(
                        s = s,
                        code = code,
                        license = license,
                        tag = tag,
                        cdnType = cdnType,
                        format = format
                    )
                } else if (XuperRangerCodec.isValidSource(code) &&
                    (code.startsWith("https://") || code.startsWith("http://"))
                ) {
                    val lowUrl = code.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
                    SourceResult(
                        ok = true,
                        source = code,
                        headers = emptyMap(),
                        status = "Fuente autorizada recibida.",
                        mimeType = when {
                            lowUrl.endsWith(".m3u8") -> "application/x-mpegurl"
                            lowUrl.endsWith(".mp4") -> "video/mp4"
                            lowUrl.endsWith(".ts") -> "video/mp2t"
                            else -> null
                        }
                    )
                } else {
                    continue
                }

                if (!res.ok || res.source.isEmpty()) {
                    if (res.status.isNotEmpty()) lastErrStatus = res.status
                    continue
                }

                val variants = variantLabels.mapIndexed { vIdx, label ->
                    StreamQualityVariant(
                        label = label,
                        heightPx = 0,
                        streamUrl = if (vIdx == idx) res.source else "portal:$cleanCode",
                        headers = if (vIdx == idx) res.headers else emptyMap(),
                        trackIndex = vIdx
                    )
                }

                return@runCatching ResolvedStream(
                    url = res.source,
                    headers = res.headers,
                    mimeType = res.mimeType,
                    qualityVariants = if (variants.size > 1) variants else emptyList(),
                    selectedTrackIndex = idx,
                    backupUrls = res.backups,
                    sourceLabel = if (res.cdnType == "1") "SLB Tipo 1" else "TV en vivo"
                )
            }

            throw LivePortalException("live_resolve", lastErrStatus)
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

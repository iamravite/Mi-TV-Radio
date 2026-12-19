package cu.mitvplus.raat.data.youtube

import cu.mitvplus.raat.util.CubaTimeUtils
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object YouTubeFilter {

    private val AD_HOST_OR_PATH_PATTERNS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googleads.g.doubleclick.net",
        "adservice.google",
        "/pagead/",
        "/ptracking",
        "ad_break",
        "&oad=",
        "?oad=",
        "&ctier=l",
        "&adformat="
    )

    private val SHORTS_TAG_REGEX = Regex("(^|\\s)#shorts?(\\b|$)|(^|\\s)#reels?(\\b|$)", RegexOption.IGNORE_CASE)
    private val ISO_TIMESTAMP_REGEX = Regex("""^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})?$""")
    private val ISO_DATE_ONLY_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val DMY_DATE_REGEX = Regex("""^(\d{1,2})[/-](\d{1,2})[/-](\d{4})$""")
    private val RELATIVE_UNIT_REGEX = Regex(
        """(\d+|un|una|a|an)\s+(segundos?|segs?|seconds?|secs?|minutos?|mins?|minutes?|horas?|hrs?|hours?|dias?|days?|semanas?|weeks?|meses?|mes|months?|anos?|years?|s|m|h|d|w)\b"""
    )
    private val NAMED_MONTH_DAY_FIRST_REGEX = Regex("""\b(\d{1,2})\s+(?:de\s+)?([a-z]{3,12})\s+(?:de\s+)?(\d{4})\b""")
    private val NAMED_MONTH_MONTH_FIRST_REGEX = Regex("""\b([a-z]{3,12})\s+(\d{1,2})\s+(\d{4})\b""")
    private val UTC_TZ = TimeZone.getTimeZone("UTC")
    private val ISO_DATETIME_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = UTC_TZ
            isLenient = false
        }
    }
    private val ISO_DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = CubaTimeUtils.CUBA_TIMEZONE
            isLenient = false
        }
    }
    private val DD_MM_YYYY_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("dd-MM-yyyy", Locale.US).apply {
            timeZone = CubaTimeUtils.CUBA_TIMEZONE
        }
    }
    private val NAMED_MONTH_MAP = mapOf(
        "ene" to 0, "enero" to 0, "jan" to 0, "january" to 0,
        "feb" to 1, "febrero" to 1, "february" to 1,
        "mar" to 2, "marzo" to 2, "march" to 2,
        "abr" to 3, "abril" to 3, "apr" to 3, "april" to 3,
        "may" to 4, "mayo" to 4,
        "jun" to 5, "junio" to 5, "june" to 5,
        "jul" to 6, "julio" to 6, "july" to 6,
        "ago" to 7, "agosto" to 7, "aug" to 7, "august" to 7,
        "sep" to 8, "sept" to 8, "septiembre" to 8, "september" to 8,
        "oct" to 9, "octubre" to 9, "october" to 9,
        "nov" to 10, "noviembre" to 10, "november" to 10,
        "dic" to 11, "diciembre" to 11, "dec" to 11, "december" to 11
    )

    fun isShortOrReelUrl(url: String?): Boolean {
        val clean = url?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return false
        return clean.contains("/shorts/") ||
            clean.contains("/shorts?") ||
            clean.contains("/reel/") ||
            clean.contains("reelwatchendpoint")
    }

    fun isVerticalDimensions(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        // Normal 16:9 is ~1.77, 4:3 is 1.33. Reject portrait / square-vertical (< 1.2)
        val ratio = width.toFloat() / height.toFloat()
        return height > width || ratio < 1.2f
    }

    fun isNormal16by9Video(
        videoId: String,
        title: String,
        navigationUrl: String = "",
        overlayStyle: String = "",
        isShortEndpoint: Boolean = false,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        isLive: Boolean = false
    ): Boolean {
        if (videoId.isBlank() || title.isBlank()) return false
        if (isShortEndpoint) return false
        if (overlayStyle.equals("SHORTS", ignoreCase = true)) return false
        if (overlayStyle.equals("REELS", ignoreCase = true)) return false
        if (isShortOrReelUrl(navigationUrl)) return false
        if (SHORTS_TAG_REGEX.containsMatchIn(title)) return false
        // Note: Standard YouTube feed/browse thumbnails for normal 16:9 videos are 16:9 (e.g. 336x188, 1280x720).
        // YouTube Shorts in feeds sometimes use 405x720 or 270x480 portrait thumbnails.
        if (thumbnailWidth > 0 && thumbnailHeight > 0 && isVerticalDimensions(thumbnailWidth, thumbnailHeight)) {
            return false
        }
        // Upcoming premieres/waiting rooms without duration when not live are skipped only if tagged Shorts;
        // live streams are allowed ONLY when horizontal/16:9 (which passed vertical check above).
        if (isLive && thumbnailWidth > 0 && thumbnailHeight > 0 && isVerticalDimensions(thumbnailWidth, thumbnailHeight)) {
            return false
        }
        return true
    }

    fun isAdOrTrackingUrl(url: String?): Boolean {
        val clean = url?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return true
        return AD_HOST_OR_PATH_PATTERNS.any { clean.contains(it) }
    }

    fun stripAdFields(playerJson: JSONObject): JSONObject {
        playerJson.remove("adPlacements")
        playerJson.remove("playerAds")
        playerJson.remove("adSlots")
        playerJson.remove("adBreakHeartbeatParams")
        return playerJson
    }

    fun parseSponsorSegmentsJson(rawJson: String): List<SponsorSegment> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            val segments = mutableListOf<SponsorSegment>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val segArr = obj.optJSONArray("segment") ?: continue
                if (segArr.length() < 2) continue
                val startSec = segArr.optDouble(0, -1.0)
                val endSec = segArr.optDouble(1, -1.0)
                if (startSec < 0.0 || endSec <= startSec) continue
                val startMs = (startSec * 1000.0).toLong()
                val endMs = (endSec * 1000.0).toLong()
                if (endMs - startMs < 400L) continue
                segments += SponsorSegment(
                    startMs = startMs,
                    endMs = endMs,
                    category = obj.optString("category", "sponsor"),
                    uuid = obj.optString("UUID", "")
                )
            }
            segments.sortedBy { it.startMs }
        }.getOrDefault(emptyList())
    }

    fun scoreSearchRelevance(
        video: YouTubeVideoItem,
        query: String,
        innerTubeOrderIndex: Int
    ): Int {
        val normQuery = normalizeForSearch(query)
        val tokens = normQuery.split(' ').filter { it.length >= 2 }
        if (tokens.isEmpty()) return (1000 - innerTubeOrderIndex).coerceAtLeast(1)

        val normTitle = normalizeForSearch(video.title)
        val normChannel = normalizeForSearch(video.channelName)
        var score = (200 - innerTubeOrderIndex * 6).coerceAtLeast(0)

        if (normTitle.contains(normQuery)) {
            score += 400
        }
        if (normChannel.contains(normQuery)) {
            score += 220
        }

        var matchedTokens = 0
        for (token in tokens) {
            if (normTitle.contains(token)) {
                score += 90
                matchedTokens++
            } else if (normChannel.contains(token)) {
                score += 55
                matchedTokens++
            } else if (normalizeForSearch(video.description).contains(token)) {
                score += 20
                matchedTokens++
            }
        }

        if (tokens.size >= 2 && matchedTokens == tokens.size) {
            score += 180
        }
        // Slight preference for actual 16:9 VOD or active live with reasonable metadata
        if (matchedTokens == 0 && innerTubeOrderIndex > 5) {
            score -= 120
        }
        return score
    }

    fun filterMostRelevantSearchResults(
        candidates: List<YouTubeVideoItem>,
        query: String,
        maxResults: Int = 18
    ): List<YouTubeVideoItem> {
        if (candidates.isEmpty()) return emptyList()
        val deduped = linkedMapOf<String, YouTubeVideoItem>()
        candidates.forEachIndexed { idx, video ->
            if (deduped.containsKey(video.videoId)) return@forEachIndexed
            val score = scoreSearchRelevance(video, query, idx)
            if (score > 40 || idx < 6) {
                deduped[video.videoId] = video.copy(relevanceScore = score)
            }
        }
        return deduped.values
            .sortedByDescending { it.relevanceScore }
            .take(maxResults)
    }

    fun parseDurationSeconds(durationText: String): Int {
        val clean = durationText.trim()
        if (clean.isEmpty() || clean.equals("LIVE", ignoreCase = true) || clean.equals("EN VIVO", ignoreCase = true)) {
            return 0
        }
        val parts = clean.split(':').mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    fun parseIsoTimestampMs(rawIso: String): Long {
        val clean = rawIso.trim()
        if (clean.isBlank()) return 0L
        val m = ISO_TIMESTAMP_REGEX.find(clean)
        if (m != null) {
            val baseStr = "${m.groupValues[1]}T${m.groupValues[2]}"
            val tzStr = m.groupValues[3]
            val sdf = requireNotNull(ISO_DATETIME_FORMAT.get())
            val baseMs = runCatching { sdf.parse(baseStr)?.time }.getOrNull() ?: return 0L
            val offsetMs = when {
                tzStr.isBlank() || tzStr == "Z" -> 0L
                else -> {
                    val norm = tzStr.replace(":", "")
                    val sign = if (norm.startsWith("-")) -1L else 1L
                    val hh = norm.substring(1, 3).toLongOrNull() ?: 0L
                    val mm = norm.substring(3, 5).toLongOrNull() ?: 0L
                    sign * ((hh * 60L) + mm) * 60_000L
                }
            }
            return baseMs - offsetMs
        }
        if (ISO_DATE_ONLY_REGEX.matches(clean)) {
            val sdf = requireNotNull(ISO_DATE_FORMAT.get())
            val dayStartMs = runCatching { sdf.parse(clean)?.time ?: 0L }.getOrDefault(0L)
            return if (dayStartMs > 0L) dayStartMs + 12L * 3_600_000L else 0L
        }
        return 0L
    }

    fun parsePublishedTimestampMs(
        publishedText: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val raw = publishedText.trim()
        if (raw.isEmpty()) return 0L

        val isoMs = parseIsoTimestampMs(raw)
        if (isoMs > 0L) return isoMs

        // Direct numeric dd-MM-yyyy or dd/MM/yyyy
        DMY_DATE_REGEX.find(raw)?.let { m ->
            val dd = m.groupValues[1].toIntOrNull() ?: 0
            val mm = m.groupValues[2].toIntOrNull() ?: 0
            val yyyy = m.groupValues[3].toIntOrNull() ?: 0
            if (dd in 1..31 && mm in 1..12 && yyyy in 1970..2100) {
                val cal = Calendar.getInstance(CubaTimeUtils.CUBA_TIMEZONE, Locale.US).apply {
                    isLenient = false
                    set(yyyy, mm - 1, dd, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val parsed = runCatching { cal.timeInMillis }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
        }

        val norm = normalizeForSearch(raw)
        if (norm.isEmpty()) return 0L
        if ("just now" in norm || "ahora" in norm || "momento" in norm || "recien" in norm) {
            return (nowMs - 15_000L).coerceAtLeast(1L)
        }
        if (norm == "hoy" || norm == "today" || " hoy" in norm || " today" in norm) {
            return nowMs
        }
        if (norm == "ayer" || norm == "yesterday" || " ayer" in norm || " yesterday" in norm) {
            return (nowMs - 86_400_000L).coerceAtLeast(1L)
        }

        // Spanish/English textual date e.g. "10 abr 2025", "10 de abril de 2025", "Apr 10, 2025"
        parseNamedMonthDateMs(norm)?.let { return it }

        val match = RELATIVE_UNIT_REGEX.find(norm)
        if (match != null) {
            val countToken = match.groupValues[1]
            val count = countToken.toLongOrNull() ?: 1L
            val unit = match.groupValues[2]
            val multiplierMs = when {
                unit.startsWith("seg") || unit.startsWith("sec") || unit == "s" -> 1_000L
                unit.startsWith("min") || unit == "m" -> 60_000L
                unit.startsWith("hor") || unit.startsWith("hour") || unit.startsWith("hr") || unit == "h" -> 3_600_000L
                unit.startsWith("dia") || unit.startsWith("day") || unit == "d" -> 86_400_000L
                unit.startsWith("sem") || unit.startsWith("week") || unit == "w" -> 7L * 86_400_000L
                unit.startsWith("mes") || unit.startsWith("month") -> 30L * 86_400_000L
                unit.startsWith("ano") || unit.startsWith("year") -> 365L * 86_400_000L
                else -> 0L
            }
            if (multiplierMs > 0L) {
                return (nowMs - count * multiplierMs).coerceAtLeast(1L)
            }
        }
        return 0L
    }

    private fun parseNamedMonthDateMs(norm: String): Long? {
        // Pattern 1: "10 (de) abr (de) 2025"
        val dayFirst = NAMED_MONTH_DAY_FIRST_REGEX.find(norm)
        if (dayFirst != null) {
            val day = dayFirst.groupValues[1].toIntOrNull()
            val month = NAMED_MONTH_MAP[dayFirst.groupValues[2]]
            val year = dayFirst.groupValues[3].toIntOrNull()
            if (day != null && month != null && year != null && day in 1..31 && year in 1970..2100) {
                val cal = Calendar.getInstance(CubaTimeUtils.CUBA_TIMEZONE, Locale.US).apply {
                    isLenient = false
                    set(year, month, day, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                return runCatching { cal.timeInMillis }.getOrNull()
            }
        }
        // Pattern 2: "apr 10 2025"
        val monthFirst = NAMED_MONTH_MONTH_FIRST_REGEX.find(norm)
        if (monthFirst != null) {
            val month = NAMED_MONTH_MAP[monthFirst.groupValues[1]]
            val day = monthFirst.groupValues[2].toIntOrNull()
            val year = monthFirst.groupValues[3].toIntOrNull()
            if (day != null && month != null && year != null && day in 1..31 && year in 1970..2100) {
                val cal = Calendar.getInstance(CubaTimeUtils.CUBA_TIMEZONE, Locale.US).apply {
                    isLenient = false
                    set(year, month, day, 12, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                return runCatching { cal.timeInMillis }.getOrNull()
            }
        }
        return null
    }

    fun effectivePublishedTimestampMs(
        video: YouTubeVideoItem,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        if (video.publishedTimestampMs > 0L) return video.publishedTimestampMs
        if (video.isLive) return nowMs
        return parsePublishedTimestampMs(video.publishedText, nowMs)
    }

    fun formatPublishedDateDdMmYyyy(
        video: YouTubeVideoItem,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val ts = effectivePublishedTimestampMs(video, nowMs)
        if (ts > 0L) {
            return requireNotNull(DD_MM_YYYY_FORMAT.get()).format(Date(ts))
        }
        return video.publishedText.trim()
    }

    fun formatDurationHoursMinutes(
        durationSeconds: Int,
        isLive: Boolean = false
    ): String {
        if (isLive || durationSeconds <= 0) return ""
        val totalMinutes = if (durationSeconds < 60) 1 else (durationSeconds / 60)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return String.format(Locale.US, "%dh:%02dm", hours, minutes)
    }

    private fun normalizeForSearch(raw: String): String =
        CubaTimeUtils.normalizeAsciiWords(raw)
}

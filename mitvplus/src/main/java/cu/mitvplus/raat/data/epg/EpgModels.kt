package cu.mitvplus.raat.data.epg

import cu.mitvplus.raat.util.CubaTimeUtils

data class EpgProgram(
    val channelId: String,
    val title: String,
    val startMs: Long,
    val stopMs: Long,
    val description: String = "",
    val category: String = ""
) {
    fun isAiringAt(epochMs: Long): Boolean = epochMs in startMs until stopMs

    fun progressAt(epochMs: Long): Float {
        val total = (stopMs - startMs).coerceAtLeast(1L)
        return ((epochMs - startMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    fun formatCubaTimeRange(): String = CubaTimeUtils.formatCubaRange12h(startMs, stopMs)
}

data class ChannelEpgGuide(
    val channelId: String,
    val matchedXmltvChannelId: String = "",
    val matchedDisplayName: String = "",
    val sourceUrl: String = "",
    val countryCode: String = "",
    val cachedAtMs: Long = 0L,
    val maxStopMs: Long = 0L,
    val programs: List<EpgProgram> = emptyList()
) {
    fun currentProgram(nowMs: Long = System.currentTimeMillis()): EpgProgram? {
        return programs.firstOrNull { it.isAiringAt(nowMs) }
    }

    fun nextProgram(nowMs: Long = System.currentTimeMillis()): EpgProgram? {
        val current = currentProgram(nowMs)
        return if (current != null) {
            programs.firstOrNull { it.startMs >= current.stopMs }
                ?: programs.firstOrNull { it.startMs > nowMs }
        } else {
            programs.firstOrNull { it.startMs > nowMs }
        }
    }

    fun effectiveMaxStopMs(): Long {
        return maxOf(maxStopMs, programs.maxOfOrNull { it.stopMs } ?: 0L)
    }

    fun isCacheValidAt(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (cachedAtMs <= 0L) return false
        if (programs.isEmpty()) {
            // Negative cache cooldown so missing channels are not polled repeatedly
            return (nowMs - cachedAtMs) < NEGATIVE_CACHE_RETRY_MS
        }
        val horizonMs = effectiveMaxStopMs()
        if (horizonMs <= nowMs) return false
        val hasCurrentOrFuture = programs.any { it.stopMs > nowMs }
        if (!hasCurrentOrFuture) return false
        // Keep cache for up to 7 days (1 week) or until within 12h of the end of the source horizon
        val ageMs = nowMs - cachedAtMs
        val remainingHorizonMs = horizonMs - nowMs
        return ageMs < ONE_WEEK_MS && (remainingHorizonMs >= HORIZON_REFRESH_MARGIN_MS || ageMs < MIN_RECHECK_INTERVAL_MS)
    }

    companion object {
        const val ONE_WEEK_MS: Long = 7L * 24L * 60L * 60L * 1000L
        const val HORIZON_REFRESH_MARGIN_MS: Long = 12L * 60L * 60L * 1000L
        const val MIN_RECHECK_INTERVAL_MS: Long = 12L * 60L * 60L * 1000L
        const val NEGATIVE_CACHE_RETRY_MS: Long = 12L * 60L * 60L * 1000L
    }
}

data class EpgSourceSpec(
    val id: String,
    val url: String,
    val countryCode: String,
    val defaultZoneId: String,
    val priority: Int = 0
)

data class EpgNowNextSummary(
    val nowTitle: String,
    val nextTitle: String,
    val nowTimeRangeCuba: String = "",
    val progressFraction: Float? = null,
    val description: String = ""
) {
    companion object {
        fun fromGuide(guide: ChannelEpgGuide?, nowMs: Long = System.currentTimeMillis()): EpgNowNextSummary? {
            if (guide == null) return null
            val current = guide.currentProgram(nowMs)
            val next = guide.nextProgram(nowMs)
            if (current == null && next == null) return null
            return EpgNowNextSummary(
                nowTitle = current?.title ?: next?.title.orEmpty(),
                nextTitle = next?.let { "${CubaTimeUtils.formatCubaShortTime(it.startMs)} · ${it.title}" }.orEmpty(),
                nowTimeRangeCuba = current?.formatCubaTimeRange().orEmpty(),
                progressFraction = current?.progressAt(nowMs),
                description = current?.description.orEmpty()
            )
        }
    }
}

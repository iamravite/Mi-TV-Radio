package cu.mitvplus.raat.data.epg

import cu.mitvplus.raat.data.model.LiveChannel
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/**
 * Low-memory streaming XMLTV parser supporting both plain `.xml` and `.xml.gz` streams.
 *
 * Streams top-to-bottom:
 * 1. Matches `<channel id="...">` definitions against [targetChannels] via [EpgChannelMatcher].
 * 2. As soon as `<programme>` starts, if zero target channels matched any `<channel>` in this guide,
 *    stops reading immediately to save bandwidth & CPU.
 * 3. Only parses & retains `<programme>` tags belonging to matched channels within `[windowStartMs, windowEndMs]`.
 */
object EpgXmltvParser {

    data class ParseResult(
        val guidesByChannelId: Map<String, ChannelEpgGuide>,
        val matchedChannelCount: Int,
        val totalChannelsScanned: Int
    )

    data class TargetEntry(
        val channel: LiveChannel,
        val signature: EpgChannelMatcher.ChannelSignature
    )

    private val XMLTV_TS_REGEX = Regex(
        """^\s*(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?(?:\s*(Z|[+-]\d{2}:?\d{2}))?\s*$""",
        RegexOption.IGNORE_CASE
    )

    fun parseXmltvTimestampToEpochMs(raw: String, fallbackZoneId: String = "UTC"): Long? {
        val m = XMLTV_TS_REGEX.matchEntire(raw) ?: return null
        val year = m.groupValues[1].toIntOrNull() ?: return null
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val day = m.groupValues[3].toIntOrNull() ?: return null
        val hour = m.groupValues[4].toIntOrNull() ?: return null
        val minute = m.groupValues[5].toIntOrNull() ?: return null
        val second = m.groupValues[6].toIntOrNull() ?: 0
        val rawOffset = m.groupValues[7].trim()

        val tz: TimeZone = when {
            rawOffset.equals("Z", ignoreCase = true) -> TimeZone.getTimeZone("GMT")
            rawOffset.isNotEmpty() -> {
                val normalized = if (rawOffset.contains(":")) rawOffset else {
                    rawOffset.substring(0, 3) + ":" + rawOffset.substring(3)
                }
                TimeZone.getTimeZone("GMT$normalized")
            }
            else -> TimeZone.getTimeZone(fallbackZoneId)
        }

        val cal = GregorianCalendar(tz).apply {
            isLenient = true
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun parseStreamForTargets(
        rawStream: InputStream,
        source: EpgSourceSpec,
        targetChannels: List<LiveChannel>,
        nowMs: Long = System.currentTimeMillis(),
        retentionHorizonMs: Long = ChannelEpgGuide.ONE_WEEK_MS,
        shouldContinue: () -> Boolean = { true }
    ): ParseResult {
        if (targetChannels.isEmpty()) {
            return ParseResult(emptyMap(), matchedChannelCount = 0, totalChannelsScanned = 0)
        }

        val targets = targetChannels.map { ch ->
            TargetEntry(channel = ch, signature = EpgChannelMatcher.buildChannelSignature(ch))
        }

        val buffered = BufferedInputStream(rawStream, 16 * 1024)
        buffered.mark(4)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val isGzipMagic = (b0 == 0x1F && b1 == 0x8B)
        val decodedStream: InputStream = if (isGzipMagic) GZIPInputStream(buffered, 16 * 1024) else buffered

        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        val parser = factory.newPullParser()
        parser.setInput(decodedStream, "UTF-8")

        val windowStartMs = nowMs - 2L * 60L * 60L * 1000L
        val windowEndMs = nowMs + retentionHorizonMs

        // For each target channel ID, keep the best matching xmltvChannelId & score
        data class BestChannelMatch(
            val xmltvId: String,
            val displayName: String,
            val countryCode: String,
            val score: Int
        )

        val bestMatchByTargetId = HashMap<String, BestChannelMatch>()
        val xmltvIdToTargetChannels = HashMap<String, MutableList<LiveChannel>>()
        val programsByTargetId = HashMap<String, MutableList<EpgProgram>>()
        var totalChannelsScanned = 0
        var seenFirstProgramme = false
        var programmeCounter = 0

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        if (!shouldContinue()) break
                        totalChannelsScanned++
                        val xmltvId = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                        val displayNames = mutableListOf<String>()
                        var depth = 1
                        while (depth > 0) {
                            val nextEv = parser.next()
                            when (nextEv) {
                                XmlPullParser.START_TAG -> {
                                    depth++
                                    if (depth == 2 && parser.name == "display-name") {
                                        val txt = readTextSafely(parser)
                                        if (txt.isNotEmpty()) displayNames += txt
                                        depth--
                                    }
                                }
                                XmlPullParser.END_TAG -> depth--
                                XmlPullParser.END_DOCUMENT -> break
                            }
                        }

                        if (xmltvId.isNotEmpty()) {
                            val candSig = EpgChannelMatcher.buildXmltvSignature(
                                xmltvId = xmltvId,
                                displayNames = displayNames,
                                sourceCountryHint = source.countryCode
                            )
                            for (target in targets) {
                                val score = EpgChannelMatcher.scoreMatch(target.signature, candSig)
                                if (score > 0) {
                                    val prev = bestMatchByTargetId[target.channel.id]
                                    if (prev == null || score > prev.score) {
                                        bestMatchByTargetId[target.channel.id] = BestChannelMatch(
                                            xmltvId = xmltvId,
                                            displayName = displayNames.firstOrNull().orEmpty().ifBlank { xmltvId },
                                            countryCode = candSig.countryCode.ifBlank { source.countryCode },
                                            score = score
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "programme" -> {
                        if (!seenFirstProgramme) {
                            seenFirstProgramme = true
                            // Build reverse map from winning xmltvId -> target channels
                            for ((targetChId, best) in bestMatchByTargetId) {
                                val ch = targets.firstOrNull { it.channel.id == targetChId }?.channel ?: continue
                                xmltvIdToTargetChannels.getOrPut(best.xmltvId) { mutableListOf() }.add(ch)
                            }
                            if (xmltvIdToTargetChannels.isEmpty()) {
                                // Zero target channels matched this XMLTV source -> stop streaming immediately
                                break
                            }
                        }

                        programmeCounter++
                        if (programmeCounter % 150 == 0 && !shouldContinue()) {
                            break
                        }

                        val chAttr = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                        val mappedTargets = xmltvIdToTargetChannels[chAttr]
                        if (mappedTargets.isNullOrEmpty()) {
                            skipCurrentElement(parser)
                        } else {
                            val startRaw = parser.getAttributeValue(null, "start").orEmpty()
                            val stopRaw = parser.getAttributeValue(null, "stop").orEmpty()
                            val startMs = parseXmltvTimestampToEpochMs(startRaw, source.defaultZoneId)
                            val parsedStopMs = parseXmltvTimestampToEpochMs(stopRaw, source.defaultZoneId)
                            val stopMs = parsedStopMs ?: startMs?.plus(60L * 60L * 1000L)

                            if (startMs == null || stopMs == null || stopMs <= windowStartMs || startMs >= windowEndMs) {
                                skipCurrentElement(parser)
                            } else {
                                var title = ""
                                var desc = ""
                                var category = ""
                                var depth = 1
                                while (depth > 0) {
                                    val nextEv = parser.next()
                                    when (nextEv) {
                                        XmlPullParser.START_TAG -> {
                                            depth++
                                            if (depth == 2) {
                                                when (parser.name) {
                                                    "title" -> {
                                                        val txt = readTextSafely(parser)
                                                        if (title.isEmpty() && txt.isNotEmpty()) title = txt
                                                        depth--
                                                    }
                                                    "desc" -> {
                                                        val txt = readTextSafely(parser)
                                                        if (desc.isEmpty() && txt.isNotEmpty()) desc = txt
                                                        depth--
                                                    }
                                                    "category" -> {
                                                        val txt = readTextSafely(parser)
                                                        if (category.isEmpty() && txt.isNotEmpty()) category = txt
                                                        depth--
                                                    }
                                                }
                                            }
                                        }
                                        XmlPullParser.END_TAG -> depth--
                                        XmlPullParser.END_DOCUMENT -> break
                                    }
                                }
                                if (title.isNotBlank()) {
                                    for (targetCh in mappedTargets) {
                                        programsByTargetId.getOrPut(targetCh.id) { mutableListOf() }.add(
                                            EpgProgram(
                                                channelId = targetCh.id,
                                                title = title,
                                                startMs = startMs,
                                                stopMs = stopMs,
                                                description = desc,
                                                category = category
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }

        val guides = HashMap<String, ChannelEpgGuide>()
        for ((targetChId, best) in bestMatchByTargetId) {
            val progs = programsByTargetId[targetChId]
                ?.sortedBy { it.startMs }
                ?.distinctBy { it.startMs }
                .orEmpty()
            if (progs.isNotEmpty()) {
                val maxStop = progs.maxOf { it.stopMs }
                guides[targetChId] = ChannelEpgGuide(
                    channelId = targetChId,
                    matchedXmltvChannelId = best.xmltvId,
                    matchedDisplayName = best.displayName,
                    sourceUrl = source.url,
                    countryCode = best.countryCode,
                    cachedAtMs = nowMs,
                    maxStopMs = maxStop,
                    programs = progs
                )
            }
        }

        return ParseResult(
            guidesByChannelId = guides,
            matchedChannelCount = guides.size,
            totalChannelsScanned = totalChannelsScanned
        )
    }

    private fun readTextSafely(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text.orEmpty())
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString().trim()
    }

    private fun skipCurrentElement(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }
}

package cu.mitvplus.raat.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object CubaTimeUtils {
    val CUBA_TIMEZONE: TimeZone = TimeZone.getTimeZone("GMT-4")

    fun formatCubaClock12h(epochMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("hh:mm a", Locale.US)
        sdf.timeZone = CUBA_TIMEZONE
        return sdf.format(Date(epochMs))
    }

    fun formatCubaShortTime(epochMs: Long): String {
        val sdf = SimpleDateFormat("h:mm a", Locale.US)
        sdf.timeZone = CUBA_TIMEZONE
        return sdf.format(Date(epochMs))
    }

    fun formatCubaRange12h(startMs: Long, stopMs: Long): String {
        return "${formatCubaShortTime(startMs)} - ${formatCubaShortTime(stopMs)}"
    }

    fun formatCubaDayShortTime(epochMs: Long): String {
        val sdf = SimpleDateFormat("EEE h:mm a", Locale("es", "CU"))
        sdf.timeZone = CUBA_TIMEZONE
        return sdf.format(Date(epochMs))
    }
}

package com.github.libretube.util

import com.github.libretube.api.obj.StreamItem
import java.time.LocalDate
import java.time.ZoneId

/**
 * fork: best-effort upload time of a playlist video, for sorting by upload date.
 * Remote items carry a timestamp; local playlist items keep only the text the source gave
 * (an ISO date or a relative "3 weeks ago" / "3 недели назад").
 */
object UploadDateParser {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    private val units = listOf(
        listOf("sec", "сек") to 1_000L,
        listOf("min", "мин") to MINUTE,
        listOf("hour", "hr", "час") to HOUR,
        listOf("day", "дн", "день", "сут") to DAY,
        listOf("week", "wk", "недел") to 7 * DAY,
        listOf("month", "мес") to 30 * DAY,
        listOf("year", "yr", "год", "лет") to 365 * DAY,
    )

    private val relative = Regex("""(\d+|an?\b|one\b)?\s*([a-zа-яё]+)""", RegexOption.IGNORE_CASE)

    fun millis(item: StreamItem): Long? {
        if (item.uploaded > 0) return item.uploaded
        val text = item.uploadedDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        runCatching {
            return LocalDate.parse(text.take(10)).atStartOfDay(ZoneId.systemDefault())
                .toInstant().toEpochMilli()
        }

        val lower = text.lowercase()
        if (lower.contains("yesterday") || lower.contains("вчера")) return System.currentTimeMillis() - DAY
        if (lower.contains("today") || lower.contains("сегодня") || lower.contains("just now")) {
            return System.currentTimeMillis()
        }
        for (match in relative.findAll(lower)) {
            val word = match.groupValues[2]
            val unit = (if (word == "mo") 30 * DAY else null)
                ?: units.firstOrNull { (names, _) -> names.any { word.startsWith(it) } }?.second
                ?: continue
            val amount = match.groupValues[1].toLongOrNull() ?: 1L
            return System.currentTimeMillis() - amount * unit
        }
        return null
    }
}

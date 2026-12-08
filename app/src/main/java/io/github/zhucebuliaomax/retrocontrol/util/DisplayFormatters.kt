package io.github.zhucebuliaomax.retrocontrol.util

import java.text.NumberFormat
import java.util.Locale

private class CachedTemperatureFormat(
    val locale: Locale,
    val format: NumberFormat,
)

private val temperatureFormatCache = ThreadLocal<CachedTemperatureFormat>()

fun formatTemperature(value: Double): String {
    val locale = Locale.getDefault()
    val cached = temperatureFormatCache.get()
    val number = if (cached != null && cached.locale == locale) {
        cached.format
    } else {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
            isGroupingUsed = false
        }.also { created ->
            temperatureFormatCache.set(CachedTemperatureFormat(locale, created))
        }
    }
    return "${number.format(value)}℃"
}

fun formatFanPercent(percent: Int): String = "${percent.coerceIn(0, 100)}%"

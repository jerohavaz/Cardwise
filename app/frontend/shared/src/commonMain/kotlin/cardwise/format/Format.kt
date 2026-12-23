package cardwise.format

import kotlin.math.abs
import kotlin.math.roundToLong

/** 1234.5 → "1.234,50 €" */
fun formatEuro(value: Double): String = "${amount(value)} €"

/** Lowest to highest price, e.g. "0,35 – 12.313,00 €"; a single price if both are the same. */
fun formatEuroRange(min: Double, max: Double): String =
    if (amount(min) == amount(max)) formatEuro(min) else "${amount(min)} – ${formatEuro(max)}"

/** 3.414 or -3.414 → "3,41 %"; the sign is shown by the arrow. */
fun formatPercent(value: Double): String = "${amount(abs(value))} %"

/** 1234.5 → "1.234,50" */
private fun amount(value: Double): String {
    val cents = (value * 100).roundToLong()
    val euros = (cents / 100).toString().reversed().chunked(3).joinToString(".").reversed()
    return "$euros,${(cents % 100).toString().padStart(2, '0')}"
}

/** "2026-12-18T06:00:00Z" → "18.12.2026"; anything else stays as it is. */
fun formatDate(timestamp: String): String {
    val parts = timestamp.take(10).split('-')
    return if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else timestamp
}

/** "2026-12-18T06:00:00Z" → "18.12." for chart labels. */
fun formatShortDate(timestamp: String): String = formatDate(timestamp).take(6)

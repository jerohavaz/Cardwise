package cardwise.card

import cardwise.api.generated.models.PriceSnapshot
import cardwise.api.generated.models.Variant
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** 1234.5 → "1.234,50 €" */
fun formatEuro(value: Double): String = "${amount(value)} €"

/** Lowest to highest price, e.g. "0,35 – 12.313,00 €"; a single price if both are the same. */
fun formatEuroRange(min: Double, max: Double): String =
    if (amount(min) == amount(max)) formatEuro(min) else "${amount(min)} – ${formatEuro(max)}"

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

/** The variant's Cardmarket trend price in euro, or null if there is none. */
fun Variant.trendPrice(): Double? = pricing?.cardmarket?.trend

/** Periods of the price chart; [Max] shows all stored prices. */
enum class PriceRange(val days: Int?) { Week(7), Month(30), Max(null) }

/** Trend prices of the last [range], oldest first; days without a price are left out. */
@OptIn(ExperimentalTime::class)
fun List<PriceSnapshot>.trendPoints(range: PriceRange): List<Double> {
    val days = range.days ?: return mapNotNull { it.pricing.trend }.reversed()
    val start = Clock.System.now() - days.days
    return filter { Instant.parse(it.fetchedAt) >= start }
        .mapNotNull { it.pricing.trend }
        .reversed()
}

/** Change from the first to the last price in percent, or null with fewer than two prices. */
fun priceChange(points: List<Double>): Double? =
    if (points.size < 2) null else (points.last() - points.first()) / points.first() * 100

/** 3.414 or -3.414 → "3,41 %"; the sign is shown by the arrow. */
fun formatPercent(value: Double): String = "${amount(abs(value))} %"

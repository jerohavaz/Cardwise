package cardwise.card

import cardwise.api.generated.models.PriceSnapshot
import cardwise.api.generated.models.Variant
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The variant's Cardmarket trend price in euro, or null if there is none. */
fun Variant.trendPrice(): Double? = pricing?.cardmarket?.trend

/** Periods of the price chart; [Max] shows all stored prices. */
enum class PriceRange(val days: Int?) { Week(7), Month(30), Max(null) }

/** Snapshots of the last [range] that have a trend price, oldest first. */
@OptIn(ExperimentalTime::class)
fun List<PriceSnapshot>.inRange(range: PriceRange): List<PriceSnapshot> {
    val priced = filter { it.pricing.trend != null }.reversed()
    val days = range.days ?: return priced
    val start = Clock.System.now() - days.days
    return priced.filter { Instant.parse(it.fetchedAt) >= start }
}

/** Change from the first to the last price in percent, or null with fewer than two prices. */
fun priceChange(points: List<Double>): Double? =
    if (points.size < 2) null else (points.last() - points.first()) / points.first() * 100

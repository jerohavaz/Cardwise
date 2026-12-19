package cardwise.card

import cardwise.api.generated.models.Variant
import kotlin.math.roundToLong

/** 14.8 → "14,80 €" */
fun formatEuro(value: Double): String {
    val cents = (value * 100).roundToLong()
    return "${cents / 100},${(cents % 100).toString().padStart(2, '0')} €"
}

/** "2026-12-18T06:00:00Z" → "18.12.2026"; anything else stays as it is. */
fun formatDate(timestamp: String): String {
    val parts = timestamp.take(10).split('-')
    return if (parts.size == 3) "${parts[2]}.${parts[1]}.${parts[0]}" else timestamp
}

/** The variant's Cardmarket trend price in euro, or null if there is none. */
fun Variant.trendPrice(): Double? = pricing?.cardmarket?.trend

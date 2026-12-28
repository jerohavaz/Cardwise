package cardwise.card

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cardwise.ApiBaseUrl
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.PricelessCard
import cardwise.api.generated.models.PricelessVariant
import cardwise.api.generated.models.TradeThumbnail
import cardwise.api.generated.models.Variant
import cardwise.designsystem.components.CardArtwork
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.variant_holo
import cardwise.shared.generated.resources.variant_normal
import cardwise.shared.generated.resources.variant_reverse
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource

/** Small card image from the backend; the placeholder artwork while a card has no image. */
@Composable
fun CardThumbnail(card: CardResponse) = CardThumbnail(card.imageLow)

/** A card of a friend's collection, which comes without prices. */
@Composable
fun CardThumbnail(card: PricelessCard) = CardThumbnail(card.imageLow)

/** A card of a trade offer, small enough to show several in a row. */
@Composable
fun CardThumbnail(card: TradeThumbnail) = CardThumbnail(card.imageLow, width = 39.dp)

@Composable
private fun CardThumbnail(imagePath: String?, width: Dp = 56.dp) {
    CardArtwork(
        modifier = Modifier.width(width),
        cornerRadius = 4.dp,
        image = if (imagePath == null) null else {
            {
                AsyncImage(
                    model = ApiBaseUrl.trimEnd('/') + imagePath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        },
    )
}

/** "Set · Nr. · Variante", e.g. "Obsidianflammen · 125 · Reverse · Pokéball". */
@Composable
fun cardMeta(card: CardResponse, variant: Variant): String =
    "${card.data.set.name} · ${card.data.localId} · ${variantName(variant)}"

/** The same for a card of a friend's collection. */
@Composable
fun cardMeta(card: PricelessCard, variant: PricelessVariant): String =
    "${card.data.set.name} · ${card.data.localId} · ${variantName(variant)}"

/**
 * The variant's type followed by what sets it apart from the other variants of the card,
 * e.g. "Reverse · Pokéball" or "Normal · 1. Auflage". The backend sends these extras already named.
 */
@Composable
fun variantName(variant: Variant): String =
    variantName(variant.type, variant.subtype, variant.foil, variant.propertySize, variant.stamps)

/** The same for a variant of a friend's collection. */
@Composable
fun variantName(variant: PricelessVariant): String =
    variantName(variant.type, variant.subtype, variant.foil, variant.propertySize, variant.stamps)

@Composable
private fun variantName(type: String, subtype: String?, foil: String?, size: String?, stamps: List<String>?): String {
    val name = when (type) {
        "normal" -> stringResource(Res.string.variant_normal)
        "holo" -> stringResource(Res.string.variant_holo)
        "reverse" -> stringResource(Res.string.variant_reverse)
        else -> type.replaceFirstChar { it.uppercase() }
    }
    // Every card comes in the standard size, so only other sizes (Jumbo) are worth showing.
    val otherSize = size?.takeIf { !it.equals("Standard", ignoreCase = true) }
    val extras = listOfNotNull(subtype, foil, otherSize) + stamps.orEmpty()
    return (listOf(name) + extras.filter { it.isNotBlank() }).joinToString(" · ")
}

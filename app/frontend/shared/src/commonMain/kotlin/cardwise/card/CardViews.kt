package cardwise.card

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cardwise.ApiBaseUrl
import cardwise.api.generated.models.CardResponse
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
fun CardThumbnail(card: CardResponse) {
    val imagePath = card.imageLow
    CardArtwork(
        modifier = Modifier.width(56.dp),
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

/** "Set · Nr. · Variante", e.g. "Obsidianflammen · 125 · Holo". */
@Composable
fun cardMeta(card: CardResponse, variant: Variant): String =
    "${card.data.set.name} · ${card.data.localId} · ${variantLabel(variant.type)}"

@Composable
private fun variantLabel(type: String): String = when (type) {
    "normal" -> stringResource(Res.string.variant_normal)
    "holo" -> stringResource(Res.string.variant_holo)
    "reverse" -> stringResource(Res.string.variant_reverse)
    else -> type
}

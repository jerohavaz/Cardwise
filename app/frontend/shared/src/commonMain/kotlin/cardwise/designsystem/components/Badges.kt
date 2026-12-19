package cardwise.designsystem.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cardwise.designsystem.theme.CardwiseColors
import cardwise.designsystem.theme.CardwiseTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.rarity_common
import cardwise.shared.generated.resources.rarity_rare
import cardwise.shared.generated.resources.rarity_ultra
import cardwise.shared.generated.resources.rarity_legendary

enum class BadgeTone { Blue, Warning, Gold, Neutral, Success, Danger }

private fun CardwiseColors.badgeColors(tone: BadgeTone): Pair<Color, Color> = when (tone) {
    BadgeTone.Blue -> blueSoft to blue
    BadgeTone.Warning -> warningSoft to warning
    BadgeTone.Gold -> goldSoft to gold
    BadgeTone.Neutral -> neutralSoft to muted
    BadgeTone.Success -> successSoft to success
    BadgeTone.Danger -> dangerSoft to danger
}

/** Pill-shaped badge, e.g. for rarity, prices or trade status. */
@Composable
fun CardwiseBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: BadgeTone = BadgeTone.Blue,
) {
    val (container, content) = CardwiseTheme.colors.badgeColors(tone)
    Text(
        text = text,
        style = CardwiseTheme.typography.badge,
        color = content,
        modifier = modifier
            .background(container, CardwiseTheme.shapes.pill)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

/** Card rarity. Labels match the texts in the design. */
enum class Rarity(val label: StringResource, val tone: BadgeTone) {
    Common(Res.string.rarity_common, BadgeTone.Neutral),
    Rare(Res.string.rarity_rare, BadgeTone.Gold),
    Ultra(Res.string.rarity_ultra, BadgeTone.Gold),
    Legendary(Res.string.rarity_legendary, BadgeTone.Gold),
}

/** Small rarity badge for card tiles. */
@Composable
fun RarityTag(
    rarity: Rarity,
    modifier: Modifier = Modifier,
) = RarityTag(stringResource(rarity.label), modifier, rarity.tone)

/** Small rarity badge with the rarity as the catalog names it; long names are cut off. */
@Composable
fun RarityTag(
    text: String,
    modifier: Modifier = Modifier,
    tone: BadgeTone = BadgeTone.Neutral,
) {
    val (container, content) = CardwiseTheme.colors.badgeColors(tone)
    Text(
        text = text,
        style = CardwiseTheme.typography.badgeSmall,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(container, CardwiseTheme.shapes.xs)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

@Preview
@Composable
private fun BadgesPreview() = PreviewContainer {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BadgeTone.entries.forEach { CardwiseBadge(it.name, tone = it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Rarity.entries.forEach { RarityTag(it) }
    }
}

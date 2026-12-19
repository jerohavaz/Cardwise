package cardwise.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cardwise.designsystem.theme.CardwiseColorTheme

/** A few representative components, used to compare the color themes side by side. */
@Composable
private fun ThemeShowcase(theme: CardwiseColorTheme) = PreviewContainer(theme) {
    HeroBanner(
        eyebrow = "Neue Kollektion",
        title = "Entdecke das\nLumen-Set.",
        text = "Ein Universum aus Farben, Licht und Formen.",
        buttonText = "Set ansehen →",
        onButtonClick = {},
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CardTile("Auralith", "LV-001 · Lumen", "14,80 €", "Legendär", onClick = {}, onAdd = {}, modifier = Modifier.weight(1f))
        CardTile("Embera", "FR-011 · Feralis", "8,90 €", "Häufig", onClick = {}, onAdd = {}, modifier = Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BadgeTone.entries.forEach { CardwiseBadge(it.name, tone = it) }
    }
    ButtonVariant.entries.forEach { CardwiseButton(it.name, onClick = {}, variant = it) }
    MainNavigationBar(selected = MainTab.Pokedex, onSelect = {})
}

@Preview
@Composable
private fun GlacierThemePreview() = ThemeShowcase(CardwiseColorTheme.Glacier)

@Preview
@Composable
private fun MidnightThemePreview() = ThemeShowcase(CardwiseColorTheme.Midnight)

@Preview
@Composable
private fun AtelierThemePreview() = ThemeShowcase(CardwiseColorTheme.Atelier)

package cardwise.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cardwise.designsystem.theme.CardwiseColorTheme
import cardwise.designsystem.theme.CardwiseTheme

/**
 * Wraps component previews in the theme, the screen background and some padding.
 *
 * When a preview is deployed to a device ("Run Preview"), the content is kept clear
 * of the system bars and scrolls if it is taller than the screen. In the IDE preview
 * the insets are zero, so the rendering there is unchanged.
 */
@Composable
internal fun PreviewContainer(
    theme: CardwiseColorTheme = CardwiseColorTheme.Glacier,
    content: @Composable ColumnScope.() -> Unit,
) {
    CardwiseTheme(theme) {
        Column(
            Modifier
                .background(CardwiseTheme.colors.screen)
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

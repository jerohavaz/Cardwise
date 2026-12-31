package cardwise.designsystem.components

import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.icons.IconImage
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.collection_error_message
import cardwise.shared.generated.resources.collection_retry
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource

/** White surface with border. Base for panels like the PricePanel. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 15.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardwiseTheme.colors
    val shape = CardwiseTheme.shapes.card
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

/** Light blue info box. */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = CardwiseTheme.typography.label.copy(lineHeight = CardwiseTheme.typography.label.fontSize * 1.6),
        color = CardwiseTheme.colors.blue,
        modifier = modifier
            .fillMaxWidth()
            .background(CardwiseTheme.colors.blueSoft, CardwiseTheme.shapes.lg)
            .padding(13.dp),
    )
}

/** Row with title, subtitle and a value on the right. */
@Composable
fun ValueRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = CardwiseTheme.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = CardwiseTheme.typography.bodyStrong, color = colors.text)
            if (subtitle != null) {
                Text(subtitle, style = CardwiseTheme.typography.label, color = colors.muted, modifier = Modifier.padding(top = 5.dp))
            }
        }
        Text(value, style = CardwiseTheme.typography.section, color = colors.text)
    }
}

/** Tile showing a single stat. */
@Composable
fun StatCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = CardwiseTheme.colors
    val shape = CardwiseTheme.shapes.xl
    Column(
        modifier = modifier
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = 9.dp, vertical = 15.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = CardwiseTheme.typography.titleSmall, color = colors.text, textAlign = TextAlign.Center)
        Text(label, style = CardwiseTheme.typography.caption, color = colors.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
    }
}

/**
 * Round avatar with initials, gradient and optional online dot.
 *
 * @param imageUrl the user's profile picture; it covers the initials once it is loaded
 */
@Composable
fun Avatar(
    initials: String,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    gradient: List<Color> = AvatarGradients.Peach,
    online: Boolean = false,
    imageUrl: String? = null,
) {
    val colors = CardwiseTheme.colors
    Box(modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(Brush.linearGradient(gradient))
                .border(2.dp, Color.White.copy(alpha = 0.75f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initials,
                style = if (size >= 60.dp) CardwiseTheme.typography.title else CardwiseTheme.typography.labelStrong,
                color = colors.surface,
            )
            if (imageUrl != null) {
                AsyncImage(imageUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        if (online) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.29f)
                    .background(colors.online, CircleShape)
                    .border(2.dp, colors.surface, CircleShape),
            )
        }
    }
}

object AvatarGradients {
    val Peach = listOf(Color(0xFFEEAE8A), Color(0xFFB96391))
    val Blue = listOf(Color(0xFF8DB4FF), Color(0xFF266DFF))
    val Mint = listOf(Color(0xFF8EE3C2), Color(0xFF2C9C8D))
    val Lilac = listOf(Color(0xFFC9B2FF), Color(0xFF7A5CE0))
}

/**
 * A user's avatar in a list: their profile picture, or their initials without one.
 *
 * @param imageUrl full address of the profile picture; null if the user has none
 */
@Composable
fun UserAvatar(username: String, imageUrl: String?) {
    Avatar(initials = username.take(2).uppercase(), imageUrl = imageUrl)
}

/**
 * Row for a person, e.g. a friend, a friend request or a search result:
 * avatar, name, subtitle and an optional action on the right. [details] follow below in the same panel.
 */
@Composable
fun PersonRow(
    name: String,
    subtitle: String?,
    avatar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    details: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = CardwiseTheme.colors
    Panel(modifier, contentPadding = 12.dp, onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            avatar()
            Column(Modifier.weight(1f)) {
                Text(name, style = CardwiseTheme.typography.labelStrong, color = colors.text)
                if (subtitle != null) {
                    Text(subtitle, style = CardwiseTheme.typography.caption, color = colors.muted, modifier = Modifier.padding(top = 4.dp))
                }
            }
            trailing?.invoke()
        }
        details?.invoke(this)
    }
}

/**
 * Row of a menu inside a [Panel] without padding: icon, title and an arrow, e.g. "Profil bearbeiten  >".
 *
 * @param detail the current value in small under the title, e.g. the email address; null for none
 */
@Composable
fun SettingsRow(title: String, icon: CardwiseIcon, onClick: () -> Unit, detail: String? = null) {
    val colors = CardwiseTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconImage(icon, tint = colors.blue, size = 18.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = CardwiseTheme.typography.labelStrong, color = colors.text)
            if (detail != null) {
                Text(detail, style = CardwiseTheme.typography.caption, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconImage(CardwiseIcon.ChevronRight, tint = colors.muted, size = 16.dp)
    }
}

/** Empty state, e.g. when a list has no items. */
@Composable
fun EmptyState(
    icon: CardwiseIcon,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = CardwiseTheme.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 36.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(48.dp).background(colors.blueSoft, CardwiseTheme.shapes.lg), contentAlignment = Alignment.Center) {
            IconImage(icon, tint = colors.blue, size = 22.dp)
        }
        Text(title, style = CardwiseTheme.typography.section, color = colors.text, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Text(message, style = CardwiseTheme.typography.label, color = colors.muted, textAlign = TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = 8.dp)) { action() }
    }
}

/** Shown in place of a list that could not be loaded, with a button to try again. */
@Composable
fun ErrorState(icon: CardwiseIcon, title: String, onRetry: () -> Unit) {
    EmptyState(
        icon = icon,
        title = title,
        message = stringResource(Res.string.collection_error_message),
        action = {
            CardwiseButton(
                text = stringResource(Res.string.collection_retry),
                onClick = onRetry,
                variant = ButtonVariant.Soft,
            )
        },
    )
}

/**
 * Action bar fixed above the navigation bar with a soft gradient on top.
 *
 * @param bottomSpace room below the bar; smaller on pages that hide the navigation bar while scrolling
 */
@Composable
fun BoxScope.StickyActionBar(
    modifier: Modifier = Modifier,
    bottomSpace: Dp = NavBarSpace,
    content: @Composable () -> Unit,
) {
    val screen = CardwiseTheme.colors.screen
    Box(
        modifier = modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to screen.copy(alpha = 0f), 0.09f to screen))
            .padding(top = 26.dp, bottom = bottomSpace),
    ) {
        content()
    }
}

@Preview
@Composable
private fun SurfacesPreview() = PreviewContainer {
    StatCard("14", "Karten")
    InfoBanner("Demo-Marktpreise: Die Werte sind illustrative Beispieldaten.")
    Panel {
        ValueRow("Letzter beobachteter Preis", "14,80 €", subtitle = "Simulierter Richtwert")
    }
    Avatar("MC", online = true)
    Panel(contentPadding = 0.dp) {
        SettingsRow("Profil bearbeiten", CardwiseIcon.Pencil, onClick = {})
    }
    PersonRow(
        name = "Mira Chen",
        subtitle = "@miracollects",
        avatar = { Avatar("MC") },
        onClick = {},
        trailing = { CircleIconButton(CardwiseIcon.ChevronRight, onClick = {}, contentDescription = null) },
    )
    PersonRow(
        name = "Lina Roth",
        subtitle = "@linaverse",
        avatar = { Avatar("LR", gradient = AvatarGradients.Lilac) },
        trailing = { CardwiseButton("Anfrage senden", onClick = {}, variant = ButtonVariant.Soft, icon = CardwiseIcon.Plus) },
    )
    EmptyState(CardwiseIcon.Search, "Keine Karten gefunden", "Passe deine Suche oder die Filter an.")
}

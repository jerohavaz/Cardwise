package cardwise.scan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardAspectRatio
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.Panel
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.scan_capture
import cardwise.shared.generated.resources.scan_captured
import cardwise.shared.generated.resources.scan_denied_message
import cardwise.shared.generated.resources.scan_denied_title
import cardwise.shared.generated.resources.scan_hint
import cardwise.shared.generated.resources.scan_manual
import cardwise.shared.generated.resources.scan_retry
import cardwise.shared.generated.resources.scan_title
import cardwise.shared.generated.resources.scan_unavailable_message
import cardwise.shared.generated.resources.scan_unavailable_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Dark background behind the camera, as in the design (also in light mode). */
private val ViewfinderBackground = Color(0xFF111E38)

/**
 * Takes a still photo of a card. The photo stays in memory and is shown until the user takes a new one;
 * card recognition (#35) continues from here.
 */
@Composable
fun ScanScreen(onBack: () -> Unit) {
    var takePhoto by remember { mutableStateOf<(suspend () -> ImageBitmap)?>(null) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<CameraError?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        BackHeader(title = stringResource(Res.string.scan_title), onBack = onBack)
        when (val problem = error) {
            null -> {
                Viewfinder(
                    photo = photo,
                    onReady = { takePhoto = it },
                    onError = { error = it },
                    modifier = Modifier.padding(top = 12.dp, bottom = 9.dp),
                )
                if (photo == null) {
                    CardwiseButton(
                        text = stringResource(Res.string.scan_capture),
                        onClick = {
                            val take = takePhoto ?: return@CardwiseButton
                            scope.launch {
                                try {
                                    photo = take()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    // The preview keeps running, so the user can simply try again.
                                }
                            }
                        },
                        icon = CardwiseIcon.Camera,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    CardwiseButton(
                        text = stringResource(Res.string.scan_retry),
                        onClick = { photo = null },
                        variant = ButtonVariant.Soft,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            else -> {
                Panel(modifier = Modifier.padding(top = 12.dp, bottom = 9.dp)) {
                    EmptyState(
                        icon = CardwiseIcon.Camera,
                        title = stringResource(
                            if (problem == CameraError.Denied) Res.string.scan_denied_title else Res.string.scan_unavailable_title,
                        ),
                        message = stringResource(
                            if (problem == CameraError.Denied) Res.string.scan_denied_message else Res.string.scan_unavailable_message,
                        ),
                    )
                }
            }
        }
        // Manual search follows with #33.
        CardwiseButton(
            text = stringResource(Res.string.scan_manual),
            onClick = {},
            variant = ButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Live camera, or the taken photo, with a card-shaped frame to line the card up. */
@Composable
private fun Viewfinder(
    photo: ImageBitmap?,
    onReady: (suspend () -> ImageBitmap) -> Unit,
    onError: (CameraError) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(410.dp)
            .clip(CardwiseTheme.shapes.hero)
            .background(ViewfinderBackground),
        contentAlignment = Alignment.Center,
    ) {
        if (photo == null) {
            CameraPreview(onReady = onReady, onError = onError, modifier = Modifier.fillMaxSize())
        } else {
            Image(bitmap = photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier
                .height(277.dp)
                .aspectRatio(CardAspectRatio)
                .border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(16.dp)),
        )
        Text(
            text = stringResource(if (photo == null) Res.string.scan_hint else Res.string.scan_captured),
            style = CardwiseTheme.typography.labelStrong,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
        )
    }
}

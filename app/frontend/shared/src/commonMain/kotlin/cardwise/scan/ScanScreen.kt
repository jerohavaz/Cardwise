package cardwise.scan

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardAspectRatio
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.InfoBanner
import cardwise.designsystem.components.Panel
import cardwise.designsystem.icons.CardwiseIcon
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.scan.recognition.CardScanner
import cardwise.scan.recognition.ScanResult
import cardwise.scan.recognition.rememberScannerPlatform
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.scan_capture
import cardwise.shared.generated.resources.scan_captured
import cardwise.shared.generated.resources.scan_card_meta
import cardwise.shared.generated.resources.scan_denied_message
import cardwise.shared.generated.resources.scan_denied_title
import cardwise.shared.generated.resources.scan_hint
import cardwise.shared.generated.resources.scan_manual
import cardwise.shared.generated.resources.scan_no_match_message
import cardwise.shared.generated.resources.scan_no_match_title
import cardwise.shared.generated.resources.scan_partial
import cardwise.shared.generated.resources.scan_recognition_failed
import cardwise.shared.generated.resources.scan_recognition_unavailable
import cardwise.shared.generated.resources.scan_recognizing
import cardwise.shared.generated.resources.scan_retry
import cardwise.shared.generated.resources.scan_suggestions
import cardwise.shared.generated.resources.scan_title
import cardwise.shared.generated.resources.scan_unavailable_message
import cardwise.shared.generated.resources.scan_unavailable_title
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** Dark background behind the camera, as in the design (also in light mode). */
private val ViewfinderBackground = Color(0xFF111E38)

private val FrameHeight = 277.dp

/** Loading state of the recognition (model and card data). */
private sealed interface ScannerState {
    data object Loading : ScannerState
    class Ready(val scanner: CardScanner) : ScannerState
    data object Unavailable : ScannerState
}

/** Recognition of the current photo. */
private sealed interface Recognition {
    data object Running : Recognition
    class Done(val result: ScanResult) : Recognition
    data object Failed : Recognition
    data object Unavailable : Recognition
}

/**
 * Takes a still photo of a card and suggests matching cards. The photo stays in memory and is shown
 * until the user takes a new one. Confirming a suggestion and adding it follows with #36.
 */
@Composable
fun ScanScreen(onBack: () -> Unit, onManualAdd: () -> Unit) {
    var takePhoto by remember { mutableStateOf<(suspend () -> ImageBitmap)?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var capturedViewfinder by remember { mutableStateOf(IntSize.Zero) }
    var capturedFrame by remember { mutableStateOf(IntSize.Zero) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<CameraError?>(null) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    var recognition by remember { mutableStateOf<Recognition?>(null) }
    val scope = rememberCoroutineScope()
    val frameSize = with(LocalDensity.current) {
        IntSize((FrameHeight.toPx() * CardAspectRatio).roundToInt(), FrameHeight.roundToPx())
    }

    // Loading takes a few seconds, so it starts with the screen, while the user lines up the card.
    val platform = rememberScannerPlatform()
    val scannerState by produceState<ScannerState>(ScannerState.Loading, platform) {
        val scanner = try {
            CardScanner.open(platform)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        value = if (scanner != null) ScannerState.Ready(scanner) else ScannerState.Unavailable
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable) { scanner?.close() }
        }
    }

    // A new photo starts a new recognition; "scan again" cancels it.
    LaunchedEffect(photo) {
        val shot = photo
        if (shot == null) {
            recognition = null
            return@LaunchedEffect
        }
        recognition = Recognition.Running
        val state = snapshotFlow { scannerState }.first { it != ScannerState.Loading }
        recognition = if (state is ScannerState.Ready) {
            try {
                val card = withContext(Dispatchers.Default) { shot.cropToFrame(capturedViewfinder, capturedFrame) }
                Recognition.Done(state.scanner.scan(card))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Recognition.Failed
            }
        } else {
            Recognition.Unavailable
        }
    }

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
                    modifier = Modifier.padding(top = 12.dp, bottom = 9.dp).onSizeChanged { viewfinderSize = it },
                )
                recognition?.let { RecognitionResult(it, scannerState) }
                if (photo == null) {
                    CardwiseButton(
                        text = stringResource(Res.string.scan_capture),
                        onClick = {
                            val take = takePhoto ?: return@CardwiseButton
                            if (capturing || viewfinderSize == IntSize.Zero) return@CardwiseButton
                            capturing = true
                            capturedViewfinder = viewfinderSize
                            capturedFrame = frameSize
                            scope.launch {
                                try {
                                    photo = take()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    // The preview keeps running, so the user can simply try again.
                                } finally {
                                    capturing = false
                                }
                            }
                        },
                        icon = CardwiseIcon.Camera,
                        enabled = takePhoto != null && !capturing && viewfinderSize != IntSize.Zero,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    CardwiseButton(
                        text = stringResource(Res.string.scan_retry),
                        onClick = { takePhoto = null; recognition = null; photo = null },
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
        CardwiseButton(
            text = stringResource(Res.string.scan_manual),
            onClick = onManualAdd,
            variant = ButtonVariant.Neutral,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Progress, suggestions or a message for the current photo. */
@Composable
private fun RecognitionResult(recognition: Recognition, scannerState: ScannerState) {
    val colors = CardwiseTheme.colors
    when (recognition) {
        Recognition.Running -> Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = colors.blue, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Text(stringResource(Res.string.scan_recognizing), style = CardwiseTheme.typography.label, color = colors.muted)
        }
        Recognition.Failed -> InfoBanner(stringResource(Res.string.scan_recognition_failed))
        Recognition.Unavailable -> InfoBanner(stringResource(Res.string.scan_recognition_unavailable))
        is Recognition.Done -> {
            val result = recognition.result
            val scanner = (scannerState as? ScannerState.Ready)?.scanner ?: return
            if (result.imageError != null || result.textError != null) {
                InfoBanner(stringResource(Res.string.scan_partial))
            }
            if (result.suggestions.isEmpty()) {
                Panel {
                    EmptyState(
                        icon = CardwiseIcon.Search,
                        title = stringResource(Res.string.scan_no_match_title),
                        message = stringResource(Res.string.scan_no_match_message),
                    )
                }
            } else {
                // Selecting a card and adding it to the collection follows with #36.
                Panel {
                    Text(stringResource(Res.string.scan_suggestions), style = CardwiseTheme.typography.section, color = colors.text)
                    for (suggestion in result.suggestions) {
                        val card = scanner.recognizer.describe(suggestion.cardId) ?: continue
                        Column(Modifier.padding(top = 12.dp)) {
                            Text(card.name, style = CardwiseTheme.typography.bodyStrong, color = colors.text)
                            Text(
                                stringResource(Res.string.scan_card_meta, card.setId, card.number),
                                style = CardwiseTheme.typography.caption,
                                color = colors.muted,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }

        }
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
                .height(FrameHeight)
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

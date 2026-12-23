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
import cardwise.api.generated.models.CardResponse
import cardwise.card.AddRow
import cardwise.card.AddToCollectionSheet
import cardwise.card.CollectionAdder
import cardwise.card.activeVariants
import cardwise.designsystem.components.BackHeader
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardAspectRatio
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.EmptyState
import cardwise.designsystem.components.InfoBanner
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.components.Panel
import cardwise.designsystem.components.SectionHeader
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
import cardwise.shared.generated.resources.scan_lookup_failed
import cardwise.shared.generated.resources.scan_manual
import cardwise.shared.generated.resources.scan_next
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
    /** [cards] are the scanner's suggestions as catalog cards, best first. */
    class Done(val result: ScanResult, val cards: List<CardResponse>) : Recognition
    data object Failed : Recognition
    /** The photo was recognized, but the catalog could not be reached. */
    data object LookupFailed : Recognition
    data object Unavailable : Recognition
}

/**
 * Takes a still photo of a card and suggests matching cards; the user picks the right one and adds
 * it to the collection. The photo stays in memory and is shown until the user takes a new one.
 */
@Composable
fun ScanScreen(viewModel: ScanViewModel, onBack: () -> Unit, onManualAdd: () -> Unit) {
    var takePhoto by remember { mutableStateOf<(suspend () -> ImageBitmap)?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var capturedViewfinder by remember { mutableStateOf(IntSize.Zero) }
    var capturedFrame by remember { mutableStateOf(IntSize.Zero) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<CameraError?>(null) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    var recognition by remember { mutableStateOf<Recognition?>(null) }
    var sheetCard by remember { mutableStateOf<CardResponse?>(null) }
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
            // The counts belong to one photo.
            viewModel.adder.reset()
            return@LaunchedEffect
        }
        recognition = Recognition.Running
        val state = snapshotFlow { scannerState }.first { it != ScannerState.Loading }
        recognition = if (state is ScannerState.Ready) {
            val result = try {
                val card = withContext(Dispatchers.Default) { shot.cropToFrame(capturedViewfinder, capturedFrame) }
                state.scanner.scan(card)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (result == null) {
                Recognition.Failed
            } else {
                try {
                    val suggestions = result.suggestions.mapNotNull { state.scanner.recognizer.describe(it.cardId) }
                    Recognition.Done(result, viewModel.catalogCards(suggestions))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Recognition.LookupFailed
                }
            }
        } else {
            Recognition.Unavailable
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = NavBarSpace),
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
                recognition?.let { RecognitionResult(it, viewModel.adder, onSelect = { card -> sheetCard = card }) }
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
                    // Once the card is added, scanning the next one is the main action.
                    val added = viewModel.adder.added.isNotEmpty()
                    CardwiseButton(
                        text = stringResource(if (added) Res.string.scan_next else Res.string.scan_retry),
                        onClick = { takePhoto = null; recognition = null; photo = null },
                        variant = if (added) ButtonVariant.Primary else ButtonVariant.Soft,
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

    sheetCard?.let { card ->
        AddToCollectionSheet(card, viewModel.adder, onDismiss = { sheetCard = null })
    }
}

/** Progress, the suggested cards or a message for the current photo. [onSelect] opens a card for adding. */
@Composable
private fun RecognitionResult(recognition: Recognition, adder: CollectionAdder, onSelect: (CardResponse) -> Unit) {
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
        Recognition.LookupFailed -> InfoBanner(stringResource(Res.string.scan_lookup_failed))
        Recognition.Unavailable -> InfoBanner(stringResource(Res.string.scan_recognition_unavailable))
        is Recognition.Done -> {
            val result = recognition.result
            if (result.imageError != null || result.textError != null) {
                InfoBanner(stringResource(Res.string.scan_partial))
            }
            if (recognition.cards.isEmpty()) {
                Panel {
                    EmptyState(
                        icon = CardwiseIcon.Search,
                        title = stringResource(Res.string.scan_no_match_title),
                        message = stringResource(Res.string.scan_no_match_message),
                    )
                }
            } else {
                SectionHeader(title = stringResource(Res.string.scan_suggestions))
                for (card in recognition.cards) {
                    // How often the card was added from this photo, over all its variants.
                    val added = card.activeVariants().sumOf { adder.added[it.id] ?: 0 }
                    AddRow(
                        card = card,
                        title = card.data.name,
                        subtitle = stringResource(Res.string.scan_card_meta, card.data.set.name, card.data.localId),
                        addedCount = added.takeIf { it > 0 },
                        isAdding = false,
                        failed = false,
                        onAdd = { onSelect(card) },
                        onClick = { onSelect(card) },
                    )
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

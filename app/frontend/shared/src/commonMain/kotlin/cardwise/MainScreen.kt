package cardwise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cardwise.api.Api
import cardwise.collection.CollectionScreen
import cardwise.collection.CollectionViewModel
import cardwise.details.CardDetailsScreen
import cardwise.details.CardDetailsViewModel
import cardwise.manual.ManualAddScreen
import cardwise.manual.ManualAddViewModel
import cardwise.pokedex.PokedexScreen
import cardwise.pokedex.PokedexViewModel
import cardwise.profile.ProfileScreen
import cardwise.scan.ScanScreen
import cardwise.scan.ScanViewModel
import cardwise.designsystem.components.MainNavigationBar
import cardwise.designsystem.components.MainTab
import cardwise.designsystem.components.NavBarSpace
import cardwise.designsystem.theme.CardwiseTheme
import kotlin.math.sign


/** Pages of the collection tab. */
private enum class CollectionPage { Overview, Scan, ManualAdd, Details }

/** The app after sign-in: the selected tab with the navigation bar floating above it. */
@Composable
fun MainScreen(api: Api, username: String, email: String, onLogout: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Pokedex) }
    // Scanner, manual add and card details open on top of the collection tab.
    var collectionPage by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    var detailsCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // Where the back button of the card details leads.
    var detailsBack by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    // Card details opened from the Pokédex; null shows the catalog.
    var pokedexCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // The two long lists hide the bar once the user has scrolled down a good way; every other page always shows it.
    val hidesBarOnScroll = when (tab) {
        MainTab.Pokedex -> pokedexCardId == null
        MainTab.Collection -> collectionPage == CollectionPage.Overview
        MainTab.Profile -> false
    }
    val density = LocalDensity.current
    val barScroll = remember(density) {
        with(density) { NavBarScroll(hideAfter = NavBarHideAfter.toPx(), showAfter = NavBarShowAfter.toPx()) }
    }
    // A page opened from a list starts with the bar, and so does the list when coming back.
    LaunchedEffect(hidesBarOnScroll) { barScroll.show() }
    Box(
        Modifier
            .fillMaxSize()
            .background(CardwiseTheme.colors.screen)
            .safeDrawingPadding(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .then(if (hidesBarOnScroll) Modifier.nestedScroll(barScroll) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            when (tab) {
                MainTab.Pokedex -> {
                    PlatformBackHandler(enabled = pokedexCardId != null) { pokedexCardId = null }
                    val cardId = pokedexCardId
                    if (cardId == null) {
                        PokedexScreen(
                            viewModel = viewModel(key = "pokedex-$username") { PokedexViewModel(api) },
                            onOpenCard = { pokedexCardId = it },
                        )
                    } else {
                        CardDetailsScreen(
                            viewModel = viewModel(key = "pokedex-details-$username") { CardDetailsViewModel(api) },
                            cardId = cardId,
                            canAdd = true,
                            onBack = { pokedexCardId = null },
                        )
                    }
                }
                // One view model per user, so a new sign-in never shows the previous user's cards.
                MainTab.Collection -> {
                    val manualAdd = viewModel(key = "manual-$username") { ManualAddViewModel(api) }
                    // Manual add starts empty when opened anew, but keeps its search when coming back from a card.
                    val openManualAdd = {
                        manualAdd.reset()
                        collectionPage = CollectionPage.ManualAdd
                    }
                    val openCard = { cardId: String ->
                        detailsCardId = cardId
                        detailsBack = collectionPage
                        collectionPage = CollectionPage.Details
                    }
                    // The system back gesture leads to the same page as the back button of each page.
                    PlatformBackHandler(enabled = collectionPage != CollectionPage.Overview) {
                        collectionPage = if (collectionPage == CollectionPage.Details) detailsBack else CollectionPage.Overview
                    }
                    when (collectionPage) {
                        CollectionPage.Overview -> CollectionScreen(
                            viewModel = viewModel(key = "collection-$username") { CollectionViewModel(api) },
                            onScan = { collectionPage = CollectionPage.Scan },
                            onManualAdd = openManualAdd,
                            onOpenCard = openCard,
                        )
                        CollectionPage.Scan -> ScanScreen(
                            viewModel = viewModel(key = "scan-$username") { ScanViewModel(api) },
                            onBack = { collectionPage = CollectionPage.Overview },
                            onManualAdd = openManualAdd,
                        )
                        CollectionPage.ManualAdd -> ManualAddScreen(
                            viewModel = manualAdd,
                            onBack = { collectionPage = CollectionPage.Overview },
                            onOpenCard = openCard,
                        )
                        CollectionPage.Details -> CardDetailsScreen(
                            viewModel = viewModel(key = "details-$username") { CardDetailsViewModel(api) },
                            cardId = checkNotNull(detailsCardId),
                            // A card opened from the collection is already in it.
                            canAdd = detailsBack != CollectionPage.Overview,
                            onBack = { collectionPage = detailsBack },
                        )
                    }
                }
                MainTab.Profile -> ProfileScreen(username, email, onLogout)
            }
        }
        AnimatedVisibility(
            visible = !(hidesBarOnScroll && barScroll.hidden),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(NavBarSlideMillis)) { it } + fadeIn(tween(NavBarSlideMillis)),
            exit = slideOutVertically(tween(NavBarSlideMillis)) { it } + fadeOut(tween(NavBarSlideMillis)),
        ) {
            Box(contentAlignment = Alignment.BottomCenter) {
                // Content scrolls behind the bar and fades out towards it instead of ending at a hard edge.
                // The fade stays light, so cards behind the bar remain visible.
                val screen = CardwiseTheme.colors.screen
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(NavBarSpace)
                        .background(Brush.verticalGradient(listOf(screen.copy(alpha = 0f), screen.copy(alpha = 0.8f)))),
                )
                MainNavigationBar(
                    selected = tab,
                    onSelect = {
                        // A tab always opens on its first page, also when tapped while one of its pages is open.
                        tab = it
                        pokedexCardId = null
                        collectionPage = CollectionPage.Overview
                    },
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/** How far the user scrolls down before the bar hides: about one row of cards, so a short swipe keeps it. */
private val NavBarHideAfter = 280.dp

/** How far the user scrolls back up before the bar returns. */
private val NavBarShowAfter = 72.dp

/** Duration of the bar sliding away and back; slow enough to look calm. */
private const val NavBarSlideMillis = 550

/**
 * Follows the scrolling of a list to hide the navigation bar: after [hideAfter] pixels downwards it
 * hides, after [showAfter] pixels back up it shows again. A change of direction starts the distance
 * anew and sideways scrolling does not count, so the bar does not flicker.
 */
private class NavBarScroll(private val hideAfter: Float, private val showAfter: Float) : NestedScrollConnection {
    var hidden by mutableStateOf(false)
        private set

    /** Pixels moved in one direction since the last turn; negative is downwards in the list. */
    private var travelled = 0f

    /** Brings the bar back, e.g. when another page opens. */
    fun show() {
        hidden = false
        travelled = 0f
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Hiding needs a list that really moves, so a short list keeps the bar. Showing follows the
        // finger, so it also works at the top of the list, where nothing scrolls any more.
        val step = if (hidden) consumed.y + available.y else consumed.y
        if (step == 0f) return Offset.Zero
        if (step.sign != travelled.sign) travelled = 0f
        travelled += step
        if (travelled <= -hideAfter) hidden = true else if (travelled >= showAfter) hidden = false
        return Offset.Zero
    }
}

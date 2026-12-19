package cardwise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import cardwise.scan.ScanScreen
import cardwise.designsystem.components.ButtonVariant
import cardwise.designsystem.components.CardwiseButton
import cardwise.designsystem.components.MainNavigationBar
import cardwise.designsystem.components.MainTab
import cardwise.designsystem.theme.CardwiseTheme
import cardwise.shared.generated.resources.Res
import cardwise.shared.generated.resources.action_logout
import cardwise.shared.generated.resources.profile_signed_in_as
import org.jetbrains.compose.resources.stringResource

/** Pages of the collection tab. */
private enum class CollectionPage { Overview, Scan, ManualAdd, Details }

/** Space the floating navigation bar covers at the bottom of the screen. */
private val NavBarSpace = 110.dp

/** The app after sign-in: the selected tab with the navigation bar floating above it. */
@Composable
fun MainScreen(api: Api, username: String, onLogout: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Pokedex) }
    // Scanner, manual add and card details open on top of the collection tab.
    var collectionPage by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    var detailsCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // Where the back button of the card details leads.
    var detailsBack by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    // Card details opened from the Pokédex; null shows the catalog.
    var pokedexCardId by rememberSaveable { mutableStateOf<String?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            .background(CardwiseTheme.colors.screen)
            .safeDrawingPadding(),
    ) {
        Box(
            Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = NavBarSpace),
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
                MainTab.Profile -> ProfileTab(username, onLogout)
            }
        }
        MainNavigationBar(
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 15.dp, vertical = 12.dp),
        )
    }
}

/** Stand-in for a tab whose screen does not exist yet. */
@Composable
private fun ProfileTab(username: String, onLogout: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.profile_signed_in_as, username),
            style = CardwiseTheme.typography.title,
            color = CardwiseTheme.colors.text,
        )
        CardwiseButton(
            text = stringResource(Res.string.action_logout),
            onClick = onLogout,
            variant = ButtonVariant.Danger,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

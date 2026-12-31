package cardwise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cardwise.api.Api
import cardwise.api.generated.models.EntryBody
import cardwise.auth.AuthService
import cardwise.collection.CollectionScreen
import cardwise.collection.CollectionViewModel
import cardwise.details.CardDetailsScreen
import cardwise.details.CardDetailsViewModel
import cardwise.details.OwnedVariant
import cardwise.friends.CollectorProfileScreen
import cardwise.friends.CollectorProfileViewModel
import cardwise.friends.FriendsScreen
import cardwise.friends.FriendsViewModel
import cardwise.manual.ManualAddScreen
import cardwise.manual.ManualAddViewModel
import cardwise.pokedex.PokedexScreen
import cardwise.pokedex.PokedexViewModel
import cardwise.profile.EditProfileScreen
import cardwise.profile.EmailChangeScreen
import cardwise.profile.EmailChangeViewModel
import cardwise.profile.ProfilePhotoScreen
import cardwise.profile.ProfileScreen
import cardwise.profile.ProfileViewModel
import cardwise.scan.ScanScreen
import cardwise.scan.ScanViewModel
import cardwise.trading.TradeBuilderScreen
import cardwise.trading.TradeBuilderViewModel
import cardwise.trading.TradeOfferScreen
import cardwise.trading.TradeOfferViewModel
import cardwise.trading.TradingScreen
import cardwise.trading.TradingViewModel
import cardwise.designsystem.components.MainNavigationBar
import cardwise.designsystem.components.MainTab
import cardwise.designsystem.components.NavBarSlideMillis
import cardwise.designsystem.theme.CardwiseTheme
import kotlin.math.sign


/** Pages of the collection tab. */
private enum class CollectionPage { Overview, Scan, ManualAdd, Details }

/** Pages of the profile tab. */
private enum class ProfilePage { Overview, Edit, Photo, Email }

/**
 * The app after sign-in: the selected tab with the navigation bar floating above it.
 *
 * @param onEmailChanged called with the new address after the user changed it, which ended all their sessions
 */
@Composable
fun MainScreen(
    api: Api,
    authService: AuthService,
    username: String,
    logoutFailed: Boolean,
    onLogout: () -> Unit,
    onLogoutEverywhere: () -> Unit,
    onEmailChanged: (String) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(MainTab.Pokedex) }
    // Scanner, manual add and card details open on top of the collection tab.
    var collectionPage by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    var detailsCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // The variant and quantity the user owns, when the details are opened from a collection entry.
    var ownedVariantId by rememberSaveable { mutableStateOf<String?>(null) }
    var ownedQuantity by rememberSaveable { mutableIntStateOf(0) }
    // Where the back button of the card details leads.
    var detailsBack by rememberSaveable { mutableStateOf(CollectionPage.Overview) }
    // Card details opened from the Pokédex; null shows the catalog.
    var pokedexCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // Trade offer opened from the trading tab; null shows the offers.
    var tradeOfferId by rememberSaveable { mutableStateOf<String?>(null) }
    // The offer builder, on top of the trading tab. It starts with the collector profile's user when opened from
    // there, and answers the open trade offer when opened from that one.
    var tradeBuilder by rememberSaveable { mutableStateOf(false) }
    // Collector profile opened from the friends tab; null shows the friends.
    var friendsUserId by rememberSaveable { mutableStateOf<String?>(null) }
    var profilePage by rememberSaveable { mutableStateOf(ProfilePage.Overview) }
    // Counts the taps on the bar. Each tap builds the page anew, so a tap on the open tab scrolls its list to the top.
    var barTaps by remember { mutableIntStateOf(0) }
    // The long lists hide the bar once the user has scrolled down a good way; every other page always shows it.
    val hidesBarOnScroll = when (tab) {
        MainTab.Pokedex -> pokedexCardId == null
        MainTab.Trading -> true
        MainTab.Collection -> collectionPage == CollectionPage.Overview
        MainTab.Friends -> friendsUserId != null
        MainTab.Profile -> true
    }
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val keyboardOpen by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    // Above the keyboard the bar would cover the forms of the profile, so it makes room while the user types.
    val showsBar = !(keyboardOpen && tab == MainTab.Profile && profilePage != ProfilePage.Overview)
    val barScroll = remember(density) {
        with(density) { NavBarScroll(hideAfter = NavBarHideAfter.toPx(), showAfter = NavBarShowAfter.toPx()) }
    }
    // A page opened from a list starts with the bar, and so does the list when coming back.
    LaunchedEffect(hidesBarOnScroll, tradeOfferId, tradeBuilder, profilePage) { barScroll.show() }
    Box(
        Modifier
            .fillMaxSize()
            .background(CardwiseTheme.colors.screen)
            // The bottom stays open, so the content reaches the edge of the screen behind the bar.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
                .then(if (hidesBarOnScroll) Modifier.nestedScroll(barScroll) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            when (tab) {
                MainTab.Pokedex -> key(barTaps) {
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
                MainTab.Trading -> key(barTaps) {
                    // Leaving the builder leads back to where it was opened: the profile, the offer or the offers.
                    val closeBuilder = {
                        tradeBuilder = false
                        if (friendsUserId != null) tab = MainTab.Friends
                    }
                    PlatformBackHandler(enabled = tradeBuilder || tradeOfferId != null) {
                        if (tradeBuilder) closeBuilder() else tradeOfferId = null
                    }
                    val offerId = tradeOfferId
                    when {
                        tradeBuilder -> TradeBuilderScreen(
                            viewModel = viewModel(key = "trade-builder-$username") { TradeBuilderViewModel(api) },
                            friendId = friendsUserId,
                            counterOfferId = offerId,
                            navBarHidden = barScroll.hidden,
                            onBack = closeBuilder,
                            // The sent offer opens, so the user sees what went out.
                            onSent = {
                                tradeBuilder = false
                                friendsUserId = null
                                tradeOfferId = it
                            },
                        )
                        offerId != null -> TradeOfferScreen(
                            viewModel = viewModel(key = "trade-offer-$username") { TradeOfferViewModel(api) },
                            offerId = offerId,
                            onBack = { tradeOfferId = null },
                            onCounter = { tradeBuilder = true },
                        )
                        else -> TradingScreen(
                            viewModel = viewModel(key = "trading-$username") { TradingViewModel(api) },
                            onOpenOffer = { tradeOfferId = it },
                            onNewOffer = { tradeBuilder = true },
                        )
                    }
                }
                // One view model per user, so a new sign-in never shows the previous user's cards.
                MainTab.Collection -> key(barTaps) {
                    val manualAdd = viewModel(key = "manual-$username") { ManualAddViewModel(api) }
                    // Manual add starts empty when opened anew, but keeps its search when coming back from a card.
                    val openManualAdd = {
                        manualAdd.reset()
                        collectionPage = CollectionPage.ManualAdd
                    }
                    val openCard = { cardId: String ->
                        detailsCardId = cardId
                        ownedVariantId = null
                        detailsBack = collectionPage
                        collectionPage = CollectionPage.Details
                    }
                    val openEntry = { entry: EntryBody ->
                        openCard(entry.card.id)
                        ownedVariantId = entry.variant.id
                        ownedQuantity = entry.quantity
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
                            onOpenEntry = openEntry,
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
                            owned = ownedVariantId?.let { OwnedVariant(it, ownedQuantity) },
                            onBack = { collectionPage = detailsBack },
                        )
                    }
                }
                MainTab.Friends -> key(barTaps) {
                    PlatformBackHandler(enabled = friendsUserId != null) { friendsUserId = null }
                    val userId = friendsUserId
                    if (userId == null) {
                        FriendsScreen(
                            viewModel = viewModel(key = "friends-$username") { FriendsViewModel(api) },
                            onOpenProfile = { friendsUserId = it },
                        )
                    } else {
                        CollectorProfileScreen(
                            viewModel = viewModel(key = "collector-$username") { CollectorProfileViewModel(api) },
                            userId = userId,
                            onBack = { friendsUserId = null },
                            onOffer = {
                                tradeOfferId = null
                                tradeBuilder = true
                                tab = MainTab.Trading
                            },
                        )
                    }
                }
                MainTab.Profile -> {
                    val profile = viewModel(key = "profile-$username") { ProfileViewModel(api) }
                    val emailChange = viewModel(key = "email-$username") { EmailChangeViewModel(authService) }
                    val me = profile.state.me
                    when {
                        // The forms need the loaded user; until then, e.g. after the app was restored, the overview loads them.
                        me == null || profilePage == ProfilePage.Overview -> ProfileScreen(
                            viewModel = profile,
                            logoutFailed = logoutFailed,
                            onOpenPhoto = { profilePage = ProfilePage.Photo },
                            onEdit = { profilePage = ProfilePage.Edit },
                            onChangeEmail = {
                                emailChange.reset()
                                profilePage = ProfilePage.Email
                            },
                            onLogout = onLogout,
                            onLogoutEverywhere = onLogoutEverywhere,
                        )
                        profilePage == ProfilePage.Edit -> EditProfileScreen(profile, me, onBack = { profilePage = ProfilePage.Overview })
                        profilePage == ProfilePage.Photo -> ProfilePhotoScreen(profile, me, onBack = { profilePage = ProfilePage.Overview })
                        else -> EmailChangeScreen(
                            viewModel = emailChange,
                            currentEmail = me.email,
                            onBack = { profilePage = ProfilePage.Overview },
                            onChanged = onEmailChanged,
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showsBar && !(hidesBarOnScroll && barScroll.hidden),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(NavBarSlideMillis)) { it } + fadeIn(tween(NavBarSlideMillis)),
            exit = slideOutVertically(tween(NavBarSlideMillis)) { it } + fadeOut(tween(NavBarSlideMillis)),
        ) {
            MainNavigationBar(
                selected = tab,
                onSelect = {
                    // A tab always opens on its first page, also when tapped while one of its pages is open.
                    tab = it
                    pokedexCardId = null
                    collectionPage = CollectionPage.Overview
                    tradeOfferId = null
                    tradeBuilder = false
                    friendsUserId = null
                    profilePage = ProfilePage.Overview
                    barTaps++
                },
                modifier = Modifier.safeDrawingPadding().padding(horizontal = 15.dp, vertical = 12.dp),
            )
        }
    }
}

/** How far the user scrolls down before the bar hides: about one row of cards, so a short swipe keeps it. */
private val NavBarHideAfter = 280.dp

/** How far the user scrolls back up before the bar returns. */
private val NavBarShowAfter = 72.dp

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

package cardwise.api

import cardwise.api.generated.apis.AccountSecurityApi
import cardwise.api.generated.apis.AuthenticationApi
import cardwise.api.generated.apis.CatalogApi
import cardwise.api.generated.apis.CatalogApi.SortSearchCatalog
import cardwise.api.generated.apis.CollectionApi
import cardwise.api.generated.apis.FriendsApi
import cardwise.api.generated.apis.SessionsApi
import cardwise.api.generated.apis.TradesApi
import cardwise.api.generated.apis.TradesApi.BoxListTradeOffers
import cardwise.api.generated.apis.UsersApi
import cardwise.api.generated.models.AddInputBody
import cardwise.api.generated.models.CardResponse
import cardwise.api.generated.models.ChallengeBody
import cardwise.api.generated.models.ChallengeInputBody
import cardwise.api.generated.models.ChangeInputBody
import cardwise.api.generated.models.ClaimUsernameInputBody
import cardwise.api.generated.models.CollectionEntryBody
import cardwise.api.generated.models.Counts
import cardwise.api.generated.models.EmailChangeCodeInputBody
import cardwise.api.generated.models.EmailChangeInputBody
import cardwise.api.generated.models.EmailChangeOutputBody
import cardwise.api.generated.models.EmailChangeResendInputBody
import cardwise.api.generated.models.EntryBody
import cardwise.api.generated.models.Filters
import cardwise.api.generated.models.Friend
import cardwise.api.generated.models.FriendRequests
import cardwise.api.generated.models.GetMeOutputBody
import cardwise.api.generated.models.PriceSnapshot
import cardwise.api.generated.models.Profile
import cardwise.api.generated.models.RefreshInputBody
import cardwise.api.generated.models.SearchResult
import cardwise.api.generated.models.SendInputBody
import cardwise.api.generated.models.Summary
import cardwise.api.generated.models.CounterInputBody
import cardwise.api.generated.models.CreateInputBody
import cardwise.api.generated.models.TradeItemInput
import cardwise.api.generated.models.TradeOffer
import cardwise.api.generated.models.TradeOfferSummary
import cardwise.api.generated.models.UpdateMeInputBody
import cardwise.api.generated.models.VerifyInputBody
import cardwise.api.generated.models.VerifyOutputBody
import cardwise.ApiBaseUrl
import cardwise.auth.TokenStore
import io.ktor.client.call.body
import io.ktor.client.plugins.auth.authProvider
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType

/** Full address of a file the backend names by its path, e.g. a profile picture. */
fun fileUrl(path: String): String = ApiBaseUrl.trimEnd('/') + path

/** Most cards one catalog search returns (the backend's page limit). */
const val CatalogPageSize = 100

/**
 * Calls the backend endpoints.
 * Every function throws an exception if the request fails.
 *
 * @param baseUrl backend address ending with "/", e.g. "http://10.0.2.2:8080/"
 * @param store where the tokens are stored
 */
class Api(private val baseUrl: String, private val store: TokenStore) {

    private val client = createClient(baseUrl, store)
    private val auth = AuthenticationApi(baseUrl, client)
    private val users = UsersApi(baseUrl, client)
    private val sessions = SessionsApi(baseUrl, client)
    private val security = AccountSecurityApi(baseUrl, client)
    private val collection = CollectionApi(baseUrl, client)
    private val catalog = CatalogApi(baseUrl, client)
    private val friends = FriendsApi(baseUrl, client)
    private val trades = TradesApi(baseUrl, client)

    /** Sends a 6-digit sign-in code to the email address. */
    suspend fun requestCode(email: String): ChallengeBody =
        auth.requestAuthChallenge(ChallengeInputBody(email)).body()

    /** Checks the code and stores the tokens. */
    suspend fun verify(challengeId: String, code: String): VerifyOutputBody {
        val session = auth.verifyAuthChallenge(VerifyInputBody(challengeId, code)).body()
        store.save(Tokens(session.accessToken, session.refreshToken))
        resetTokens()
        return session
    }

    /** Returns the signed-in user. */
    suspend fun me(): GetMeOutputBody =
        users.getMe().body()

    /** Changes the display name and the bio; an empty text removes it. Returns the user as they are afterwards. */
    suspend fun updateProfile(displayName: String, bio: String): GetMeOutputBody =
        users.updateMe(UpdateMeInputBody(bio = bio, displayName = displayName)).body()

    /** Uploads a JPEG file as the profile picture. Returns the user as they are afterwards. */
    suspend fun uploadAvatar(jpeg: ByteArray): GetMeOutputBody =
        // The generated call would send the file as JSON text.
        client.put(baseUrl + "v1/users/me/avatar") {
            contentType(ContentType.Image.JPEG)
            setBody(jpeg)
        }.body()

    /** Removes the profile picture. */
    suspend fun removeAvatar() {
        users.deleteAvatar()
    }

    /** Starts changing the email address: sends a 6-digit code to the current address. */
    suspend fun requestEmailChange(newEmail: String): EmailChangeOutputBody =
        security.requestEmailChange(EmailChangeInputBody(newEmail)).body()

    /** Checks the code sent to the current address and sends one to the new address. */
    suspend fun authorizeEmailChange(requestId: String, challengeId: String, code: String): ChallengeBody =
        security.authorizeEmailChange(EmailChangeCodeInputBody(challengeId = challengeId, code = code, emailChangeRequestId = requestId)).body()

    /** Sends a new code to the new address and returns its challenge; the code before does not count any more. */
    suspend fun resendEmailChange(requestId: String): ChallengeBody =
        security.resendEmailChangeCode(EmailChangeResendInputBody(requestId)).body()

    /**
     * Checks the code sent to the new address and changes the email address.
     * The backend ends all sessions with it, so the local tokens are deleted.
     */
    suspend fun confirmEmailChange(requestId: String, challengeId: String, code: String) {
        security.confirmEmailChange(EmailChangeCodeInputBody(challengeId = challengeId, code = code, emailChangeRequestId = requestId))
        store.clear()
        resetTokens()
    }

    /** Sets the username during onboarding and returns it. */
    suspend fun setUsername(username: String): String =
        users.claimUsername(ClaimUsernameInputBody(username)).body().username

    /** Ends the session on the backend and deletes the local tokens. */
    suspend fun logout() {
        val tokens = store.load()
        try {
            if (tokens != null) {
                sessions.logout(RefreshInputBody(tokens.refreshToken))
            }
        } finally {
            store.clear()
            resetTokens()
        }
    }

    /** Ends the user's sessions on all devices, then deletes the local tokens. If the backend does not confirm it, the user stays signed in. */
    suspend fun logoutAll() {
        sessions.logoutAll()
        store.clear()
        resetTokens()
    }

    /** Returns one page of the user's collection entries: at most [limit] (backend maximum 100) from [offset] on. */
    suspend fun listCollection(query: String, type: String?, rarity: String?, offset: Int, limit: Int): List<EntryBody> =
        collection.listCollection(q = query.ifBlank { null }, limit = limit, type = type, rarity = rarity, offset = offset)
            .body()

    /**
     * Searches the catalog by card name, set name or card number, optionally filtered and sorted.
     * Returns at most [limit] cards (backend maximum 100), starting at [offset] for loading more.
     */
    suspend fun searchCatalog(
        query: String,
        type: String?,
        rarity: String?,
        sort: SortSearchCatalog = SortSearchCatalog.NAME,
        offset: Int = 0,
        limit: Int = CatalogPageSize,
    ): List<CardResponse> =
        catalog.searchCatalog(q = query.ifBlank { null }, limit = limit, type = type, rarity = rarity, sort = sort, offset = offset)
            .body()

    /** Returns one catalog card with its variants and prices. */
    suspend fun card(id: String): CardResponse =
        catalog.getCatalogCard(id).body()

    /** Returns the stored daily Cardmarket prices of a card variant for the last year, newest first. */
    suspend fun priceHistory(cardId: String, variantId: String): List<PriceSnapshot> =
        catalog.getCatalogPriceHistory(cardId, variantId = variantId, limit = 365).body()

    /** Returns the types and rarities found in the catalog. */
    suspend fun catalogFilters(): Filters =
        catalog.getCatalogFilters().body()

    /** Adds a card variant to the collection (or raises its quantity) and returns the entry. */
    suspend fun addToCollection(variantId: String, quantity: Int): EntryBody =
        collection.addCollectionCard(AddInputBody(variantId = variantId, quantity = quantity)).body()

    /** Returns the types and rarities found in the user's collection. */
    suspend fun collectionFilters(): Filters =
        collection.getCollectionFilters().body()

    /** Returns the numbers for the user's whole collection, independent of search and filters. */
    suspend fun collectionSummary(): Summary =
        collection.getCollectionSummary().body()

    /** Sets the quantity of a collection entry (1–9999) and returns the updated entry. */
    suspend fun setQuantity(entryId: String, quantity: Int): EntryBody =
        collection.changeCollectionQuantity(entryId, ChangeInputBody(quantity)).body()

    /** Removes an entry from the collection. */
    suspend fun removeEntry(entryId: String) {
        collection.deleteCollectionEntry(entryId)
    }

    /** Returns the user's friends, ordered by username. */
    suspend fun listFriends(): List<Friend> =
        friends.listFriends().body()

    /** Returns the open friend requests, split into incoming and outgoing. */
    suspend fun listFriendRequests(): FriendRequests =
        friends.listFriendRequests().body()

    /** Searches other users by part of their username, with the friendship to each; at most 20. */
    suspend fun searchUsers(query: String): List<SearchResult> =
        friends.searchUsers(query).body()

    /** Sends a friend request; accepts the other user's request instead if there is one. */
    suspend fun sendFriendRequest(userId: String) {
        friends.sendFriendRequest(SendInputBody(userId))
    }

    /** Accepts a friend request sent to the user. */
    suspend fun acceptFriendRequest(requestId: String) {
        friends.acceptFriendRequest(requestId)
    }

    /** Declines a friend request sent to the user. */
    suspend fun declineFriendRequest(requestId: String) {
        friends.declineFriendRequest(requestId)
    }

    /** Withdraws a friend request the user sent. */
    suspend fun cancelFriendRequest(requestId: String) {
        friends.cancelFriendRequest(requestId)
    }

    /** Ends the friendship with the user. */
    suspend fun removeFriend(userId: String) {
        friends.removeFriend(userId)
    }

    /** Returns another user's card counts and the friendship with them. */
    suspend fun userProfile(userId: String): Profile =
        friends.getUserProfile(userId).body()

    /**
     * Returns one page of a friend's collection, without prices, searched by card name, set name or number:
     * at most [limit] (backend maximum 100) from [offset] on.
     */
    suspend fun friendCollection(userId: String, query: String, offset: Int, limit: Int): List<CollectionEntryBody> =
        friends.listFriendCollection(userId, q = query.ifBlank { null }, limit = limit, offset = offset).body()

    /**
     * Returns one page of the user's trade offers in a box, newest first:
     * at most [limit] (backend maximum 50) from [offset] on.
     */
    suspend fun listTrades(box: BoxListTradeOffers, offset: Int, limit: Int): List<TradeOfferSummary> =
        trades.listTradeOffers(box, limit = limit, offset = offset).body()

    /** Returns how many open trade offers wait for the user and how many the user sent. */
    suspend fun tradeCounts(): Counts =
        trades.getTradeOfferCounts().body()

    /** Returns one trade offer with the cards of both sides. */
    suspend fun trade(id: String): TradeOffer =
        trades.getTradeOffer(id).body()

    /** Accepts an offer sent to the user: the cards change owners. Returns the offer as it is afterwards. */
    suspend fun acceptTrade(id: String): TradeOffer =
        trades.acceptTradeOffer(id).body()

    /** Declines an offer sent to the user. Returns the offer as it is afterwards. */
    suspend fun declineTrade(id: String): TradeOffer =
        trades.declineTradeOffer(id).body()

    /** Withdraws an offer the user sent. Returns the offer as it is afterwards. */
    suspend fun cancelTrade(id: String): TradeOffer =
        trades.cancelTradeOffer(id).body()

    /** Sends a new trade offer to a friend: the user gives [give] and gets [get]. Returns the new offer. */
    suspend fun createTrade(receiverId: String, give: List<TradeItemInput>, get: List<TradeItemInput>, message: String?): TradeOffer =
        trades.createTradeOffer(CreateInputBody(receiverId = receiverId, give = give, `get` = get, message = message)).body()

    /**
     * Answers an offer sent to the user with a new offer to its sender: the user gives [give] and gets [get].
     * The answered offer is closed. Returns the new offer.
     */
    suspend fun counterTrade(id: String, give: List<TradeItemInput>, get: List<TradeItemInput>, message: String?): TradeOffer =
        trades.counterTradeOffer(id, CounterInputBody(give = give, `get` = get, message = message)).body()

    /** Makes the client load the tokens from the store again. */
    private fun resetTokens() {
        client.authProvider<BearerAuthProvider>()?.clearToken()
    }
}

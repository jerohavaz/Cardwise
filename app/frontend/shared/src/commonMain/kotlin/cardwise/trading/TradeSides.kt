package cardwise.trading

import cardwise.api.generated.models.TradeItem
import cardwise.api.generated.models.TradeOffer
import cardwise.api.generated.models.TradeOfferSummary
import cardwise.api.generated.models.TradeThumbnail
import cardwise.api.generated.models.TradeUser

// The backend lists both sides of an offer as its sender sees them. These turn them to the signed-in user's view.

/** The cards the signed-in user gives away in this offer. */
val TradeOfferSummary.youGive: List<TradeThumbnail>
    get() = (if (direction == TradeOfferSummary.Direction.INCOMING) this.`get` else give).orEmpty()

/** The cards the signed-in user receives in this offer. */
val TradeOfferSummary.youGet: List<TradeThumbnail>
    get() = (if (direction == TradeOfferSummary.Direction.INCOMING) give else this.`get`).orEmpty()

/** The cards the signed-in user gives away in this offer. */
val TradeOffer.youGive: List<TradeItem>
    get() = (if (direction == TradeOffer.Direction.INCOMING) this.`get` else give).orEmpty()

/** The cards the signed-in user receives in this offer. */
val TradeOffer.youGet: List<TradeItem>
    get() = (if (direction == TradeOffer.Direction.INCOMING) give else this.`get`).orEmpty()

/** The user on the other side of this offer. */
val TradeOffer.partner: TradeUser
    get() = if (direction == TradeOffer.Direction.INCOMING) sender else `receiver`

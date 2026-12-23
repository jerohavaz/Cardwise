package cardwise.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Color tokens of the Cardwise design system.
 * The names match the CSS variables in the Figma design (--screen, --surface, --text …).
 * `blue` / `blueSoft` are the accent tokens: blue in Glacier, cyan in Midnight, sage in Atelier.
 */
@Immutable
data class CardwiseColors(
    val isDark: Boolean,
    val screen: Color,
    val surface: Color,
    val surface2: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val placeholder: Color,
    val navInactive: Color,
    val blue: Color,
    val blueSoft: Color,
    val heroText: Color,
    val heroGradientStart: Color,
    val heroGradientEnd: Color,
    val success: Color,
    val successSoft: Color,
    val online: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerIcon: Color,
    val warning: Color,
    val warningSoft: Color,
    val gold: Color,
    val goldSoft: Color,
    val neutralSoft: Color,
    /** Figma uses 82 % opacity + blur; without blur we use a higher opacity so it stays readable. */
    val navBackground: Color,
    val navBorder: Color,
    val navShadow: Color,
    val shadow: Color,
)

/** The color themes from the theme picker in Figma ("Design & Einstellungen"). */
enum class CardwiseColorTheme(val colors: CardwiseColors) {
    /** Light, Apple-inspired design. */
    Glacier(GlacierColors),

    /** Dark collector interface. */
    Midnight(MidnightColors),

    /** Warm editorial look. */
    Atelier(AtelierColors),
}

/** Figma template "CARDWISE · Glacier". */
val GlacierColors = CardwiseColors(
    isDark = false,
    screen = Color(0xFFF8FAFF),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFEEF3FB),
    line = Color(0xFFE7ECF4),
    text = Color(0xFF111E38),
    muted = Color(0xFF8290A9),
    placeholder = Color(0xFF9FAABD),
    navInactive = Color(0xFF91A0BC),
    blue = Color(0xFF266DFF),
    blueSoft = Color(0xFFE8F0FF),
    heroText = Color(0xFF14264C),
    heroGradientStart = Color(0xFFDCE9FF),
    heroGradientEnd = Color(0xFFAECBFF),
    success = Color(0xFF20A474),
    successSoft = Color(0xFFE6F7EF),
    online = Color(0xFF2CCC8D),
    danger = Color(0xFFE15262),
    dangerSoft = Color(0x17E65468),
    dangerIcon = Color(0xFFEC6B76),
    warning = Color(0xFFCA8A28),
    warningSoft = Color(0xFFFFF3DD),
    gold = Color(0xFF966900),
    goldSoft = Color(0xFFFFF4CC),
    neutralSoft = Color(0xFFF1F5FC),
    navBackground = Color(0xF0F9FBFF),
    navBorder = Color(0x6BB4C1DA),
    navShadow = Color(0x21364E78),
    shadow = Color(0x14233655),
)

/**
 * Values taken from the React prototype (cardhub-react-tailwind, `body[data-theme=midnight]`).
 * Status text colors stay the same as in Glacier, only their soft backgrounds are darker.
 */
val MidnightColors = CardwiseColors(
    isDark = true,
    screen = Color(0xFF0B1527),
    surface = Color(0xFF152238),
    surface2 = Color(0xFF1D2E46),
    line = Color(0xFF273952),
    text = Color(0xFFF4F7FF),
    muted = Color(0xFF8CA1BF),
    placeholder = Color(0xFF9FAABD),
    navInactive = Color(0xFF6F8CA5),
    blue = Color(0xFF50D4E3),
    blueSoft = Color(0xFF123C4A),
    heroText = Color(0xFFE3F8FF),
    heroGradientStart = Color(0xFF123C50),
    heroGradientEnd = Color(0xFF2A7B88),
    success = Color(0xFF20A474),
    successSoft = Color(0xFF16392F),
    online = Color(0xFF2CCC8D),
    danger = Color(0xFFE15262),
    dangerSoft = Color(0xFF432633),
    dangerIcon = Color(0xFFEC6B76),
    warning = Color(0xFFCA8A28),
    warningSoft = Color(0xFF44351F),
    gold = Color(0xFF966900),
    goldSoft = Color(0xFFFFF4CC),
    neutralSoft = Color(0xFF1B2D44),
    navBackground = Color(0xF00F1D2F),
    navBorder = Color(0x6BB4C1DA),
    navShadow = Color(0x21364E78),
    shadow = Color(0x26000000),
)

/**
 * Values taken from the React prototype (cardhub-react-tailwind, `body[data-theme=atelier]`).
 * Status colors are the same as in Glacier.
 */
val AtelierColors = CardwiseColors(
    isDark = false,
    screen = Color(0xFFFAF8F4),
    surface = Color(0xFFFFFEFA),
    surface2 = Color(0xFFF0EEE6),
    line = Color(0xFFE9E7DF),
    text = Color(0xFF262926),
    muted = Color(0xFF969A92),
    placeholder = Color(0xFF9FAABD),
    navInactive = Color(0xFFA5AAA0),
    blue = Color(0xFF5E7968),
    blueSoft = Color(0xFFE9EFE9),
    heroText = Color(0xFF374B3D),
    heroGradientStart = Color(0xFFE9E5D3),
    heroGradientEnd = Color(0xFFBECFB8),
    success = Color(0xFF20A474),
    successSoft = Color(0xFFE6F7EF),
    online = Color(0xFF2CCC8D),
    danger = Color(0xFFE15262),
    dangerSoft = Color(0x17E65468),
    dangerIcon = Color(0xFFEC6B76),
    warning = Color(0xFFCA8A28),
    warningSoft = Color(0xFFFFF3DD),
    gold = Color(0xFF966900),
    goldSoft = Color(0xFFFFF4CC),
    neutralSoft = Color(0xFFF0F1EB),
    navBackground = Color(0xF0FCFAF5),
    navBorder = Color(0x6BB4C1DA),
    navShadow = Color(0x21364E78),
    shadow = Color(0x0F354232),
)

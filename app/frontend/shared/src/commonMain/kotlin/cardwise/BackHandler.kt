package cardwise

import androidx.compose.runtime.Composable

/**
 * Runs [onBack] for the system back gesture or button while [enabled].
 * Without it, Android closes the app instead of going back to the previous page.
 */
@Composable
expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

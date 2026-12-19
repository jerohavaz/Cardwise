package cardwise

import androidx.compose.runtime.Composable

/** iOS has no system back button; the pages have their own back button. */
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

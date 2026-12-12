package cardwise

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import cardwise.auth.IosTokenStore

fun MainViewController() = ComposeUIViewController {
    App(remember { IosTokenStore() })
}

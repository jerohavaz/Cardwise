package cardwise.auth

import cardwise.api.Tokens

/**
 * Stores the access and refresh token securely on the device.
 * Each platform provides its own implementation.
 */
interface TokenStore {
    fun save(tokens: Tokens)
    fun load(): Tokens?
    fun clear()
}

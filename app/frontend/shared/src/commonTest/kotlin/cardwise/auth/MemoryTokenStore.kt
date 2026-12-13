package cardwise.auth

import cardwise.api.Tokens

/** Keeps the tokens in memory, so the tests need no platform storage. */
class MemoryTokenStore : TokenStore {
    private var tokens: Tokens? = null
    override fun save(tokens: Tokens) { this.tokens = tokens }
    override fun load(): Tokens? = tokens
    override fun clear() { tokens = null }
}

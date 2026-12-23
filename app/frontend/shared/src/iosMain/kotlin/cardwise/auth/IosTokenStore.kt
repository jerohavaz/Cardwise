package cardwise.auth

import cardwise.api.Tokens
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.posix.memcpy

/**
 * Stores the tokens in the iOS Keychain as generic passwords.
 *
 * The items are only readable after the device was unlocked once since boot
 * (so background token refreshes still work) and never leave this device
 * (no iCloud Keychain sync, not restored to other devices from backups).
 *
 * @param service Keychain service name grouping both tokens. Tests use their own
 *   name so they never touch the real session.
 */
@OptIn(ExperimentalForeignApi::class)
class IosTokenStore(private val service: String = DEFAULT_SERVICE) : TokenStore {

    override fun save(tokens: Tokens) {
        try {
            write(ACCESS, tokens.accessToken)
            write(REFRESH, tokens.refreshToken)
        } catch (e: IllegalStateException) {
            // Never leave a half-written session behind.
            clear()
            throw e
        }
    }

    override fun load(): Tokens? {
        val access = read(ACCESS) ?: return null
        val refresh = read(REFRESH) ?: return null
        return Tokens(access, refresh)
    }

    override fun clear() {
        val status = withQuery(kSecClass to kSecClassGenericPassword, kSecAttrService to service) {
            SecItemDelete(it)
        }
        check(status == errSecSuccess || status == errSecItemNotFound) {
            "Keychain delete failed (OSStatus $status)"
        }
    }

    private fun write(account: String, value: String) {
        delete(account)
        val status = withQuery(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to service,
            kSecAttrAccount to account,
            kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData to value.encodeToByteArray().toNSData(),
        ) { SecItemAdd(it, null) }
        check(status == errSecSuccess) { "Keychain add failed for $account (OSStatus $status)" }
    }

    private fun read(account: String): String? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = withQuery(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to service,
            kSecAttrAccount to account,
            kSecReturnData to kCFBooleanTrue,
            kSecMatchLimit to kSecMatchLimitOne,
        ) { SecItemCopyMatching(it, result.ptr) }
        if (status != errSecSuccess) return@memScoped null
        (CFBridgingRelease(result.value) as? NSData)?.toByteArray()?.decodeToString()
    }

    private fun delete(account: String) {
        withQuery(
            kSecClass to kSecClassGenericPassword,
            kSecAttrService to service,
            kSecAttrAccount to account,
        ) { SecItemDelete(it) }
    }

    /**
     * Builds a CFDictionary from [entries] and releases it afterwards.
     * Values may be CF references or Kotlin/Objective-C objects (String, NSData),
     * which are bridged to CF for the duration of [block].
     */
    private inline fun <T> withQuery(
        vararg entries: Pair<CFStringRef?, Any?>,
        block: (CFDictionaryRef?) -> T,
    ): T {
        val dict = CFDictionaryCreateMutable(
            kCFAllocatorDefault,
            entries.size.convert(),
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        )
        val bridged = mutableListOf<CFTypeRef?>()
        try {
            for ((key, value) in entries) {
                val cfValue: CFTypeRef? = when (value) {
                    is String, is NSData -> CFBridgingRetain(value).also { bridged += it }
                    else -> value as CFTypeRef?
                }
                CFDictionaryAddValue(dict, key, cfValue)
            }
            return block(dict)
        } finally {
            // The dictionary retains its values itself, so our bridge references can go.
            bridged.forEach { CFRelease(it) }
            CFRelease(dict)
        }
    }

    private fun ByteArray.toNSData(): NSData = usePinned {
        NSData.create(bytes = it.addressOf(0), length = size.convert())
    }

    private fun NSData.toByteArray(): ByteArray {
        val bytes = ByteArray(length.toInt())
        if (bytes.isNotEmpty()) {
            bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
        }
        return bytes
    }

    private companion object {
        const val DEFAULT_SERVICE = "cardwise.tokens"
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
    }
}

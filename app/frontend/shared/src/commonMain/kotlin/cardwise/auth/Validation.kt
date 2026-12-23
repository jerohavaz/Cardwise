package cardwise.auth

/** Length of the sign-in code. */
const val CodeLength = 6

/** Same rule as the backend: 3–30 characters, letters, numbers and _. */
private val UsernamePattern = Regex("^[a-zA-Z0-9_]{3,30}$")

fun isValidUsername(username: String): Boolean = UsernamePattern.matches(username)

/** Rough check so the button only gets enabled for something that looks like an email. The backend checks properly. */
fun isValidEmail(email: String): Boolean {
    val value = email.trim()
    val at = value.indexOf('@')
    if (at <= 0 || at != value.lastIndexOf('@') || value.any { it.isWhitespace() }) return false
    val dot = value.lastIndexOf('.')
    return dot > at + 1 && dot < value.length - 1
}

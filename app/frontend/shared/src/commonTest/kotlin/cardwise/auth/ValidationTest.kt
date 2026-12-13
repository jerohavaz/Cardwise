package cardwise.auth

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ValidationTest {

    @Test
    fun usernameFollowsBackendRule() {
        assertTrue(isValidUsername("alex_123"))
        assertTrue(isValidUsername("abc"))
        assertTrue(isValidUsername("a".repeat(30)))
        assertFalse(isValidUsername("ab"))
        assertFalse(isValidUsername("a".repeat(31)))
        assertFalse(isValidUsername("alex-123"))
        assertFalse(isValidUsername("alex 123"))
        assertFalse(isValidUsername("jürgen"))
    }

    @Test
    fun emailNeedsAtAndDomain() {
        assertTrue(isValidEmail("alex@cardwise.app"))
        assertTrue(isValidEmail("  alex@cardwise.app "))
        assertFalse(isValidEmail("alex"))
        assertFalse(isValidEmail("alex@cardwise"))
        assertFalse(isValidEmail("@cardwise.app"))
        assertFalse(isValidEmail("alex@@cardwise.app"))
        assertFalse(isValidEmail("alex@cardwise."))
        assertFalse(isValidEmail("al ex@cardwise.app"))
    }
}

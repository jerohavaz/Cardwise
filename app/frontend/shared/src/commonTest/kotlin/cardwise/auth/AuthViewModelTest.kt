package cardwise.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Lets the fake's network delays pass (up to two calls). Does not run the countdown to the end. */
    private fun TestScope.settle() {
        advanceTimeBy(2_000)
        runCurrent()
    }

    private fun TestScope.fake(signedIn: Boolean = false) = FakeAuthService(signedIn, testScheduler.timeSource)

    private fun TestScope.signInUntilCode(vm: AuthViewModel, email: String = "alex@cardwise.app") {
        vm.onEmailChange(email)
        vm.submitEmail()
        settle()
    }

    @Test
    fun startsOnEmailWhenNobodyIsSignedIn() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        assertEquals(AuthStep.Loading, vm.state.step)
        settle()
        assertEquals(AuthStep.Email, vm.state.step)
    }

    @Test
    fun startsOnHomeWhenSignedIn() = runTest(dispatcher) {
        val vm = AuthViewModel(fake(signedIn = true))
        settle()
        assertEquals(AuthStep.SignedIn, vm.state.step)
        assertEquals("demo", vm.state.signedInAs)
    }

    // The profile shows the email, also when the app starts with a session and nothing was typed.
    @Test
    fun signedInUserHasTheEmailFromTheBackend() = runTest(dispatcher) {
        val vm = AuthViewModel(fake(signedIn = true))
        settle()
        assertEquals("demo@cardwise.app", vm.state.email)
    }

    @Test
    fun newUserGoesThroughEmailCodeAndUsername() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        settle()

        signInUntilCode(vm)
        assertEquals(AuthStep.Code, vm.state.step)

        vm.onCodeChange(FakeAuthService.Code)
        vm.submitCode()
        settle()
        assertEquals(AuthStep.Username, vm.state.step)

        vm.onUsernameChange("alex_123")
        vm.submitUsername()
        settle()
        assertEquals(AuthStep.SignedIn, vm.state.step)
        assertEquals("alex_123", vm.state.signedInAs)
    }

    @Test
    fun wrongCodeShowsErrorAndStaysOnCode() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        settle()
        signInUntilCode(vm)

        vm.onCodeChange("111111")
        vm.submitCode()
        settle()
        assertEquals(AuthStep.Code, vm.state.step)
        assertEquals(AuthError.WrongCode, vm.state.error)

        vm.onCodeChange("11111")
        assertNull(vm.state.error, "typing clears the error")
    }

    @Test
    fun codeInputKeepsOnlySixDigits() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        vm.onCodeChange("12a 3-4")
        assertEquals("1234", vm.state.code)
    }

    @Test
    fun takenUsernameShowsError() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        settle()
        signInUntilCode(vm)
        vm.onCodeChange(FakeAuthService.Code)
        vm.submitCode()
        settle()

        vm.onUsernameChange("taken")
        vm.submitUsername()
        settle()
        assertEquals(AuthStep.Username, vm.state.step)
        assertEquals(AuthError.UsernameTaken, vm.state.error)
    }

    @Test
    fun invalidUsernameCannotBeSubmitted() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        vm.onUsernameChange("ab")
        assertFalse(vm.state.canSubmitUsername)
        vm.onUsernameChange("alex-123")
        assertFalse(vm.state.canSubmitUsername)
    }

    @Test
    fun resendCountsDownFromResendAfter() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        settle()
        signInUntilCode(vm)
        val start = vm.state.resendSeconds
        assertTrue(start in 58..60, "was $start")
        assertFalse(vm.state.canResendCode)

        advanceTimeBy(70_000)
        runCurrent()
        assertEquals(0, vm.state.resendSeconds)
        assertTrue(vm.state.canResendCode)

        vm.resendCode()
        settle()
        assertNull(vm.state.error)
        assertTrue(vm.state.resendSeconds > 0)
    }

    @Test
    fun returningUserSkipsUsername() = runTest(dispatcher) {
        val vm = AuthViewModel(fake())
        settle()
        signInUntilCode(vm)
        vm.onCodeChange(FakeAuthService.Code)
        vm.submitCode()
        settle()
        vm.onUsernameChange("alex")
        vm.submitUsername()
        settle()
        vm.logout()
        settle()
        assertEquals(AuthStep.Email, vm.state.step)

        advanceTimeBy(FakeAuthService.ResendAfter.inWholeMilliseconds)
        signInUntilCode(vm)
        vm.onCodeChange(FakeAuthService.Code)
        vm.submitCode()
        settle()
        assertEquals(AuthStep.SignedIn, vm.state.step)
        assertEquals("alex", vm.state.signedInAs)
    }

    @Test
    fun logoutEndsOnEmailEvenIfBackendFails() = runTest(dispatcher) {
        val failing = object : AuthService by fake(signedIn = true) {
            override suspend fun logout() = throw AuthException(AuthError.Network)
        }
        val vm = AuthViewModel(failing)
        settle()
        assertEquals(AuthStep.SignedIn, vm.state.step)

        vm.logout()
        settle()
        assertEquals(AuthStep.Email, vm.state.step)
        assertNull(vm.state.error)
    }

    @Test
    fun logoutEverywhereEndsOnEmail() = runTest(dispatcher) {
        val vm = AuthViewModel(fake(signedIn = true))
        settle()

        vm.logoutEverywhere()
        settle()
        assertEquals(AuthStep.Email, vm.state.step)
    }

    @Test
    fun logoutEverywhereStaysSignedInIfBackendFails() = runTest(dispatcher) {
        val failing = object : AuthService by fake(signedIn = true) {
            override suspend fun logoutAll() = throw AuthException(AuthError.Network)
        }
        val vm = AuthViewModel(failing)
        settle()

        vm.logoutEverywhere()
        settle()
        assertEquals(AuthStep.SignedIn, vm.state.step)
        assertTrue(vm.state.logoutFailed)
        assertFalse(vm.state.isBusy)
    }

    @Test
    fun aChangedEmailLeadsToSignInWithTheNewAddress() = runTest(dispatcher) {
        val vm = AuthViewModel(fake(signedIn = true))
        settle()

        vm.emailChanged("new@cardwise.app")
        assertEquals(AuthStep.Email, vm.state.step)
        assertEquals("new@cardwise.app", vm.state.email)
        assertTrue(vm.state.emailChanged)
        assertTrue(vm.state.canSubmitEmail)
    }
}

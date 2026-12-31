package cardwise.profile

import cardwise.auth.AuthError
import cardwise.auth.FakeAuthService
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
class EmailChangeViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** The address of the user signed in to the fake. */
    private val current = "demo@cardwise.app"

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /** Lets the fake's network delay pass. Does not run the countdown to the end. */
    private fun TestScope.settle() {
        advanceTimeBy(2_000)
        runCurrent()
    }

    private fun TestScope.viewModel() = EmailChangeViewModel(FakeAuthService(signedIn = true, testScheduler.timeSource))

    private fun TestScope.enterCode(vm: EmailChangeViewModel, code: String, onChanged: (String) -> Unit = {}) {
        vm.onCodeChange(code)
        vm.submitCode(onChanged)
        settle()
    }

    private fun TestScope.startChange(vm: EmailChangeViewModel) {
        vm.onEmailChange(" new@cardwise.app ")
        vm.start()
        settle()
    }

    @Test
    fun theOwnAddressCannotBeTheNewOne() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onEmailChange("Demo@cardwise.app")
        assertFalse(vm.state.canSubmitEmail(current))
        vm.onEmailChange("new@cardwise.app")
        assertTrue(vm.state.canSubmitEmail(current))
    }

    @Test
    fun bothCodesChangeTheAddress() = runTest(dispatcher) {
        val vm = viewModel()
        var changedTo: String? = null
        startChange(vm)
        assertEquals(EmailChangeStep.CurrentCode, vm.state.step)

        enterCode(vm, FakeAuthService.Code) { changedTo = it }
        assertEquals(EmailChangeStep.NewCode, vm.state.step)
        assertEquals("", vm.state.code)
        assertNull(changedTo)

        enterCode(vm, FakeAuthService.Code) { changedTo = it }
        assertEquals("new@cardwise.app", changedTo)
    }

    @Test
    fun aWrongCodeStaysOnItsStep() = runTest(dispatcher) {
        val vm = viewModel()
        var changed = false
        startChange(vm)

        enterCode(vm, "000000")
        assertEquals(EmailChangeStep.CurrentCode, vm.state.step)
        assertEquals(AuthError.WrongCode, vm.state.error)

        enterCode(vm, FakeAuthService.Code)
        enterCode(vm, "000000") { changed = true }
        assertEquals(EmailChangeStep.NewCode, vm.state.step)
        assertEquals(AuthError.WrongCode, vm.state.error)
        assertFalse(changed)
        assertFalse(vm.state.isBusy)
    }

    @Test
    fun aNewCodeForTheCurrentAddressWaitsForTheCooldown() = runTest(dispatcher) {
        val vm = viewModel()
        startChange(vm)
        assertFalse(vm.state.canSend)

        advanceTimeBy(FakeAuthService.ResendAfter.inWholeMilliseconds)
        runCurrent()
        assertTrue(vm.state.canSend)

        vm.resend()
        settle()
        assertEquals(EmailChangeStep.CurrentCode, vm.state.step)
        assertNull(vm.state.error)
        assertFalse(vm.state.canSend)
    }

    @Test
    fun aNewCodeForTheNewAddressStaysOnItsStepAndChangesTheAddress() = runTest(dispatcher) {
        val vm = viewModel()
        var changedTo: String? = null
        startChange(vm)
        advanceTimeBy(FakeAuthService.ResendAfter.inWholeMilliseconds)
        enterCode(vm, FakeAuthService.Code)
        // The code for the new address has just been sent, so the next one has to wait.
        assertFalse(vm.state.canSend)

        advanceTimeBy(FakeAuthService.ResendAfter.inWholeMilliseconds)
        runCurrent()
        vm.resend()
        settle()
        assertEquals(EmailChangeStep.NewCode, vm.state.step)
        assertNull(vm.state.error)
        assertFalse(vm.state.canSend)

        enterCode(vm, FakeAuthService.Code) { changedTo = it }
        assertEquals("new@cardwise.app", changedTo)
    }

    @Test
    fun backFromACodeLeadsToTheAddressAndKeepsIt() = runTest(dispatcher) {
        val vm = viewModel()
        startChange(vm)

        vm.changeEmail()
        assertEquals(EmailChangeStep.NewEmail, vm.state.step)
        assertEquals(" new@cardwise.app ", vm.state.newEmail)
        // The backend takes no new start yet.
        assertFalse(vm.state.canSubmitEmail(current))
    }

    @Test
    fun openingThePageAgainBeginsWithTheFirstStep() = runTest(dispatcher) {
        val vm = viewModel()
        startChange(vm)

        vm.reset()
        assertEquals(EmailChangeUiState(), vm.state)
    }
}

package cardwise.profile

import cardwise.api.generated.models.GetMeOutputBody
import kotlin.test.Test
import kotlin.test.assertEquals

class ProfileTest {

    private fun me(displayName: String?) = GetMeOutputBody(
        avatarUrl = null,
        bio = null,
        displayName = displayName,
        email = "alex@cardwise.app",
        friendCount = 0,
        onboardingRequired = false,
        totalCards = 0,
        uniqueCards = 0,
        userId = "1",
        username = "alex",
    )

    @Test
    fun theDisplayNameIsShownIfThereIsOne() = assertEquals("Alex K.", me("Alex K.").shownName)

    @Test
    fun theUsernameIsShownWithoutADisplayName() = assertEquals("alex", me(null).shownName)

    @Test
    fun aTextIsCutToItsLimit() {
        assertEquals("abc", limited("abcdef", 3))
        assertEquals("abc", limited("abc", 3))
    }

    @Test
    fun anEmojiAtTheLimitIsNotCutInHalf() = assertEquals("ab", limited("ab\uD83D\uDE00", 3))
}

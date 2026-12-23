package cardwise.scan.recognition

import kotlin.test.Test
import kotlinx.coroutines.runBlocking

class IosScannerTest {
    @Test
    fun encoderMatchesBundleGoldenVector() = runBlocking {
        assertEncoderGolden(IosScannerPlatform(), .999)
    }
}

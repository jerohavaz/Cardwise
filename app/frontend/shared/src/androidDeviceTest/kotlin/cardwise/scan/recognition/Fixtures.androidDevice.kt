package cardwise.scan.recognition

import cardwise.shared.generated.resources.Res
import kotlinx.coroutines.runBlocking

private const val BUNDLE = "build/generated/scannerResources/commonMain/"

// build.gradle.kts tells the test runner to skip tests with this annotation.
actual annotation class HostOnly

// On a device, the scanner bundle comes from the app resources. The Python fixtures are host files;
// tests that need them are marked @HostOnly.
internal actual fun readModuleFile(path: String): ByteArray {
    require(path.startsWith(BUNDLE)) { "$path is a host file; mark the test @HostOnly" }
    return runBlocking { Res.readBytes(path.removePrefix(BUNDLE)) }
}

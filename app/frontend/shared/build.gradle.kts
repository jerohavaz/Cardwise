import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.openapiGenerator)
}

// Scanner model downloads

abstract class DownloadScannerArchive : DefaultTask() {

    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputFile
    abstract val archive: RegularFileProperty

    @TaskAction
    fun download() {
        val target = archive.get().asFile
        target.parentFile.mkdirs()

        val expectedHash = sha256.get()

        require(expectedHash.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Invalid SHA-256 checksum for ${target.name}"
        }

        val temporary = target.resolveSibling(
            "${target.name}.part"
        )

        val digest = MessageDigest.getInstance("SHA-256")

        try {
            logger.lifecycle("Downloading ${url.get()}")

            val connection = URI.create(url.get())
                .toURL()
                .openConnection()
                .apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                }

            DigestInputStream(
                connection.getInputStream(),
                digest
            ).use { input ->
                temporary.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            val actualHash = HexFormat.of()
                .formatHex(digest.digest())

            check(actualHash.equals(expectedHash, ignoreCase = true)) {
                "SHA-256 verification failed for ${target.name}"
            }

            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )

            logger.lifecycle("Verified ${target.name}")
        } finally {
            temporary.delete()
        }
    }
}

val scannerVersion = providers
    .gradleProperty("scannerVersion").get()

val scannerRepository = providers
    .gradleProperty("scannerRepository").get()

val scannerReleaseUrl =
    "https://github.com/$scannerRepository/releases/download/$scannerVersion"

// Keep downloaded archives outside build/ so they survive Gradle clean.
val scannerCache = rootProject.layout.projectDirectory.dir(
    ".gradle/scanner-models/$scannerVersion"
)

fun registerScannerResources(
    sourceSet: String,
    asset: String,
    checksumProperty: String
): TaskProvider<Sync> {
    val suffix = sourceSet.replaceFirstChar {
        it.uppercaseChar()
    }

    val archivePath = scannerCache.file(asset)
    val checksum = providers.gradleProperty(checksumProperty)

    val downloadTask =
        tasks.register<DownloadScannerArchive>(
            "download${suffix}Scanner"
        ) {
            group = "scanner"
            description = "Downloads scanner assets for $sourceSet"

            url.set("$scannerReleaseUrl/$asset")
            sha256.set(checksum)
            archive.set(archivePath)
        }

    return tasks.register<Sync>(
        "prepare${suffix}Scanner"
    ) {
        group = "scanner"
        description = "Prepares scanner resources for $sourceSet"

        dependsOn(downloadTask)

        into(
            layout.buildDirectory.dir(
                "generated/scannerResources/$sourceSet"
            )
        )

        // Preserve existing Compose resources.
        from("src/$sourceSet/composeResources") {
            exclude("files/scanner/**")
        }

        // Include downloaded scanner assets.
        from(zipTree(archivePath)) {
            into("files/scanner")
        }
    }
}

val commonScanner = registerScannerResources(
    sourceSet = "commonMain",
    asset = "scanner-common.zip",
    checksumProperty = "scannerCommonSha256"
)

val androidScanner = registerScannerResources(
    sourceSet = "androidMain",
    asset = "scanner-android.zip",
    checksumProperty = "scannerAndroidSha256"
)

val iosScanner = registerScannerResources(
    sourceSet = "iosMain",
    asset = "scanner-ios.zip",
    checksumProperty = "scannerIosSha256"
)

// Register generated resources with Compose Multiplatform.
compose.resources {
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(
            commonScanner.map { it.destinationDir }
        )
    )

    customDirectory(
        sourceSetName = "androidMain",
        directoryProvider = layout.dir(
            androidScanner.map { it.destinationDir }
        )
    )

    customDirectory(
        sourceSetName = "iosMain",
        directoryProvider = layout.dir(
            iosScanner.map { it.destinationDir }
        )
    )
}

// API models and calls are generated from the backend's OpenAPI spec
// (`make openapi` in app/backend).
val openApiOutput = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin")
    library.set("multiplatform")
    inputSpec.set(rootProject.file("../openapi/openapi.json"))
    outputDir.set(openApiOutput)
    packageName.set("cardwise.api.generated")
    cleanupOutput.set(true)

    configOptions.put("dateLibrary", "string")

    // Avoids an enum entry called `name`.
    configOptions.put("enumPropertyNaming", "UPPERCASE")

    // The generated ErrorDetail uses `Any`, which kotlinx.serialization
    // cannot handle. Map error bodies to a plain JsonObject.
    schemaMappings.set(
        mapOf(
            "ErrorModel" to "kotlinx.serialization.json.JsonObject",
            "ErrorDetail" to "kotlinx.serialization.json.JsonObject",
        )
    )
}

val generatedApiSources =
    files(openApiOutput.map { it.dir("src/commonMain/kotlin") })
        .builtBy(tasks.openApiGenerate)

// The backend address is baked in at build time.
val apiBaseUrl = providers
    .environmentVariable("CARDWISE_API_URL")
    .orElse("http://localhost:8080/")

val generateBuildConfig by tasks.registering {
    val url = apiBaseUrl
    val dir = layout.buildDirectory.dir("generated/buildConfig")

    inputs.property("apiBaseUrl", url)
    outputs.dir(dir)

    doLast {
        val file = dir.get().file("cardwise/BuildConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "package cardwise\n\n" +
                "internal const val ApiBaseUrl = \"${url.get()}\"\n"
        )
    }
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    android {
        namespace = "cardwise.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }

        androidResources {
            enable = true
        }

        withHostTest {
            isIncludeAndroidResources = true
        }

        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner =
                "androidx.test.runner.AndroidJUnitRunner"

            // Tests that read fixture files from the host
            // cannot run on a device.
            instrumentationRunnerArguments["notAnnotation"] =
                "cardwise.scan.recognition.HostOnly"
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildConfig)
            kotlin.srcDir(generatedApiSources)
        }

        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.tink.android)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.view)
            implementation(libs.onnxruntime.android)
            implementation(libs.mlkit.textRecognition)
        }

        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.vico.multiplatform)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.contentNegotiation)
            implementation(libs.ktor.client.auth)
            implementation(libs.ktor.serialization.json)
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }

        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }

        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.testRunner)
        }
    }
}

// Android host tests require the downloaded common scanner assets.
tasks.matching {
    it.name == "testAndroidHostTest"
}.configureEach {
    dependsOn(commonScanner)
}

// Scanner parity tests read fixture files from the module directory,
// including on the iOS simulator.
tasks.withType<
    org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest
>().configureEach {
    dependsOn(commonScanner)

    environment(
        "SIMCTL_CHILD_CARDWISE_SHARED_DIR",
        projectDir.absolutePath
    )

    environment(
        "CARDWISE_SHARED_DIR",
        projectDir.absolutePath
    )
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}

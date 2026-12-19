import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.openapiGenerator)
}

// API models and calls are generated from the backend's OpenAPI spec (`make openapi` in app/backend).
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
    // The generated ErrorDetail uses `Any`, which kotlinx.serialization cannot handle.
    // The app does not read error bodies, so map them to a plain JsonObject.
    schemaMappings.set(
        mapOf(
            "ErrorModel" to "kotlinx.serialization.json.JsonObject",
            "ErrorDetail" to "kotlinx.serialization.json.JsonObject",
        )
    )
}

val generatedApiSources = files(openApiOutput.map { it.dir("src/commonMain/kotlin") })
    .builtBy(tasks.openApiGenerate)

// The backend address is baked in at build time, e.g. `CARDWISE_API_URL=https://example.org/ ./gradlew ...`.
val apiBaseUrl = providers.environmentVariable("CARDWISE_API_URL").orElse("http://localhost:8080/")

val generateBuildConfig by tasks.registering {
    val url = apiBaseUrl
    val dir = layout.buildDirectory.dir("generated/buildConfig")
    inputs.property("apiBaseUrl", url)
    outputs.dir(dir)
    doLast {
        val file = dir.get().file("cardwise/BuildConfig.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package cardwise\n\ninternal const val ApiBaseUrl = \"${url.get()}\"\n")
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
           instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
           // Tests that read fixture files from the host cannot run on a device.
           instrumentationRunnerArguments["notAnnotation"] = "cardwise.scan.recognition.HostOnly"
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

// The scanner parity tests read fixture files from the module directory, also on the iOS simulator.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    environment("SIMCTL_CHILD_CARDWISE_SHARED_DIR", projectDir.absolutePath)
    environment("CARDWISE_SHARED_DIR", projectDir.absolutePath)
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}
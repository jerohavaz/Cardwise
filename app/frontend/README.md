This is a Kotlin Multiplatform project targeting Android, iOS.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/shared](./shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./shared/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./shared/src/jvmMain/kotlin)
    folder is the appropriate location.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :androidApp:assembleDebug`
- iOS app: open the [/iosApp](./iosApp) directory in Xcode and run it from there.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :shared:testAndroidHostTest`
- iOS tests: `./gradlew :shared:iosSimulatorArm64Test`

### Running against the local backend

1. Start the backend (see the [Backend README](../backend/README.md)):
   `docker compose up -d` in `app/backend`
2. Check that it runs: [localhost:8080/healthz](http://localhost:8080/healthz) shows `ok`.
3. The app talks to `http://localhost:8080/` by default, set `CARDWISE_API_URL` when building to use another backend.
   - iOS simulator: works as it is.
   - Android emulator or USB device: forward the port once after it has started.

```shell
adb reverse tcp:8080 tcp:8080
```

The forwarding is lost when the emulator restarts. Without it the sign-in screen shows "Keine Verbindung zum Server".

In development the backend does not send emails; it writes the sign-in code to its log (`make logs` in `app/backend`).

To verify the connection, run the integration test (needs the running backend):

- Android: `./gradlew :shared:testAndroidHostTest --tests "cardwise.api.ApiIntegrationTest"`
- iOS: `./gradlew :shared:iosSimulatorArm64Test --tests "cardwise.api.ApiIntegrationTest"`

### API client

The API models and calls (package `cardwise.api.generated`) are generated from the backend's OpenAPI spec
[`app/openapi/openapi.json`](../openapi/openapi.json) on every Gradle build (task `:shared:openApiGenerate`,
output in `shared/build/generated/openapi`). Don't edit the generated code; [`Api.kt`](./shared/src/commonMain/kotlin/cardwise/api/Api.kt) wraps it for the app.

When the backend API changes, run `make openapi` in `app/backend` and commit the updated spec.

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…
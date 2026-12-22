# VN Patch Radar

Find patches for the visual novels installed on a Steam Deck or Ayn Thor.

The app is at an early stage: it only shows a placeholder screen. See the
[epic](https://github.com/martin-t-t/vn-patch-radar/issues/1) for the plan.

## Modules

| Module | Role |
|---|---|
| `core` | Models, VNDB lookups for visual novels and patches, and the `GameDetector` and `PatchSource` interfaces |
| `ui` | Shared Compose screens: library, patches and settings |
| `androidApp` | Android app, for the Ayn Thor |
| `desktopApp` | Desktop app, for the Steam Deck |

## Requirements

- JDK 21, with `JAVA_HOME` pointing to it.
- For Android only: the Android SDK, with `ANDROID_HOME` pointing to it. Android Studio installs it.

The Gradle wrapper downloads everything else. On Windows, use `gradlew.bat` instead of `./gradlew`.

## Build and run

Desktop:

```sh
./gradlew :desktopApp:run                  # run from source
./gradlew :desktopApp:createDistributable  # app folder in desktopApp/build/compose/binaries/main/app
```

The app folder only runs on the operating system it was built on, so build on Linux for the Steam Deck.

Android, with a device connected over USB debugging:

```sh
./gradlew :androidApp:installDebug   # build and install
./gradlew :androidApp:assembleDebug  # APK in androidApp/build/outputs/apk/debug
```

## Checks

```sh
./gradlew ktlintCheck   # style; ktlintFormat fixes most problems
./gradlew :core:jvmTest :ui:jvmTest :desktopApp:test :androidApp:testDebugUnitTest
```

CI runs these and both builds on every pull request.

# VN Patch Radar

Find patches for the visual novels installed on a Steam Deck, Ayn Thor or PC.

The app finds your installed games in Steam or GameNative, looks up the visual novels on [VNDB](https://vndb.org), and
shows the translations, restoration patches and fixes that exist for them, with links. It can also install ZIP and 7Z
patches, and undo that. It downloads patches itself from GitHub and from links to a file. For all others, it opens the
page and notices the file that you download there. On the Deck and PC, it can start the installer of a patch as well,
also when that is in an archive. On the Thor, it patches games that GameNative keeps on an SD card or USB drive. For
others, it gets the patch ready with a script that GameNative runs, and shows how to start it.

See [how to install it](docs/install.md). It has not been tested on a Steam Deck or Ayn Thor yet; the
[epic](https://github.com/martin-t-t/vn-patch-radar/issues/1) has the plan.

## Modules

| Module | Role |
|---|---|
| `core` | Models, VNDB lookups for visual novels and patches, and the `GameDetector` and `PatchSource` interfaces |
| `patcher` | Installs patches into game folders, with backup and undo |
| `patching` | Connects `patcher`, downloads and game folders to the screens, for the desktop and Android |
| `ui` | Shared Compose screens: library, patches and settings |
| `androidApp` | Android app, for the Ayn Thor |
| `desktopApp` | Desktop app, for the Steam Deck and PC |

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

```sh
packaging/linux/build-appimage.sh          # AppImage in build/packages, on Linux
./gradlew :desktopApp:packageMsi           # installer in desktopApp/build/compose/binaries/main/msi, on Windows
```

Android, with a device connected over USB debugging:

```sh
./gradlew :androidApp:installDebug   # build and install
./gradlew :androidApp:assembleDebug  # APK in androidApp/build/outputs/apk/debug
```

## Checks

```sh
./gradlew ktlintCheck   # style; ktlintFormat fixes most problems
./gradlew :core:jvmTest :patcher:test :patching:test :ui:jvmTest :desktopApp:test :androidApp:testDebugUnitTest
```

CI runs these and both builds on every pull request. To release a version, see [releasing](docs/releasing.md).

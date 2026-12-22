# Validation

These are the commands CI runs on every pull request. On Windows, use `gradlew.bat`.

```json
{
  "validations": {
    "lint": {
      "command": "./gradlew ktlintCheck",
      "description": "Kotlin formatting and style (ktlint)",
      "enabled": true
    },
    "tests": {
      "command": "./gradlew :core:jvmTest :patcher:test :ui:jvmTest :desktopApp:test :androidApp:testDebugUnitTest",
      "description": "Unit and Compose UI tests",
      "enabled": true
    },
    "android_build": {
      "command": "./gradlew :androidApp:assembleDebug",
      "description": "Android debug APK",
      "enabled": true,
      "skip_on_fast": true
    },
    "desktop_build": {
      "command": "./gradlew :desktopApp:createDistributable",
      "description": "Desktop app with its own Java runtime, for the current operating system",
      "enabled": true,
      "skip_on_fast": true
    }
  }
}
```

Tasks of `androidApp` need the Android SDK. Without it, leave them to CI and report them as skipped.

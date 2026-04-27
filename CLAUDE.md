# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Local audiobook + music player for Android. Single Kotlin/Jetpack Compose app, single module (`:app`). Currently scaffolded as a hello-world; no playback or library code yet.

App ID / package: `com.neha.music`. Display name: "Music".

## Toolchain — non-obvious version constraints

This project deliberately uses the latest stable stack as of April 2026, which has tight inter-version coupling:

- **JDK 21** (required by AGP 9). JDK 17 will fail.
- **Gradle 9.4.1** (pinned in `gradle/wrapper/gradle-wrapper.properties`). AGP 9.2 rejects Gradle < 9.4.1.
- **AGP 9.2.0** with **built-in Kotlin** (`org.jetbrains.kotlin.android` plugin must NOT be applied — AGP 9 rejects it). The legacy `kotlinOptions { jvmTarget = ... }` block also doesn't exist; JVM target follows `compileOptions`.
- **Kotlin 2.3.21**, applied only via `org.jetbrains.kotlin.plugin.compose` (Compose Compiler is now a Kotlin plugin, not an AGP `composeOptions { kotlinCompilerExtensionVersion }` value).
- **compileSdk / targetSdk = 36**, **minSdk = 24**.
- **Compose BOM 2026.04.01** controls all `androidx.compose.*` versions.

If you bump any of AGP / Kotlin / Gradle, verify the matrix at https://developer.android.com/build/releases/gradle-plugin and https://kotl.in/gradle/agp-built-in-kotlin — they evolve together.

`local.properties` pins the SDK location and is gitignored (or should be).

## Common commands

Builds and installs assume `JAVA_HOME` points at JDK 21:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
```

(Already exported via `~/.zshrc`; only needed if env is missing.)

| Task | Command |
|------|---------|
| Build debug APK | `./gradlew assembleDebug` |
| Install to connected device (see Samsung note below) | `adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk` |
| Build + install in one step | `./gradlew installDebug` (then clean clone — see below) |
| Launch app | `adb shell am start -n com.neha.music/.MainActivity` |
| Logs | `adb logcat --pid=$(adb shell pidof -s com.neha.music)` |
| List connected devices | `adb devices` |
| Clean | `./gradlew clean` |

APK output: `app/build/outputs/apk/debug/app-debug.apk` (~11 MB).

## Samsung Dual App: install must target user 0

The test device (Samsung, serial `RZCW905GPJR`) has a permanent system user `95: DUAL_APP` alongside `0: Owner` and `150: Secure Folder`. Stock `adb install` and `./gradlew installDebug` install to **all current users**, which on this device duplicates the app into User 95 — visible in the launcher with a clone badge.

Always install with `--user 0`:
```sh
adb install --user 0 -r app/build/outputs/apk/debug/app-debug.apk
```

To clean a clone after the fact:
```sh
adb shell pm uninstall --user 95 com.neha.music
```

To inspect: `adb shell dumpsys package com.neha.music | grep "User [0-9]"`.

## Workflow notes

- No tests, no lint config, no CI yet — add as the project grows.
- No Android Studio in use; develop via Claude Code + CLI. There is no IDE-driven layout preview — to see UI changes, build and install on the physical device.
- The Gradle wrapper was generated outside this directory (Gradle 9 refuses to run `gradle wrapper` against a project with AGP plugins it can't resolve). To regenerate: `cd /tmp && mkdir gw && cd gw && touch settings.gradle && gradle wrapper --gradle-version <ver> --distribution-type bin && cp -r gradle gradlew gradlew.bat /path/to/project/`.

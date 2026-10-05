# Repository Guidelines

## Project Structure & Module Organization
STGUploader is a Java Android application for uploading photos from Sony cameras to Google Photos using Sony-PMCA-RE/OpenMemories.

- `app/src/main/java/org/bostwickenator/googlephotos/`: activities, authentication, uploads, file scanning, settings, and upload records.
- `app/src/main/java/com/github/ma1co/pmcademo/app/`: shared activity and logging helpers.
- `app/src/main/res/`: layouts, strings, styles, and image resources; permissions and activities belong in `app/src/main/AndroidManifest.xml`.
- `app/libs/`: bundled JAR dependencies. `oauth-library-release/` exposes a prebuilt OAuth AAR.
- Root Gradle files configure the build; `app/build.gradle` defines application dependencies and Android settings.

## Build, Test, and Development Commands
Run from the repository root; use `bash gradlew` because the wrapper is not executable in this checkout.

- `bash gradlew :app:assembleDebug`: build the debug APK under `app/build/outputs/apk/`.
- `bash gradlew :app:testDebugUnitTest`: run local unit tests.
- `bash gradlew :app:lint`: run Android lint.
- `bash gradlew :app:installDebug`: install on a connected Android device where ADB installation is supported.

Configure the Android SDK in untracked `local.properties`. The project specifies SDK 23 and Build Tools 28.0.3. The wrapper pins Gradle 4.1 while the Android plugin is 3.3.2; resolve their compatibility before expecting builds to succeed. Legacy dependency repositories may also require attention.

## Coding Style & Naming Conventions
Follow existing Java conventions: four-space indentation, braces on the same line, `PascalCase` classes, and `camelCase` methods and fields. Use lowercase underscore names for Android resources, such as `activity_settings.xml`. Keep code compatible with the minimum Android API level 10 and camera APIs. No dedicated formatter is configured; avoid unrelated formatting changes.

## Testing Guidelines
JUnit 4.12 is declared, but no tests or coverage thresholds are present. Add local tests under `app/src/test/java/`, mirroring production packages, with names such as `FilesystemScannerTest`. Validate camera-specific changes on supported hardware, including login, Wi-Fi, upload completion, and memory behavior for large files.

## Commit & Pull Request Guidelines
History uses short, descriptive subjects such as “Update to Google Photos API”; follow that style. PRs should explain the change, link relevant issues, and report build/test results and hardware used. Include screenshots for UI changes.

## Security & Configuration
Provide local `AuthCreds.java` with `CLIENT_ID` and `CLIENT_SECRET`; it is intentionally ignored. Never commit credentials, persisted tokens such as `C.DAT`, SDK paths, or generated APKs.

# Building AFTERTAPE APK via GitHub Actions & CLI

## 1. GitHub Actions CLI (`gh`)

Push your repository to GitHub (the workflow lives at `.github/workflows/build-apk.yml`). It runs automatically on pushes/PRs to `main` or `master`, or manually on demand:

```bash
# Trigger a debug APK build (runs unit tests + uploads artifact)
gh workflow run build-apk.yml -f build_type=debug

# Watch the latest workflow run live
gh run watch

# Download the built debug APK
gh run download --name AFTERTAPE-debug-apk
```

### Release APK (optional)

Add these repository secrets in **GitHub → Settings → Secrets and variables → Actions** (the signing alias expected by `app/build.gradle.kts` is `upload`):

- `KEYSTORE_BASE64` — base64-encoded contents of your release `.jks` keystore
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password

Then run:

```bash
gh workflow run build-apk.yml -f build_type=release
gh run watch
gh run download --name AFTERTAPE-release-apk
```

## 2. Local CLI Build

Requires **JDK 21+** (required by Robolectric 4.16.1 for Android SDK 36 unit tests; AGP 9.1.1 / Gradle 9.3.1 minimum is JDK 17) and the Android SDK (`ANDROID_SDK_ROOT` / `ANDROID_HOME`):

```bash
# Run unit tests and build debug APK
sh scripts/build-apk.sh

# Or run Gradle directly
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Output debug APK:
`app/build/outputs/apk/debug/app-debug.apk`

For a local release APK:

```bash
KEYSTORE_PATH=/path/to/my-upload-key.jks \
STORE_PASSWORD=... \
KEY_PASSWORD=... \
sh scripts/build-apk.sh release
```

## 3. Dependency Version Audit (`gradle/libs.versions.toml`)

| Library | Previous | Current | Notes |
| --- | --- | --- | --- |
| AndroidX Core (`core-ktx`) | `1.18.0` | `1.20.0` | Latest stable (`-ktx` folded into base module since `1.19.0`) |
| Activity Compose | `1.10.1` | `1.13.1` | Latest stable |
| Lifecycle (`runtime-ktx`, `viewmodel-compose`, `runtime-compose`) | `2.8.7` | `2.11.1` | Latest stable |
| Navigation Compose | `2.8.9` | `2.10.2` | Latest stable 2.x (Navigation 3 is a separate API) |
| CameraX (`core`, `camera2`, `lifecycle`, `view`, `video`, `effects`) | `1.5.0` | `1.7.0` | Latest stable (released Nov 2026) |
| Media3 (`common`, `exoplayer`, `ui`, `effect`, `transformer`) | `1.9.0` | `1.11.2` | Latest stable 1.11.x |
| Room (`runtime`, `ktx`, `compiler`) | `2.7.0` | `2.8.5` | Latest stable 2.x (Room 3 moves to `androidx.room3`) |
| DataStore Preferences | `1.1.7` | `1.3.0` | Latest stable |
| ExifInterface | `1.4.1` | `1.4.2` | Latest stable |
| Kotlinx Coroutines | `1.10.2` | `1.11.0` | Latest stable |
| Coil Compose | `2.7.0` | `2.7.0` | Kept on final 2.x; Coil 3 (`3.7.0`) changes package to `coil3` |
| AGP / Gradle / Kotlin / KSP / Compose BOM | `9.1.1` / `9.3.1` / `2.4.21` / `2.3.14` / `2026.06.01` | Unchanged | Matched toolchain baseline for `compileSdk 37` |

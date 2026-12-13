# Building exteraless

## Requirements

- JDK 21
- Android SDK (compileSdk 37, build-tools 36.0.0), NDK (`27.2.12479018`), CMake
- Python 3.11 (for building the embedded Chaquopy runtime)
- `nasm` (on Linux hosts for native dependencies)

## Local build

1. Clone with submodules:

```bash
git clone --recursive --shallow-submodules https://github.com/exteraless/exteraless.git
cd exteraless
```

If already cloned without submodules:

```bash
git submodule update --init --recursive --depth=1
```

2. Get `TELEGRAM_APP_ID` and `TELEGRAM_APP_HASH` from [my.telegram.org](https://my.telegram.org/auth) and create `local.properties` in the repo root:

```properties
TELEGRAM_APP_ID=<your_app_id>
TELEGRAM_APP_HASH=<your_app_hash>
```

If `python3` in `PATH` is not 3.11, point Chaquopy to it:

```properties
CHAQUOPY_BUILD_PYTHON=/usr/bin/python3.11
```

3. **(Optional) Release signing.** Put your keystore at `TMessagesProj/release.keystore` and add to `local.properties`:

```properties
KEYSTORE_PASS=<keystore_password>
ALIAS_NAME=<key_alias>
ALIAS_PASS=<key_password>
```

Without a keystore, Gradle falls back to the default Android debug signing key.

4. **(Optional) Push notifications & API keys:**
   - Replace `TMessagesProj/google-services.json` with your own Firebase config for `com.exteraless.app`.
   - `MAPS_API_KEY` (Google Maps, bound to package + signing cert) and `GLYPH_API_KEY` (Nothing Glyph SDK) can be added to `local.properties`.
   - For a custom metadata channel, set its numeric ID (without `-100`) in `BaseRemoteHelper.CHANNEL_METADATA_ID`.

5. Build:

```bash
NATIVE_TARGET=arm64-v8a ./gradlew :TMessagesProj:assembleDebug
```

For a release build:

```bash
NATIVE_TARGET=arm64-v8a ./gradlew :TMessagesProj:assembleRelease
```

### `NATIVE_TARGET` values

| Value | Output |
|---|---|
| `arm64-v8a` / `x86_64` | Single-ABI APK (faster build, smaller file) |
| `universal` or unset | Single APK containing both `arm64-v8a` and `x86_64` |
| `SKIP` | Java/Kotlin and resources only (skips CMake) |

32-bit ABIs are not built.

## GitHub Actions CI

Repository secrets for `.github/workflows/release.yml`:

- `LOCAL_PROPERTIES` — base64-encoded `local.properties` (`base64 -w0 local.properties`)
- `RELEASE_KEYSTORE` — base64-encoded `TMessagesProj/release.keystore`
- `TG_BOT_TOKEN`, `TG_API_ID`, `TG_API_HASH`, `TG_CHAT_ID` — optional, for posting built APKs to Telegram

### Release notes from commit messages

Every push to `main` builds a release APK and publishes a GitHub release (unless `[skip publish]` is in the head commit message).

- Write your changelog directly in the body of the last commit, or put it under a `Notes:` / `Changelog:` heading to exclude internal commit text above it.
- Commits since the previous release and a compare link are appended automatically.
- Add `Release: v13.4.6` (or `Release: auto` to read `APP_VERSION_NAME` from `gradle.properties`) and optionally `Title: ...` to cut a non-prerelease GitHub Release instead of a `ci-<sha>` pre-release.
- Add `[skip notes]` if the commit body is technical and should not appear in release notes.
- Manual runs via **Actions → Release Build → Run workflow** also accept `release_tag`, `title`, and `notes` inputs.

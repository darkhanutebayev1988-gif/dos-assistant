# F-Droid and reproducible builds checklist

This document tracks what is ready and what is still missing before Dos (`:core`) can be published on F-Droid,
including as a reproducible build. It was written for issue #6.

## Store metadata

- [x] `fastlane/metadata/android/en-US/` — `title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/24.txt`
- [x] `fastlane/metadata/android/kk/` — same files in Kazakh
- [x] `fastlane/metadata/android/ru/` — same files in Russian
- [ ] Screenshots / feature graphic (`images/phoneScreenshots/`, `images/featureGraphic.png`) — optional, not added yet
- [ ] Icon: F-Droid reads the launcher icon from the APK; check that it renders well in the F-Droid client

Limits checked: title ≤ 50 characters, short description ≤ 80 characters, full description ≤ 4000 characters,
changelog ≤ 500 characters.

## License and source

- [x] License is AGPL-3.0 (`LICENSE`), which F-Droid accepts
- [x] Public source repository: https://github.com/darkhanutebayev1988-gif/dos-assistant
- [ ] Tag each release (`vX.Y.Z`) so the F-Droid recipe can pin `commit:` to a tag
- [ ] Add the app metadata file in the F-Droid data repository (submission by merge request), with `Builds:` entries

## Build environment

- [x] JDK 17, Android SDK platform 34, build-tools 34.0.0 (same as CI, see `.github/workflows/ci.yml`)
- [x] NDK `27.1.12297006` and CMake `3.22.1` are pinned in `core/build.gradle.kts`
- [x] Native sources are pinned to exact commits: llama.cpp (`tools/fetch_llama.sh`) and whisper.cpp (`tools/fetch_whisper.sh`)
- [ ] Gradle wrapper version and the Android Gradle Plugin version must be available in F-Droid's build server; record them in the recipe
- [ ] The fetch scripts need network access at build time. For F-Droid, either vendor the native sources as git submodules
      pinned to the same commits, or add a `prebuild:` step that runs the scripts. Submodules are preferred for reproducibility.
- [ ] Consider a fixed build path / `SOURCE_DATE_EPOCH`-independent build; avoid embedding timestamps or absolute paths

## Signing and reproducibility

- [x] No signing keys or `signing.properties` are stored in the repository (ignored by `.gitignore`)
- [ ] For reproducible builds, F-Droid must be able to verify its own build against the developer's signed APK.
      Publish the release APK signed with the release key on GitHub Releases, and add `Binaries:` to the recipe.
- [ ] Release builds must not embed the signing block differences: F-Droid compares APKs ignoring the signature,
      but APK Signature Scheme v2/v3 padding and `dependencies.pb` metadata can still differ. Check with
      `diffoscope` between a local release build and the published APK.
- [ ] Disable `dependenciesInfo { includeInApk = false; includeInBundle = false }` if `dependencies.pb` causes a diff
- [ ] Per-ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86_64` + universal) produce several APKs; decide which ones F-Droid publishes
- [ ] The `min` build type is debug-signed; do not publish it as a release

## Dependencies

- [x] All declared dependencies are from Google Maven / Maven Central (AndroidX, Kotlin coroutines, Vosk, JNA)
- [ ] Check the licenses of the prebuilt native libraries inside `vosk-android` and `jna` AARs (Apache-2.0 expected)
- [ ] Check llama.cpp (MIT) and whisper.cpp (MIT) license notices are kept (`NOTICE`)
- [ ] No Google Play Services dependency is declared; confirm none is pulled in transitively
- [ ] Speech / language model files are not bundled; they are downloaded by the user. Document this for F-Droid reviewers.

## Security invariants (must stay true for every release)

- [x] `:core` has no `android.permission.INTERNET` (enforced by `./gradlew :core:verifyNoInternetPermission`)
- [x] Banking and payment apps stay blocked (`BankingDenylist`)
- [x] Cloud AI output from the optional `:gateway` companion is data only, never executed as a command
- [x] OTP/PIN/CVV codes and card numbers are masked in scam alerts
- [ ] `:gateway` is optional and separate; decide whether it is published on F-Droid as its own app

## Verification commands

```bash
sh tools/fetch_llama.sh
sh tools/fetch_whisper.sh
./gradlew test :core:verifyNoInternetPermission lint assembleDebug
```

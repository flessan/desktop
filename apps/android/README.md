# Native Android frontend

This directory is an independent Kotlin Android application. It does not link Rune or the desktop
crate. The UI uses Jetpack Compose, Material 3, ViewModel, StateFlow, coroutines, and Navigation
Compose.

## Git backends

- Desktop keeps the existing `git-core` subprocess backend and its integration tests.
- Android uses embedded libgit2 through the versioned `embedded-git` feature for local and HTTPS
  Git operations. This avoids a hidden dependency on a device-wide `git` executable. Desktop keeps
  its subprocess implementation and does not enable this feature.
- `graft-android` is a small JNI bridge to the Rust GitHub API client and the embedded Git backend.
  Git requests use a versioned JSON envelope and operation IDs for cancellation. Tokens are
  transient bridge arguments and are never returned in bridge responses.

Run `scripts/android-run.sh --build-only --abi arm64-v8a` (or `x86_64`) from the repository root.
The script cross-compiles the JNI shared library, stages it under `apps/android/build/nativeJniLibs`,
and invokes the Gradle wrapper for APK assembly. GitHub Actions performs the same build for both
ABIs. The shared library is generated output and is not committed.

## Storage and credentials

Repositories default to `filesDir/repositories`, which is private to the app. No all-files or
broad external-storage permission is requested. Access tokens are encrypted with an Android
Keystore AES/GCM key. The legacy JSON store is migrated without deleting the original file; token
migration is considered complete only after the encrypted value can be read back. Non-sensitive
preferences can be exported without accounts or tokens.

## Verification

GitHub Actions runs Rust tests (including the embedded backend), Kotlin JVM unit tests for
preferences and legacy migration, Android debug APK assembly, and release builds for both ABIs
with APK signature verification. Device/emulator instrumentation tests require a separately
configured emulator job and are not part of the default workflow. Local Gradle or Cargo build
results are not a substitute for those workflow results.

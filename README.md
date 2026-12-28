# Flessan Desktop

[![CI](https://github.com/flessan/desktop/actions/workflows/ci.yml/badge.svg)](https://github.com/flessan/desktop/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/flessan/desktop?display_name=tag)](https://github.com/flessan/desktop/releases/latest)

Flessan Desktop is an experimental native Git client inspired by GitHub Desktop. It is built in Rust with [Rune](https://github.com/anomalyco/rune), and targets macOS, Windows, and Linux.

This is an independent project and is not affiliated with or endorsed by GitHub. The desktop application began as a fork of [Graft](https://github.com/anomalyco/graft); this repository maintains the Flessan Desktop app, packaging, and release pipeline.

## Features

- **Changes and staging:** inspect working-tree changes, stage files or individual lines and hunks, stash changes, amend commits, and undo the latest commit.
- **Diff viewer:** unified and side-by-side layouts, syntax highlighting, word-level change highlights, whitespace controls, expandable context, and image comparisons.
- **History:** browse and search commits, compare branches, cherry-pick, reorder or squash commits, revert, reset, and work with tags.
- **Branches and worktrees:** create, rename, switch, merge, rebase, and remove branches and worktrees, with a conflict preview and resolver.
- **GitHub integration:** view pull requests and CI checks, open repositories on GitHub, and authenticate through GitHub CLI or a personal access token.
- **Native desktop integration:** platform-specific window controls, editor and terminal launchers, clipboard, file manager, and Trash support.
- **Android experiment:** the shared Rune UI can also be built as an Android debug APK. Android support is experimental.

## Downloads

Download the latest successful build from **[GitHub Releases](https://github.com/flessan/desktop/releases/latest)**.

| Platform | Release asset |
| --- | --- |
| macOS Apple silicon | `Flessan-Desktop-<version>-macos-arm64.zip` |
| Linux ARM64 | `Flessan-Desktop-<version>-linux-arm64.tar.gz` |
| Linux x86_64 | `Flessan-Desktop-<version>-linux-x86_64.tar.gz` |
| Windows x64 | `Flessan-Desktop-<version>-windows-x64.zip` |

### Platform notes

- **macOS:** the app is ad-hoc signed and is not notarized. After moving `Desktop.app` to Applications, Gatekeeper may require `xattr -dr com.apple.quarantine /Applications/Desktop.app` or a first-launch approval through Finder.
- **Linux:** requires a graphical X11 or Wayland session and runtime libraries for GTK 3, D-Bus, fontconfig, ALSA, udev, xkbcommon, and xkbcommon-x11. The tarball contains a per-user install guide.
- **Windows:** the executable is unsigned, so SmartScreen may display a warning. Extract the ZIP and run `desktop.exe`.

The build workflow publishes a versioned release only after all desktop platform builds and launch smoke tests pass. Each release tag includes the short commit SHA, so builds are traceable to the exact source revision.

## Build from source

### Requirements

- Rust stable toolchain (edition 2024).
- Git.
- On Linux, the development packages for GTK 3, D-Bus, fontconfig, ALSA, udev, xkbcommon, xkbcommon-x11, and `pkg-config`.

Clone the repository and run the app:

```sh
git clone https://github.com/flessan/desktop.git
cd desktop
cargo run --release --manifest-path apps/desktop/Cargo.toml -- /path/to/repository
```

Omit the repository path to open the current working directory:

```sh
cargo run --release --manifest-path apps/desktop/Cargo.toml
```

### Development checks

Run the same core checks used by CI:

```sh
cargo fmt --all --check
cargo test --workspace --all-targets --locked
cargo clippy --workspace --all-targets --locked -- -D warnings
```

### Android debug build

Android builds require the Android SDK and NDK, Kotlin compiler, and the Android build-tools utilities (`aapt2`, `d8`, `zipalign`, and `apksigner`). Set `ANDROID_NDK_LATEST_HOME` or `ANDROID_NDK_HOME` to the installed NDK directory, then run:

```sh
rustup target add x86_64-linux-android
scripts/android-run.sh --build-only --abi x86_64
```

The generated APK is written under `target/android/graft-android/x86_64/`.

## Repository layout

- `crates/git-core` — Git subprocess engine, diff and history parsing, GitHub integration, and persistence.
- `apps/desktop` — shared Rune application library and native desktop executable.
- `apps/android` — Android entry point for the shared Rune application.
- `packaging/` — platform packaging scripts used by release CI.
- `.github/workflows/ci.yml` — formatting, tests, Clippy, and Android checks.
- `.github/workflows/build.yml` — cross-platform release builds and GitHub Release publishing.

## License

MIT. See [LICENSE](LICENSE).

## Acknowledgements

- [Graft](https://github.com/anomalyco/graft), the original Rust/Rune Git client this project builds upon.
- [Rune](https://github.com/anomalyco/rune), the native UI framework.

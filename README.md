<img width="1519" alt="image" src="https://github.com/user-attachments/assets/d0404868-63ac-42a1-8010-6a3726be5921" />

[![CI](https://github.com/flessan/desktop/actions/workflows/ci.yml/badge.svg)](https://github.com/flessan/desktop/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/flessan/desktop?display_name=tag)](https://github.com/flessan/desktop/releases/latest)

flessan/desktop is an experimental native Git client inspired by [GitHub Desktop™](https://desktop.github.com). It is built in Rust with [Rune](https://github.com/anomalyco/rune), and targets Windows, Linux, and Android.

This is an independent project and is not affiliated with or endorsed by [GitHub™](https://github.com). This repository maintains the flessan/desktop application, packaging, and release pipeline.

<img width="1055" alt="image" src="https://github.com/user-attachments/assets/e13080e7-49c3-4ba0-9cb5-1867562e1e52" />

We're all know that GitHub Desktop™ is [Electron](https://electronjs.org/), and it's so "[Bloated](https://en.wikipedia.org/wiki/Software_bloat)" becuz it'z Electron, and becuz i sucks at [git](https://git-scm.com/) command and i want the convenience that GitHub Desktop™ provides as well, so then i googled "GitHub Desktop on Rust" and then i found [Graft](https://github.com/anomalyco/graft) by organization named [Anomalyco](https://github.com/anomalyco/) (that made [OpenCode](https://opencode.ai/) and [blood programming language](https://blood-lang.org/) as well) but then i realize something, Graft is Experimental project by Agent Swarm (DeepSeek v4.1), a vibe coded app, and not "well" maintained, so take the whell and boom, flessan/desktop exist. anyways this is MIT, you can modify, try, use, claim, etc. it's all yours, contributions are welcome. :]

<img width="1052" alt="image" src="https://github.com/user-attachments/assets/2905c5b5-4c8c-40d8-a283-d251e279bacf" />

## Features

- **Changes and staging:** inspect working-tree changes, stage files or individual lines and hunks, stash changes, amend commits, and undo the latest commit.
- **Diff viewer:** unified and side-by-side layouts, syntax highlighting, word-level change highlights, in-diff search with match navigation, whitespace controls, expandable context, and image comparisons.
- **History:** browse and search commits, compare branches, cherry-pick, reorder or squash commits, revert, reset, and work with tags.
- **Branches and worktrees:** create, rename, switch, merge, rebase, and remove branches and worktrees, with a conflict preview and resolver. Reflog-based recent branches and automatic pruning of old merged branches are included.
- **Git LFS and submodules:** configure LFS tracked patterns in repository settings, warn about oversized files not tracked by LFS, install LFS hooks, detect leftover conflict markers via `git diff --check`, and initialize/update submodules after Git operations.
- **GitHub™ integration:** view pull requests and CI checks, open repositories on GitHub™, and authenticate through GitHub CLI™ or a personal access token.
- **Native desktop integration:** platform-specific window controls, editor and terminal launchers, clipboard, file manager, and Trash support.
- **Android experiment:** an independent Kotlin/Compose frontend uses embedded libgit2 through JNI for local Git operations and Rust JNI for GitHub API™ requests. Android support is experimental.

## Downloads

Download the latest successful build from **[GitHub Releases](https://github.com/flessan/desktop/releases/latest)**.

| Platform | Release asset |
| --- | --- |
| Linux ARM64 | `flessan-desktop-<version>-linux-arm64.tar.gz` |
| Linux x86_64 | `flessan-desktop-<version>-linux-x86_64.tar.gz` |
| Windows x64 installer | `flessan-desktop-<version>-windows-x64.msi` |
| Windows x64 portable | `flessan-desktop-<version>-windows-x64.zip` |
| Android ARM64 | `flessan-desktop-<version>-android-arm64-v8a.apk` |
| Android x86_64 | `flessan-desktop-<version>-android-x86_64.apk` |

### Platform notes

- **Linux:** requires a graphical X11 or Wayland session and runtime libraries for GTK 3, D-Bus, fontconfig, ALSA, udev, xkbcommon, and xkbcommon-x11. The tarball contains a per-user install guide.
- **Windows installer (MSI):** installs the app under Program Files and creates a Start Menu shortcut. It supports Windows Installer major upgrades and normal uninstall.
- **Windows portable (ZIP):** extract the archive anywhere and run `desktop.exe`; it does not install shortcuts or register an uninstaller.
- **Windows:** the executable and MSI are currently unsigned, so Windows may display an unknown-publisher or SmartScreen warning.

The build workflow publishes a versioned release only after all desktop platform builds and launch smoke tests pass. Each release tag includes the short commit SHA, so builds are traceable to the exact source revision. The Windows job builds and smoke-tests both the portable ZIP and MSI installer using a pinned WiX Toolset version. The MSI version uses the Release workflow run number as its third numeric field so each new run can upgrade an earlier installation.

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
cargo test -p git-core --features embedded-git --locked
cargo clippy --workspace --all-targets --locked -- -D warnings
(cd apps/android && ./gradlew --no-daemon testDebugUnitTest)
```

### Android APK builds

Android APK builds require JDK 17, the Android SDK 35, an Android NDK, and the Gradle wrapper in `apps/android`. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT`; the script discovers the installed NDK or accepts `ANDROID_NDK_LATEST_HOME`/`ANDROID_NDK_HOME`. Gradle resolves the Kotlin/Compose dependencies and performs APK assembly and signing.

Build the ARM64 APK (recommended for most Android phones):

```sh
rustup target add aarch64-linux-android
scripts/android-run.sh --build-only --release --abi arm64-v8a
```

Build the x86_64 APK (useful for emulators):

```sh
rustup target add x86_64-linux-android
scripts/android-run.sh --build-only --release --abi x86_64
```

The APKs are written under `target/android/flessan-desktop/<abi>/` and include the flessan/desktop launcher icon and Kotlin runtime. Published APKs are preview builds, not Play Store releases. Configure the repository Actions secrets
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and
`ANDROID_KEY_PASSWORD` to sign every ABI and release with the same private keystore. This allows
normal in-place updates. Without those secrets, the workflow falls back to a temporary debug key
and a later preview cannot update an earlier install; uninstalling the old preview clears
app-private preferences and account tokens. Repositories stored in shared storage remain on the
device.

## Repository layout

- `crates/git-core` - Git subprocess engine, diff and history parsing, GitHub™ integration, and persistence.
- `apps/desktop` - shared Rune application library and native desktop executable.
- `apps/android` - independent Kotlin/Compose Android application and Rust JNI bridge.
- `packaging/` - platform packaging scripts used by release CI.
- `.github/workflows/ci.yml` - formatting, tests, Clippy, and Android checks.
- `.github/workflows/build.yml` - cross-platform release builds and GitHub Release™ publishing.
- `packaging/windows/desktop.wxs` - WiX source for the Windows x64 MSI installer.

## License

MIT. See [LICENSE](LICENSE).

## Acknowledgements

- [Rune](https://github.com/anomalyco/rune), the native UI framework.


### Android storage

The Android build uses a phone-first, single-pane layout and stores new clone targets under the
app's private `filesDir/repositories` directory by default. A user-selected clone location can be
configured in preferences, subject to Android storage access. The app does not request broad
all-files access. Settings and account tokens remain in Android's private app-data directory.

For a stable release signing key, create a keystore once and keep it private. On Windows, run
`keytool -genkeypair -v -keystore flessan-release.keystore -alias flessan-desktop -keyalg RSA -keysize 2048 -validity 10000`.
Convert it to Base64 in PowerShell with
`[Convert]::ToBase64String([IO.File]::ReadAllBytes("flessan-release.keystore")) | Set-Clipboard`.
Add that value and its passwords/alias to the four Actions secrets listed above. Never commit the
keystore or paste its private contents into source files.


## Project website

The project landing page is published at [flessan.github.io/desktop](https://flessan.github.io/desktop/) from the `website/` directory by `.github/workflows/pages.yml`. In the repository settings, open **Settings → Pages → Build and deployment** and set **Source** to **GitHub Actions™**. The workflow deploys the site when files in `website/` change on `main`.

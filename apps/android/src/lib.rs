//! flessan/desktop for Android — the same Rune app as the desktop application, hosted in
//! Rune's native Android activity (`dev.rune.RuneActivity`).
//!
//! Build an APK with `scripts/android-run.sh --build-only`.
//!
//! The whole app (state, views, and Git worker) lives in the shared application crate;
//! this crate only provides the Android entry point. `rune::android_main!` expands
//! to the JNI glue on Android targets and to nothing everywhere else, so this
//! crate also compiles as a plain `rlib` on desktop.

#![forbid(unsafe_code)]

rune::android_main!(graft::run);

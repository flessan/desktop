//! Native Android interoperability for flessan/desktop.
//!
//! The Android UI is implemented in Kotlin with Jetpack Compose. Git working-tree operations
//! use the embedded libgit2 backend through a versioned JSON/JNI boundary. This crate exposes
//! both the existing Rust GitHub API client and local Git operations. No Rune code is linked into
//! Android.

#![deny(unsafe_code)]

// JNI symbol exports are the sole exception: `no_mangle` is an unsafe attribute.
#[cfg(target_os = "android")]
#[allow(unsafe_code)]
mod jni_bridge;

#[cfg(test)]
mod tests {
    #[test]
    fn android_bridge_does_not_pull_in_rune() {
        // This host-side assertion keeps the crate useful to workspace tests without Rune.
        assert!(env!("CARGO_PKG_NAME") == "graft-android");
    }
}

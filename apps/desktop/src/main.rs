//! Graft — A blazing-fast native Rune recreation of GitHub Desktop 3.6.3.

// Release builds on Windows are GUI-subsystem binaries (no console
// window alongside the app). Added in this fork; upstream has no
// such attr. Icon embedding lives in build.rs.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    graft::run();
}

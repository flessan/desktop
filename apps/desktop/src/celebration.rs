//! Confetti burst over the window after a successful commit or push.
//!
//! The burst is a pure function of the app clock: [`overlay`] paints every particle from
//! `Celebration::started_at` and the current clock, so there is no per-particle state to store or
//! step. While a burst plays, [`tick`] asks `poll` for a frame each display refresh, and stops
//! asking once it ends, so an idle window never wakes. The layer has no pointer handlers, so it
//! never takes clicks from the UI underneath; the toast still carries the text confirmation.

use std::time::Duration;

use rune::{Color, El, Shape, Tx, canvas_with, el, oklch};

use crate::state::AppState;
use crate::theme::GitTheme;

/// Length of one burst on the app clock, in seconds.
pub const DURATION_SECS: f64 = 2.4;
/// Particles per burst, split evenly between the two cannons.
const PARTICLES: u32 = 110;
/// Linear air drag, per second. Sets how quickly a particle loses its launch speed.
const DRAG: f32 = 2.6;
/// Gravity in points per second squared, pulling particles down.
const GRAVITY: f32 = 760.0;
/// Seconds at the end of a burst over which particles fade out.
const FADE_SECS: f32 = 0.6;

/// A running burst: when it started and the seed that shapes its particles.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Celebration {
    pub started_at: f64,
    pub seed: u32,
}

/// Called from `poll`: keeps frames coming while a burst plays and clears it once it is done.
/// Returns true while the burst is on screen, so the view re-runs for each of its frames.
pub fn tick(s: &mut AppState, t: f64, tx: &mut Tx) -> bool {
    let Some(celebration) = s.celebration else {
        return false;
    };
    if t - celebration.started_at >= DURATION_SECS {
        s.celebration = None;
        return true;
    }
    tx.wake_after(Duration::ZERO);
    true
}

/// The full-window confetti layer, or `None` when no burst is playing.
pub fn overlay(s: &AppState, t: &GitTheme) -> Option<El> {
    let celebration = s.celebration?;
    let elapsed = (s.clock_secs - celebration.started_at).max(0.0) as f32;
    let palette = [
        t.success,
        t.accent,
        oklch(0.84, 0.15, 85.0),
        oklch(0.78, 0.15, 340.0),
        oklch(0.80, 0.12, 250.0),
    ];
    let seed = celebration.seed;
    let confetti = canvas_with(move |[w, h], _| burst(w, h, elapsed, seed, &palette))
        .key("celebration-confetti")
        .w_full()
        .h_full();
    let layer = el()
        .key("celebration-layer")
        .absolute(0.0, 0.0)
        .w_full()
        .h_full()
        .child(confetti);
    Some(layer)
}

/// Paints every live particle of one burst, `elapsed` seconds after it started.
fn burst(w: f32, h: f32, elapsed: f32, seed: u32, palette: &[Color]) -> Shape {
    let mut shape = Shape::new();
    let life = DURATION_SECS as f32;
    if w <= 0.0 || h <= 0.0 || palette.is_empty() || !(0.0..life).contains(&elapsed) {
        return shape;
    }
    let fade = ((life - elapsed) / FADE_SECS).clamp(0.0, 1.0);
    // Cannons sit at the bottom corners and fire inward and upward.
    let muzzle_y = h - 12.0;
    let cannons = [(w * 0.06, 1.0_f32), (w * 0.94, -1.0_f32)];

    for i in 0..PARTICLES {
        let r = |salt: u32| unit(seed, i, salt);
        let (mx, side) = cannons[(i % 2) as usize];
        // Stagger launches slightly so the burst reads as a puff, not a single frame.
        let age = elapsed - r(2) * 0.12;
        if age < 0.0 {
            continue;
        }

        let aim = -std::f32::consts::FRAC_PI_2 + side * (0.05 + r(0) * 0.45);
        let speed = 520.0 + r(1) * 520.0;
        let (vx, vy) = (speed * aim.cos(), speed * aim.sin());

        // Closed form of linear drag plus gravity: v' = -DRAG * v + (0, GRAVITY).
        let e = 1.0 - (-DRAG * age).exp();
        let x = mx + vx * e / DRAG;
        let y = muzzle_y + vy * e / DRAG + (GRAVITY / DRAG) * (age - e / DRAG);
        if y > h + 16.0 {
            continue;
        }

        // A tumbling rectangle: it spins, and its width flutters as it turns face-on and edge-on.
        let rotation = r(3) * std::f32::consts::TAU + (r(4) - 0.5) * 14.0 * age;
        let flutter = (r(6) * std::f32::consts::TAU + 7.0 * age).cos().abs();
        let half_w = (3.0 + r(5) * 2.0) * (0.3 + 0.7 * flutter);
        let half_h = 1.1 + r(7) * 0.8;
        let (sin, cos) = rotation.sin_cos();
        let corner = |lx: f32, ly: f32| [x + lx * cos - ly * sin, y + lx * sin + ly * cos];
        let quad = vec![
            corner(-half_w, -half_h),
            corner(half_w, -half_h),
            corner(half_w, half_h),
            corner(-half_w, half_h),
        ];

        let idx = ((r(8) * palette.len() as f32) as usize).min(palette.len() - 1);
        shape = shape.fill(quad, palette[idx].alpha(fade));
    }
    shape
}

/// A deterministic hash of `(seed, particle, salt)` mapped to `[0, 1]`.
fn unit(seed: u32, particle: u32, salt: u32) -> f32 {
    let mut x = seed ^ particle.wrapping_mul(0x9E37_79B9) ^ salt.wrapping_mul(0x85EB_CA6B);
    x ^= x >> 16;
    x = x.wrapping_mul(0x7FEB_352D);
    x ^= x >> 15;
    x = x.wrapping_mul(0x846C_A68B);
    x ^= x >> 16;
    x as f32 / u32::MAX as f32
}

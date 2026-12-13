//! Journal minimal sur stderr, horodaté depuis le lancement.
use std::sync::OnceLock;
use std::time::Instant;

static START: OnceLock<Instant> = OnceLock::new();

pub fn init() { START.get_or_init(Instant::now); }

pub fn elapsed() -> f64 { START.get_or_init(Instant::now).elapsed().as_secs_f64() }

#[macro_export]
macro_rules! log {
    ($($a:tt)*) => { eprintln!("[{:8.3}] {}", $crate::log::elapsed(), format!($($a)*)) };
}

//! Pengatur waktu: menentukan posisi `t` (0..1) di antara frame lama dan frame baru
//! untuk setiap refresh layar.

use std::collections::VecDeque;

const DEFAULT_INTERVAL: i64 = 41_708_333; // 23.976 fps

pub struct FrameClock {
    interval: i64,
    start: i64,
    /// Timestamp beberapa frame terakhir, untuk merata-rata pola 3:2 Android.
    history: VecDeque<i64>,
}

impl Default for FrameClock {
    fn default() -> Self {
        Self { interval: DEFAULT_INTERVAL, start: 0, history: VecDeque::new() }
    }
}

impl FrameClock {
    /// Dipanggil saat frame video baru datang.
    /// Mengembalikan `true` kalau ada lompatan (seek / ganti video).
    pub fn on_frame(&mut self, pts: i64, arrival: i64) -> bool {
        let jumped = match self.history.back() {
            Some(&last) => pts <= last || pts - last > 250_000_000,
            None => true,
        };
        if jumped {
            self.history.clear();
        }
        self.history.push_back(pts);
        if self.history.len() > 25 {
            self.history.pop_front();
        }
        if self.history.len() > 1 {
            self.interval = (pts - self.history[0]) / (self.history.len() as i64 - 1);
        }

        // Redam jitter waktu kedatangan frame (phase-locked loop sederhana).
        let predicted = self.start + self.interval;
        let error = arrival - predicted;
        self.start = if jumped || error.abs() > self.interval / 2 {
            arrival
        } else {
            predicted + error / 8
        };
        jumped
    }

    /// Posisi di antara frame lama (0) dan frame baru (1) untuk waktu konten `now`.
    /// `start` adalah jadwal tampil frame baru, jadi t = 1 tepat pada jadwalnya.
    pub fn phase(&self, now: i64) -> f32 {
        ((now - self.start + self.interval) as f64 / self.interval as f64).clamp(0.0, 1.0) as f32
    }

    /// Jadwal tampil (sudah diratakan) frame terbaru.
    pub fn due_ns(&self) -> i64 {
        self.start
    }

    pub fn interval_ns(&self) -> i64 {
        self.interval
    }
}

/// Intensitas gerak: 1 = interpolasi penuh, 0 = hanya frame asli (tanpa frame buatan).
pub fn soften(t: f32, strength: f32) -> f32 {
    let nearest = if t < 0.5 { 0.0 } else { 1.0 };
    nearest + (t - nearest) * strength.clamp(0.0, 1.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn follows_24fps_with_jitter() {
        let mut c = FrameClock::default();
        let step = 41_666_667i64;
        for i in 0..100 {
            let jitter = if i % 2 == 0 { 3_000_000 } else { -3_000_000 };
            c.on_frame(i * step, i * step + jitter);
        }
        assert!((c.interval_ns() - step).abs() < 100_000);
        let mid = c.phase(99 * step - step / 2);
        assert!((mid - 0.5).abs() < 0.1, "phase {mid}");
        assert!((c.due_ns() - 99 * step).abs() < 1_000_000);
    }

    #[test]
    fn averages_pulldown_timestamps() {
        // 24 fps di layar 60 Hz: jarak antar frame bergantian 33 ms dan 50 ms
        let mut c = FrameClock::default();
        let mut pts = 0;
        for i in 0..60 {
            pts += if i % 2 == 0 { 33_333_333 } else { 50_000_000 };
            c.on_frame(pts, pts);
        }
        assert!((c.interval_ns() - 41_666_666).abs() < 500_000, "{}", c.interval_ns());
    }

    #[test]
    fn detects_seek_and_clamps_on_pause() {
        let mut c = FrameClock::default();
        assert!(c.on_frame(0, 1_000));
        assert!(!c.on_frame(33_000_000, 33_001_000));
        assert!(c.on_frame(10_000_000_000, 66_000_000));
        assert_eq!(c.phase(5_000_000_000), 1.0);
    }

    #[test]
    fn intensity_pulls_towards_real_frames() {
        assert_eq!(soften(0.25, 1.0), 0.25);
        assert_eq!(soften(0.25, 0.0), 0.0);
        assert_eq!(soften(0.75, 0.0), 1.0);
        assert_eq!(soften(0.75, 0.5), 0.875);
    }
}

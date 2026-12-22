//! Four short sounds, made here rather than shipped: two notes up when it listens, two down when
//! it stops, a soft one when text lands and a low one when something went wrong.

use std::f32::consts::TAU;
use std::sync::mpsc::{Sender, channel};

use libpulse_binding::sample::{Format, Spec};
use libpulse_binding::stream::Direction;
use libpulse_simple_binding::Simple;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Sound {
    Start,
    Stop,
    Done,
    Error,
}

const RATE: u32 = 48_000;

/// Frequency, length in ms and the pause after it.
fn notes(s: Sound) -> &'static [(f32, f32, f32)] {
    match s {
        Sound::Start => &[(587.33, 70.0, 0.0), (880.0, 130.0, 0.0)],
        Sound::Stop => &[(880.0, 70.0, 0.0), (587.33, 130.0, 0.0)],
        Sound::Done => &[(1174.66, 110.0, 0.0)],
        Sound::Error => &[(311.13, 120.0, 50.0), (233.08, 200.0, 0.0)],
    }
}

/// A plucked, slightly wooden tone.
pub fn render(s: Sound, volume: f32) -> Vec<i16> {
    let mut out: Vec<f32> = Vec::new();
    let mut at = 0usize;
    for &(hz, ms, gap) in notes(s) {
        // Notes ring into the next one instead of being cut off.
        let ring = (RATE as f32 * (ms + 160.0) / 1000.0) as usize;
        out.resize(out.len().max(at + ring), 0.0);
        for i in 0..ring {
            let t = i as f32 / RATE as f32;
            let attack = (t / 0.004).min(1.0);
            let decay = (-t * 18.0).exp();
            let tone = (TAU * hz * t).sin()
                + 0.28 * (TAU * hz * 2.0 * t).sin() * (-t * 30.0).exp()
                + 0.12 * (TAU * hz * 3.98 * t).sin() * (-t * 60.0).exp();
            out[at + i] += tone * attack * decay;
        }
        at += (RATE as f32 * (ms + gap) / 1000.0) as usize;
    }
    let fade = out.len().min(960);
    let end = out.len();
    for (i, v) in out[end - fade..].iter_mut().enumerate() {
        *v *= 1.0 - i as f32 / fade as f32;
    }
    out.iter().map(|v| (v * 0.32 * volume * 32767.0).clamp(-32767.0, 32767.0) as i16).collect()
}

/// Plays on its own thread; a sound asked for while another plays waits for it.
#[derive(Clone)]
pub struct Player(Sender<(Sound, f32)>);

impl Player {
    pub fn new() -> Self {
        let (tx, rx) = channel::<(Sound, f32)>();
        let _ = std::thread::Builder::new().name("sounds".into()).spawn(move || {
            while let Ok((sound, volume)) = rx.recv() {
                let bytes: Vec<u8> = render(sound, volume).iter().flat_map(|s| s.to_le_bytes()).collect();
                let spec = Spec { format: Format::S16le, channels: 1, rate: RATE };
                let Ok(out) = Simple::new(None, "Harf", Direction::Playback, None, "Sounds", &spec, None, None) else { continue };
                let _ = out.write(&bytes).and_then(|()| out.drain());
            }
        });
        Self(tx)
    }
    /// `volume`: 0 to 100.
    pub fn play(&self, sound: Sound, volume: u8) {
        if volume > 0 && std::env::var_os("HARF_SILENT").is_none() {
            let _ = self.0.send((sound, f32::from(volume.min(100)) / 100.0));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn short_quiet_at_the_edges_and_never_clipped() {
        for s in [Sound::Start, Sound::Stop, Sound::Done, Sound::Error] {
            let pcm = render(s, 1.0);
            assert!(pcm.len() < RATE as usize * 6 / 10, "{s:?}");
            assert!(pcm[0].abs() < 50 && pcm.last().unwrap().abs() < 50);
            let peak = pcm.iter().map(|v| v.unsigned_abs()).max().unwrap();
            assert!((6000..25_000).contains(&peak), "{s:?}: {peak}");
        }
        assert!(render(Sound::Start, 0.0).iter().all(|v| *v == 0));
    }
}

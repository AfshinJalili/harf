//! 16 kHz mono 16-bit audio: files, levels and a filter for hum.

pub const RATE: usize = 16_000;

pub fn wav(pcm: &[i16]) -> Vec<u8> {
    let len = (pcm.len() * 2) as u32;
    let mut b = Vec::with_capacity(44 + pcm.len() * 2);
    b.extend(b"RIFF");
    b.extend((36 + len).to_le_bytes());
    b.extend(b"WAVEfmt ");
    b.extend(16u32.to_le_bytes());
    b.extend(1u16.to_le_bytes());
    b.extend(1u16.to_le_bytes());
    b.extend((RATE as u32).to_le_bytes());
    b.extend((RATE as u32 * 2).to_le_bytes());
    b.extend(2u16.to_le_bytes());
    b.extend(16u16.to_le_bytes());
    b.extend(b"data");
    b.extend(len.to_le_bytes());
    b.extend(pcm.iter().flat_map(|s| s.to_le_bytes()));
    b
}

/// Any PCM WAV (16-bit or float, any rate and channels) as 16 kHz mono.
pub fn read_wav(b: &[u8]) -> Result<Vec<i16>, &'static str> {
    let u16_at = |i: usize| b.get(i..i + 2).map(|x| u16::from_le_bytes([x[0], x[1]]));
    let u32_at = |i: usize| b.get(i..i + 4).map(|x| u32::from_le_bytes([x[0], x[1], x[2], x[3]]));
    if b.get(0..4) != Some(b"RIFF") || b.get(8..12) != Some(b"WAVE") {
        return Err("not a WAV file");
    }
    let (mut at, mut fmt) = (12, None);
    while let (Some(id), Some(size)) = (b.get(at..at + 4), u32_at(at + 4)) {
        let (body, size) = (at + 8, size as usize);
        match id {
            b"fmt " => {
                let mut kind = u16_at(body).ok_or("broken WAV file")?;
                if kind == 0xfffe {
                    kind = u16_at(body + 24).ok_or("broken WAV file")?;
                }
                fmt = Some((kind, u16_at(body + 2).unwrap_or(0) as usize, u32_at(body + 4).unwrap_or(0), u16_at(body + 14).unwrap_or(0)));
            }
            b"data" => {
                let (kind, ch, rate, bits) = fmt.ok_or("broken WAV file")?;
                if ch == 0 || rate == 0 {
                    return Err("broken WAV file");
                }
                let data = &b[body..b.len().min(body.saturating_add(size))];
                let mono: Vec<f32> = match (kind, bits) {
                    (1, 16) => data
                        .chunks_exact(2 * ch)
                        .map(|f| f.as_chunks::<2>().0.iter().map(|s| f32::from(i16::from_le_bytes(*s)) / 32768.0).sum::<f32>() / ch as f32)
                        .collect(),
                    (3, 32) => data
                        .chunks_exact(4 * ch)
                        .map(|f| f.as_chunks::<4>().0.iter().map(|s| f32::from_le_bytes(*s)).sum::<f32>() / ch as f32)
                        .collect(),
                    _ => return Err("only 16-bit or float WAV files"),
                };
                let mono = if rate as usize == RATE { mono } else { tinyasr::lid::resample(&mono, rate, RATE as u32) };
                return Ok(mono.iter().map(|v| (v * 32768.0).clamp(-32768.0, 32767.0) as i16).collect());
            }
            _ => {}
        }
        at = body.saturating_add(size).saturating_add(size & 1);
    }
    Err("no audio in the WAV file")
}

pub fn to_f32(pcm: &[i16]) -> Vec<f32> {
    pcm.iter().map(|&s| f32::from(s) / 32768.0).collect()
}

/// A 90 Hz high-pass: takes out hum and rumble below the voice.
pub struct HighPass {
    k: [f64; 5],
    z: [f64; 4],
}
impl Default for HighPass {
    fn default() -> Self {
        let w = std::f64::consts::TAU * 90.0 / RATE as f64;
        let a = w.sin() / (2.0 * std::f64::consts::FRAC_1_SQRT_2);
        let (c, a0) = (w.cos(), 1.0 + a);
        Self { k: [(1.0 + c) / 2.0 / a0, -(1.0 + c) / a0, (1.0 + c) / 2.0 / a0, -2.0 * c / a0, (1.0 - a) / a0], z: [0.0; 4] }
    }
}
impl HighPass {
    pub fn run(&mut self, pcm: &mut [i16]) {
        let [b0, b1, b2, a1, a2] = self.k;
        let [mut x1, mut x2, mut y1, mut y2] = self.z;
        for s in pcm {
            let x = f64::from(*s);
            let y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            (x2, x1, y2, y1) = (x1, x, y1, y);
            *s = y.round().clamp(-32768.0, 32767.0) as i16;
        }
        self.z = [x1, x2, y1, y2];
    }
}

/// Loudness from 0 (-52 dB, a quiet room) to 1 (-12 dB, close and loud).
pub fn level(pcm: &[i16]) -> f32 {
    if pcm.is_empty() {
        return 0.0;
    }
    let power = pcm.iter().map(|&s| f64::from(s) * f64::from(s)).sum::<f64>() / pcm.len() as f64;
    let db = 10.0 * (power / (32768.0 * 32768.0) + 1e-12).log10();
    ((db as f32 + 52.0) / 40.0).clamp(0.0, 1.0)
}
pub fn peak(pcm: &[i16]) -> u16 {
    pcm.iter().map(|s| s.unsigned_abs()).max().unwrap_or(0)
}
/// Whether there's likely a voice in it, not just the room.
pub fn audible(pcm: &[i16]) -> bool {
    pcm.len() > RATE / 3 && peak(pcm) >= 900
}

#[cfg(test)]
mod tests {
    use super::*;
    fn tone(hz: f32, amp: f32, n: usize) -> Vec<i16> {
        (0..n).map(|i| ((i as f32 * hz * std::f32::consts::TAU / RATE as f32).sin() * amp) as i16).collect()
    }

    #[test]
    fn wav_there_and_back() {
        let pcm = tone(440.0, 9000.0, 1000);
        assert_eq!(read_wav(&wav(&pcm)).unwrap(), pcm);
        assert!(read_wav(b"RIFFxxxxWAVE").is_err());
        assert!(read_wav(&wav(&pcm)[..30]).is_err());
    }

    #[test]
    fn reads_stereo_at_another_rate() {
        let mut b = Vec::new();
        let frames = 4410u32;
        b.extend(b"RIFF\0\0\0\0WAVEfmt \x10\0\0\0\x01\0\x02\0");
        b.extend(44_100u32.to_le_bytes());
        b.extend((44_100u32 * 4).to_le_bytes());
        b.extend([4, 0, 16, 0]);
        b.extend(b"data");
        b.extend((frames * 4).to_le_bytes());
        b.extend((0..frames).flat_map(|_| [0u8, 16, 0, 16]));
        let pcm = read_wav(&b).unwrap();
        assert!((1590..=1610).contains(&pcm.len()), "{}", pcm.len());
        assert!((pcm[800] - 4096).abs() < 60, "{}", pcm[800]);
    }

    #[test]
    fn the_filter_takes_hum_and_leaves_the_voice() {
        let run = |hz| {
            let mut x = tone(hz, 8000.0, RATE);
            HighPass::default().run(&mut x);
            f32::from(peak(&x[RATE / 2..])) / 8000.0
        };
        assert!(run(30.0) < 0.15);
        assert!(run(300.0) > 0.95);
    }

    #[test]
    fn levels() {
        assert_eq!(level(&[0; 100]), 0.0);
        assert!(level(&tone(200.0, 12_000.0, 1600)) > 0.9);
        assert!(!audible(&vec![200; RATE]));
        assert!(audible(&tone(200.0, 5000.0, RATE)));
    }
}

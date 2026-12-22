//! The mark: five bars that are an H at rest and a level meter while someone talks.

use rune::{Color, El, Live, Spring, el, row};

/// The bars' heights at rest, as fractions of the tallest.
pub const REST: [f32; 5] = [1.0, 0.283, 0.478, 0.283, 1.0];

/// The bars' heights, set from the microphone's thread without redrawing the window.
#[derive(Clone)]
pub struct Bars {
    bars: [Live<f32>; 5],
    height: f32,
}

impl Bars {
    /// `height`: of the tallest bar, in points.
    pub fn new(height: f32) -> Self {
        Self { bars: REST.map(|h| Live::new(h * height)), height }
    }
    fn set(&self, f: impl Fn(usize) -> f32) {
        for (i, b) in self.bars.iter().enumerate() {
            b.set(f(i) * self.height);
        }
    }
    pub fn rest(&self) {
        self.set(|i| REST[i]);
    }
    /// `level`: 0 to 1. `t`: seconds, so the bars don't move as one.
    pub fn level(&self, level: f32, t: f32) {
        // The voice is loudest in the middle, like a wave passing through.
        const SHAPE: [f32; 5] = [0.52, 0.82, 1.0, 0.82, 0.52];
        self.set(|i| {
            let wobble = 0.78 + 0.22 * (t * (7.0 + i as f32 * 1.7) + i as f32 * 1.9).sin();
            (0.16 + level.powf(0.8) * SHAPE[i] * wobble * 0.95).clamp(0.16, 1.0)
        });
    }
    /// Something is being worked out: a slow ripple.
    pub fn ripple(&self, t: f32) {
        self.set(|i| 0.30 + 0.24 * (t * 6.0 - i as f32 * 0.85).sin().max(-0.4));
    }
}

fn draw(height: f32, stem: Color, voice: Color, bar: impl Fn(El, usize) -> El) -> El {
    let (w, gap) = (height * 28.0 / 184.0, height * 11.0 / 184.0);
    let one = |i: usize| bar(el().key(format!("bar-{i}")).w(w).radius(w / 2.0).fill(if i == 0 || i == 4 { stem } else { voice }), i);
    row().key("mark").dir(rune::Direction::Ltr).h(height).gap(gap).items_center().children((0..5).map(one))
}
/// The mark at rest.
pub fn mark(height: f32, stem: Color, voice: Color) -> El {
    draw(height, stem, voice, |b, i| b.h(height * REST[i]))
}
/// The mark, alive.
pub fn meter(bars: &Bars, stem: Color, voice: Color) -> El {
    draw(bars.height, stem, voice, |b, i| b.h(bars.height * REST[i]).live_height(bars.bars[i].smooth(Spring::new(0.14, 0.1))))
}

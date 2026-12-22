//! What a press of the dictation key means. Pure: keys and time in, orders out.

use std::time::{Duration, Instant};

use harf_core::settings::Trigger;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Input {
    Down,
    /// The key has been held on its own long enough to mean it (modifier keys only).
    Held,
    Up,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Order {
    /// Open the microphone, but show nothing yet.
    Arm,
    /// It was for something else.
    Disarm,
    Start,
    Stop,
}

/// What the shortcut is, and what the desktop tells about it.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Kind {
    /// A key of its own, or one with modifiers.
    #[default]
    Key,
    /// A modifier by itself, which other shortcuts use too. It works by holding, whatever `Trigger` says.
    Modifier,
    /// The same on a desktop that says nothing about its release once another key was pressed too (Sway).
    /// Holding it can't be told from Ctrl+C, so it's tapped.
    TappedModifier,
}

/// A press shorter than this starts a recording that stays (Smart).
const TAP: Duration = Duration::from_millis(350);
/// How long a modifier must be held alone, when the desktop doesn't say.
pub const HOLD: Duration = Duration::from_millis(250);
/// A tapped modifier that's down for longer was for something else.
const LONG_TAP: Duration = Duration::from_millis(700);

#[derive(Clone, Copy, Debug, Default, PartialEq)]
enum State {
    #[default]
    Idle,
    /// A modifier is down: a hold, or the start of Ctrl+C?
    Maybe(Instant),
    /// Recording, with the key down since then.
    Talking(Instant),
    /// Recording with the key up, until the next press.
    Latched,
    /// The press that ended a latched recording is still down.
    Ending,
}

#[derive(Debug, Default)]
pub struct Gesture(State);

impl Gesture {
    pub fn step(&mut self, input: Input, trigger: Trigger, kind: Kind, now: Instant) -> Option<Order> {
        use State::*;
        let (alone, tapped) = (kind != Kind::Key, kind == Kind::TappedModifier);
        let (next, order) = match (self.0, input) {
            (Idle, Input::Down) if alone => (Maybe(now), Some(Order::Arm)),
            (Idle, Input::Down) if trigger == Trigger::Tap => (Latched, Some(Order::Start)),
            (Idle, Input::Down) => (Talking(now), Some(Order::Start)),
            // Let go within a moment, with no other key pressed: that was a tap.
            (Maybe(_), Input::Up) if tapped => (Latched, Some(Order::Start)),
            (Maybe(_), Input::Held) if tapped => (Idle, Some(Order::Disarm)),
            (Ending, Input::Down) if tapped => (Maybe(now), Some(Order::Arm)),
            (Maybe(since), Input::Held) => (Talking(since), Some(Order::Start)),
            (Maybe(_), Input::Up) => (Idle, Some(Order::Disarm)),
            // Its release got lost, so this is a new press.
            (Maybe(_), Input::Down) => (Maybe(now), None),
            (Talking(since), Input::Up) if !alone && trigger == Trigger::Smart && now.duration_since(since) < TAP => (Latched, None),
            (Talking(_), Input::Up) => (Idle, Some(Order::Stop)),
            (Latched, Input::Down) => (Ending, Some(Order::Stop)),
            (Ending, Input::Up) => (Idle, None),
            (Ending, Input::Down) if trigger == Trigger::Tap => (Latched, Some(Order::Start)),
            (Ending, Input::Down) => (Talking(now), Some(Order::Start)),
            (s, _) => (s, None),
        };
        self.0 = next;
        order
    }

    /// The recording ended some other way: cancelled, too long, or by a command.
    pub fn reset(&mut self) {
        self.0 = State::Idle;
    }
    /// A command started a recording; the next press ends it.
    pub fn latch(&mut self) {
        self.0 = State::Latched;
    }
    /// A modifier is down and it isn't clear yet what for.
    pub fn undecided(&self) -> bool {
        matches!(self.0, State::Maybe(_))
    }
    /// When a modifier held since then counts as held, if nobody says so first.
    pub fn holds_at(&self, kind: Kind) -> Option<Instant> {
        match self.0 {
            State::Maybe(since) => Some(since + if kind == Kind::TappedModifier { LONG_TAP } else { HOLD }),
            _ => None,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use Input::*;
    use Order::*;

    /// Plays inputs at times in ms and collects the orders.
    fn play(trigger: Trigger, kind: Kind, inputs: &[(u64, Input)]) -> Vec<Order> {
        let t = Instant::now();
        let mut g = Gesture::default();
        inputs.iter().filter_map(|(ms, i)| g.step(*i, trigger, kind, t + Duration::from_millis(*ms))).collect()
    }

    #[test]
    fn hold_talks_while_held() {
        assert_eq!(play(Trigger::Hold, Kind::Key, &[(0, Down), (100, Up)]), [Start, Stop]);
    }
    #[test]
    fn tap_starts_and_tap_stops() {
        assert_eq!(play(Trigger::Tap, Kind::Key, &[(0, Down), (900, Up), (2000, Down), (2050, Up), (3000, Down)]), [Start, Stop, Start]);
    }
    #[test]
    fn smart_does_both() {
        assert_eq!(play(Trigger::Smart, Kind::Key, &[(0, Down), (2000, Up)]), [Start, Stop], "held");
        assert_eq!(play(Trigger::Smart, Kind::Key, &[(0, Down), (200, Up), (3000, Down), (3100, Up)]), [Start, Stop], "tapped");
        assert_eq!(play(Trigger::Smart, Kind::Key, &[(0, Down), (200, Up), (3000, Down), (3100, Up), (4000, Down)]), [Start, Stop, Start]);
    }
    #[test]
    fn a_modifier_waits_to_see_what_its_for() {
        assert_eq!(play(Trigger::Smart, Kind::Modifier, &[(0, Down), (250, Held), (1000, Up)]), [Arm, Start, Stop]);
        assert_eq!(play(Trigger::Tap, Kind::Modifier, &[(0, Down), (90, Up)]), [Arm, Disarm], "Ctrl+C, or nothing");
        assert_eq!(play(Trigger::Hold, Kind::Modifier, &[(0, Down), (250, Held), (300, Up)]), [Arm, Start, Stop], "never latches");
    }
    #[test]
    fn a_tapped_modifier_leaves_other_shortcuts_alone() {
        let k = Kind::TappedModifier;
        assert_eq!(play(Trigger::Smart, k, &[(0, Down), (90, Up), (3000, Down), (3080, Up)]), [Arm, Start, Stop]);
        assert_eq!(play(Trigger::Smart, k, &[(0, Down), (700, Held)]), [Arm, Disarm], "Ctrl+C: its release never comes");
        assert_eq!(play(Trigger::Hold, k, &[(0, Down), (90, Up), (3000, Down), (9000, Down), (9050, Up)]), [Arm, Start, Stop, Arm, Start]);
    }
    #[test]
    fn lost_and_repeated_events_do_no_harm() {
        assert_eq!(play(Trigger::Hold, Kind::Key, &[(0, Up), (10, Down), (20, Down), (30, Down), (500, Up), (600, Up)]), [Start, Stop]);
        assert_eq!(play(Trigger::Hold, Kind::Modifier, &[(0, Down), (9000, Down), (9100, Up)]), [Arm, Disarm]);
        assert_eq!(play(Trigger::Hold, Kind::Modifier, &[(0, Held)]), []);
    }
    #[test]
    fn a_command_can_start_what_the_key_ends() {
        let mut g = Gesture::default();
        g.latch();
        assert_eq!(g.step(Down, Trigger::Hold, Kind::Key, Instant::now()), Some(Stop));
        g.latch();
        g.reset();
        assert_eq!(g, Gesture::default());
    }
    impl PartialEq for Gesture {
        fn eq(&self, o: &Self) -> bool {
            self.0 == o.0
        }
    }
}

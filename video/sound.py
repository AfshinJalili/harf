"""What the films sound like: Harf's own chirps, the voice it heard, and the music, laid out in time."""
import subprocess, sys
import numpy as np

R = 48000


def load(path):
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "1", "-ar", str(R), "-"], capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.float32).astype(float)


def chirp(kind):
    """The same notes as crates/harf/src/platform/sound.rs."""
    notes = {"start": [(587.33, .070), (880, .130)], "stop": [(880, .070), (587.33, .130)], "done": [(1174.66, .110)]}[kind]
    out, at = np.zeros(R), 0
    for hz, length in notes:
        t = np.arange(int(R * (length + .16))) / R
        s = np.sin(2 * np.pi * hz * t) + .28 * np.sin(4 * np.pi * hz * t) * np.exp(-t * 30) + .12 * np.sin(2 * np.pi * 3.98 * hz * t) * np.exp(-t * 60)
        out[at:at + len(t)] += s * np.minimum(1, t / .004) * np.exp(-t * 18)
        at += int(R * length)
    return out[:at + int(.16 * R)] * .32


def voice(heard, original=None):
    """The voice as the microphone got it; from the original recording where there is one, for its higher tones."""
    a = load(heard)
    if not original:
        return a
    b = load(original)
    n = 1 << int(np.ceil(np.log2(len(a) + len(b))))
    c = np.fft.irfft(np.fft.rfft(a, n) * np.conj(np.fft.rfft(b, n)), n)
    lag = int(np.argmax(c))
    lag = lag - n if lag > n // 2 else lag
    out = np.zeros(len(a))
    i, j = max(0, lag), max(0, -lag)
    m = min(len(a) - i, len(b) - j)
    out[i:i + m] = b[j:j + m]
    lead = np.argmax(np.abs(a) > .004)
    out[:max(0, lead - 480)] = 0
    return out


def blur(s, window):
    """np.convolve(s, window, "same"), but by FFT: the direct way takes minutes."""
    n = 1 << int(np.ceil(np.log2(len(s) + len(window))))
    return np.fft.irfft(np.fft.rfft(s, n) * np.fft.rfft(window, n), n)[(len(window) - 1) // 2:][:len(s)]


def mix(length, voices, chirps, music, out, music_gain=.5, duck=.30):
    """voices: [(t, samples)], chirps: [(t, kind)]"""
    n = int(length * R)
    speech, bleeps = np.zeros(n), np.zeros(n)
    for t, s in voices:
        i = int(t * R)
        s = s / (np.sqrt(np.mean(s[np.abs(s) > .01] ** 2)) + 1e-9) * .11
        s = s[:n - i]
        speech[i:i + len(s)] += s
    for t, kind in chirps:
        i, s = int(t * R), chirp(kind)
        s = s[:n - i]
        bleeps[i:i + len(s)] += s * .8
    # The music steps back while someone talks.
    win = int(.35 * R)
    talk = blur(np.abs(speech), np.ones(win) / win) > .004
    level = blur(np.where(talk, duck, 1.0), np.hanning(win) / np.hanning(win).sum())
    raw = subprocess.run(["ffmpeg", "-v", "error", "-stream_loop", "-1", "-i", music, "-t", str(length), "-f", "f32le", "-ac", "2", "-ar", str(R), "-"], capture_output=True, check=True).stdout
    m = np.zeros((n, 2))
    a = np.frombuffer(raw, np.float32).reshape(-1, 2)[:n]
    m[:len(a)] = a
    fade = np.minimum(1, np.minimum(np.arange(n) / (.4 * R), (n - np.arange(n)) / (1.8 * R)))
    y = m * (level * fade * music_gain)[:, None] + (speech + bleeps)[:, None]
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ac", "2", "-ar", str(R), "-i", "-", "-af", "loudnorm=I=-16:TP=-1.5:LRA=11", "-ar", str(R), out], input=np.tanh(y).astype(np.float32).tobytes(), check=True)

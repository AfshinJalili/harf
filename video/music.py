#!/usr/bin/env python3
"""Harf's own music: a calm pulse in D, made from sines and noise. Needs numpy.
music.py <seconds> <out.wav> [bpm]"""
import sys, wave
import numpy as np

length, out = float(sys.argv[1]), sys.argv[2]
bpm = float(sys.argv[3]) if len(sys.argv) > 3 else 92
R = 48000
beat = 60 / bpm
n = int(length * R)
L, Rr = np.zeros(n + R * 4), np.zeros(n + R * 4)
rng = np.random.default_rng(4)
hz = lambda m: 440 * 2 ** ((m - 69) / 12)


def put(at, s, gain, pan=0.0):
    i = int(at * R)
    if i >= n:
        return
    s = s[: len(L) - i]
    L[i:i + len(s)] += s * gain * np.cos((pan + 1) * np.pi / 4)
    Rr[i:i + len(s)] += s * gain * np.sin((pan + 1) * np.pi / 4)


def pluck(m, d=1.6):
    t = np.arange(int(d * R)) / R
    f = hz(m)
    return (np.sin(2 * np.pi * f * t) + .35 * np.sin(4 * np.pi * f * t) * np.exp(-t * 9) + .12 * np.sin(2 * np.pi * f * 3.98 * t) * np.exp(-t * 22)) * np.exp(-t * 3.6) * np.minimum(1, t / .004)


def pad(ms, d):
    t = np.arange(int(d * R)) / R
    s = sum(np.sin(2 * np.pi * hz(m) * (1 + dt) * t + p) for m in ms for dt, p in ((-.0016, 0), (.0016, 1.3)))
    return s / len(ms) * np.minimum(1, t / 1.2) * np.minimum(1, (d - t) / 1.4)


def bass(m, d):
    t = np.arange(int(d * R)) / R
    return np.tanh(1.6 * np.sin(2 * np.pi * hz(m) * t)) * np.exp(-t * 1.8) * np.minimum(1, t / .006)


def kick():
    t = np.arange(int(.32 * R)) / R
    return np.sin(2 * np.pi * (46 * t + 26 * (1 - np.exp(-t * 32)) / 8)) * np.exp(-t * 11)


def tick(d=.05):
    t = np.arange(int(d * R)) / R
    s = rng.normal(size=len(t))
    return np.diff(s, prepend=0) * np.exp(-t * 90)


chords = [([62, 66, 69, 73], 38), ([59, 62, 66, 69], 35), ([55, 59, 62, 66], 31), ([57, 61, 64, 69], 33)]
line = [0, 2, 1, 3, 2, 1, 3, 2]
bar, t0, k = 4 * beat, 0.0, 0
while t0 < length:
    c, b = chords[k % 4]
    put(t0, pad([m + (0 if m > 58 else 12) for m in c], bar + 1.2), .10)
    put(t0, bass(b, beat * 1.8), .24)
    if k >= 1:
        put(t0 + 2.5 * beat, bass(b, beat), .17)
    for i, step in enumerate(line):
        if k >= 1 or i % 2 == 0:
            put(t0 + i * beat / 2 + (.012 if i % 2 else 0), pluck(c[step] + 12), .115 * (.75 + .25 * rng.random()), .5 * np.sin(k * 8 + i))
    if k >= 2:
        for i in range(4):
            put(t0 + i * beat, kick(), .42)
        for i in range(8):
            put(t0 + i * beat / 2, tick(), .035 if i % 2 else .018, .3)
    t0, k = t0 + bar, k + 1

# A little room.
for x in (L, Rr):
    for d, g in ((.031, .22), (.067, .16), (.113, .11), (.181, .07)):
        i = int(d * R)
        x[i:] += x[:-i] * g
s = np.stack([L[:n], Rr[:n]], 1)
s = np.tanh(s / np.abs(s).max() * 1.15)
fade = np.minimum(1, np.minimum(np.arange(n) / (R * .5), (n - np.arange(n)) / (R * 2.2)))[:, None]
s = (s * fade * .8 * 32767).astype("<i2")
with wave.open(out, "wb") as w:
    w.setnchannels(2), w.setsampwidth(2), w.setframerate(R)
    w.writeframes(s.tobytes())

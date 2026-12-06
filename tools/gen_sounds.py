#!/usr/bin/env python3
"""Synthesises typewriter-style key sounds into app/src/main/res/raw/.

Usage: python3 tools/gen_sounds.py
Want real recordings instead? Drop your own short mono .wav files into
app/src/main/res/raw/ using the same names (key1/key2/key3/space/del/enter).
"""
import math
import os
import random
import struct
import wave

SR = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")


def tone(buf, start, freq, tau, amp, length):
    n0 = int(start * SR)
    for i in range(int(length * SR)):
        if n0 + i >= len(buf):
            break
        t = i / SR
        buf[n0 + i] += amp * math.sin(2 * math.pi * freq * t) * math.exp(-t / tau)


def noise(buf, start, tau, amp, length, rnd, lp=1.0):
    n0 = int(start * SR)
    y = 0.0
    for i in range(int(length * SR)):
        if n0 + i >= len(buf):
            break
        t = i / SR
        y += lp * (rnd.uniform(-1, 1) - y)  # one-pole low-pass (lp=1 -> white)
        buf[n0 + i] += amp * y * math.exp(-t / tau)


def save(name, buf):
    peak = max(1e-9, max(abs(s) for s in buf))
    g = 0.85 / peak
    os.makedirs(OUT, exist_ok=True)
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(
            b"".join(
                struct.pack("<h", int(max(-1.0, min(1.0, s * g)) * 32767)) for s in buf
            )
        )


def key(seed, low, ring1, ring2):
    rnd = random.Random(seed)
    buf = [0.0] * int(0.12 * SR)
    noise(buf, 0.0, 0.0012, 1.0, 0.02, rnd)            # strike transient
    tone(buf, 0.0, low, 0.016, 0.9, 0.1)               # body thump
    tone(buf, 0.0, ring1, 0.010, 0.30, 0.08)           # metal ring
    tone(buf, 0.0, ring2, 0.006, 0.22, 0.06)
    noise(buf, 0.028, 0.004, 0.25, 0.03, rnd, lp=0.35)  # bar settling
    return buf


def space(seed):
    rnd = random.Random(seed)
    buf = [0.0] * int(0.18 * SR)
    noise(buf, 0.0, 0.002, 0.9, 0.03, rnd, lp=0.6)
    tone(buf, 0.0, 85, 0.035, 1.0, 0.16)
    tone(buf, 0.0, 1500, 0.012, 0.18, 0.08)
    noise(buf, 0.03, 0.01, 0.35, 0.08, rnd, lp=0.25)   # bar rattle
    return buf


def backspace(seed):
    rnd = random.Random(seed)
    buf = [0.0] * int(0.10 * SR)
    noise(buf, 0.0, 0.001, 0.8, 0.015, rnd)
    tone(buf, 0.0, 210, 0.012, 0.8, 0.07)
    tone(buf, 0.0, 3600, 0.005, 0.3, 0.04)
    noise(buf, 0.035, 0.002, 0.45, 0.01, rnd)          # second tick
    return buf


def enter(seed):
    rnd = random.Random(seed)
    buf = [0.0] * int(1.0 * SR)
    # carriage-return slide: noise swelling in then cut off
    n0 = 0
    y = 0.0
    for i in range(int(0.2 * SR)):
        t = i / SR
        lp = 0.05 + 0.5 * (t / 0.2)
        y += lp * (rnd.uniform(-1, 1) - y)
        buf[n0 + i] += 0.55 * y * min(1.0, t / 0.05) * (0.4 + 0.6 * t / 0.2)
    # stop thunk
    tone(buf, 0.2, 80, 0.04, 1.0, 0.2)
    noise(buf, 0.2, 0.003, 0.7, 0.03, rnd, lp=0.6)
    # bell
    for f, a, tau in ((2093, 0.55, 0.38), (2093 * 2.76, 0.25, 0.22), (2093 * 5.4, 0.1, 0.1)):
        tone(buf, 0.23, f, tau, a, 0.75)
    return buf


if __name__ == "__main__":
    save("key1", key(1, 150, 2300, 3300))
    save("key2", key(2, 135, 2050, 3000))
    save("key3", key(3, 165, 2500, 3600))
    save("space", space(4))
    save("del", backspace(5))
    save("enter", enter(6))
    print("wrote", sorted(os.listdir(OUT)))

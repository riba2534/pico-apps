#!/usr/bin/env -S uv run --no-project --with numpy python3
"""Synthesize all StarDrift sound effects and music from scratch (original content).

Usage: tools/gen_audio.py <output-dir>
Writes 16-bit mono WAV files.
"""
import sys
import wave
from pathlib import Path

import numpy as np

SR = 22050
rng = np.random.default_rng(7)


def write(path: Path, x: np.ndarray, peak: float = 0.9) -> None:
    x = np.asarray(x, dtype=np.float64)
    m = np.max(np.abs(x)) or 1.0
    x = np.clip(x / m * peak, -1, 1)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((x * 32767).astype("<i2").tobytes())
    print(f"{path.name}: {len(x) / SR:.2f}s")


def t_axis(sec: float) -> np.ndarray:
    return np.arange(int(sec * SR)) / SR


def env_adsr(n: int, a: float, d: float, s: float, r: float) -> np.ndarray:
    a_n, d_n, r_n = int(a * SR), int(d * SR), int(r * SR)
    s_n = max(n - a_n - d_n - r_n, 0)
    e = np.concatenate([
        np.linspace(0, 1, a_n, endpoint=False),
        np.linspace(1, s, d_n, endpoint=False),
        np.full(s_n, s),
        np.linspace(s, 0, r_n),
    ])
    return np.pad(e, (0, max(0, n - len(e))))[:n]


def lowpass(x: np.ndarray, cutoff: float) -> np.ndarray:
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.zeros_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def bandpass(x: np.ndarray, center: float, q: float) -> np.ndarray:
    # simple biquad band-pass
    w0 = 2 * np.pi * center / SR
    alpha = np.sin(w0) / (2 * q)
    b0, b1, b2 = alpha, 0.0, -alpha
    a0, a1, a2 = 1 + alpha, -2 * np.cos(w0), 1 - alpha
    y = np.zeros_like(x)
    x1 = x2 = y1 = y2 = 0.0
    for i, v in enumerate(x):
        out = (b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
        x2, x1, y2, y1 = x1, v, y1, out
        y[i] = out
    return y


def saw(phase: np.ndarray) -> np.ndarray:
    return 2 * (phase % 1.0) - 1


def engine_loop() -> np.ndarray:
    # Seamless 1-second loop: every partial completes an integer number of cycles.
    t = t_axis(1.0)
    base = 80.0  # Hz, integer -> loops cleanly
    x = (
        0.6 * saw(base * t)
        + 0.35 * saw(2 * base * t + 0.13)
        + 0.25 * np.sin(2 * np.pi * 3 * base * t)
        + 0.15 * np.sin(2 * np.pi * 40 * t)  # sub rumble
    )
    # cylinder pulse modulation at 20 Hz
    x *= 0.75 + 0.25 * np.sin(2 * np.pi * 20 * t) ** 2
    noise = rng.standard_normal(len(t))
    noise = np.roll(lowpass(np.concatenate([noise, noise]), 900)[len(t):], 0)
    x += 0.12 * noise
    return lowpass(x, 2200)


def drift_loop() -> np.ndarray:
    n = int(1.0 * SR)
    noise = rng.standard_normal(2 * n)
    y = bandpass(noise, 2600, 6) + 0.5 * bandpass(noise, 3900, 9)
    y = y[n:]  # settled filter state
    t = t_axis(1.0)
    y *= 0.8 + 0.2 * np.sin(2 * np.pi * 9 * t)
    # crossfade ends for a clean loop
    f = int(0.05 * SR)
    ramp = np.linspace(0, 1, f)
    y[:f] = y[:f] * ramp + y[-f:] * (1 - ramp)
    return y[: n - f]


def boost() -> np.ndarray:
    t = t_axis(1.4)
    n = len(t)
    noise = rng.standard_normal(n)
    sweep = np.zeros(n)
    # filtered noise rising then falling
    for k, c in enumerate(np.linspace(400, 5000, 8)):
        seg = slice(k * n // 8, (k + 1) * n // 8)
        sweep[seg] = bandpass(noise[seg], c, 1.5)
    freq = 180 + 900 * (1 - np.exp(-3 * t))
    tone = np.sin(2 * np.pi * np.cumsum(freq) / SR)
    x = 0.8 * sweep + 0.5 * tone
    return x * env_adsr(n, 0.03, 0.25, 0.6, 0.7)


def chime(level: int) -> np.ndarray:
    t = t_axis(0.45)
    n = len(t)
    f0 = [659.25, 880.0, 1174.66][level]
    x = np.zeros(n)
    for i, mult in enumerate([1, 1.5, 2]):
        start = int(i * 0.06 * SR)
        tt = t[: n - start]
        x[start:] += np.sin(2 * np.pi * f0 * mult * tt) * np.exp(-tt * 9)
    return x


def beep(freq: float, dur: float) -> np.ndarray:
    t = t_axis(dur)
    x = np.sin(2 * np.pi * freq * t) + 0.3 * np.sin(2 * np.pi * 2 * freq * t)
    return x * env_adsr(len(t), 0.005, 0.05, 0.7, dur * 0.4)


def arpeggio(notes, step: float, decay: float = 5.0) -> np.ndarray:
    total = int((len(notes) * step + 0.8) * SR)
    x = np.zeros(total)
    for i, f in enumerate(notes):
        s = int(i * step * SR)
        tt = np.arange(total - s) / SR
        x[s:] += (saw(f * tt) * 0.5 + np.sin(2 * np.pi * f * tt)) * np.exp(-tt * decay)
    return lowpass(x, 5000)


def hit() -> np.ndarray:
    t = t_axis(0.35)
    noise = rng.standard_normal(len(t))
    thump = np.sin(2 * np.pi * (120 * np.exp(-t * 10) + 40) * t)
    return (lowpass(noise, 1500) * 0.6 + thump) * np.exp(-t * 12)


def midi(n: float) -> float:
    return 440.0 * 2 ** ((n - 69) / 12)


def bgm() -> np.ndarray:
    """Original synthwave-style loop: 120 BPM, 16 bars, chord loop i-VI-III-VII in A minor."""
    bpm = 120
    beat = 60 / bpm
    bars = 16
    total = int(bars * 4 * beat * SR)
    x = np.zeros(total)
    chords = [  # root midi, chord tones (semitones)
        (57, [0, 3, 7]),   # Am
        (53, [0, 4, 7]),   # F
        (48, [0, 4, 7]),   # C
        (55, [0, 4, 7]),   # G
    ]
    sixteenth = beat / 4
    for bar in range(bars):
        root, tones = chords[bar % 4]
        bar_start = bar * 4 * beat
        # bass: driving eighth notes
        for k in range(8):
            s = int((bar_start + k * beat / 2) * SR)
            n = int(beat / 2 * SR)
            tt = np.arange(n) / SR
            f = midi(root - 12 + (12 if k % 4 == 3 else 0))
            note = saw(f * tt) * np.exp(-tt * 6)
            x[s : s + n] += 0.35 * note[: max(0, min(n, total - s))]
        # arpeggio: 16ths over chord tones, two octaves
        pattern = [0, 1, 2, 1, 0, 2, 1, 2]
        for k in range(16):
            s = int((bar_start + k * sixteenth) * SR)
            n = int(sixteenth * 1.8 * SR)
            tt = np.arange(n) / SR
            tone = tones[pattern[k % 8]] + (12 if k >= 8 and bar % 2 == 1 else 0)
            f = midi(root + 12 + tone)
            note = (0.6 * np.sign(np.sin(2 * np.pi * f * tt)) + np.sin(2 * np.pi * f * tt)) * np.exp(-tt * 14)
            end = min(s + n, total)
            x[s:end] += 0.12 * note[: end - s]
        # pad: sustained chord
        s = int(bar_start * SR)
        n = int(4 * beat * SR)
        tt = np.arange(n) / SR
        pad = np.zeros(n)
        for tone in tones:
            f = midi(root + tone)
            pad += saw(f * tt * 1.003) + saw(f * tt * 0.997)
        pad *= env_adsr(n, 0.4, 0.5, 0.8, 0.6)
        x[s : s + n] += 0.05 * lowpass(pad, 1800)[: min(n, total - s)]
        # drums
        for k in range(4):
            s = int((bar_start + k * beat) * SR)
            n = int(0.25 * SR)
            tt = np.arange(n) / SR
            kick = np.sin(2 * np.pi * (50 + 110 * np.exp(-tt * 30)) * tt) * np.exp(-tt * 9)
            x[s : s + n] += 0.55 * kick[: min(n, total - s)]
            if k % 2 == 1:
                sn = rng.standard_normal(n) * np.exp(-tt * 16)
                x[s : s + n] += 0.22 * lowpass(sn, 4000)[: min(n, total - s)]
        for k in range(8):
            s = int((bar_start + k * beat / 2 + beat / 4) * SR)
            n = int(0.05 * SR)
            hh = rng.standard_normal(n) * np.exp(-np.arange(n) / SR * 80)
            x[s : s + n] += 0.06 * (hh - lowpass(hh, 6000))[: min(n, total - s)]
    return x


def main() -> None:
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    write(out / "engine_loop.wav", engine_loop(), 0.8)
    write(out / "drift_loop.wav", drift_loop(), 0.6)
    write(out / "boost.wav", boost())
    for lv in range(3):
        write(out / f"charge_{lv + 1}.wav", chime(lv), 0.7)
    write(out / "count_beep.wav", beep(523.25, 0.35))
    write(out / "go_beep.wav", beep(1046.5, 0.7))
    write(out / "lap.wav", arpeggio([midi(n) for n in (69, 73, 76, 81)], 0.09))
    write(out / "finish.wav", arpeggio([midi(n) for n in (57, 64, 69, 72, 76, 81, 84, 88)], 0.11, 3.0))
    write(out / "hit.wav", hit())
    write(out / "pad_boost.wav", arpeggio([midi(n) for n in (76, 83, 88)], 0.05, 9.0), 0.6)
    write(out / "bgm_loop.wav", bgm(), 0.7)


if __name__ == "__main__":
    main()

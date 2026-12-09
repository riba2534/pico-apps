#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy"]
# ///
"""Generate the studio's radiance environment and three mechanical audio accents."""

from pathlib import Path
import wave

import numpy as np

ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/assets/duo'


def write_hdr(path):
    w, h = 2048, 1024
    y, x = np.mgrid[0:h, 0:w]
    u, v = x / w, y / h
    luminance = .15 + .22 * np.cos((v - .45) * np.pi) ** 2
    rgb = luminance[..., None] * np.array([.84, .91, 1.08])[None, None, :]
    softboxes = [(.19, .29, .12, .15, 12, [1, .95, .89]),
                 (.82, .42, .12, .23, 7, [.76, .87, 1]),
                 (.52, .22, .25, .11, 4, [1, .92, .86]),
                 (.02, .49, .028, .21, 6, [.89, .95, 1])]
    for cx, cy, sx, sy, power, tint in softboxes:
        du = (u - cx + .5) % 1 - .5
        box = np.exp(-((du / sx) ** 8 + ((v - cy) / sy) ** 8) * 5)
        rgb += power * box[..., None] * np.asarray(tint)
    mantissa, exponent = np.frexp(rgb.max(axis=2))
    scale = mantissa * 256 / rgb.max(axis=2)
    scanlines = np.dstack((np.uint8(rgb * scale[..., None]), np.uint8(exponent + 128)))
    with path.open('wb') as f:
        f.write(f'#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y {h} +X {w}\n'.encode())
        for line in scanlines:
            f.write(bytes([2, 2, w >> 8, w & 255]))
            for channel in line.T:
                for start in range(0, w, 128):
                    chunk = channel[start:start + 128]
                    f.write(bytes([len(chunk)]) + chunk.tobytes())


def write_sound(name, duration, frequency, falloff, seed):
    rate = 44100
    rng = np.random.default_rng(seed)
    t = np.arange(int(rate * duration)) / rate
    envelope = np.minimum(t / .002, 1) * np.exp(-t * falloff) * np.minimum((duration - t) / .008, 1)
    resonances = .54 * np.sin(2 * np.pi * frequency * t) + .16 * np.sin(2 * np.pi * frequency * 2.71 * t)
    noise = rng.normal(0, .29, len(t))
    audio = (envelope * (noise + resonances) * 12000).astype('<i2')
    with wave.open(str(ROOT / f'{name}.wav'), 'wb') as f:
        f.setparams((1, 2, rate, 0, 'NONE', 'not compressed'))
        f.writeframes(audio.tobytes())


if __name__ == '__main__':
    ROOT.mkdir(parents=True, exist_ok=True)
    write_hdr(ROOT / 'softboxes.hdr')
    write_sound('hinge', .14, 540, 32, 14)
    write_sound('snap', .13, 780, 42, 19)
    write_sound('button', .065, 1460, 85, 26)

#!/usr/bin/env python3
"""Procedural stereo 44.1kHz WAV soundscape & tactile SFX synthesizer for OilPaint3D."""
import math
import os
import random
import struct
import wave

SR = 44100
OUT_DIR = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "audio")
os.makedirs(OUT_DIR, exist_ok=True)


def write_wav(name: str, samples_l, samples_r=None):
    path = os.path.join(OUT_DIR, f"{name}.wav")
    if samples_r is None:
        samples_r = samples_l
    n = min(len(samples_l), len(samples_r))
    with wave.open(path, "wb") as wf:
        wf.setnchannels(2)
        wf.setsampwidth(2)
        wf.setframerate(SR)
        buf = bytearray(n * 4)
        for i in range(n):
            l = max(-1.0, min(1.0, samples_l[i]))
            r = max(-1.0, min(1.0, samples_r[i]))
            struct.pack_into("<hh", buf, i * 4, int(l * 32767), int(r * 32767))
        wf.writeframes(buf)
    print(f"wrote {path} ({n / SR:.2f}s)")


def make_loop_noise(n, seed, lp_alpha):
    """Generates truly seamless circular low-pass noise with warmup & cosine tail-fold."""
    rng = random.Random(seed)
    xf = min(n // 6, SR * 2)
    warmup = SR
    total = n + xf + warmup
    raw = [rng.uniform(-1.0, 1.0) for _ in range(total)]
    out = [0.0] * total
    for _ in range(2):
        acc = 0.0
        for i in range(total):
            acc += lp_alpha * (raw[i] - acc)
            out[i] = acc
        raw = out[:]
    body = out[warmup : warmup + n]
    tail = out[warmup + n : warmup + n + xf]
    for i in range(xf):
        w = 0.5 - 0.5 * math.cos(math.pi * (i / xf))
        body[i] = tail[i] * (1.0 - w) + body[i] * w
    return body


def gen_aurora_ambient():
    dur = 12.0
    n = int(SR * dur)
    wind_l = make_loop_noise(n, 101, 0.018)
    wind_r = make_loop_noise(n, 102, 0.020)
    freqs = [146.83, 220.0, 293.66, 329.63, 440.0, 587.33]
    amps = [0.16, 0.14, 0.10, 0.08, 0.06, 0.04]
    L = [0.0] * n
    R = [0.0] * n
    for i in range(n):
        t = i / SR
        swell = 0.65 + 0.35 * math.sin(2 * math.pi * (1.0 / dur) * t)
        gust_l = 0.55 + 0.45 * math.sin(2 * math.pi * (2.0 / dur) * t + 0.4)
        gust_r = 0.55 + 0.45 * math.sin(2 * math.pi * (2.0 / dur) * t + 1.5)
        pad_l = 0.0
        pad_r = 0.0
        for idx, (f, a) in enumerate(zip(freqs, amps)):
            cyc = round(f * dur) / dur
            ph = 2 * math.pi * cyc * t
            shimmer = 0.72 + 0.28 * math.sin(2 * math.pi * ((idx + 1) / dur) * t + idx)
            v = math.sin(ph) * a * shimmer
            pad_l += v * (0.85 if idx % 2 == 0 else 0.55)
            pad_r += v * (0.55 if idx % 2 == 0 else 0.85)
        L[i] = wind_l[i] * 0.48 * gust_l + pad_l * swell * 0.55
        R[i] = wind_r[i] * 0.48 * gust_r + pad_r * swell * 0.55
    write_wav("aurora_ambient", L, R)


def gen_autumn_ambient():
    dur = 12.0
    n = int(SR * dur)
    breeze_l = make_loop_noise(n, 201, 0.032)
    breeze_r = make_loop_noise(n, 202, 0.030)
    rustle_l = make_loop_noise(n, 203, 0.18)
    rustle_r = make_loop_noise(n, 204, 0.18)
    freqs = [196.0, 246.94, 293.66, 369.99, 440.0]
    amps = [0.11, 0.09, 0.08, 0.05, 0.04]
    L = [0.0] * n
    R = [0.0] * n
    chirps = [(2.1, 2650.0, 0.18, -0.45), (5.8, 3100.0, 0.14, 0.55), (9.4, 2400.0, 0.20, -0.25)]
    for i in range(n):
        t = i / SR
        gust_l = 0.45 + 0.55 * (0.5 + 0.5 * math.sin(2 * math.pi * (2.0 / dur) * t))
        gust_r = 0.45 + 0.55 * (0.5 + 0.5 * math.sin(2 * math.pi * (2.0 / dur) * t + 0.9))
        pad = 0.0
        for f, a in zip(freqs, amps):
            cyc = round(f * dur) / dur
            pad += math.sin(2 * math.pi * cyc * t) * a
        bird_l = 0.0
        bird_r = 0.0
        for ct, cf, cd, pan in chirps:
            dt = t - ct
            if 0.0 <= dt < cd:
                env = math.sin(math.pi * dt / cd) ** 2
                f_now = cf + 420.0 * math.sin(math.pi * dt / cd * 2.0)
                s = math.sin(2 * math.pi * f_now * dt) * env * 0.065
                bird_l += s * (0.5 - pan * 0.45)
                bird_r += s * (0.5 + pan * 0.45)
        L[i] = breeze_l[i] * 0.42 * gust_l + rustle_l[i] * 0.11 * gust_l + pad * 0.35 + bird_l
        R[i] = breeze_r[i] * 0.42 * gust_r + rustle_r[i] * 0.11 * gust_r + pad * 0.35 + bird_r
    write_wav("autumn_ambient", L, R)


def gen_footsteps():
    rng = random.Random(301)
    # Snow crunch (0.24s soft low-mid crunch)
    n = int(SR * 0.24)
    snow = [0.0] * n
    acc = 0.0
    for i in range(n):
        t = i / n
        env = math.sin(math.pi * min(1.0, t * 1.15)) ** 1.6 * (1.0 - t)
        acc += 0.16 * (rng.uniform(-1.0, 1.0) - acc)
        snow[i] = (acc * 0.75 + math.sin(2 * math.pi * 110 * (i / SR)) * 0.18) * env * 0.45
    write_wav("step_snow", snow)

    # Dry autumn leaves rustle (0.26s crisp high-mid crinkle)
    n2 = int(SR * 0.26)
    leaves = [0.0] * n2
    prev = 0.0
    for i in range(n2):
        t = i / n2
        env = math.sin(math.pi * t) ** 1.3 * (0.65 + 0.35 * math.sin(t * 28.0))
        w = rng.uniform(-1.0, 1.0)
        hp = w - prev * 0.72
        prev = w
        leaves[i] = hp * env * 0.34
    write_wav("step_leaves", leaves)

    # Warm cabin timber plank footstep (0.18s woody resonant tap)
    n3 = int(SR * 0.18)
    wood = [0.0] * n3
    acc_w = 0.0
    for i in range(n3):
        t = i / SR
        u = i / n3
        thud = math.sin(2 * math.pi * (145.0 - 40.0 * u) * t) * math.exp(-t * 36.0)
        body = math.sin(2 * math.pi * 290.0 * t) * math.exp(-t * 48.0) * 0.35
        acc_w += 0.22 * (rng.uniform(-1.0, 1.0) - acc_w)
        wood[i] = (thud * 0.65 + body + acc_w * math.exp(-t * 55.0) * 0.25) * 0.46
    write_wav("step_wood", wood)


def gen_sfx():
    # Soft jump whoosh
    n = int(SR * 0.28)
    rng = random.Random(401)
    jmp = []
    acc = 0.0
    for i in range(n):
        t = i / n
        acc += (0.04 + 0.18 * t) * (rng.uniform(-1.0, 1.0) - acc)
        jmp.append(acc * math.sin(math.pi * t) * 0.42)
    write_wav("jump_whoosh", jmp)

    # Scene switch crystalline paint chime
    n3 = int(SR * 1.1)
    chime_l = [0.0] * n3
    chime_r = [0.0] * n3
    notes = [(0.0, 523.25), (0.09, 659.25), (0.18, 783.99), (0.28, 1046.5)]
    for i in range(n3):
        t = i / SR
        sl = sr = 0.0
        for idx, (st, f) in enumerate(notes):
            dt = t - st
            if dt >= 0:
                env = math.exp(-dt * 4.2) * min(1.0, dt * 80.0)
                s = (math.sin(2 * math.pi * f * dt) + 0.25 * math.sin(4 * math.pi * f * dt)) * env * 0.18
                sl += s * (0.75 if idx % 2 == 0 else 0.45)
                sr += s * (0.45 if idx % 2 == 0 else 0.75)
        chime_l[i] = sl
        chime_r[i] = sr
    write_wav("scene_chime", chime_l, chime_r)

    # Gentle UI click
    n4 = int(SR * 0.06)
    click = [math.sin(2 * math.pi * 880 * (i / SR)) * math.exp(-(i / SR) * 75.0) * 0.28 for i in range(n4)]
    write_wav("ui_click", click)

    # Ethereal aurora ripple harmonic shimmer (D minor 9 celestial bell swell, 1.25s)
    n5 = int(SR * 1.25)
    aur_l = [0.0] * n5
    aur_r = [0.0] * n5
    aur_notes = [(0.00, 587.33), (0.06, 659.25), (0.13, 880.00), (0.22, 1174.66), (0.31, 1318.51)]
    for i in range(n5):
        t = i / SR
        sl = sr = 0.0
        for idx, (st, f) in enumerate(aur_notes):
            dt = t - st
            if dt >= 0.0:
                env = (1.0 - math.exp(-dt * 28.0)) * math.exp(-dt * 3.1)
                vib = 1.0 + 0.004 * math.sin(2 * math.pi * 5.2 * dt + idx)
                s = (
                    math.sin(2 * math.pi * f * vib * dt)
                    + 0.22 * math.sin(2 * math.pi * f * 2.0 * dt)
                    + 0.08 * math.sin(2 * math.pi * f * 3.0 * dt)
                ) * env * 0.125
                pan = 0.35 + 0.30 * (idx % 2)
                sl += s * (1.0 - pan)
                sr += s * pan
        aur_l[i] = sl
        aur_r[i] = sr
    write_wav("aurora_shimmer", aur_l, aur_r)

    # Autumn golden breeze & swirling dry leaves whoosh (0.95s stereo)
    n6 = int(SR * 0.95)
    rng_b = random.Random(509)
    br_l = [0.0] * n6
    br_r = [0.0] * n6
    lp_l = lp_r = 0.0
    hp_prev_l = hp_prev_r = 0.0
    for i in range(n6):
        t = i / SR
        u = i / n6
        env = (math.sin(math.pi * u) ** 1.35) * (0.82 + 0.18 * math.sin(2 * math.pi * 6.5 * t))
        wl = rng_b.uniform(-1.0, 1.0)
        wr = rng_b.uniform(-1.0, 1.0)
        alpha = 0.04 + 0.12 * math.sin(math.pi * u)
        lp_l += alpha * (wl - lp_l)
        lp_r += alpha * (wr - lp_r)
        cr_l = wl - hp_prev_l * 0.78
        cr_r = wr - hp_prev_r * 0.78
        hp_prev_l = wl
        hp_prev_r = wr
        # Subtle warm Gmaj9 harmonic whisper inside the breeze
        harp = (
            math.sin(2 * math.pi * 392.0 * t) * 0.035
            + math.sin(2 * math.pi * 493.88 * t) * 0.025
            + math.sin(2 * math.pi * 587.33 * t) * 0.020
        ) * math.exp(-t * 2.8) * min(1.0, t * 14.0)
        pan_swirl = 0.5 + 0.32 * math.sin(2 * math.pi * 1.4 * t)
        br_l[i] = (lp_l * 0.55 + cr_l * 0.14) * env * (1.15 - pan_swirl * 0.5) + harp * 0.9
        br_r[i] = (lp_r * 0.55 + cr_r * 0.14) * env * (0.65 + pan_swirl * 0.5) + harp * 1.1
    write_wav("autumn_breeze", br_l, br_r)

    # Velvety impasto brush stroke air-sweep whisper (0.20s)
    n7 = int(SR * 0.20)
    rng_s = random.Random(613)
    st_l = [0.0] * n7
    st_r = [0.0] * n7
    acc_l = acc_r = 0.0
    for i in range(n7):
        t = i / SR
        u = i / n7
        env = math.sin(math.pi * u) ** 1.4
        acc_l += (0.09 + 0.10 * u) * (rng_s.uniform(-1.0, 1.0) - acc_l)
        acc_r += (0.09 + 0.10 * u) * (rng_s.uniform(-1.0, 1.0) - acc_r)
        glint = math.sin(2 * math.pi * (680.0 + 260.0 * u) * t) * 0.045 * env
        st_l[i] = acc_l * env * 0.28 + glint * 0.85
        st_r[i] = acc_r * env * 0.28 + glint * 1.15
    write_wav("brush_stroke", st_l, st_r)

    # Soft perspective glide whoosh (0.32s) for Walk-In <-> Step-Back
    n8 = int(SR * 0.32)
    rng_w = random.Random(719)
    wh = [0.0] * n8
    acc_wh = 0.0
    for i in range(n8):
        u = i / n8
        t = i / SR
        acc_wh += (0.03 + 0.09 * math.sin(math.pi * u)) * (rng_w.uniform(-1.0, 1.0) - acc_wh)
        tone = math.sin(2 * math.pi * (240.0 + 140.0 * u) * t) * 0.05
        wh[i] = (acc_wh * 0.36 + tone) * (math.sin(math.pi * u) ** 1.5)
    write_wav("step_back_whoosh", wh)

    # Crisp melodic autumn woodland songbird double-trill (1.10s stereo one-shot)
    n9 = int(SR * 1.10)
    bird_l = [0.0] * n9
    bird_r = [0.0] * n9
    notes_b = [
        (0.04, 0.14, 2450.0, 3180.0, 0.42),
        (0.22, 0.13, 3050.0, 2680.0, 0.55),
        (0.46, 0.19, 2520.0, 3380.0, 0.48),
        (0.71, 0.22, 3260.0, 2820.0, 0.52),
    ]
    for i in range(n9):
        t = i / SR
        sl = sr = 0.0
        for st, dur_n, f0, f1, pan in notes_b:
            dt = t - st
            if 0.0 <= dt < dur_n:
                u = dt / dur_n
                env = (math.sin(math.pi * u) ** 1.35) * (1.0 - 0.18 * u)
                f_now = f0 + (f1 - f0) * (u * u * (3.0 - 2.0 * u)) + 55.0 * math.sin(2 * math.pi * 24.0 * dt)
                s = (math.sin(2 * math.pi * f_now * dt) + 0.16 * math.sin(4 * math.pi * f_now * dt)) * env * 0.22
                sl += s * (1.0 - pan * 0.35)
                sr += s * (0.65 + pan * 0.35)
        bird_l[i] = sl
        bird_r[i] = sr
    write_wav("bird_call", bird_l, bird_r)


def gen_spatial_loops():
    # 1. Cozy cabin hearth fireplace crackle & warm low ember rumble (10.0s seamless stereo loop)
    dur = 10.0
    n = int(SR * dur)
    rumble_l = make_loop_noise(n, 801, 0.012)
    rumble_r = make_loop_noise(n, 802, 0.013)
    flame_l = make_loop_noise(n, 803, 0.048)
    flame_r = make_loop_noise(n, 804, 0.050)
    L = [0.0] * n
    R = [0.0] * n
    for i in range(n):
        t = i / SR
        flick_l = 0.68 + 0.32 * math.sin(2 * math.pi * (3.0 / dur) * t + 0.3) * math.cos(2 * math.pi * (7.0 / dur) * t)
        flick_r = 0.68 + 0.32 * math.sin(2 * math.pi * (4.0 / dur) * t + 1.4) * math.cos(2 * math.pi * (6.0 / dur) * t)
        L[i] = rumble_l[i] * 0.62 + flame_l[i] * 0.34 * flick_l
        R[i] = rumble_r[i] * 0.62 + flame_r[i] * 0.34 * flick_r

    # Add 95 crisp circularly-wrapped birchwood ember pops & gentle snaps (zero seam discontinuity!)
    rng_p = random.Random(817)
    for _ in range(95):
        pos = rng_p.randrange(0, n)
        pop_len = rng_p.randint(int(SR * 0.004), int(SR * 0.018))
        amp = rng_p.uniform(0.14, 0.44)
        freq = rng_p.uniform(1100.0, 4200.0)
        pan = rng_p.uniform(0.22, 0.78)
        for k in range(pop_len):
            u = k / pop_len
            t_k = k / SR
            env = math.exp(-u * 6.5) * (1.0 - math.exp(-u * 24.0))
            crackle = (rng_p.uniform(-1.0, 1.0) * 0.58 + math.sin(2 * math.pi * freq * t_k) * 0.42) * env * amp
            idx = (pos + k) % n
            L[idx] = max(-0.96, min(0.96, L[idx] + crackle * (1.0 - pan)))
            R[idx] = max(-0.96, min(0.96, R[idx] + crackle * pan))
    write_wav("hearth_crackle", L, R)

    # 2. Gentle sparkling woodland brook babble over mossy pebbles (10.0s seamless stereo loop)
    dur_s = 10.0
    ns = int(SR * dur_s)
    bed_l = make_loop_noise(ns, 901, 0.030)
    bed_r = make_loop_noise(ns, 902, 0.032)
    rush_l = make_loop_noise(ns, 903, 0.14)
    rush_r = make_loop_noise(ns, 904, 0.15)
    SL = [0.0] * ns
    SR_buf = [0.0] * ns
    for i in range(ns):
        t = i / SR
        swell_l = 0.72 + 0.28 * math.sin(2 * math.pi * (2.0 / dur_s) * t)
        swell_r = 0.72 + 0.28 * math.sin(2 * math.pi * (3.0 / dur_s) * t + 1.1)
        # Band-limit rush gently by subtracting slower low-pass bed
        mid_l = rush_l[i] - bed_l[i] * 0.65
        mid_r = rush_r[i] - bed_r[i] * 0.65
        SL[i] = bed_l[i] * 0.34 * swell_l + mid_l * 0.24 * swell_l
        SR_buf[i] = bed_r[i] * 0.34 * swell_r + mid_r * 0.24 * swell_r

    # Add 140 melodic circularly-wrapped water-droplet bubble ripples over smooth stream stones!
    rng_w = random.Random(929)
    for _ in range(140):
        pos = rng_w.randrange(0, ns)
        d_len = rng_w.randint(int(SR * 0.028), int(SR * 0.085))
        f0 = rng_w.uniform(440.0, 1420.0)
        f1 = f0 * rng_w.uniform(1.22, 1.58)
        amp = rng_w.uniform(0.032, 0.095)
        pan = rng_w.uniform(0.18, 0.82)
        for k in range(d_len):
            u = k / d_len
            t_k = k / SR
            env = math.sin(math.pi * u) ** 1.6 * math.exp(-u * 2.2)
            f_now = f0 + (f1 - f0) * u
            bub = math.sin(2 * math.pi * f_now * t_k) * env * amp
            idx = (pos + k) % ns
            SL[idx] = max(-0.96, min(0.96, SL[idx] + bub * (1.0 - pan)))
            SR_buf[idx] = max(-0.96, min(0.96, SR_buf[idx] + bub * pan))
    write_wav("stream_babble", SL, SR_buf)


if __name__ == "__main__":
    gen_aurora_ambient()
    gen_autumn_ambient()
    gen_footsteps()
    gen_sfx()
    gen_spatial_loops()

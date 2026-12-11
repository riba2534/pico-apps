#!/usr/bin/env -S uv run python3
# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy==2.5.5", "scipy==1.18.1", "pillow==13.0.0"]
# ///
"""Offline source of the twin dragons. No model, font, sample, or network input."""

import argparse
import hashlib
import json
import math
import os
import struct
import tempfile
import wave
from pathlib import Path
from zipfile import ZipFile

os.environ["OPENBLAS_NUM_THREADS"] = "1"
os.environ["VECLIB_MAXIMUM_THREADS"] = "1"
from math import cos, pi, sin, tau

import numpy as np
from PIL import Image, ImageDraw
from scipy.interpolate import PchipInterpolator
from scipy.ndimage import gaussian_filter1d
from scipy.signal import butter, sosfilt
from scipy.spatial import cKDTree
from scipy.spatial.transform import Rotation

A = np.array
ROOT = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def unit(a):
    return a / np.maximum(1e-12, np.linalg.norm(a, axis=-1, keepdims=True))


def save_instances(name, records):
    data = np.array(records, dtype="<f4")
    assert data.shape == (len(records), 10) and np.isfinite(data).all()
    (ROOT / "meshes" / (name + ".cinst")).write_bytes(
        struct.pack("<4sI", b"CINS", len(records)) + data.tobytes()
    )


def place(p, scale, euler=(0, 0, 0)):
    return [
        *p,
        *Rotation.from_euler("xyz", euler).as_quat(),
        *np.broadcast_to(scale, (3,)),
    ]


class Mesh:
    def __init__(self):
        self.n = 0
        self.v = []
        self.i = []

    def grid(self, p, repeat=(1, 1), smooth=False, uv=None):
        """A row follows u, next row follows v. The normal points along du cross dv."""
        rows, cols = p.shape[:2]
        v, u = np.mgrid[0:rows, 0:cols]
        indices = (v * cols + u + self.n)[:-1, :-1].ravel()
        self.i.append((indices[:, None] + A([0, 1, cols, 1, cols + 1, cols])).ravel())
        dv, du = np.gradient(p, axis=(0, 1))
        if smooth:
            du[:, 0] = du[:, -1] = (p[:, 1] - p[:, -2]) * 0.5
        n = unit(np.cross(du, dv))
        if uv is None:
            uv = np.stack((u / (cols - 1), v / (rows - 1)), -1) * repeat
        self.v.append(np.concatenate((p, n, uv), axis=2).reshape((-1, 8)))
        self.n += p.shape[0] * p.shape[1]

    def tube(self, points, radii, sides=10, steps=6, ratio=1, roll=0, ribs=0):
        # Parallel transport keeps the brushed grain continuous even along branched horns.
        s = np.linspace(0, len(points) - 1, steps + 1)
        curve = PchipInterpolator(np.arange(len(points)), np.column_stack((points, radii)))
        path = curve(s)
        t = unit(np.gradient(path[:, :3], axis=0))
        x = np.zeros_like(t)
        prev = np.eye(3)[np.argmin(np.abs(t[0]))]
        for j, d in enumerate(t):
            prev = x[j] = unit(prev - d * prev.dot(d))
        y = np.cross(t, x)
        a = np.linspace(0, tau, sides + 1)[None, :, None] + roll
        q = x[:, None] * np.cos(a) + ratio * y[:, None] * np.sin(a)
        r = path[:, 3] * (1 + 0.055 * np.sin(np.linspace(0, tau * ribs, steps + 1)))
        self.grid(path[:, None, :3] + q * r[:, None, None], smooth=True)

    def egg(self, center, radii, sides=20, lines=12, tilt=0):
        b, a = np.mgrid[-1.558 : 1.558 : complex(lines + 1), 0 : tau : complex(sides + 1)]
        p = np.stack((np.cos(b) * np.cos(a), np.cos(b) * np.sin(a), np.sin(b)), -1) * radii
        self.grid(center + p @ Rotation.from_euler("z", tilt).as_matrix().T, smooth=True)

    def box(self, center, size):
        for axis in range(3):
            for sign in (-1, 1):
                n, u, v = np.roll(np.eye(3), -axis, axis=0)
                self.grid(
                    A(center) + (n * sign + u * sign * A([[[-1], [1]]]) + v * A([[[-1]], [[1]]])) * size * 0.5
                )

    def save(self, name, tangent=True, tint=None):
        p = np.concatenate(self.v)
        idx = np.concatenate(self.i)
        if tangent:
            # Compute dP/du from actual UVs, accumulate across the incident triangles.
            q = p[idx].reshape((-1, 3, 8))
            a, b = q[:, 1] - q[:, 0], q[:, 2] - q[:, 0]
            t = np.zeros((len(p), 3))
            vec = a[:, :3] * b[:, 7:] - b[:, :3] * a[:, 7:]
            np.add.at(t, idx, np.repeat(vec, 3, axis=0))
            n = p[:, 3:6]
            t = unit(t - n * (t * n).sum(1, keepdims=True))
            p = np.column_stack((p, t, np.ones(len(t))))
        assert np.isfinite(p).all() and idx.max() < len(p) and idx.min() >= 0
        lo, hi = p[:, :3].min(0), p[:, :3].max(0)
        wide = len(p) > 65535
        h = struct.pack(
            "<4s4I6f",
            b"CMSH",
            1,
            int(tangent) + 2 * (tint is not None) + 4 * wide,
            len(p),
            len(idx),
            *((lo + hi) / 2),
            *((hi - lo) / 2 + 0.01),
        )
        data = h + p.astype("<f4").tobytes() + idx.astype("<u4" if wide else "<u2").tobytes()
        if tint is not None:
            # Optional pre-lit vertex colours append after indices, no change in position stride.
            rgb = tint(p)
            assert rgb.shape == (len(p), 3) and np.isfinite(rgb).all()
            data += np.column_stack((np.clip(rgb * 255, 0, 255), np.full(len(p), 255))).astype("u1").tobytes()
        (ROOT / "meshes" / (name + ".cmesh")).write_bytes(data)


def socket(head, side):
    # Same centre, yaw, cant and axes as makeEye. Roll the orbital ridge down
    # into the cheek. The narrow inner edge overlaps both moving lid shells.
    a = np.linspace(tau, 0, 33)
    yaw = Rotation.from_euler("zy", [side * 0.21, side * 0.68])
    p = []
    for width, height, depth in [
        (0.715, 0.325, 0.545),
        (0.779, 0.398, 0.578),
        (0.847, 0.487, 0.602),
        (0.96, 0.604, 0.484),
        (1.077, 0.704, 0.25),
        (1.15, 0.822, -0.39),
    ]:
        x = width * np.cos(a)
        y = height * np.sin(a) * (1 - 0.24 * np.cos(a) ** 2)
        z = depth - 0.29 * np.cos(a) ** 2 + 0.051 * np.sin(a)
        p.append(yaw.apply(np.column_stack((x, y, z))) + A([1.74 * side, 0.9, 1.68]))
    head.grid(A(p), (0.48, 0.12), smooth=True)


def muzzle(head, gums, side):
    # Surface of revolution around the tilted air passage. Outer rings sit
    # inside the snout; the final rings fold back into the shaded nostril.
    axis = unit(A([side * 0.61, 0.62, 0.51]))
    width = unit(np.cross([0, 1, 0], axis))
    up = np.cross(axis, width)
    a = np.linspace(0, tau, 25)[:, None]
    rings = []
    for w, h, depth in [
        (0.81, 0.63, -0.55),
        (0.746, 0.59, -0.06),
        (0.66, 0.53, 0.22),
        (0.54, 0.42, 0.45),
        (0.442, 0.305, 0.52),
        (0.36, 0.22, 0.475),
        (0.34, 0.209, 0.402),
        (0.27, 0.168, 0.24),
        (0.01, 0.009, 0.124),
    ]:
        rim = width * (w * np.cos(a)) + up * (h * np.sin(a) * (1 + 0.33 * side * np.cos(a)))
        rings.append(A([side * 1.08, 0.91, 6.99]) + rim + axis * (depth + 0.058 * np.sin(a)))
    head.grid(A(rings[:6]), (0.36, 0.13), smooth=True)
    gums.grid(A(rings[5:]), smooth=True)


def dentition(teeth, gum, side, upper):
    # Tooth roots and gum use the same parameterised arch. The lower row runs
    # inside the upper row and half a pitch forward when the jaw closes.
    if upper:
        arch = [
            (1.42, -0.61, 1.32),
            (1.14, -0.82, 2.7),
            (1.01, -0.786, 4.45),
            (1.17, -0.77, 6.57),
            (0.82, -0.74, 7.18),
            (0, -0.64, 7.46),
        ]
    else:
        arch = [
            (1.28, -0.32, 2.53),
            (0.99, -0.20, 4.1),
            (0.77, -0.15, 6.16),
            (0.86, -0.171, 7.75),
            (0.68, -0.113, 8.44),
            (0, -0.114, 8.69),
        ]
    gum.tube(
        A(arch) * [side, 1, 1],
        [0.34, 0.234, 0.196, 0.218, 0.188, 0.195],
        sides=10,
        steps=28,
    )
    curve = PchipInterpolator(A(arch)[:, 2], A(arch)[:, :2])
    for k, z in enumerate([2.26, 2.84, 3.31, 3.75, 4.18, 4.6, 5.04, 5.47, 5.92, 6.52, 6.98, 7.28]):
        if not upper:
            z += 1.68 if k < 10 else 1.33
        x, y = curve(z)
        height = [
            0.58,
            0.71,
            0.39,
            0.52,
            0.61,
            0.43,
            0.48,
            0.69,
            0.5,
            1.15,
            0.56,
            0.47,
        ][k]
        if not upper:
            height = 0.73 * height if k != 9 else 0.58
        radius = 0.081 + height * 0.107
        points = []
        for u in (0, 0.29, 0.66, 1):
            lean = 0.09 * math.sin(pi * u) - 0.046 * u**2
            points.append(
                [
                    side * (x + lean),
                    y + (-1 if upper else 1) * (0.057 + height * u),
                    z - height * (0.036 * u + 0.28 * u**2),
                ]
            )
        teeth.tube(
            points,
            [radius, radius * 0.88, radius * 0.46, 0.004],
            sides=9,
            steps=6,
            ratio=0.83,
        )


def dragon():
    # The brow, jaw pivot, eyes and tendrils are all in metres in the render rig's local frame.
    head, jaw, antlers, teeth, lowers, gums, palate = [Mesh() for _ in range(7)]
    for mesh, slices in (
        (
            head,
            [
                (-3.4, 0.06, 0.08, 0.1),
                (-2.5, 1.92, 2.1, 0.25),
                (-0.5, 2.68, 2.39, 0.31),
                (0.8, 2.31, 2.1, 0.36),
                (2.2, 1.65, 1.53, 0.33),
                (3.8, 1.52, 1.13, 0.02),
                (5.7, 1.62, 1.08, 0.06),
                (6.65, 1.69, 1.2, 0.15),
                (7.31, 1.44, 0.93, 0.11),
                (7.68, 0.03, 0.04, 0.03),
            ],
        ),
        (
            jaw,
            [
                (-0.53, 0.06, 0.04, -0.51),
                (0.45, 1.89, 1.13, -0.59),
                (2.4, 2.09, 0.99, -0.55),
                (5, 1.28, 0.68, -0.65),
                (7, 1.31, 0.56, -0.57),
                (8.4, 1.36, 0.72, -0.61),
                (8.95, 0.04, 0.04, -0.53),
            ],
        ),
    ):
        t = np.linspace(0, 1, 56 if mesh is head else 44)
        z = slices[0][0] + (slices[-1][0] - slices[0][0]) * (t - 0.097 * np.sin(t * tau))
        w, h, y = PchipInterpolator(A(slices)[:, 0], A(slices)[:, 1:])(z).T
        a = np.linspace(0, tau, 53 if mesh is head else 45)
        p = np.stack(
            [
                np.outer(w, np.cos(a)),
                np.outer(h, np.sin(a)) + y[:, None],
                np.outer(z, np.ones(len(a))),
            ],
            -1,
        )
        # Accumulate distance along each meridian. A fast radius change near
        # the nose otherwise stretches the last strip of scales across its tip.
        distance = np.linalg.norm(np.diff(p, axis=0), axis=2).mean(1)
        v = np.r_[0, np.cumsum(distance)] / distance.sum()
        uv = np.stack(np.meshgrid(a / tau, v), -1)
        mesh.grid(p, smooth=True, uv=uv)
    head.egg((0, 1.23, 2.42), (0.92, 0.81, 1.82))
    # A shallow arched palate follows the jaw joint instead of a bright nasal bulb.
    palate.egg((0, -0.19, 5.89), (0.92, 0.23, 2.62), 20, 12)
    for side, hand in [(-1, "l"), (1, "r")]:

        def limb(mesh, path, radii, side=side, **kw):
            mesh.tube(A(path) * [side, 1, 1], radii, **kw)

        socket(head, side)
        muzzle(head, gums, side)
        limb(
            head,
            [
                (1.39, -0.18, 2.32),
                (1.88, -0.13, 1.39),
                (2.15, -0.12, 0.12),
                (2.22, 0.38, -2.06),
            ],
            [0.29, 0.73, 0.91, 0.26],
            steps=17,
            sides=14,
        )
        # Swept moustache pads sit above the lip and surround the stationary whisker roots.
        limb(
            head,
            [
                (1.12, -0.12, 4.82),
                (1.46, 0.095, 5.87),
                (1.55, 0.17, 6.46),
                (1.26, 0.18, 7.13),
            ],
            [0.14, 0.285, 0.37, 0.21],
            steps=13,
            sides=12,
        )
        limb(
            antlers,
            [(1.55, 0.18, 6.31), (1.77, 0.19, 6.57), (1.99, 0.227, 6.759)],
            [0.215, 0.218, 0.15],
            steps=6,
        )
        # Hooked golden eyebrows.
        gums.egg((side * 1.21, 1.11, 7.19), (0.31, 0.20, 0.27), tilt=side * 0.5)
        limb(
            antlers,
            [
                (1.12, 1.14, 2.91),
                (1.82, 1.58, 2.29),
                (2.52, 1.99, 1.63),
                (3.22, 2.35, -0.12),
                (3.79, 2.96, -0.81),
            ],
            [0.08, 0.35, 0.37, 0.17, 0.014],
            sides=14,
            steps=22,
        )
        limb(
            antlers,
            [
                (1.32, 1.4, -0.35),
                (1.7, 3.57, -0.9),
                (2.65, 4.66, -2.42),
                (3.19, 5.55, -5.4),
                (3.56, 7.91, -7.6),
            ],
            [0.71, 0.48, 0.34, 0.23, 0.015],
            sides=16,
            steps=44,
            ribs=11,
        )
        for i, (x, y, z) in enumerate([(1.8, 3.66, -1.14), (2.66, 4.66, -2.43), (3.12, 5.32, -4.68)]):
            limb(
                antlers,
                [
                    (x, y, z),
                    (x + 0.3, y + 0.76, z + 0.43),
                    (x + 0.7, y + 2.3 - 0.26 * i, z - 0.61),
                ],
                [0.24, 0.19, 0.012],
                steps=14,
                ribs=5,
            )
        for i in range(4):
            limb(
                antlers,
                [
                    (2.24, 0.25 - i * 0.38, 1.71),
                    (2.92, 0.61 - i * 0.52, -0.13),
                    (4.02 - i * 0.25, 1.69 - 0.86 * i, -2.28),
                ],
                [0.18, 0.24, 0.013],
                steps=12,
            )
        dentition(teeth, gums, side, True)
        dentition(lowers, palate, side, False)
        leg, frill = Mesh(), Mesh()
        limb(
            leg,
            [
                (0, 0, 0),
                (2.8, -0.9, -0.9),
                (4.05, -2.3, -1.97),
                (5.21, -3.14, -0.79),
                (5.5, -3.26, 1.7),
            ],
            [1.18, 1.07, 0.74, 0.61, 0.7],
            sides=18,
            steps=24,
        )
        # Broad scapula feathers into the upper forelimb and the neck.
        limb(
            leg,
            [
                (1.15, -0.31, 1.72),
                (2.23, -0.51, 0.30),
                (2.71, -0.91, -0.83),
                (3.32, -1.51, -1.68),
            ],
            [0.77, 1.39, 1.22, 0.81],
            steps=13,
            sides=13,
        )
        for j in range(-2, 3):
            limb(
                leg,
                [
                    (5.45, -3.26, 1.36),
                    (5.5 + j * 0.5, -3.12, 2.3),
                    (5.5 + j * 0.84, -3.52, 3.72 - abs(j) * 0.38),
                    (5.4 + j * 0.85, -4.33, 3.53 - abs(j) * 0.34),
                ],
                [0.31, 0.275, 0.17, 0.008],
                steps=10,
            )
        for i in range(6):
            limb(
                frill,
                [
                    (-0.77, 0, 0.61),
                    (0.83, 0.92 - 0.31 * i, -1.53),
                    (1.89 - 0.13 * i, 3.12 - 1.15 * i, -4.19),
                ],
                [0.5, 0.69, 0.014],
                ratio=0.78,
                steps=11,
            )
        leg.save("dragon_leg_" + hand)
        frill.save("dragon_frill_" + hand, False)
        # Tear-shaped rims wrap the eyeball. A secondary crest softens the cheek-to-ear seam.
        limb(
            antlers,
            [
                (1.97, 0.29, 2.33),
                (2.5, 0.26, 1.88),
                (2.72, 0.53, 1.31),
                (2.85, 1.02, 0.29),
            ],
            [0.065, 0.11, 0.18, 0.025],
            sides=11,
            steps=14,
        )
        for k in range(4):
            limb(
                head,
                [
                    (1.36, 0.63 + k * 0.11, 2.6),
                    (1.91, 1.42 + k * 0.18, 1.76),
                    (2.54, 1.71 + k * 0.16, 0.39),
                    (2.79 + 0.19 * k, 1.24 + k * 0.44, -2.18),
                ],
                [0.12, 0.281, 0.32, 0.015],
                sides=11,
                steps=14,
            )

    def enamel(p):
        # Each fang's v=0 ring disappears into the gum. Shade the root in warm dentin.
        return 1 - (1 - ramp(0.06, 0.48, p[:, 7:8])) * A([0.32, 0.53, 0.65])

    def mouth(p):
        # The back of the nostril and the tongue are recessed and receive little sky light.
        shade = (1 - 0.93 * ramp(0.04, 0.6, p[:, 1])) * (0.57 + 0.43 * ramp(1, 6, p[:, 2]))
        return shade[:, None] * np.ones(3)

    for name, mesh in zip(
        (
            "head_up",
            "head_jaw",
            "antlers",
            "teeth_up",
            "teeth_lo",
            "gums_up",
            "gums_lo",
        ),
        (head, jaw, antlers, teeth, lowers, gums, palate),
    ):
        color = enamel if mesh in [teeth, lowers] else mouth if mesh in [gums, palate] else None
        mesh.save("dragon_" + name, mesh in [head, jaw, antlers], color)
    for upper in (True, False):
        lid = Mesh()
        # Rotate around the chord joining both corners. Raised edges and a
        # slight camber close against the matching lower lid without a flat cut.
        b, a = np.mgrid[0:1:9j, -1.555:1.555:25j]
        angle = (
            (1.72 * b**1.52 + 0.064 * np.cos(a)) if upper else (-1.72 * (1 - b) ** 1.52 - 0.051 * np.cos(a))
        )
        radius = (0.802 if upper else 0.786) + 0.032 * np.exp(-(((np.abs(angle) - 0.12) / 0.072) ** 2))
        lid.grid(
            radius[..., None]
            * np.stack([np.sin(a), np.sin(angle) * np.cos(a), np.cos(angle) * np.cos(a)], -1),
            (0.114, 0.092),
        )
        lid.save("dragon_lid_" + ("u" if upper else "l"), False)
    lock = Mesh()
    for a, length in [(0, 2.83), (1.16, 2.26), (2.12, 3.17)]:
        t, u = np.mgrid[0:1:12j, -1:1:5j]
        twist = a + 0.71 * np.sin(4.7 * t + a) * t
        w = u * (0.37 + 0.126 * np.sin(t * pi)) * (1 - 0.96 * t**1.8)
        x = 0.34 * np.sin(t * 4.34 + a) * t + w * np.cos(twist)
        z = 0.26 * t * np.cos(t * 5.74 + a) + w * np.sin(twist) - (1.25 + 0.13 * a) * t**1.74
        lock.grid(np.stack([x, length * (t + 0.066 * np.sin(t * pi)), z], -1))
    lock.save("dragon_mane_head", False)
    for chin, name in [(False, "head"), (True, "jaw")]:
        fringe = []
        for i in range(27 if chin else 49):
            a = (i / (26 if chin else 48) - 0.5) * (2.64 if chin else 4.54)
            if chin:
                fringe.append(
                    place(
                        (1.06 * sin(a), -1.01, 7.58 + 0.8 * cos(a)),
                        (0.7, 0.59 + 0.21 * cos(5 * a), 0.56),
                        (3.61, 0, a * 0.52),
                    )
                )
            else:
                fringe.append(
                    place(
                        (
                            1.98 * sin(a),
                            0.29 + 1.91 * cos(a),
                            -1.07 + 0.48 * sin(7 * a) + 0.39 * (-1) ** i,
                        ),
                        (0.92, 1.37 + 0.36 * sin(6 * a) + 0.19 * (-1) ** i, 1.27),
                        (-0.68 + 0.17 * cos(11 * a), 0.09 * sin(5 * a), -a),
                    )
                )
        save_instances("dragon_" + name + "_mane", fringe)


def exposed_roots(sites, surfaces):
    """Vertical first contact across overlapping karst stacks, including overhangs."""
    roof = np.full(len(sites), -np.inf)
    tree = cKDTree(sites[:, [0, 2]])
    for mesh in surfaces:
        p = np.vstack(mesh.v)[:, :3]
        tris = p[np.concatenate(mesh.i).reshape(-1, 3)]
        a, b, c = tris.transpose(1, 0, 2)
        b, c = b - a, c - a
        det = b[:, 0] * c[:, 2] - b[:, 2] * c[:, 0]
        up = np.flatnonzero(det < -1e-10)
        xz = tris[up][:, :, [0, 2]]
        middle = xz.mean(axis=1)
        bounds = np.linalg.norm(xz - middle[:, None], axis=2).max(axis=1)
        groups = tree.query_ball_point(middle, bounds + 1e-6)
        i = np.repeat(up, [len(g) for g in groups])
        j = np.concatenate(groups).astype(int)
        x, _, z = (sites[j] - a[i]).T
        u = (x * c[i, 2] - z * c[i, 0]) / det[i]
        v = (z * b[i, 0] - x * b[i, 2]) / det[i]
        hit = (u >= -1e-7) & (v >= -1e-7) & (u + v <= 1.0000001)
        y = a[i, 1] + u * b[i, 1] + v * c[i, 1]
        np.maximum.at(roof, j[hit], y[hit])
    return np.abs(roof - sites[:, 1] - 0.12) < 1e-4


def valley():
    rng = np.random.default_rng(27182)
    rand = rng.uniform
    stone, moss = Mesh(), Mesh()
    vines, habitat, reserve = [], [], []

    # Concentric ledges taper into irregular sandstone stacks with mossy caps.
    def crag(x, z, h, r, aspect=1, simple=False, terrace=False, spire=False):
        rows, cols = (8, 13) if simple else (24, 31)
        v, a = np.mgrid[0 : 1 : complex(rows + 1), 0 : tau : complex(cols + 1)]
        phase = rand(0, tau)
        flute = (
            0.066 * np.sin(5 * a + phase) + 0.061 * np.cos(8 * a + 0.4 * v) + 0.057 * np.sin(11 * a + v * 1.7)
        )
        b = 0.84 + 0.05 * np.cos(15 * v + phase) + 0.13 * (1 - v) + flute + 0.035 * np.cos(48 * v + a * 4)
        if terrace:
            b = (
                1
                + 0.045 * np.sin(6 * a)
                + 0.049 * np.cos(12 * a + v * 2)
                + 0.04 * np.sin(v * 27)
                + 0.17 * (1 - v)
            )
        if spire:
            b = (1 - 0.27 * v) * (1 + flute * 0.84)
        relief = min(1, (h + 2.5) / 32, r / 10)
        y = (
            -6
            + (h + 6) * v
            + (0 if terrace else relief * (2.25 * np.sin(5 * a + phase + v) + 0.93 * np.sin(a * 9)))
        )
        if not terrace:
            # Inclined ledges, saddle-shaped summits and different fault
            # angles break the vertical repetition without adding draw batches.
            y += relief * v**3 * (3.8 * np.sin(a * 2 + phase) + 1.87 * np.cos(3 * a + phase))
            b += 0.11 * relief * np.sin(8 * v + phase + 0.31 * np.cos(2 * a))
        p = np.stack([x + np.sin(a) * b * r, y, z + np.cos(a) * b * r * aspect], -1)
        # Keep the planting survey independent of erosion so the seeded grove
        # retains its species, horizontal locations and near/far distribution.
        survey = p[-1].copy()
        center = A([x, h + 0.34, z])
        # Roll the wall over the shoulder. Confine the faceted rock relief
        # to the rim instead of extending each ridge as a cone to the summit.
        sag = min((0.065 if terrace else 0.15) * r, 0.10 * (h + 6))
        ridge = sag * np.tanh((survey[:, 1] - h) / (0.24 * r))
        radii = A([1, 0.91, 0.76, 0.48, 0.22])
        cap = center + radii[:, None, None] * (survey - center)
        cap[:, :, 1] = center[1] + radii[:, None] ** 2 * ridge - sag * A([[1], [0.26], [0], [0], [0]])
        p[:, :, 1] += v**3 * (cap[0, :, 1] - survey[:, 1])
        p[-1] = cap[0]
        u0 = a / tau * max(1, round(tau * r / 21)) + phase + 0.092 * np.sin(v * 6 + phase)
        v0 = p[:, :, 1] / (19 + 4 * sin(phase)) + 0.18 * np.cos(a * 2 + phase) + phase
        # Reassign two existing cap strips to stone. Continue UVs along the
        # bevel, then share position and normal across the material boundary.
        uv = np.stack([u0, v0], -1)
        shoulder = uv[[-1]].repeat(2, axis=0)
        shoulder[:, :, 1] += np.linalg.norm(np.diff(cap[:3], axis=0), axis=2).cumsum(axis=0) / 19
        stone.grid(np.vstack([p, cap[1:3]]), smooth=True, uv=np.vstack([uv, shoulder]))
        moss.grid(cap[2:], smooth=True, uv=cap[2:, :, [0, 2]] / 13)
        outer = stone.v[-1][-(cols + 1) :, 3:6]
        inner = moss.v[-1][: cols + 1, 3:6]
        outer[:] = inner[:] = unit(outer + inner)
        last = moss.n - (cols + 1)
        moss.v.append(A([[x, h + 0.34, z, 0, 1, 0, x / 13, z / 13]]))
        moss.i.append(A([[last + k, last + k + 1, moss.n] for k in range(cols)]).ravel())
        moss.n += 1
        if not simple and not spire:
            for j in range(0, cols, 3):
                point = cap[0, j]
                if point[1] > 0 and (point[0] - x) * (-x) + (point[2] - z) * (50 - z) > 0:
                    yaw = math.atan2(point[0] - x, point[2] - z)
                    vines.append(
                        place(
                            point,
                            (rand(0.61, 1.35), rand(0.74, 1.68), 0.46),
                            (0, yaw, 0),
                        )
                    )
        if not spire:
            # Extra sites between the seeded trees keep replacements on the
            # same ledge when possible. They never add an instance.
            for j in range(cols):
                for f in [0.84, 0.93] if terrace else [0.46, 0.68, 0.86]:
                    pt = center + f * (survey[j] - center)
                    if abs(pt[0]) > 4 or pt[2] < -27:
                        pt[1] = np.interp(f, radii[::-1], cap[::-1, j, 1]) - 0.12
                        reserve.append(pt)
            for _ in range(25):
                j = rng.integers(0, cols)
                f = rand(0.78 if terrace else 0.22, 0.98)
                pt = survey[j] * f + center * (1 - f)
                if abs(pt[0]) > 4 or pt[2] < -27:
                    # Plant on an actual mesh edge, not the analytic curve.
                    surface = np.interp(f, radii[::-1], cap[::-1, j, 1])
                    habitat.append((pt[0], pt[1] - 0.12, pt[2], surface - 0.12))

    # Leave a low saddle in the projected gap between the mouths.
    crag(-49, -110, 81, 21, spire=True)
    for ring in range(3):
        for j in range(24):
            a = tau * (j + 0.5 * ring) / 24
            d = rand(91, 118) + ring * 46
            x, z = d * sin(a), d * cos(a) - 24
            height = rand(29, 84) + ring * 9
            if z > 31 and abs(x) < 67:
                z += 103
            crag(x, z, height, rand(8, 24), simple=ring > 0)
    for sign in [-1, 1]:
        for i in range(14):
            crag(sign * rand(67, 87), -73 + i * 12, rand(26, 73), rand(11, 23))
    sites = [
        (0, -15, 19.1, 13),
        (-25, -2, 23.6, 12),
        (29, 9, 17.6, 13),
        (-16, 28, 5.2, 8),
        (13, 39, 2.2, 5),
    ]
    for x, z, h, r in sites:
        crag(x, z, h, r, 0.53 if x == 0 else 0.78, terrace=True)
        for j in range(6):
            a = tau * j / 6
            # Leave a continuous channel under the central waterfall.
            offset = -r * 0.5 if x == 0 and j == 0 else cos(a) * r * 0.58
            crag(
                x + sin(a) * r * 0.87,
                z + offset,
                h * rand(0.37, 0.94),
                rand(0.32, 0.74) * r,
                simple=True,
            )
    save_instances("cliff_vines", vines)
    halls = []
    for (x, z, h, r), size, yaw, tiers in zip(
        sites, [1, 0.88, 0.98, 0.79], [0, 0.26, -0.34, 0.18], [3, 4, 2, 1]
    ):
        scale = size * r / 13
        halls.append((A([x, h, z]), scale, Rotation.from_euler("y", yaw).as_matrix(), tiers))

    def footprint(positions, origin, scale, rot):
        x, y, z = ((positions - origin) @ rot / scale).T
        return np.maximum.reduce((np.abs(x) - 10.6, np.abs(z) - 4.9, np.abs(y) - 1.4)) * scale

    habitat = A(habitat)
    for origin, scale, rot, _ in halls:
        habitat = habitat[footprint(habitat[:, :3], origin, scale, rot) > 1.2]
    habitat = list(habitat[habitat[:, 1] > 0.14])
    habitat.sort(key=lambda p: np.linalg.norm(p[:3] - A([0, 12, 55])))
    habitat = [p[[0, 3, 2]] for p in habitat]
    local = habitat[:364]
    rng.shuffle(local)
    maples = [place(p, rand(0.64, 1.19), (0, rand(0, tau), 0)) for p in local[:104]]
    rest = local[104:] + habitat[364:]
    pine_rows = [
        place(rest[i], rand(0.52, 1.46), (0, rand(0, tau), 0))
        for i in rng.choice(len(rest), 284, replace=False)
    ]
    # Reserve the exposed, well-spaced trees first. Resettle only buried or
    # overlapping roots, preferring a site no closer to the valley camera.
    trees = maples + pine_rows
    reserve = A(reserve)
    for origin, scale, rot, _ in halls:
        reserve = reserve[footprint(reserve, origin, scale, rot) > 1.2]
    sites = np.vstack([habitat, reserve[reserve[:, 1] > 0.14]])
    exposed = exposed_roots(sites, [stone, moss])
    ids = {tuple(pos): i for i, pos in enumerate(sites)}
    selected = [ids[tuple(tree[:3])] for tree in trees]
    free = exposed.copy()
    neighbours = cKDTree(sites).query_ball_point(sites, 1.2)
    move = []
    for i, tree in zip(selected, trees):
        if free[i]:
            free[neighbours[i]] = False
        else:
            move.append((i, tree))
    eye = A([-5.8, 12.2, 83.5])
    for i, tree in move:
        offset = A([0, 5 * tree[-1], 0]) - eye
        dist = np.linalg.norm(sites + offset, axis=1)
        candidates = np.flatnonzero(free & (dist >= dist[i]))
        if not len(candidates):
            candidates = np.flatnonzero(free)
        match = candidates[np.argmin(np.linalg.norm(sites[candidates] - sites[i], axis=1))]
        tree[:3] = sites[match]
        free[neighbours[match]] = False
    save_instances("flora_maple_crimson", maples[:62])
    save_instances("flora_maple_gold", maples[62:])
    save_instances("flora_pine", pine_rows)

    def weathering(p, roots=False):
        # Contact shade stays in the static colour stream, including tree roots.
        x, y, z = p[:, :3].T
        d = np.minimum.reduce([footprint(p[:, :3], o, k, q) for o, k, q, _ in halls])
        shade = (0.35 + 0.65 * ramp(-0.6, 1.75, d)) * (0.56 + 0.44 * ramp(0, 4.4, y))
        if roots:
            for tree in maples + pine_rows:
                delta = p[:, :3] - tree[:3]
                shade *= 0.71 + 0.29 * ramp(0, 10, np.einsum("ij,ij->i", delta, delta))
        grain = np.cos(x * 0.18 + y * 0.42) + np.sin(z * 0.29 + x * 0.11 + y * 0.073)
        patina = ramp(0.24, 1.85, grain + 0.83 * p[:, 4])
        return shade[:, None] * (A([0.95, 0.97, 1]) - patina[:, None] * A([0.28, 0.09, 0.36]))

    stone.save("rock_cliff", tint=weathering)
    moss.save("rock_moss", tint=lambda p: weathering(p, True))
    for species, pine in (("maple", False), ("pine", True)):
        trunk, canopy = Mesh(), Mesh()
        trunk.tube(
            [
                (0, -0.37, 0),
                (0.34, 2, -0.11),
                (-0.24, 4.61, 0.29),
                (0.17, 7.12 if pine else 5.71, 0),
            ],
            [0.36, 0.26, 0.17, 0.038],
            steps=10,
            sides=8,
        )
        for j in range(16 if pine else 12):
            a = j * 2.4
            y = 2.1 + j * (0.29 if pine else 0.205)
            r = 2.33 - j * 0.115 if pine else rand(1.4, 3.7)
            tip = A([sin(a) * r, y + (0.42 if pine else 1.72), cos(a) * r])
            trunk.tube(
                [(0, y, 0), tip * [0.53, 1, 0.53], tip],
                [0.14, 0.093, 0.014],
                sides=6,
                steps=6,
            )
            for k in range(6 if pine else 12):
                center = tip + rng.normal(size=3) * [0.49, 0.46, 0.56]
                dx = A([cos(k), 0.21, sin(k)]) * (0.79 if pine else 0.87)
                dy = A([-0.81 * sin(k), 0.38 + rand(0, 0.66), 0.81 * cos(k)])
                canopy.grid(center + dx * A([[[-1], [1]]]) + dy * A([[[-1]], [[1]]]))
        trunk.save("flora_" + species + "_trunk", False)
        canopy.save("flora_" + species + "_fol", False)
    hall = {
        name: Mesh()
        for name in [
            "crimson",
            "jade",
            "gold",
            "dark",
            "roof",
            "stone",
            "paper",
            "cord",
            "cloth",
            "plaque",
            "lantern",
        ]
    }
    lanterns = []
    hall["lantern"].egg((0, 0, 0), (0.46, 0.72, 0.46), 14, 10)
    for origin, scale, rot, tiers in halls:
        # Build in the hall's own frame. Turn the whole assembly together,
        # including suspended fabrics, lanterns, foundation, steps and eaves.
        first = {k: len(m.v) for k, m in hall.items()}
        base = A([0, 0.74, 0])

        def box(mat, offset, dims, base=base):
            hall[mat].box(base + offset, A(dims))

        box("stone", (0, -0.74, 0), (20.94, 2.55, 9.26))
        box("dark", (0, 0.453, 0), (21.12, 0.17, 9.47))
        box("stone", (0, 0.67, 0), (21.57, 0.34, 9.84))
        for k in range(5):
            box("stone", (0, 0.62 - 0.246 * k, 5.02 + 0.305 * k), (5.62, 0.36, 0.39))
        for i in (-4, -2, 2, 4):
            box("stone", (i * 2.31, -0.48, 4.66), (0.68, 2.31, 0.76))
        for i in range(-4, 5):
            for dz in [-3, 3]:
                box("crimson", (i * 2.3, 4.2, dz), (0.42, 7.21, 0.42))
                for y in (1.25, 6.94, 7.52):
                    box("gold", (i * 2.3, y, dz), (0.56, 0.28, 0.56))
            if i < 4:
                box("paper", (i * 2.3 + 1.15, 4.4, -2.87), (1.9, 4.71, 0.26))
                for j in range(3):
                    box("dark", (i * 2.3 + 0.49 + j * 0.66, 4.4, -2.66), (0.12, 5, 0.18))
            for j in [-1, 0, 1]:
                px = i * 2.3 + j * 0.54
                p = base + A([px, 7.48, 3.37])
                v, u = np.mgrid[0:1:9j, -0.25:0.25:3j]
                hall["cloth"].grid(p + np.stack([u, -v * (1.44 + 0.39 * cos(i + j)), v * 0.21], -1))
            if i % 2 == 0:
                box("cord", (i * 2.3, 6.8, 3.69), (0.065, 2.4, 0.065))
                lanterns.append(
                    place(
                        origin + rot @ (base + [i * 2.3, 5.31, 3.69]) * scale,
                        1.29 * scale,
                    )
                )
        for y in (1.8, 2.6, 4, 5.7, 6.2):
            box("dark", (0, y, -2.58), (18.5, 0.17, 0.19))
        for y in (1.62, 2.31):
            box("crimson", (0, y, 3.61), (19, 0.16, 0.14))
        for i in range(-16, 17):
            box("dark", (i * 0.56, 1.64, 3.65), (0.12, 1.45, 0.12))
        for i in range(tiers):
            y = 7.8 + i * 3.31
            length = 11.7 - i * (1.91 if tiers >= 3 else 2.35)
            # Stepped dougong over each front post carry a painted fascia.
            box("crimson", (0, y - 0.57, 3.41), (length * 1.71, 0.38, 0.87))
            for j in range(-4, 5):
                dx = j * (2.3 if i == 0 else length * 0.18)
                box("crimson", (dx, y - 0.91, 3.3), (0.74, 0.39, 1.17))
                box("jade", (dx, y - 0.57, 3.86), (1.17, 0.32, 1.31))
                box("gold", (dx, y - 0.24, 4.48), (0.44, 0.37, 0.76))
            box("jade", (0, y, 0), (length * 1.98, 0.61, 8.4))
            box("dark", (0, y + 1.7, 0), (length * 1.51, 3.31, 4.17))
            for j in range(-3, 4):
                box("crimson", (length * 0.22 * j, y + 1.74, 2.19), (0.27, 3.28, 0.24))
                for delta in (-0.41, 0.41):
                    box(
                        "paper",
                        (length * 0.22 * j + delta, y + 2.31, 2.11),
                        (0.47, 1.03, 0.12),
                    )
            for s in [-1, 1]:
                v, u = np.mgrid[0:1:8j, -1:1:37j]
                u *= s
                p = base + np.stack(
                    (
                        u * length * (0.65 + 0.35 * v),
                        y + 3.42 * (1 - v) ** 2 + 0.21 + (1.56 + 0.25 * tiers) * u**6 * v**2,
                        s * (0.01 + 5.6 * v),
                    ),
                    -1,
                )
                hall["roof"].grid(p[::-1], (8, 2))
                lip = p[-1]
                hall["roof"].grid(np.stack([lip - [0, 0.34, 0], lip]), (9, 1))
                hall["gold"].tube(lip[::3], [0.113] * 13, sides=7, steps=20)
            for s in (-1, 1):
                box("gold", (s * length * 0.68, y + 3.91, 0), (0.18, 1.5, 0.18))
        if tiers in (1, 4):
            hall["gold"].tube(
                [(0, y + 3.2, 0), (0, y + 4.5, 0), (0, y + 7.4, 0)],
                [0.42, 0.27, 0.012],
                ribs=4,
                steps=18,
            )
        # Custom pinwheel seal, no bundled font.
        u, v = np.mgrid[-0.88:0.88:2j, -2.68:2.68:2j]
        hall["plaque"].grid(base + np.stack([v, u + 7.49, u * 0 + 5.65], -1))
        for key, mesh in hall.items():
            for batch in mesh.v[first[key] :]:
                batch[:, :3] = origin + batch[:, :3] @ rot.T * scale
                batch[:, 3:6] = batch[:, 3:6] @ rot.T
    for k, m in hall.items():
        m.save("arch_" + k, k in ("jade", "crimson", "stone", "roof", "dark"))
    save_instances("arch_lanterns", lanterns)


def ramp(a, b, t):
    x = np.clip((t - a) / (b - a), 0, 1)
    return x * x * (3 - 2 * x)


def track(keys):
    return PchipInterpolator(A(keys)[:, 0], A(keys)[:, 1:])


def film():
    # A rising corkscrew opens into two opposing S-curves. Specify only the heads and
    # integrate an inextensible spine backwards along an arc-length field.
    red = track(
        [
            (0, 28, 77, -64, 0.01, -0.1),
            (5, 29, 82, -65, 0.17, -0.12),
            (10, 14, 96, -46, 0.57, 0.13),
            (15, 24, 48, -21, -0.34, -0.71),
            (18, 11, 5, 1, -0.78, 0),
            (21, -6, 14, 23, -0.43, 0.09),
            (24, -7, 29, 31, 0.18, 0.45),
            (27, -16, 32, 9, 0.5, 0.18),
            (32, -32, 40, -21, 0.87, 0.4),
            (39, -29, 48, -14, 1.34, 0.18),
            (42, -7, 54, -11, 1.58, 0.1),
            (46, -31, 47, -9, 1.13, 0.16),
            (49, -23, 53, 2, 1.41, -0.17),
            (51, -6, 39, 6, 1.6, -0.15),
            (54, -11, 27, 5, 1.26, -0.51),
            (57, -9, 2, 10, 1.34, 0.02),
            (60, -21, 32, 1, 1.19, 0.48),
            (63, -29, 50, -15, 1.42, 0.09),
            (65, -25, 54, -17, 1.44, 0.07),
            (67.6, -27, 53, -19, 1.56, 0.05),
            (69, -41, 40, -32, 0.73, 0.16),
            (72, -19, 51, -9, 1.27, 0.13),
            (76, 20, 68, -14, 2.42, 0.74),
            (81, 3, 114, -45, 4.31, 0.95),
            (86, -19, 174, -51, 5.4, 1.08),
            (90, 0, 222, -52, 6.1, 1.25),
        ]
    )
    white = track(
        [
            (0, 30, 152, -58, -0.51, -0.8),
            (29, 30, 152, -58, -0.51, -0.8),
            (31, 21, 112, -39, -1.09, -0.54),
            (36, 26, 59, -24, -1.35, -0.18),
            (39, 34, 59, -11, -1.48, -0.13),
            (42, 7, 55, -11, -1.56, -0.12),
            (46, 24, 56, 9, -1.72, -0.27),
            (49, 17, 40, 7, -1.86, 0.12),
            (51, 6, 40, 6, -1.6, -0.29),
            (54, 11, 21, 5, -1.71, -0.32),
            (57, 9, 1, 10, -1.34, 0.12),
            (60, 21, 29, 2, -1.28, 0.51),
            (63, 30, 53, -15, -1.47, -0.12),
            (65, 27, 55, -18, -1.49, -0.08),
            (67.6, 28, 55, -19, -1.42, -0.04),
            (69, 40, 45, -23, -0.94, 0.22),
            (72, 21, 54, -21, -1.31, 0.02),
            (76, -19, 77, -26, -2.6, 0.54),
            (81, 9, 124, -48, -4.63, 0.91),
            (86, 22, 182, -40, -5.54, 1.11),
            (90, 1, 222, -52, -6.1, 1.25),
        ]
    )
    for name, path, sign, length in [("red", red, 1, 172), ("white", white, -1, 150)]:
        scale = length / 172
        frames, count = 1351, 48
        s = np.linspace(0, length, count)
        arc = (s[1:] + s[:-1]) / 2
        with (ROOT / "meshes" / ("dragon_anim_" + name + ".canm")).open("wb") as out:
            out.write(struct.pack("<4s3I4f", b"CANM", 1, frames, count, 15, length, 3.4, scale))
            samples = []
            for t in np.linspace(0, 90, frames):
                x, y, z, yaw, pitch = path(t)
                pos = A([x, y, z])
                rot = Rotation.from_euler("YXZ", [yaw, -pitch, 0.13 * sin(t * 1.7) * sign])
                vis = (ramp(28.9, 30.9, t) if sign < 0 else 1.0) * (1 - ramp(84, 87, t))
                emerge = (1 - ramp(5, 16, t)) if sign > 0 else 0
                spiral = ramp(68, 77, t)
                bend = 1 - np.exp(-arc / 17)
                a = yaw + sign * bend * (
                    1.68 * np.sin(arc / 15.6 - 1.15 * t) + 0.28 * np.sin(arc / 7.4 - 0.95 * t)
                )
                # Keep the two tails above open water and let them spread behind the heads.
                b = pitch + bend * (0.72 * np.sin(arc / 17 - 1.28 * t + sign) - pitch - 0.33 + 0.83 * spiral)
                a = a * (1 - spiral) + (yaw + arc / 18 * sign) * spiral
                tangent = np.stack([np.cos(b) * np.sin(a), np.sin(b), np.cos(b) * np.cos(a)], 1)
                # Paired serpentine coils fill open air over the lake, clearing the flanking ridges.
                if emerge:
                    angle = yaw + arc / 18.6
                    coil = np.stack(
                        [np.sin(angle) * 0.91, angle * 0 + 0.41, np.cos(angle) * 0.91],
                        1,
                    )
                    tangent = unit(tangent * (1 - emerge) + coil * emerge)
                duel = ramp(27, 36, t) * (1 - ramp(77, 82, t))
                if duel:
                    a = yaw - sign * arc / (14.8 + 1.4 * sin(0.7 * t))
                    b = -0.285 + 0.043 * sin(0.83 * t + sign) + 0.126 * np.sin(0.103 * arc - 1.4 * t)
                    b -= 0.23 * ramp(0, 38, 45 - y)
                    b = (1 - ramp(73, 79, t)) * b + 0.52 * ramp(73, 79, t)
                    b = b * bend + pitch * (1 - bend)
                    curl = np.stack([np.cos(b) * np.sin(a), np.sin(b), np.cos(b) * np.cos(a)], 1)
                    tangent = unit(tangent * (1 - duel) + curl * duel)
                samples.append((t, pos, rot, vis, tangent))

            # Low-pass the changing arc directions before integration so turns cannot snap
            # the tail between adjacent frames. Normalising after filtering preserves length.
            directions = unit(gaussian_filter1d(A([row[4] for row in samples]), 2.75, axis=0))
            for (t, pos, rot, vis, _), tangent in zip(samples, directions):
                spine = pos - np.vstack([np.zeros(3), tangent.cumsum(0)]) * (length / (count - 1))
                direction = -unit(np.gradient(spine, axis=0))
                right = unit(np.cross([0, 1, 0], direction))
                normal = unit(np.cross(direction, right))
                radius = (
                    scale
                    * (2.21 + 0.62 * np.exp(-(((s - 16) / 14) ** 2)))
                    * (1 - 0.99 * ramp(31, length, s) ** 1.33)
                    * vis
                )

                def accent(a, b, t=t):
                    return ramp(a - 0.43, a, t) * (1 - ramp(b, b + 0.52, t))

                fire = (accent(24, 26.6) + accent(46.5, 48.4) if sign > 0 else accent(39, 41)) + accent(
                    63, 67.45
                )
                roar = max(accent(41.5, 42.1), accent(50.38, 51.2), fire)
                charge = max(accent(21.4, 24.3) if sign > 0 else accent(37, 39), accent(60, 63.5))
                jaw = 0.051 + 0.031 * sin(2 * t) + 0.83 * roar
                mouth = pos + rot.apply([0, (-1.02 - 1.21 * jaw) * scale, 7.55 * scale])
                blink = math.exp(-((math.sin(1.03 * t + sign) / 0.09) ** 2))
                state = [
                    *pos,
                    *rot.as_quat(),
                    vis,
                    *mouth,
                    jaw,
                    roar,
                    charge,
                    fire,
                    0.32 * charge + 0.54 * fire,
                    blink,
                    fire,
                    vis,
                    float(np.linalg.norm(path(t, 1)[:3])),
                ]
                for k in (5, 5, 21, 21):
                    q = Rotation.from_matrix(np.stack([right[k], normal[k], direction[k]], 1))
                    state.extend([*spine[k], *q.as_quat(), scale * vis])
                out.write(struct.pack("<52f", *state))
                knot = np.empty(count, dtype=[("p", "<f4", 3), ("n", "i1", 3), ("r", "u1")])
                knot["p"], knot["n"], knot["r"] = (
                    spine,
                    np.rint(normal * 127),
                    np.maximum(1, np.rint(radius * 255 / 5.5)),
                )
                out.write(knot.tobytes())
    times = np.linspace(0, 90, 361)
    pearl = track(
        [
            (0, 0, 54, -18),
            (67.5, 0, 54, -18),
            (70, -5, 43, 4),
            (72, 0, 55, 1),
            (77, 6, 88, -25),
            (84, 0, 162, -46),
            (90, 0, 200, -51),
        ]
    )
    cam = track(
        [
            (0, -9, 44, 58),
            (12, 3, 62, 32),
            (23, 9, 26, 52),
            (39, 6, 31, 66),
            (57, -6, 18, 57),
            (64, 3, 41, 69),
            (77, 3, 30, 80),
            (90, -9, 44, 58),
        ]
    )
    aim = track(
        [
            (0, 0, 70, -49),
            (18, 2, 9, 0),
            (27, -16, 41, 5),
            (40, 0, 54, -12),
            (57, 0, 4, 10),
            (67, 1, 54, -20),
            (85, 0, 120, -21),
            (90, 0, 70, -49),
        ]
    )
    rails = {
        "dt": 0.25,
        "rift": [30, 145, -58],
        "clash1": [0, 54, -11],
        "boltHit": [-15, 47, 1],
        "clash2": [0, 39, 6],
        "splash": [0, 0, 10],
        "exitR": [-19, 174, -51],
        "exitW": [22, 182, -40],
    }
    for name, curve in [("cam", cam), ("look", aim), ("pearl", pearl)]:
        rails[name] = curve(times).round(4).ravel().tolist()
    (ROOT / "meshes/dragon_rails.json").write_text(json.dumps(rails, separators=(",", ":")) + "\n")


def textures():
    rng = np.random.default_rng(9173)

    def image(name, pixels):
        if pixels.ndim == 2:
            pixels = np.repeat(pixels[..., None], 3, axis=2)
        path = "sky" if name.startswith("sky_") else "textures"
        data = Image.fromarray(np.clip(pixels, 0, 255).astype("u1"))
        # Filter material channels separately. Preserve the high-frequency colour and normal maps.
        if name.startswith("dragon_") and name.endswith(("_metallic", "_roughness", "_emissive")):
            data = data.resize((data.width // 2, data.height // 2), Image.Resampling.BOX)
        data.save(ROOT / path / (name + ".png"), compress_level=3)

    def coords(size, aspect=1):
        v, u = np.indices((size, size * aspect), dtype="f")
        return u / (size * aspect), v / size

    def noise(size, ny, nx, aspect=1):
        cloud = np.zeros((size, size * aspect), dtype="f")
        for i in range(6):
            x, y = nx << i, ny << i
            tile = rng.normal(size=(y, x)).astype("f")
            padded = Image.fromarray(np.pad(tile, 2, mode="wrap"))
            cloud += np.asarray(
                padded.resize(
                    (size * aspect, size),
                    Image.Resampling.BICUBIC,
                    box=(2, 2, x + 2, y + 2),
                )
            ) * (0.54**i)
        return cloud

    def normal(name, h, strength):
        n = unit(
            np.stack(
                [
                    (np.roll(h, 1, 1) - np.roll(h, -1, 1)) * strength,
                    (np.roll(h, 1, 0) - np.roll(h, -1, 0)) * strength,
                    np.ones_like(h),
                ],
                2,
            )
        )
        image(name + "_normal", 128 + 127 * n)

    for part, size, nx, ny in [
        ("head", 1536, 38, 36),
        ("jaw", 768, 30, 26),
        ("body", 1536, 14, 24),
        ("leg", 512, 13, 12),
    ]:
        u, v = coords(size)
        x, y = (v if part != "body" else u) * nx, (u if part != "body" else v) * ny
        fleck = noise(size, 29, 33)

        # The first visible rim among two interlocking rows of staggered scales.
        def shields(offset, x=x, y=y, fleck=fleck):
            delta = ((y + 0.5 * offset) % 1 - 0.5) * 2
            edge = 1.74 * (1 - np.sqrt(np.clip(1 - delta * delta, 0, 1)))
            return (x + offset - edge + 0.014 * fleck) % 2, delta

        left, a = shields(0)
        right, b = shields(1)
        distance = np.minimum(left, right)
        side = np.where(left < right, a, b)
        rim = np.exp(-(((distance - 0.103) / 0.044) ** 2))
        seam = np.exp(-(((distance - 0.008) / 0.061) ** 2))
        facet = 0.73 + 0.22 * np.exp(-distance) - 0.37 * side**2 + 0.092 * fleck + 0.04 * np.cos(15 * side)
        normal(
            "dragon_" + part,
            0.58 * facet - 0.23 * distance + 0.074 * rim - 0.12 * seam,
            1.64,
        )
        image("dragon_" + part + "_roughness", 103 + fleck * 8 - 52 * rim + 16 * seam)
        image("dragon_" + part + "_metallic", 34 + 83 * rim + fleck * 6)
        for name, c, gold in [
            ("red", [211, 42, 24], [241, 149, 55]),
            ("white", [140, 163, 196], [143, 223, 255]),
        ]:
            lum = (facet - 0.37 * seam)[..., None]
            image(
                "dragon_" + name + "_" + part + "_albedo",
                lum * c + (0.72 * rim)[..., None] * gold,
            )
            image(
                "dragon_" + name + "_" + part + "_emissive",
                (0.056 + 0.46 * rim)[..., None] * gold,
            )

    u, v = coords(512)
    grain = noise(512, 7, 54)
    fine = noise(512, 13, 69)
    normal("dragon_antler", grain, 0.66)
    for name, gold, iris in [
        ("red", [244, 147, 34], [255, 175, 32]),
        ("white", [164, 217, 237], [55, 206, 255]),
    ]:
        image(
            "dragon_antler_" + name + "_albedo",
            (0.87 + 0.21 * v + 0.1 * grain + 0.03 * np.sin(v * 151))[..., None] * gold,
        )
        x, y = np.sin((u - 0.5) * tau) * np.cos((v - 0.5) * pi), np.sin((v - 0.5) * pi)
        r = np.hypot(x, y)
        dark = np.exp(-(((x / 0.148) ** 2 + (y / 0.53) ** 2) ** 2))
        glow = (
            0.82
            + 0.23 * np.cos(np.arctan2(y, x) * 38)
            + 0.13 * grain
            + 0.6 * np.exp(-(((r - 0.61) / 0.044) ** 2))
        )
        buf = (glow * (1 - dark) * (1 - ramp(0.63, 0.79, r)))[..., None] * iris + [
            19,
            11,
            8,
        ]
        image(
            "dragon_eye_" + name,
            buf + np.exp(-((x + 0.22) ** 2 + (y - 0.22) ** 2) / 0.005)[..., None] * 250,
        )
        for what in ("mane", "frill"):
            tint = (
                (0.72 + 0.2 * grain + 0.07 * fine + 0.33 * v)
                if what == "mane"
                else 0.46 + 0.29 * v + 0.14 * grain
            )
            lock = (u - 0.5 + 0.044 * np.sin(6 * v) + 0.008 * fine) * 2
            mask = ramp(-0.12, 0.12, 0.96 - np.abs(lock) - 0.84 * v**2.04 + 0.033 * grain) * (
                1 - ramp(0.91, 1, v)
            )
            image(
                "dragon_" + what + "_" + name,
                np.dstack([tint[..., None] * gold, mask * 255]),
            )

    leaf = Image.new("RGBA", (128, 128))
    pen = ImageDraw.Draw(leaf)
    pen.polygon(
        [
            (
                64 + sin(i * pi / 7) * (60 if i % 2 else 24),
                64 + cos(i * pi / 7) * (60 if i % 2 else 24),
            )
            for i in range(14)
        ],
        fill=(239, 96, 27),
    )
    for i in range(1, 14, 2):
        pen.line(
            (64, 64, 64 + 55 * sin(i * pi / 7), 64 + 55 * cos(i * pi / 7)),
            fill=(255, 183, 47),
            width=2,
        )
    image("flora_leaf_single", np.asarray(leaf))
    for species, palette in [
        ("maple_crimson", (205, 57, 19)),
        ("maple_gold", (251, 167, 35)),
        ("pine", (69, 101, 72)),
    ]:
        tree = Image.new("RGBA", (512, 512))
        pen = ImageDraw.Draw(tree)
        for _ in range(195):
            a, r = rng.uniform(0, tau), np.sqrt(rng.random())
            x, y = 256 + 201 * r * sin(a), 254 + 190 * r * cos(a)
            col = tuple(
                np.clip(A(palette) * rng.uniform(0.54, 1.36) + rng.normal(0, 9, 3), 0, 255).astype(int)
            )
            if species == "pine":
                pen.line((x, y, x + 49 * sin(a), y + 30 * cos(a) + 16), fill=col, width=9)
            else:
                pen.polygon(
                    [
                        (
                            x + sin(a + i * pi / 7) * (24 if i % 2 else 8),
                            y + cos(a + i * pi / 7) * (27 if i % 2 else 8),
                        )
                        for i in range(14)
                    ],
                    fill=col,
                )
        image("flora_" + species, np.asarray(tree))
    for name, col in [
        ("flora_bark", [92, 62, 44]),
        ("arch_crimson", [173, 40, 20]),
        ("arch_jade", [29, 99, 112]),
        ("arch_stone", [128, 126, 122]),
        ("arch_roof", [53, 84, 93]),
        ("arch_lantern", [213, 74, 27]),
        ("arch_cloth", [188, 44, 18]),
    ]:
        extra = np.zeros_like(u)
        if name == "arch_roof":
            extra = 0.14 * np.sin(u * tau * 12) + 0.12 * ((v * 6) % 1)
        if name in ("arch_lantern", "arch_cloth"):
            extra = 0.52 * (np.sin(39 * v) > 0.86) + 0.09 * np.cos(126 * u)
        image(name + "_albedo", (1 + 0.11 * grain + 0.07 * fine + extra)[..., None] * col)
    image("arch_paper_emissive", (1 + 0.072 * fine)[..., None] * [219, 139, 55])
    normal("arch_roof", np.sin(u * tau * 12) + grain * 0.3, 1.36)
    normal("arch_wood", grain, 0.45)
    normal("flora_bark", grain, 0.8)
    image(
        "waterfall_foam",
        np.dstack(
            [
                (1 + 0.22 * grain)[..., None] * [155, 196, 221],
                ramp(0.0, 0.19, np.minimum(u, 1 - u)) * 190,
            ]
        ),
    )
    normal("water", noise(512, 52, 22), 0.85)
    stamp = Image.new("RGB", (768, 256), (38, 22, 15))
    pen = ImageDraw.Draw(stamp)
    for d in (12, 24):
        pen.rectangle((d, d, 767 - d, 255 - d), outline=(247, 177, 68), width=4)
    for center in (202, 384, 566):
        for j in range(4):
            p = np.linspace(0, 1, 48)
            a = p * 3.41 + j * pi * 0.5
            pen.line(
                list(zip(center + 82 * p * np.sin(a), 128 + 82 * p * np.cos(a))),
                fill=(248, 173, 69),
                width=10,
            )
    image("arch_plaque", np.asarray(stamp))

    u, v = coords(1024)
    vein = noise(1024, 4, 24)
    chips = noise(1024, 27, 16)
    vein = 0.48 * vein + 0.73 * vein.T + 0.25 * chips.T
    fault = v + 0.018 * vein + 0.035 * np.sin(tau * (u + v))
    strata = np.sin(fault * tau * 7) + 0.47 * np.sin(tau * (fault * 16 + u * 2))
    damp = ramp(0.52, 1.66, vein + 0.32 * chips)
    lichen = ramp(0.41, 1.27, -vein + 0.53 * chips - 0.21 * strata)
    h = 0.54 * vein + 0.32 * chips + 0.19 * strata
    shadow = np.exp(-np.abs(h - 0.21) * 19)
    base = (1 + 0.17 * h - 0.29 * damp - 0.26 * shadow)[..., None] * [139, 131, 117]
    image(
        "rock_albedo",
        base + lichen[..., None] * [-26, 4, -29] + damp[..., None] * [-15, -8, 1],
    )
    normal("rock", h - 0.115 * shadow, 1.26)
    image("rock_roughness", 219 - 47 * damp + 7 * chips + 13 * lichen)
    u, v = coords(1536, 2)
    vapor = noise(1536, 15, 19, 2) + 0.24 * noise(1536, 69, 36, 2)
    vapor += 0.44 * noise(1536, 6, 10, 2) + 0.15 * noise(1536, 147, 198, 2)
    bank = ramp(-0.25, 0.24, vapor + 0.53 * np.cos(v * 48))
    sky = ramp(0.485, 0.68, v)
    sun = np.hypot((u - 0.431) * 2, v - 0.565)
    for name, horizon, zenith, high, ray in [
        ("dusk", [247, 175, 103], [48, 89, 165], [223, 181, 142], [255, 179, 97]),
        ("storm", [140, 165, 198], [22, 35, 74], [78, 85, 109], [73, 116, 169]),
    ]:
        base = (1 - sky)[..., None] * horizon + sky[..., None] * zenith
        cover = bank[..., None]
        cloud = (0.93 + 0.12 * vapor)[..., None] * high + (np.exp(-np.abs(vapor) * 2.1))[..., None] * [
            51,
            55,
            56,
        ]
        buf = base * (1 - cover) + cloud * cover + np.exp(-sun * 21)[..., None] * ray
        if name == "dusk":
            buf += (1 - ramp(0.011, 0.013, sun))[..., None] * [238, 227, 205]
        image("sky_" + name, buf)


def music():
    # 80 bpm. A five-note rising answer to a descending three-note call.
    rng = np.random.default_rng(3214)
    sr = 32000

    def render(name, data):
        signal = np.tanh(data)
        with wave.open(str(ROOT / "audio" / (name + ".wav")), "wb") as f:
            f.setparams((signal.shape[1], 2, sr, 0, "NONE", ""))
            f.writeframes((signal * (29500 / np.max(np.abs(signal)))).astype("<i2").tobytes())

    def strike(f, d):
        t = np.arange(int(sr * d)) / sr
        return sum(
            np.sin(t * tau * f * r) * np.exp(-t * (1 + r * 0.36)) / r for r in (1, 2.009, 3.012, 4.53, 6.21)
        ) * ramp(0, 0.004, t)

    buf = np.zeros((sr * 90, 2))

    def note(start, sound, level, pan=0.5):
        start = int(start * sr)
        buf[start : start + len(sound)] += sound[: len(buf) - start, None] * A([1 - pan, pan]) * level

    degrees = [0, 2, 4, 7, 9]

    def pitch(n):
        return 146.832 * 2 ** (n // 5 + degrees[n % 5] / 12)

    for bar in range(30):
        t0 = 3 * bar
        root = [0, -2, -3, -1, 0, 2, -3, -1][bar % 8]
        density = 1 if bar < 5 or bar >= 26 else 2 if bar < 13 else 4
        t = np.arange(int(sr * 5.5)) / sr
        for n in [root - 5, root - 2]:
            f = pitch(n)
            pad = np.sin(tau * t * f + 0.18 * np.sin(31 * t)) + 0.41 * np.sin(tau * t * 2.004 * f)
            note(t0, pad * ramp(0, 0.47, t) * (1 - ramp(2.75, 5.5, t)), 0.102)
        for j in range(density * 2):
            n = [5, 3, 2, 0, 2, 3, 5, 7][j] + root
            note(
                t0 + 3 * j / (density * 2),
                strike(pitch(n), 2.35),
                0.21,
                0.26 if j % 2 else 0.74,
            )
        if 4 <= bar < 26:
            d = np.arange(sr) / sr
            for j in range(density):
                drum = np.exp(-6 * d) * np.sin(2 * pi * (52 * d - 2.68 * np.exp(-d * 36)))
                note(t0 + j * 3 / density, drum, 0.62 if not j else 0.29)
        if bar % 2 == 0:
            for j, n in enumerate([9, 8, 6, 8, 10]):
                q = np.arange(sr) / sr
                tone = np.sin(tau * pitch(n + root) * q + 0.39 * np.sin(32 * q) - 0.31 * np.cos(q * 111))
                note(
                    t0 + j * 0.75,
                    tone * ramp(0, 0.13, q) * (1 - ramp(0.33, 1, q)),
                    0.137,
                    0.41,
                )
    gong = strike(193.6, 3.2) + strike(137, 3.2) * 0.59
    for onset in (0, 9, 24, 30, 42, 51, 57, 59.25, 63, 66.75, 67.5, 84):
        note(onset, gong, 0.42)
    for i, (dt, amp) in enumerate(((0.184, 0.18), (0.369, 0.11), (0.671, 0.08))):
        d = int(dt * sr)
        buf[d:] += buf[:-d, ::-1] * amp
    buf[-sr * 4 :] *= np.linspace(1, 0, 4 * sr)[:, None]
    render("crimson_score", buf)
    render("gong_chime", gong[: 2 * sr, None])
    for name, base in [("red", 59), ("white", 92)]:
        t = np.arange(int(1.85 * sr)) / sr
        phase = (tau / sr) * np.cumsum(base * (1 + 0.68 * np.sin(pi * t / 1.85) + 0.11 * np.sin(94 * t)))
        growl = sum(np.sin(i * phase) / i**0.74 for i in range(1, 18))
        hiss = sosfilt(
            butter(3, [170, base * 29], fs=sr, btype="bandpass", output="sos"),
            rng.normal(size=len(t)),
        )
        roar = (
            (0.6 * growl + hiss) * (1 + 0.24 * np.sin(t * 136)) * ramp(0, 0.15, t) * (1 - ramp(0.55, 1.85, t))
        )
        render("roar_" + name, roar[:, None])


def verify(generated, checked_in, apk):
    """Require a clean rebuild and, optionally, an exact archive match."""

    def inventory(base):
        return {
            p.relative_to(base).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in base.rglob("*")
            if p.is_file()
        }

    def compare(a, b):
        errors = [p for p in sorted(a.keys() | b.keys()) if a.get(p) != b.get(p)]
        if errors:
            raise SystemExit("Asset mismatch: " + ", ".join(errors))

    actual = inventory(checked_in)
    cache = "textures/wonder.ctex"  # Checked pixel-by-pixel by WonderPackTest.
    reference = inventory(generated)
    reference[cache] = actual[cache]
    compare(actual, reference)
    print(f"{len(actual) - 1} generated files match. Run WonderPackTest separately.")
    if apk:
        with ZipFile(apk) as z:
            profiles = {"assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"}
            paths = [
                p
                for p in z.namelist()
                if p.startswith("assets/") and p not in profiles and not p.endswith("/")
            ]
            print("Android build profiles:", sorted(profiles.intersection(z.namelist())))
            if len(set(paths)) != len(paths):
                raise SystemExit("Duplicate APK entries")
            compare(actual, {p[7:]: hashlib.sha256(z.read(p)).hexdigest() for p in paths})
        print(f"All {len(actual)} packaged scene assets match.")


if __name__ == "__main__":
    tasks = [dragon, valley, film, textures, music]
    args = argparse.ArgumentParser()
    args.add_argument("--only", choices=[f.__name__ for f in tasks])
    args.add_argument("--out", type=Path, default=ROOT)
    args.add_argument(
        "--verify",
        action="store_true",
        help="regenerate in a clean temporary directory",
    )
    args.add_argument("--apk", type=Path, help="also compare all packaged assets, requires --verify")
    options = args.parse_args()
    if (options.verify and options.only) or (options.apk and not options.verify):
        args.error("--verify checks the full set, --apk requires --verify")
    temp = tempfile.TemporaryDirectory() if options.verify else None
    ROOT = Path(temp.name) if temp else options.out
    for d in ("meshes", "sky", "textures", "audio"):
        (ROOT / d).mkdir(parents=True, exist_ok=True)
    for task in tasks:
        if options.only is None or task.__name__ == options.only:
            print(task.__name__, flush=True)
            task()
    if temp:
        verify(ROOT, options.out, options.apk)
        temp.cleanup()

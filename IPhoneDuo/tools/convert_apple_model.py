#!/usr/bin/env -S uv run python3
# /// script
# requires-python = ">=3.11"
# dependencies = ["usd-core==26.11", "numpy", "Pillow"]
# ///
"""Convert Apple's public AR geometry into compact, articulated Spatial SDK mesh buffers."""

import argparse
from collections import defaultdict
from io import BytesIO
import json
from pathlib import Path
import zipfile

import numpy as np
from PIL import Image
from pxr import Gf, Usd, UsdGeom, UsdShade

# IDs are prim/material names in the SHA-pinned source documented in AGENTS.md.
MATERIALS = {
    'pOHYMArkYgGMSvE': 'titanium', 'TJvImvzeubEEDzE': 'titanium',
    'kUUqfCXsMaJHyje': 'titanium', 'isnmyjbXNQZlHGY': 'spine',
    'eNDiNFhhBNyrPgP': 'ceramic', 'yakTRrHfzYtGymu': 'ceramic',
    'DHVeopyQCCjAHKQ': 'cover', 'AfMuGuGyrRdWvGa': 'seal',
    'UBwioVSWewZpuRX': 'inner', 'bVtHVUZGvQeXwdh': 'outer',
    'VnRXIqfJGJZbeXY': 'lens', 'ZdlykFGlVXrMgnF': 'lens_inner',
    'KZyHFwBbAcpggBF': 'lens_rim', 'qmxrEFfOvJSYhQO': 'sensor',
    'uJFPWgDhmWStPgF': 'sensor', 'qsaDpVIHURYREdD': 'flash',
    'qMQBeWGUCGfErnO': 'flash', 'nyGbnltkiVgOVaK': 'flash',
    'djGRseSgLsvgsjU': 'logo', 'bnbUHmVcBNyhFgl': 'port',
    'oEGeLQAOjZgdIFG': 'port', 'MyBIzTBvbXlVjff': 'button',
}
# AR viewer helpers, duplicate underlying layers, and invisible glass planes.
OMIT = {
    'lJPfQMFXvvcmdtA', 'tLtsGCMtMAZfCYN',
    'UPeNpLgJbcWzHun', 'MnPSgwdtGmrkVcg',
    'msUTSJTbdlDoNLs', 'vTcSkzvfyxWyWLx', 'VNIQJMrwFmXgrBf', 'tkSBzAjLTdhANqx',
}
FLEX = {'JnJdTkxbQgUtLwU', 'xdyyaajWsatVNxN', 'UXtsBZYlaUvHoEh'}
SPINE = 'MvKPXGSdYDVvSpk'

# Enforce published width/height. The AR mesh includes button and camera protrusions.
X_SCALE = 0.1646 / (2 * 8.245)
Y_SCALE = 0.1178 / 11.795
Z_SCALE = 0.0052 / 0.55
PIVOT_Z = 0.00294
BEND_HALF_WIDTH = 0.0055


def clip(poly, plane, sign):
    """Clip along the fold axis and interpolate normals and UVs at seam vertices."""
    if not poly:
        return []
    result = []
    a = poly[-1]
    for b in poly:
        inside_a = (a[0] - plane) * sign >= 0
        inside_b = (b[0] - plane) * sign >= 0
        if inside_a != inside_b:
            result.append(a + (b - a) * ((plane - a[0]) / (b[0] - a[0])))
        if inside_b:
            result.append(b)
        a = b
    return result


def uv_set(prim, name):
    uv = UsdGeom.PrimvarsAPI(prim).GetPrimvar(name)
    return (uv.ComputeFlattened(), uv.GetInterpolation()) if uv else (None, '')


def sample(values, interpolation, corner, point, face, fallback):
    if values is None or len(values) == 0:
        return fallback
    index = {'vertex': point, 'varying': point, 'faceVarying': corner, 'uniform': face}.get(interpolation, 0)
    return values[index]


def add_mesh(groups, prim, transform, material, spine):
    name = prim.GetName()
    mesh = UsdGeom.Mesh(prim)
    points = np.array([transform.Transform(Gf.Vec3d(p)) for p in mesh.GetPointsAttr().Get()])
    points[:, 1] -= 11.795 / 2
    if name == 'tYVfzVmYBKhfUhm':
        # Place the emblem on the exposed back glass rather than its buried duplicate.
        points[:, 2] -= 0.001
        material = 'logo'
    # Keep the dimensional drawing's 3.64 mm plateau and 5.72 mm lens rise
    # independently of the nominal housing-thickness correction.
    camera_depth = np.minimum(points[:, 2] + 0.275, 0)
    points *= (X_SCALE, Y_SCALE, Z_SCALE)
    if not spine:
        points[:, 2] += camera_depth * (.01 - Z_SCALE)
    if name == 'XziVXUmXQoAudpp':
        material = 'island'
        points[:, 2] -= 0.000025
    normal_matrix = transform.GetInverse().GetTranspose()
    if spine:
        points[:, 0], points[:, 2] = -points[:, 2].copy(), points[:, 0].copy() + 4.108 * X_SCALE + PIVOT_Z
    fvi = mesh.GetFaceVertexIndicesAttr().Get()
    normals = mesh.GetNormalsAttr().Get()
    normal_mode = mesh.GetNormalsInterpolation()
    screen = material in {'inner', 'outer'}
    uv0, uv_mode = uv_set(prim, 'st1' if material in {'ceramic', 'spine', 'button', 'seal'} else 'st')
    left = float(points[:, 0].mean()) < 0
    lens = material == 'lens'
    if lens:
        lens_min = points[:, :2].min(axis=0)
        lens_size = points[:, :2].max(axis=0) - lens_min
    offset = 0
    for fi, count in enumerate(mesh.GetFaceVertexCountsAttr().Get()):
        ids = [(offset + j, fvi[offset + j]) for j in range(count)]
        offset += count
        if count < 3:
            continue
        a, b, c = (points[i] for _, i in ids[:3])
        face_normal = np.cross(b - a, c - a)
        face_normal /= max(np.linalg.norm(face_normal), 1e-10)
        poly = []
        for corner, point in ids:
            p = points[point]
            normal = np.array(normal_matrix.TransformDir(Gf.Vec3d(sample(normals, normal_mode, corner, point, fi, face_normal)))) if normals else face_normal
            if spine and normals:
                normal = np.array([-normal[2], normal[1], normal[0]])
            normal /= max(np.linalg.norm(normal), 1e-10)
            uv = sample(uv0, uv_mode, corner, point, fi, (0, 0))
            if lens:
                uv = (p[:2] - lens_min) / lens_size
            if screen:
                x0, x1 = (-0.07885, 0.07885) if material == 'inner' else (-0.0796, -0.00233)
                u = (p[0] - x0) / (x1 - x0)
                if material == 'outer':
                    u = 1 - u
                uv = (u, p[1] / 0.1124 + 0.5)
                p = p.copy()
                p[2] += 0.000018 if material == 'inner' else -0.000018
            poly.append(np.array([*p, *normal, *uv]))
        if mesh.GetOrientationAttr().Get() == 'leftHanded':
            poly.reverse()
        if name not in FLEX:
            groups['spine' if spine else 'left' if left else 'right', material].append(poly)
            continue
        w = BEND_HALF_WIDTH
        groups['left', material].append(clip(poly, -w, -1))
        groups['right', material].append(clip(poly, w, 1))
        # Fine tessellation of only the bend. The remaining display stays at source resolution.
        middle = clip(clip(poly, -w, 1), w, -1)
        if len(middle) >= 3:
            low = min(p[0] for p in middle)
            high = max(p[0] for p in middle)
            for i in range(24):
                x0 = -w + 2 * w * i / 24
                x1 = -w + 2 * w * (i + 1) / 24
                if high >= x0 and low <= x1:
                    groups['bend', material].append(clip(clip(middle, x0, 1), x1, -1))


def write_parts(groups, out):
    metadata = []
    with (out / 'geometry.bin').open('wb') as f:
        for (part, material), polygons in sorted(groups.items()):
            verts, tris, lookup = [], [], {}
            for poly in polygons:
                if len(poly) < 3:
                    continue
                ids = []
                for v in poly:
                    key = tuple(np.round(v, 8))
                    if key not in lookup:
                        lookup[key] = len(verts)
                        verts.append(v)
                    ids.append(lookup[key])
                for i in range(1, len(ids) - 1):
                    tri = (ids[0], ids[i], ids[i + 1])
                    if len(set(tri)) == 3:
                        tris.extend(tri)
            if tris:
                metadata.append(dict(part=part, material=material, vertices=len(verts), indices=len(tris)))
                f.write(np.asarray(verts, dtype='>f4').tobytes())
                f.write(np.asarray(tris, dtype='>i4').tobytes())
    (out / 'geometry.json').write_text(json.dumps(metadata, indent=2) + '\n')
    print(f'{len(metadata)} batches, {sum(p["vertices"] for p in metadata)} vertices, {sum(p["indices"] for p in metadata) // 3} triangles')


def colors(stage, out):
    root = stage.GetDefaultPrim()
    variant = root.GetVariantSet('Color')
    palette = {}
    table = {'titanium': 'pOHYMArkYgGMSvE', 'ceramic': 'eNDiNFhhBNyrPgP', 'spine': 'isnmyjbXNQZlHGY'}
    for name in variant.GetVariantNames():
        variant.SetVariantSelection(name)
        palette[name] = {}
        for material, prim_name in table.items():
            material_prim = next(p for p in stage.Traverse() if p.GetName() == prim_name)
            shader = UsdShade.Material(material_prim).ComputeSurfaceSource()[0]
            color = shader.GetInput('diffuseColor').Get()
            palette[name][material] = [round(channel, 6) for channel in color]
    (out / 'palette.json').write_text(json.dumps(palette, indent=2) + '\n')


def normal_maps(source, out):
    with zipfile.ZipFile(source) as archive:
        name = next(name for name in archive.namelist() if name.endswith('/KJqLujGRCuLHVMP.png'))
        image = Image.open(BytesIO(archive.read(name))).convert('RGB')
        image.save(out / 'finish-normal.png')
    rng = np.random.default_rng(20260909)
    grain = rng.normal(0, 1, (1024, 1024))
    brush = np.zeros((1024, 1024, 3), np.uint8)
    brush[:, :, 0] = np.clip(128 + grain * 3, 0, 255)
    brush[:, :, 1] = np.clip(128 + rng.normal(0, 4, (1024, 1)) + grain, 0, 255)
    brush[:, :, 2] = 255
    Image.fromarray(brush).save(out / 'titanium-normal.png')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    stage = Usd.Stage.Open(str(args.source))
    root = stage.GetDefaultPrim()
    pose = root.GetVariantSet('Pose')
    groups = defaultdict(list)
    for variant in ('Landscape', 'Closed'):
        pose.SetVariantSelection(variant)
        xforms = UsdGeom.XformCache()
        for prim in stage.Traverse():
            if not prim.IsA(UsdGeom.Mesh) or prim.GetName() in OMIT:
                continue
            spine = prim.GetName() == SPINE
            if spine != (variant == 'Closed'):
                continue
            binding = UsdShade.MaterialBindingAPI(prim).ComputeBoundMaterial()[0]
            material = MATERIALS.get(binding.GetPath().name, 'dark')
            add_mesh(groups, prim, xforms.GetLocalToWorldTransform(prim), material, spine)
    write_parts(groups, args.output)
    colors(stage, args.output)
    normal_maps(args.source, args.output)


if __name__ == '__main__':
    main()

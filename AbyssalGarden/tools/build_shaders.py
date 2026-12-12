#!/usr/bin/env -S uv run python3
"""Generate Spatial Editor ShaderGraph project with 8 custom GLSL underwater shaders
(7 core Abyssal Garden shaders + AbyssalInteract dual-controller bioluminescent wisps/torch/sonar)
and pack them into app/src/main/assets/abyssal.bundle using the local SDK or editor."""

# Underwater optics adapted from Noniv/abyssal-garden (MIT).
# Copyright (c) 2026 Maksymilian Dendura. See app/src/main/assets/THIRD_PARTY_NOTICES.txt.
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import uuid
import zlib

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
PROJ = os.path.join(ROOT, "shader-project")
SCENES = os.path.join(PROJ, "Sources", "Scenes")
ASSETS = os.path.join(PROJ, "Sources", "Assets")
COMP = os.path.join(PROJ, ".Component")
APP_ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")

os.makedirs(SCENES, exist_ok=True)
os.makedirs(ASSETS, exist_ok=True)
os.makedirs(COMP, exist_ok=True)
os.makedirs(APP_ASSETS, exist_ok=True)

# ---------------------------------------------------------------------------
# Shared GLSL underwater optics, interactive sonar/hand helpers & tonemapping
# ---------------------------------------------------------------------------

COMMON_VERT_GLSL = r'''
// Shared Abyssal Garden vertex math & coordinate transforms
const float ABY_TAU = 6.2831853;

float sat(float x) { return clamp(x, 0.0, 1.0); }
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}
float hs(float x) { return fract(sin(x * 127.1) * 43758.5453); }

vec3 stageToGardenPos(vec3 pStage, vec4 rootPos, vec4 rootRot) {
    vec3 d = pStage - rootPos.xyz;
    return vec3(d.x * rootRot.x - d.z * rootRot.y, d.y, d.x * rootRot.y + d.z * rootRot.x);
}
vec3 stageToGardenDir(vec3 vStage, vec4 rootRot) {
    return vec3(vStage.x * rootRot.x - vStage.z * rootRot.y, vStage.y, vStage.x * rootRot.y + vStage.z * rootRot.x);
}
vec3 gardenToStageDir(vec3 vGarden, vec4 rootRot) {
    return vec3(vGarden.x * rootRot.x + vGarden.z * rootRot.y, vGarden.y, -vGarden.x * rootRot.y + vGarden.z * rootRot.x);
}
vec2 kelpSway(vec2 p, float h, float t) {
    float ph = dot(p, vec2(0.031, 0.017));
    float a = 0.024 * pow(max(h, 0.0), 1.25);
    return a * (vec2(sin(t * 0.5 + ph + h * 0.09), cos(t * 0.37 + ph * 1.3 + h * 0.07))
              + 0.35 * vec2(sin(t * 1.3 + ph * 3.0 + h * 0.3), cos(t * 1.1 + ph * 2.0 + h * 0.23)));
}

// Evaluates sonar wavefront crest (x) and radial unit direction from origin (yzw)
vec4 sonarWavePush(vec3 wp, vec4 sPos, vec4 sMeta) {
    if (sMeta.x <= 0.001) return vec4(0.0);
    vec3 dv = wp - sPos.xyz;
    float d = length(dv);
    if (d < 0.05) return vec4(0.0);
    float band = max(sMeta.y, 1.0);
    float delta = (d - sPos.w) / band;
    float crest = exp(-delta * delta) * sMeta.x;
    return vec4(crest, dv / d);
}
'''

COMMON_GLSL = COMMON_VERT_GLSL + r'''
// Shared Abyssal Garden underwater optics, caustics, interactive lighting & ACES tonemap
const vec3 SIG = vec3(0.058, 0.0235, 0.0195);
const vec3 KD  = vec3(0.056, 0.0245, 0.0170);
const vec3 WCOL = vec3(0.16, 0.58, 0.90);
const vec3 KDZ = vec3(0.034, 0.023, 0.018);
const vec3 PCOL = vec3(0.58, 0.66, 0.98);
const vec3 KDF = vec3(0.043, 0.045, 0.042);
const vec3 SUNC = vec3(1.7, 1.6, 1.45);
const vec3 SUN_DIR = vec3(0.25428, 0.94178, -0.22603); // normalize(0.27, 1.0, -0.24)

vec3 kdCol(float z) { return mix(KD, KDZ, z); }
vec3 sgCol(float z) { return mix(SIG, vec3(0.034, 0.026, 0.022), z); }

vec3 fogIn(vec3 ro, vec3 rd, float d, float z) {
    vec3 k = mix(KD, KDF, z);
    vec3 a = sgCol(z) - k * rd.y;
    vec3 safeA = mix(a, vec3(0.001), step(abs(a), vec3(0.0005)));
    vec3 I = (1.0 - exp(-safeA * d)) / safeA;
    float mu = max(dot(rd, SUN_DIR), 0.0);
    float m2 = mu * mu;
    return mix(WCOL, PCOL, z) * sgCol(z) * exp(k * min(ro.y, 0.0)) * I * (1.52 + 0.36 * m2 * m2);
}

vec3 sunE(float y, float z) {
    return SUNC * exp(kdCol(z) * (min(y, 0.0) / SUN_DIR.y)) * (0.55 + 0.45 * sat(-y / 30.0));
}

vec3 ambLight(vec3 p, vec3 n, float skyOcc, float z) {
    float up = n.y * 0.5 + 0.5;
    vec3 abyssFloor = mix(vec3(0.024, 0.092, 0.140), vec3(0.068, 0.038, 0.135), z);
    return mix(vec3(0.24, 0.64, 0.84), vec3(0.38, 0.58, 0.88), z)
         * exp(kdCol(z) * min(p.y, 0.0) * 1.12)
         * (0.36 + 0.64 * skyOcc) * (0.28 + 0.72 * up * up) * 1.45
         * (0.58 + 0.42 * sat(-p.y / 30.0))
         + abyssFloor;
}

vec3 sideLight(vec3 p, vec3 n, float openFac, float z) {
    return mix(WCOL, PCOL, z) * exp(kdCol(z) * min(p.y, 0.0)) * openFac * (1.0 - abs(n.y)) * 0.7;
}

float violetZone(vec3 wp, float camZone) {
    float localZ = ss(44.0, 26.0, length(wp.xz - vec2(6.0, 84.0)));
    return mix(camZone, localZ, 0.25);
}

vec3 applyUnderwaterFog(vec3 c, vec3 wp, vec3 camG, float skyOcc, float z) {
    vec3 v = wp - camG;
    float d = max(length(v), 0.001);
    vec3 rd = v / d;
    return c * exp(-sgCol(z) * d) * ss(230.0, 185.0, d) + fogIn(camG, rd, d, z) * (0.60 + 0.40 * skyOcc);
}

// Animated dual-phase chromatic caustics (samples 1024x1024 HDR-normalized caustics texture)
vec2 causUV(vec3 p) { return p.xz - SUN_DIR.xz * (p.y / SUN_DIR.y); }

float sampleCausScalar(sampler2D tW, vec2 uv, float t) {
    vec2 drift1 = vec2(t * 0.032, t * 0.021);
    vec2 drift2 = vec2(-t * 0.024, t * 0.029);
    float a = texture(tW, uv + drift1).r;
    float b = texture(tW, uv * 0.87 + drift2 + vec2(0.37, 0.19)).g;
    float ph = 0.5 + 0.5 * sin(t * 0.65);
    return mix(a, b, 0.45 + 0.15 * ph) * 3.4;
}

vec3 sampleCausRGB(sampler2D tW, vec3 p, float d, float t) {
    vec2 q = causUV(p);
    if (d >= 100.0) return vec3(0.33);
    if (d > 24.0) {
        float lum = sampleCausScalar(tW, q / 3.3, t);
        return vec3(mix(min(lum * lum * 2.1, 3.8), 0.33, ss(35.0, 100.0, d)));
    }
    // Chromatic separation is below a texel at mid distance. Preserve
    // both moving caustic layers with four taps instead of eight.
    if (d > 17.0) {
        float lum = sampleCausScalar(tW, q / 3.3, t);
        float low = sampleCausScalar(tW, q.yx / 6.9 + vec2(0.37), t * 0.85);
        float broad = pow(max(lum,0.0),1.85)*2.2*(.45+.75*low);
        return vec3(min(mix(broad,lum*lum*2.1,ss(19.0,24.0,d)),3.8));
    }
    vec2 o = vec2(0.0045, 0.0028) * ss(17.0, 12.0, d);
    vec3 a = vec3(
        sampleCausScalar(tW, q / 3.3 + o, t),
        sampleCausScalar(tW, q / 3.3, t),
        sampleCausScalar(tW, q / 3.3 - o, t)
    );
    float b = sampleCausScalar(tW, q.yx / 6.9 + vec2(0.37), t * 0.85);
    vec3 c = min(pow(max(a, vec3(0.0)), vec3(1.85)) * 2.2 * (0.45 + b * 0.75), vec3(3.8));
    return mix(c, vec3(0.33), ss(35.0, 100.0, d));
}

float sampleCausSimple(sampler2D tW, vec3 p, float d, float t) {
    vec2 q = causUV(p);
    if (d >= 100.0) return 0.33;
    float a = sampleCausScalar(tW, q / 4.1, t);
    float b = sampleCausScalar(tW, q.yx / 6.9 + vec2(0.37), t * 0.85);
    float c = min(pow(max(a, 0.0), 1.35) * 1.45 * (0.45 + b * 0.70), 2.5);
    return mix(c, 0.33, ss(35.0, 100.0, d));
}

// Abyssal Garden ACES Filmic + Luminance S-Curve + underwater grade
// Returns linear sRGB ready for PICO UnlitSurface (applyPostProcessToneMap=false)
vec3 abyssalTonemap(vec3 hdr, float exposure) {
    vec3 c = max(hdr, vec3(0.0)) * exposure;
    c = clamp((c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14), vec3(0.0), vec3(1.0));
    float l0 = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float l = mix(l0, l0 * l0 * (3.0 - 2.0 * l0), 0.45);
    c *= l / max(l0, 1e-4);
    c = mix(c, vec3(l), ss(0.58, 1.0, l) * 0.10);
    c = clamp(mix(vec3(l), c, 0.96) + vec3(0.005, 0.002, 0.0), vec3(0.0), vec3(1.0));
    // Filament/Spatial unlit (toneMap=false) expects linear color before display sRGB transfer
    return pow(c, vec3(1.88));
}

vec3 glintPal(float h) {
    if (h < 0.30) return vec3(1.0, 0.68, 0.12);
    if (h < 0.60) return vec3(0.15, 1.0, 0.30);
    if (h < 0.80) return vec3(0.22, 0.88, 1.0);
    return vec3(1.0, 0.32, 0.85);
}

vec3 sonarPalette(float hue, float z) {
    vec3 base = (hue < 0.25) ? vec3(0.18, 0.92, 1.00)
              : ((hue < 0.65) ? vec3(0.30, 0.98, 0.86) : vec3(0.76, 0.48, 1.00));
    return mix(base, vec3(0.82, 0.50, 1.00), z * 0.35);
}

// Physically attenuated dual-hand bioluminescent point lights + 22m soft dive torch beam
vec3 evalHandAndTorch(
    vec3 wp, vec3 N, vec3 V, vec3 alb, float gloss, float flu, float z,
    vec4 handL, vec4 handR, vec4 torchDir, float causMod
) {
    if (handL.w + handR.w + abs(torchDir.w) < 0.001) return vec3(0.0);
    vec3 acc = vec3(0.0);
    vec3 sg = sgCol(z);
    if (handL.w > 0.001) {
        vec3 toL = handL.xyz - wp;
        float d2 = dot(toL, toL);
        if (d2 < 81.0) {
            float d = max(sqrt(d2), 0.08);
            vec3 Lh = toL / d;
            float ndl = 0.22 + 0.78 * sat(dot(N, Lh));
            vec3 colL = mix(vec3(0.18, 0.90, 1.00), vec3(0.68, 0.56, 1.00), z * 0.45);
            vec3 att = exp(-sg * d) / (1.0 + 0.18 * d2) * handL.w;
            vec3 Hh = normalize(V + Lh);
            float spec = pow(sat(dot(N, Hh)), mix(12.0, 56.0, gloss)) * (0.20 + gloss * 0.75);
            acc += colL * att * (alb * ndl * (0.75 + flu * 0.95) + vec3(spec) * 0.55);
        }
    }
    if (handR.w > 0.001) {
        vec3 toR = handR.xyz - wp;
        float d2 = dot(toR, toR);
        if (d2 < 81.0) {
            float d = max(sqrt(d2), 0.08);
            vec3 Lh = toR / d;
            float ndl = 0.22 + 0.78 * sat(dot(N, Lh));
            vec3 colR = mix(vec3(0.32, 0.96, 0.88), vec3(0.76, 0.54, 1.00), z * 0.45);
            vec3 att = exp(-sg * d) / (1.0 + 0.18 * d2) * handR.w;
            vec3 Hh = normalize(V + Lh);
            float spec = pow(sat(dot(N, Hh)), mix(12.0, 56.0, gloss)) * (0.20 + gloss * 0.75);
            acc += colR * att * (alb * ndl * (0.75 + flu * 0.95) + vec3(spec) * 0.55);
        }
    }
    if (abs(torchDir.w) > 0.001) {
        vec3 origin = (torchDir.w > 0.0) ? handR.xyz : handL.xyz;
        vec3 fromOrg = wp - origin;
        float d2 = dot(fromOrg, fromOrg);
        if (d2 < 625.0 && d2 > 0.02) {
            float d = sqrt(d2);
            vec3 dirToFrag = fromOrg / d;
            float cone = ss(0.72, 0.94, dot(dirToFrag, normalize(torchDir.xyz)));
            if (cone > 0.001) {
                vec3 Lt = -dirToFrag;
                float ndl = 0.18 + 0.82 * sat(dot(N, Lt));
                vec3 att = exp(-sg * d * 0.85) / (1.0 + 0.032 * d2) * cone * abs(torchDir.w);
                vec3 tCol = mix(vec3(0.42, 0.95, 1.00), vec3(0.78, 0.64, 1.00), z * 0.35);
                vec3 Ht = normalize(V + Lt);
                float spec = pow(sat(dot(N, Ht)), mix(14.0, 64.0, gloss)) * (0.25 + gloss * 0.95);
                float shimmer = 0.82 + 0.24 * sat(causMod);
                acc += tCol * att * shimmer * (alb * ndl * (1.05 + flu * 1.15) + vec3(spec) * 0.80);
            }
        }
    }
    return acc;
}

// Evaluates 1 sonar wave crest + bioluminescent afterglow wake on world surfaces
vec3 evalOneSonarSurface(vec3 wp, vec3 alb, float relief, float flu, float z, vec4 sPos, vec4 sMeta) {
    if (sMeta.x <= 0.001) return vec3(0.0);
    float d = length(wp - sPos.xyz);
    float band = max(sMeta.y, 1.0);
    float delta = d - sPos.w;
    float crest = exp(-(delta * delta) / (band * band)) * sMeta.x;
    // Afterglow wake lingers softly behind the passing wavefront on fluorescent corals/sponges/seabed
    float behind = ss(0.5, -1.5, delta) * exp(min(delta, 0.0) / 11.0) * sMeta.x;
    vec3 sCol = sonarPalette(sMeta.z, z);
    float ridge = 0.55 + 0.90 * sat(relief);
    vec3 crestLight = sCol * crest * (0.58 * ridge + 0.38 * flu);
    vec3 wakeLight = mix(sCol, alb + vec3(0.12), 0.55) * behind * (0.14 + 0.85 * flu);
    return (crestLight + wakeLight) * exp(-sgCol(z) * min(d, 70.0) * 0.35);
}

// Evaluates combined sonar excitation factor [0..1.5] at world position wp (for jellyfish/anemones/fish)
float evalSonarExcite(vec3 wp, vec4 s0Pos, vec4 s0Meta, vec4 s1Pos, vec4 s1Meta) {
    float ex = 0.0;
    if (s0Meta.x > 0.001) {
        float d = length(wp - s0Pos.xyz);
        float delta = d - s0Pos.w;
        float band = max(s0Meta.y, 1.2);
        float crest = exp(-(delta * delta) / (band * band));
        float wake = ss(0.8, -1.2, delta) * exp(min(delta, 0.0) / 14.0) * 0.65;
        ex += (crest + wake) * s0Meta.x;
    }
    if (s1Meta.x > 0.001) {
        float d = length(wp - s1Pos.xyz);
        float delta = d - s1Pos.w;
        float band = max(s1Meta.y, 1.2);
        float crest = exp(-(delta * delta) / (band * band));
        float wake = ss(0.8, -1.2, delta) * exp(min(delta, 0.0) / 14.0) * 0.65;
        ex += (crest + wake) * s1Meta.x;
    }
    return clamp(ex, 0.0, 1.6);
}
'''

# ---------------------------------------------------------------------------
# 1. AbyssalSolid (Terrain, Rocks, Floating Stones, Whale Tail, Shipwreck, Sponges, Corals)
# ---------------------------------------------------------------------------

SOLID_VERT_GLSL = r'''
void solidVert(vec4 vcol, vec2 uv0, float uTime, out vec3 outOffset) {
    // Never use texture V as motion data. V can be flipped by a backend.
    // Only suspended rocks (material 1) carry amplitude in the excess U.
    float bobAmp = abs(vcol.r * 12.0 - 1.0) < 0.25 ? max(uv0.x-1.0,0.0) : 0.0;
    float seed = vcol.g;
    float dy = (bobAmp > 0.001) ? sin(uTime * 0.35 + seed * 40.0) * bobAmp : 0.0;
    outOffset = vec3(0.0, dy, 0.0);
}
'''

SOLID_FRAG_GLSL = COMMON_GLSL + r'''
struct TriSample { float h; float c; vec3 n; };

TriSample triDetail(sampler2D tD, vec3 p, vec3 n, float s) {
    vec3 w = n * n;
    w *= w;
    w /= max(w.x + w.y + w.z, 1e-4);
    if (w.y > 0.965) {
        vec4 bed = texture(tD, p.xz * s);
        TriSample flatBed;
        flatBed.h = bed.b;
        flatBed.c = bed.a;
        flatBed.n = vec3(bed.r * 2.0 - 1.0, 0.0, bed.g * 2.0 - 1.0);
        return flatBed;
    }
    // Steep cliffs and near-axis faces need just their dominant lobes.
    // Renormalise before filtering so no projection changes brightness.
    w = max(w-vec3(.012),vec3(0.0));
    w /= w.x+w.y+w.z;
    vec4 x = w.x>0.0 ? texture(tD,p.zy*s) : vec4(0.0);
    vec4 y = w.y>0.0 ? texture(tD,p.xz*s) : vec4(0.0);
    vec4 z = w.z>0.0 ? texture(tD,p.xy*s) : vec4(0.0);
    TriSample o;
    o.h = x.b * w.x + y.b * w.y + z.b * w.z;
    o.c = x.a * w.x + y.a * w.y + z.a * w.z;
    vec2 a = x.rg * 2.0 - 1.0;
    vec2 b = y.rg * 2.0 - 1.0;
    vec2 c = z.rg * 2.0 - 1.0;
    o.n = vec3(0.0, a.y, a.x) * w.x + vec3(b.x, 0.0, b.y) * w.y + vec3(c.x, c.y, 0.0) * w.z;
    return o;
}

void solidFrag(
    vec3 posW, vec3 posO, vec3 normW, vec3 normO, vec3 camW,
    float twoSide, vec4 vcol, vec2 uv0,
    float uTime, vec4 rootPos, vec4 rootRot,
    vec4 uHandPosL, vec4 uHandPosR, vec4 uTorchDir,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    sampler2D detailTex, sampler2D causTex, sampler2D groundTex,
    out vec3 outColor
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 n0 = normalize(stageToGardenDir(normW, rootRot)) * twoSide;
    int mat = int(vcol.r * 12.0 + 0.5);
    float sd = vcol.g;
    float vao = clamp(vcol.b, 0.08, 1.0);
    float skyOcc = clamp(vcol.a, 0.08, 1.0);
    float tier = rootRot.w; // 0=LOW, 1=MED, 2=HIGH

    // Whale tail (2), Shipwreck timbers (3) and Shipwreck lanterns/ropes (7) use object space
    vec3 op = (mat == 2 || mat == 3 || mat == 7) ? posO : (wp + vec3(sd * 37.0));
    vec3 on = (mat == 2 || mat == 3 || mat == 7) ? (normalize(normO) * twoSide) : n0;

    float dist = length(wp - camG);
    // The far seabed occupies a wide band at eye level. Once the detail
    // grain is subpixel, keep the relief, sediment tint and dynamic caustic
    // shadows using a single planar lobe. Within 24 m use the full stack.
    if ((mat == 0 && dist > 24.0) || (mat == 1 && dist > 38.0)) {
        vec2 plane = abs(n0.y) > 0.62 ? wp.xz : (abs(n0.x) > abs(n0.z) ? wp.zy : wp.xy);
        vec4 detail = texture(detailTex, plane*0.1 + vec2(1.85));
        vec4 species = texture(groundTex, wp.xz / 384.0 + vec2(0.5));
        float z = violetZone(wp, rootPos.w);
        vec3 alb = mix(vec3(0.095,0.128,0.115), vec3(0.245,0.235,0.201), detail.a);
        alb = mix(alb,vec3(0.20,0.06,0.18),species.r * ss(0.62,0.93,n0.y));
        alb *= 0.45 + detail.b;
        float light = sampleCausRGB(causTex, wp, dist, uTime).g;
        vec3 col = alb * (ambLight(wp, n0, skyOcc, z) * vao
             + sunE(wp.y,z) * skyOcc * sat(dot(n0,SUN_DIR)) * (0.12 + light*2.45));
        col += evalOneSonarSurface(wp,alb,detail.b,0.3,z,uSonar0Pos,uSonar0Meta);
        col += evalOneSonarSurface(wp,alb,detail.b,0.3,z,uSonar1Pos,uSonar1Meta);
        outColor = abyssalTonemap(applyUnderwaterFog(col, wp, camG, skyOcc, z), rootRot.z);
        return;
    }
    // Local coordinates follow the wreck as a rigid body. The ship has its
    // own two-tap longitudinal grain instead of the rock triplanar stack.
    if (mat == 3 || mat == 7) {
        vec3 view = normalize(camG - wp);
        float zone = violetZone(wp, rootPos.w);
        float inside = ss(5.5,4.3,abs(op.z)) * ss(0.05,-0.68,op.y);
        float ndl = sat(dot(n0,SUN_DIR));
        float gloss = sat(dot(n0,normalize(view+SUN_DIR)));
        float front = sat(dot(n0,view));
        float rim = (1.0-front)*(1.0-front);
        float cabin = ss(6.3,1.4,length(op-vec3(0.0,-2.2,-0.6))) * inside;
        vec3 sun = sunE(wp.y,zone) * ndl * (1.0-inside*0.94);
        vec3 fill = ambLight(wp,n0,skyOcc,zone)*0.74 + vec3(0.42,0.32,0.23)*cabin;
        vec3 albedo;
        vec3 color;
        if (mat == 3) {
            bool sideBoard = sd > 0.52 && sd < 0.75;
            float axial = sd > 0.8 ? op.y : (sideBoard ? op.z : op.x);
            float lateral = sd > 0.8 ? op.x+op.z :
                (sd > 0.28 && sd < 0.46 ? atan(op.z,2.0-op.y)*4.9 : (abs(on.y)>0.7 ? op.z : op.y));
            vec4 knot = texture(detailTex,vec2(axial*.049,lateral*.33));
            float bent = lateral + .084*(knot.a-.5) + .008*sin(axial*2.5+lateral*9.0);
            vec4 fiber = texture(detailTex,vec2(axial*.085,bent*1.28));
            float grain = sat(.67*fiber.b+.35*knot.a+.070*sin(bent*129.0+knot.r*6.0+fiber.r*3.0));
            albedo = mix(vec3(.125,.051,.016),vec3(.61,.30,.095),grain);
            float contact = 1.0;
            if (skyOcc < 0.60) {
                float pitch = (op.y+3.85)/.53;
                contact = .53+.47*ss(.49,.408,abs(fract(pitch+.5)-.5));
                contact *= .57+.43*ss(0.0,.19,sideBoard ? abs(op.z+1.8) : abs(abs(op.x)-1.65));
                albedo *= .92+.17*hs(floor(pitch+.5));
            }
            float caus = dist<38.0 ? sampleCausScalar(causTex,causUV(wp)/3.3,uTime) : .58;
            color = albedo * (fill + sun*(.31+1.24*caus)) * contact * vao;
            color += vec3(.12,.20,.21)*rim*.29 + sun*pow(gloss,38.0)*.22;
            color += vec3(.42,.22,.09)*ss(-8.5,-15.5,op.x)*ss(.5,4.8,op.y);
        } else if (sd < .92) {
            // G identifies the three notes independently of position.
            // Negative signal = -(1-based note + half step for treble).
            float note = max(-uSonar0Meta.w,0.0);
            float key = sd*4.0;
            float hit = (sd>.15 ? 1.0 : 0.0) * ss(.38,.1,abs(key-floor(note)));
            float high = hit>.5 ? step(.25,fract(note)) : (abs(key-2.0)<.1 || sd<.15 ? 1.0 : 0.0);
            vec3 tint = mix(vec3(.036,.59,.84),vec3(1.0,.49,.105),high);
            if (vao < .60) {
                // Tarnished copper with a polished lip and a cool edge.
                albedo = vec3(.56,.233,.069);
                color = albedo*(vec3(.27,.19,.14)+fill+sun*.46);
                color += vec3(.86,.48,.22)*pow(gloss,42.0)*.78 + vec3(.12,.28,.27)*rim;
                color += tint * (.042 + hit*.14);
            } else if (vao < .73) {
                albedo = vec3(.025,.085,.103);
                color = albedo*fill + tint*(.102 + .108*rim + hit*.265)
                      + vec3(.46,.68,.74)*pow(gloss,58.0)*.48;
            } else {
                float lit = 1.0 - abs(step(.90,vao)-high);
                float breath = .94 + .06*sin(uTime*2.4+key);
                albedo = tint;
                color = tint * (.065 + lit*(.78*breath + hit*1.18 + .30*sat(uSonar0Meta.w)));
            }
        } else {
            bool rope = vao < .70;
            albedo = rope ? vec3(.14,.087,.042) : mix(vec3(.12,.64,.74),vec3(.91,.48,.13),ss(.88,.95,vao));
            color = albedo * (rope ? fill+sun : vec3(.46+.15*rim));
        }
        color += evalHandAndTorch(wp,n0,view,albedo,.42,.28,zone,uHandPosL,uHandPosR,uTorchDir,.55);
        color += evalOneSonarSurface(wp,albedo,.5,.28,zone,uSonar0Pos,uSonar0Meta);
        color += evalOneSonarSurface(wp,albedo,.5,.28,zone,uSonar1Pos,uSonar1Meta);
        outColor = abyssalTonemap(applyUnderwaterFog(color,wp,camG,skyOcc,zone),rootRot.z);
        return;
    }
    float ts = mat == 1 ? 1.0 : max(uv0.x, 0.5);
    TriSample A = triDetail(detailTex, op, on, 0.10 * ts);
    TriSample B = A;
    TriSample C = A;
    // The sanctuary sculpture uses two specific skin samples below.
    if (dist < 68.0) B = triDetail(detailTex, op, on, 0.43 * ts);
    if (dist < 26.0 && (mat != 2 || dist < 10.0)) C = triDetail(detailTex, op, on, 1.90 * ts);
    float nearRange = (tier > 1.5) ? 10.0 : 5.5;
    float fk = (tier > 0.5) ? (ss(nearRange, 1.4, dist) * float(mat <= 1)) : 0.0;
    TriSample F;
    F.h = 0.5; F.c = 0.5; F.n = vec3(0.0);
    if (fk > 0.01) {
        F = triDetail(detailTex, op, on, 6.70 * ts);
    }

    vec3 ca = (tier > 0.5) ? sampleCausRGB(causTex, wp, dist, uTime)
                           : vec3(sampleCausSimple(causTex, wp, dist, uTime));
    float hgt = A.h * 0.50 + B.h * 0.35 + C.h * 0.15;
    float bump = 1.65;
    float gloss = 0.12;
    float sgro = 0.0;
    vec3 alb = vec3(0.0);
    vec3 emi = vec3(0.0);
    float flu = 0.0;
    float flt = ss(0.72, 0.93, n0.y);
    vec4 gm = vec4(0.0);
    float z = violetZone(wp, rootPos.w);
    float sonarEx = evalSonarExcite(wp, uSonar0Pos, uSonar0Meta, uSonar1Pos, uSonar1Meta);
    float handNear = 0.0;
    if (uHandPosL.w > 0.01) handNear += ss(4.5, 0.6, length(wp - uHandPosL.xyz)) * sat(uHandPosL.w);
    if (uHandPosR.w > 0.01) handNear += ss(4.5, 0.6, length(wp - uHandPosR.xyz)) * sat(uHandPosR.w);

    if (mat <= 1) {
        float big = texture(detailTex, op.xz * 0.013 + vec2(op.y * 0.021)).a;
        float big2 = texture(detailTex, op.zx * 0.031 + vec2(op.y * 0.043 + 0.37)).a;
        float st = op.y * 0.55 + A.h * 1.6 + big * 5.0 + big2 * 3.0;
        float bed = hs(floor(st));
        float sf = fract(st);
        alb = mix(vec3(0.11, 0.12, 0.13), vec3(0.33, 0.30, 0.25), sat(A.c * 1.5 - 0.25));
        alb = mix(alb, mix(vec3(0.26, 0.19, 0.10), vec3(0.20, 0.22, 0.14), bed), ss(0.42, 0.66, big) * 0.70);
        alb *= mix(0.72, 1.15, bed) * (1.0 - 0.45 * ss(0.12, 0.0, sf) * (1.0 - abs(on.y)));
        float enc = ss(0.46, 0.60, big2 * 0.6 + B.c * 0.5) * ss(0.30, 0.60, hgt);
        alb = mix(alb, mix(vec3(0.34, 0.07, 0.10), vec3(0.40, 0.25, 0.07), ss(0.45, 0.60, A.c)) * (0.5 + 0.8 * B.h), enc * 0.75);
        alb = mix(alb, vec3(0.50, 0.50, 0.46) * (0.5 + 0.7 * C.h), ss(0.60, 0.70, B.c * 0.6 + C.c * 0.5) * 0.5);
        float alg = ss(-0.1, 0.6, n0.y) * ss(0.30, 0.52, B.c * 0.55 + big * 0.5);
        alb = mix(alb, vec3(0.035, 0.14, 0.07), alg * 0.8);
        alb *= (0.24 + 1.28 * hgt) * mix(1.0, 0.64 + 0.74 * F.h, fk);
        sgro = -ss(0.14, 0.0, sf) * (1.0 - abs(on.y)) * 1.2;
        if (mat == 0) {
            gm = texture(groundTex, clamp(wp.xz / 384.0 + vec2(0.5), vec2(0.001), vec2(0.999)));
            alb = mix(alb, vec3(0.14, 0.16, 0.15) * (0.55 + 0.6 * B.h), flt * gm.a * 0.7);
            float mg = flt * sat(gm.r * 1.5 - 0.45 + (B.c - 0.5) * 1.6) * ss(0.35, 0.60, A.h) * ss(-34.0, -40.0, wp.y);
            alb = mix(alb, vec3(0.24, 0.03, 0.15) * (0.4 + 0.9 * B.h), mg * 0.82);
            flu = mg * 0.40;
            alb = mix(alb, alb * vec3(0.85, 0.80, 1.42) + vec3(0.015, 0.0, 0.05), gm.b * 0.8);
        }
        // Pandora-style Bioluminescent Reef Mycelium Veins (0 extra texture fetches; responds to hands & sonar!)
        float veinBase = ss(0.095, 0.0, abs(B.h - 0.48)) * ss(0.45, 0.76, A.c) * ss(0.16, 0.72, vao);
        float veinFine = (tier > 1.5) ? (ss(0.075, 0.0, abs(C.h - 0.50)) * ss(0.54, 0.82, B.c) * ss(22.0, 3.0, dist) * 0.72) : 0.0;
        float veinMask = max(veinBase, veinFine) * ss(78.0, 14.0, dist);
        float veinBreath = 0.48 + 0.52 * sin(uTime * 1.15 - length(wp.xz) * 0.15 + A.c * 9.0);
        float ambientDrive = (tier < 0.5) ? 0.05 : ((tier < 1.5) ? 0.22 : 0.34);
        float exciteDrive = sat(sonarEx * 1.35 + handNear * 0.85);
        vec3 veinCol = mix(vec3(0.08, 0.88, 0.96), vec3(0.68, 0.34, 1.00), max(z, gm.b * 0.85));
        veinCol = mix(veinCol, vec3(0.96, 0.24, 0.76), gm.r * 0.55);
        emi += veinCol * veinMask * (ambientDrive * veinBreath + exciteDrive * 1.05);
        flu = max(flu, veinMask * 0.55);
    } else if (mat == 2) {
        vec4 sk = texture(detailTex, vec2((op.x + op.z) * 0.33, op.y * 0.035));
        vec4 sk2 = texture(detailTex, vec2((op.x - op.z) * 1.10, op.y * 0.11));
        alb = mix(vec3(0.44, 0.50, 0.52), vec3(0.10, 0.14, 0.17), ss(0.40, 0.62, sk.a * 0.6 + sk2.b * 0.5)) * (0.76 + 0.30 * B.h);
        alb = mix(alb, vec3(0.64, 0.68, 0.66), ss(0.62, 0.75, sk2.a) * 0.52);
        gloss = 0.90; bump = 0.32;
    } else if (mat == 4) {
        float hue = fract(sd * 7.31);
        alb = mix(vec3(0.62, 0.18, 0.09), vec3(0.68, 0.38, 0.11), fract(hue * 3.0));
        if (hue > 0.65) alb = vec3(0.48, 0.20, 0.54);
        // Velvety mossy-teal root transition into porous sculpted sponge wall & glowing rim
        alb = mix(vec3(0.06, 0.22, 0.16), alb, ss(0.24, 0.58, vao));
        alb *= (0.45 + 0.75 * B.h) * (0.68 + 0.34 * C.h);
        float rimGlow = ss(0.82, 1.0, vao) * (0.45 + 0.55 * ss(0.38, 0.78, C.h));
        float pulse = 0.80 + 0.20 * sin(uTime * 1.2 + sd * 22.0);
        emi = mix(alb, vec3(0.32, 0.95, 0.88), 0.35) * (0.04 + rimGlow * 0.44 * pulse);
        vao = vao * vao;
        gloss = 0.22; bump = 1.45; flu = 0.62;
    } else if (mat == 5) {
        float hue = fract(sd * 5.73);
        alb = mix(vec3(0.84, 0.10, 0.14), vec3(0.94, 0.24, 0.44), fract(hue * 4.0));
        if (hue > 0.68) alb = vec3(0.92, 0.46, 0.12);
        if (hue > 0.86) alb = vec3(0.58, 0.24, 0.85);
        alb *= (0.44 + 0.76 * B.h) * (0.48 + 0.90 * vao * vao);
        alb = mix(alb, vec3(1.0, 0.82, 0.70), ss(0.78, 1.0, vao) * 0.48);
        float vein = ss(0.54, 0.88, C.h) * ss(0.45, 1.0, vao);
        float ciliaRim = ss(0.92, 1.0, vao) * (0.65 + 0.35 * sin(uTime * 2.4 + wp.x * 9.0 + wp.z * 9.0));
        float pulse = 0.76 + 0.24 * sin(uTime * 1.4 + sd * 30.0);
        emi = alb * (0.06 + vein * 0.68 * pulse) + mix(alb, vec3(0.45, 0.98, 1.0), 0.55) * ciliaRim * 0.65;
        float pores = ss(0.63, 0.81, C.c) * ss(9.0, 1.2, dist);
        alb *= 1.0 - 0.43 * pores;
        // Sonar metadata W is independent of wave activity. Positive = bloom,
        // negative = index of the sounding chamber from port to starboard.
        emi += max(uSonar0Meta.w, 0.0) * (alb + vec3(0.05,0.32,0.24)) * (0.5 + pulse + pores);
        gloss = 0.24 + 0.18 * C.c; bump = 1.45; flu = 0.88;
    } else if (mat == 6) {
        // Hydrothermal Volcanic Black-Smoker Chimneys: basalt crust + pulsing molten-gold & cyan mineral fissures!
        alb = mix(vec3(0.045, 0.055, 0.068), vec3(0.16, 0.13, 0.10), B.h * 0.8);
        alb = mix(alb, vec3(0.28, 0.34, 0.24), ss(0.55, 0.78, A.c) * ss(0.2, 0.7, vao) * 0.55);
        float fissure = ss(0.15, 0.0, abs(C.h - 0.50)) * ss(0.32, 0.85, vao);
        float craterHeat = ss(0.76, 1.0, vao);
        float throb = 0.72 + 0.28 * sin(uTime * 2.2 + sd * 18.0 + wp.y * 1.5);
        vec3 magmaCol = mix(vec3(1.00, 0.54, 0.10), vec3(0.20, 0.96, 0.92), z * 0.45 + 0.25 * (1.0 - craterHeat));
        emi = magmaCol * (fissure * 1.25 + craterHeat * 1.85) * throb;
        gloss = 0.35; bump = 1.85; flu = 0.70;
    } else if (mat == 8) {
        // Pandora Bioluminescent Reef Mushrooms: earthy-teal curved stems + glowing spotted umbrella caps & gills!
        float hue = fract(sd * 9.17);
        vec3 capCol = (hue < 0.38) ? vec3(0.14, 0.95, 0.92)
                    : ((hue < 0.72) ? vec3(0.76, 0.34, 1.00) : vec3(1.00, 0.48, 0.76));
        float isCap = ss(0.60, 0.76, vao);
        float spots = ss(0.64, 0.84, C.h);
        float pulse = 0.74 + 0.26 * sin(uTime * 1.7 + sd * 28.0);
        alb = mix(vec3(0.08, 0.16, 0.20), capCol * (0.62 + 0.52 * B.h), isCap);
        float rimGlow = ss(0.84, 1.0, vao);
        emi = capCol * isCap * (0.28 + rimGlow * 0.95 + spots * 0.55) * (pulse + sonarEx * 0.95 + handNear * 0.55);
        gloss = 0.42; bump = 0.65; flu = 0.92;
    } else if (mat == 9) {
        // Spiral Christmas-Tree Feather Tube Worms: calcareous tube + luminous helical feathery plume!
        float isPlume = ss(0.45, 0.65, vao);
        float hue = fract(sd * 6.41);
        vec3 plumeCol = (hue < 0.35) ? vec3(0.18, 0.96, 1.00)
                      : ((hue < 0.70) ? vec3(1.00, 0.44, 0.16) : vec3(0.92, 0.28, 0.96));
        float pulse = 0.78 + 0.22 * sin(uTime * 2.2 + sd * 32.0 + wp.y * 8.0);
        alb = mix(vec3(0.32, 0.30, 0.26) * (0.6 + 0.5 * B.h), plumeCol, isPlume);
        emi = plumeCol * isPlume * ss(0.72, 1.0, vao) * (0.85 * pulse + sonarEx * 0.85);
        gloss = 0.24; bump = 0.80; flu = isPlume * 0.90;
    } else if (mat == 10) {
        // Iridescent Fluted Giant Pearl Clam & Radiant Nacre Pearl Orb!
        vec3 Vtmp = normalize(camG - wp);
        float ndvTmp = sat(dot(n0, Vtmp));
        vec3 nacreIr = 0.5 + 0.5 * cos(ABY_TAU * (vec3(0.0, 0.33, 0.67) + ndvTmp * 1.4 + sd * 0.4 + 0.3));
        if (vao > 0.85) {
            // Radiant shimmering pearl orb
            alb = mix(vec3(0.92, 0.96, 1.00), nacreIr, 0.32);
            float pPulse = 0.84 + 0.16 * sin(uTime * 1.8 + sd * 20.0);
            emi = mix(vec3(0.76, 0.96, 1.00), vec3(1.00, 0.88, 0.96), 0.4) * (0.72 + 0.65 * pow(1.0 - ndvTmp, 2.0)) * pPulse;
            gloss = 0.96; bump = 0.15; flu = 0.60;
        } else {
            alb = mix(vec3(0.30, 0.28, 0.34), vec3(0.68, 0.72, 0.78) * (0.7 + 0.4 * nacreIr), ss(0.32, 0.68, vao)) * (0.7 + 0.4 * B.h);
            emi = nacreIr * ss(0.50, 0.72, vao) * 0.18;
            gloss = 0.72; bump = 0.85; flu = 0.35;
        }
    } else {
        // Anemone Fleshy Pedal Base Disc (mat == 11)
        alb = mix(vec3(0.09, 0.15, 0.26), vec3(0.24, 0.10, 0.30), sd) * (0.65 + 0.45 * B.h);
        emi = alb * ss(0.70, 0.96, vao) * 0.25;
        gloss = 0.28; bump = 0.85; flu = 0.40;
    }

    float rip = (mat == 0) ? (flt * gm.a * cos((wp.x * 0.8 + wp.z * 0.35) * 5.0 + A.c * 9.0) * 0.65) : 0.0;
    vec3 bumpVec = (A.n * 0.85 + B.n * 0.65 + C.n * 0.45 * ss(60.0, 12.0, dist) + F.n * 0.50 * fk) * bump
                 + vec3(0.8 * rip, sgro, 0.35 * rip);
    vec3 N = normalize(n0 + bumpVec);

    vec3 L = SUN_DIR;
    vec3 V = normalize(camG - wp);
    float ao = vao * ss(0.10, 0.58, hgt);
    float sunVis = mix(0.28, 1.0, ss(0.15, 0.85, skyOcc));
    vec3 E = sunE(wp.y, z) * sunVis;
    // Project the tilted hull shadow down-sun onto reef and canyon.
    vec2 hull = wp.xz + SUN_DIR.xz * ((-23.0 - wp.y) / SUN_DIR.y) - vec2(59.5, 6.0);
    E *= 1.0 - ss(-24.0, -29.0, wp.y) * ss(1.16, 0.65, length(hull / vec2(5.8, 17.0))) * 0.84;
    float ndl = sat(dot(N, L));
    vec3 am = (ambLight(wp, N, skyOcc, z) + sideLight(wp, N, skyOcc, z)) * ao;
    vec3 dl = E * ndl * (0.12 + mix(vec3(0.33), ca, ss(0.08, 0.45, dot(n0, L))) * 2.45);
    vec3 c = alb * (dl + am) + emi + alb * flu * dot(dl + am, vec3(0.10, 0.50, 0.50));
    vec3 H = normalize(V + L);
    c += E * (0.25 + ca) * pow(sat(dot(N, H)), mix(10.0, 70.0, gloss)) * gloss * ndl * 1.75;
    vec3 R = reflect(-V, N);
    c += (ambLight(wp, R, skyOcc, z) + sideLight(wp, R, skyOcc, z)) * ao * (0.08 + gloss) * 0.58 * pow(1.0 - sat(dot(N, V)), 2.5);

    // Gated dual-hand bioluminescent illumination & sonar surface resonance (strictly 0 when idle)
    c += evalHandAndTorch(wp, N, V, alb, gloss, flu, z, uHandPosL, uHandPosR, uTorchDir, ca.g);
    c += evalOneSonarSurface(wp, alb, C.h, flu, z, uSonar0Pos, uSonar0Meta);
    c += evalOneSonarSurface(wp, alb, C.h, flu, z, uSonar1Pos, uSonar1Meta);

    outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, skyOcc, z), rootRot.z);
}
'''

# ---------------------------------------------------------------------------
# 2. AbyssalFlora (Giant Kelp Forests, Seagrass Meadows, Swaying Sea Anemones)
# ---------------------------------------------------------------------------

FLORA_VERT_GLSL = COMMON_VERT_GLSL + r'''
void floraVert(
    vec3 posO, vec4 vcol, vec2 uv0, float uTime, vec4 rootRot,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    out vec3 outOffset
) {
    vec3 wp = posO;
    float s1 = vcol.g, s2 = vcol.b, hAbove = vcol.a;
    float v = uv0.y;
    vec2 sw = kelpSway(wp.xz, hAbove, uTime);
    // Fluid root-to-tip traveling sinusoidal wave (anchored smoothly at v=0, silky whip at v=1)
    float travel = sin(uTime * (1.35 + s1 * 0.75) - v * 4.4 + s2 * 35.0) * (0.12 * v * v);
    float ripple = cos(uTime * (2.1 + s2 * 0.9) - v * 7.5 + s1 * 24.0) * (0.032 * v * v);
    vec3 dGarden = vec3(
        sw.x + travel * cos(s1 * 6.28) - ripple * sin(s1 * 6.28),
        sin(uTime * 0.95 - v * 3.5 + s2 * 25.0) * 0.035 * v * v,
        sw.y + travel * sin(s1 * 6.28) + ripple * cos(s1 * 6.28)
    );

    // Soft radial hydrodynamic sway as sonar wavefront passes through kelp, fans & anemones
    vec4 w0 = sonarWavePush(wp, uSonar0Pos, uSonar0Meta);
    vec4 w1 = sonarWavePush(wp, uSonar1Pos, uSonar1Meta);
    dGarden += (w0.yzw * w0.x + w1.yzw * w1.x) * (0.22 * v);

    outOffset = gardenToStageDir(dGarden, rootRot);
}
'''

FLORA_FRAG_GLSL = COMMON_GLSL + r'''
void floraFrag(
    vec3 posW, vec3 normW, vec3 camW, float twoSide,
    vec4 vcol, vec2 uv0, vec2 uv1,
    float uTime, vec4 rootPos, vec4 rootRot,
    vec4 uHandPosL, vec4 uHandPosR, vec4 uTorchDir,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    sampler2D detailTex, sampler2D causTex,
    out vec3 outColor
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 n = normalize(stageToGardenDir(normW, rootRot)) * twoSide;
    float dist = length(wp - camG);
    int ty = int(vcol.r * 12.0 + 0.5);
    float s1 = vcol.g, s2 = vcol.b;
    float skyOcc = clamp(uv1.x, 0.15, 1.0);

    vec3 col = vec3(0.08, 0.14, 0.04);
    vec4 pr = vec4(0.20, 0.90, 0.0, 0.0);
    vec3 spc = vec3(1.0, 0.72, 0.20);
    float hsel = hs(s1 * 13.7 + s2 * 71.3);

    if (ty == 0) {
        col = mix(vec3(0.11, 0.145, 0.028), vec3(0.04, 0.125, 0.052), s1);
        col = mix(col, vec3(0.26, 0.19, 0.032), step(0.72, s2));
        pr = vec4(0.26, 0.96, 0.0, 0.0);
        spc = glintPal(hsel * 0.72);
    } else if (ty == 1) {
        col = vec3(0.09, 0.115, 0.038);
        pr = vec4(0.0, 0.25, 0.0, 0.0);
    } else if (ty == 2) {
        col = mix(vec3(0.05, 0.22, 0.18), vec3(0.12, 0.28, 0.24), s1);
        col = mix(col, vec3(0.30, 0.14, 0.24), step(0.85, s2));
        pr = vec4(0.08, 1.0, 0.25, 0.0);
        spc = vec3(0.6, 1.0, 0.9);
    } else if (ty == 3) {
        col = mix(vec3(0.04, 0.07, 0.12), vec3(0.09, 0.05, 0.15), s1);
        col = mix(col, vec3(0.16, 0.05, 0.18), step(0.75, s2));
        pr = vec4(0.26, 0.88, 0.60, 0.08);
        spc = mix(vec3(0.55, 0.35, 1.0), vec3(0.20, 1.0, 0.75), step(0.6, hsel));
    } else if (ty == 4) {
        col = mix(vec3(0.30, 0.15, 0.02), vec3(0.42, 0.25, 0.04), s1);
        pr = vec4(0.22, 1.0, 0.12, 0.0);
        spc = vec3(1.0, 0.85, 0.50);
    } else if (ty == 5) {
        col = mix(vec3(0.86, 0.06, 0.42), vec3(0.62, 0.12, 0.82), step(0.7, s1));
        col = mix(col, vec3(0.96, 0.26, 0.58), step(0.75, s2));
        pr = vec4(0.24, 0.80, 0.0, 0.36);
        spc = vec3(1.0, 0.35, 0.82);
    } else if (ty == 6) {
        col = mix(vec3(0.80, 0.16, 0.16), vec3(0.92, 0.36, 0.42), s1);
        pr = vec4(0.08, 1.0, 0.0, 0.12);
        spc = vec3(1.0, 0.5, 0.5);
    } else if (ty == 7) {
        col = mix(vec3(0.05, 0.42, 0.38), vec3(0.12, 0.54, 0.62), s1);
        pr = vec4(0.12, 0.90, 0.20, 0.08);
        spc = vec3(0.3, 1.0, 0.9);
    } else if (ty == 8) {
        vec3 tipCol = (s1 < 0.35) ? vec3(0.12, 0.95, 1.0)
                    : ((s1 < 0.70) ? vec3(1.0, 0.24, 0.74) : vec3(0.42, 1.0, 0.68));
        vec3 baseCol = mix(vec3(0.10, 0.18, 0.34), vec3(0.28, 0.08, 0.32), s1);
        col = mix(baseCol, tipCol, ss(0.35, 0.92, uv0.y));
        pr = vec4(0.0, 0.95, 0.35, 0.55);
        spc = tipCol;
    } else if (ty == 9) {
        // Delicate Gorgonian Lace Sea Fan: coral-rose / turquoise-aqua / orchid filigree with luminous veins!
        vec3 fanCol = (s1 < 0.35) ? vec3(0.94, 0.26, 0.52)
                    : ((s1 < 0.70) ? vec3(0.14, 0.86, 0.88) : vec3(0.74, 0.34, 0.98));
        float laceRib = pow(0.5 + 0.5 * cos(uv0.y * 34.0 - abs(uv0.x) * 9.0), 4.0);
        col = fanCol * (0.48 + 0.62 * laceRib);
        pr = vec4(0.18, 0.95, 0.28, 0.42);
        spc = mix(fanCol, vec3(0.65, 1.0, 0.96), 0.45);
    } else {
        // Shipwreck-draped haunted bioluminescent kelp (ty == 10)
        col = mix(vec3(0.03, 0.14, 0.16), vec3(0.08, 0.26, 0.22), s1);
        pr = vec4(0.30, 0.92, 0.35, 0.26);
        spc = vec3(0.22, 0.95, 1.0);
    }

    // Keep near relief, pigments and dew beads. Across the 12–16 m
    // band the two moving caustic octaves converge to their broader lobe.
    // Both paths share the light, transmission, hand, sonar and fog terms.
    float canopy = (ty <= 4 && ty != 2) ? ss(12.0,16.0,dist) : 0.0;
    vec3 V = normalize(camG - wp);
    vec3 L = SUN_DIR;
    float z = violetZone(wp, rootPos.w);
    float ndl = dot(n, L);
    vec3 E = sunE(wp.y, z) * mix(0.35, 1.0, skyOcc);
    float tr = (max(-ndl, 0.0) * 0.85 + 0.15) * pr.y;
    vec3 scatter = mix(vec3(1.0), vec3(1.5, 1.4, 0.75), pr.y * (1.0 - pr.z));
    vec3 am = ambLight(wp,n,skyOcc,z);
    float ca = 0.0;
    vec3 alb = col * mix(.42,1.0,ss(.0,.22,abs(uv0.x))) * mix(.52,1.14,uv0.y);
    vec3 ir = vec3(0.0);
    float ndv = sat(dot(n, V));
    vec3 broad = am*(1.0+.58*pr.y);
    if (canopy > 0.0) {
        float surface = texture(causTex,causUV(wp)/4.1 + uTime*vec2(.032,.021)).r;
        ca = mix(min(surface*4.0,2.5),.33,ss(35.0,100.0,dist));
    }
    if (canopy < 1.0) {
        ca = mix(sampleCausSimple(causTex,wp,dist,uTime),ca,canopy);
        vec4 lt = texture(detailTex, vec2(uv0.x * 0.13 + s1 * 3.7, uv0.y * 0.8 + s2 * 5.3));
        vec3 relief = col * (0.72 + 0.28 * ss(0.0, 0.25, abs(uv0.x))) * mix(0.52, 1.14, uv0.y)
              * (1.0 - 0.40 * ss(30.0, 8.0, dist) * ss(0.6, 1.0, sin(uv0.y * 40.0 - abs(uv0.x) * 7.0 + s1 * 40.0)))
              * (0.58 + 0.42 * ss(0.0, 0.13, abs(uv0.x))) * (0.52 + 0.96 * lt.b) * (0.68 + 0.65 * lt.a);
        if (pr.z > 0.0) {
            ir = 0.5 + 0.5 * cos(ABY_TAU * (vec3(0.0, 0.33, 0.67) + ndv * 1.1 + s1 * 0.22 + uv0.y * 0.5 + 0.55));
            relief = mix(relief,relief*.5+ir*vec3(.18,.15,.34),pr.z*(1.0-ndv)*.85);
            ir *= 1.0-canopy;
        }
        alb = mix(relief,alb,canopy);
        am += ambLight(wp,-n,skyOcc,z)*pr.y*.55*vec3(1.1,1.15,.7)+sideLight(wp,n,skyOcc,z)*.6;
    }
    am = mix(am,broad,canopy)*mix(.45,1.0,uv0.y);
    vec3 trc = alb*scatter;
    vec3 c = E * (0.07 + ca * 1.5) * (alb * max(ndl, 0.0) + trc * tr) + alb * am;
    vec3 H = normalize(V + L);
    c += E * (pow(sat(dot(n, H)), 40.0) * (0.45 + ir * pr.z * 2.0) + pow(sat(dot(n, H)), 9.0) * 0.07)
       + am * ir * pr.z * pow(1.0 - ndv, 3.0) * 1.5;
    c += E * trc * pr.y * pow(sat(dot(-V, L)), 3.0) * 1.2;
    c += alb * pr.w * (0.5 + 3.0 * dot(am + E * 0.3, vec3(0.1, 0.5, 0.5)));

    float sonarEx = evalSonarExcite(wp, uSonar0Pos, uSonar0Meta, uSonar1Pos, uSonar1Meta);
    if (ty == 8) {
        float tip = ss(0.55, 0.98, uv0.y);
        float pulse = 0.78 + 0.22 * sin(uTime * 2.0 + s2 * 20.0);
        c += spc * tip * (1.55 + 0.85 * pow(1.0 - ndv, 1.6)) * (pulse + sonarEx * 1.05);
    } else if (ty == 9) {
        // Delicate bioluminescent lacy filigree edge glow on Gorgonian Sea Fans
        float edgeLace = ss(0.55, 0.98, abs(uv0.x)) + ss(0.70, 0.98, uv0.y) * 0.6;
        float web = pow(0.5 + 0.5 * sin(uv0.y * 42.0 + abs(uv0.x) * 14.0), 4.0);
        float pulse = 0.76 + 0.24 * sin(uTime * 1.6 + s1 * 18.0);
        c += spc * (edgeLace * 0.65 + web * 0.38) * (pulse + sonarEx * 1.10) * 0.72;
    } else if (canopy < 1.0) {
        float hasGlint = step(hs(s1 * 91.7 + s2 * 37.1), pr.x);
        float tw = pow(0.5 + 0.5 * sin(uTime * (0.5 + s2 * 1.4) + s1 * 90.0), 5.0);
        float m = ss(0.2, 0.0, abs(uv0.y - (0.35 + 0.45 * s2))) * (1.0 - uv0.x * uv0.x);
        c += (1.0-canopy) * spc * hasGlint * (0.1 + tw) * m * (0.35 + E.g * 1.2) * 0.65;
        // Sparkling bioluminescent dewdrop orbs clinging along sunlit kelp frond margins!
        if (ty == 0 || ty == 3 || ty == 4 || ty == 10) {
            float edgeBand = ss(0.66, 0.96, abs(uv0.x)) * ss(0.15, 0.45, uv0.y) * ss(0.98, 0.82, uv0.y);
            float dewBead = pow(0.5 + 0.5 * sin(uv0.y * 26.0 + s2 * 40.0), 10.0) * edgeBand;
            float dewTw = 0.55 + 0.45 * sin(uTime * 2.4 + s1 * 50.0 + uv0.y * 12.0);
            c += (1.0-canopy) * mix(spc, vec3(0.55, 1.0, 0.96), 0.5) * dewBead * dewTw * ss(20.0, 2.5, dist) * 0.88;
        }
    }
    if (ty != 8 && ty != 9 && sonarEx > 0.001) {
        c += mix(spc, vec3(0.25, 0.96, 1.0), 0.5) * sonarEx * (0.28 + 0.42 * uv0.y);
    }

    c += evalHandAndTorch(wp, n, V, alb, 0.25, pr.w, z, uHandPosL, uHandPosR, uTorchDir, ca);
    outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, skyOcc, z), rootRot.z);
}
'''

# ---------------------------------------------------------------------------
# 3. AbyssalCreature (Manta Rays + 1,440 GPU-Orbiting Fish Schools)
# ---------------------------------------------------------------------------

CREATURE_VERT_GLSL = COMMON_VERT_GLSL + r'''
vec3 fishHandReaction(vec3 fishPos, vec4 handPos) {
    if (handPos.w <= 0.01) return vec3(0.0);
    vec3 dv = fishPos - handPos.xyz;
    float d = length(dv);
    if (d < 0.05 || d > 5.0) return vec3(0.0);
    vec3 dir = dv / d;
    // Gentle curiosity pull at 2.2..4.8m; graceful parting around glowing fingertips inside < 2.2m
    float repel = ss(2.2, 0.45, d) * 0.78;
    float attract = ss(4.8, 3.0, d) * ss(1.7, 2.5, d) * 0.32;
    return dir * (repel - attract) * sat(handPos.w);
}

void creatureVert(
    vec3 posO, vec3 normW, vec3 normO, vec4 vcol, vec2 uv0, vec2 uv1, vec4 uv2,
    float uTime, vec4 rootRot, float mantaPhase, float mantaExcite,
    vec4 uHandPosL, vec4 uHandPosR,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    out vec3 outOffset, out vec3 outNorm
) {
    if (vcol.r > 0.75) {
        // 6 graceful gliding Manta Rays
        float u = vcol.a;
        float au = abs(u);
        float ex = clamp(mantaExcite, 0.0, 1.0);
        float flapSpeed = 1.25 + ex * 0.55;
        float fp = uTime * flapSpeed + mantaPhase * 5.0 - au * 1.2;
        float amp = (0.38 + ex * 0.14) * pow(au, 1.6);
        float dy = amp * sin(fp) - (0.10 + ex * 0.03) * sin(uTime * flapSpeed + mantaPhase * 5.0);
        float tail = ss(-0.5, -1.9, posO.z) * step(au, 0.001);
        float dx = tail * sin(uTime * (0.8 + ex * 0.6) + posO.z * 2.0) * (0.12 + ex * 0.06);
        outOffset = gardenToStageDir(vec3(dx, dy, 0.0), rootRot);
        outNorm = normW;
    } else if (vcol.r > 0.20) {
        // 28m Abyssal Leviathan (body vcol.r=0.55 & spirit aura vcol.r=0.35): stately mammalian vertical fluke propulsion!
        float zNorm = vcol.a; // 0 nose -> 1 fluke tips -> 1.28 trailing spirit ribbons
        float pecSpan = uv1.x; // 0 torso -> 1 pectoral wingtip
        float ex = clamp(mantaExcite, 0.0, 1.0);
        // mantaPhase carries the CPU-integrated surge, avoiding jumps on hits.
        float ph = uTime * 0.92 + mantaPhase;
        float tailAmp = 0.14 + 1.48 * pow(clamp(zNorm, 0.0, 1.32), 1.95);
        float bodyWave = sin(ph - zNorm * 4.4) * tailAmp * (1.0 + ex * 0.26);
        float headPitch = -0.18 * sin(ph) * (1.0 - ss(0.0, 0.36, zNorm));
        float pecWave = sin(ph - 0.85 - pecSpan * 2.15) * (0.85 * pecSpan * pecSpan);
        float auraBillow = (vcol.r < 0.45) ? (sin(uTime * 1.9 - zNorm * 9.5 + uv0.y * 6.0) * 0.28 * vcol.b) : 0.0;
        // Pure vertical Y displacement is mathematically invariant to Leviathan heading & worldRoot yaw!
        outOffset = vec3(0.0, bodyWave + headPitch + pecWave + auraBillow, 0.0);
        outNorm = normW;
    } else {
        float s = vcol.g;
        float omega = vcol.b;
        float sz = vcol.a;
        float R = uv0.x;
        float schoolPhase = uv0.y;
        vec3 center = uv2.yzw;
        vec3 lp = vec3(uv1.x, uv1.y, uv2.x);

        vec3 h = vec3(hs(s), hs(s + 0.37), hs(s + 0.71));
        float ta = uTime * omega + schoolPhase * 6.3 + (h.x - 0.5) * (26.0 / max(R, 1.0));
        float ph = schoolPhase * 17.0;
        vec3 P = center + vec3(R * cos(ta), 2.2 * sin(3.0 * ta + ph), R * 0.6 * sin(ta));
        float dirSign = (omega >= 0.0) ? 1.0 : -1.0;
        vec3 T = normalize(vec3(-R * sin(ta), 6.6 * cos(3.0 * ta + ph), R * 0.6 * cos(ta))) * dirSign;
        vec3 S = normalize(cross(vec3(0.0, 1.0, 0.0), T));
        vec3 Up = cross(T, S);
        vec3 off = S * ((h.y - 0.5) * 5.0 + sin(uTime * 0.6 + s * 40.0) * 0.5)
                 + Up * ((h.z - 0.5) * 3.2 + cos(uTime * 0.5 + s * 31.0) * 0.4);

        vec3 fishAnchor = P + off;
        // Interactive dual-hand phototaxis/parting + sonar wave ripple
        vec3 interactOff = fishHandReaction(fishAnchor, uHandPosL) + fishHandReaction(fishAnchor, uHandPosR);
        vec4 sw0 = sonarWavePush(fishAnchor, uSonar0Pos, uSonar0Meta);
        vec4 sw1 = sonarWavePush(fishAnchor, uSonar1Pos, uSonar1Meta);
        float waveBoost = sat(sw0.x + sw1.x);
        interactOff += (sw0.yzw * sw0.x + sw1.yzw * sw1.x) * (0.55 + 0.30 * h.x);

        vec3 l = lp * sz * (0.75 + 0.5 * h.z);
        // Nearby schools gather into a tighter orbit when the hold awakens.
        float reunion = sat(uSonar0Meta.w) * ss(70.0, 32.0, length(center.xz - vec2(53.0, 12.0)));
        fishAnchor = mix(fishAnchor, center + (P - center) * 0.55 + off, reunion);
        l.z += sin(uTime * 9.0 + waveBoost * 1.5 + s * 50.0 + l.x * 5.0) * (0.22 + waveBoost * 0.08) * (0.25 * sz - l.x);
        vec3 targetGarden = fishAnchor + interactOff + T * l.x + Up * l.y + S * l.z;
        vec3 dGarden = targetGarden - posO;
        outOffset = gardenToStageDir(dGarden, rootRot);
        vec3 nG = normalize(T * normO.x + Up * normO.y + S * normO.z);
        outNorm = gardenToStageDir(nG, rootRot);
    }
}
'''

CREATURE_FRAG_GLSL = COMMON_GLSL + r'''
void creatureFrag(
    vec3 posW, vec3 normW, vec3 camW, vec4 vcol, vec2 uv0, vec2 uv1,
    float uTime, vec4 rootPos, vec4 rootRot, float mantaPhase, float mantaExcite,
    vec4 uHandPosL, vec4 uHandPosR, vec4 uTorchDir,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    sampler2D detailTex, sampler2D causTex,
    out vec3 outColor
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 n = normalize(stageToGardenDir(normW, rootRot));
    vec3 L = SUN_DIR;
    vec3 V = normalize(camG - wp);
    float z = violetZone(wp, rootPos.w);
    float dist = length(wp - camG);
    float sonarEx = evalSonarExcite(wp, uSonar0Pos, uSonar0Meta, uSonar1Pos, uSonar1Meta);

    if (vcol.r > 0.75) {
        vec3 ca = sampleCausRGB(causTex, wp, dist, uTime);
        vec4 tx = texture(detailTex, uv0 * 0.9 + vec2(mantaPhase));
        vec3 N = normalize(n + (vec3(tx.r, 0.0, tx.g) - vec3(0.5, 0.0, 0.5)) * 0.5);
        float top = ss(-0.2, 0.25, n.y);
        float au = abs(uv0.x);
        float gill = ss(0.25, 0.0, abs(au - 0.13) * 8.0) * ss(0.04, 0.12, uv0.y) * ss(0.34, 0.26, uv0.y) * ss(0.2, 0.8, sin(uv0.y * 110.0));
        vec3 belly = vec3(0.14, 0.18, 0.22) * (0.6 + 0.6 * tx.b) * (1.0 - 0.7 * gill);
        belly = mix(belly, vec3(0.05, 0.08, 0.11), sat(ss(0.45, 0.9, au + tx.a * 0.35) + ss(-0.1, -0.4, uv0.y + tx.b * 0.2) * 0.7));
        vec3 back = vec3(0.04, 0.068, 0.105) + vec3(0.10, 0.16, 0.20) * ss(0.5, 0.75, tx.a);
        back = mix(back, vec3(0.38, 0.48, 0.55), ss(0.25, 0.0, abs(au - 0.26) * 3.5 + abs(uv0.y - 0.12) * 5.0) * 0.82);
        vec3 alb = mix(belly, back, top);
        vec3 E = sunE(wp.y, z);
        float ndv = sat(dot(N, V));
        vec3 ir = 0.5 + 0.5 * cos(ABY_TAU * (vec3(0.0, 0.33, 0.67) + ndv * 1.1 + tx.a * 1.5 + 0.55));
        vec3 fillN = vec3(N.x, abs(N.y) * 0.55 + 0.25, N.z);
        vec3 c = alb * (E * sat(dot(N, L)) * (0.3 + ca) + ambLight(wp, fillN, 0.9, z) * 1.15 + sideLight(wp, N, 1.0, z) * 0.8);
        c += ir * vec3(0.35, 0.18, 0.65) * (0.08 + 0.22 * tx.b) * (0.4 + E.g * 0.2 * ca.g) * (1.0 - top * 0.3);
        c += E * pow(sat(dot(N, normalize(V + L))), 30.0) * 0.55 * (0.3 + ca);
        vec3 sky = ambLight(wp, vec3(0.0, 1.0, 0.0), 0.95, z);
        c += alb * sky * ca * 0.45 * (1.0 - top) + sky * pow(1.0 - ndv, 3.0) * 0.35;
        float mGlow = max(sonarEx * 0.55, clamp(mantaExcite, 0.0, 1.0) * 0.45);
        if (mGlow > 0.001) {
            c += vec3(0.28, 0.94, 1.0) * pow(1.0 - ndv, 2.2) * mGlow * 0.85;
        }
        c += evalHandAndTorch(wp, N, V, alb, 0.55, 0.25, z, uHandPosL, uHandPosR, uTorchDir, ca.g);
        outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, 0.92, z), rootRot.z);
    } else if (vcol.r > 0.45) {
        // 28m Living Abyssal Leviathan (Bioluminescent Ghost Blue Whale) with 2048x2048 constellation skin!
        // Reconstruct longitudinal UV from the anatomical station on the
        // torso. The mouth and eye stay registered even if V is inverted.
        vec2 chart = uv0;
        if (uv1.x < .01 && vcol.b < .01) chart.y = min(.84, vcol.a*(.84*28.0/26.1));
        vec4 tx = texture(detailTex, chart); // skin, micro-bump, veins, halo
        vec3 ca = (rootRot.w > 0.5) ? sampleCausRGB(causTex, wp, dist, uTime)
                                    : vec3(sampleCausSimple(causTex, wp, dist, uTime));
        // Derivatives follow the animated silhouette, including bank and fluke.
        vec3 dx = dFdx(wp), dy = dFdy(wp);
        vec2 du = dFdx(chart), dv = dFdy(chart);
        vec3 geometric = normalize(cross(dx, dy) + 1e-10 * n);
        geometric *= dot(geometric, V) < 0.0 ? -1.0 : 1.0;
        vec3 base = normalize(mix(n * (dot(n,V) < 0.0 ? -1.0 : 1.0), geometric, 0.62));
        vec3 tangent = normalize(dx * dv.y - dy * du.y + n * 1e-10) * sign(du.x * dv.y - du.y * dv.x);
        float belly = ss(0.22, 0.08, abs(uv0.x - 0.5)) * ss(0.53, 0.28, chart.y);
        float ridge = sin(uv0.x * ABY_TAU * 48.0) * belly * ss(28.0, 6.0, dist);
        vec3 N = normalize(base + tangent * ((tx.g-0.5)*0.24 + ridge * 0.13)
                        + cross(base,tangent) * ((tx.r-0.5)*0.10));
        float ndv = sat(dot(N, V));
        float fres = pow(1.0 - ndv, 2.35);
        float zNorm = vcol.a; // 0 nose -> 1 fluke tips
        float finMask = vcol.g;
        float flukeMask = vcol.b;
        float ex = clamp(max(mantaExcite, sonarEx * 0.85), 0.0, 1.25);

        // Deep pelagic midnight-blue back transitioning into luminous sea-mist belly & rorqual pleats
        vec3 deepSkin = mix(vec3(0.025, 0.068, 0.135), vec3(0.16, 0.34, 0.46), tx.r);
        vec3 finTint = mix(deepSkin, vec3(0.12, 0.48, 0.62), max(finMask, flukeMask) * 0.55);
        vec3 E = sunE(wp.y, z);
        vec3 fillN = vec3(N.x, abs(N.y) * 0.60 + 0.28, N.z);
        vec3 c = finTint * (E * sat(dot(N, L)) * (0.28 + ca * 1.15) + ambLight(wp, fillN, 0.96, z) * 1.28 + sideLight(wp, N, 1.0, z) * 0.90);
        float wet = sat(dot(N, normalize(V + L)));
        c += E * (pow(wet, mix(32.0, 92.0, tx.g)) * 0.42 + pow(wet, 9.0)*0.08) * (0.35 + ca * 0.85);
        c += vec3(0.12, 0.28, 0.34) * belly * (0.64 + ridge*0.20 + tx.r*0.28);
        c += E * max(finMask, flukeMask) * sat(dot(-N,L)) * 0.24;

        // Traveling head-to-tail bioluminescent breathing wave + dramatic cascading sonar-response pulse!
        float breatheWave = 0.55 + 0.45 * sin(uTime * 1.35 - zNorm * 6.8 + mantaPhase);
        float waveDist = (zNorm - (1.0 - sat(ex))) * 3.8;
        float sonarCascade = (ex > 0.01)
            ? (ex * (0.65 + 1.45 * exp(-waveDist * waveDist)))
            : 0.0;
        vec3 veinColA = mix(vec3(0.12, 0.92, 1.00), vec3(0.45, 0.98, 0.88), zNorm);
        vec3 veinColB = mix(vec3(0.52, 0.42, 1.00), vec3(1.00, 0.78, 0.38), sonarCascade * 0.45);
        vec3 veinCol = mix(veinColA, veinColB, z * 0.40 + flukeMask * 0.35);

        // Luminous constellation rivers, subsurface throat-pleat glow & ethereal ghost Fresnel aura
        float veinPow = tx.b * (0.75 + 0.85 * breatheWave + sonarCascade * 1.85);
        float haloPow = tx.a * (0.24 + 0.22 * breatheWave + sonarCascade * 0.75);
        c += veinCol * veinPow * 1.45;
        c += mix(veinColA, vec3(0.20, 0.72, 1.00), 0.5) * haloPow * 0.72;
        c += mix(vec3(0.18, 0.86, 1.00), vec3(0.68, 0.54, 1.00), z * 0.45 + flukeMask * 0.3)
           * fres * (0.48 + 0.42 * max(finMask, flukeMask) + sonarCascade * 0.95);

        // Keep the iris and jaw crease dark against the luminous brow.
        if (chart.y<.20 && uv1.x<.01) {
            float cheek = min(uv0.x,1.0-uv0.x)*2.0;
            float eye = length(vec2((chart.y-.157)*25.73,(cheek-.48)*5.74));
            c = mix(c,vec3(.005,.011,.018)+vec3(.63,.88,.82)*tx.b,ss(.178,.147,eye));
            c *= .38 + .62*ss(.012,.08,tx.r);
        }
        c += evalHandAndTorch(wp, N, V, finTint, 0.65, 0.75, z, uHandPosL, uHandPosR, uTorchDir, ca.g);
        outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, 0.95, z), rootRot.z);
    } else if (vcol.r > 0.20) {
        // Ethereal ADD-blended Leviathan Spirit Veil & Trailing Fluke Filaments (zero sorting artifacts!)
        float u = uv0.x; // 0 attached edge -> 1 billowing ethereal tip
        float v = uv0.y; // 0 start -> 1 streaming tail end
        float zNorm = vcol.a;
        float ex = clamp(max(mantaExcite, sonarEx * 0.85), 0.0, 1.25);
        float edgeFade = ss(0.0, 0.14, u) * ss(1.0, 0.10, u) * ss(1.0, 0.08, v);
        float strands = 0.48 + 0.52 * pow(0.5 + 0.5 * sin(v * 22.0 - uTime * 2.4 + u * 5.0), 2.5);
        float pulse = 0.68 + 0.32 * sin(uTime * 1.35 - zNorm * 6.8);
        vec3 auraCol = mix(vec3(0.14, 0.90, 1.00), vec3(0.66, 0.44, 1.00), vcol.g * 0.75 + z * 0.35);
        vec3 glow = auraCol * edgeFade * strands * (pulse * 0.36 + ex * 0.72) * exp(-sgCol(z) * dist * 0.65) * ss(180.0, 80.0, dist);
        outColor = clamp(pow(max(glow * rootRot.z, vec3(0.0)), vec3(1.35)), vec3(0.0), vec3(0.75));
    } else {
        float sd = vcol.g;
        vec3 alb = mix(vec3(0.52, 0.72, 0.86), vec3(0.10, 0.24, 0.44), ss(-0.05, 0.18, uv1.y));
        float goldFish = step(0.84, fract(sd * 7.7));
        float bioFish = step(0.72, fract(sd * 13.3)) * (1.0 - goldFish);
        alb = mix(alb, vec3(0.98, 0.82, 0.32), goldFish * 0.65);
        vec3 E = sunE(wp.y, z) * 0.92;
        vec3 c = alb * (E * (0.28 + 0.72 * sat(dot(n, L))) + ambLight(wp, n, 0.92, z) * 1.35);
        c += E * pow(sat(dot(n, normalize(V + L))), 24.0) * 1.65
           + vec3(0.35, 0.75, 0.88) * pow(1.0 - sat(dot(n, V)), 2.8) * 0.35;
        float stripe = ss(0.06, 0.0, abs(uv1.y - 0.02)) * bioFish;
        c += vec3(0.18, 0.95, 1.0) * stripe * (0.45 + sonarEx * 0.95);
        if (sonarEx > 0.001) {
            c += mix(vec3(0.30, 0.96, 1.0), vec3(1.0, 0.84, 0.42), goldFish) * sonarEx * 0.42;
        }
        if (dist < 16.0) {
            vec2 eye = uv1 - vec2(.309,.031);
            float pupil = length(eye);
            float gill = abs(uv1.x-.203-uv1.y*uv1.y*3.2);
            float nearFish = ss(16.0,9.0,dist);
            c *= 1.0 - nearFish*ss(.023,.006,gill)*ss(.112,.06,abs(uv1.y))*.63;
            vec3 iris = mix(vec3(.006,.018,.03),vec3(.72,.80,.51),ss(.022,.034,pupil));
            iris += vec3(.91,.98,1.0)*ss(.012,.005,length(eye-vec2(.009,.009)));
            c = mix(c,iris,ss(.046,.037,pupil)*nearFish);
        }
        c += evalHandAndTorch(wp, n, V, alb, 0.65, 0.30, z, uHandPosL, uHandPosR, uTorchDir, 0.5);
        outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, 0.92, z), rootRot.z);
    }
}
'''

# ---------------------------------------------------------------------------
# 4. AbyssalJelly (Translucent Pulsing Bioluminescent Jellyfish - ADD blend)
# ---------------------------------------------------------------------------

JELLY_VERT_GLSL = COMMON_VERT_GLSL + r'''
void jellyVert(
    vec3 posO, vec4 vcol, vec2 uv0, vec2 uv1, float uTime, vec4 rootRot,
    vec4 uHandPosL, vec4 uHandPosR,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    out vec3 outOffset
) {
    float phase = vcol.g * ABY_TAU;
    float partType = vcol.b;
    float v = vcol.a;

    // Jellyfish entity sits at worldRoot origin so posO is exact Garden world position
    vec4 w0 = sonarWavePush(posO, uSonar0Pos, uSonar0Meta);
    vec4 w1 = sonarWavePush(posO, uSonar1Pos, uSonar1Meta);
    float handNear = 0.0;
    if (uHandPosL.w > 0.01) handNear += ss(2.8, 0.4, length(posO - uHandPosL.xyz)) * sat(uHandPosL.w);
    if (uHandPosR.w > 0.01) handNear += ss(2.8, 0.4, length(posO - uHandPosR.xyz)) * sat(uHandPosR.w);
    float excite = clamp(w0.x + w1.x + handNear * 0.65, 0.0, 1.25);

    float cycle = uTime * 1.65 + phase;
    float pulse = sin(cycle) * (1.0 + excite * 0.70);
    float bobY = cos(cycle) * (0.26 + excite * 0.14) + sin(uTime * 0.42 + phase * 1.7) * 0.45 + excite * 0.18;

    vec3 dG = vec3(0.0, bobY, 0.0);
    if (partType < 0.45) {
        float bellV = (partType > 0.12 && partType < 0.25) ? 1.0 : v;
        float bellExpand = pulse * 0.14 * sin(bellV * 3.14159);
        dG.x += uv1.x * bellExpand;
        dG.z += uv1.y * bellExpand;
        dG.y -= pulse * 0.07 * bellV;
    } else {
        float wave = sin(cycle - v * 4.5) + excite * 0.55 * sin(uTime * 5.2 - v * 7.0 + phase);
        float wave2 = cos(cycle * 0.85 - v * 3.2 + phase);
        float amp = (partType > 0.75) ? 0.24 : 0.14;
        dG.y -= pulse * 0.07 * (partType > 0.75 ? 1.0 : v);
        dG.x += (uv1.x * 0.08 * pulse + wave * amp) * v * v;
        dG.z += (uv1.y * 0.08 * pulse + wave2 * amp) * v * v;
    }
    outOffset = gardenToStageDir(dG, rootRot);
}
'''

JELLY_FRAG_GLSL = COMMON_GLSL + r'''
void jellyFrag(
    vec3 posW, vec3 normW, vec3 camW, float twoSide,
    vec4 vcol, vec2 uv0, float uTime, vec4 rootPos, vec4 rootRot,
    vec4 uHandPosL, vec4 uHandPosR,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    out vec3 outColor, out float outAlpha
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 N = normalize(stageToGardenDir(normW, rootRot)) * twoSide;
    vec3 V = normalize(camG - wp);
    float dist = length(wp - camG);
    float z = violetZone(wp, rootPos.w);

    float hue = vcol.r;
    float phase = vcol.g * ABY_TAU;
    float partType = vcol.b;
    float v = vcol.a;
    float ndv = abs(dot(N, V));
    float fres = pow(1.0 - sat(ndv), 2.1);

    float sonarEx = evalSonarExcite(wp, uSonar0Pos, uSonar0Meta, uSonar1Pos, uSonar1Meta);
    float handNear = 0.0;
    if (uHandPosL.w > 0.01) handNear += ss(3.0, 0.5, length(wp - uHandPosL.xyz)) * sat(uHandPosL.w);
    if (uHandPosR.w > 0.01) handNear += ss(3.0, 0.5, length(wp - uHandPosR.xyz)) * sat(uHandPosR.w);
    float excite = clamp(sonarEx + handNear * 0.55, 0.0, 1.5);

    float pulse = (0.74 + 0.26 * sin(uTime * 1.65 + phase - v * 2.4)) * (1.0 + excite * 0.95);

    vec3 colA = (hue < 0.35) ? vec3(0.10, 0.92, 1.00)
              : ((hue < 0.65) ? vec3(0.28, 0.68, 1.00)
              : ((hue < 0.85) ? vec3(0.88, 0.26, 0.96) : vec3(1.00, 0.34, 0.68)));
    vec3 colB = (hue < 0.35) ? vec3(0.55, 1.00, 0.82)
              : ((hue < 0.65) ? vec3(0.74, 0.42, 1.00)
              : ((hue < 0.85) ? vec3(0.25, 0.92, 1.00) : vec3(1.00, 0.78, 0.40)));

    vec3 glow = vec3(0.0);
    if (partType < 0.12) {
        // Outer crystal bell dome with 12 neural ribs, delicate marginal rim & subtle iridescent micro-specks
        float ribs = pow(0.5 + 0.5 * cos(uv0.x * 12.0 * ABY_TAU), 7.0);
        float margin = ss(0.76, 1.0, v);
        float apex = ss(0.45, 0.0, v) * 0.45;
        float specks = pow(0.5 + 0.5 * sin(uv0.x * 64.0 + phase) * cos(v * 38.0 - uTime * 1.4), 7.0) * ss(0.15, 0.85, v);
        vec3 baseTint = mix(colA, colB, v * 0.75 + fres * 0.4);
        glow = baseTint * (0.14 + fres * 1.40 + ribs * (0.58 + excite * 0.60) * (0.3 + 0.7 * v) + margin * 0.92 + apex + specks * 0.48) * pulse;
    } else if (partType < 0.25) {
        // Delicate hanging ruffled velarium lace frill skirt below bell margin
        float lace = 0.55 + 0.45 * pow(0.5 + 0.5 * cos(uv0.x * 24.0 * ABY_TAU + sin(v * 6.0) * 1.5), 3.0);
        float hem = ss(0.55, 1.0, v);
        float fadeTip = ss(1.0, 0.86, v);
        glow = mix(colB, vec3(0.95, 0.98, 1.0), hem * 0.45) * (0.45 + fres * 1.05 + hem * 0.85) * lace * fadeTip * pulse;
    } else if (partType < 0.45) {
        // Sculpted 4-leaf clover horseshoe gonads + shimmering internal bioluminescent micro-granules
        float lobes = 0.65 + 0.45 * pow(0.5 + 0.5 * cos(uv0.x * 4.0 * ABY_TAU), 2.5);
        float granules = pow(0.5 + 0.5 * sin(uv0.x * 36.0 + sin(v * 14.0) * 2.2) * cos(v * 30.0 - uTime * 2.0), 6.0);
        glow = mix(colB, vec3(1.0, 0.92, 0.98), 0.42 + granules * 0.40) * (0.58 + fres * 0.90 + granules * 1.15) * lobes * pulse;
    } else if (partType < 0.75) {
        float edge = 1.0 - abs(uv0.x * 2.0 - 1.0);
        float frill = 0.58 + 0.42 * sin(v * 28.0 - uTime * 2.4 + phase);
        glow = mix(colB, colA, v) * (0.55 + edge * 1.25) * frill * (1.0 - 0.52 * v) * pulse;
    } else {
        // Cascading beaded nematocyst pearl pulses along crossed (+)-profile silk tentacles
        float beads = 0.45 + 0.95 * pow(0.5 + 0.5 * sin(v * 38.0 - uTime * 3.4 + phase), 4.5);
        vec3 beadCol = mix(mix(colA, colB, v), vec3(0.96, 0.99, 1.0), ss(1.0, 1.38, beads) * 0.55);
        float bulb = ss(.062,.014,v);
        glow = beadCol * (beads + .57*bulb) * (1.38 - .82*v) * pulse;
    }

    float visible = ss(140.0, 75.0, dist) * ss(0.08, 0.32, dist);
    vec3 atten = exp(-sgCol(z) * dist);
    // Low-opacity bell transmits interior light; avoid accumulating a white core.
    float coverage = partType < 0.25 ? 0.20 + 0.31*fres + 0.09*v : 0.75;
    float diffuse = partType < 0.25 ? 0.34 : 0.46;
    outColor = abyssalTonemap((glow * 1.6 + colA*diffuse) * atten, rootRot.z);
    outAlpha = visible * coverage * ss(125.0, 32.0, dist);
}
'''

# ---------------------------------------------------------------------------
# 5. AbyssalWater (Overhead Ocean Surface + Snell's Window)
# ---------------------------------------------------------------------------

WATER_FRAG_GLSL = COMMON_GLSL + r'''
void waterFrag(
    vec3 posW, vec3 camW, float uTime, vec4 rootPos, vec4 rootRot,
    sampler2D causTex, out vec3 outColor
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 v = wp - camG;
    float d = max(length(v), 0.001);
    vec3 V = v / d;
    float fl = ss(260.0, 60.0, d);
    float tier = rootRot.w; // 0=LOW, 1=MED, 2=HIGH

    vec2 d1 = vec2(uTime * 0.045, uTime * 0.025);
    vec2 d2 = vec2(-uTime * 0.032, uTime * 0.040);
    vec2 s = vec2(0.0);
    if (d < 260.0) s = (texture(causTex, wp.xz / 13.0 + d1).ba * 2.0 - 1.0) * fl;
    if (d < 106.0) s += (texture(causTex, wp.zx / 4.7 + d2 + vec2(0.2)).ba * 2.0 - 1.0) * 0.72 * ss(106.0, 65.0, d);
    if (tier > 0.5 && d < 72.0)
        s += (texture(causTex, wp.xz / 37.0 - d1 * 0.5 + vec2(0.6)).ba * 2.0 - 1.0) * 0.82 * ss(72.0, 50.0, d);
    vec3 n = normalize(vec3(-s.x * 0.85, -1.0, -s.y * 0.85));

    float ci = sat(dot(V, -n));
    float sin2 = 1.0 - ci * ci;
    float k = 1.0 - 1.769 * sin2;
    // Crystalline RGB chromatic dispersion at the Snell's Window critical refraction ring (Med+High)
    vec3 winRGB = vec3(ss(0.0, 0.22, k));
    if (tier > 0.5) {
        winRGB = vec3(
            ss(0.0, 0.20, 1.0 - 1.742 * sin2),
            ss(0.0, 0.20, k),
            ss(0.0, 0.20, 1.0 - 1.798 * sin2)
        );
    }
    float z = violetZone(wp, rootPos.w);
    vec3 R = reflect(V, n);
    if (k < -0.08) {
        vec3 c = fogIn(wp, R, 300.0, z) * 1.18;
        outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, 1.0, z), rootRot.z);
        return;
    }
    vec3 rr = refract(V, n, 1.33);
    float sd = max(dot(rr, SUN_DIR), 0.0);
    float fr = pow(1.0 - sqrt(max(k, 0.0)), 5.0);
    float crestSparkle = pow(sat(length(s) * 0.72), 4.0) * (0.45 + 0.55 * pow(sd, 8.0));
    vec3 sky = (vec3(0.32, 0.84, 1.0) * 1.40 * clamp(1.0 + 3.6 * (s.x * 0.6 - s.y * 0.8), 0.28, 3.1)
              + vec3(1.0, 0.96, 0.88) * (pow(sd, 48.0) * 1.65 + pow(sd, 360.0) * 5.8)
              + vec3(0.75, 0.98, 1.0) * crestSparkle * 1.25) * (1.0 - fr);

    vec3 refl = fogIn(wp, R, 300.0, z) * 1.18 + vec3(0.18, 0.68, 0.88) * crestSparkle * 0.35;
    // Luminous silver-aqua refraction halo right around the Snell's Window perimeter
    float rimRing = ss(-0.08, 0.06, k) * ss(0.32, 0.05, k);
    vec3 c = mix(refl, sky, winRGB) + mix(vec3(0.42, 0.94, 1.0), vec3(0.78, 0.68, 1.0), z) * rimRing * 0.32;
    outColor = abyssalTonemap(applyUnderwaterFog(c, wp, camG, 1.0, z), rootRot.z);
}
'''

# ---------------------------------------------------------------------------
# 6. AbyssalSky (360° Underwater Ocean Volume Backdrop, OPAQUE + depthWrite ON — UNCHANGED)
# ---------------------------------------------------------------------------

SKY_FRAG_GLSL = COMMON_GLSL + r'''
void skyFrag(vec3 posW, vec3 camW, vec4 rootPos, vec4 rootRot, out vec3 outColor) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 rd = normalize(wp - camG);
    vec3 farP = camG + rd * 240.0;
    float z = violetZone(farP, rootPos.w);
    vec3 c = fogIn(camG, rd, 240.0, z);
    float sunAlign = max(dot(rd, SUN_DIR), 0.0);
    c += mix(WCOL, PCOL, z) * (0.14 * pow(sunAlign, 4.0) + 0.06 * ss(-0.1, 0.6, rd.y)) * exp(kdCol(z) * min(camG.y, 0.0) * 0.8);
    outColor = abyssalTonemap(c, rootRot.z);
}
'''

# ---------------------------------------------------------------------------
# 7. AbyssalFx (Volumetric God Rays + Rising Bubbles + Kelp Glints + Flow-Reactive Marine Snow)
# ---------------------------------------------------------------------------

FX_VERT_GLSL = COMMON_VERT_GLSL + r'''
void fxVert(
    vec3 posO, vec3 camW, vec4 vcol, vec2 uv0, vec2 uv1, vec4 uv2,
    float uTime, vec4 rootPos, vec4 rootRot, vec4 uSwimFlow, vec4 uEyeCenter,
    out vec3 outOffset
) {
    float mode = vcol.r;
    if (mode < 0.06) {
        // Feathered volumetric god rays: subtle slow current drift
        float sway = sin(uTime * 0.32 + vcol.b * 20.0 + uv0.y * 2.5) * 0.22 * uv0.y;
        outOffset = gardenToStageDir(vec3(sway, 0.0, cos(uTime * 0.27 + vcol.b * 15.0) * 0.18 * uv0.y), rootRot);
        return;
    }
    if (mode < 0.20) {
        // Hydrothermal Vent rising mineral light plumes: gentle thermal billowing!
        float v = uv0.y;
        float ph = uTime * 1.35 - v * 4.8 + vcol.b * 22.0;
        vec3 billow = vec3(sin(ph) * 0.28 * v, 0.0, cos(ph * 0.85 + 1.3) * 0.28 * v);
        outOffset = gardenToStageDir(billow, rootRot);
        return;
    }

    vec3 camG = uEyeCenter.w > 0.5 ? uEyeCenter.xyz : stageToGardenPos(camW, rootPos, rootRot);
    vec3 targetG = posO;
    float sz = 0.04;
    vec3 stretchDir = vec3(0.0);
    float stretchExtra = 0.0;

    if (mode < 0.45) {
        float bSz = vcol.g, phase = vcol.b, speed = vcol.a;
        float maxH = uv1.x, wobBase = uv1.y;
        float life = fract(uTime * speed / max(maxH, 1.0) + phase);
        float h = life * maxH;
        vec3 p = uv2.xyz + vec3(0.0, h, 0.0);
        float wob = wobBase * (0.3 + h * 0.035);
        p.x += sin(uTime * 1.7 + phase * 50.0 + h * 0.6) * wob + sin(h * 0.13 + phase * 9.0) * wobBase * 2.0;
        p.z += cos(uTime * 1.3 + phase * 33.0 + h * 0.5) * wob + cos(h * 0.11 + phase * 7.0) * wobBase * 2.0;
        sz = bSz * (0.55 + 0.70 * life) * ss(0.0, 0.03, life) * ss(0.0, -1.2, p.y);
        targetG = p;
    } else if (mode < 0.72) {
        float seed = vcol.g, hAbove = vcol.a;
        vec2 sw = kelpSway(posO.xz, hAbove, uTime);
        vec3 p = posO + vec3(sw.x, 0.0, sw.y)
               + 0.12 * vec3(sin(uTime * 0.7 + seed * 50.0), sin(uTime * 0.9 + seed * 70.0), cos(uTime * 0.8 + seed * 90.0));
        float d = length(p - camG);
        sz = (d > 110.0) ? 0.0 : min(max(uv1.x, d * 0.0032), d * 0.0055);
        targetG = p;
    } else if (mode < 0.83) {
        // Near-Field 0.5-4m Stereo Parallax Bioluminescent Plankton Motes (tight 8.4m cube around eyes!)
        float B = 8.4;
        vec3 a = vcol.gba;
        float swirl = uTime * (0.45 + uv1.x * 0.55) + a.x * ABY_TAU;
        vec3 p = a * B + vec3(uTime * 0.09, uTime * 0.04, -uTime * 0.06)
               + 0.24 * vec3(cos(swirl), sin(swirl * 0.75 + a.y * 30.0), sin(swirl + a.z * 20.0));
        p = camG + (fract((p - camG) / B + vec3(0.5)) - vec3(0.5)) * B;
        float d = length(p - camG);
        float baseSz = 0.007 + 0.015 * uv1.x * uv1.x;
        sz = (p.y > -0.35 || d > 4.6) ? 0.0 : baseSz;
        sz *= ss(4.06, 3.55, d) * ss(0.32, 0.62, d);
        targetG = p;
    } else if (mode < 0.90) {
        // Tyndall Sunlit Micro-Dust Motes (16m cube — sparkle vividly inside sunlit god-ray shafts!)
        float B = 16.0;
        vec3 a = vcol.gba;
        vec3 p = a * B + vec3(uTime * 0.14, -uTime * 0.05, uTime * 0.09)
               + 0.30 * vec3(sin(uTime * 0.35 + a.x * 45.0), cos(uTime * 0.28 + a.y * 40.0), sin(uTime * 0.31 + a.z * 55.0));
        p = camG + (fract((p - camG) / B + vec3(0.5)) - vec3(0.5)) * B;
        float d = length(p - camG);
        float baseSz = 0.010 + 0.022 * uv1.x * uv1.x;
        sz = (p.y > -0.35 || d > 9.5) ? 0.0 : max(baseSz, d * 0.0012) * ss(7.84, 6.9, d);
        targetG = p;
    } else {
        float B = 36.0;
        vec3 a = vcol.gba;
        vec3 p = a * B + vec3(uTime * 0.20, -uTime * 0.06, uTime * 0.12)
               + 0.45 * vec3(sin(uTime * 0.3 + a.x * 60.0), sin(uTime * 0.23 + a.y * 50.0), cos(uTime * 0.27 + a.z * 70.0));
        p = camG + (fract((p - camG) / B + vec3(0.5)) - vec3(0.5)) * B;
        float d = length(p - camG);
        float baseSz = 0.015 + 0.048 * uv1.x * uv1.x * uv1.x;
        sz = (p.y > -0.4) ? 0.0 : max(baseSz, d * 0.0014) * ss(17.8, 16.0, d);
        targetG = p;

        // Subtle organic marine-snow elongation during high-speed sprint or brisk vertical climb/dive
        float flowSpeed = length(uSwimFlow.xyz);
        if (flowSpeed > 3.5) {
            stretchDir = uSwimFlow.xyz / flowSpeed;
            stretchExtra = ss(3.5, 22.0, flowSpeed) * (1.2 + uSwimFlow.w * 0.8);
        }
    }

    vec3 toCamG = normalize(camG - targetG);
    vec3 refUp = (abs(toCamG.y) > 0.96) ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 bRightG = normalize(cross(refUp, toCamG));
    vec3 bUpG = cross(toCamG, bRightG);
    vec3 quadOff = (bRightG * uv0.x + bUpG * uv0.y) * sz;
    if (stretchExtra > 0.01) {
        // Project velocity onto billboard plane and elongate along flow direction
        vec3 flowPlane = stretchDir - toCamG * dot(stretchDir, toCamG);
        float fpLen = length(flowPlane);
        if (fpLen > 0.05) {
            vec3 fAxis = flowPlane / fpLen;
            quadOff += fAxis * (dot(quadOff, fAxis) * stretchExtra);
        }
    }
    vec3 finalGarden = targetG + quadOff;
    outOffset = gardenToStageDir(finalGarden - posO, rootRot);
}
'''

FX_FRAG_GLSL = COMMON_GLSL + r'''
void fxFrag(
    vec3 posW, vec3 normW, vec3 camW, vec4 vcol, vec2 uv0, vec2 uv1,
    float uTime, vec4 rootPos, vec4 rootRot,
    sampler2D causTex,
    out vec3 outColor, out float outAlpha
) {
    vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
    vec3 camG = stageToGardenPos(camW, rootPos, rootRot);
    vec3 v = wp - camG;
    float d = max(length(v), 0.001);
    vec3 rd = v / d;
    float z = violetZone(wp, rootPos.w);
    float mode = vcol.r;

    if (mode < 0.06) {
        // Closed shafts draw one wall only. A single spectral approximation
        // accounts for distance and depth instead of three exp/pow pairs.
        float edge = dot(normW, (camW - posW)/d);
        float fade = ss(2.8,10.5,d)*ss(128.0,46.0,d);
        float ripple = texture(causTex, causUV(wp)/14.0 + vec2(vcol.b,uTime*0.018)).r;
        float mu = max(dot(rd,SUN_DIR),0.0);
        float gain = uv1.x * edge*edge * fade * (0.48 + ripple*0.56)
                   * (0.55 + 1.25*mu*mu) * rootRot.z * 1.72;
        float t = max(0.0, gain * exp2(-0.0095*d));
        vec3 tint = mix(vec3(0.15,1.36,1.64),vec3(1.10,0.91,1.65),rootPos.w);
        outColor = min(vec3(0.65), tint * t * sqrt(t));
        outAlpha = 1.0;
    } else if (mode < 0.20) {
        // Hydrothermal Vent Shimmering Golden-Cyan Mineral Light Plume (ADD)
        vec3 N = normalize(stageToGardenDir(normW, rootRot));
        float edge = pow(abs(dot(N, -rd)), 1.95);
        float v = uv0.y;
        float vFade = ss(0.0, 0.12, v) * pow(1.0 - v, 1.35);
        float nearFade = ss(0.8, 3.2, d) * ss(85.0, 26.0, d);
        float wisp = sampleCausScalar(causTex, vec2(uv0.x * 2.4 + vcol.b, v * 1.9 - uTime * 0.26), uTime * 0.45);
        float ribbon = 0.45 + 0.75 * ss(0.14, 0.88, wisp * 0.48);
        vec3 warmBase = vec3(1.00, 0.64, 0.18);
        vec3 coolPlume = mix(vec3(0.14, 0.94, 0.96), vec3(0.76, 0.42, 1.00), max(uv1.x, z * 0.65));
        vec3 plumeCol = mix(warmBase, coolPlume, ss(0.05, 0.62, v)) * edge * vFade * nearFade * ribbon * vcol.g * 0.78;
        outColor = clamp(pow(max(plumeCol * rootRot.z, vec3(0.0)), vec3(1.35)), vec3(0.0), vec3(0.68));
        outAlpha = 1.0;
    } else if (mode < 0.45) {
        float big = ss(0.04, 0.22, vcol.g);
        float radius = .90;
        if (big > 0.0) {
            float an = atan(uv0.y, uv0.x + 1e-4);
            radius += big * (0.05*sin(an*3.0+uTime*5.0+vcol.b*40.0)+0.02*sin(an*5.0-uTime*7.0));
        }
        float r = length(uv0)/radius;
        float disc = 1.0 - ss(0.90, 1.0, r);
        if (disc < 0.01) { outColor = vec3(0.0); outAlpha = 0.0; return; }
        float rim = ss(0.52, 0.98, r);
        float hl = ss(0.34, 0.0, length(uv0 - vec2(-0.36, 0.42))) + 0.5 * ss(0.22, 0.0, length(uv0 - vec2(0.40, -0.42)));
        float thermal = ss(28.0, 22.0, uv1.x) * ss(2.0, 2.5, vcol.a);
        vec3 E = sunE(wp.y, z);
        // Both poles of the bubble see the same local extinction. Evaluate
        // their shared depth term once and keep the directional response.
        vec3 medium = mix(KD,KDF,z);
        vec3 sigma = sgCol(z);
        vec3 above = sigma-medium;
        above = mix(above,vec3(.001),step(abs(above),vec3(.0005)));
        vec3 below = sigma+medium;
        vec3 source = mix(WCOL,PCOL,z)*sigma*exp(medium*min(wp.y,0.0));
        vec3 hi = source * ((1.0-exp(-above*80.0))/above) * 2.7048;
        vec3 lo = source * ((1.0-exp(-below*80.0))/below) * 1.52;
        vec3 thermalTint = mix(vec3(0.28, 0.96, 1.0), vec3(1.0, 0.76, 0.30), 0.55);
        vec3 c = mix(lo, hi, ss(-0.5, 0.8, uv0.y + rim * 0.4)) * (0.55 + 1.25 * rim) + E * hl * 1.8
               + thermalTint * thermal * (0.55 + 1.15 * rim);
        float al = disc * sat(0.06 + rim * rim * rim * 0.92 + hl + thermal * 0.18);
        float T = exp(-SIG.g * d) * ss(0.8, 2.6, d);
        c = c * T + fogIn(camG, rd, d, z) * (1.0 - T);
        outColor = abyssalTonemap(c, rootRot.z);
        outAlpha = al * mix(0.40, 1.0, T);
    } else if (mode < 0.72) {
        float r2 = dot(uv0, uv0);
        float m = exp(-r2 * 6.5) * (1.0 - ss(0.68, 1.0, r2));
        float seed = vcol.g, hue = vcol.b;
        float tw = pow(0.5 + 0.5 * sin(uTime * (0.4 + 0.9 * hs(seed)) + seed * 100.0), 3.5);
        vec3 c = glintPal(hue) * (0.22 + tw * 1.85) * exp(-SIG.g * d) * ss(0.4, 1.6, d) * m * 2.2;
        outColor = abyssalTonemap(c, rootRot.z);
        outAlpha = 1.0;
    } else if (mode < 0.83) {
        // Near-Field 0.5-4m Stereo Parallax Bioluminescent Plankton Motes (soft bokeh halo + crisp star core)
        float r2 = dot(uv0, uv0);
        float core = exp(-r2 * 14.0);
        float halo = exp(-r2 * 3.8) * (1.0 - ss(0.70, 1.0, r2));
        float fade = ss(0.42, 0.92, d) * ss(4.4, 2.7, d) * ss(-0.3, -1.2, wp.y);
        float tw = 0.45 + 0.55 * sin(uTime * (1.4 + uv1.x * 2.4) + vcol.g * 90.0);
        vec3 pal = mix(glintPal(uv1.y), vec3(0.32, 0.96, 1.0), 0.35);
        vec3 c = (pal * halo * 0.65 + mix(pal, vec3(0.95, 1.0, 1.0), 0.6) * core * 1.45) * fade * tw * 1.35;
        outColor = abyssalTonemap(c, rootRot.z);
        outAlpha = 1.0;
    } else if (mode < 0.90) {
        // Tyndall Sunlit Micro-Dust: catches caustic god-ray beams and sparkles brilliantly inside sun shafts!
        float r2 = dot(uv0, uv0);
        float m = exp(-r2 * 5.8) * (1.0 - ss(0.72, 1.0, r2));
        float fade = ss(0.65, 1.8, d) * ss(9.2, 5.2, d) * ss(-0.3, -1.3, wp.y);
        float beam = sampleCausScalar(causTex, causUV(wp) / 17.0, uTime * 0.55);
        float beamLit = 0.25 + 1.85 * ss(0.32, 1.35, beam);
        float tw = 0.58 + 0.42 * sin(uTime * (1.2 + uv1.x * 1.8) + vcol.b * 80.0);
        vec3 dustCol = mix(vec3(0.72, 0.96, 1.00), vec3(1.00, 0.94, 0.78), ss(0.6, 1.4, beam));
        vec3 c = dustCol * (sunE(wp.y, z) * 0.85 + vec3(0.18, 0.52, 0.68)) * beamLit * fade * tw * m * 1.05;
        outColor = abyssalTonemap(c, rootRot.z);
        outAlpha = 1.0;
    } else {
        float r = length(uv0);
        float m = ss(1.0, 0.18, r);
        float fade = ss(18.0, 11.5, d) * ss(0.5, 2.2, d) * ss(-0.3, -1.4, wp.y);
        float tw = 0.6 + 0.4 * sin(uTime * (1.0 + uv1.x * 2.0) + vcol.g * 100.0);
        vec3 c = (sunE(wp.y, z) * 0.95 + ambLight(wp, vec3(0.0, 1.0, 0.0), 1.0, z) * 0.55)
               * mix(vec3(1.0), vec3(0.72, 1.0, 0.92), uv1.x);
        outColor = abyssalTonemap(c * m * m * fade * tw * exp(-SIG.g * d) * 1.45, rootRot.z);
        outAlpha = 1.0;
    }
}
'''

# ---------------------------------------------------------------------------
# 8. AbyssalInteract (Dual-Hand Bioluminescent Wisps + Volumetric Dive Torch + Gossamer Sonar Shell)
# ---------------------------------------------------------------------------

INTERACT_VERT_GLSL = COMMON_VERT_GLSL + r'''
void interactVert(
    vec3 posO, vec4 vcol, vec2 uv0, float uTime, vec4 uInteractParam, vec4 uInteractVel,
    out vec3 outOffset
) {
    float mode = vcol.r;
    if (mode < 0.30) {
        // Hand bioluminescent wisp core (vcol.g < 0.5) & 8 orbiting plankton motes (vcol.g >= 0.5)
        if (vcol.g < 0.5) {
            float breathe = 1.0 + 0.09 * sin(uTime * 2.6 + uInteractParam.y * 6.0) + 0.16 * uInteractParam.z;
            outOffset = posO * (breathe - 1.0);
        } else {
            float seed = vcol.b;
            float orbitAng = uTime * (1.4 + seed * 1.3) + seed * ABY_TAU;
            float rad = 0.030 + 0.022 * fract(seed * 5.7);
            vec3 orbit = vec3(
                cos(orbitAng) * rad,
                sin(orbitAng * 1.3 + seed * 11.0) * rad * 0.72,
                sin(orbitAng) * rad - 0.015 * seed
            );
            // Delicate velocity trail lag when waving hands underwater
            vec3 trail = -uInteractVel.xyz * (0.014 + 0.018 * seed);
            outOffset = orbit + trail;
        }
    } else if (mode < 0.70) {
        // Silky volumetric torch cone subtle organic breathe
        float sway = sin(uTime * 1.8 + uv0.y * 5.0) * 0.012 * uv0.y;
        outOffset = vec3(sway, cos(uTime * 1.4 + uv0.y * 4.0) * 0.010 * uv0.y, 0.0);
    } else {
        // Gossamer sonar shell: subtle acoustic ripple modulation
        float rip = sin(uv0.y * 18.0 - uTime * 7.0) * 0.012;
        outOffset = posO * rip;
    }
}
'''

INTERACT_FRAG_GLSL = COMMON_GLSL + r'''
void interactFrag(
    vec3 posW, vec3 normW, vec3 camW, float twoSide, vec4 vcol, vec2 uv0,
    float uTime, vec4 rootPos, vec4 rootRot, vec4 uInteractParam,
    sampler2D causTex,
    out vec3 outColor, out float outAlpha
) {
    float alpha = sat(uInteractParam.x);
    if (alpha <= 0.002) {
        outColor = vec3(0.0);
        outAlpha = 0.0;
        return;
    }

    vec3 N = normalize(normW) * twoSide;
    vec3 vCam = camW - posW;
    float dist = max(length(vCam), 0.001);
    vec3 V = vCam / dist;
    float ndv = abs(dot(N, V));
    float mode = vcol.r;
    float hue = uInteractParam.y;
    float pulseBoost = uInteractParam.z;
    vec3 bioCol = sonarPalette(hue, rootPos.w);

    if (mode < 0.30) {
        // Hand wisp core + orbiting plankton motes + optional left-hand steer filament
        if (vcol.g < 0.45) {
            float fres = pow(1.0 - sat(ndv), 1.65);
            float core = pow(sat(ndv), 2.4);
            vec3 glow = mix(bioCol, vec3(0.92, 0.99, 1.0), core * 0.55)
                      * (0.34 + fres * 0.95 + core * 0.45)
                      * (1.0 + pulseBoost * 0.85) * alpha;
            outColor = abyssalTonemap(glow, rootRot.z);
        } else if (vcol.g < 0.85) {
            float tw = 0.58 + 0.42 * sin(uTime * 4.2 + vcol.b * 40.0);
            vec3 glow = mix(bioCol, vec3(0.85, 1.0, 0.96), 0.35) * tw * (0.95 + pulseBoost * 0.7) * alpha;
            outColor = abyssalTonemap(glow, rootRot.z);
        } else {
            // Subtle 22 cm steer filament visible only when Left-Hand steer mode is active (uInteractParam.w)
            float steerVis = sat(uInteractParam.w);
            float edge = pow(sat(ndv), 1.4);
            float tipFade = ss(0.0, 0.18, uv0.y) * ss(1.0, 0.15, uv0.y);
            vec3 glow = bioCol * edge * tipFade * 0.38 * alpha * steerVis;
            outColor = abyssalTonemap(glow, rootRot.z);
        }
        outAlpha = 1.0;
    } else if (mode < 0.70) {
        // Soft silky volumetric underwater dive torch cone (ultra-feathered, never blinds the viewer)
        float edge = pow(sat(ndv), 2.15);
        float lenFade = ss(0.0, 0.10, uv0.y) * ss(1.0, 0.08, uv0.y);
        float caus = sampleCausScalar(causTex, vec2(uv0.x * 2.2, uv0.y * 1.8 - uTime * 0.14), uTime * 0.5);
        float filaments = 0.58 + 0.42 * ss(0.15, 0.88, caus * 0.45);
        vec3 beam = mix(bioCol, vec3(0.68, 0.97, 1.0), 0.35)
                  * edge * lenFade * filaments * (0.14 + pulseBoost * 0.12) * alpha;
        outColor = clamp(pow(max(beam * rootRot.z, vec3(0.0)), vec3(1.35)), vec3(0.0), vec3(0.45));
        outAlpha = 1.0;
    } else {
        // Gossamer bioluminescent sonar ripple shell (pure grazing Fresnel + delicate caustic shimmer)
        float fres = pow(1.0 - sat(ndv), 3.1);
        float nearFade = ss(1.6, 3.8, dist);
        vec3 wp = stageToGardenPos(posW, rootPos, rootRot);
        float caus = sampleCausScalar(causTex, wp.xz * 0.11 + vec2(wp.y * 0.08), uTime * 0.75);
        float shimmer = 0.52 + 0.65 * ss(0.18, 0.90, caus * 0.46);
        vec3 shellCol = bioCol * fres * nearFade * shimmer * 0.30 * alpha;
        outColor = clamp(pow(max(shellCol * rootRot.z, vec3(0.0)), vec3(1.35)), vec3(0.0), vec3(0.55));
        outAlpha = 1.0;
    }
}
'''

# Write GLSL files (common optics inlined directly — no #include needed by MaterialX/Filament)
files = {
    "abyssal_solid_vert.glsl": SOLID_VERT_GLSL,
    "abyssal_solid_frag.glsl": SOLID_FRAG_GLSL,
    "abyssal_flora_vert.glsl": FLORA_VERT_GLSL,
    "abyssal_flora_frag.glsl": FLORA_FRAG_GLSL,
    "abyssal_creature_vert.glsl": CREATURE_VERT_GLSL,
    "abyssal_creature_frag.glsl": CREATURE_FRAG_GLSL,
    "abyssal_jelly_vert.glsl": JELLY_VERT_GLSL,
    "abyssal_jelly_frag.glsl": JELLY_FRAG_GLSL,
    "abyssal_water_frag.glsl": WATER_FRAG_GLSL,
    "abyssal_sky_frag.glsl": SKY_FRAG_GLSL,
    "abyssal_fx_vert.glsl": FX_VERT_GLSL,
    "abyssal_fx_frag.glsl": FX_FRAG_GLSL,
    "abyssal_interact_vert.glsl": INTERACT_VERT_GLSL,
    "abyssal_interact_frag.glsl": INTERACT_FRAG_GLSL,
}
for name, content in files.items():
    with open(os.path.join(ASSETS, name), "w", encoding="utf-8") as f:
        f.write(content.strip() + "\n")

def make_dummy_png(path):
    w, h = 4, 4
    raw = b"".join(b"\x00" + bytes([128, 128, 128, 255]) * w for _ in range(h))
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)

make_dummy_png(os.path.join(ASSETS, "placeholder_detail.png"))
make_dummy_png(os.path.join(ASSETS, "placeholder_caus.png"))
make_dummy_png(os.path.join(ASSETS, "placeholder_ground.png"))

with open(os.path.join(COMP, "component.json"), "w") as f:
    f.write("{}\n")
with open(os.path.join(PROJ, "AbyssalShaders.spatialproject"), "w") as f:
    f.write('{"projectName": "AbyssalShaders", "version": "6.3.8"}\n')

def mat_guid(seed_name):
    return str(uuid.uuid5(uuid.NAMESPACE_DNS, f"abyssalgarden.riba2534.{seed_name}"))

USDA = f'''#usda 1.0
(
    defaultPrim = "Root"
    metersPerUnit = 1
    upAxis = "Y"
)

def Xform "Root"
{{
    def Material "AbyssalSolid" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalSolid")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float4 inputs:uHandPosL = (0, 0, 0, 0)
        float4 inputs:uHandPosR = (0, 0, 0, 0)
        float4 inputs:uTorchDir = (0, 0, -1, 0)
        float4 inputs:uSonar0Pos = (0, 0, 0, 0)
        float4 inputs:uSonar0Meta = (0, 2.4, 0, 0)
        float4 inputs:uSonar1Pos = (0, 0, 0, 0)
        float4 inputs:uSonar1Meta = (0, 2.4, 0, 0)
        asset inputs:detailTex = @../Assets/placeholder_detail.png@
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        asset inputs:groundTex = @../Assets/placeholder_ground.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalSolid/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalSolid/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "NormO" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "TwoSide" {{ uniform token info:id = "ND_twosidedsign"; float outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:vcol", "inputs:uv0", "inputs:uTime", "outputs:outOffset"]
            asset inputs:sourceFile = @../Assets/abyssal_solid_vert.glsl@
            string inputs:functionName = "solidVert"
            color4f inputs:vcol.connect = </Root/AbyssalSolid/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalSolid/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalSolid.inputs:uTime>
            float3 outputs:outOffset
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:posO", "inputs:normW", "inputs:normO", "inputs:camW", "inputs:twoSide", "inputs:vcol", "inputs:uv0", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uTorchDir", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "inputs:detailTex", "inputs:causTex", "inputs:groundTex", "outputs:outColor"]
            asset inputs:sourceFile = @../Assets/abyssal_solid_frag.glsl@
            string inputs:functionName = "solidFrag"
            float3 inputs:posW.connect = </Root/AbyssalSolid/PosW.outputs:out>
            float3 inputs:posO.connect = </Root/AbyssalSolid/PosO.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalSolid/NormW.outputs:out>
            float3 inputs:normO.connect = </Root/AbyssalSolid/NormO.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalSolid/CamW.outputs:out>
            float inputs:twoSide.connect = </Root/AbyssalSolid/TwoSide.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalSolid/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalSolid/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalSolid.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalSolid.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalSolid.inputs:rootRot>
            float4 inputs:uHandPosL.connect = </Root/AbyssalSolid.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalSolid.inputs:uHandPosR>
            float4 inputs:uTorchDir.connect = </Root/AbyssalSolid.inputs:uTorchDir>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalSolid.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalSolid.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalSolid.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalSolid.inputs:uSonar1Meta>
            asset inputs:detailTex.connect = </Root/AbyssalSolid.inputs:detailTex>
            asset inputs:causTex.connect = </Root/AbyssalSolid.inputs:causTex>
            asset inputs:groundTex.connect = </Root/AbyssalSolid.inputs:groundTex>
            color3f outputs:outColor
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalSolid/FragCF.outputs:outColor>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalSolid/VertCF.outputs:outOffset>
            token outputs:out
        }}
    }}

    def Material "AbyssalFlora" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalFlora")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float4 inputs:uHandPosL = (0, 0, 0, 0)
        float4 inputs:uHandPosR = (0, 0, 0, 0)
        float4 inputs:uTorchDir = (0, 0, -1, 0)
        float4 inputs:uSonar0Pos = (0, 0, 0, 0)
        float4 inputs:uSonar0Meta = (0, 2.4, 0, 0)
        float4 inputs:uSonar1Pos = (0, 0, 0, 0)
        float4 inputs:uSonar1Meta = (0, 2.4, 0, 0)
        asset inputs:detailTex = @../Assets/placeholder_detail.png@
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalFlora/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalFlora/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "TwoSide" {{ uniform token info:id = "ND_twosidedsign"; float outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}
        def Shader "Uv1" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 1; float2 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posO", "inputs:vcol", "inputs:uv0", "inputs:uTime", "inputs:rootRot", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "outputs:outOffset"]
            asset inputs:sourceFile = @../Assets/abyssal_flora_vert.glsl@
            string inputs:functionName = "floraVert"
            float3 inputs:posO.connect = </Root/AbyssalFlora/PosO.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalFlora/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalFlora/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalFlora.inputs:uTime>
            float4 inputs:rootRot.connect = </Root/AbyssalFlora.inputs:rootRot>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalFlora.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalFlora.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalFlora.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalFlora.inputs:uSonar1Meta>
            float3 outputs:outOffset
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:normW", "inputs:camW", "inputs:twoSide", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uTorchDir", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "inputs:detailTex", "inputs:causTex", "outputs:outColor"]
            asset inputs:sourceFile = @../Assets/abyssal_flora_frag.glsl@
            string inputs:functionName = "floraFrag"
            float3 inputs:posW.connect = </Root/AbyssalFlora/PosW.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalFlora/NormW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalFlora/CamW.outputs:out>
            float inputs:twoSide.connect = </Root/AbyssalFlora/TwoSide.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalFlora/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalFlora/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalFlora/Uv1.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalFlora.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalFlora.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalFlora.inputs:rootRot>
            float4 inputs:uHandPosL.connect = </Root/AbyssalFlora.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalFlora.inputs:uHandPosR>
            float4 inputs:uTorchDir.connect = </Root/AbyssalFlora.inputs:uTorchDir>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalFlora.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalFlora.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalFlora.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalFlora.inputs:uSonar1Meta>
            asset inputs:detailTex.connect = </Root/AbyssalFlora.inputs:detailTex>
            asset inputs:causTex.connect = </Root/AbyssalFlora.inputs:causTex>
            color3f outputs:outColor
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalFlora/FragCF.outputs:outColor>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalFlora/VertCF.outputs:outOffset>
            token outputs:out
        }}
    }}

    def Material "AbyssalCreature" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalCreature")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float inputs:mantaPhase = 0
        float inputs:mantaExcite = 0
        float4 inputs:uHandPosL = (0, 0, 0, 0)
        float4 inputs:uHandPosR = (0, 0, 0, 0)
        float4 inputs:uTorchDir = (0, 0, -1, 0)
        float4 inputs:uSonar0Pos = (0, 0, 0, 0)
        float4 inputs:uSonar0Meta = (0, 2.4, 0, 0)
        float4 inputs:uSonar1Pos = (0, 0, 0, 0)
        float4 inputs:uSonar1Meta = (0, 2.4, 0, 0)
        asset inputs:detailTex = @../Assets/placeholder_detail.png@
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalCreature/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalCreature/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "NormO" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}
        def Shader "Uv1" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 1; float2 outputs:out }}
        def Shader "Uv2" {{ uniform token info:id = "ND_texcoord_vector4"; int inputs:index = 2; float4 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posO", "inputs:normW", "inputs:normO", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uv2", "inputs:uTime", "inputs:rootRot", "inputs:mantaPhase", "inputs:mantaExcite", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "outputs:outOffset", "outputs:outNorm"]
            asset inputs:sourceFile = @../Assets/abyssal_creature_vert.glsl@
            string inputs:functionName = "creatureVert"
            float3 inputs:posO.connect = </Root/AbyssalCreature/PosO.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalCreature/NormW.outputs:out>
            float3 inputs:normO.connect = </Root/AbyssalCreature/NormO.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalCreature/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalCreature/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalCreature/Uv1.outputs:out>
            float4 inputs:uv2.connect = </Root/AbyssalCreature/Uv2.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalCreature.inputs:uTime>
            float4 inputs:rootRot.connect = </Root/AbyssalCreature.inputs:rootRot>
            float inputs:mantaPhase.connect = </Root/AbyssalCreature.inputs:mantaPhase>
            float inputs:mantaExcite.connect = </Root/AbyssalCreature.inputs:mantaExcite>
            float4 inputs:uHandPosL.connect = </Root/AbyssalCreature.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalCreature.inputs:uHandPosR>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalCreature.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalCreature.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalCreature.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalCreature.inputs:uSonar1Meta>
            float3 outputs:outOffset
            float3 outputs:outNorm
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:normW", "inputs:camW", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:mantaPhase", "inputs:mantaExcite", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uTorchDir", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "inputs:detailTex", "inputs:causTex", "outputs:outColor"]
            asset inputs:sourceFile = @../Assets/abyssal_creature_frag.glsl@
            string inputs:functionName = "creatureFrag"
            float3 inputs:posW.connect = </Root/AbyssalCreature/PosW.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalCreature/NormW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalCreature/CamW.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalCreature/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalCreature/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalCreature/Uv1.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalCreature.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalCreature.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalCreature.inputs:rootRot>
            float inputs:mantaPhase.connect = </Root/AbyssalCreature.inputs:mantaPhase>
            float inputs:mantaExcite.connect = </Root/AbyssalCreature.inputs:mantaExcite>
            float4 inputs:uHandPosL.connect = </Root/AbyssalCreature.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalCreature.inputs:uHandPosR>
            float4 inputs:uTorchDir.connect = </Root/AbyssalCreature.inputs:uTorchDir>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalCreature.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalCreature.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalCreature.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalCreature.inputs:uSonar1Meta>
            asset inputs:detailTex.connect = </Root/AbyssalCreature.inputs:detailTex>
            asset inputs:causTex.connect = </Root/AbyssalCreature.inputs:causTex>
            color3f outputs:outColor
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalCreature/FragCF.outputs:outColor>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalCreature/VertCF.outputs:outOffset>
            float3 inputs:normal.connect = </Root/AbyssalCreature/VertCF.outputs:outNorm>
            token outputs:out
        }}
    }}

    def Material "AbyssalJelly" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalJelly")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float4 inputs:uHandPosL = (0, 0, 0, 0)
        float4 inputs:uHandPosR = (0, 0, 0, 0)
        float4 inputs:uSonar0Pos = (0, 0, 0, 0)
        float4 inputs:uSonar0Meta = (0, 2.4, 0, 0)
        float4 inputs:uSonar1Pos = (0, 0, 0, 0)
        float4 inputs:uSonar1Meta = (0, 2.4, 0, 0)
        token outputs:mtlx:surface.connect = </Root/AbyssalJelly/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalJelly/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "TwoSide" {{ uniform token info:id = "ND_twosidedsign"; float outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}
        def Shader "Uv1" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 1; float2 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posO", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uTime", "inputs:rootRot", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "outputs:outOffset"]
            asset inputs:sourceFile = @../Assets/abyssal_jelly_vert.glsl@
            string inputs:functionName = "jellyVert"
            float3 inputs:posO.connect = </Root/AbyssalJelly/PosO.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalJelly/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalJelly/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalJelly/Uv1.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalJelly.inputs:uTime>
            float4 inputs:rootRot.connect = </Root/AbyssalJelly.inputs:rootRot>
            float4 inputs:uHandPosL.connect = </Root/AbyssalJelly.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalJelly.inputs:uHandPosR>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalJelly.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalJelly.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalJelly.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalJelly.inputs:uSonar1Meta>
            float3 outputs:outOffset
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:normW", "inputs:camW", "inputs:twoSide", "inputs:vcol", "inputs:uv0", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:uHandPosL", "inputs:uHandPosR", "inputs:uSonar0Pos", "inputs:uSonar0Meta", "inputs:uSonar1Pos", "inputs:uSonar1Meta", "outputs:outColor", "outputs:outAlpha"]
            asset inputs:sourceFile = @../Assets/abyssal_jelly_frag.glsl@
            string inputs:functionName = "jellyFrag"
            float3 inputs:posW.connect = </Root/AbyssalJelly/PosW.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalJelly/NormW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalJelly/CamW.outputs:out>
            float inputs:twoSide.connect = </Root/AbyssalJelly/TwoSide.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalJelly/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalJelly/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalJelly.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalJelly.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalJelly.inputs:rootRot>
            float4 inputs:uHandPosL.connect = </Root/AbyssalJelly.inputs:uHandPosL>
            float4 inputs:uHandPosR.connect = </Root/AbyssalJelly.inputs:uHandPosR>
            float4 inputs:uSonar0Pos.connect = </Root/AbyssalJelly.inputs:uSonar0Pos>
            float4 inputs:uSonar0Meta.connect = </Root/AbyssalJelly.inputs:uSonar0Meta>
            float4 inputs:uSonar1Pos.connect = </Root/AbyssalJelly.inputs:uSonar1Pos>
            float4 inputs:uSonar1Meta.connect = </Root/AbyssalJelly.inputs:uSonar1Meta>
            color3f outputs:outColor
            float outputs:outAlpha
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalJelly/FragCF.outputs:outColor>
            float inputs:opacity.connect = </Root/AbyssalJelly/FragCF.outputs:outAlpha>
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalJelly/VertCF.outputs:outOffset>
            token outputs:out
        }}
    }}

    def Material "AbyssalWater" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalWater")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalWater/UnlitSurface.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:camW", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:causTex", "outputs:outColor"]
            asset inputs:sourceFile = @../Assets/abyssal_water_frag.glsl@
            string inputs:functionName = "waterFrag"
            float3 inputs:posW.connect = </Root/AbyssalWater/PosW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalWater/CamW.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalWater.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalWater.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalWater.inputs:rootRot>
            asset inputs:causTex.connect = </Root/AbyssalWater.inputs:causTex>
            color3f outputs:outColor
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalWater/FragCF.outputs:outColor>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
    }}

    def Material "AbyssalSky" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalSky")}"
        }}
    )
    {{
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        token outputs:mtlx:surface.connect = </Root/AbyssalSky/UnlitSurface.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:camW", "inputs:rootPos", "inputs:rootRot", "outputs:outColor"]
            asset inputs:sourceFile = @../Assets/abyssal_sky_frag.glsl@
            string inputs:functionName = "skyFrag"
            float3 inputs:posW.connect = </Root/AbyssalSky/PosW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalSky/CamW.outputs:out>
            float4 inputs:rootPos.connect = </Root/AbyssalSky.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalSky.inputs:rootRot>
            color3f outputs:outColor
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalSky/FragCF.outputs:outColor>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
    }}

    def Material "AbyssalFx" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalFx")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float4 inputs:uSwimFlow = (0, 0, 0, 0)
        float4 inputs:uEyeCenter = (0, 0, 0, 0)
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalFx/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalFx/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}
        def Shader "Uv1" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 1; float2 outputs:out }}
        def Shader "Uv2" {{ uniform token info:id = "ND_texcoord_vector4"; int inputs:index = 2; float4 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posO", "inputs:camW", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uv2", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:uSwimFlow", "inputs:uEyeCenter", "outputs:outOffset"]
            asset inputs:sourceFile = @../Assets/abyssal_fx_vert.glsl@
            string inputs:functionName = "fxVert"
            float3 inputs:posO.connect = </Root/AbyssalFx/PosO.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalFx/CamW.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalFx/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalFx/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalFx/Uv1.outputs:out>
            float4 inputs:uv2.connect = </Root/AbyssalFx/Uv2.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalFx.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalFx.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalFx.inputs:rootRot>
            float4 inputs:uSwimFlow.connect = </Root/AbyssalFx.inputs:uSwimFlow>
            float4 inputs:uEyeCenter.connect = </Root/AbyssalFx.inputs:uEyeCenter>
            float3 outputs:outOffset
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:normW", "inputs:camW", "inputs:vcol", "inputs:uv0", "inputs:uv1", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:causTex", "outputs:outColor", "outputs:outAlpha"]
            asset inputs:sourceFile = @../Assets/abyssal_fx_frag.glsl@
            string inputs:functionName = "fxFrag"
            float3 inputs:posW.connect = </Root/AbyssalFx/PosW.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalFx/NormW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalFx/CamW.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalFx/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalFx/Uv0.outputs:out>
            float2 inputs:uv1.connect = </Root/AbyssalFx/Uv1.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalFx.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalFx.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalFx.inputs:rootRot>
            asset inputs:causTex.connect = </Root/AbyssalFx.inputs:causTex>
            color3f outputs:outColor
            float outputs:outAlpha
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalFx/FragCF.outputs:outColor>
            float inputs:opacity.connect = </Root/AbyssalFx/FragCF.outputs:outAlpha>
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalFx/VertCF.outputs:outOffset>
            token outputs:out
        }}
    }}

    def Material "AbyssalInteract" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{mat_guid("AbyssalInteract")}"
        }}
    )
    {{
        float inputs:uTime = 0
        float4 inputs:rootPos = (0, 0, 0, 0)
        float4 inputs:rootRot = (1, 0, 0.62, 1)
        float4 inputs:uInteractParam = (0, 0.1, 0, 0)
        float4 inputs:uInteractVel = (0, 0, 0, 0)
        asset inputs:causTex = @../Assets/placeholder_caus.png@
        token outputs:mtlx:surface.connect = </Root/AbyssalInteract/UnlitSurface.outputs:out>
        token outputs:spatial:vertex.connect = </Root/AbyssalInteract/GeomMod.outputs:out>

        def Shader "PosW" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "PosO" {{ uniform token info:id = "ND_position_vector3"; string inputs:space = "object"; float3 outputs:out }}
        def Shader "NormW" {{ uniform token info:id = "ND_normal_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "CamW" {{ uniform token info:id = "ND__cameraposition_vector3"; string inputs:space = "world"; float3 outputs:out }}
        def Shader "TwoSide" {{ uniform token info:id = "ND_twosidedsign"; float outputs:out }}
        def Shader "VCol" {{ uniform token info:id = "ND_geomcolor_color4"; color4f outputs:out }}
        def Shader "Uv0" {{ uniform token info:id = "ND_texcoord_vector2"; int inputs:index = 0; float2 outputs:out }}

        def NodeGraph "VertCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posO", "inputs:vcol", "inputs:uv0", "inputs:uTime", "inputs:uInteractParam", "inputs:uInteractVel", "outputs:outOffset"]
            asset inputs:sourceFile = @../Assets/abyssal_interact_vert.glsl@
            string inputs:functionName = "interactVert"
            float3 inputs:posO.connect = </Root/AbyssalInteract/PosO.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalInteract/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalInteract/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalInteract.inputs:uTime>
            float4 inputs:uInteractParam.connect = </Root/AbyssalInteract.inputs:uInteractParam>
            float4 inputs:uInteractVel.connect = </Root/AbyssalInteract.inputs:uInteractVel>
            float3 outputs:outOffset
        }}

        def NodeGraph "FragCF" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = ["inputs:sourceFile", "inputs:functionName", "inputs:posW", "inputs:normW", "inputs:camW", "inputs:twoSide", "inputs:vcol", "inputs:uv0", "inputs:uTime", "inputs:rootPos", "inputs:rootRot", "inputs:uInteractParam", "inputs:causTex", "outputs:outColor", "outputs:outAlpha"]
            asset inputs:sourceFile = @../Assets/abyssal_interact_frag.glsl@
            string inputs:functionName = "interactFrag"
            float3 inputs:posW.connect = </Root/AbyssalInteract/PosW.outputs:out>
            float3 inputs:normW.connect = </Root/AbyssalInteract/NormW.outputs:out>
            float3 inputs:camW.connect = </Root/AbyssalInteract/CamW.outputs:out>
            float inputs:twoSide.connect = </Root/AbyssalInteract/TwoSide.outputs:out>
            color4f inputs:vcol.connect = </Root/AbyssalInteract/VCol.outputs:out>
            float2 inputs:uv0.connect = </Root/AbyssalInteract/Uv0.outputs:out>
            float inputs:uTime.connect = </Root/AbyssalInteract.inputs:uTime>
            float4 inputs:rootPos.connect = </Root/AbyssalInteract.inputs:rootPos>
            float4 inputs:rootRot.connect = </Root/AbyssalInteract.inputs:rootRot>
            float4 inputs:uInteractParam.connect = </Root/AbyssalInteract.inputs:uInteractParam>
            asset inputs:causTex.connect = </Root/AbyssalInteract.inputs:causTex>
            color3f outputs:outColor
            float outputs:outAlpha
        }}

        def Shader "UnlitSurface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = </Root/AbyssalInteract/FragCF.outputs:outColor>
            float inputs:opacity.connect = </Root/AbyssalInteract/FragCF.outputs:outAlpha>
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
        def Shader "GeomMod" {{
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/AbyssalInteract/VertCF.outputs:outOffset>
            token outputs:out
        }}
    }}

    def Sphere "BindSolid" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalSolid>; double radius = 0.05 }}
    def Sphere "BindFlora" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalFlora>; double radius = 0.05 }}
    def Sphere "BindCreature" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalCreature>; double radius = 0.05 }}
    def Sphere "BindJelly" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalJelly>; double radius = 0.05 }}
    def Sphere "BindWater" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalWater>; double radius = 0.05 }}
    def Sphere "BindSky" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalSky>; double radius = 0.05 }}
    def Sphere "BindFx" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalFx>; double radius = 0.05 }}
    def Sphere "BindInteract" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{ rel material:binding = </Root/AbyssalInteract>; double radius = 0.05 }}
}}
'''

with open(os.path.join(SCENES, "AbyssalShaders.usda"), "w", encoding="utf-8") as f:
    lines = []
    for line in USDA.splitlines():
        if "; " in line:
            indent = line[:len(line) - len(line.lstrip())]
            head, rest = line.split("{", 1)
            body = rest.rsplit("}", 1)[0]
            lines.append(head.rstrip())
            lines.append(f"{indent}{{")
            for stmt in body.split(";"):
                s = stmt.strip()
                if s:
                    lines.append(f"{indent}    {s}")
            lines.append(f"{indent}}}")
        else:
            lines.append(line)
    f.write("\n".join(lines) + "\n")

if "--source-only" in sys.argv:
    sys.exit(0)

# Package an existing project offline with the SDK's spatialbundle tool.
# Give the compiler a fresh cache and anonymous paths for the embedded
# MaterialX source references. This route never contacts a headset.
if "--spatialbundle" in sys.argv:
    binary = Path(sys.argv[sys.argv.index("--spatialbundle") + 1]).expanduser().resolve(strict=True)
    if binary.name != "spatialbundle" or not binary.is_file():
        raise SystemExit("Expected the Spatial Editor SDK spatialbundle executable")
    with tempfile.TemporaryDirectory(prefix="abyssal_", dir="/tmp") as staging_dir:
        work = Path(staging_dir)
        sdk = binary.parent
        exe = work / "MacOS" / binary.name
        exe.parent.mkdir()
        for tool in (binary.name, "matc"):
            shutil.copy2(sdk / tool, exe.parent / tool)
        shutil.copytree(sdk / "resources", exe.parent / "resources")
        for name in ("Resources", "Frameworks"):
            (work / name).symlink_to(sdk.parent / name, target_is_directory=True)
        (exe.parent / "config").symlink_to(sdk / "config", target_is_directory=True)
        project = work / "shader-project"
        sources = project / "Sources"
        shutil.copytree(Path(PROJ) / "Sources", sources)
        shutil.copy2(Path(PROJ) / "AbyssalShaders.spatialproject", project)
        artifact = work / "abyssal.bundle"
        # Keep Scenes/ in the internal material names used by the app.
        subprocess.run([
            str(exe), "pack", "--project-dir", str(project), "--scene-dir", str(sources),
            "--formats", "usda", "--recursive", "--compress-textures", "--force-build",
            "--scene-files", str(sources / "Scenes" / "AbyssalShaders.usda"),
            "--log-level", "error", "--output-bundle", str(artifact),
        ], check=True)
        if not artifact.is_file() or artifact.stat().st_size == 0:
            raise SystemExit("No bundle produced")
        shutil.copyfile(artifact, Path(APP_ASSETS) / artifact.name)
    sys.exit(0)

staging = tempfile.TemporaryDirectory(prefix="abyssal_shader_")
sidecar_dir = staging.name
out_bundle = os.path.join(APP_ASSETS, "abyssal.bundle")

cmd = [
    "pico-cli", "editor", "pack",
    "--project", os.path.join(PROJ, "AbyssalShaders.spatialproject"),
    "--output-path", os.path.join(sidecar_dir, "abyssal.bundle"),
    "--sidecar-dir", sidecar_dir,
    "--bundle-name", "abyssal",
    "--format", "json",
]
print("Packing ShaderGraph bundle:", " ".join(cmd))
res = subprocess.run(cmd, capture_output=True, text=True)
print(res.stdout[-2500:] if len(res.stdout) > 2500 else res.stdout)
if res.returncode != 0:
    print("STDERR:", res.stderr[-2000:], file=sys.stderr)
    sys.exit(res.returncode)
shutil.copyfile(os.path.join(sidecar_dir, "abyssal.bundle"), out_bundle)
print("Bundle built successfully:", out_bundle, os.path.getsize(out_bundle), "bytes")

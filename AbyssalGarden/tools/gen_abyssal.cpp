// Portions adapted from Noniv/abyssal-garden (MIT).
// Copyright (c) 2026 Maksymilian Dendura. See app/src/main/assets/THIRD_PARTY_NOTICES.txt.
// Procedural world, geometry, and texture generator
// for Abyssal Garden (PICO Space Pro).
// Build & run: clang++ -O3 -std=c++20 -pthread tools/gen_abyssal.cpp -lz -o /tmp/gen_abyssal && /tmp/gen_abyssal app/src/main/assets/abyssal

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <set>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
#include <zlib.h>

namespace fs = std::filesystem;

static constexpr float PI = 3.14159265358979323846f;
static constexpr float TAU = 6.28318530717958647692f;

// ---------------------------------------------------------------------------
// Deterministic PRNG & Math (ported 1:1 from Abyssal Garden JS/WGSL)
// ---------------------------------------------------------------------------

struct Rng {
    uint32_t s = 20261110u;
    void seed(int k) { s = static_cast<uint32_t>(20261110 + k * 7919); }
    float next() {
        s += 1831565813u;
        uint32_t t = (s ^ (s >> 15)) * (1u | s);
        t = (t + ((t ^ (t >> 7)) * (61u | t))) ^ t;
        return static_cast<float>(t ^ (t >> 14)) / 4294967296.0f;
    }
    float range(float a, float b) { return a + (b - a) * next(); }
};

static inline float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
static inline float lerpf(float a, float b, float t) { return a + (b - a) * t; }
static inline float fractf(float x) { return x - std::floor(x); }
static inline float ss(float a, float b, float x) {
    float t = clampf((x - a) / (b - a), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}
static inline float smax(float a, float b, float k) {
    float h = std::max(k - std::fabs(a - b), 0.0f) / k;
    return std::max(a, b) + h * h * k * 0.25f;
}
static inline float smin(float a, float b, float k) { return -smax(-a, -b, k); }

struct V2 { float x = 0, y = 0; };
struct V3 {
    float x = 0, y = 0, z = 0;
    V3 operator+(const V3& o) const { return {x + o.x, y + o.y, z + o.z}; }
    V3 operator-(const V3& o) const { return {x - o.x, y - o.y, z - o.z}; }
    V3 operator*(float s) const { return {x * s, y * s, z * s}; }
    V3 operator-() const { return {-x, -y, -z}; }
};
struct V4 { float x = 0, y = 0, z = 0, w = 0; };

static inline float dot3(V3 a, V3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static inline V3 cross3(V3 a, V3 b) {
    return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
}
static inline float len3(V3 a) { return std::sqrt(dot3(a, a)); }
static inline float len2(float x, float y) { return std::sqrt(x * x + y * y); }
static inline V3 norm3(V3 a) {
    float l = len3(a);
    return l > 1e-6f ? a * (1.0f / l) : V3{0, 1, 0};
}

static inline V4 qAxis(V3 ax, float rad) {
    ax = norm3(ax);
    float s = std::sin(rad * 0.5f);
    return {ax.x * s, ax.y * s, ax.z * s, std::cos(rad * 0.5f)};
}
static inline V4 qMul(V4 a, V4 b) {
    return {
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z
    };
}
static inline V3 qRot(V4 q, V3 v) {
    V3 qv{q.x, q.y, q.z};
    V3 t = cross3(qv, v) * 2.0f;
    return v + t * q.w + cross3(qv, t);
}
static inline V4 qFromUp(V3 n) {
    if (n.y < -0.9999f) return {1, 0, 0, 0};
    V4 r{n.z, 0.0f, -n.x, 1.0f + n.y};
    float l = std::sqrt(r.x * r.x + r.y * r.y + r.z * r.z + r.w * r.w);
    return {r.x / l, r.y / l, r.z / l, r.w / l};
}
static inline V4 qRand(Rng& rng) {
    V4 q{rng.range(-1, 1), rng.range(-1, 1), rng.range(-1, 1), rng.range(-1, 1)};
    float l = std::sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w);
    if (l < 1e-6f) return {0, 0, 0, 1};
    return {q.x / l, q.y / l, q.z / l, q.w / l};
}

// WGSL hash & noise (exact port of ts)
static inline float h31(V3 p) {
    V3 q{fractf(p.x * 0.1031f), fractf(p.y * 0.1030f), fractf(p.z * 0.0973f)};
    float d = q.x * (q.y + 33.33f) + q.y * (q.z + 33.33f) + q.z * (q.x + 33.33f);
    q.x += d; q.y += d; q.z += d;
    return fractf((q.x + q.y) * q.z);
}
static inline V3 h33(V3 p) {
    V3 q{fractf(p.x * 0.1031f), fractf(p.y * 0.1030f), fractf(p.z * 0.0973f)};
    float d = q.x * (q.y + 33.33f) + q.y * (q.x + 33.33f) + q.z * (q.z + 33.33f);
    q.x += d; q.y += d; q.z += d;
    return {
        fractf((q.x + q.y) * q.z),
        fractf((q.x + q.x) * q.y),
        fractf((q.y + q.x) * q.x)
    };
}
static inline float vn_wgsl(V3 p) {
    V3 i{std::floor(p.x), std::floor(p.y), std::floor(p.z)};
    V3 f{p.x - i.x, p.y - i.y, p.z - i.z};
    V3 u{f.x * f.x * (3.0f - 2.0f * f.x), f.y * f.y * (3.0f - 2.0f * f.y), f.z * f.z * (3.0f - 2.0f * f.z)};
    float a = lerpf(lerpf(h31(i), h31({i.x + 1, i.y, i.z}), u.x),
                    lerpf(h31({i.x, i.y + 1, i.z}), h31({i.x + 1, i.y + 1, i.z}), u.x), u.y);
    float b = lerpf(lerpf(h31({i.x, i.y, i.z + 1}), h31({i.x + 1, i.y, i.z + 1}), u.x),
                    lerpf(h31({i.x, i.y + 1, i.z + 1}), h31({i.x + 1, i.y + 1, i.z + 1}), u.x), u.y);
    return lerpf(a, b, u.z);
}
static inline float fbm_wgsl(V3 p, int n) {
    float a = 0.5f, s = 0.0f;
    V3 q = p;
    for (int i = 0; i < n; ++i) {
        s += a * vn_wgsl(q);
        q = {q.x * 2.03f + 17.1f, q.y * 2.03f + 31.7f, q.z * 2.03f + 5.3f};
        a *= 0.5f;
    }
    return s / (1.0f - 2.0f * a);
}
static inline float wor_wgsl(V3 p) {
    V3 i{std::floor(p.x), std::floor(p.y), std::floor(p.z)};
    V3 f{p.x - i.x, p.y - i.y, p.z - i.z};
    float d = 9.0f;
    for (int x = -1; x <= 1; ++x)
        for (int y = -1; y <= 1; ++y)
            for (int z = -1; z <= 1; ++z) {
                V3 o{(float)x, (float)y, (float)z};
                V3 r = o + h33(i + o) - f;
                d = std::min(d, dot3(r, r));
            }
    return std::sqrt(d);
}

// JS hash & noise (dt / Ur / mt)
static inline float dt_js(int x, int y, int z) {
    uint32_t r = static_cast<uint32_t>(x) * 374761393u + static_cast<uint32_t>(y) * 668265263u + static_cast<uint32_t>(z) * 1274126177u;
    r = (r ^ (r >> 13)) * 1274126177u;
    return static_cast<float>(r ^ (r >> 16)) / 4294967296.0f;
}
static inline float ur_js(float x, float y, float z) {
    int ix = (int)std::floor(x), iy = (int)std::floor(y), iz = (int)std::floor(z);
    float sx = x - ix, sy = y - iy, sz = z - iz;
    sx = sx * sx * (3 - 2 * sx); sy = sy * sy * (3 - 2 * sy); sz = sz * sz * (3 - 2 * sz);
    float f = lerpf(lerpf(dt_js(ix, iy, iz), dt_js(ix + 1, iy, iz), sx),
                    lerpf(dt_js(ix, iy + 1, iz), dt_js(ix + 1, iy + 1, iz), sx), sy);
    float m = lerpf(lerpf(dt_js(ix, iy, iz + 1), dt_js(ix + 1, iy, iz + 1), sx),
                    lerpf(dt_js(ix, iy + 1, iz + 1), dt_js(ix + 1, iy + 1, iz + 1), sx), sy);
    return lerpf(f, m, sz);
}
static inline float mt_js(float x, float y, float z, int n = 4) {
    float o = 0.5f, l = 0.0f;
    for (int s = 0; s < n; ++s) {
        l += o * ur_js(x, y, z);
        x = x * 2.03f + 17.1f; y = y * 2.03f + 31.7f; z = z * 2.03f + 5.3f;
        o *= 0.5f;
    }
    return l / (1.0f - 2.0f * o);
}

static inline float seg2(V2 p, V2 a, V2 b) {
    V2 pa{p.x - a.x, p.y - a.y}, ba{b.x - a.x, b.y - a.y};
    float denom = std::max(ba.x * ba.x + ba.y * ba.y, 1e-4f);
    float h = clampf((pa.x * ba.x + pa.y * ba.y) / denom, 0.0f, 1.0f);
    return len2(pa.x - ba.x * h, pa.y - ba.y * h);
}
static inline float seg3(V3 p, V3 a, V3 b) {
    V3 pa = p - a, ba = b - a;
    float denom = std::max(dot3(ba, ba), 1e-4f);
    float h = clampf(dot3(pa, ba) / denom, 0.0f, 1.0f);
    return len3(pa - ba * h);
}

// ---------------------------------------------------------------------------
// Exact Abyssal Garden Scene Tables (ns, ss, rs, os, c0, is, Yt, r1, Cr, Nr)
// ---------------------------------------------------------------------------

static const float NS_PILLARS[][8] = {
    {-37,-42,-33,-22,9,-7,3.5f,2}, {-29,-15,-33,5,12,-14,3,2}, {-36,11,-30,27,9,-5,4,2},
    {30,-45,35,-27,9,-9,4,2}, {37,-20,31,-3,11,-16,3,2}, {32,5,35,9,7,-8,4,2},
    {19,-15,19,-15,4.4f,-6,2,1.5f}, {6,-88,6,-88,10,-34,0,0}, {0,-106,0,-106,8,3,2,2},
    {44,6,47,-8,7,-17,3,1}, {33,29,37,12,9,-19,-6.5f,0}, {74,14,74,14,8,-15,3,1},
    {-84,-34,-80,-12,10,-7,6,2}, {-78,-6,-83,12,12,-13,5,2}, {-82,18,-79,32,9,-8,6,2},
    {-17,62,-19,78,10,-6,9,3}, {-21,84,-18,100,11,-9,8,3}, {22,67,24,80,7,-11,6,2},
    {-16,122,34,122,9,-27,3,2}
};
static const float SS_ARCHES[][7] = {
    {-23,-9.5f,-16,0.3f,4.2f,1.4f,1.2f},
    {0,-45,-34,1.57f,14,2.7f,1.2f},
    {-40,-45,44,1.57f,10,2.2f,1.3f}
};
static const float RS_TUNNELS[][7] = {
    {19,-21,-23,2.5f,19,-21,-7},
    {9,-37,108,4.2f,9,-34,136}
};
static const float OS_CLEARINGS[][6] = {
    {0,-45,0,35,22,10}, {0,-86,0,-86,46,12}, {42,24,74,6,22,10}, {72,-26,72,-26,26,10},
    {-60,-36,-60,36,13,8}, {-60,42,-18,46,12,8}, {4,58,8,100,24,10}, {-34,-74,-56,-46,11,8}
};
static const float IS_MEADOWS[][3] = {
    {14,6,13}, {-4,20,9}, {6,84,30}, {-58,8,10}, {50,30,12}, {8,-70,10}, {-12,-98,9},
    {-36,44,9}, {-46,-60,9}, {24,42,8}, {-56,26,9}, {-44,38,8}, {-10,44,8}, {12,24,8}, {-50,-45,8}
};
static const float YT_VP[6][6] = {
    {10, 1.3f, 7, -9, -31, -10},
    {50, 1.3f, 34, 58, -23, 8},
    {-26, 2.2f, -100, 0, -9, -108},
    {-55, 1.5f, -18, -60, -30, 8},
    {10, 1.2f, -62, 6, -22, -90},
    {3, 1.6f, 62, 1, -28, 100}
};

static inline float l0_violet(float x, float z) {
    return ss(44.0f, 26.0f, len2(x - 6.0f, z - 84.0f));
}
static inline float en_meadow(float x, float z) {
    float c = ss(0.54f, 0.66f, mt_js(x * 0.03f, 7.0f, z * 0.03f, 3)) * 0.9f;
    for (const auto& r : IS_MEADOWS) c = std::max(c, ss(r[2], r[2] * 0.45f, len2(x - r[0], z - r[1])));
    return c * ss(0.3f, 0.55f, mt_js(x * 0.17f, 1.0f, z * 0.17f, 2) + c * 0.25f);
}

// Exact WGSL dens(p) SDF
static float dens(V3 p) {
    V3 w{fbm_wgsl(p * 0.04f + V3{11, 11, 11}, 3) - 0.5f,
         fbm_wgsl(p * 0.04f + V3{47, 47, 47}, 3) - 0.5f,
         fbm_wgsl(p * 0.04f + V3{83, 83, 83}, 3) - 0.5f};
    V3 q{p.x + w.x * 15.0f, p.y + w.y * 6.0f, p.z + w.z * 15.0f};
    float g0 = -45.5f + 7.0f * (fbm_wgsl({q.x * 0.011f, q.z * 0.011f, 3.0f}, 4) - 0.5f)
                      + 1.6f * (fbm_wgsl({q.x * 0.07f, q.z * 0.07f, 9.0f}, 3) - 0.5f);
    float tn = 3.0f * (fbm_wgsl({q.x * 0.09f, q.z * 0.09f, 2.0f}, 3) - 0.5f);

    float dm = -1e3f, de = 1e3f;
    for (const auto& a : NS_PILLARS) {
        float yr = clampf((p.y - g0) / (a[5] - g0), 0.0f, 1.3f);
        float e = seg2({q.x, q.z}, {a[0], a[1]}, {a[2], a[3]}) - a[4];
        e -= a[6] * ss(0.3f, 0.92f, yr) + 3.0f * (1.0f - yr) * (1.0f - yr)
             - a[7] * ss(0.0f, 0.5f, yr) * (1.0f - ss(0.5f, 1.0f, yr));
        dm = smax(dm, smin(-e, a[5] + tn - p.y, 3.0f), 2.5f);
        de = std::min(de, e);
    }
    float clr = 0.0f;
    for (const auto& a : OS_CLEARINGS) {
        clr = std::max(clr, 1.0f - ss(0.0f, a[5], seg2({q.x, q.z}, {a[0], a[1]}, {a[2], a[3]}) - a[4]));
    }
    float rad = len2(p.x, p.z) + w.x * 14.0f;
    float n = fbm_wgsl({q.x * 0.0125f, q.z * 0.0125f, 1.7f}, 4);
    float ring = ss(156.0f, 172.0f, rad);
    float plat = std::max(ss(0.5f, 0.565f, n) * (1.0f - clr), ring);
    float th = g0 + plat * lerpf(26.0f + 17.0f * fbm_wgsl({q.x * 0.03f, q.z * 0.03f, 5.0f}, 2), 60.0f, ring);

    float d = smax(g0 + 4.5f * ss(10.0f, 0.0f, de) - p.y, dm, 3.0f);
    d = smax(d, (th - p.y) * 0.7f, 3.0f);

    for (const auto& a : SS_ARCHES) {
        V3 r = p + w * 3.0f - V3{a[0], a[1], a[2]};
        float cs = std::cos(a[3]), sn = std::sin(a[3]);
        r = {cs * r.x + sn * r.z, r.y / a[6], -sn * r.x + cs * r.z};
        d = smax(d, a[5] - len2(len2(r.x, r.y) - a[4], r.z), 1.5f);
    }

    float hg = p.y - g0;
    float rk = lerpf(0.25f, 1.0f, ss(0.5f, 5.0f, hg));
    d += rk * ((0.5f - wor_wgsl(p * 0.17f + w * 2.0f)) * 3.4f
             + (0.5f - wor_wgsl(p * 0.41f + V3{7, 7, 7})) * 1.3f
             + (fbm_wgsl(p * 0.3f, 3) - 0.5f) * 2.2f);
    d += rk * 2.2f * (std::fabs(fractf(p.y * 0.21f + w.y * 2.2f) - 0.5f) - 0.25f);

    for (const auto& a : RS_TUNNELS) {
        d = smin(d, seg3(p + w * 2.0f, {a[0], a[1], a[2]}, {a[4], a[5], a[6]}) - a[3], 2.0f);
    }
    return std::min(d, 3.0f - p.y);
}

// ---------------------------------------------------------------------------
// PNG Writer (zlib)
// ---------------------------------------------------------------------------

static void writeBe32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back((v >> 24) & 0xff);
    out.push_back((v >> 16) & 0xff);
    out.push_back((v >> 8) & 0xff);
    out.push_back(v & 0xff);
}
static void writeChunk(std::vector<uint8_t>& out, const char tag[4], const uint8_t* data, size_t len) {
    writeBe32(out, (uint32_t)len);
    size_t start = out.size();
    out.insert(out.end(), tag, tag + 4);
    if (len) out.insert(out.end(), data, data + len);
    uint32_t crc = (uint32_t)crc32(0L, out.data() + start, (uInt)(len + 4));
    writeBe32(out, crc);
}
static void savePngRGBA(const fs::path& path, int w, int h, const std::vector<uint8_t>& rgba) {
    // Use PNG Sub filter (type 1) for 30-40% smaller lossless RGBA files with zero quality loss
    std::vector<uint8_t> raw((size_t)h * (w * 4 + 1));
    const int rowBytes = w * 4;
    for (int y = 0; y < h; ++y) {
        size_t dst = (size_t)y * (rowBytes + 1);
        const uint8_t* src = &rgba[(size_t)y * rowBytes];
        raw[dst] = 1; // PNG Filter Type 1: Sub
        for (int i = 0; i < rowBytes; ++i) {
            uint8_t left = (i >= 4) ? src[i - 4] : 0;
            raw[dst + 1 + i] = static_cast<uint8_t>(src[i] - left);
        }
    }
    uLongf compLen = compressBound((uLong)raw.size());
    std::vector<uint8_t> comp(compLen);
    compress2(comp.data(), &compLen, raw.data(), (uLong)raw.size(), 6);
    comp.resize(compLen);

    std::vector<uint8_t> png = {0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a};
    std::vector<uint8_t> ihdr;
    writeBe32(ihdr, (uint32_t)w);
    writeBe32(ihdr, (uint32_t)h);
    ihdr.push_back(8); ihdr.push_back(6); ihdr.push_back(0); ihdr.push_back(0); ihdr.push_back(0);
    writeChunk(png, "IHDR", ihdr.data(), ihdr.size());
    writeChunk(png, "IDAT", comp.data(), comp.size());
    writeChunk(png, "IEND", nullptr, 0);

    std::ofstream f(path, std::ios::binary);
    f.write(reinterpret_cast<const char*>(png.data()), (std::streamsize)png.size());
}

// ---------------------------------------------------------------------------
// Binary Mesh Builder & Writer (`ABYM` format)
// ---------------------------------------------------------------------------

struct MeshOut {
    uint32_t flags = 0; // 0: 48B (P,N,C,UV0), 1: 56B (+UV1), 3: 72B (+UV1+UV2f4)
    std::vector<float> verts;
    std::vector<uint32_t> indices;
    // Coverage only. Never uploaded or included in the simplifier.
    std::vector<V3> boundsPoints;

    int strideFloats() const { return flags == 0 ? 12 : (flags == 1 ? 14 : 18); }
    uint32_t vertCount() const { return (uint32_t)(verts.size() / strideFloats()); }

    uint32_t addVert(V3 p, V3 n, V4 c, V2 uv0, V2 uv1 = {0, 0}, V4 uv2 = {0, 0, 0, 0}) {
        uint32_t idx = vertCount();
        verts.push_back(p.x); verts.push_back(p.y); verts.push_back(p.z);
        verts.push_back(n.x); verts.push_back(n.y); verts.push_back(n.z);
        verts.push_back(c.x); verts.push_back(c.y); verts.push_back(c.z); verts.push_back(c.w);
        verts.push_back(uv0.x); verts.push_back(uv0.y);
        if (flags & 1) { verts.push_back(uv1.x); verts.push_back(uv1.y); }
        if (flags & 2) { verts.push_back(uv2.x); verts.push_back(uv2.y); verts.push_back(uv2.z); verts.push_back(uv2.w); }
        return idx;
    }
    void tri(uint32_t a, uint32_t b, uint32_t c) {
        indices.push_back(a); indices.push_back(b); indices.push_back(c);
    }
    void quad(uint32_t a, uint32_t b, uint32_t c, uint32_t d) {
        tri(a, b, c); tri(a, c, d);
    }

    // Concatenated ABYM records share an asset. Version 2 stores local 16-bit
    // indices. Flag 4 marks a distant companion to the preceding near mesh.
    void save(const fs::path& path, float padExtent = 0.2f) const {
        std::ofstream f(path, std::ios::binary);
        write(f, padExtent);
    }
    void write(std::ofstream& f, float padExtent, bool distant = false) const {
        V3 mn{1e9f, 1e9f, 1e9f}, mx{-1e9f, -1e9f, -1e9f};
        int sf = strideFloats();
        uint32_t vc = vertCount();
        auto include = [&](float x, float y, float z) {
            mn.x = std::min(mn.x, x); mn.y = std::min(mn.y, y); mn.z = std::min(mn.z, z);
            mx.x = std::max(mx.x, x); mx.y = std::max(mx.y, y); mx.z = std::max(mx.z, z);
        };
        for (uint32_t i = 0; i < vc; ++i)
            include(verts[i * sf], verts[i * sf + 1], verts[i * sf + 2]);
        for (auto p : boundsPoints) include(p.x, p.y, p.z);
        if (vc == 0) { mn = {-1, -1, -1}; mx = {1, 1, 1}; }
        V3 center{(mn.x + mx.x) * 0.5f, (mn.y + mx.y) * 0.5f, (mn.z + mx.z) * 0.5f};
        V3 half{std::max((mx.x - mn.x) * 0.5f + padExtent, 0.1f),
                std::max((mx.y - mn.y) * 0.5f + padExtent, 0.1f),
                std::max((mx.z - mn.z) * 0.5f + padExtent, 0.1f)};
        const char magic[4] = {'A', 'B', 'Y', 'M'};
        uint32_t version = vc < 65536 ? 2 : 1;
        uint32_t layout = flags | (distant ? 4 : 0);
        uint32_t ic = (uint32_t)indices.size();
        f.write(magic, 4);
        f.write(reinterpret_cast<const char*>(&version), 4);
        f.write(reinterpret_cast<const char*>(&layout), 4);
        f.write(reinterpret_cast<const char*>(&vc), 4);
        f.write(reinterpret_cast<const char*>(&ic), 4);
        f.write(reinterpret_cast<const char*>(&center), 12);
        f.write(reinterpret_cast<const char*>(&half), 12);
        f.write(reinterpret_cast<const char*>(verts.data()), (std::streamsize)(verts.size() * sizeof(float)));
        if (version == 2) {
            std::vector<uint16_t> small(indices.begin(), indices.end());
            f.write(reinterpret_cast<const char*>(small.data()), ic * 2);
        } else {
            f.write(reinterpret_cast<const char*>(indices.data()), ic * 4);
        }
        if (!f) throw std::runtime_error("Cannot write mesh");
    }

    // Preserve shared tile edges. Smoothly varying terrain can merge within
    // one coarse cell, but cliffs keep separate normals. For small props never
    // merge across the material ID or across a shared tile edge.
    void writeLevels(std::ofstream& stream, float pad, float step, bool bed = false, float width = 0) const {
        write(stream, pad);
        if (step == 0 || indices.size() < 4200) return;
        MeshOut far;
        far.flags = flags;
        int stride = strideFloats();
        std::unordered_map<uint64_t, uint32_t> ids;
        std::vector<uint32_t> map;
        for (uint32_t i = 0; i < vertCount(); ++i) {
            auto p = verts.data() + i * stride;
            auto bin = [&](float x) { return uint64_t(8192 + int(std::floor(x/step))); };
            auto atEdge = [](float x) { return std::fabs(std::fabs(x)-64.0f) < 3.7f; };
            auto mat = uint64_t(std::round(p[6] * 12));
            uint64_t key = bin(p[0]) | (bin(p[1]) << 14) | (bin(p[2]) << 28) | (mat << 42);
            auto margin = [width](float x) { return width*0.5f - std::fabs(std::remainder(x,width)); };
            if (bed ? (atEdge(p[0]) || atEdge(p[2]) || p[4] < 0.65f)
                    : (width > 0 && std::min(margin(p[0]), margin(p[2])) < 2.0f))
                key = (1ull << 63) | i;
            auto [it, added] = ids.emplace(key, far.vertCount());
            if (added) far.verts.insert(far.verts.end(), p, p + stride);
            map.push_back(it->second);
        }
        for (size_t i = 0; i < indices.size(); i += 3) {
            auto a = map[indices[i]], b = map[indices[i+1]], c = map[indices[i+2]];
            if (a != b && b != c && c != a) far.tri(a,b,c);
        }
        if (!far.indices.empty() && far.indices.size() * 5 < indices.size() * 4)
            far.write(stream, pad, true);
    }

    // Static geometry remains in garden space. Split triangles once, copying
    // boundary vertices verbatim to avoid cracks or shading seams.
    void cells(const fs::path& path, float pad, float width, float step = 0) const {
        struct Cell {
            MeshOut mesh;
            std::unordered_map<uint32_t, uint32_t> ids;
        };
        std::map<std::pair<int,int>, Cell> tiles;
        int stride = strideFloats();
        for (size_t i = 0; i < indices.size(); i += 3) {
            auto p = verts.data() + indices[i] * stride;
            auto& tile = tiles[{std::floor(p[0] / width + 0.5f), std::floor(p[2] / width + 0.5f)}];
            auto& m = tile.mesh;
            m.flags = flags;
            for (int k = 0; k < 3; ++k) {
                auto id = indices[i+k];
                auto [it, added] = tile.ids.emplace(id, m.vertCount());
                if (added) {
                    auto v = verts.begin() + id * stride;
                    m.verts.insert(m.verts.end(), v, v + stride);
                }
                m.indices.push_back(it->second);
            }
        }
        for (auto p : boundsPoints) {
            auto cell = tiles.find({std::floor(p.x / width + 0.5f), std::floor(p.z / width + 0.5f)});
            if (cell != tiles.end()) cell->second.mesh.boundsPoints.push_back(p);
        }
        std::ofstream stream(path, std::ios::binary);
        for (auto& [key, tile] : tiles) tile.mesh.writeLevels(stream, pad, step, false, width);
    }
};

// Simple indexed mesh helper (port of Et)
struct RawGeo {
    std::vector<V3> pos;
    std::vector<float> aux;
    std::vector<uint32_t> idx;

    uint32_t v(float x, float y, float z, float a = 1.0f) {
        pos.push_back({x, y, z});
        aux.push_back(a);
        return (uint32_t)pos.size() - 1;
    }
    void tri(uint32_t a, uint32_t b, uint32_t c) { idx.push_back(a); idx.push_back(b); idx.push_back(c); }
    void quad(uint32_t a, uint32_t b, uint32_t c, uint32_t d) { tri(a, b, c); tri(a, c, d); }

    std::vector<V3> computeNormals() const {
        std::vector<V3> n(pos.size(), {0, 0, 0});
        for (size_t i = 0; i + 2 < idx.size(); i += 3) {
            uint32_t a = idx[i], b = idx[i + 1], c = idx[i + 2];
            V3 fn = cross3(pos[b] - pos[a], pos[c] - pos[a]);
            n[a] = n[a] + fn; n[b] = n[b] + fn; n[c] = n[c] + fn;
        }
        for (auto& v : n) v = norm3(v);
        return n;
    }

    template<typename Fw, typename Fh, typename Fup>
    void sweep(const std::vector<V3>& pts, Fw fw, Fh fh, Fup fup, bool cap = true) {
        std::vector<std::array<uint32_t, 8>> rings;
        for (size_t n = 0; n < pts.size(); ++n) {
            V3 u = pts[n];
            V3 p0 = pts[n > 0 ? n - 1 : 0];
            V3 p1 = pts[n + 1 < pts.size() ? n + 1 : pts.size() - 1];
            V3 tan = norm3(p1 - p0);
            V3 up = fup(u, (int)n);
            V3 side = norm3(cross3(up, tan));
            V3 bnorm = cross3(tan, side);
            float cw = fw((int)n), ch = fh((int)n);
            static const float offs[4][2] = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
            V3 k[4];
            for (int q = 0; q < 4; ++q)
                k[q] = u + side * (offs[q][0] * cw * 0.5f) + bnorm * (offs[q][1] * ch * 0.5f);
            std::array<uint32_t, 8> ring;
            for (int q = 0; q < 4; ++q) {
                ring[q * 2] = v(k[q].x, k[q].y, k[q].z);
                V3 kn = k[(q + 1) % 4];
                ring[q * 2 + 1] = v(kn.x, kn.y, kn.z);
            }
            rings.push_back(ring);
            if (cap && (n == 0 || n == pts.size() - 1)) {
                uint32_t cv[4];
                for (int q = 0; q < 4; ++q) cv[q] = v(k[q].x, k[q].y, k[q].z);
                if (n == 0) quad(cv[0], cv[1], cv[2], cv[3]);
                else quad(cv[3], cv[2], cv[1], cv[0]);
            }
        }
        for (size_t n = 0; n + 1 < rings.size(); ++n) {
            for (int u = 0; u < 4; ++u) {
                quad(rings[n][u * 2], rings[n + 1][u * 2], rings[n + 1][u * 2 + 1], rings[n][u * 2 + 1]);
            }
        }
    }

    template<typename Fr, typename Fa>
    void tube(const std::vector<V3>& pts, Fr fr, int segs, bool cap, Fa fa) {
        std::vector<std::vector<uint32_t>> rings;
        V3 prev{0.31f, 0.9f, 0.3f};
        for (size_t m = 0; m < pts.size(); ++m) {
            V3 p = pts[m];
            V3 p0 = pts[m > 0 ? m - 1 : 0];
            V3 p1 = pts[m + 1 < pts.size() ? m + 1 : pts.size() - 1];
            V3 tan = norm3(p1 - p0);
            V3 side = norm3(cross3(prev, tan));
            prev = cross3(tan, side);
            float rad = fr((int)m);
            float ao = fa((int)m);
            std::vector<uint32_t> ring(segs);
            for (int z = 0; z < segs; ++z) {
                float ang = (float)z / segs * TAU;
                V3 pt = p + (side * std::cos(ang) + prev * std::sin(ang)) * rad;
                ring[z] = v(pt.x, pt.y, pt.z, ao);
            }
            rings.push_back(std::move(ring));
        }
        for (size_t m = 0; m + 1 < rings.size(); ++m) {
            for (int x = 0; x < segs; ++x) {
                int h = (x + 1) % segs;
                quad(rings[m][x], rings[m][h], rings[m + 1][h], rings[m + 1][x]);
            }
        }
        if (cap && !pts.empty()) {
            V3 tip = pts.back();
            uint32_t tipV = v(tip.x, tip.y, tip.z, fa((int)pts.size() - 1));
            const auto& last = rings.back();
            for (int a = 0; a < segs; ++a) tri(last[a], last[(a + 1) % segs], tipV);
        }
    }
};

// Surface Nets (exact port of Jn)
struct SNResult {
    std::vector<V3> pos;
    std::vector<uint32_t> idx;
};
static SNResult surfaceNets(const std::vector<float>& grid, int nx, int ny, int nz) {
    SNResult out;
    size_t slice = (size_t)nx * ny;
    std::vector<int32_t> f(slice, -1), m(slice, -1);
    for (int z = 0; z < nz - 1; ++z) {
        for (int y = 0; y < ny - 1; ++y) {
            size_t e = (size_t)nx * (y + ny * z);
            for (int x = 0; x < nx - 1; ++x, ++e) {
                float L = grid[e], i = grid[e + 1], S = grid[e + nx], v = grid[e + nx + 1];
                float B = grid[e + slice], q = grid[e + slice + 1], O = grid[e + slice + nx], C = grid[e + slice + nx + 1];
                int mask = (L > 0) | ((i > 0) << 1) | ((S > 0) << 2) | ((v > 0) << 3)
                         | ((B > 0) << 4) | ((q > 0) << 5) | ((O > 0) << 6) | ((C > 0) << 7);
                if (mask == 0 || mask == 255) continue;
                float kx = 0, ky = 0, kz = 0; int Q = 0; float j;
                if ((L > 0) != (i > 0)) { j = L / (L - i); kx += j; Q++; }
                if ((S > 0) != (v > 0)) { j = S / (S - v); kx += j; ky += 1; Q++; }
                if ((B > 0) != (q > 0)) { j = B / (B - q); kx += j; kz += 1; Q++; }
                if ((O > 0) != (C > 0)) { j = O / (O - C); kx += j; ky += 1; kz += 1; Q++; }
                if ((L > 0) != (S > 0)) { j = L / (L - S); ky += j; Q++; }
                if ((i > 0) != (v > 0)) { j = i / (i - v); ky += j; kx += 1; Q++; }
                if ((B > 0) != (O > 0)) { j = B / (B - O); ky += j; kz += 1; Q++; }
                if ((q > 0) != (C > 0)) { j = q / (q - C); ky += j; kx += 1; kz += 1; Q++; }
                if ((L > 0) != (B > 0)) { j = L / (L - B); kz += j; Q++; }
                if ((i > 0) != (q > 0)) { j = i / (i - q); kz += j; kx += 1; Q++; }
                if ((S > 0) != (O > 0)) { j = S / (S - O); kz += j; ky += 1; Q++; }
                if ((v > 0) != (C > 0)) { j = v / (v - C); kz += j; kx += 1; ky += 1; Q++; }

                uint32_t ze = (uint32_t)out.pos.size();
                out.pos.push_back({x + kx / Q, y + ky / Q, z + kz / Q});
                size_t re = (size_t)x + (size_t)nx * y;
                f[re] = (int32_t)ze;
                bool X = L > 0;
                auto emitQuad = [&](uint32_t a, uint32_t b, uint32_t c, uint32_t d) {
                    if (X) {
                        out.idx.push_back(a); out.idx.push_back(b); out.idx.push_back(c);
                        out.idx.push_back(a); out.idx.push_back(c); out.idx.push_back(d);
                    } else {
                        out.idx.push_back(a); out.idx.push_back(c); out.idx.push_back(b);
                        out.idx.push_back(a); out.idx.push_back(d); out.idx.push_back(c);
                    }
                };
                if ((i > 0) != X && y > 0 && z > 0)
                    emitQuad(ze, (uint32_t)f[re - nx], (uint32_t)m[re - nx], (uint32_t)m[re]);
                if ((S > 0) != X && x > 0 && z > 0)
                    emitQuad(ze, (uint32_t)m[re], (uint32_t)m[re - 1], (uint32_t)f[re - 1]);
                if ((B > 0) != X && x > 0 && y > 0)
                    emitQuad(ze, (uint32_t)f[re - 1], (uint32_t)f[re - 1 - nx], (uint32_t)f[re - nx]);
            }
        }
        std::swap(f, m);
    }
    return out;
}

static float sampleGrid3D(const std::vector<float>& g, int nx, int ny, int nz, float x, float y, float z) {
    x = clampf(x, 0.0f, nx - 1.001f);
    y = clampf(y, 0.0f, ny - 1.001f);
    z = clampf(z, 0.0f, nz - 1.001f);
    int ix = (int)x, iy = (int)y, iz = (int)z;
    float mx = x - ix, my = y - iy, mz = z - iz;
    size_t slice = (size_t)nx * ny;
    size_t a = (size_t)ix + (size_t)nx * (iy + ny * iz);
    float n0 = lerpf(lerpf(g[a], g[a + 1], mx), lerpf(g[a + nx], g[a + nx + 1], mx), my);
    float n1 = lerpf(lerpf(g[a + slice], g[a + slice + 1], mx), lerpf(g[a + slice + nx], g[a + slice + nx + 1], mx), my);
    return lerpf(n0, n1, mz);
}

// ---------------------------------------------------------------------------
// Ultra-HD Procedural Textures (2048x2048 detail + 1024x1024 caustics + 512 ground map)
// ---------------------------------------------------------------------------

static inline float hp2(V2 p, float per) {
    return h31({p.x - per * std::floor(p.x / per), p.y - per * std::floor(p.y / per), per});
}
static inline float tn2(V2 p, float per) {
    V2 i{std::floor(p.x), std::floor(p.y)};
    V2 f{p.x - i.x, p.y - i.y};
    V2 u{f.x * f.x * (3 - 2 * f.x), f.y * f.y * (3 - 2 * f.y)};
    return lerpf(lerpf(hp2(i, per), hp2({i.x + 1, i.y}, per), u.x),
                 lerpf(hp2({i.x, i.y + 1}, per), hp2({i.x + 1, i.y + 1}, per), u.x), u.y);
}
static inline float tf2(V2 uv, float per, int n) {
    float a = 0.5f, s = 0.0f, pr = per;
    for (int i = 0; i < n; ++i) {
        s += a * tn2({uv.x * pr + i * 7.3f, uv.y * pr + i * 7.3f}, pr);
        pr *= 2.0f; a *= 0.5f;
    }
    return s / (1.0f - 2.0f * a);
}
static inline V3 tw2(V2 p, float per) {
    V2 i{std::floor(p.x), std::floor(p.y)};
    V2 f{p.x - i.x, p.y - i.y};
    float d0 = 9.0f, d1 = 9.0f, id = 0.0f;
    for (int x = -1; x <= 1; ++x)
        for (int y = -1; y <= 1; ++y) {
            V2 o{(float)x, (float)y};
            V2 c{i.x + o.x, i.y + o.y};
            V2 cw{c.x - per * std::floor(c.x / per), c.y - per * std::floor(c.y / per)};
            V3 hh = h33({cw.x, cw.y, per});
            V2 r{o.x + hh.x - f.x, o.y + hh.y - f.y};
            float l = r.x * r.x + r.y * r.y;
            if (l < d0) { d1 = d0; d0 = l; id = hh.z; }
            else if (l < d1) { d1 = l; }
        }
    return {std::sqrt(d0), std::sqrt(d1), id};
}
static float detailH(V2 uv) {
    V2 wq{uv.x + 0.11f * (tf2(uv, 3.0f, 4) - 0.5f),
          uv.y + 0.11f * (tf2({uv.x + 0.5f, uv.y + 0.5f}, 3.0f, 4) - 0.5f)};
    float f = tf2(wq, 3.0f, 8);
    float r1 = 1.0f - std::fabs(tf2({wq.x + 1.7f, wq.y + 1.7f}, 5.0f, 6) * 2.0f - 1.0f);
    float cr = std::min(std::fabs(tf2({wq.x + 4.1f, wq.y + 4.1f}, 4.0f, 5) * 2.0f - 1.0f) * 7.0f, 1.0f);
    float cr2 = std::min(std::fabs(tf2({wq.y + 2.3f, wq.x + 2.3f}, 9.0f, 4) * 2.0f - 1.0f) * 9.0f, 1.0f);
    V3 pt = tw2({wq.x * 29.0f, wq.y * 29.0f}, 29.0f);
    float pit = (1.0f - ss(0.0f, 0.34f, pt.x)) * (pt.z >= 0.62f ? 1.0f : 0.0f);
    return f * 0.50f + r1 * r1 * 0.24f + cr * cr2 * 0.26f - pit * 0.07f;
}

static void generateDetail2048(const fs::path& outPath) {
    const int N = 2048;
    std::vector<float> hmap((size_t)N * N);
    std::vector<uint8_t> rgba((size_t)N * N * 4);
    int nThreads = 1;
    std::vector<std::thread> workers;
    for (int t = 0; t < nThreads; ++t) {
        workers.emplace_back([&, t]() {
            for (int y = t; y < N; y += nThreads) {
                for (int x = 0; x < N; ++x) {
                    V2 uv{(x + 0.5f) / N, (y + 0.5f) / N};
                    hmap[(size_t)y * N + x] = detailH(uv);
                    float c = tf2({uv.x + 3.7f, uv.y + 3.7f}, 3.0f, 5);
                    rgba[((size_t)y * N + x) * 4 + 3] = (uint8_t)std::lround(clampf(c, 0, 1) * 255.0f);
                }
            }
        });
    }
    for (auto& w : workers) w.join();
    workers.clear();
    for (int t = 0; t < nThreads; ++t) {
        workers.emplace_back([&, t]() {
            for (int y = t; y < N; y += nThreads) {
                int ym = (y + N - 1) % N, yp = (y + 1) % N;
                for (int x = 0; x < N; ++x) {
                    int xm = (x + N - 1) % N, xp = (x + 1) % N;
                    float h = hmap[(size_t)y * N + x];
                    float gx = hmap[(size_t)y * N + xp] - hmap[(size_t)y * N + xm];
                    float gy = hmap[(size_t)yp * N + x] - hmap[(size_t)ym * N + x];
                    float sx = clampf(gx * 1024.0f * 0.5f * 0.075f, -1.0f, 1.0f);
                    float sy = clampf(gy * 1024.0f * 0.5f * 0.075f, -1.0f, 1.0f);
                    size_t o = ((size_t)y * N + x) * 4;
                    rgba[o + 0] = (uint8_t)std::lround((-sx * 0.5f + 0.5f) * 255.0f);
                    rgba[o + 1] = (uint8_t)std::lround((-sy * 0.5f + 0.5f) * 255.0f);
                    rgba[o + 2] = (uint8_t)std::lround(clampf(h, 0, 1) * 255.0f);
                }
            }
        });
    }
    for (auto& w : workers) w.join();
    savePngRGBA(outPath, N, N, rgba);
}

// Exact Wr caustics + 10-wave water slopes at 1024x1024
static float causFn(V2 uv, float t) {
    V2 p{uv.x * TAU, uv.y * TAU};
    V2 i = p;
    float c = 0.0f;
    for (int n = 1; n <= 5; ++n) {
        float tt = t * (1.0f - 3.5f / (float)n);
        i = {p.x + std::cos(tt - i.x) + std::sin(tt + i.y),
             p.y + std::sin(tt - i.y) + std::cos(tt + i.x)};
        float s = std::sin(i.x + tt), k = std::cos(i.y + tt);
        c += std::fabs(s * k) / (1.25f * std::sqrt(s * s + k * k) + 1e-4f);
    }
    c = 1.17f - std::pow(c / 5.0f, 1.4f);
    return std::pow(std::fabs(c), 8.0f);
}
static void generateCaustics1024(const fs::path& outPath) {
    const int N = 1024;
    std::vector<uint8_t> rgba((size_t)N * N * 4);
    static const float WK[10][3] = {
        {1,2,1},{-2,1,0.9f},{3,1,0.6f},{1,-4,0.5f},{4,3,0.4f},
        {-3,5,0.32f},{6,-2,0.28f},{5,7,0.2f},{-8,3,0.18f},{2,11,0.14f}
    };
    int nThreads = 1;
    std::vector<std::thread> workers;
    for (int t = 0; t < nThreads; ++t) {
        workers.emplace_back([&, t]() {
            for (int y = t; y < N; y += nThreads) {
                for (int x = 0; x < N; ++x) {
                    V2 uv{(x + 0.5f) / N, (y + 0.5f) / N};
                    float c1 = clampf(causFn(uv, 23.0f) / 3.6f, 0.0f, 1.0f);
                    float c2 = clampf(causFn({uv.x + 0.31f, uv.y + 0.17f}, 27.5f) / 3.6f, 0.0f, 1.0f);
                    float tm = 4.2f;
                    V2 wu{uv.x + 0.02f * std::sin(TAU * (uv.y * 2.0f + 0.1f * tm)),
                          uv.y + 0.02f * std::cos(TAU * (uv.x * 3.0f - 0.07f * tm))};
                    float sx = 0, sy = 0;
                    for (int k = 0; k < 10; ++k) {
                        float kx = WK[k][0], ky = WK[k][1], amp = WK[k][2];
                        float sgn = (k & 1) == 0 ? 1.0f : -1.0f;
                        float ph = (kx * wu.x + ky * wu.y) * TAU + tm * (0.5f + 0.35f * std::sqrt(len2(kx, ky))) * sgn + k * 1.7f;
                        float cv = std::cos(ph) * amp;
                        sx += kx * cv; sy += ky * cv;
                    }
                    sx = clampf(sx * 0.06f * 0.5f + 0.5f, 0.0f, 1.0f);
                    sy = clampf(sy * 0.06f * 0.5f + 0.5f, 0.0f, 1.0f);
                    size_t o = ((size_t)y * N + x) * 4;
                    rgba[o + 0] = (uint8_t)std::lround(c1 * 255.0f);
                    rgba[o + 1] = (uint8_t)std::lround(c2 * 255.0f);
                    rgba[o + 2] = (uint8_t)std::lround(sx * 255.0f);
                    rgba[o + 3] = (uint8_t)std::lround(sy * 255.0f);
                }
            }
        });
    }
    for (auto& w : workers) w.join();
    savePngRGBA(outPath, N, N, rgba);
}

// 2048x2048 Ultra-HD Abyssal Leviathan (Bioluminescent Ghost Blue Whale) Skin & Constellation Texture
// Channel packing:
//   R = pelagic dermal skin mottling + ventral rorqual throat pleats + barnacle/ancient sea scars
//   G = fine organic skin micro-bump height (caustic sheen & micro-normal)
//   B = intricate bioluminescent constellation neural veins, eye halo, flank rivers & fluke star-rays
//   A = translucent subsurface glow halo & ventral throat-pleat inner luminescence mask
static void generateLeviathan2048(const fs::path& outPath) {
    const int N = 2048;
    std::vector<uint8_t> rgba((size_t)N * N * 4);
    int nThreads = 1;
    std::vector<std::thread> workers;
    for (int t = 0; t < nThreads; ++t) {
        workers.emplace_back([&, t]() {
            for (int y = t; y < N; y += nThreads) {
                float v = (y + 0.5f) / N; // 0 = rostrum/nose, 1 = tail fluke tips
                for (int x = 0; x < N; ++x) {
                    float u = (x + 0.5f) / N; // 0 = dorsal ridge, 0.25/0.75 = flanks, 0.5 = ventral belly
                    float uSym = std::fabs(fractf(u + 0.5f) - 0.5f) * 2.0f; // 0 dorsal -> 0.5 flank -> 1 ventral

                    // Organic domain-warped coordinates (bilaterally mirrored for crisp anatomy)
                    V2 symUV{uSym * 0.5f, v};
                    float wx = (tf2({symUV.x * 2.0f + 1.3f, symUV.y * 2.0f}, 4.0f, 4) - 0.5f) * 0.08f;
                    float wy = (tf2({symUV.x * 2.0f + 5.1f, symUV.y * 2.0f + 2.7f}, 4.0f, 4) - 0.5f) * 0.06f;
                    V2 wuv{symUV.x + wx, symUV.y + wy};

                    // 1. Pelagic blue-whale counter-shading & organic mottling
                    float mottleLg = tf2(wuv, 5.0f, 6);
                    float mottleSm = tf2({wuv.x * 3.1f + 2.1f, wuv.y * 3.1f + 0.9f}, 8.0f, 5);
                    float bellyFade = ss(0.50f, 0.92f, uSym);
                    float skin = lerpf(0.24f, 0.68f, bellyFade)
                               + (mottleLg - 0.5f) * 0.34f
                               + (mottleSm - 0.5f) * 0.16f;

                    // Ventral rorqual throat pleats with graceful aerodynamic taper converging toward chin & navel
                    float pleatEnv = ss(0.03f, 0.12f, v) * ss(0.48f, 0.31f, v);
                    float pleatWidth = 0.54f + 0.24f * (1.0f - std::sin(clampf((v - 0.03f) / 0.45f, 0.0f, 1.0f) * PI));
                    float pleatMask = ss(pleatWidth, pleatWidth + 0.14f, uSym) * pleatEnv;
                    float pleatPinch = 1.0f + 0.45f * (1.0f - std::sin(clampf((v - 0.03f) / 0.45f, 0.0f, 1.0f) * PI));
                    float pleatWave = std::sin((1.0f - uSym) * 135.0f * pleatPinch + wy * 24.0f);
                    float pleatGroove = ss(-0.32f, 0.52f, pleatWave);
                    skin = lerpf(skin, skin * (0.60f + 0.48f * pleatGroove), pleatMask * 0.85f);

                    // Subtle ancient ocean healing scars & barnacle clusters near brow & pectoral shoulder
                    float scarWave = 1.0f - ss(0.0f, 0.035f, std::fabs(tf2({wuv.x * 2.4f + 7.2f, wuv.y * 4.5f}, 6.0f, 4) - 0.5f));
                    float scarZone = ss(0.08f, 0.25f, v) * ss(0.75f, 0.45f, v) * ss(0.18f, 0.48f, uSym) * ss(0.72f, 0.50f, uSym);
                    skin += scarWave * scarZone * 0.16f;

                    // 2. Micro-bump height (G)
                    float grain = tf2({u * 12.0f, v * 20.0f}, 12.0f, 4);
                    float ridge = 1.0f - std::fabs(tf2({wuv.x * 4.0f + 3.1f, wuv.y * 7.0f}, 8.0f, 4) * 2.0f - 1.0f);
                    float bumpH = clampf(0.45f + (grain - 0.5f) * 0.35f + (ridge - 0.5f) * 0.22f - pleatMask * (1.0f - pleatGroove) * 0.28f, 0.0f, 1.0f);

                    // 3. Bioluminescent Constellation Neural Rivers & Star Markings (B)
                    // Primary sweeping flank river flowing from brow (v=0.14) to caudal peduncle (v=0.88)
                    float riverCenter1 = 0.38f + 0.07f * std::sin(v * 9.5f - 0.6f) + wx * 1.45f;
                    float riverCenter2 = 0.22f + 0.06f * std::cos(v * 11.2f + 0.8f) + wx * 1.25f;
                    float riverCenter3 = 0.56f + 0.05f * std::sin(v * 8.0f + 2.0f) + wx * 1.10f;
                    float dR1 = std::fabs(uSym - riverCenter1);
                    float dR2 = std::fabs(uSym - riverCenter2);
                    float dR3 = std::fabs(uSym - riverCenter3);

                    float envBody = ss(0.03f, 0.12f, v) * ss(0.99f, 0.86f, v);
                    float vein1 = (1.0f - ss(0.004f, 0.022f, dR1)) * (0.65f + 0.35f * std::sin(v * 48.0f + mottleSm * 6.0f)) * envBody;
                    float vein2 = (1.0f - ss(0.003f, 0.016f, dR2)) * ss(0.10f, 0.22f, v) * ss(0.92f, 0.72f, v) * 0.85f;
                    float vein3 = (1.0f - ss(0.003f, 0.015f, dR3)) * ss(0.14f, 0.28f, v) * ss(0.84f, 0.65f, v) * 0.72f;

                    // Fine dendritic sub-branches radiating off the main lateral rivers
                    float branchField = std::fabs(tf2({wuv.x * 5.5f + 4.3f, wuv.y * 8.5f + 1.2f}, 10.0f, 5) * 2.0f - 1.0f);
                    float corridor = std::max({1.0f - ss(0.01f, 0.14f, dR1), 1.0f - ss(0.01f, 0.11f, dR2), 1.0f - ss(0.01f, 0.10f, dR3)});
                    float fineBranches = (1.0f - ss(0.0f, 0.085f, branchField)) * corridor * envBody * 0.78f;

                    // Luminous dorsal spine meridian & organic crescent orbital brow + sweeping cheek calligraphy
                    float dorsalLine = (1.0f - ss(0.003f, 0.024f, uSym + std::fabs(wx) * 0.3f)) * ss(0.04f, 0.14f, v) * ss(0.94f, 0.78f, v);
                    float cheekCurve = 0.43f + 0.08f * std::sin((v - 0.12f) * 18.0f) + wx * 0.8f;
                    float browArc = (1.0f - ss(0.003f, 0.018f, std::fabs(uSym - cheekCurve))) * ss(0.08f, 0.14f, v) * ss(0.27f, 0.18f, v) * 0.92f;
                    // UV length along the body is 0.84. Bake matching eyes,
                    // lids, reflected fleck and curved jaw into the same map.
                    float dx = (v-.157f)*31.f, dy = (uSym-.48f)*4.95f;
                    float eye = len2(dx*.83f,dy*1.16f);
                    float iris = ss(.069f,.095f,eye) * ss(.141f,.109f,eye);
                    float fleck = ss(.036f,.018f,len2(dx+.045f,dy+.039f));
                    float eyeCore = iris*.63f + fleck;
                    float lid = ss(.047f,.016f,std::fabs(eye-.17f));
                    float muzzle = .535f + .038f*std::sin(21.f*v);
                    float lip = ss(.010f,.003f,std::fabs(uSym-muzzle))*ss(.18f,.131f,v);
                    skin = lerpf(skin,.055f,ss(.15f,.12f,eye));
                    skin = lerpf(skin,.016f,lip);
                    bumpH = clampf(bumpH+.29f*lid-.33f*lip,0,1);

                    // Radiating fan veins across tail flukes (v in [0.80..1.0])
                    float flukeMask = ss(0.79f, 0.86f, v);
                    float flukeRibs = std::pow(0.5f + 0.5f * std::cos((uSym * 18.0f + wx * 12.0f) * PI), 6.0f);
                    float flukeMargin = ss(0.92f, 0.995f, v) * 0.92f;
                    float flukeGlow = flukeMask * (flukeRibs * 0.85f + flukeMargin);

                    // Crisp constellation star-dots clustered along veins & flanks
                    V3 star1 = tw2({symUV.x * 46.0f, symUV.y * 92.0f}, 46.0f);
                    V3 star2 = tw2({symUV.x * 26.0f + 7.1f, symUV.y * 52.0f + 3.4f}, 26.0f);
                    float dot1 = (1.0f - ss(0.03f, 0.16f, star1.x)) * (star1.z > 0.56f ? 1.0f : 0.0f);
                    float dot2 = (1.0f - ss(0.04f, 0.21f, star2.x)) * (star2.z > 0.72f ? 1.0f : 0.0f);
                    float stars = (dot1 * (0.28f + 0.72f * corridor) + dot2 * (0.45f + 0.55f * corridor)) * envBody;

                    float bioVeins = clampf(std::max({vein1, vein2, vein3, fineBranches, dorsalLine * 0.72f, browArc, eyeCore, flukeGlow, stars * 0.92f}), 0.0f, 1.0f);

                    // 4. Soft subsurface spirit halo & ventral throat-pleat bioluminescence (A)
                    float softHalo = corridor * 0.42f * envBody
                                   + pleatMask * (1.0f - pleatGroove) * 0.72f
                                   + flukeMask * (0.35f + 0.55f * ss(0.88f, 0.99f, v))
                                   + bioVeins * 0.55f;

                    float ink = std::max(lip,ss(.18f,.145f,eye));
                    bioVeins = lerpf(bioVeins,eyeCore,ink);
                    softHalo = lerpf(softHalo,eyeCore*.45f,ink);
                    size_t o = ((size_t)y * N + x) * 4;
                    rgba[o + 0] = (uint8_t)std::lround(clampf(skin, 0.0f, 1.0f) * 255.0f);
                    rgba[o + 1] = (uint8_t)std::lround(bumpH * 255.0f);
                    rgba[o + 2] = (uint8_t)std::lround(bioVeins * 255.0f);
                    rgba[o + 3] = (uint8_t)std::lround(clampf(softHalo, 0.0f, 1.0f) * 255.0f);
                }
            }
        });
    }
    for (auto& w : workers) w.join();
    savePngRGBA(outPath, N, N, rgba);
}

// ---------------------------------------------------------------------------
// Procedural Organic & Set-Piece Generators (Exact Ports)
// ---------------------------------------------------------------------------

// Icosphere sculpted rock (Ne)
static RawGeo makeRock(int seed, int sub = 2, bool fine = false) {
    Rng rng; rng.seed(100 + seed);
    std::array<V4, 4> planes;
    for (int i = 0; i < 4; ++i) {
        V4 l = qRand(rng);
        float len = len3({l.x, l.y, l.z});
        if (len < 1e-5f) len = 1.0f;
        planes[i] = {l.x / len, l.y / len, l.z / len, rng.range(0.8f, 0.98f)};
    }
    float phi = (1.0f + std::sqrt(5.0f)) * 0.5f;
    std::vector<V3> verts = {
        {-1,phi,0},{1,phi,0},{-1,-phi,0},{1,-phi,0},{0,-1,phi},{0,1,phi},
        {0,-1,-phi},{0,1,-phi},{phi,0,-1},{phi,0,1},{-phi,0,-1},{-phi,0,1}
    };
    for (auto& v : verts) v = norm3(v);
    std::vector<std::array<uint32_t, 3>> tris = {
        {0,11,5},{0,5,1},{0,1,7},{0,7,10},{0,10,11},{1,5,9},{5,11,4},{11,10,2},
        {10,7,6},{7,1,8},{3,9,4},{3,4,2},{3,2,6},{3,6,8},{3,8,9},{4,9,5},
        {2,4,11},{6,2,10},{8,6,7},{9,8,1}
    };
    for (int s = 0; s < sub; ++s) {
        std::unordered_map<uint64_t, uint32_t> mid;
        auto getMid = [&](uint32_t a, uint32_t b) {
            uint64_t key = a < b ? ((uint64_t)a << 32) | b : ((uint64_t)b << 32) | a;
            auto it = mid.find(key);
            if (it != mid.end()) return it->second;
            uint32_t ni = (uint32_t)verts.size();
            verts.push_back(norm3(verts[a] + verts[b]));
            mid[key] = ni;
            return ni;
        };
        std::vector<std::array<uint32_t, 3>> next;
        next.reserve(tris.size() * 4);
        for (auto& t : tris) {
            uint32_t a = getMid(t[0], t[1]), b = getMid(t[1], t[2]), c = getMid(t[2], t[0]);
            next.push_back({t[0], a, c}); next.push_back({t[1], b, a});
            next.push_back({t[2], c, b}); next.push_back({a, b, c});
        }
        tris = std::move(next);
    }
    RawGeo g;
    for (const auto& s : verts) {
        float n = 1.0f + (mt_js(s.x * 1.6f + seed, s.y * 1.6f, s.z * 1.6f, 2) - 0.5f) * 0.9f
                       + (fine ? (mt_js(s.x * 4.0f + seed, s.y * 4.0f, s.z * 4.0f, 2) - 0.5f) * 0.25f : 0.0f);
        V3 p{s.x * n, s.y * n * 0.8f, s.z * n};
        for (const auto& pl : planes) {
            float h = p.x * pl.x + p.y * pl.y + p.z * pl.z - pl.w;
            if (h > 0) p = p - V3{pl.x, pl.y, pl.z} * h;
        }
        g.v(p.x, p.y, p.z, 1.0f);
    }
    for (auto& t : tris) g.tri(t[0], t[1], t[2]);
    return g;
}

// Organic porous barrel sponge with rounded fleshy lip & buried root skirt (28 segs, Nyquist clean)
static RawGeo makeSponge(const std::vector<V3>& prof, int segs, float noiseAmp, int ribs) {
    RawGeo g;
    std::vector<std::vector<uint32_t>> rings;
    for (size_t ri = 0; ri < prof.size(); ++ri) {
        const auto& r = prof[ri];
        std::vector<uint32_t> ring;
        for (int m = 0; m < segs; ++m) {
            float ang = (float)m / segs * TAU;
            float ca = std::cos(ang), sa = std::sin(ang);
            float nCoarse = mt_js(ca * 1.7f + r.y * 2.1f, r.y * 3.1f, sa * 1.7f, 2) - 0.5f;
            float nPore = mt_js(ca * 4.4f + r.y * 5.2f + 3.1f, r.y * 6.5f, sa * 4.4f, 2) - 0.5f;
            float ribMod = 0.058f * std::cos(ribs * ang + r.y * 1.7f) + 0.022f * std::sin(ribs * 2 * ang - r.y * 3.2f);
            float rimWave = (r.z > 0.85f) ? (0.045f * std::sin(ang * 5.0f + r.x * 4.0f) + 0.025f * std::cos(ang * 9.0f)) : 0.0f;
            float rad = r.x * (1.0f + noiseAmp * (nCoarse * 0.85f + nPore * 0.32f) + ribMod);
            ring.push_back(g.v(ca * rad, r.y + rimWave, sa * rad, r.z));
        }
        rings.push_back(std::move(ring));
    }
    for (size_t s = 0; s + 1 < rings.size(); ++s)
        for (int n = 0; n < segs; ++n) {
            int u = (n + 1) % segs;
            g.quad(rings[s][n], rings[s + 1][n], rings[s + 1][u], rings[s][u]);
        }
    return g;
}

// Smooth organic branching coral (6-sided hero branches + buried root holdfast pedestal)
static RawGeo makeBranchCoral(int fanType, int maxDepth = 3, int tubeSegs = 6) {
    Rng rng; rng.seed(200 + fanType + maxDepth * 17);
    RawGeo g;
    // Tapered buried root holdfast so bases never float on slopes
    g.tube({{0.0f, -0.34f, 0.0f}, {0.0f, -0.14f, 0.0f}, {0.0f, 0.04f, 0.0f}},
           [](int i) { return i == 0 ? 0.16f : (i == 1 ? 0.13f : 0.09f); }, tubeSegs, false,
           [](int i) { return 0.12f + i * 0.10f; });

    auto grow = [&](auto& self, V3 s, V3 n, float rad, float len, int depth) -> void {
        std::vector<V3> pts = {s};
        V3 h = s;
        for (int a = 0; a < 3; ++a) {
            n = norm3({n.x + rng.range(-0.28f, 0.28f), n.y + rng.range(-0.08f, 0.28f),
                       n.z + (fanType ? rng.range(-0.05f, 0.05f) : rng.range(-0.28f, 0.28f))});
            h = h + n * (len / 3.0f);
            pts.push_back(h);
        }
        if (depth == 0) pts.push_back(h + n * (rad * 1.55f));
        g.tube(pts, [&](int idx) { return idx > 3 ? rad * 0.34f : rad * (1.0f - 0.22f * idx / 3.0f); },
               tubeSegs, true, [&](int idx) { return clampf(1.0f - (depth + 1 - idx / 3.0f) / (float)(maxDepth + 2), 0.12f, 1.0f); });
        if (depth > 0) {
            int branches = (depth == maxDepth) ? 3 : 2;
            for (int e = 0; e < branches; ++e) {
                V3 dn = norm3({n.x + rng.range(-0.78f, 0.78f), n.y + rng.range(-0.08f, 0.48f),
                               n.z + (fanType ? rng.range(-0.08f, 0.08f) : rng.range(-0.78f, 0.78f))});
                self(self, h, dn, rad * 0.76f, len * 0.80f, depth - 1);
            }
        }
    };
    int stems = fanType ? 1 : 2 + (int)(rng.next() * 2);
    for (int s = 0; s < stems; ++s) {
        grow(grow, {rng.range(-0.07f, 0.07f), 0.0f, rng.range(-0.07f, 0.07f)},
             norm3({rng.range(-0.45f, 0.45f), 1.0f, fanType ? 0.0f : rng.range(-0.45f, 0.45f)}),
             fanType ? 0.062f : 0.082f, fanType ? 0.50f : 0.46f, maxDepth);
    }
    return g;
}

// Sculpted organic curved tube coral cluster (12 segs, 6 Bezier rings, thick undulating lip, buried root!)
static RawGeo makeTubeCoral() {
    Rng rng; rng.seed(210);
    RawGeo g;
    const int segs = 16;
    const int steps = 6;
    // Shared organic rock-embedded pedestal base
    g.tube({{0.0f, -0.36f, 0.0f}, {0.0f, -0.14f, 0.0f}, {0.0f, 0.04f, 0.0f}},
           [](int i) { return i == 0 ? 0.34f : (i == 1 ? 0.31f : 0.26f); }, segs, false,
           [](int i) { return 0.14f + i * 0.10f; });

    for (int e = 0; e < 7; ++e) {
        float ang0 = (e / 7.0f) * TAU + rng.range(-0.28f, 0.28f);
        float r0 = (e == 0) ? 0.03f : rng.range(0.08f, 0.25f);
        float h = rng.range(0.46f, 1.08f);
        float rad = rng.range(0.075f, 0.125f);
        float lean = rng.range(0.08f, 0.28f);
        float curvePhase = rng.next() * TAU;

        // Build smooth Bezier-curved spine starting deep underground (-0.34)
        std::vector<V3> spine;
        for (int s = 0; s <= steps; ++s) {
            float t = (float)s / steps;
            float y = lerpf(-0.32f, h, t);
            float bend = t * t * lean * h;
            float sx = std::cos(ang0) * (r0 + bend) + std::sin(t * PI + curvePhase) * 0.045f * t;
            float sz = std::sin(ang0) * (r0 + bend) + std::cos(t * PI + curvePhase) * 0.045f * t;
            spine.push_back({sx, y, sz});
        }

        // Compute tangent frames along spine
        std::vector<V3> sideV(steps + 1), biV(steps + 1), tanV(steps + 1);
        V3 prev{0.31f, 0.9f, 0.3f};
        for (int s = 0; s <= steps; ++s) {
            V3 p0 = spine[s > 0 ? s - 1 : 0];
            V3 p1 = spine[s < steps ? s + 1 : steps];
            V3 tn = norm3(p1 - p0);
            V3 sd = norm3(cross3(prev, tn));
            prev = cross3(tn, sd);
            tanV[s] = tn; sideV[s] = sd; biV[s] = prev;
        }

        // Outer wall rings (with organic longitudinal fluting & flared organic upper collar)
        std::vector<std::vector<uint32_t>> outerRings;
        for (int s = 0; s <= steps; ++s) {
            float t = (float)s / steps;
            float flare = 0.78f + 0.24f * t + 0.14f * ss(0.65f, 1.0f, t);
            float ao = clampf(0.18f + 0.80f * ss(0.15f, 0.98f, t), 0.15f, 1.0f);
            std::vector<uint32_t> ring(segs);
            for (int k = 0; k < segs; ++k) {
                float a = (float)k / segs * TAU;
                float flute = 1.0f + 0.085f * std::sin(a * 6.0f + t * 2.5f + e) + 0.04f * std::cos(a * 3.0f - e * 1.7f);
                float lipUndul = (s == steps) ? (rad * 0.34f * std::sin(a * 3.0f + e * 2.1f) + rad * 0.16f * std::cos(a * 5.0f - e)) : 0.0f;
                float rr = rad * flare * flute;
                V3 pt = spine[s] + (sideV[s] * std::cos(a) + biV[s] * std::sin(a)) * rr + tanV[s] * lipUndul;
                ring[k] = g.v(pt.x, pt.y, pt.z, ao);
            }
            outerRings.push_back(std::move(ring));
        }
        for (int s = 0; s < steps; ++s) {
            for (int k = 0; k < segs; ++k) {
                int kn = (k + 1) % segs;
                g.quad(outerRings[s][k], outerRings[s][kn], outerRings[s + 1][kn], outerRings[s + 1][k]);
            }
        }

        // Thick sculpted rounded rim bevel & deep recessed inner throat (separate vertices -> crisp velvety normals!)
        V3 topP = spine[steps];
        V3 topT = tanV[steps];
        V3 topS = sideV[steps];
        V3 topB = biV[steps];
        float topFlare = 1.16f;
        std::vector<uint32_t> lipOuter(segs), lipCrest(segs), lipInner(segs), throatMid(segs);
        for (int k = 0; k < segs; ++k) {
            float a = (float)k / segs * TAU;
            float flute = 1.0f + 0.085f * std::sin(a * 6.0f + 2.5f + e) + 0.04f * std::cos(a * 3.0f - e * 1.7f);
            float lipUndul = rad * 0.34f * std::sin(a * 3.0f + e * 2.1f) + rad * 0.16f * std::cos(a * 5.0f - e);
            V3 radDir = topS * std::cos(a) + topB * std::sin(a);
            float rOut = rad * topFlare * flute;
            float rCrest = rOut * 0.87f;
            float rIn = rOut * 0.68f;
            V3 pOut = topP + radDir * rOut + topT * lipUndul;
            V3 pCrest = topP + radDir * rCrest + topT * (lipUndul + rad * 0.14f);
            V3 pIn = topP + radDir * rIn + topT * (lipUndul - rad * 0.12f);
            V3 pMid = topP + radDir * (rIn * 0.62f) - topT * (rad * 1.15f);
            lipOuter[k] = g.v(pOut.x, pOut.y, pOut.z, 0.96f);
            lipCrest[k] = g.v(pCrest.x, pCrest.y, pCrest.z, 1.00f); // bright glowing polyp cilia rim!
            lipInner[k] = g.v(pIn.x, pIn.y, pIn.z, 0.58f);
            throatMid[k] = g.v(pMid.x, pMid.y, pMid.z, 0.10f);
        }
        V3 botP = topP - topT * (rad * 2.1f);
        uint32_t cavityBot = g.v(botP.x, botP.y, botP.z, 0.04f);
        for (int k = 0; k < segs; ++k) {
            int kn = (k + 1) % segs;
            g.quad(lipOuter[k], lipOuter[kn], lipCrest[kn], lipCrest[k]);
            g.quad(lipCrest[k], lipCrest[kn], lipInner[kn], lipInner[k]);
            g.quad(lipInner[k], lipInner[kn], throatMid[kn], throatMid[k]);
            g.tri(throatMid[k], throatMid[kn], cavityBot);
        }
    }
    return g;
}

// Whale tail statue (ro - exact smooth metaball SDF + Surface Nets!)
static MeshOut makeWhaleTail() {
    struct Seg { float ax, ay, az, ar, bx, by, bz, br, sq; };
    std::vector<Seg> segs;
    auto addChain = [&](const std::vector<V4>& pts, float sq) {
        for (size_t i = 0; i + 1 < pts.size(); ++i)
            segs.push_back({pts[i].x, pts[i].y, pts[i].z, pts[i].w, pts[i + 1].x, pts[i + 1].y, pts[i + 1].z, pts[i + 1].w, sq});
    };
    addChain({{0,-1.6f,3.7f,1.2f},{0,1.8f,2.35f,0.98f},{0,4.6f,1.0f,0.76f},{0,6.9f,0.1f,0.6f}}, 0.8f);
    addChain({{0,6.6f,0.1f,0.72f},{1.9f,7.9f,0,0.98f},{3.9f,8.8f,-0.1f,0.9f},{5.7f,9.8f,-0.25f,0.64f},{7,11.2f,-0.4f,0.38f},{7.7f,12.8f,-0.55f,0.2f},{7.9f,14.1f,-0.65f,0.1f}}, 0.18f);
    addChain({{0,6.6f,0.1f,0.72f},{-1.7f,8.3f,0.05f,0.96f},{-3.3f,9.7f,-0.05f,0.88f},{-4.7f,11.2f,-0.2f,0.64f},{-5.6f,12.9f,-0.4f,0.38f},{-6,14.6f,-0.5f,0.2f},{-5.9f,15.9f,-0.6f,0.1f}}, 0.18f);

    auto sdf = [&](float x, float y, float z) {
        float v = 1e9f;
        for (const auto& B : segs) {
            float q = B.sq, oz = z / q, cz = B.az / q, dz = B.bz / q;
            float kx = B.bx - B.ax, ky = B.by - B.ay, kz = dz - cz;
            float px = x - B.ax, py = y - B.ay, pz = oz - cz;
            float t = clampf((px * kx + py * ky + pz * kz) / (kx * kx + ky * ky + kz * kz), 0.0f, 1.0f);
            float dist = (len3({px - kx * t, py - ky * t, pz - kz * t}) - lerpf(B.ar, B.br, t)) * q;
            float F = 0.45f, G = std::max(F - std::fabs(v - dist), 0.0f) / F;
            v = std::min(v, dist) - G * G * F * 0.25f;
        }
        return v;
    };
    const float r = 0.12f, ox = -7.6f, oy = -2.6f, oz = -2.2f;
    const int nx = 140, ny = 162, nz = 58;
    std::vector<float> grid((size_t)nx * ny * nz);
    for (int z = 0; z < nz; ++z)
        for (int y = 0; y < ny; ++y)
            for (int x = 0; x < nx; ++x)
                grid[(size_t)x + nx * (y + ny * z)] = -sdf(ox + x * r, oy + y * r, oz + z * r);
    auto sn = surfaceNets(grid, nx, ny, nz);
    MeshOut out; out.flags = 0;
    for (size_t i = 0; i < sn.pos.size(); ++i) {
        V3 g = sn.pos[i];
        float b = 0.7f;
        V3 n = norm3({
            sampleGrid3D(grid, nx, ny, nz, g.x - b, g.y, g.z) - sampleGrid3D(grid, nx, ny, nz, g.x + b, g.y, g.z),
            sampleGrid3D(grid, nx, ny, nz, g.x, g.y - b, g.z) - sampleGrid3D(grid, nx, ny, nz, g.x, g.y + b, g.z),
            sampleGrid3D(grid, nx, ny, nz, g.x, g.y, g.z - b) - sampleGrid3D(grid, nx, ny, nz, g.x, g.y, g.z + b)
        });
        V3 p{ox + g.x * r, oy + g.y * r, oz + g.z * r};
        out.addVert(p, n, {2.0f / 12.0f, 0.3f, 0.92f, 0.85f}, {1.0f, 0.0f});
    }
    out.indices = std::move(sn.idx);
    return out;
}

// Sunken wooden shipwreck with mysterious cabin lantern glow & draped catenary rigging cables
static MeshOut makeShipwreck() {
    Rng rng; rng.seed(220);
    RawGeo g;
    const float e = 17.0f, c = 5.6f, r = 7.6f;
    auto ow = [&](float i) { return c * std::pow(std::max(1.0f - std::pow(std::fabs(i / e), i < 0 ? 3.6f : 2.6f), 0.0f), 0.5f); };
    auto ol = [&](float i) { return r * (1.0f - 0.36f * std::pow(std::fabs(i / e), 2.5f)); };
    auto os = [&](float i) { return 0.5f + (i > 0 ? 3.0f : 3.8f) * std::pow(std::fabs(i / e), 2.2f); };
    auto hullPt = [&](float i, float s, float v = 0.0f) -> V3 {
        float B = ow(i) + v, q = ol(i) + v, O = os(i);
        float sgn = s >= 0 ? 1.0f : -1.0f;
        return {i, O - (q + O) * std::pow(std::max(std::cos(s), 0.0f), 0.66f), B * sgn * std::pow(std::fabs(std::sin(s)), 0.8f)};
    };
    auto hullUp = [](V3 p, int) -> V3 {
        float l = len2(p.y + 0.5f, p.z * 1.3f);
        if (l < 1e-5f) l = 1.0f;
        return {0, (p.y + 0.5f) / l, p.z * 1.3f / l};
    };
    auto upY = [](V3, int) -> V3 { return {0, 1, 0}; };

    // Keel
    std::vector<V3> keel;
    for (int i = 0; i <= 44; ++i) {
        float S = lerpf(-e - 1.0f, e + 2.4f, i / 44.0f);
        float v = std::max(std::fabs(S) / e - 0.78f, 0.0f) * 4.2f;
        keel.push_back({S, -ol(clampf(S, -e, e)) - 0.3f + v * v * v * 4.2f, 0});
    }
    g.sweep(keel, [](int) { return 0.55f; }, [](int) { return 0.95f; }, upY);

    // Hull ribs
    for (float i = -e + 0.7f; i < e - 0.3f; i += 0.8f) {
        float S = rng.next() < 0.1f ? rng.range(-0.9f, -0.2f) : -PI * 0.5f;
        float v = rng.next() < 0.1f ? rng.range(0.2f, 0.9f) : PI * 0.5f;
        // An open side doorway facing the sanctuary. Keep the lower rib.
        if (std::fabs(i) < 1.65f) v = std::min(v, 0.67f);
        std::vector<V3> rib;
        for (int q = 0; q <= 16; ++q) rib.push_back(hullPt(i, lerpf(S, v, q / 16.0f)));
        g.sweep(rib, [](int) { return 0.24f; }, [](int) { return 0.3f; }, hullUp);
    }

    // Hull breaches & planking
    const size_t plankingStart = g.pos.size();
    float bx = rng.range(-6.0f, 2.0f), bh = rng.next() < 0.5f ? 1.0f : -1.0f;
    float holes[4][4] = {{bx, bh * 0.8f, 3.2f, 0.42f}, {7, -bh * 0.95f, 2.4f, 0.34f},
                         {12, bh * 0.5f, 1.7f, 0.28f}, {-11, -bh * 0.55f, 2.1f, 0.3f}};
    auto isHole = [&](float i, float s) {
        if (std::fabs(i) < 1.72f && s > 0.67f) return true;
        for (const auto& h : holes) {
            float a = (i - h[0]) / h[2], b = (s - h[1]) / h[3];
            if (a * a + b * b < 1.0f + 0.45f * std::sin(i * 3.1f + s * 9.0f)) return true;
        }
        return false;
    };
    const int N = 14;
    std::vector<float> L;
    for (float i = -e + 0.35f; i <= e - 0.3f; i += 0.85f) L.push_back(i);
    for (int i = 0; i < N; ++i) {
        float S = lerpf(-1.5f, 1.5f, (float)i / N), v = lerpf(-1.5f, 1.5f, (float)(i + 1) / N);
        float B = S + v < 0 ? -1.0f : 1.0f;
        float q = B < 0 ? v : S, O = B < 0 ? S : v;
        bool hasPrev = false;
        std::array<uint32_t, 4> prev{};
        for (float z : L) {
            V3 p0 = hullPt(z, q, 0.27f), p1 = hullPt(z, O, 0.14f), p2 = hullPt(z, q, 0.1f), p3 = hullPt(z, O, 0.1f);
            std::array<uint32_t, 4> cur = {g.v(p0.x, p0.y, p0.z), g.v(p1.x, p1.y, p1.z), g.v(p2.x, p2.y, p2.z), g.v(p3.x, p3.y, p3.z)};
            if (hasPrev && !isHole(z - 0.42f, (S + v) * 0.5f)) {
                if (B > 0) { g.quad(prev[0], prev[1], cur[1], cur[0]); g.quad(prev[2], cur[2], cur[3], prev[3]); }
                else { g.quad(prev[0], cur[0], cur[1], prev[1]); g.quad(prev[2], prev[3], cur[3], cur[2]); }
            }
            prev = cur; hasPrev = true;
        }
    }
    const size_t plankingEnd = g.pos.size();
    // Gunwales & stern castle walls
    for (float side : {-1.0f, 1.0f}) {
        std::vector<V3> rail;
        for (float v = -e + 0.6f; v <= e - 0.6f; v += 1.0f) rail.push_back(hullPt(v, side * PI * 0.5f, 0.2f));
        g.sweep(rail, [](int) { return 0.3f; }, [](int) { return 0.28f; }, upY);
        for (int v = 0; v < 3; ++v) {
            std::vector<V3> wall;
            for (float B = -e + 0.4f; B <= -e + 8.5f - v; B += 0.9f)
                wall.push_back({B, os(B) + 0.55f + v * 0.86f, side * (std::max(ow(B), 2.6f) + 0.15f)});
            g.sweep(wall, [](int) { return 0.82f; }, [](int) { return 0.09f; }, [=](V3, int) -> V3 { return {0, 0, side}; });
        }
    }
    // Transom planks
    for (float i = -3.0f; i < os(-e) + 3.0f; i += 0.86f) {
        float S = std::max(1.2f, 2.9f * ss(-4.5f, 1.5f, i));
        if (rng.next() < 0.9f)
            g.sweep({{-e + 0.35f, i, -S}, {-e + 0.35f, i, S}}, [](int) { return 0.82f; }, [](int) { return 0.1f; }, [](V3, int) -> V3 { return {1, 0, 0}; });
    }
    // Deck beams & partial deck planks
    for (float i = -e + 2.0f; i < e - 2.0f; i += rng.range(1.8f, 3.2f))
        g.sweep({{i, os(i) - 0.25f, -ow(i)}, {i, os(i) - 0.2f, 0}, {i, os(i) - 0.25f, ow(i)}}, [](int) { return 0.26f; }, [](int) { return 0.26f; }, upY);
    for (float i = -3.9f; i <= 3.9f; i += 0.62f) {
        float S = -e + rng.range(1.0f, 5.0f);
        while (S < e - 4.0f) {
            float v = std::min(S + rng.range(3.0f, 9.0f), e - 3.5f);
            if (rng.next() < 0.6f) {
                std::vector<V3> pl;
                for (float q = S; q <= v; q += 1.0f) if (ow(q) > std::fabs(i) + 0.3f) pl.push_back({q, os(q) - 0.05f, i});
                if (pl.size() > 1) g.sweep(pl, [](int) { return 0.56f; }, [](int) { return 0.07f; }, upY);
            }
            S = v + rng.range(0.5f, 3.0f);
        }
    }
    // Masts, yards, bowsprit
    g.sweep({{7, -r + 0.6f, 0}, {7.1f, 1, 0}, {7.4f, 8, 0.3f}, {7.8f, 15, 0.8f}}, [](int i) { return 0.62f - i * 0.1f; }, [](int i) { return 0.62f - i * 0.1f; }, [](V3, int) -> V3 { return {1, 0, 0}; });
    g.sweep({{7.5f, 9.5f, -5.2f}, {7.5f, 9.6f, 0.3f}, {7.5f, 9.2f, 5.6f}}, [](int) { return 0.26f; }, [](int) { return 0.26f; }, upY);
    g.sweep({{7.7f, 13.2f, -3.2f}, {7.7f, 13.3f, 3.6f}}, [](int) { return 0.2f; }, [](int) { return 0.2f; }, upY);
    g.sweep({{-3, -r + 0.6f, 0}, {-3.2f, 1, 0.2f}, {-3.9f, 6, 1}, {-5.2f, 9.5f, 2.6f}}, [](int i) { return 0.74f - i * 0.1f; }, [](int i) { return 0.74f - i * 0.1f; }, [](V3, int) -> V3 { return {1, 0, 0}; });
    g.sweep({{e + 1.4f, 2.6f, 0}, {e + 8.0f, 5.2f, 0.2f}}, [](int) { return 0.34f; }, [](int) { return 0.34f; }, upY);

    // 2.9 m clear width, 3.3 m tall, with a sill, lintel and plank floor.
    auto alongX = [&](float y, float z, float width, float height) {
        g.sweep({{-1.75f, y, z}, {1.75f, y, z}}, [=](int){ return width; }, [=](int){ return height; }, upY);
    };
    for (float x : {-1.62f, 1.62f}) {
        g.sweep({{x, -4.3f, 4.6f}, {x, -2.4f, 5.4f}, {x, -0.4f, 5.74f}},
                [](int){return 0.28f;}, [](int){return 0.32f;}, [](V3,int)->V3{return {1,0,0};});
    }
    alongX(-0.55f, 5.74f, 0.32f, 0.28f);
    alongX(-4.1f, 4.68f, 0.34f, 0.24f);
    for (int i = 0; i < 15; ++i) alongX(-4.12f, -1.95f + 0.45f*i, 0.455f, 0.12f);
    // Timber bulkheads and lantern supports. The unbroken sill gives the
    // player a visible and collidable reference for the room's true size.
    // Planks overlap by 12 mm, with staggered faces to avoid coplanar flicker.
    const size_t boardsStart = g.pos.size();
    for (int k = 0; k < 7; k++) {
        float y = -3.85f + k*0.53f;
        float depth = 0.17f + (k%2)*0.012f;
        if (k==5) {
            for (V2 span : {V2{-1.75f,-1.19f},V2{-.65f,.65f},V2{1.19f,1.75f}})
                g.sweep({{span.x,y,-1.94f},{span.y,y,-1.94f}},
                        [=](int){return depth;},[](int){return .542f;},upY);
        } else alongX(y, -1.94f, depth, 0.542f);
        for (float x : {-1.79f, 1.79f}) {
            auto start = g.pos.size();
            // Open upper side lights beside the hatch, retaining a solid
            // sill, the upper beam, and the corner posts.
            float end = (k>=3 && k<=5) ? 1.56f : 4.63f;
            g.sweep({{x,y,-2.01f},{x,y,end}}, [=](int){return depth;}, [](int){return 0.542f;}, upY);
            std::fill(g.aux.begin()+start,g.aux.end(),0.62f);
        }
    }
    const size_t boardsEnd = g.pos.size();
    for (float x : {-1.62f,1.62f}) for (float z : {-1.76f,1.52f,4.58f}) {
        g.sweep({{x,-4.16f,z},{x,-0.35f,z}}, [](int){return 0.18f;}, [](int){return 0.23f;},
                [](V3,int)->V3{return {1,0,0};});
    }
    const size_t postsEnd = g.pos.size();
    alongX(-2.99f,-1.43f,0.92f,0.16f);
    alongX(-1.54f,-1.48f,0.85f,0.15f);
    // Bolted shelf tabs under the two marker lamps on the inclined posts.
    for (float x : {-1.62f,1.62f})
        g.sweep({{x-.213f,-1.678f,5.77f},{x+.213f,-1.678f,5.77f}},
                [](int){return .62f;}, [](int){return .077f;}, upY);
    auto norms = g.computeNormals();
    MeshOut out; out.flags = 0;
    for (size_t i = 0; i < g.pos.size(); ++i) {
        V3 p = g.pos[i];
        // Grain runs with the beam, not the world. UV0.y stays zero on
        // static timbers. Vertex colour G selects longitudinal X, Z or Y.
        bool board = i >= boardsStart && i < boardsEnd;
        bool side = board && g.aux[i] == 0.62f;
        bool upright = i >= boardsEnd && i < postsEnd;
        float grain = upright ? 0.93f : side ? 0.62f : (i>=plankingStart && i<plankingEnd ? 0.38f : 0.12f);
        float occlusion = board ? 0.76f : 0.90f;
        out.addVert(p, norms[i], {3.0f/12,grain,occlusion,board ? 0.44f : 0.85f}, {1.0f,0.0f});
    }
    out.indices = std::move(g.idx);

    // Reuse the inner skin budget for milled stock, scarf joints and wet seams.
    const V4 verdigris{4.f/12,.043f,.225f,.48f},iron{7.f/12,.98f,.31f,.18f};
    const V4 gold{7.f/12,.075f,.54f,.86f};
    auto hexHead=[&](V3 p,V3 n,V3 tangent,float r,float shift) {
        V3 up=cross3(n,tangent);
        auto ring=[&](float ra,float rb,float ha,float hb,V4 tint,float bevel) {
            int first=out.vertCount();
            for(int k=0;k<6;k++){
                float a=TAU*k/6+shift;
                V3 u=tangent*std::cos(a)+up*std::sin(a);
                out.addVert(p+u*(r*ra)+n*(r*ha),norm3(n+u*bevel),tint,{1,0});
                out.addVert(p+u*(r*rb)+n*(r*hb),norm3(n+u*(bevel*.62f)),tint,{1,0});
                int i=first+2*k,j=first+2*((k+1)%6);
                out.quad(i,j,j+1,i+1);
            }
            return first;
        };
        ring(1.34f,.68f,-.09f,.15f,iron,.45f);
        uint32_t h=ring(.86f,.61f,.13f,.49f,gold,1.8f)+1;
        for(int k=1;k<=4;k++)out.tri(h,h+2*k,h+2*k+2);
    };
    // Back, sides and shelf lips share the original wood material. The
    // two extra samples on each axis describe a 14 mm bevel at each edge.
    enum Board { LIP, BACK, SIDE };
    auto oak=[&](V3 origin,V3 face,V3 along,float length,float height,int nx,int ny,Board pattern,float grainCode) {
        V3 up=cross3(face,along);
        float seed=h31({origin.x*2,origin.y*3,origin.z*4})*80;
        float knot=(.12f+.77f*fractf(seed))*length;
        auto first=out.vertCount();
        for(int j=0;j<=ny;j++)for(int i=0;i<=nx;i++) {
            auto edge=[](int i,int nx,float length){
                if (!i) return 0.f;
                if (i==nx) return length;
                return .014f+(length-.028f)*float(i-1)/(nx-2);
            };
            float u=edge(i,nx,length),v=edge(j,ny,height);
            bool end=!i||i==nx,lip=!j||j==ny;
            float hew=fbm_wgsl({u*4,v*22,seed},3);
            float aged=vn_wgsl({u*3,v*3,seed});
            float wet=ss(.47f,.73f,fbm_wgsl({u*8+v*.55f,v*.9f,seed},3))*(.33f+.67f*v/height);
            float scar=std::exp(-std::pow((u-knot)*4.f,2.f)-std::pow((v-height*.54f)*9.f,2.f));
            float slash=std::pow(std::max(0.f,std::cos(v*125.f+u*2+scar*4+hew+seed)),6.f);
            float line=std::sin(123*v+.5f*u+seed+9*scar+hew);
            float tone=.637f+.38f*aged+.48f*(hew-.5f)+.087f*line-.21f*slash-.25f*wet-.26f*scar;
            if(pattern==BACK) {
                V3 q=origin+along*u+up*v;
                float rad=len2(std::fabs(q.x)-.92f,q.y+1.2f);
                tone*=.45f+.55f*ss(.257f,.32f,rad);
                tone*=.70f+.30f*ss(.055f,.23f,std::fabs(q.y+1.54f));
            }
            if(pattern==SIDE)tone*=.70f+.30f*ss(0,.36f,u);
            float bevel=(end||lip)?0.f:.012f+.003f*hew;
            if(end||lip)tone=.10f;
            else if (i==1||j==1||i==nx-1||j==ny-1)tone+=.18f;
            float ao=clampf(tone,.105f,1.f);
            float sky=pattern==SIDE?.66f+.21f*aged:.31f+.24f*aged;
            V3 n=norm3(face+up*((lip?(j?.93f:-.80f):.26f*line)+.23f*(hew-.51f)) +along*(end?(i?.95f:-.95f):.25f*(aged-.49f)));
            V3 pt=origin+along*u+up*(v+std::sin(PI*v/height)*(.024f*(hew-.5f)+.025f*scar))+face*bevel;
            out.addVert(pt,n,{3.f/12,grainCode,ao,sky},{1,0});
            if(i&&j){int l=first+j*(nx+1)+i;out.quad(l-nx-2,l-nx-1,l,l-1);}
        }
        auto rivet=[&](float u,float v){
            hexHead(origin+along*u+up*v+face*.014f,face,along,.017f,2*seed);
        };
        auto fasten=[&](float u){
            if (height<.2f) rivet(u,.5f*height);
            else for (float v : {height*.21f,height*.8f}) rivet(u,v);
        };
        if (pattern==SIDE) fasten(.078f);
        else if (length>.34f) for(float u : {.047f,length-.047f}) fasten(u);
    };
    for(int k=0;k<7;k++){
        float bottom=-3.85f+.53f*k-.262f;
        auto plank=[&](float x,float r) {
            oak({x,bottom,-1.853f+.006f*(k%2)},{0,0,1},{1,0,0},r-x,.524f,4+int((r-x)*8),14,BACK,.12f);
        };
        if(k==5){plank(-1.75f,-1.19f);plank(-.65f,.65f);plank(1.19f,1.75f);}
        else {
            float cut=(k%2?.78f:-.56f)+.27f*std::sin(6.66f*k);
            plank(-1.75f,cut-.002f);plank(cut+.002f,1.75f);
        }
        // Two pairs of cleats on each side plank beside the console.
        if(k>=2&&k<=4)for(float sign:{-1.f,1.f}){
            float x=sign*(1.702f-.006f*(k%2));
            for(float z:{-.92f,.65f}){
                oak({x,bottom,z-sign*.078f},{-sign,0,0},{0,0,sign},.156f,.524f,6,7,SIDE,.62f);
            }
        }
    }
    for(float y:{-1.54f,-2.99f}) {
        float front=y>-2?-1.053f:-.968f;
        oak({-1.74f,y-.073f,front},{0,0,1},{1,0,0},3.48f,.146f,43,6,LIP,.12f);
        for (float x:{-1.48f,-.69f,.69f,1.48f})hexHead({x,y,front+.014f},{0,0,1},{1,0,0},.031f,x*.9f);
    }

    // True openings in plank 5, backed by inset blue deadlights. The
    // matched outer square closes the timber around the round bore.
    const V4 brass{7.f/12,.075f,.54f,.65f};
    const V4 timber{3.f/12,.12f,.78f,.44f};
    auto port = [&](float x) {
        constexpr int sides=40;
        auto point = [&](float r,float z,float a,bool square=false) {
            float h=std::cos(a), v=std::sin(a);
            if (square) r/=(std::max(std::fabs(h),std::fabs(v)));
            return V3{x+h*r,-1.20f+v*r*(square?.271f/.27f:1.f),z};
        };
        auto band = [&](float r1,float z1,float r2,float z2,V4 mat,bool square=false) {
            auto start=out.vertCount();
            for (int k=0;k<sides;++k) {
                float a=TAU*k/sides;
                auto n=norm3({(z2-z1)*std::cos(a),(z2-z1)*std::sin(a),r1-r2});
                out.addVert(point(r1,z1,a,square),n,mat,{1,0});
                out.addVert(point(r2,z2,a),n,mat,{1,0});
                uint32_t i=start+2*k,j=start+2*((k+1)%sides);
                out.quad(i,j,j+1,i+1);
            }
        };
        band(.27f,-1.834f,.205f,-1.834f,timber,true);
        band(.27f,-2.031f,.205f,-2.031f,timber,true);
        band(.205f,-2.031f,.205f,-1.834f,timber);
        band(.257f,-1.859f,.257f,-1.808f,brass);
        band(.257f,-1.808f,.243f,-1.795f,brass);
        band(.243f,-1.795f,.209f,-1.795f,verdigris);
        band(.236f,-1.793f,.216f,-1.793f,brass);
        band(.188f,-1.767f,.181f,-1.764f,iron);
        band(.209f,-1.795f,.191f,-1.763f,brass);
        band(.191f,-1.763f,.166f,-1.771f,brass);
        band(.166f,-1.771f,.166f,-1.927f,verdigris);
        band(.166f,-1.927f,.206f,-1.935f,brass);

        // Stay on the unlit side of every note key. Use the glass response
        // with a shallow crown, so the highlight moves when the viewer leans.
        const V4 pane={7.f/12,.899f,.65f,.84f};
        auto mid=out.addVert({x,-1.2f,-1.865f},{0,.277f,.96f},pane,{1,0});
        for(int j=1;j<=5;j++) for(int k=0;k<sides;k++){
            float a=TAU*k/sides;
            float u=j*.2f;
            auto p=point(.17f*u,-1.865f-.029f*u*u,a);
            float r=u*std::cos(a),v=u*std::sin(a);
            V3 n=norm3({r*.86f,.27f+v*1.2f+.065f*std::sin(16*r+3*v),1.f-u*u*.73f});
            auto i=out.addVert(p,n,pane,{1,0});
            auto b=mid+1+(j-1)*sides+((k+1)%sides);
            if(j==1)out.tri(mid,i,b);
            else out.quad(i-sides,i,b,b-sides);
        }
        for (int k=0;k<sides;k+=5){
            float a=TAU*k/sides;
            hexHead(point(.226f,-1.790f,a),{0,0,1},{1,0,0},.020f,a);
        }
        RawGeo studs;
        for (float a : {0.f,PI*.5f})
            studs.tube({point(.177f,-1.81f,a),point(.177f,-1.81f,a+PI)},
                [](int){return .008f;},8,true,[](int){return 1.f;});
        auto normals=studs.computeNormals();
        auto offset=out.vertCount();
        for (size_t i=0;i<studs.pos.size();++i)
            out.addVert(studs.pos[i],normals[i],brass,{1,0});
        for (auto i : studs.idx) out.indices.push_back(i+offset);
    };
    for (float x : {-.92f,.92f}) port(x);

    // The swimmer arrives looking obliquely across the hatch. Frame both
    // sightlines with live coral on the sill. Material 5 shares the reef's
    // positive song response, including after the player swims away.
    auto attach = [&](const RawGeo& patch, float material, float hue) {
        auto offset=out.vertCount();
        auto ns=patch.computeNormals();
        for (size_t i=0;i<patch.pos.size();++i)
            out.addVert(patch.pos[i],ns[i],{material/12.f,hue,patch.aux[i],.61f},{1,0});
        for (auto i:patch.idx) out.indices.push_back(offset+i);
    };
    for (float side : {-1.f,1.f}) {
        RawGeo rails;
        for (float z : {2.28f,3.04f,3.80f})
            rails.tube({{side*1.745f,-2.56f,z},{side*1.745f,-.90f,z}},
                [](int){return .035f;},8,true,[](int){return .51f;});
        attach(rails,7,.075f);
        // A shaded, calcified skeleton supports a thin living mantle at
        // its tips. Only the polyps respond at full song brightness.
        RawGeo skeleton, mantle, tips;
        for (int i=0;i<6;++i) {
            const float x0=1.67f, z0=1.98f+.47f*i;
            const float height=1.21f+.29f*std::sin(i*1.86f)+.34f*(i==5);
            auto stalk=[&](float u) -> V3 {
                if (i==5) {
                    float arc=ss(0.f,.28f,u);
                    return {side*(x0-.27f*arc+.024f*std::sin(9*u)),
                        -2.51f+height*u, z0+.14f*std::cos(4.3f*u)*ss(.0f,.2f,u)};
                }
                return {side*(x0-.23f*u+.044f*std::sin(7*u+i)),
                    -2.51f+height*u, z0+.11f*std::sin(5*u+2*i)};
            };
            std::vector<V3> stem;
            for (int j=0;j<=14;++j) stem.push_back(stalk(j/14.f));
            skeleton.tube(stem,[](int j){return .039f-.0022f*j;},8,true,
                [](int j){return .62f+.023f*j;});
            // Whorls of overlapping calyces above the sill.
            if (i==5) for (int j=2;j<11;++j) {
                const V3 bud=stem[j];
                for (int m=0;m<8;++m) {
                    float a=m*(TAU/8)+j*2.4f;
                    V3 d={side*std::cos(a),0,std::sin(a)};
                    V3 rise={0,.12f+.035f*std::sin(3*a),0};
                    V3 end=bud+d*.086f+rise;
                    mantle.tube({bud,bud+d*.074f+rise*.26f,end},
                        [](int n){return .013f-.002f*n;},6,false,
                        [](int n){return .87f+.06f*n;});
                    tips.tube({end-rise*.35f,end,end+rise*.08f},
                        [](int n){return n==1?.015f:.008f;},6,true,
                        [](int n){return .25f+.125f*n;});
                }
            }
            for (int j=1;j<=9;++j) {
                const V3 node=stem[j+3];
                const float phase=i*2.41f+j*1.36f;
                const float reach=(.23f+.068f*std::cos(phase))*(j%2?1.f:-1.f);
                const V3 lateral={side*.094f*std::sin(phase),0,reach};
                std::vector<V3> branch;
                for (int k=0;k<=6;++k) {
                    float u=k/6.f;
                    branch.push_back(node+lateral*std::sin(1.52f*u)+
                        V3{0,(.19f+.052f*std::sin(phase))*u*(.4f+.6f*u),0});
                }
                skeleton.tube(branch,[](int k){return .018f-.0018f*k;},7,true,
                    [](int k){return .82f+.029f*k;});
                for (int k=2;k<=6;k+=2) {
                    V3 p=branch[k];
                    float a=phase+k*2.46f;
                    V3 bend={side*.066f*std::cos(a),0,.061f*std::sin(a)};
                    V3 rise={0,.12f+.046f*std::sin(1.8f*a),0};
                    V3 end=p+bend+rise;
                    mantle.tube({p,p+bend*.48f+rise*.18f,p+bend*.86f+rise*.59f,end},
                        [](int n){return .0086f-.0012f*n;},5,false,
                        [](int n){return .84f+.05f*n;});
                    tips.tube({end-rise*.25f,end,end+rise*.07f},
                        [](int n){return n==0?.0055f:n==2?.006f:.013f;},5,true,
                        [](int n){return .22f+.15f*n;});
                }
            }
        }
        attach(skeleton,4,.166f);
        attach(mantle,4,.229f);
        attach(tips,5,.177f);
    }

    // Lathed copper foot, stepped cap, enamel barrel and six protective
    // stays. The two thin inlays are separate bands for the pitch cues.
    auto lantern = [&](V3 origin, float scale, float id) {
        constexpr int slices = 24;
        auto point = [&](float r, float y, float a) {
            return origin + V3{r*std::cos(a),y,r*std::sin(a)}*scale;
        };
        auto profile = [&](std::initializer_list<V2> points, float surface) {
            auto prev = *points.begin();
            for (auto it = points.begin()+1; it != points.end(); ++it) {
                auto next = *it;
                uint32_t base = out.vertCount();
                for (int k=0; k<slices; ++k) {
                    float a = k * TAU/slices;
                    V3 n = norm3({(next.y-prev.y)*std::cos(a),prev.x-next.x,(next.y-prev.y)*std::sin(a)});
                    for (auto h : {prev,next}) {
                        // Preserve the entrance lamps and the single/double
                        // pitch inlays exactly. Shape highlights on the case.
                        if(id<.15f||surface>.75f){
                            out.addVert(point(h.x,h.y,a),n,{7.f/12,id,surface,.68f},{1,0});continue;
                        }
                        float wear=fbm_wgsl({3*std::cos(a),h.y*7,3*std::sin(a)+id},3);
                        V4 tag={7.f/12,id,surface,.39f+wear*.56f};
                        auto normal=n;
                        if(surface==.55f){
                            normal=norm3(n+V3{.23f*std::sin(7*a),.51f*(wear-.5f),.08f*std::cos(8*a)});
                            if (std::fabs(h.y)>.4f && std::fabs(h.y)<.45f) tag.w=.12f;
                        }else if(surface==.66f){
                            float roll=std::pow(std::max(0.f,std::cos(9*a-.65f)),12.f);
                            float shoulder=ss(.18f,.38f,h.y);
                            normal=norm3(n+V3{.16f*std::sin(9*a),.15f+1.25f*roll+1.05f*shoulder+.17f*(wear-.5f),0});
                        }else if(surface<.1f){
                            tag=surface<.04f?iron:verdigris;
                        }
                        out.addVert(point(h.x,h.y,a),normal,tag,{1,0});
                    }
                    int i = base + 2*k, j = base + 2*((k+1)%slices);
                    out.quad(i,i+1,j+1,j);
                }
                prev = next;
            }
        };
        profile({{0,-.67f},{.36f,-.67f},{.39f,-.63f},{.39f,-.56f},{.30f,-.51f},
                 {.25f,-.45f},{.32f,-.41f},{.32f,-.37f},{.27f,-.34f}},0.55f);
        profile({{.27f,-.34f},{.287f,-.16f},{.287f,.19f},{.268f,.36f}},0.66f);
        profile({{.268f,.36f},{.32f,.39f},{.32f,.44f},{.26f,.48f},{.175f,.53f},
                 {.175f,.57f},{.07f,.59f},{.07f,.64f},{0,.64f}},0.55f);
        // Lower single stripe for bass. Upper double stripe for treble.
        for (float y : {-0.18f,0.11f,0.21f}) {
            float w = y < 0 ? .046f : .026f;
            profile({{.27f,y-w},{.297f,y-w},{.297f,y+w},{.27f,y+w}},y<0 ? .81f : .97f);
        }
        if(id>.15f) {
            profile({{.389f,-.612f},{.391f,-.608f},{.391f,-.578f},{.389f,-.572f}},.05f);
            profile({{.293f,-.498f},{.272f,-.477f}},.02f);
            profile({{.317f,-.406f},{.322f,-.394f}},.05f);
            profile({{.321f,.398f},{.321f,.417f}},.02f);
            profile({{.264f,.485f},{.246f,.494f}},.05f);
            for(int j=0;j<12;j++){
                float a=TAU*(j+.5f)/12;
                V3 n={std::cos(a),0,std::sin(a)};
                V3 side={std::sin(a),0,-std::cos(a)};
                hexHead(point(.39f,-.591f,a),n,side,.014f,a);
                if(j%2)hexHead(point(.32f,.424f,a),n,side,.013f,a);
            }
        }
        RawGeo bars;
        for (int k=0;k<6;++k) {
            float a=(k+.5f)*TAU/6;
            bars.tube({point(.295f,-.39f,a),point(.321f,-.2f,a),point(.321f,.19f,a),point(.296f,.42f,a)},
                      [=](int){return .021f*scale;},6,true,[](int){return 1.f;});
        }
        auto normals = bars.computeNormals();
        auto offset = out.vertCount();
        for (size_t i=0; i<bars.pos.size(); ++i)
            out.addVert(bars.pos[i],normals[i],{7.f/12,id,.55f,.78f},{1.f,0.f});
        for (auto i : bars.idx) out.indices.push_back(i+offset);
    };
    for (int i=-1; i<=1; ++i) lantern({i*1.12f,-2.25f,-1.38f},1.f,0.5f+i*0.25f);
    for (float x : {-1.62f,1.62f}) {
        lantern({x,-1.34f,5.87f},0.46f,0.075f);
    }

    // Mysterious ethereal cabin glow portals, ancient stern lantern & draped catenary rigging cables (mat = 7/12)
    RawGeo extras;
    auto addGlowOrb = [&](V3 cPos, float rx, float ry, float rz, float vaoTag) {
        const int st = 8, sl = 12;
        std::vector<std::vector<uint32_t>> rgs;
        for (int j = 0; j <= st; ++j) {
            float phi = (float)j / st * PI;
            std::vector<uint32_t> rg(sl);
            for (int k = 0; k < sl; ++k) {
                float th = (float)k / sl * TAU;
                rg[k] = extras.v(cPos.x + std::sin(phi) * std::cos(th) * rx,
                                 cPos.y + std::cos(phi) * ry,
                                 cPos.z + std::sin(phi) * std::sin(th) * rz, vaoTag);
            }
            rgs.push_back(std::move(rg));
        }
        for (int j = 0; j < st; ++j)
            for (int k = 0; k < sl; ++k) {
                int kn = (k + 1) % sl;
                extras.quad(rgs[j][k], rgs[j + 1][k], rgs[j + 1][kn], rgs[j][kn]);
            }
    };
    // Warm amber-cyan ghostly cabin lanterns & illuminated interior breach cores (vao = 0.95 warm amber, 0.84 cyan)
    addGlowOrb({-15.9f, 4.9f, -1.55f}, 0.32f, 0.55f, 0.42f, 0.96f);
    addGlowOrb({-15.9f, 4.9f,  0.00f}, 0.36f, 0.62f, 0.48f, 0.96f);
    addGlowOrb({-15.9f, 4.9f,  1.55f}, 0.32f, 0.55f, 0.42f, 0.96f);
    addGlowOrb({-12.5f, 4.5f,  2.75f}, 0.55f, 0.42f, 0.25f, 0.94f);
    addGlowOrb({-12.5f, 4.5f, -2.75f}, 0.55f, 0.42f, 0.25f, 0.94f);
    // Ethereal sunken hold lanterns visible through broken lower hull ribs from VP2 below!
    addGlowOrb({-3.5f, -1.8f,  1.4f}, 1.35f, 0.95f, 1.15f, 0.84f);
    addGlowOrb({ 5.2f, -2.2f, -1.2f}, 1.15f, 0.85f, 1.05f, 0.95f);
    addGlowOrb({10.8f, -1.5f,  0.6f}, 0.90f, 0.72f, 0.82f, 0.84f);

    // Draped sagging catenary rigging ropes & broken dangling mooring chains (vao = 0.28)
    auto addCatenaryRope = [&](V3 a, V3 b, float sag, float rad, int segs) {
        std::vector<V3> pts;
        for (int i = 0; i <= segs; ++i) {
            float t = (float)i / segs;
            V3 p = a * (1.0f - t) + b * t;
            p.y -= sag * 4.0f * t * (1.0f - t);
            pts.push_back(p);
        }
        extras.tube(pts, [&](int) { return rad; }, 6, true, [](int) { return 0.28f; });
    };
    addCatenaryRope({7.8f, 14.4f, 0.8f}, {e + 7.2f, 4.9f, 0.2f}, 2.4f, 0.065f, 14);
    addCatenaryRope({7.5f, 9.5f, -4.9f}, {-4.2f, 6.2f, -2.8f}, 2.1f, 0.055f, 12);
    addCatenaryRope({7.5f, 9.2f,  5.1f}, {-5.0f, 9.2f,  2.5f}, 1.8f, 0.055f, 12);
    addCatenaryRope({7.7f, 13.2f, -3.0f}, {12.5f, 2.2f, -3.5f}, 1.9f, 0.050f, 12);
    addCatenaryRope({7.7f, 13.3f,  3.4f}, {11.0f, 2.0f,  3.8f}, 1.9f, 0.050f, 12);
    // Dangling broken mooring cables hanging down from beneath the hull into the abyssal canyon
    auto addDanglingRope = [&](V3 top, float dropLen, float driftX, float driftZ, float rad) {
        std::vector<V3> pts;
        for (int i = 0; i <= 12; ++i) {
            float t = (float)i / 12.0f;
            float sway = std::sin(t * PI * 1.6f + top.x) * 0.45f * t;
            pts.push_back({top.x + driftX * t * t + sway, top.y - dropLen * t, top.z + driftZ * t * t + sway * 0.6f});
        }
        extras.tube(pts, [&](int i) { return rad * (1.0f - 0.35f * (float)i / 12.0f); }, 6, true, [](int) { return 0.24f; });
    };
    addDanglingRope({e + 6.5f, 4.6f, 0.2f}, 9.5f, 1.4f, 1.1f, 0.085f);
    addDanglingRope({ 6.0f, -4.8f,  3.2f}, 7.8f, -0.8f, 1.3f, 0.075f);
    addDanglingRope({-2.5f, -5.2f, -3.4f}, 8.4f, 0.9f, -1.2f, 0.075f);
    addDanglingRope({-13.2f, -1.2f, 2.9f}, 6.8f, -1.1f, 0.8f, 0.065f);
    addDanglingRope({ 11.4f, -3.4f, -2.5f}, 6.2f, 0.7f, -0.9f, 0.065f);

    auto extraNorms = extras.computeNormals();
    uint32_t exBase = out.vertCount();
    for (size_t i = 0; i < extras.pos.size(); ++i) {
        out.addVert(extras.pos[i], extraNorms[i], {7.0f / 12.0f, 1.0f, clampf(extras.aux[i], 0.08f, 1.0f), 0.90f}, {1.0f, 0.0f});
    }
    for (uint32_t id : extras.idx) out.indices.push_back(exBase + id);
    return out;
}

// ---------------------------------------------------------------------------
// Abyssal Leviathan: 28m Living Bioluminescent Ghost Blue Whale + Spirit Aura
// ---------------------------------------------------------------------------

static MeshOut makeLeviathan() {
    RawGeo g;
    std::vector<V2> uvs;
    std::vector<V2> uv1s;
    std::vector<V4> cols;

    auto addV = [&](V3 p, V2 uv, V2 u1, float finMask, float flukeMask, float zNorm) -> uint32_t {
        uint32_t id = g.v(p.x, p.y, p.z, 1.0f);
        uvs.push_back(uv);
        uv1s.push_back(u1);
        cols.push_back({0.55f /*Leviathan body*/, finMask, flukeMask, clampf(zNorm, 0.0f, 1.0f)});
        return id;
    };

    // 1. Sculpted 28m streamlined fusiform whale torso (z = +13.5 nose -> -12.6 peduncle)
    // Keep the old caudal stations. Extra samples are concentrated at the
    // rostrum and at the landmarks in the existing 2048 px skin chart.
    std::vector<float> stations, angles;
    for (int i=0;i<80;++i) {
        int rows=i<3 ? 5 : (i>=13 && i<17 ? 6 : 1);
        for (int j=0;j<rows;++j) stations.push_back((i+float(j)/rows)/80);
        int flank=std::min(i,79-i);
        int cols=flank>=17 && flank<=22 ? 4 : 1;
        for (int j=0;j<cols;++j) angles.push_back((i+float(j)/cols)/80);
    }
    const int nRings=stations.size(), nCirc=angles.size();
    stations.push_back(1.f);
    angles.push_back(1.f);
    std::vector<std::vector<uint32_t>> rings;
    for (int r = 0; r <= nRings; ++r) {
        float v = stations[r]; // 0 nose -> 1 caudal peduncle end
        float z = lerpf(13.5f, -12.6f, v);
        float zNorm = (13.5f - z) / 28.0f;

        // Anatomical blue-whale width & height envelope
        float headIn = ss(0.0f, 0.24f, v);
        float tailOut = std::pow(clampf(1.0f - ss(0.26f, 0.98f, v), 0.0f, 1.0f), 0.72f);
        float cap = 1.f-std::min(1.f,v/.042f);
        float tipClose = std::sqrt(1.f-cap*cap) * ss(1.0f, 0.975f, v);

        // Broad, rounded rorqual rostrum. Blend into the shoulder before
        // the pectoral fin root without altering length or tail profile.
        float rostrum = 1.0f - ss(.06f,.23f,v);
        float rx = (.14f + .97f*rostrum + 2.02f*std::pow(headIn,.62f)*tailOut) * tipClose + .03f;
        float ryTop = (0.12f + 1.52f * std::pow(ss(0.0f, 0.28f, v), 0.78f) * std::pow(clampf(1.0f - ss(0.32f, 0.99f, v), 0.0f, 1.0f), 0.56f)) * tipClose + 0.03f;
        float ryBot = (0.10f + 1.96f * std::pow(ss(0.0f, 0.22f, v), 0.65f) * std::pow(clampf(1.0f - ss(0.24f, 0.96f, v), 0.0f, 1.0f), 0.85f)) * tipClose + 0.03f;

        // Subtle graceful spinal arch & streamlined caudal peduncle lateral compression
        ryTop += .36f * rostrum * tipClose;
        ryBot += .45f * rostrum * tipClose;
        float yCenter = 0.28f * std::sin(v * PI) - 0.18f * ss(0.0f, 0.16f, v) * (1.0f - ss(0.16f, 0.45f, v));
        float pedunclePinch = ss(0.66f, 0.95f, v);
        rx *= (1.0f - 0.46f * pedunclePinch);
        ryTop *= (1.0f + 0.22f * pedunclePinch);
        ryBot *= (1.0f + 0.20f * pedunclePinch);

        // Falcate swept-back dorsal fin ridge around v in [0.64..0.77]
        float dorsalEnv = ss(0.62f, 0.69f, v) * ss(0.79f, 0.71f, v);
        // Subtle brow/eye ridge around v = 0.165
        float browEnv = std::exp(-std::pow((v - 0.165f) / 0.032f, 2.0f));
        // Subtle ventral chin keel
        float jawLine = ss(0.03f, 0.16f, v) * ss(0.30f, 0.20f, v);

        std::vector<uint32_t> ring(nCirc + 1);
        for (int c = 0; c <= nCirc; ++c) {
            float u = angles[c];
            float ang = u * TAU; // 0 = dorsal top, PI/2 = right flank, PI = ventral belly
            float sa = std::sin(ang), ca = std::cos(ang);
            float ry = (ca >= 0.0f) ? ryTop : ryBot;

            // Broad U-shaped whale rostrum cross-section near head
            float broadness = 1.0f + 0.16f * jawLine * std::pow(std::fabs(sa), 1.4f);
            float px = sa * rx * broadness;
            float pleat = ss(-0.15f, -0.92f, ca) * ss(0.03f, 0.18f, v) * ss(0.60f, 0.33f, v);
            float py = yCenter + ca * ry + 0.036f * pleat * std::cos(26 * ang);
            px *= 1 - 0.06f * jawLine * std::exp(-120 * (ca + 0.12f) * (ca + 0.12f));

            // Sculpt sleek dorsal ridge crest
            float topAlign = std::pow(std::max(ca, 0.0f), 14.0f);
            py += dorsalEnv * topAlign * 0.88f;
            // Subtle caudal dorsal/ventral keel blade
            float keelAlign = std::pow(std::fabs(ca), 12.0f);
            py += (ca >= 0.0f ? 1.0f : -1.0f) * pedunclePinch * keelAlign * 0.22f;
            // Gentle orbital brow bump
            float eyeSide = std::exp(-std::pow((std::fabs(std::fabs(ang - PI) - PI * 0.56f)) / 0.16f, 2.0f));
            px += (sa >= 0.0f ? 1.0f : -1.0f) * browEnv * eyeSide * 0.16f;

            // In-model cornea, lid roll and lip groove. Keep every vertex
            // on the original station so the texture and swim wave agree.
            float flank = 2.f*std::min(u,1.f-u);
            float chart = v*.84f;
            float dx=(chart-.157f)*31.f, dy=(flank-.48f)*4.95f;
            float eye=len2(dx*.83f,dy*1.16f);
            float dome=.065f*ss(.145f,.01f,eye);
            float rim=.042f*ss(.052f,0.f,std::fabs(eye-.17f))*(dy<0 ? 1.f:.58f);
            float crease=.032f*ss(.024f,.002f,std::fabs(eye-.132f));
            float lip=flank-(.535f+.038f*std::sin(21.f*chart));
            float jaw=(.029f*ss(.028f,0,std::fabs(lip-.028f))-
                       .046f*ss(.021f,.002f,std::fabs(lip)))*ss(.18f,.131f,chart)*tipClose;
            px += (sa>=0 ? 1.f:-1.f)*(dome+rim-crease+jaw);

            float vTex = clampf(v * 0.84f, 0.0f, 0.84f);
            ring[c] = addV({px, py, z}, {u, vTex}, {0.0f, sa >= 0.0f ? 1.0f : -1.0f}, dorsalEnv * topAlign, 0.0f, zNorm);
        }
        rings.push_back(std::move(ring));
    }
    for (int r = 0; r < nRings; ++r) {
        for (int c = 0; c < nCirc; ++c) {
            g.quad(rings[r][c], rings[r][c + 1], rings[r + 1][c + 1], rings[r + 1][c]);
        }
    }

    // 2. Sweeping 5.4m luminous pectoral flippers (left & right, smooth hydrofoil loft)
    for (float side : {-1.0f, 1.0f}) {
        const int spanSegs = 18, chordSegs = 14;
        std::vector<std::vector<uint32_t>> fRings;
        for (int s = 0; s <= spanSegs; ++s) {
            float t = (float)s / spanSegs; // 0 = shoulder root, 1 = graceful wingtip
            float cx = side * (1.35f + 4.35f * std::pow(t, 0.86f));
            float cy = -0.68f - 1.08f * std::sin(t * PI * 0.72f) + 0.34f * t * t;
            float cz = 4.15f - 4.95f * std::pow(t, 1.18f);
            float chord = (2.15f * std::pow(1.0f - t, 0.62f) + 0.22f) * (1.0f - 0.14f * std::sin(t * PI));
            float thick = (0.36f * std::pow(1.0f - t, 0.95f) + 0.03f);
            // Humpback-inspired graceful scalloped leading edge tubercles
            float leadScallop = 0.10f * std::sin(t * PI * 6.0f) * std::sin(t * PI);
            std::vector<uint32_t> rg(chordSegs + 1);
            for (int k = 0; k <= chordSegs; ++k) {
                float u = (float)k / chordSegs;
                float a = u * TAU; // 0 = leading edge (+Z), PI = trailing edge (-Z)
                float ca = std::cos(a), sa = std::sin(a);
                float localZ = (ca * 0.5f + 0.08f) * chord + (ca > 0.0f ? leadScallop * ca : 0.0f);
                float localY = sa * thick * (0.65f + 0.35f * ca);
                V3 pt{cx, cy + localY, cz + localZ};
                float zNorm = (13.5f - pt.z) / 28.0f;
                float uTex = 0.22f + 0.22f * t;
                float vTex = lerpf(0.26f, 0.56f, 0.5f - 0.5f * ca) + t * 0.24f;
                rg[k] = addV(pt, {uTex, clampf(vTex, 0.02f, 0.98f)}, {t, side}, 0.85f * ss(0.15f, 0.9f, t), 0.0f, zNorm);
            }
            fRings.push_back(std::move(rg));
        }
        for (int s = 0; s < spanSegs; ++s) {
            for (int k = 0; k < chordSegs; ++k) {
                if (side > 0.0f) g.quad(fRings[s][k], fRings[s + 1][k], fRings[s + 1][k + 1], fRings[s][k + 1]);
                else g.quad(fRings[s][k], fRings[s][k + 1], fRings[s + 1][k + 1], fRings[s + 1][k]);
            }
        }
    }

    // 3. Majestic 9.2m wide crescent tail flukes with iconic median notch
    {
        const int spanSegs = 36, chordSegs = 12;
        std::vector<std::vector<uint32_t>> tRings;
        for (int s = 0; s <= spanSegs; ++s) {
            float sx = (float)s / spanSegs * 2.0f - 1.0f; // -1 left tip .. +1 right tip
            float ax = std::fabs(sx);
            float px = sx * 4.65f;
            float leadZ = -11.35f - 2.35f * std::pow(ax, 1.38f);
            float notch = 0.42f * std::exp(-std::pow(ax / 0.085f, 2.0f));
            float trailZ = -13.65f - 0.95f * std::pow(ax, 1.55f) + notch + 0.14f * std::sin(ax * PI * 4.0f) * (1.0f - ax);
            if (trailZ > leadZ - 0.16f) trailZ = leadZ - 0.16f;
            float thick = 0.28f * std::pow(1.0f - ax, 0.90f) + 0.025f;
            float archY = 0.24f * std::pow(ax, 1.7f);
            std::vector<uint32_t> rg(chordSegs + 1);
            for (int k = 0; k <= chordSegs; ++k) {
                float a = (float)k / chordSegs * TAU;
                float ca = std::cos(a), sa = std::sin(a);
                float pz = lerpf(trailZ, leadZ, 0.5f + 0.5f * ca);
                float py = archY + sa * thick * (0.65f + 0.35f * ca);
                float zNorm = (13.5f - pz) / 28.0f;
                float uTex = 0.5f * ax;
                float vTex = lerpf(0.80f, 0.99f, 0.5f - 0.5f * ca * 0.5f + ax * 0.45f);
                rg[k] = addV({px, py, pz}, {uTex, clampf(vTex, 0.78f, 0.995f)}, {0.0f, sx >= 0.0f ? 1.0f : -1.0f}, 0.0f, ss(0.05f, 0.92f, ax), zNorm);
            }
            tRings.push_back(std::move(rg));
        }
        for (int s = 0; s < spanSegs; ++s) {
            for (int k = 0; k < chordSegs; ++k) {
                g.quad(tRings[s][k], tRings[s + 1][k], tRings[s + 1][k + 1], tRings[s][k + 1]);
            }
        }
    }

    auto norms = g.computeNormals();
    MeshOut out; out.flags = 3; // 72B AbyssalCreature layout
    for (size_t i = 0; i < g.pos.size(); ++i) {
        out.addVert(g.pos[i], norms[i], cols[i], uvs[i], uv1s[i], {0, 0, 0, 0});
    }
    out.indices = std::move(g.idx);
    return out;
}

// Ethereal ADD-blended spirit veil, dorsal ribbon & trailing fluke glow streamers locked to Leviathan swimming wave
static MeshOut makeLeviathanAura() {
    MeshOut out; out.flags = 3;
    auto addRibbon = [&](const std::vector<V3>& spine, const std::vector<V3>& widthVec,
                         const std::vector<float>& zNorms, const std::vector<float>& pecSpans, float sideSign, float hueTag) {
        uint32_t base = out.vertCount();
        int n = (int)spine.size();
        for (int i = 0; i < n; ++i) {
            float v = (float)i / (n - 1);
            V3 w = widthVec[i];
            V3 nrm = norm3({w.z, 0.35f, -w.x});
            for (int sd = 0; sd < 2; ++sd) {
                float u = (float)sd; // 0 = attached edge, 1 = billowing ethereal tip
                V3 pt = spine[i] + w * u;
                out.addVert(pt, nrm, {0.35f /*Leviathan spirit aura*/, hueTag, u, zNorms[i]}, {u, v}, {pecSpans[i], sideSign}, {0, 0, 0, 0});
            }
        }
        for (int i = 0; i < n - 1; ++i) {
            uint32_t a = base + i * 2;
            out.quad(a, a + 1, a + 3, a + 2);
        }
    };

    // 1. Flowing diaphanous dorsal spirit fin veil along whale spine
    {
        std::vector<V3> sp, wv; std::vector<float> zn, ps;
        for (int i = 0; i <= 26; ++i) {
            float t = (float)i / 26.0f;
            float z = lerpf(6.5f, -12.8f, t);
            float y = 1.38f * std::pow(1.0f - t, 0.45f) + 0.25f * std::sin(t * PI);
            float h = (0.35f + 1.35f * std::sin(t * PI) + 0.55f * std::exp(-std::pow((t - 0.62f) / 0.12f, 2.0f))) * ss(0.0f, 0.12f, t);
            sp.push_back({0.0f, y, z});
            wv.push_back({0.08f * std::sin(t * 14.0f), h, -0.45f * h});
            zn.push_back(clampf((13.5f - z) / 28.0f, 0.0f, 1.0f));
            ps.push_back(0.0f);
        }
        addRibbon(sp, wv, zn, ps, 0.0f, 0.25f);
    }

    // 2. Gossamer luminous pectoral trailing ribbons + long trailing tail-fluke spirit streamers
    for (float side : {-1.0f, 1.0f}) {
        // Pectoral trailing spirit veil
        {
            std::vector<V3> sp, wv; std::vector<float> zn, ps;
            for (int i = 0; i <= 16; ++i) {
                float t = (float)i / 16.0f;
                float px = side * (1.7f + 4.0f * std::pow(t, 0.86f));
                float py = -0.72f - 1.02f * std::sin(t * PI * 0.72f) + 0.32f * t * t;
                float pz = 3.2f - 4.95f * std::pow(t, 1.18f);
                float trail = (0.6f + 2.6f * std::sin(t * PI * 0.85f));
                sp.push_back({px, py, pz});
                wv.push_back({side * 0.35f * trail, 0.18f * std::sin(t * 8.0f), -trail});
                zn.push_back(clampf((13.5f - pz) / 28.0f, 0.0f, 1.0f));
                ps.push_back(t);
            }
            addRibbon(sp, wv, zn, ps, side, 0.55f);
        }
        // Long 7.5m streaming fluke spirit ribbons
        {
            std::vector<V3> sp, wv; std::vector<float> zn, ps;
            for (int i = 0; i <= 20; ++i) {
                float t = (float)i / 20.0f;
                float px = side * (4.45f - 0.55f * t + 0.45f * std::sin(t * 5.0f));
                float py = 0.22f + 0.35f * std::sin(t * 4.2f + side);
                float pz = -14.1f - t * 7.8f;
                float wid = 0.52f * (1.0f - 0.78f * t);
                sp.push_back({px, py, pz});
                wv.push_back({-side * wid, wid * 0.35f, -0.25f});
                zn.push_back(1.0f + t * 0.28f); // smoothly continues tail wave propagation!
                ps.push_back(0.0f);
            }
            addRibbon(sp, wv, zn, ps, side, 0.85f);
        }
    }
    return out;
}

// Bioluminescent Hydrothermal Black-Smoker Chimney Cluster (mat = 6/12, buried root to -0.55)
static RawGeo makeHydrothermalVent(int seed) {
    Rng rng; rng.seed(350 + seed * 31);
    RawGeo g;
    const int chimneys = 4;
    const int segs = 14;
    // Shared volcanic mound base deeply buried below terrain
    g.tube({{0, -0.60f, 0}, {0, -0.15f, 0}, {0, 0.22f, 0}, {0, 0.52f, 0}},
           [](int i) { return i == 0 ? 1.25f : (i == 1 ? 1.15f : (i == 2 ? 0.92f : 0.60f)); }, segs, true,
           [](int i) { return 0.14f + i * 0.12f; });

    for (int c = 0; c < chimneys; ++c) {
        float ang = (c == 0) ? 0.0f : (c - 1) * (TAU / 3.0f) + rng.range(-0.35f, 0.35f);
        float dist = (c == 0) ? 0.0f : rng.range(0.45f, 0.85f);
        float h = (c == 0) ? rng.range(2.2f, 3.0f) : rng.range(1.1f, 2.0f);
        float baseR = (c == 0) ? 0.52f : rng.range(0.28f, 0.42f);
        float ox = std::cos(ang) * dist, oz = std::sin(ang) * dist;

        std::vector<std::vector<uint32_t>> rings;
        const int hSteps = 9;
        for (int s = 0; s <= hSteps; ++s) {
            float t = (float)s / hSteps;
            float y = lerpf(-0.48f, h, t);
            float tierFlange = 1.0f + 0.18f * std::pow(std::max(std::sin(t * PI * 4.0f), 0.0f), 3.0f) * ss(0.2f, 0.85f, t);
            float rBase = baseR * lerpf(1.15f, 0.52f, t) * tierFlange;
            float heat = (s == hSteps) ? 0.96f : (0.18f + 0.58f * t * t);
            std::vector<uint32_t> rg(segs);
            for (int k = 0; k < segs; ++k) {
                float a = (float)k / segs * TAU;
                float n = 1.0f + 0.22f * (mt_js(std::cos(a) * 2.1f + seed + c, y * 1.8f, std::sin(a) * 2.1f, 2) - 0.5f);
                float lipJagged = (s == hSteps) ? (0.14f * std::sin(a * 4.0f + c) + 0.08f * std::cos(a * 7.0f)) : 0.0f;
                rg[k] = g.v(ox + std::cos(a) * rBase * n, y + lipJagged, oz + std::sin(a) * rBase * n, heat);
            }
            rings.push_back(std::move(rg));
        }
        for (int s = 0; s < hSteps; ++s)
            for (int k = 0; k < segs; ++k) {
                int kn = (k + 1) % segs;
                g.quad(rings[s][k], rings[s][kn], rings[s + 1][kn], rings[s + 1][k]);
            }
        // Glowing molten-mineral inner crater rim & recessed caldera
        std::vector<uint32_t> innerRim(segs);
        for (int k = 0; k < segs; ++k) {
            float a = (float)k / segs * TAU;
            float rIn = baseR * 0.30f;
            innerRim[k] = g.v(ox + std::cos(a) * rIn, h - 0.16f, oz + std::sin(a) * rIn, 1.00f);
        }
        uint32_t coreV = g.v(ox, h - 0.55f, oz, 1.00f);
        for (int k = 0; k < segs; ++k) {
            int kn = (k + 1) % segs;
            g.quad(rings.back()[k], rings.back()[kn], innerRim[kn], innerRim[k]);
            g.tri(innerRim[k], innerRim[kn], coreV);
        }
    }
    return g;
}

// Pandora Bioluminescent Reef Mushroom Cluster (mat = 8/12, buried root stem)
static RawGeo makeGlowMushrooms(int seed) {
    Rng rng; rng.seed(410 + seed * 23);
    RawGeo g;
    const int count = 4;
    for (int m = 0; m < count; ++m) {
        float ang = (m / (float)count) * TAU + rng.range(-0.3f, 0.3f);
        float dist = (m == 0) ? 0.0f : rng.range(0.11f, 0.34f);
        float h = (m == 0) ? rng.range(0.34f, 0.50f) : rng.range(0.16f, 0.36f);
        float capR = h * rng.range(0.56f, 0.84f);
        float ox = std::cos(ang) * dist, oz = std::sin(ang) * dist;
        float leanX = std::cos(ang) * rng.range(0.04f, 0.14f);
        float leanZ = std::sin(ang) * rng.range(0.04f, 0.14f);

        // Curved graceful translucent stem rooted underground (-0.28)
        std::vector<V3> stem = {
            {ox, -0.28f, oz},
            {ox + leanX * 0.2f, h * 0.15f, oz + leanZ * 0.2f},
            {ox + leanX * 0.65f, h * 0.60f, oz + leanZ * 0.65f},
            {ox + leanX, h, oz + leanZ}
        };
        g.tube(stem, [&](int i) { return capR * (i == 0 ? 0.26f : (i == 3 ? 0.16f : 0.20f)); }, 6, false,
               [](int i) { return 0.16f + i * 0.12f; });

        // Sculpted fluted glowing umbrella cap + luminous underside gills
        V3 top = stem.back();
        const int cSegs = 12;
        const float prof[6][3] = {
            {0.00f,  0.34f, 0.72f},
            {0.35f,  0.30f, 0.78f},
            {0.72f,  0.18f, 0.88f},
            {1.00f,  0.02f, 1.00f}, // glowing ruffled cap rim
            {0.82f, -0.04f, 0.96f}, // bright luminous gills underside
            {0.16f, -0.02f, 0.85f},
        };
        std::vector<std::vector<uint32_t>> cRings;
        for (int r = 0; r < 6; ++r) {
            std::vector<uint32_t> rg(cSegs);
            for (int k = 0; k < cSegs; ++k) {
                float a = (float)k / cSegs * TAU;
                float ruffle = (r == 3) ? (1.0f + 0.10f * std::sin(a * 7.0f + m * 2.1f)) : 1.0f;
                float yWav = (r == 3) ? (capR * 0.07f * std::cos(a * 5.0f - m)) : 0.0f;
                float rr = capR * prof[r][0] * ruffle;
                rg[k] = g.v(top.x + std::cos(a) * rr, top.y + capR * prof[r][1] + yWav, top.z + std::sin(a) * rr, prof[r][2]);
            }
            cRings.push_back(std::move(rg));
        }
        for (int r = 0; r < 5; ++r)
            for (int k = 0; k < cSegs; ++k) {
                int kn = (k + 1) % cSegs;
                g.quad(cRings[r][k], cRings[r][kn], cRings[r + 1][kn], cRings[r + 1][k]);
            }
    }
    return g;
}

// Spiral Christmas-Tree Feather Tube Worms (mat = 9/12, calcareous tube + 3-tier spiral feathery crown)
static RawGeo makeTubeWorms(int seed, int detail) {
    Rng rng; rng.seed(460 + seed * 19);
    RawGeo g;
    const int worms = 4;
    for (int w = 0; w < worms; ++w) {
        float ang = (w / (float)worms) * TAU + rng.range(-0.3f, 0.3f);
        float dist = rng.range(0.03f, 0.24f);
        float h = rng.range(0.26f, 0.52f);
        float ox = std::cos(ang) * dist, oz = std::sin(ang) * dist;
        float lx = std::cos(ang) * rng.range(0.06f, 0.16f);
        float lz = std::sin(ang) * rng.range(0.06f, 0.16f);
        std::vector<V3> pts = {
            {ox, -0.28f, oz},
            {ox + lx * 0.35f, h * 0.35f, oz + lz * 0.35f},
            {ox + lx * 0.85f, h * 0.80f, oz + lz * 0.85f},
            {ox + lx, h, oz + lz}
        };
        if (detail > 0) {
            // A flared tube lip with a continuous shaft up the spiral.
            const V3 top = pts.back();
            const V3 up{0,1,0};
            const V3 rim = pts[2]*0.21f + top*0.79f;
            pts.insert(pts.end()-1, rim);
            pts.push_back(top + up*.009f);
            pts.push_back(top + up*.10f);
            pts.push_back(top + up*.212f);
            const float radius[] = {.038f,.034f,.029f,.025f,.034f,.012f,.008f,.004f};
            const float shade[] = {.39f,.703f,.773f,.68f,.838f,.83f,.86f,.96f};
            g.tube(pts, [&](int i){return radius[i];}, 6, true, [&](int i){return shade[i];});
            // Each radiole starts inside the tube. A curved vane curls away
            // from the stalk and narrows again at the luminous, rounded tip.
            const bool fine = detail == 2;
            const int count = fine ? 45 : 36;
            for (int i = 0; i < count; ++i) {
                const float t = float(i)/(count-1);
                const float ripple = std::sin(1.13f*i + .32f*w);
                const float a = t*TAU*3.f + w*1.3f + .029f*ripple;
                const float r = (.157f - .108f*t) * (.925f + .08f*std::sin(4.1f*i+w));
                const float curl = std::sin(11.f*t + w*1.2f);
                const float neck = .209f*t;
                const float reach = .021f + .009f*ripple + .003f*t;
                auto emit = [&](float x, float lateral, float y, float light) {
                    const float b = a + .49f*x + .19f*curl*x*x;
                    const float edge = r*lateral;
                    return g.v(top.x+r*x*std::cos(b)-edge*std::sin(b),
                        top.y+neck+y+reach*x*x+.009f*std::sin(4.0f*x-3.f*t)*x+.096f*edge*curl,
                        top.z+r*x*std::sin(b)+edge*std::cos(b),light);
                };
                const auto j = emit(.02f,0,0,.815f);
                if (fine) {
                    emit(.395f,-.086f,-.003f,.752f);
                    emit(.38f,.004f,.001f,.935f);
                    emit(.388f,.09f,-.003f,.803f);
                    emit(.722f,-.120f,.005f,.83f);
                    emit(.744f,.009f,.011f,.985f);
                    emit(.694f,.094f,.003f,.756f);
                    emit(.957f,-.061f,.010f,.84f);
                    emit(.936f,.075f,.007f,.871f);
                    emit(1.f,0,.012f,.99f);
                    g.tri(j,j+1,j+2);
                    g.tri(j,j+2,j+3);
                    g.quad(j+1,j+4,j+5,j+2);
                    g.quad(j+2,j+5,j+6,j+3);
                    g.tri(j+4,j+7,j+5); g.tri(j+5,j+7,j+8);
                    g.tri(j+5,j+8,j+6); g.tri(j+7,j+9,j+8);
                } else {
                    emit(.64f,-.158f,.002f,.69f);
                    emit(.60f,.15f,-.002f,.765f);
                    emit(1.f,0,.002f,.90f);
                    g.tri(j,j+1,j+2); g.tri(j+1,j+3,j+2);
                }
            }
            continue;
        }

        g.tube(pts, [](int i) { return 0.038f - i * 0.004f; }, 6, false, [](int i) { return 0.15f + i * 0.06f; });

        // Delicate 3-tier helical feathery radioles crown (vao = 0.72..1.00 vibrant luminous plume!)
        V3 top = pts.back();
        const int spiralSteps = 18;
        uint32_t prevIn = 0, prevOut = 0;
        for (int s = 0; s <= spiralSteps; ++s) {
            float t = (float)s / spiralSteps;
            float sa = t * TAU * 3.0f + w * 1.3f;
            float rIn = 0.012f * (1.0f - 0.5f * t);
            float rOut = (0.145f * (1.0f - 0.72f * t) + 0.025f) * (0.86f + 0.14f * std::sin(s * 2.4f));
            float py = top.y + t * 0.24f;
            uint32_t vIn = g.v(top.x + std::cos(sa) * rIn, py, top.z + std::sin(sa) * rIn, 0.62f + 0.20f * t);
            uint32_t vOut = g.v(top.x + std::cos(sa) * rOut, py + 0.028f, top.z + std::sin(sa) * rOut, 0.90f + 0.10f * t);
            if (s > 0) g.quad(prevIn, prevOut, vOut, vIn);
            prevIn = vIn; prevOut = vOut;
        }
    }
    return g;
}

// Iridescent Fluted Giant Pearl Clam + Luminous Nacre Pearl Orb (mat = 10/12)
static RawGeo makePearlClam(int seed) {
    Rng rng; rng.seed(510 + seed * 13);
    RawGeo g;
    auto buildValve = [&](float openAngle, float ySign) {
        const int uSegs = 12, vSegs = 4;
        float ca = std::cos(openAngle), sa = std::sin(openAngle);
        std::vector<std::vector<uint32_t>> grid;
        for (int j = 0; j <= vSegs; ++j) {
            float v = (float)j / vSegs; // 0 hinge -> 1 fluted outer rim
            std::vector<uint32_t> row(uSegs + 1);
            for (int i = 0; i <= uSegs; ++i) {
                float u = (float)i / uSegs; // 0..1 fan angle
                float fanAng = (u - 0.5f) * PI * 0.96f;
                float rad = 0.06f + 0.46f * std::pow(v, 0.85f);
                float flute = 0.036f * std::sin(u * PI * 9.0f) * v * v;
                float cup = ySign * (0.14f * std::sin(v * PI) + flute);
                float lx = std::sin(fanAng) * rad;
                float lz = std::cos(fanAng) * rad;
                float ly = cup;
                // Rotate valve around hinge X-axis
                float ry = ly * ca - lz * sa;
                float rz = ly * sa + lz * ca;
                float nacre = 0.25f + 0.42f * v;
                row[i] = g.v(lx, ry + 0.04f, rz, nacre);
            }
            grid.push_back(std::move(row));
        }
        for (int j = 0; j < vSegs; ++j)
            for (int i = 0; i < uSegs; ++i) {
                if (ySign > 0.0f) g.quad(grid[j][i], grid[j + 1][i], grid[j + 1][i + 1], grid[j][i + 1]);
                else g.quad(grid[j][i], grid[j][i + 1], grid[j + 1][i + 1], grid[j + 1][i]);
            }
    };
    buildValve(-0.08f, -1.0f); // lower valve resting deep in sand
    buildValve( 0.62f,  1.0f); // upper valve gently open revealing glowing pearl

    // Luminous iridescent pearl orb cradled inside the shell (vao = 0.98)
    const int st = 6, sl = 10;
    const float pr = 0.115f;
    std::vector<std::vector<uint32_t>> pRings;
    for (int j = 0; j <= st; ++j) {
        float phi = (float)j / st * PI;
        std::vector<uint32_t> rg(sl);
        for (int k = 0; k < sl; ++k) {
            float th = (float)k / sl * TAU;
            rg[k] = g.v(std::sin(phi) * std::cos(th) * pr,
                        0.12f + std::cos(phi) * pr,
                        0.24f + std::sin(phi) * std::sin(th) * pr, 0.98f);
        }
        pRings.push_back(std::move(rg));
    }
    for (int j = 0; j < st; ++j)
        for (int k = 0; k < sl; ++k) {
            int kn = (k + 1) % sl;
            g.quad(pRings[j][k], pRings[j + 1][k], pRings[j + 1][kn], pRings[j][kn]);
        }
    return g;
}

// Fleshy sculpted marine pedal base anchoring each Sea Anemone seamlessly into steep rock (mat = 11/12)
static RawGeo makeAnemoneBase() {
    RawGeo g;
    const int segs = 14;
    const float prof[6][3] = {
        {0.25f, -0.32f, 0.25f},
        {0.24f, -0.08f, 0.45f},
        {0.22f,  0.06f, 0.68f},
        {0.19f,  0.14f, 0.85f},
        {0.13f,  0.16f, 0.92f},
        {0.00f,  0.11f, 0.72f},
    };
    std::vector<std::vector<uint32_t>> rings;
    for (int r = 0; r < 6; ++r) {
        std::vector<uint32_t> rg(segs);
        for (int k = 0; k < segs; ++k) {
            float a = (float)k / segs * TAU;
            float w = 1.0f + 0.08f * std::sin(a * 6.0f + r);
            rg[k] = g.v(std::cos(a) * prof[r][0] * w, prof[r][1], std::sin(a) * prof[r][0] * w, prof[r][2]);
        }
        rings.push_back(std::move(rg));
    }
    for (int r = 0; r < 5; ++r)
        for (int k = 0; k < segs; ++k) {
            int kn = (k + 1) % segs;
            g.quad(rings[r][k], rings[r + 1][k], rings[r + 1][kn], rings[r][kn]);
        }
    return g;
}

// Manta ray (io - exact 72x22 organic wings + whip tail + cephalic horns!)
static MeshOut makeManta() {
    RawGeo g;
    const int e = 64, c = 20;
    std::vector<std::vector<uint32_t>> rings;
    for (int s = 0; s <= e; ++s) {
        float n = (float)s / e * 2.0f - 1.0f, u = std::fabs(n);
        float f = 0.52f - 0.74f * std::pow(u, 1.35f)
                + 0.07f * std::exp(-std::pow((u - 0.13f) / 0.05f, 2.0f))
                - 0.05f * std::exp(-std::pow(u / 0.05f, 2.0f)) - 0.08f * std::pow(u, 5.0f);
        float m = -0.5f + 0.3f * std::pow(u, 0.8f) + 0.02f - 0.08f * std::pow(u, 5.0f);
        if (f < m + 0.004f) f = m + 0.004f;
        float x = 0.08f * std::pow(1.0f - u, 1.15f) + 0.004f + 0.12f * std::exp(-std::pow(n / 0.2f, 2.0f));
        std::vector<uint32_t> ring;
        for (int a = 0; a < c; ++a) {
            float E = (float)a / c * TAU;
            ring.push_back(g.v(n, x * std::sin(E) * (0.62f + 0.38f * std::cos(E)), lerpf(m, f, 0.5f + 0.5f * std::cos(E)), n));
        }
        rings.push_back(std::move(ring));
    }
    for (int s = 0; s < e; ++s)
        for (int n = 0; n < c; ++n) {
            int u = (n + 1) % c;
            g.quad(rings[s][n], rings[s + 1][n], rings[s + 1][u], rings[s][u]);
        }
    std::vector<V3> tail;
    for (int s = 0; s <= 8; ++s) tail.push_back({0, 0, -0.42f - s * 0.19f});
    g.tube(tail, [](int s) { return 0.016f * (1.0f - s / 9.0f); }, 4, true, [](int) { return 0.0f; });
    for (float s : {-1.0f, 1.0f}) {
        g.tube({{s * 0.12f, -0.02f, 0.48f}, {s * 0.135f, -0.05f, 0.6f}, {s * 0.115f, -0.09f, 0.69f}, {s * 0.085f, -0.125f, 0.74f}},
               [](int u) { return 0.045f * (1.0f - u / 4.4f); }, 6, true, [=](int) { return s * 0.1f; });
    }
    auto norms = g.computeNormals();
    MeshOut out; out.flags = 3; // Match AbyssalCreature layout (72B)
    for (size_t i = 0; i < g.pos.size(); ++i) {
        V3 p = g.pos[i];
        out.addVert(p, norms[i], {1.0f, 0.0f, 0.0f, g.aux[i]}, {p.x, p.z}, {p.x, p.y}, {0, 0, 0, 0});
    }
    out.indices = std::move(g.idx);
    return out;
}

// Append transformed RawGeo into MeshOut
static void appendGeo(MeshOut& out, const RawGeo& g, const std::vector<V3>& norms,
                      V3 pos, V4 quat, float scale, float matNorm, float seed, float skyOcc,
                      float bobAmp = 0.0f, float detailScale = 1.0f) {
    uint32_t base = out.vertCount();
    for (size_t i = 0; i < g.pos.size(); ++i) {
        V3 wp = pos + qRot(quat, g.pos[i] * scale);
        V3 wn = norm3(qRot(quat, norms[i]));
        float ao = clampf(g.aux[i], 0.05f, 1.0f);
        // UV0.v may be flipped by the material graph. Only floating rocks
        // carry non-zero heave, packed into the scale component above one.
        out.addVert(wp, wn, {matNorm, seed, ao, skyOcc}, {detailScale + bobAmp, 0.0f});
    }
    for (uint32_t id : g.idx) out.indices.push_back(base + id);
}

// ---------------------------------------------------------------------------
// High-Subdivision Sinuous Kelp / Seagrass / Anemone / Lace Sea Fan Builders (AbyssalFlora)
// ---------------------------------------------------------------------------

static void addBlade(MeshOut& out, V3 basePos, float len, float yaw, float tilt, float width,
                     float hAbove, int type, float s1, float s2, float curl, float skyOcc, int rows, bool wide3 = false) {
    float cy = std::cos(yaw), sy = std::sin(yaw);
    float ct = std::cos(tilt), st = std::sin(tilt);
    V3 d{st * cy, ct, st * sy};
    V3 pe{ct * cy, -st, ct * sy};
    V3 sd{-sy, 0.0f, cy};

    float shpX = 0.5f, shpY = 0.35f, wav = 1.6f;
    switch (type) {
        case 0: shpX = 0.50f; shpY = 0.32f; wav = 1.9f; break;
        case 1: shpX = 0.05f; shpY = 0.10f; wav = 0.3f; break;
        case 2: shpX = 0.45f; shpY = 0.35f; wav = 2.2f; break;
        case 3: shpX = 0.70f; shpY = 0.60f; wav = 2.4f; break;
        case 4: shpX = 0.50f; shpY = 0.40f; wav = 1.8f; break;
        case 5: shpX = 0.60f; shpY = 0.60f; wav = 1.0f; break;
        case 6: shpX = 0.40f; shpY = 0.30f; wav = 2.0f; break;
        case 7: shpX = 0.60f; shpY = 0.50f; wav = 1.0f; break;
        case 8: shpX = 0.55f; shpY = 0.45f; wav = 1.4f; break; // Bioluminescent sea anemone tentacle
        case 9: shpX = 0.52f; shpY = 0.38f; wav = 1.1f; break; // Delicate lace sea fan frond
        case 10: shpX = 0.48f; shpY = 0.35f; wav = 2.1f; break; // Shipwreck draped bioluminescent kelp
    }
    float k = (curl - 0.3f) * 2.0f;
    float kq = k * 1.7f;
    float ka = std::fabs(kq) < 0.06f ? 0.06f : kq;
    int cols = wide3 ? 3 : 2;
    uint32_t baseIdx = out.vertCount();
    for (int r = 0; r < rows; ++r) {
        // Uniform linear v spacing (eliminates old 70.7% flat-quad compression!)
        float v = (float)r / (rows - 1);
        float freq = 2.7f + 2.1f * s2;
        float wph = v * freq + s1 * 30.0f;
        // Compound organic S-wave along blade length
        float wv = (std::sin(wph) * 0.054f + std::sin(wph * 1.85f + 1.2f) * 0.012f) * wav;
        float sK = std::sin(ka * v), cK = std::cos(ka * v);
        V3 c = basePos + (d * (sK / ka) + pe * ((1.0f - cK) / ka + wv * v)) * len;
        float sl = sK + wv + (std::cos(wph) * 0.054f + std::cos(wph * 1.85f + 1.2f) * 0.0222f) * wav * v * freq;
        V3 N = norm3(pe * cK - d * sl);
        float tw = (s1 - 0.5f) * 2.3f * v;
        V3 S = sd * std::cos(tw) + N * std::sin(tw);
        V3 N2 = N * std::cos(tw) - sd * std::sin(tw);
        float shape = (type == 8)
            ? std::max(0.14f, 1.0f - 0.78f * std::pow(v, 0.88f))
            : std::pow(std::max(std::sin(PI * std::pow(clampf(v, 0.002f, 0.998f), shpX)), 0.0f), shpY);
        float hw = width * 0.5f * shape;
        float hCur = hAbove + std::max(0.0f, c.y - basePos.y);
        for (int ci = 0; ci < cols; ++ci) {
            float u = wide3 ? (ci - 1.0f) : (ci == 0 ? -1.0f : 1.0f);
            float midArch = wide3 ? ((1.0f - u * u) * width * 0.095f * std::sin(PI * v)) : 0.0f;
            float ruf = std::sin(v * 7.0f + s2 * 30.0f) * width * 0.10f * u * std::sin(PI * v);
            V3 pt = c + S * (u * hw) + N2 * (ruf + midArch);
            V3 nrm = norm3(N2 + S * (u * (wide3 ? 0.52f : 0.45f)));
            out.addVert(pt, nrm, {(float)type / 12.0f, s1, s2, hCur}, {u, v}, {skyOcc, len});
        }
    }
    for (int r = 0; r < rows - 1; ++r) {
        uint32_t a = baseIdx + r * cols;
        if (wide3) {
            out.quad(a, a + 1, a + 4, a + 3);
            out.quad(a + 1, a + 2, a + 5, a + 4);
        } else {
            out.quad(a, a + 1, a + 3, a + 2);
        }
    }
}

// Continuous 5-sided smooth tubular kelp vine stipe (replaces disconnected 2-quad paper strips!)
static void addTubularStipe(MeshOut& out, const std::vector<V3>& pts, const std::vector<float>& hVals,
                            float baseRad, float s1, float s2, float skyOcc) {
    if (pts.size() < 2) return;
    const int segs = 5;
    uint32_t base = out.vertCount();
    V3 prev{0.31f, 0.9f, 0.3f};
    int n = (int)pts.size();
    for (int m = 0; m < n; ++m) {
        float v = (float)m / (n - 1);
        V3 p = pts[m];
        V3 p0 = pts[m > 0 ? m - 1 : 0];
        V3 p1 = pts[m + 1 < n ? m + 1 : n - 1];
        V3 tan = norm3(p1 - p0);
        V3 side = norm3(cross3(prev, tan));
        prev = cross3(tan, side);
        float rad = baseRad * (1.0f - 0.55f * v);
        for (int k = 0; k < segs; ++k) {
            float a = (float)k / segs * TAU;
            V3 radial = side * std::cos(a) + prev * std::sin(a);
            V3 pt = p + radial * rad;
            out.addVert(pt, norm3(radial), {1.0f / 12.0f, s1, s2, hVals[m]}, {std::cos(a) * 0.6f, v}, {skyOcc, hVals.back()});
        }
    }
    for (int m = 0; m < n - 1; ++m) {
        uint32_t r0 = base + m * segs, r1 = r0 + segs;
        for (int k = 0; k < segs; ++k) {
            int kn = (k + 1) % segs;
            out.quad(r0 + k, r0 + kn, r1 + kn, r1 + k);
        }
    }
}

// Delicate Gorgonian Lace Sea Fan (AbyssalFlora ty = 9): multi-tiered swaying perforated fan coral
static void addLaceSeaFan(MeshOut& out, V3 basePos, float scale, float yaw, float hueSeed, float skyOcc, Rng& rng) {
    // 9 radiating curved lacy primary fan fronds forming an iconic open gorgonian sea fan
    const int mainFronds = 9;
    for (int f = 0; f < mainFronds; ++f) {
        float fanT = ((float)f / (mainFronds - 1)) * 2.0f - 1.0f; // -1..+1 across fan plane
        float tilt = std::fabs(fanT) * 0.92f + rng.range(0.02f, 0.08f);
        float sideYaw = yaw + (fanT >= 0.0f ? 0.0f : PI) + rng.range(-0.10f, 0.10f);
        float len = scale * (0.68f + 0.42f * (1.0f - fanT * fanT)) * rng.range(0.88f, 1.12f);
        float wid = scale * (0.16f + 0.08f * (1.0f - std::fabs(fanT)));
        addBlade(out, {basePos.x, basePos.y - 0.06f * scale, basePos.z}, len, sideYaw, tilt, wid,
                 0.18f * scale, 9, hueSeed, rng.next(), rng.range(0.32f, 0.56f), skyOcc, 6, true);
    }
}

// ---------------------------------------------------------------------------
// Ultra-Detailed Translucent Pulsing Bioluminescent Jellyfish (AbyssalJelly)
// ---------------------------------------------------------------------------

static void addJellyfish(MeshOut& out, V3 center, float radius, float hue, float phase, bool distant) {
    // Four vertices per lobe on the near bell, plus the shared closing edge.
    const int radSegs = distant ? 12 : 48, rings = distant ? 5 : 18;
    uint32_t base = out.vertCount();
    for (int j = 0; j <= rings; ++j) {
        float v = (float)j / rings; // 0 = apex, 1 = rim margin
        float theta = v * (PI * 0.63f);
        float rBase = std::sin(theta) * radius * (1.0f + 0.09f * std::sin(v * PI));
        float y = std::cos(theta) * radius * 0.85f;
        for (int i = 0; i <= radSegs; ++i) {
            float u = (float)i / radSegs;
            float ang = u * TAU;
            float scallop = 1.0f + (0.048f * std::cos(ang * 12.0f) + 0.016f * std::cos(ang * 24.0f)) * v * v;
            float rr = rBase * scallop;
            float px = center.x + std::cos(ang) * rr;
            float pz = center.z + std::sin(ang) * rr;
            float py = center.y + y - (0.052f * std::cos(ang * 12.0f) + 0.018f * std::sin(ang * 24.0f)) * radius * v * v;
            V3 n = norm3({std::cos(ang) * std::sin(theta), std::cos(theta) * 0.85f, std::sin(ang) * std::sin(theta)});
            out.addVert({px, py, pz}, n, {hue, phase, 0.0f /*bell*/, v}, {u, v}, {std::cos(ang) * v, std::sin(ang) * v});
        }
    }
    for (int j = 0; j < rings; ++j) {
        for (int i = 0; i < radSegs; ++i) {
            uint32_t a = base + j * (radSegs + 1) + i;
            uint32_t b = a + (radSegs + 1);
            out.quad(a, b, b + 1, a + 1);
        }
    }

    // 2. Delicate hanging ruffled lace velarium skirt below the bell rim (partType = 0.18)
    {
        const int fRings = distant ? 1 : 4;
        uint32_t fBase = out.vertCount();
        float rimTheta = PI * 0.63f;
        float rimR0 = std::sin(rimTheta) * radius;
        float rimY0 = center.y + std::cos(rimTheta) * radius * 0.85f;
        for (int j = 0; j <= fRings; ++j) {
            float fv = (float)j / fRings; // 0 = attached to bell margin, 1 = lacy hem
            for (int i = 0; i <= radSegs; ++i) {
                float u = (float)i / radSegs;
                float ang = u * TAU;
                float laceWave = (0.055f * std::cos(ang * 12.0f) + 0.032f * std::sin(ang * 24.0f + fv * 2.5f));
                float rr = rimR0 * (1.0f - 0.14f * fv + laceWave * fv + (1-fv) * (0.048f * std::cos(ang * 12.0f) + 0.016f * std::cos(ang * 24.0f)));
                float py = rimY0 - fv * radius * 0.24f - radius * (0.052f * std::cos(ang * 12.0f) + 0.018f * std::sin(ang * 24.0f));
                V3 n = norm3({std::cos(ang), -0.35f, std::sin(ang)});
                out.addVert({center.x + std::cos(ang) * rr, py, center.z + std::sin(ang) * rr},
                            n, {hue, phase, 0.18f /*velarium frill*/, fv}, {u, fv}, {std::cos(ang), std::sin(ang)});
            }
        }
        for (int j = 0; j < fRings; ++j) {
            for (int i = 0; i < radSegs; ++i) {
                uint32_t a = fBase + j * (radSegs + 1) + i;
                uint32_t b = a + (radSegs + 1);
                out.quad(a, b, b + 1, a + 1);
            }
        }
    }

    // More samples around the four lobes and oral arms at the sanctuary.
    const bool closeBell = !distant && len2(center.x-10,center.z-7)<12;
    {
        const int cRad = distant ? 6 : closeBell ? 52 : 28;
        const int cRings = distant ? 3 : closeBell ? 20 : 10;
        uint32_t coreBase = out.vertCount();
        for (int j = 0; j <= cRings; ++j) {
            float v = (float)j / cRings;
            float theta = v * (PI * 0.62f);
            for (int i = 0; i <= cRad; ++i) {
                float u = (float)i / cRad, ang = u * TAU;
                float clover = 1.0f + 0.34f * std::cos(ang * 4.0f) * std::sin(v * PI);
                float rr = std::sin(theta) * radius * 0.42f * clover;
                float py = center.y + std::cos(theta) * radius * 0.40f + radius * 0.17f - 0.05f * radius * std::sin(ang * 4.0f) * v;
                V3 n = norm3({std::cos(ang) * std::sin(theta), std::cos(theta), std::sin(ang) * std::sin(theta)});
                out.addVert({center.x + std::cos(ang) * rr, py, center.z + std::sin(ang) * rr},
                            n, {hue, phase, 0.35f /*clover gonads*/, v}, {u, v}, {std::cos(ang) * v * 0.42f, std::sin(ang) * v * 0.42f});
            }
        }
        for (int j = 0; j < cRings; ++j)
            for (int i = 0; i < cRad; ++i) {
                uint32_t a = coreBase + j * (cRad + 1) + i, b = a + (cRad + 1);
                out.quad(a, b, b + 1, a + 1);
            }
    }

    // 4. Four spiral oral arms with crossed curtains.
    for (int arm = 0; arm < (distant ? 2 : 4); ++arm) {
        float aAng = arm * PI * 0.5f + phase * TAU;
        V3 sdir{-std::sin(aAng), 0, std::cos(aAng)};
        V3 rdir{std::cos(aAng), 0, std::sin(aAng)};
        const int segs = distant ? 4 : closeBell ? 40 : 18;
        float armLen = radius * 2.55f;
        for (int plane = 0; plane < 2; ++plane) {
            V3 wDir = (plane == 0) ? sdir : rdir;
            V3 nDir = (plane == 0) ? rdir : sdir;
            uint32_t ab = out.vertCount();
            for (int s = 0; s <= segs; ++s) {
                float v = (float)s / segs;
                float w = radius * (plane == 0 ? 0.25f : 0.16f) * (1.0f - 0.72f * v) * (0.68f + 0.32f * std::sin(v * 22.0f + arm + plane * 1.5f));
                float sway = std::sin(v * 5.2f + arm * 1.7f) * radius * 0.20f * v;
                float twist = v * 3.8f + arm * 1.1f;
                V3 wRot = wDir * std::cos(twist) + nDir * std::sin(twist);
                V3 spine = {center.x + rdir.x * (radius * 0.13f + sway),
                            center.y + radius * 0.22f - v * armLen,
                            center.z + rdir.z * (radius * 0.13f + sway)};
                for (int sd = 0; sd < 2; ++sd) {
                    float u = sd == 0 ? -1.0f : 1.0f;
                    V3 pt = spine + wRot * (u * w);
                    out.addVert(pt, nDir, {hue, phase, 0.55f /*oral arms*/, v}, {u * 0.5f + 0.5f, v}, {rdir.x * 0.3f, rdir.z * 0.3f});
                }
            }
            for (int s = 0; s < segs; ++s) {
                uint32_t a = ab + s * 2;
                out.quad(a, a + 1, a + 3, a + 2);
            }
        }
    }

    // Each root uses the exact rim vertex, including scallop, phase and UV1.
    for (int t = 0; t < 12; t += distant ? 2 : 1) {
        int rim = (base + rings * (radSegs + 1) + t * radSegs / 12) * out.strideFloats();
        V3 root{out.verts[rim], out.verts[rim+1], out.verts[rim+2]};
        float ang = t * TAU / 12;
        V3 radial{std::cos(ang), 0, std::sin(ang)};
        V3 side{-radial.z, 0, radial.x};
        int steps = distant ? 4 : 19, sides = distant ? 2 : 4;
        float length = radius * (2.75f + 0.95f * fractf(std::sin(t * 17.3f + phase * 31.0f) * 43758.5f));
        uint32_t start = out.vertCount();
        for (int j = 0; j <= steps; ++j) {
            // Cluster the first four rings around each tentacle's anchoring
            // bulb. Its centre and pulse remain identical to the bell vertex.
            float k0 = float(j) / steps;
            float v = distant ? k0 : k0 * (0.16f + 0.84f*k0);
            float w = radius * (distant ? 0.04f : 0.022f) * (1 - 0.6f*v) * (1 + 0.22f*std::sin(v*26+t));
            float arc = std::sin(PI * clampf(v / .24f, 0, 1));
            w *= 1 + 0.78f * ss(0.062f,0.012f,v);
            V3 p = root + radial * (radius * (0.085f*arc + std::sin(v*4.6f+t)*.16f*v))
                        + side * (radius*.043f*arc * (t%2 ? 1.f : -1.f)) - V3{0,v*length,0};
            for (int k = 0; k < sides; ++k) {
                float a = k * TAU / sides;
                V3 n = radial * std::sin(a) + side * std::cos(a);
                out.addVert(p + n*(j == 0 ? 0 : w), n, {hue, phase, 0.95f, v}, {t/12.f,v}, {radial.x, radial.z});
                if (!j || (distant && k)) continue;
                int a0 = start + (j-1)*sides + k;
                int a1 = start + (j-1)*sides + (k+1)%sides;
                out.quad(a0,a1,a1+sides,a0+sides);
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Feathered Volumetric God-Ray Shafts & Hydrothermal Mineral Light Plumes
// ---------------------------------------------------------------------------

using WhalePatrol = std::array<V3, 920>;

static void addGodRayCylinder(MeshOut& out, V3 topCenter, float length, float topRad, float botRad,
                              float intensity, float seed, const WhalePatrol* patrol) {
    V3 sunDir = norm3({0.27f, 1.0f, -0.24f});
    V3 axis = -sunDir; // pointing downward into the sea
    V3 side = norm3(cross3(axis, {0, 0, 1}));
    V3 bitan = norm3(cross3(axis, side));
    const int segs = 16;
    // Sample the profile where its derivative changes. Stop the transparent
    // skirt once radiance has fallen below one percent. Carry its extinction
    // in UV1 so both eyes interpolate the same baked optical density.
    constexpr float stations[]={0,.065f,.135f,.20f,.29f,.43f,.55f,.66f,.77f,.85f,.92f};
    constexpr int rings=10;
    uint32_t base = out.vertCount();
    for (int r = 0; r <= rings; ++r) {
        float v = stations[r];
        V3 c = topCenter + axis * (v * length);
        // The foot's emitted energy is already attenuated to almost zero.
        // Taper its screen footprint and cap coverage close to the sea floor.
        float rad = lerpf(topRad, botRad, v) * (1.f - .94f*ss(.48f,.95f,v));
        for (int i = 0; i <= segs; ++i) {
            float u = (float)i / segs;
            float ang = u * TAU;
            V3 n = norm3(side * std::cos(ang) + bitan * std::sin(ang));
            V3 pt = c + n * rad;
            // col: (fxMode=0.0 godray, intensity, seed, v)
            float density = intensity*ss(0,.20f,v)*ss(1,.28f,v)*std::exp2(.011f*pt.y);
            // The moving jaw crosses the additive shell here. Feather the
            // two adjacent rings before cell splitting so seam copies agree.
            if (patrol && (v == .29f || v == .43f)) {
                float distance = 10.f;
                for (V3 p : *patrol) distance = std::min(distance, len3(pt - p));
                density *= .12f + .88f * ss(6.5f, 9.3f, distance);
            }
            out.addVert(pt, n, {0.0f, intensity, seed, v}, {u, v}, {r==rings?0.f:density, length});
        }
    }
    for (int r = 0; r < rings; ++r) {
        for (int i = 0; i < segs; ++i) {
            uint32_t a = base + r * (segs + 1) + i;
            uint32_t b = a + (segs + 1);
            out.quad(a, b, b + 1, a + 1);
        }
    }
}

// Soft undulating Golden-Cyan Mineral Light Plume rising above a Hydrothermal Vent (AbyssalFx mode=0.12)
static void addVentPlume(MeshOut& out, V3 craterPos, float height, float baseRad, float topRad, float seed, float violetTint) {
    const int segs = 14, rings = 10;
    for (int layer = 0; layer < 2; ++layer) {
        float rMul = (layer == 0) ? 0.62f : 1.15f;
        float inten = (layer == 0) ? 0.95f : 0.55f;
        uint32_t base = out.vertCount();
        for (int r = 0; r <= rings; ++r) {
            float v = (float)r / rings; // 0 = vent crater, 1 = upper plume fadeout
            float rad = lerpf(baseRad, topRad, std::pow(v, 0.78f)) * rMul;
            float driftX = std::sin(v * 3.5f + seed * 12.0f) * 0.35f * v;
            float driftZ = std::cos(v * 3.1f + seed * 9.0f) * 0.35f * v;
            for (int i = 0; i <= segs; ++i) {
                float u = (float)i / segs;
                float ang = u * TAU;
                V3 n{std::cos(ang), 0.0f, std::sin(ang)};
                V3 pt{craterPos.x + driftX + n.x * rad, craterPos.y + v * height, craterPos.z + driftZ + n.z * rad};
                out.addVert(pt, n, {0.12f /*fxMode=vent plume*/, inten, seed, v}, {u, v}, {violetTint, height});
            }
        }
        for (int r = 0; r < rings; ++r) {
            for (int i = 0; i < segs; ++i) {
                uint32_t a = base + r * (segs + 1) + i;
                uint32_t b = a + (segs + 1);
                out.quad(a, b, b + 1, a + 1);
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Main Generation Pipeline
// ---------------------------------------------------------------------------

int main(int argc, char** argv) {
    fs::path outDir = argc > 1 ? fs::path(argv[1]) : fs::path("app/src/main/assets/abyssal");
    fs::create_directories(outDir);

    std::cout << "[1/6] Generating ultra-HD 2048x2048 detail, 2048x2048 Leviathan & 1024x1024 caustics textures...\n";
    generateDetail2048(outDir / "detail_2048.png");
    generateCaustics1024(outDir / "caustics_1024.png");
    generateLeviathan2048(outDir / "leviathan_2048.png");

    // Evaluate the canyon field on the grid described by NX, NY and NZ.
    std::cout << "[2/6] Evaluating exact 3D seabed canyon SDF (224x54x224) on one worker...\n";
    const int NX = 224, NY = 54, NZ = 224;
    const float OX = -192.0f, OY = -56.0f, OZ = -192.0f;
    const float DX = 384.0f / (NX - 1), DY = 60.0f / (NY - 1), DZ = 384.0f / (NZ - 1);
    std::vector<float> sdf((size_t)NX * NY * NZ);
    int nThreads = 1;
    {
        std::vector<std::thread> workers;
        for (int t = 0; t < nThreads; ++t) {
            workers.emplace_back([&, t]() {
                for (int z = t; z < NZ; z += nThreads) {
                    float wz = OZ + z * DZ;
                    for (int y = 0; y < NY; ++y) {
                        float wy = OY + y * DY;
                        size_t row = (size_t)NX * (y + NY * z);
                        for (int x = 0; x < NX; ++x) {
                            float d = dens({OX + x * DX, wy, wz});
                            if (x == 0 || z == 0 || x == NX - 1 || z == NZ - 1 || y == NY - 1) d = -1.0f;
                            sdf[row + x] = d;
                        }
                    }
                }
            });
        }
        for (auto& w : workers) w.join();
    }

    // Flood-fill remove detached floating islands inside rock volume (exact port of lines 1550-1567)
    {
        size_t slice = (size_t)NX * NY;
        std::vector<uint8_t> conn(sdf.size(), 0);
        std::vector<size_t> pending;
        std::vector<uint8_t> grounded(NX);
        for (int z = 0; z < NZ; ++z) {
            std::fill(grounded.begin(), grounded.end(), 1);
            for (int y = 0; y < NY; ++y) {
                size_t row = (size_t)NX * (y + NY * z);
                for (int x = 0; x < NX; ++x) {
                    size_t v = row + x;
                    if (sdf[v] <= 0.0f) grounded[x] = 0;
                    else if (grounded[x]) conn[v] = 1;
                    else pending.push_back(v);
                }
            }
        }
        const int64_t dirs[6] = {1, -1, NX, -NX, (int64_t)slice, -(int64_t)slice};
        for (bool changed = true; changed; std::reverse(pending.begin(), pending.end())) {
            changed = false;
            for (size_t b : pending) {
                if (!conn[b]) {
                    for (int64_t o : dirs) {
                        int64_t nb = (int64_t)b + o;
                        if (nb >= 0 && (size_t)nb < conn.size() && conn[(size_t)nb]) {
                            conn[b] = 1; changed = true; break;
                        }
                    }
                }
            }
        }
        for (size_t v : pending) if (!conn[v]) sdf[v] = -sdf[v];
    }

    auto sampleSdfW = [&](float x, float y, float z) {
        return sampleGrid3D(sdf, NX, NY, NZ, (x - OX) / DX, (y - OY) / DY, (z - OZ) / DZ);
    };
    auto sdfNormW = [&](float x, float y, float z) -> V3 {
        float h = 0.8f;
        return norm3({
            sampleSdfW(x - h, y, z) - sampleSdfW(x + h, y, z),
            sampleSdfW(x, y - h, z) - sampleSdfW(x, y + h, z),
            sampleSdfW(x, y, z - h) - sampleSdfW(x, y, z + h)
        });
    };
    // Exact continuous trilinear seabed height at (x, z) with binary-search refinement (<2mm precision!)
    auto groundY = [&](float x, float z) -> float {
        float lowest = -45.0f;
        const float step = 0.5f;
        float prevSdf = sampleSdfW(x, -1.0f, z);
        for (float y = -1.5f; y >= -53.5f; y -= step) {
            float curSdf = sampleSdfW(x, y, z);
            if (prevSdf <= 0.0f && curSdf > 0.0f) {
                float hi = y + step, lo = y;
                for (int it = 0; it < 8; ++it) {
                    float mid = 0.5f * (lo + hi);
                    if (sampleSdfW(x, mid, z) > 0.0f) lo = mid; else hi = mid;
                }
                lowest = 0.5f * (lo + hi);
            }
            prevSdf = curSdf;
        }
        return lowest;
    };
    // Continuous trilinear multi-floor scan (replaces coarse integer voxel snap that caused ±1.5m kelp float!)
    auto floorSegments = [&](float x, float z) {
        std::vector<std::pair<float, float>> res;
        float ceilY = 0.0f;
        const float step = 0.5f;
        float prevSdf = sampleSdfW(x, -0.5f, z);
        for (float y = -1.0f; y >= -53.5f; y -= step) {
            float curSdf = sampleSdfW(x, y, z);
            if (prevSdf <= 0.0f && curSdf > 0.0f) {
                float hi = y + step, lo = y;
                for (int it = 0; it < 6; ++it) {
                    float mid = 0.5f * (lo + hi);
                    if (sampleSdfW(x, mid, z) > 0.0f) lo = mid; else hi = mid;
                }
                float fl = 0.5f * (lo + hi);
                res.push_back({fl, std::min(ceilY, 0.0f) - fl});
            } else if (prevSdf > 0.0f && curSdf <= 0.0f) {
                ceilY = y + step * 0.5f;
            }
            prevSdf = curSdf;
        }
        return res;
    };

    // Bulletproof 5/9-tap steep-slope footprint grounding (100% eliminates hovering/floating bases!)
    struct FootprintSample {
        float yCenter = -45.0f;
        float yMin = -45.0f;
        float yMax = -45.0f;
        float yPlace = -45.0f;
        float slopeTan = 0.0f;
        V3 normal{0, 1, 0};
        bool valid = false;
    };
    auto sampleFootprint = [&](float x, float z, float footRad, float minNy, float extraBury = 0.22f) -> FootprintSample {
        FootprintSample fp;
        float yc = groundY(x, z);
        V3 nc = sdfNormW(x, yc, z);
        fp.yCenter = yc;
        fp.normal = nc;
        if (nc.y < minNy) return fp;
        float yMin = yc, yMax = yc;
        float nySum = nc.y;
        int nyCount = 1;
        const float r = std::max(footRad, 0.15f);
        static const float card[4][2] = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (const auto& d : card) {
            float px = x + d[0] * r, pz = z + d[1] * r;
            float yp = groundY(px, pz);
            yMin = std::min(yMin, yp);
            yMax = std::max(yMax, yp);
            nySum += sdfNormW(px, yp, pz).y;
            nyCount++;
        }
        if (r >= 0.50f) {
            static const float diag[4][2] = {{0.707f, 0.707f}, {-0.707f, 0.707f}, {0.707f, -0.707f}, {-0.707f, -0.707f}};
            for (const auto& d : diag) {
                float px = x + d[0] * r, pz = z + d[1] * r;
                float yp = groundY(px, pz);
                yMin = std::min(yMin, yp);
                yMax = std::max(yMax, yp);
            }
        }
        // Reject razor-thin ridge peaks or sheer cliff drop-offs where bases would perch precariously
        float maxDrop = std::max(1.35f, r * 2.15f);
        if ((yMax - yMin) > maxDrop) return fp;
        if ((nySum / nyCount) < (minNy - 0.11f)) return fp;
        float safeNy = std::max(nc.y, 0.35f);
        float slopeTan = std::sqrt(std::max(0.0f, 1.0f - safeNy * safeNy)) / safeNy;
        fp.yMin = yMin;
        fp.yMax = yMax;
        fp.slopeTan = slopeTan;
        // Compensate Surface Nets inward pull (~0.22m) + downhill slope drop across footprint
        fp.yPlace = yMin - extraBury - r * 0.26f * slopeTan;
        fp.valid = true;
        return fp;
    };

    // Save compact 128x32x128 collision SDF for Kotlin runtime collision
    {
        const int CX = 128, CY = 32, CZ = 128;
        std::vector<int8_t> cgrid((size_t)CX * CY * CZ);
        for (int z = 0; z < CZ; ++z)
            for (int y = 0; y < CY; ++y)
                for (int x = 0; x < CX; ++x) {
                    float wx = OX + (float)x / (CX - 1) * 384.0f;
                    float wy = OY + (float)y / (CY - 1) * 60.0f;
                    float wz = OZ + (float)z / (CZ - 1) * 384.0f;
                    float d = sampleSdfW(wx, wy, wz);
                    // Normalize approximately to meters in [-8, +8] -> [-127, 127]
                    cgrid[(size_t)x + CX * (y + CY * z)] = (int8_t)std::lround(clampf(d / 4.0f, -1.0f, 1.0f) * 127.0f);
                }
        std::ofstream f(outDir / "sdf_collision.bin", std::ios::binary);
        uint32_t hdr[3] = {CX, CY, CZ};
        f.write(reinterpret_cast<const char*>(hdr), 12);
        f.write(reinterpret_cast<const char*>(cgrid.data()), (std::streamsize)cgrid.size());
    }

    // Compute exact 3D Volumetric Sky-Occlusion & Cavity AO grid (128x30x128)
    const int VX = 128, VY = 30, VZ = 128;
    std::vector<float> volR((size_t)VX * VY * VZ), volG((size_t)VX * VY * VZ);
    {
        std::vector<float> o0((size_t)VX * VZ, 1.0f), yn((size_t)VX * VZ), x0((size_t)VX * VZ);
        for (int a = VY - 1; a >= 0; --a) {
            for (int g = 0; g < VZ; ++g)
                for (int d = 0; d < VX; ++d) {
                    size_t w = (size_t)d + VX * g;
                    x0[w] = (o0[d > 0 ? w - 1 : w] + 2.0f * o0[w] + o0[d < VX - 1 ? w + 1 : w]) * 0.25f;
                }
            for (int g = 0; g < VZ; ++g)
                for (int d = 0; d < VX; ++d) {
                    size_t w = (size_t)d + VX * g;
                    float P = (x0[g > 0 ? w - VX : w] + 2.0f * x0[w] + x0[g < VZ - 1 ? w + VX : w]) * 0.25f;
                    float wx = OX + (d + 0.5f) / VX * 384.0f;
                    float wy = OY + (a + 0.5f) / VY * 60.0f;
                    float wz = OZ + (g + 0.5f) / VZ * 384.0f;
                    float T = sampleSdfW(wx, wy, wz);
                    size_t D = (size_t)d + VX * (a + VY * g);
                    yn[w] = P * clampf(0.5f - T / 1.5f, 0.0f, 1.0f);
                    volR[D] = clampf(0.5f - T / 12.0f, 0.0f, 1.0f);
                    volG[D] = std::min(1.0f, P);
                }
            std::swap(o0, yn);
        }
    }
    auto sampleVol = [&](V3 p) -> V2 {
        float vx = (p.x - OX) / 384.0f * (VX - 1);
        float vy = (p.y - OY) / 60.0f * (VY - 1);
        float vz = (p.z - OZ) / 384.0f * (VZ - 1);
        return {sampleGrid3D(volR, VX, VY, VZ, vx, vy, vz), sampleGrid3D(volG, VX, VY, VZ, vx, vy, vz)};
    };

    // Generate 512x512 ground map (R=magenta meadow, G=seabed skyOcc, B=violet zone, A=sand ripples)
    {
        const int GM = 512;
        std::vector<uint8_t> gm((size_t)GM * GM * 4);
        for (int a = 0; a < GM; ++a)
            for (int p = 0; p < GM; ++p) {
                float gx = (p + 0.5f) / GM * 384.0f - 192.0f;
                float gz = (a + 0.5f) / GM * 384.0f - 192.0f;
                float gy = groundY(gx, gz);
                V2 v = sampleVol({gx, gy + 1.5f, gz});
                size_t w = ((size_t)p + GM * a) * 4;
                gm[w + 0] = (uint8_t)std::lround(clampf(en_meadow(gx, gz), 0, 1) * 255.0f);
                gm[w + 1] = (uint8_t)std::lround(clampf(v.y, 0, 1) * 255.0f);
                gm[w + 2] = (uint8_t)std::lround(clampf(l0_violet(gx, gz), 0, 1) * 255.0f);
                gm[w + 3] = (uint8_t)std::lround(clampf(ss(0.42f, 0.6f, mt_js(gx * 0.04f, 3.0f, gz * 0.04f, 3)), 0, 1) * 255.0f);
            }
        savePngRGBA(outDir / "ground_map_512.png", GM, GM, gm);
    }

    // Surface Nets terrain + split into 3x3 spatial tiles for automatic frustum culling
    std::cout << "[3/6] Meshing 3x3 seabed canyon tiles + Whale Tail + Shipwreck...\n";
    auto terrainSN = surfaceNets(sdf, NX, NY, NZ);
    std::vector<V3> tWorldPos(terrainSN.pos.size()), tWorldNorm(terrainSN.pos.size());
    std::vector<V2> tVol(terrainSN.pos.size());
    for (size_t i = 0; i < terrainSN.pos.size(); ++i) {
        V3 g = terrainSN.pos[i];
        V3 wp{OX + g.x * DX, OY + g.y * DY, OZ + g.z * DZ};
        V3 wn = sdfNormW(wp.x, wp.y, wp.z);
        tWorldPos[i] = wp;
        tWorldNorm[i] = wn;
        V2 v1 = sampleVol(wp + wn * 1.5f);
        V2 v2 = sampleVol(wp + wn * 4.5f);
        float ao = clampf((v1.x - 0.5f) * 8.0f, 0.0f, 1.0f) * 0.55f + clampf((v2.x - 0.5f) * 2.7f, 0.0f, 1.0f) * 0.45f;
        tVol[i] = {ao, v1.y};
    }

    std::array<MeshOut, 9> tiles;
    std::array<std::unordered_map<uint32_t, uint32_t>, 9> remap;
    for (size_t i = 0; i + 2 < terrainSN.idx.size(); i += 3) {
        uint32_t i0 = terrainSN.idx[i], i1 = terrainSN.idx[i + 1], i2 = terrainSN.idx[i + 2];
        V3 c = (tWorldPos[i0] + tWorldPos[i1] + tWorldPos[i2]) * (1.0f / 3.0f);
        int tx = clampf((int)std::floor((c.x + 192.0f) / 128.0f), 0, 2);
        int tz = clampf((int)std::floor((c.z + 192.0f) / 128.0f), 0, 2);
        int tid = tz * 3 + tx;
        auto addV = [&](uint32_t gi) {
            auto it = remap[tid].find(gi);
            if (it != remap[tid].end()) return it->second;
            uint32_t ni = tiles[tid].addVert(tWorldPos[gi], tWorldNorm[gi], {0.0f, 0.5f, tVol[gi].x, tVol[gi].y}, {1.0f, 0.0f});
            remap[tid][gi] = ni;
            return ni;
        };
        tiles[tid].tri(addV(i0), addV(i1), addV(i2));
    }
    uint32_t totalTerrainVerts = 0;
    for (int t = 0; t < 9; ++t) {
        std::ofstream tileFile(outDir / ("terrain_" + std::to_string(t) + ".bin"), std::ios::binary);
        tiles[t].writeLevels(tileFile, 0.2f, 4.0f, true);
        totalTerrainVerts += tiles[t].vertCount();
    }

    // Whale tail, shipwreck, manta ray, and Abyssal Leviathan (+ ethereal spirit aura)
    auto tailMesh = makeWhaleTail(), shipMesh = makeShipwreck();
    tailMesh.save(outDir / "whale_tail.bin");
    shipMesh.save(outDir / "shipwreck.bin");
    makeManta().save(outDir / "manta.bin");
    MeshOut leviathanMesh = makeLeviathan();
    MeshOut leviathanAura = makeLeviathanAura();
    leviathanMesh.save(outDir / "leviathan.bin", 3.0f);
    leviathanAura.save(outDir / "leviathan_aura.bin", 4.5f);

    WhalePatrol patrol;
    // Offline SDF & shipwreck clearance audit for LeviathanOrbit (exact 6-waypoint closed Catmull-Rom matching LeviathanOrbit.kt 1:1!)
    {
        static const V3 WP[6] = {
            {-2.0f, -15.5f, -10.0f}, // 0: Directly above VP1 Whale Tail Sanctuary!
            { 8.0f, -13.5f,  28.0f}, // 1: Sweeping south toward Shipwreck Canyon & Violet Grotto
            {50.0f,  -9.5f,  22.0f}, // 2: Gliding majestically above VP2 Shipwreck Canyon!
            {70.0f,  -8.2f, -20.0f}, // 3: Sweeping high past Shipwreck bow over East Basin
            {26.0f,  -7.5f, -78.0f}, // 4: Soaring high in sunbeams into North Clearing
            {-2.0f, -14.0f, -74.0f}, // 5: Diving gently over VP5 Floating Stones Grove!
        };
        auto evalLeviathan = [&](float u) -> V3 {
            float s = fractf(u) * 6.0f;
            int i1 = (int)std::floor(s) % 6;
            float t = s - std::floor(s);
            V3 p0 = WP[(i1 + 5) % 6], p1 = WP[i1], p2 = WP[(i1 + 1) % 6], p3 = WP[(i1 + 2) % 6];
            float t2 = t * t, t3 = t2 * t;
            auto cr = [&](float a, float b, float c, float d) {
                return 0.5f * ((2.0f * b) + (-a + c) * t + (2.0f * a - 5.0f * b + 4.0f * c - d) * t2 + (-a + 3.0f * b - 3.0f * c + d) * t3);
            };
            return {cr(p0.x, p1.x, p2.x, p3.x), cr(p0.y, p1.y, p2.y, p3.y), cr(p0.z, p1.z, p2.z, p3.z)};
        };
        // Unexcited LeviathanOrbit, sampled every 0.1 s over the 92 s loop.
        for (size_t i = 0; i < patrol.size(); ++i) {
            float t = i * .1f;
            patrol[i] = evalLeviathan(t / 92.f + .965f);
            patrol[i].y += .45f * std::sin(.42f * t);
        }
        float maxSdf = -1e9f;
        V3 worstP{0, 0, 0};
        float minShipDist = 1e9f;
        const V3 shipPos{59.5f, -23.0f, 6.0f};
        for (int i = 0; i < 360; ++i) {
            V3 p = evalLeviathan((float)i / 360.0f);
            for (float dy : {-2.4f, 0.0f, 2.4f}) {
                for (float dx : {-4.8f, 0.0f, 4.8f}) {
                    float s = sampleSdfW(p.x + dx, p.y + dy, p.z);
                    if (s > maxSdf) { maxSdf = s; worstP = {p.x + dx, p.y + dy, p.z}; }
                }
            }
            minShipDist = std::min(minShipDist, len3(p - shipPos));
        }
        std::cout << "  Leviathan mesh: " << leviathanMesh.vertCount() << " verts (" << leviathanMesh.indices.size() / 3
                  << " tris), aura: " << leviathanAura.vertCount() << " verts | Orbit maxSdf=" << maxSdf
                  << " at (" << worstP.x << "," << worstP.y << "," << worstP.z
                  << "), minShipwreckDist=" << minShipDist << "m\n";
    }

    // Exact ground heights for Viewpoints 1-6 and Whale Tail -> save world_meta.bin
    float vpY[6];
    for (int i = 0; i < 6; ++i) vpY[i] = YT_VP[i][1] + groundY(YT_VP[i][0], YT_VP[i][2]);
    float whaleGroundY = groundY(-5.0f, -4.0f) - 0.6f;
    {
        std::ofstream mf(outDir / "world_meta.bin", std::ios::binary);
        mf.write(reinterpret_cast<const char*>(vpY), sizeof(vpY));
        mf.write(reinterpret_cast<const char*>(&whaleGroundY), sizeof(float));
    }
    std::cout << "  Terrain verts: " << totalTerrainVerts << " | Whale ground Y: " << whaleGroundY << "\n";
    for (int i = 0; i < 6; ++i)
        std::cout << "  VP" << (i + 1) << ": (" << YT_VP[i][0] << ", " << vpY[i] << ", " << YT_VP[i][2] << ") -> ("
                  << YT_VP[i][3] << ", " << YT_VP[i][4] << ", " << YT_VP[i][5] << ")\n";

    // Helper for viewpoint-relative placement (v(vpIdx, fwd, right))
    auto vpOffset = [&](int vpIdx, float fwd, float right) -> V2 {
        float dx = YT_VP[vpIdx][3] - YT_VP[vpIdx][0], dz = YT_VP[vpIdx][5] - YT_VP[vpIdx][2];
        float l = len2(dx, dz); dx /= l; dz /= l;
        return {YT_VP[vpIdx][0] + dx * fwd - dz * right, YT_VP[vpIdx][2] + dz * fwd + dx * right};
    };
    auto nearVP = [&](float x, float z, float r = 3.2f) {
        for (int i = 0; i < 6; ++i) if (len2(x - YT_VP[i][0], z - YT_VP[i][2]) < r) return true;
        return false;
    };

    // -----------------------------------------------------------------------
    // [4/6] Sinuous Giant Kelp, Seagrass, Lace Sea Fans, Anemones, Sponges, Corals, Micro-Ecology & Hydrothermal Vents
    // -----------------------------------------------------------------------
    std::cout << "[4/6] Growing high-subdivision kelp cathedrals, sculpted corals/sponges, micro-ecology & hydrothermal vents...\n";

    // Keep each stipe and all its leaves in one cell, including the tips
    // which cross its boundary. Both representations use the same random
    // draws. The distant mesh reuses sampled edges of the original blades.
    struct KelpPair {
        MeshOut full, far;
        KelpPair() { full.flags = far.flags = 1; }
        void copyStipe(uint32_t vertex, size_t index) {
            uint32_t base = far.vertCount();
            far.verts.insert(far.verts.end(),full.verts.begin()+vertex*full.strideFloats(),full.verts.end());
            for (; index < full.indices.size(); ++index)
                far.indices.push_back(base + (full.indices[index]-vertex));
        }
        void copyBlade(bool wide) {
            const int stride = full.strideFloats();
            const int cols = wide ? 3 : 2;
            const int rows = wide ? 9 : 5;
            auto root = full.verts.end()-rows*cols*stride;
            for (int row = 0; row < rows; row += 2) {
                uint32_t dst = far.vertCount();
                for (int col : {0,cols-1}) {
                    auto src = root+(row*cols+col)*stride;
                    far.verts.insert(far.verts.end(),src,src+stride);
                }
                if (row) far.quad(dst-2,dst-1,dst+1,dst);
            }
        }
    };
    std::map<std::pair<int,int>,KelpPair> towers;
    MeshOut kelpExtra; kelpExtra.flags = 1;
    MeshOut seagrassAnem; seagrassAnem.flags = 1;
    MeshOut glints; glints.flags = 1;
    MeshOut reefMicroCore; reefMicroCore.flags = 0;
    MeshOut reefMicroExtra; reefMicroExtra.flags = 0;

    Rng rng;
    std::set<int64_t> kelpUsed;

    auto addGlint = [&](V3 p, float hAbove, float seed, float hue, float sz) {
        uint32_t b = glints.vertCount();
        for (int c = 0; c < 4; ++c) {
            float qx = (c & 1) ? 1.0f : -1.0f;
            float qy = (c >> 1) ? 1.0f : -1.0f;
            glints.addVert(p, {0, 1, 0}, {0.6f /*fxMode=glint*/, seed, hue, hAbove}, {qx, qy}, {sz, 0.0f});
        }
        glints.quad(b, b + 1, b + 3, b + 2);
    };

    auto growKelpTower = [&](float x, float y, float z, float height, int species, float density, bool hero) {
        auto& pair = towers[{int(std::floor(x/36.f+.5f)),int(std::floor(z/36.f+.5f))}];
        MeshOut& kelpCore = pair.full;
        int vines = 2 + (rng.next() < 0.55f ? 1 : 0);
        float baseAng = rng.next() * TAU;
        float twist = rng.range(0.10f, 0.26f);
        float rad = rng.range(0.20f, 0.46f);
        float leafScale = rng.range(0.85f, 1.25f);
        float leanAng = rng.next() * TAU;
        float leanAmt = rng.range(0.0f, 0.10f);
        auto spinePt = [&](int vIdx, float pe) -> V3 {
            float se = baseAng + vIdx * TAU / vines + pe * twist;
            float at = rad * (1.0f - 0.6f * std::max(pe, 0.0f) / height);
            float kt = leanAmt * std::max(pe, 0.0f) * std::max(pe, 0.0f) / height;
            return {x + std::cos(se) * at + std::cos(leanAng) * kt, y + pe, z + std::sin(se) * at + std::sin(leanAng) * kt};
        };
        V2 volMid = sampleVol({x, y + height * 0.5f, z});
        // Continuous 5-sided tubular kelp vine stipes anchored deep underground (-0.55m)
        int stipeSteps = std::max(8, (int)(height / 2.4f));
        for (int vIdx = 0; vIdx < vines; ++vIdx) {
            std::vector<V3> sPts;
            std::vector<float> hVals;
            sPts.reserve(stipeSteps + 1);
            hVals.reserve(stipeSteps + 1);
            for (int st = 0; st <= stipeSteps; ++st) {
                float pe = lerpf(-0.55f, height, (float)st / stipeSteps);
                sPts.push_back(spinePt(vIdx, pe));
                hVals.push_back(std::max(0.0f, pe));
            }
            auto first = kelpCore.vertCount();
            auto start = kelpCore.indices.size();
            addTubularStipe(kelpCore, sPts, hVals, hero ? 0.088f : 0.072f, rng.next(), rng.next(), volMid.y);
            pair.copyStipe(first,start);
        }
        // High-subdivision sinuous fronds: hero gets 6-row 3-wide V-midrib fronds; scatter gets smooth 4-row linear fronds!
        int nFronds = (int)(height * (hero ? 4.0f : 2.1f) * density);
        for (int f = 0; f < nFronds; ++f) {
            float peNorm = std::pow(rng.next(), 0.9f);
            float pe = peNorm * height;
            V3 sp = spinePt((int)(rng.next() * vines), pe);
            float kt = ((0.78f + 0.92f * rng.next() * rng.next()) * (1.0f - 0.42f * peNorm * peNorm) * leafScale + 0.36f)
                     * (species == 1 ? 1.25f : 1.15f);
            float tilt = lerpf(rng.range(0.4f, 1.0f), rng.range(0.15f, 0.45f), peNorm);
            int ty = species == 1 ? (rng.next() < 0.8f ? 3 : 4) : (species == 2 && rng.next() < 0.5f ? 4 : 0);
            float w = kt * (species == 1 ? rng.range(0.14f, 0.21f) : rng.range(0.20f, 0.28f)) + 0.055f;
            bool isExtra = (!hero && (f % 3 == 0)) || (hero && (f % 5 == 0));
            MeshOut& dst = isExtra ? kelpExtra : kelpCore;
            bool useWide3 = hero && !isExtra;
            addBlade(dst, sp, kt, rng.next() * TAU, tilt, w, pe, ty, rng.next(), rng.next(),
                     rng.range(0.42f, 0.96f), volMid.y, useWide3 ? 9 : 5, useWide3);
            if (!isExtra) pair.copyBlade(useWide3);
        }
        // Bioluminescent glints around kelp
        int nGlints = (int)(height * (hero ? 2.4f : 0.9f));
        for (int g = 0; g < nGlints; ++g) {
            float pe = rng.next() * height;
            float se = rng.next() * TAU;
            float at = rng.range(0.20f, 0.95f) * (1.0f - 0.4f * pe / height);
            float kt = leanAmt * pe * pe / height;
            addGlint({x + std::cos(se) * at + std::cos(leanAng) * kt, y + pe, z + std::sin(se) * at + std::sin(leanAng) * kt},
                     pe, rng.next(), species == 1 ? rng.next() : rng.next() * 0.65f, rng.range(0.035f, 0.085f));
        }
    };

    auto tryPlaceKelp = [&](float x, float z, int species, bool hero, float density = 1.0f) {
        int64_t key = (int64_t)std::floor(x / 2.5f) * 4096 + (int64_t)std::floor(z / 2.5f);
        if (kelpUsed.count(key)) return;
        auto segs = floorSegments(x, z);
        std::vector<std::pair<float, float>> valid;
        for (auto& s : segs) if (s.second > 9.0f) valid.push_back(s);
        if (valid.empty()) return;
        auto pick = valid[(size_t)(rng.next() * valid.size())];
        V3 n = sdfNormW(x, pick.first, z);
        if (n.y < 0.56f) return;
        if (!hero && nearVP(x, z, 5.5f)) return;
        kelpUsed.insert(key);
        float slopeTan = std::sqrt(std::max(0.0f, 1.0f - n.y * n.y)) / std::max(n.y, 0.35f);
        float baseY = pick.first - 0.75f - 0.45f * slopeTan;
        float h = std::min(pick.second - rng.range(0.8f, 3.8f), hero ? rng.range(30.0f, 42.0f) : rng.range(16.0f, 38.0f));
        growKelpTower(x, baseY, z, h, species, density, hero);
    };

    // Exact 48 Hero Kelp Towers from line 451 of Abyssal Garden!
    rng.seed(1);
    struct HeroK { V2 xz; int sp; float d; };
    std::vector<HeroK> heroes = {
        {vpOffset(0,11,-8.5f),0,1},{vpOffset(0,16,-10.5f),0,1},{vpOffset(0,21,-9),0,1},
        {vpOffset(0,9,7),0,1},{vpOffset(0,14,9.5f),0,1},{vpOffset(0,19,8),0,1},{vpOffset(0,26,6),0,1},
        {vpOffset(5,6.5f,5.2f),1,1.1f},{vpOffset(5,12,7),1,1.1f},{vpOffset(5,15,-8),0,1},{vpOffset(5,22,-5),1,1.1f},
        {vpOffset(3,12,-5.5f),0,1},{vpOffset(3,16,5.5f),0,1},{vpOffset(3,20,-4.5f),0,1},{vpOffset(3,25,6),0,1},
        {vpOffset(3,13,8),0,1},{vpOffset(3,30,-7),0,1},
        {{24,62},1,1},{{-6,96},1,1},{{20,96},2,1},{{-10,70},0,1},{{16,52},1,1},
        {vpOffset(4,15,-9),0,1.2f},{vpOffset(4,19,-13),0,1.2f},{vpOffset(4,23,-8.5f),0,1.2f},{vpOffset(4,25,-15),0,1.2f},
        {vpOffset(4,25,0.5f),2,1.2f},{vpOffset(4,27,-3),2,1.2f},{vpOffset(4,28,3.5f),2,1.2f},{vpOffset(4,31,0),0,1.3f},
        {vpOffset(4,33,-5),0,1.3f},{vpOffset(4,33,5),0,1.3f},{vpOffset(4,21,9),0,1.2f},{vpOffset(4,27,11),0,1.2f},
        {vpOffset(2,6.5f,-5.5f),0,1.4f},{vpOffset(2,9.5f,-8),0,1.3f},{vpOffset(2,8,6),0,1.4f},{vpOffset(2,12,3.6f),0,1.3f},
        {vpOffset(2,17,-2.5f),0,1.2f},{vpOffset(2,21,4),0,1.2f},{vpOffset(2,12,-4.5f),2,1.2f},{vpOffset(2,27,-9),0,1.2f},
        {vpOffset(2,30,8.5f),0,1.2f},{vpOffset(2,37,-3),0,1.1f},{vpOffset(2,13.5f,6.5f),0,1.3f},{vpOffset(2,14.5f,-7),0,1.3f},
        {vpOffset(2,6.5f,6.5f),0,1.3f},{vpOffset(2,9,-8),2,1.3f}
    };
    for (const auto& hk : heroes) tryPlaceKelp(hk.xz.x, hk.xz.y, hk.sp, true, hk.d);

    // Forest scatter kelp towers (using exact re/X masks)
    static const float RE_GROVES[][4] = {
        {-32,-5,13,0.85f},{0,-86,46,1},{72,-26,27,0.9f},{-60,-4,11,0.8f},{0,-36,12,0.55f},
        {-17,-8,6,0.8f},{15,-8,6,0.8f},{-4,120,20,0.4f},{-45,-63,15,0.9f},{62,-26,12,0.9f},
        {-100,70,30,0.8f},{100,60,30,0.8f},{-95,-90,32,0.8f},{105,-85,30,0.7f}
    };
    static const float X_EXCLUSION[][3] = {
        {-5,-106.5f,8},{4.6f,-109.4f,10},{14.2f,-112.3f,12},{-26,-100,6},{-20.5f,-101.7f,4.5f},
        {-14.8f,-104.5f,6},{-7.5f,-107.8f,7},{4,112,11},{2,4,15},{42,22,12},{6,78,19},{-58,-16,8},{9,-66,9},{8,-76,8}
    };
    auto kelpProb = [&](float x, float z) {
        for (const auto& ex : X_EXCLUSION) if (len2(x - ex[0], z - ex[1]) < ex[2]) return 0.0f;
        float g = ss(0.52f, 0.64f, mt_js(x * 0.022f, 4.0f, z * 0.022f, 3)) * 0.5f;
        for (const auto& rv : RE_GROVES) g = std::max(g, rv[3] * ss(rv[2], rv[2] * 0.75f, len2(x - rv[0], z - rv[1])));
        return g;
    };
    rng.seed(2);
    int scatterPlaced = 0;
    for (int a = 0; a < 1800 && scatterPlaced < 145; ++a) {
        float ang = rng.next() * TAU, rad = std::sqrt(rng.next()) * 155.0f;
        float x = std::cos(ang) * rad, z = std::sin(ang) * rad;
        if (rng.next() < kelpProb(x, z)) {
            int before = (int)kelpUsed.size();
            tryPlaceKelp(x, z, l0_violet(x, z) > 0.5f && rng.next() < 0.55f ? 1 : (rng.next() < 0.06f ? 2 : 0), false, 0.85f);
            if ((int)kelpUsed.size() > before) scatterPlaced++;
        }
    }

    // Shipwreck-clinging glowing bioluminescent kelp fronds (AbyssalFlora ty = 10, exact Viewpoints.kt transform!)
    {
        rng.seed(228);
        const V3 shipPos{59.5f, -23.0f, 6.0f};
        V4 shipRot = qMul(qMul(qAxis({0, 1, 0}, -PI * 0.5f), qAxis({0, 0, 1}, -0.1f)), qAxis({1, 0, 0}, 0.32f));
        const V3 wreckAnchors[] = {
            {-14.5f, 3.6f, 2.8f}, {-13.2f, 2.2f, -2.7f}, {-9.0f, -2.5f, 4.2f}, {-4.2f, -4.8f, 3.8f},
            {-2.5f, -5.4f, 4.1f}, {5.2f, -4.6f, 3.9f}, {9.8f, -3.2f, 3.2f}, {14.2f, 0.8f, 1.9f},
            {19.5f, 3.4f, 0.2f}, {7.5f, 9.2f, 4.2f}, {7.5f, 9.4f, -4.1f}, {-4.5f, 7.6f, 1.8f},
            {-10.5f, -3.0f, -3.5f}, {3.2f, -5.2f, -3.8f}, {11.0f, -2.4f, -3.0f}
        };
        for (const auto& loc : wreckAnchors) {
            V3 wp = shipPos + qRot(shipRot, loc);
            for (int f = 0; f < 3; ++f) {
                V3 jit{rng.range(-0.45f, 0.45f), rng.range(-0.35f, 0.35f), rng.range(-0.45f, 0.45f)};
                addBlade(seagrassAnem, wp + jit, rng.range(2.2f, 4.8f), rng.next() * TAU, rng.range(2.15f, 2.85f),
                         rng.range(0.24f, 0.42f), 5.0f, 10, rng.next(), rng.next(), rng.range(0.45f, 0.85f), 0.90f, 6, true);
            }
            addGlint(wp + V3{0, -1.2f, 0}, 4.0f, rng.next(), 0.72f, rng.range(0.045f, 0.085f));
        }
    }

    // Glowing magenta & turquoise seagrass meadows (per-blade groundY sampling -> zero slope hover!)
    rng.seed(4);
    for (const auto& patch : IS_MEADOWS) {
        int count = std::min(520, (int)(patch[2] * patch[2] * 2.0f));
        for (int p = 0; p < count; ++p) {
            float ang = rng.next() * TAU, rad = std::sqrt(rng.next()) * patch[2];
            float wx = patch[0] + std::cos(ang) * rad, wz = patch[1] + std::sin(ang) * rad;
            if (rng.next() > en_meadow(wx, wz) + 0.18f || nearVP(wx, wz, 1.4f)) continue;
            float wy = groundY(wx, wz);
            if (sdfNormW(wx, wy, wz).y < 0.65f) continue;
            float skyO = sampleVol({wx, wy + 0.8f, wz}).y;
            int tufts = 2 + (int)(rng.next() * 2);
            float baseA = rng.next() * TAU;
            for (int h = 0; h < tufts; ++h) {
                addBlade(seagrassAnem, {wx, wy - 0.10f, wz}, rng.range(0.24f, 0.56f), baseA + h * TAU / tufts + rng.range(-0.4f, 0.4f),
                         rng.range(0.15f, 0.85f), rng.range(0.055f, 0.11f), 0.0f, 5, rng.next(), rng.next(), rng.range(0.35f, 0.75f), skyO, 4);
            }
            if (rng.next() < 0.32f) {
                float ox = wx + rng.range(-0.22f, 0.22f), oz = wz + rng.range(-0.22f, 0.22f);
                float oy = groundY(ox, oz);
                addBlade(seagrassAnem, {ox, oy - 0.10f, oz},
                         rng.range(0.35f, 0.85f), rng.next() * TAU, rng.range(0.08f, 0.65f), rng.range(0.055f, 0.10f),
                         0.0f, 7, rng.next(), rng.next(), rng.range(0.35f, 0.80f), skyO, 4);
            }
            if (rng.next() < 0.22f) addGlint({wx, wy + rng.range(0.15f, 0.5f), wz}, 0.0f, rng.next(), 0.82f + rng.next() * 0.18f, rng.range(0.025f, 0.05f));
        }
    }

    // Bioluminescent Sea Anemones with sculpted fleshy basal pedal disc (zero slope float!)
    RawGeo anemBaseGeo = makeAnemoneBase();
    auto anemBaseNorm = anemBaseGeo.computeNormals();
    auto placeAnemone = [&](float x, float z, float scale, float hueSeed) {
        auto fp = sampleFootprint(x, z, 0.28f * scale, 0.60f, 0.14f);
        if (!fp.valid) return;
        float skyO = sampleVol({x, fp.yCenter + 0.6f, z}).y;
        V3 up = norm3({fp.normal.x * 0.5f, fp.normal.y + 1.0f, fp.normal.z * 0.5f});
        appendGeo(reefMicroCore, anemBaseGeo, anemBaseNorm, {x, fp.yPlace + 0.05f, z},
                  qFromUp(up), scale, 11.0f / 12.0f, hueSeed, skyO);
        const int tentacles = 28;
        for (int t = 0; t < tentacles; ++t) {
            float ring = (t < 10) ? 0.30f : 0.78f;
            float ang = (float)t / (t < 10 ? 10.0f : 18.0f) * TAU + rng.range(-0.18f, 0.18f);
            float tilt = (t < 10) ? rng.range(0.16f, 0.48f) : rng.range(0.55f, 1.08f);
            float len = scale * rng.range(0.58f, 1.12f) * (t < 10 ? 1.12f : 0.92f);
            float w = scale * rng.range(0.062f, 0.100f);
            float bx = x + std::cos(ang) * scale * 0.15f * ring;
            float bz = z + std::sin(ang) * scale * 0.15f * ring;
            V3 bp{bx, fp.yPlace + 0.12f * scale, bz};
            addBlade(seagrassAnem, bp, len, ang, tilt, w, 0.22f, 8, hueSeed, rng.next(), rng.range(0.55f, 0.95f), skyO, 6);
        }
    };
    rng.seed(99);
    std::vector<std::array<float, 4>> heroAnemones;
    auto pushVpAnem = [&](int vp, float fwd, float right, float sc, float hue) {
        V2 p = vpOffset(vp, fwd, right);
        heroAnemones.push_back({p.x, p.y, sc, hue});
    };
    pushVpAnem(0, 4.2f, -2.2f, 0.95f, 0.15f); pushVpAnem(0, 5.5f, 2.4f, 1.10f, 0.78f); pushVpAnem(0, 7.2f, -3.5f, 0.85f, 0.45f);
    pushVpAnem(1, 5.8f, -3.2f, 1.05f, 0.82f); pushVpAnem(1, 7.5f, -4.4f, 0.90f, 0.25f);
    pushVpAnem(3, 4.5f, 2.5f, 1.15f, 0.12f);  pushVpAnem(3, 6.2f, -2.4f, 1.00f, 0.75f); pushVpAnem(3, 8.0f, 1.8f, 0.95f, 0.50f);
    pushVpAnem(4, 4.5f, -1.8f, 0.95f, 0.88f); pushVpAnem(4, 6.0f, 2.2f, 1.05f, 0.20f);
    pushVpAnem(5, 4.0f, -2.0f, 1.20f, 0.85f); pushVpAnem(5, 5.2f, 2.1f, 1.15f, 0.30f); pushVpAnem(5, 7.8f, -1.4f, 1.10f, 0.65f);
    heroAnemones.push_back({-55.6f, -10.0f, 1.15f, 0.12f});
    heroAnemones.push_back({-57.4f, -9.2f, 1.25f, 0.52f});
    heroAnemones.push_back({-54.8f, -8.4f, 1.05f, 0.82f});
    heroAnemones.push_back({-56.8f, -7.4f, 1.10f, 0.22f});
    heroAnemones.push_back({-58.2f, -10.8f, 0.95f, 0.62f});
    for (int i = 0; i < 45; ++i) {
        int vp = i % 6;
        V2 p = vpOffset(vp, rng.range(5.0f, 22.0f), rng.range(-12.0f, 12.0f));
        heroAnemones.push_back({p.x, p.y, rng.range(0.55f, 1.05f), rng.next()});
    }
    for (const auto& a : heroAnemones) placeAnemone(a[0], a[1], a[2], a[3]);

    // Delicate Gorgonian Lace Sea Fans (AbyssalFlora ty = 9) framing every Viewpoint & Close-Up Reef!
    rng.seed(142);
    for (int vp = 0; vp < 6; ++vp) {
        int fansPerVp = (vp == 0 || vp == 3 || vp == 5) ? 14 : 9;
        for (int k = 0; k < fansPerVp; ++k) {
            V2 p = vpOffset(vp, rng.range(3.2f, 15.0f), rng.range(-8.5f, 8.5f));
            if (nearVP(p.x, p.y, 2.2f)) continue;
            auto fp = sampleFootprint(p.x, p.y, 0.28f, 0.58f, 0.15f);
            if (!fp.valid) continue;
            float sc = rng.range(0.75f, 1.55f);
            float skyO = sampleVol({p.x, fp.yCenter + 0.7f, p.y}).y;
            // Keep the low swim channel under the sanctuary bells clear.
            // Shorten rooted fans without moving their bases or reseeding the meadow.
            if (vp == 0) sc *= lerpf(.38f,1.f,ss(.95f,1.9f,len2(p.x-9.1f,p.y-3.1f)));
            addLaceSeaFan(seagrassAnem, {p.x, fp.yPlace, p.y}, sc, rng.next() * TAU, rng.next(), skyO, rng);
        }
    }
    const float closeFans[][4] = {
        {-54.2f, -10.8f, 1.35f, 0.18f}, {-57.8f, -11.4f, 1.45f, 0.76f},
        {-55.3f, -7.6f,  1.25f, 0.48f}, {-58.6f, -8.2f,  1.50f, 0.88f}
    };
    for (const auto& cf : closeFans) {
        auto fp = sampleFootprint(cf[0], cf[1], 0.30f, 0.56f, 0.15f);
        if (fp.valid) addLaceSeaFan(seagrassAnem, {cf[0], fp.yPlace, cf[1]}, cf[2], rng.next() * TAU, cf[3], sampleVol({cf[0], fp.yCenter + 0.7f, cf[1]}).y, rng);
    }

    // Lush turquoise & violet understory seagrass bushes on seabed near viewpoints (smooth 4-row blades)
    for (int vp = 0; vp < 6; ++vp) {
        for (int k = 0; k < 130; ++k) {
            V2 p = vpOffset(vp, rng.range(2.6f, 22.0f), rng.range(-11.0f, 11.0f));
            float wy = groundY(p.x, p.y);
            if (sdfNormW(p.x, wy, p.y).y < 0.66f) continue;
            float skyO = sampleVol({p.x, wy + 0.6f, p.y}).y;
            int ty = (vp == 5 || rng.next() < 0.55f) ? 5 : (rng.next() < 0.6f ? 7 : 2);
            float len = ty == 2 ? rng.range(0.9f, 2.1f) : rng.range(0.24f, 0.62f);
            float wid = ty == 2 ? rng.range(0.14f, 0.24f) : rng.range(0.055f, 0.11f);
            addBlade(seagrassAnem, {p.x, wy - 0.10f, p.y}, len, rng.next() * TAU, rng.range(0.15f, 0.85f), wid,
                     0.0f, ty, rng.next(), rng.next(), rng.range(0.35f, 0.80f), skyO, 4);
        }
    }

    uint32_t kelpVerts=0, kelpTris=0;
    {
        std::ofstream file(outDir / "kelp_core.bin",std::ios::binary);
        for (auto& [key,pair] : towers) {
            kelpVerts += pair.full.vertCount();
            kelpTris += pair.full.indices.size()/3;
            pair.full.write(file,5.f);
            if (pair.far.indices.size()*5 < pair.full.indices.size()*4)
                pair.far.write(file,5.f,true);
        }
    }
    kelpExtra.cells(outDir / "kelp_extra.bin", 5.0f, 72);
    seagrassAnem.cells(outDir / "seagrass_anemones.bin", 1.5f, 72);
    glints.cells(outDir / "glints.bin", 5.5f, 64);

    // Sculpted 22-segment Organic Barrel Sponges (smooth rounded fleshy lip + buried root down to -0.32!)
    RawGeo spongeVar[3] = {
        makeSponge({
            {0.30f,-0.32f,0.22f},{0.36f,-0.08f,0.45f},{0.44f,0.10f,0.68f},{0.54f,0.34f,0.86f},
            {0.61f,0.62f,0.96f},{0.59f,0.86f,1.00f},{0.53f,1.02f,1.00f},{0.46f,1.11f,1.00f},
            {0.39f,1.12f,0.94f},{0.33f,1.04f,0.68f},{0.29f,0.86f,0.32f},{0.25f,0.58f,0.14f},
            {0.14f,0.38f,0.07f},{0.00f,0.30f,0.04f}
        }, 22, 0.26f, 9),
        makeSponge({
            {0.18f,-0.32f,0.22f},{0.22f,-0.08f,0.45f},{0.26f,0.25f,0.70f},{0.32f,0.65f,0.88f},
            {0.39f,1.05f,0.98f},{0.42f,1.30f,1.00f},{0.40f,1.44f,1.00f},{0.35f,1.50f,0.96f},
            {0.29f,1.45f,0.72f},{0.25f,1.28f,0.34f},{0.20f,0.92f,0.14f},{0.12f,0.62f,0.07f},
            {0.00f,0.48f,0.04f}
        }, 22, 0.28f, 8),
        makeSponge({
            {0.42f,-0.30f,0.25f},{0.52f,-0.06f,0.52f},{0.66f,0.12f,0.82f},{0.75f,0.28f,0.96f},
            {0.73f,0.42f,1.00f},{0.66f,0.52f,1.00f},{0.57f,0.53f,0.92f},{0.49f,0.46f,0.58f},
            {0.43f,0.32f,0.24f},{0.32f,0.18f,0.10f},{0.00f,0.12f,0.05f}
        }, 22, 0.22f, 10)
    };
    std::vector<V3> spongeNorm[3] = {spongeVar[0].computeNormals(), spongeVar[1].computeNormals(), spongeVar[2].computeNormals()};

    RawGeo coralHeroVar[3] = {makeBranchCoral(0, 3, 7), makeBranchCoral(1, 3, 7), makeTubeCoral()};
    std::vector<V3> coralHeroNorm[3] = {coralHeroVar[0].computeNormals(), coralHeroVar[1].computeNormals(), coralHeroVar[2].computeNormals()};
    RawGeo coralExtraVar[3] = {makeBranchCoral(0, 2, 5), makeBranchCoral(1, 2, 5), makeTubeCoral()};
    std::vector<V3> coralExtraNorm[3] = {coralExtraVar[0].computeNormals(), coralExtraVar[1].computeNormals(), coralExtraVar[2].computeNormals()};

    RawGeo rockVar[4] = {makeRock(1, 2, true), makeRock(7, 2, true), makeRock(13, 1, false), makeRock(22, 1, false)};
    std::vector<V3> rockNorm[4] = {rockVar[0].computeNormals(), rockVar[1].computeNormals(), rockVar[2].computeNormals(), rockVar[3].computeNormals()};

    RawGeo mushVar[2] = {makeGlowMushrooms(1), makeGlowMushrooms(2)};
    std::vector<V3> mushNorm[2] = {mushVar[0].computeNormals(), mushVar[1].computeNormals()};
    RawGeo wormVar[3][2];
    std::vector<V3> wormNorm[3][2];
    for (int detail = 0; detail < 3; ++detail) {
        for (int variant = 0; variant < 2; ++variant) {
            wormVar[detail][variant] = makeTubeWorms(1 + variant, detail);
            wormNorm[detail][variant] = wormVar[detail][variant].computeNormals();
        }
    }
    RawGeo clamVar[2] = {makePearlClam(1), makePearlClam(2)};
    std::vector<V3> clamNorm[2] = {clamVar[0].computeNormals(), clamVar[1].computeNormals()};

    MeshOut spongesOut, coralsCore, coralsExtra, rocksStatic, rocksFloating;

    // Exact Hero Barrel Sponges framing VP4 & around Whale Tail (100% 5-tap steep-slope grounded!)
    rng.seed(12);
    const float vp4Sponges[][4] = {
        {7, 3.2f, 1.35f, 0}, {8.4f, 4.6f, 1.05f, 2}, {9.6f, 2.6f, 1.55f, 0}, {11, 5.0f, 1.15f, 1},
        {8, -3.6f, 1.25f, 0}, {12.5f, 2.0f, 1.25f, 2}, {9, 3.9f, 0.85f, 0}
    };
    for (const auto& s : vp4Sponges) {
        V2 p = vpOffset(3, s[0], s[1]);
        auto fp = sampleFootprint(p.x, p.y, 0.56f * s[2], 0.62f, 0.24f);
        if (!fp.valid) continue;
        V3 tilt = norm3({(YT_VP[3][0] - p.x) * 0.05f + fp.normal.x * 0.35f, 1.0f, (YT_VP[3][2] - p.y) * 0.05f + fp.normal.z * 0.35f});
        int vi = (int)s[3];
        appendGeo(spongesOut, spongeVar[vi], spongeNorm[vi], {p.x, fp.yPlace, p.y},
                  qFromUp(tilt), s[2], 4.0f / 12.0f, rng.next(), sampleVol({p.x, fp.yCenter + 1.0f, p.y}).y);
    }
    for (int a = 0; a < 9; ++a) {
        float ang = rng.next() * TAU, gx = -5.0f + std::cos(ang) * rng.range(1.4f, 3.2f), gz = -4.0f + std::sin(ang) * rng.range(1.6f, 4.4f);
        float sc = rng.range(0.45f, 0.95f);
        auto fp = sampleFootprint(gx, gz, 0.55f * sc, 0.64f, 0.22f);
        if (!fp.valid) continue;
        appendGeo(spongesOut, spongeVar[2], spongeNorm[2], {gx, fp.yPlace, gz},
                  qAxis({0, 1, 0}, rng.next() * TAU), sc, 4.0f / 12.0f, rng.next(), sampleVol({gx, fp.yCenter + 1.0f, gz}).y);
    }

    // Dense 5-tap-grounded Coral, Sponge & Micro-Ecology Gardens around all 6 Viewpoints & Reef Zones!
    rng.seed(6);
    auto scatterReefCluster = [&](float cx, float cz, float rad, int nSponges, int nCorals, bool isHeroCore) {
        for (int i = 0; i < nSponges; ++i) {
            float ang = rng.next() * TAU, r = std::sqrt(rng.next()) * rad;
            float x = cx + std::cos(ang) * r, z = cz + std::sin(ang) * r;
            if (nearVP(x, z, 2.5f)) continue;
            float sc = rng.range(0.45f, 1.12f);
            auto fp = sampleFootprint(x, z, 0.52f * sc, 0.66f, 0.24f);
            if (!fp.valid) continue;
            V3 up = norm3({fp.normal.x * 0.55f, fp.normal.y + 1.25f, fp.normal.z * 0.55f});
            int vi = (int)(rng.next() * 3) % 3;
            appendGeo(spongesOut, spongeVar[vi], spongeNorm[vi], {x, fp.yPlace, z},
                      qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU)), sc, 4.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 1.0f, z}).y);
        }
        for (int i = 0; i < nCorals; ++i) {
            float ang = rng.next() * TAU, r = std::sqrt(rng.next()) * rad;
            float x = cx + std::cos(ang) * r, z = cz + std::sin(ang) * r;
            if (nearVP(x, z, 2.3f)) continue;
            float sc = rng.range(0.55f, 1.38f);
            auto fp = sampleFootprint(x, z, 0.42f * sc, 0.62f, 0.22f);
            if (!fp.valid) continue;
            V3 up = norm3({fp.normal.x * 0.65f, fp.normal.y + 1.15f, fp.normal.z * 0.65f});
            int vi = (int)(rng.next() * 3) % 3;
            if (isHeroCore) {
                appendGeo(coralsCore, coralHeroVar[vi], coralHeroNorm[vi], {x, fp.yPlace, z},
                          qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU)), sc, 5.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 1.0f, z}).y);
            } else {
                appendGeo(coralsExtra, coralExtraVar[vi], coralExtraNorm[vi], {x, fp.yPlace, z},
                          qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU)), sc, 5.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 1.0f, z}).y);
            }
        }
    };
    for (int vp = 0; vp < 6; ++vp) {
        V2 focus = vpOffset(vp, 9.5f, 0.0f);
        scatterReefCluster(focus.x, focus.y, 13.5f, vp == 3 ? 18 : 9, vp == 3 || vp == 5 || vp == 0 ? 15 : 9, true);
    }
    scatterReefCluster(-56.5f, -9.0f, 6.5f, 8, 14, true);
    scatterReefCluster(-4, -2, 18.0f, 10, 14, false);
    scatterReefCluster(6, 82, 22.0f, 12, 18, false);
    scatterReefCluster(-58, 4, 20.0f, 14, 18, false);
    scatterReefCluster(48, 22, 18.0f, 8, 12, false);
    scatterReefCluster(8, -82, 20.0f, 8, 12, false);

    // Rich Close-Up Micro-Ecology Carpet: Glowing Reef Mushrooms (mat=8), Spiral Feather Tube Worms (mat=9), Pearl Clams (mat=10)
    rng.seed(314);
    auto scatterMicroZone = [&](float cx, float cz, float rad, int nMush, int nWorm, int nClam, bool isHeroCore) {
        MeshOut& dst = isHeroCore ? reefMicroCore : reefMicroExtra;
        for (int i = 0; i < nMush; ++i) {
            float ang = rng.next() * TAU, r = std::sqrt(rng.next()) * rad;
            float x = cx + std::cos(ang) * r, z = cz + std::sin(ang) * r;
            if (nearVP(x, z, 1.5f)) continue;
            float sc = rng.range(0.75f, 1.45f);
            auto fp = sampleFootprint(x, z, 0.34f * sc, 0.62f, 0.16f);
            if (!fp.valid) continue;
            V3 up = norm3({fp.normal.x * 0.45f, fp.normal.y + 1.2f, fp.normal.z * 0.45f});
            int vi = i & 1;
            appendGeo(dst, mushVar[vi], mushNorm[vi], {x, fp.yPlace, z},
                      qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU)), sc, 8.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 0.6f, z}).y);
        }
        for (int i = 0; i < nWorm; ++i) {
            float ang = rng.next() * TAU, r = std::sqrt(rng.next()) * rad;
            float x = cx + std::cos(ang) * r, z = cz + std::sin(ang) * r;
            if (nearVP(x, z, 1.5f)) continue;
            float sc = rng.range(0.80f, 1.45f);
            auto fp = sampleFootprint(x, z, 0.28f * sc, 0.58f, 0.16f);
            if (!fp.valid) continue;
            V3 up = norm3({fp.normal.x * 0.65f, fp.normal.y + 1.0f, fp.normal.z * 0.65f});
            int vi = i & 1;
            // Bake the crown once per colony, independent of the eye and runtime tier.
            const int detail = nearVP(x, z, 4.3f) ? 2 : nearVP(x, z, 8.2f) ? 1 : 0;
            const float sky = sampleVol({x, fp.yCenter + 0.6f, z}).y;
            const V3 origin{x, fp.yPlace, z};
            const V4 rotation = qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU));
            // ReefCell uses the near box to schedule the whole tile. Keep the
            // ribbon's extent even where the new plume curls back inwards.
            if (detail) {
                for (auto p : wormVar[0][vi].pos)
                    dst.boundsPoints.push_back(origin + qRot(rotation, p * sc));
            }
            appendGeo(dst, wormVar[detail][vi], wormNorm[detail][vi], origin, rotation, sc, 9.0f / 12.0f,
                      rng.next(), detail ? sky * .17f : sky, 0.0f, detail ? 2.6f : 1.0f);
        }
        for (int i = 0; i < nClam; ++i) {
            float ang = rng.next() * TAU, r = std::sqrt(rng.next()) * rad;
            float x = cx + std::cos(ang) * r, z = cz + std::sin(ang) * r;
            if (nearVP(x, z, 1.7f)) continue;
            float sc = rng.range(0.75f, 1.35f);
            auto fp = sampleFootprint(x, z, 0.40f * sc, 0.72f, 0.14f);
            if (!fp.valid) continue;
            V3 up = norm3({fp.normal.x * 0.6f, fp.normal.y + 1.1f, fp.normal.z * 0.6f});
            int vi = i & 1;
            appendGeo(dst, clamVar[vi], clamNorm[vi], {x, fp.yPlace + 0.04f, z},
                      qMul(qFromUp(up), qAxis({0, 1, 0}, rng.next() * TAU)), sc, 10.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 0.6f, z}).y);
        }
    };
    for (int vp = 0; vp < 6; ++vp) {
        V2 nearFocus = vpOffset(vp, 6.2f, 0.0f);
        scatterMicroZone(nearFocus.x, nearFocus.y, 9.5f, 10, 8, 5, true);
    }
    scatterMicroZone(-56.2f, -9.2f, 5.5f, 12, 10, 6, true);
    scatterMicroZone(5.0f, 1.5f, 8.0f, 10, 8, 5, true);
    scatterMicroZone(-4.0f, -2.0f, 20.0f, 14, 12, 7, false);
    scatterMicroZone(6.0f, 82.0f, 22.0f, 18, 12, 6, false);
    scatterMicroZone(-58.0f, 4.0f, 20.0f, 16, 14, 7, false);
    scatterMicroZone(52.0f, 20.0f, 18.0f, 12, 10, 6, false);

    // 7 Bioluminescent Hydrothermal Vent Fields (Volcanic Chimneys + Golden-Cyan Light Plumes + Thermal Micro-Bubbles)
    static const float HYDRO_VENTS[7][4] = {
        { 52.5f,  22.5f, 1.25f, 0.0f},
        { 60.5f,  15.0f, 1.35f, 0.0f},
        {-12.5f, -11.5f, 1.15f, 0.0f},
        {-57.5f,  -2.5f, 1.10f, 0.1f},
        {  4.5f, -77.0f, 1.20f, 0.0f},
        { -1.5f,  76.5f, 1.25f, 0.9f},
        { 11.5f,  88.5f, 1.30f, 0.9f},
    };
    MeshOut ventsOut; ventsOut.flags = 0;
    MeshOut ventPlumes; ventPlumes.flags = 1;
    V3 hydroCraterPos[7];
    rng.seed(707);
    for (int i = 0; i < 7; ++i) {
        float vx = HYDRO_VENTS[i][0], vz = HYDRO_VENTS[i][1], vsc = HYDRO_VENTS[i][2], vTint = HYDRO_VENTS[i][3];
        auto fp = sampleFootprint(vx, vz, 0.85f * vsc, 0.45f, 0.30f);
        float baseY = fp.valid ? fp.yPlace : (groundY(vx, vz) - 0.50f);
        RawGeo vg = makeHydrothermalVent(i + 1);
        auto vn = vg.computeNormals();
        appendGeo(ventsOut, vg, vn, {vx, baseY, vz},
                  qAxis({0, 1, 0}, rng.next() * TAU), vsc, 6.0f / 12.0f, (float)i / 7.0f, sampleVol({vx, baseY + 1.5f, vz}).y);
        hydroCraterPos[i] = {vx, baseY + 2.35f * vsc, vz};
        addVentPlume(ventPlumes, hydroCraterPos[i], rng.range(8.5f, 12.5f), 0.55f * vsc, 2.35f * vsc, rng.next(), vTint);
    }
    ventsOut.save(outDir / "vents.bin");
    ventPlumes.save(outDir / "vent_plumes.bin", 2.0f);

    // Exact 20 Floating Rock Clusters
    rng.seed(8);
    std::vector<std::array<float, 5>> gtClusters = {
        {-11,-11,-105,12,5},{-56,-19,-18,14,6},{10,-13,-88,18,7},{24,-15,-24,16,7},
        {-18,-12,4,12,6},{30,-14,30,14,6},{36,-12,-70,16,8},{-30,-13,-84,14,7},
        {-58,-14,0,12,6},{19,-13,98,16,6},{62,-9,34,12,6}
    };
    for (int a = 0; a < 9; ++a) {
        float ang = rng.next() * TAU, rad = rng.range(60.0f, 140.0f);
        gtClusters.push_back({std::cos(ang) * rad, rng.range(-20.0f, -9.0f), std::sin(ang) * rad, rng.range(9.0f, 14.0f), rng.range(5.0f, 9.0f)});
    }
    for (const auto& cl : gtClusters) {
        int n = (int)cl[3];
        for (int p = 0; p < n; ++p) {
            float sc = rng.next() < 0.14f ? rng.range(1.8f, 3.1f) : rng.range(0.38f, 1.45f);
            float x = cl[0] + rng.range(-1, 1) * cl[4];
            float y = std::min(cl[1] + rng.range(-1, 1) * cl[4] * 0.6f, -2.5f - sc);
            float z = cl[2] + rng.range(-1, 1) * cl[4];
            if (sampleSdfW(x, y, z) > -sc) continue;
            float bob = rng.range(0.14f, 0.40f), sd = rng.next();
            int vi = (int)(rng.next() * 4) % 4;
            appendGeo(rocksFloating, rockVar[vi], rockNorm[vi], {x, y, z}, qRand(rng), sc, 1.0f / 12.0f, sd, 0.92f, bob);
            if (sc > 1.2f) {
                for (int d = 0; d < 4; ++d) {
                    int svi = 2 + ((int)(rng.next() * 2) % 2);
                    appendGeo(rocksFloating, rockVar[svi], rockNorm[svi],
                              {x + rng.range(-1.5f, 1.5f) * sc, y + rng.range(-1.2f, 0.9f) * sc, z + rng.range(-1.5f, 1.5f) * sc},
                              qRand(rng), rng.range(0.15f, 0.38f), 1.0f / 12.0f, sd, 0.92f, bob);
                }
            }
        }
    }

    // Static mossy boulders deeply nestled into seabed (fixes previous +sc*0.15 floating bug!)
    rng.seed(9);
    for (int i = 0; i < 240; ++i) {
        float ang = rng.next() * TAU, rad = std::sqrt(rng.next()) * 145.0f;
        float x = std::cos(ang) * rad, z = std::sin(ang) * rad;
        if (nearVP(x, z, 5.0f)) continue;
        float sc = rng.range(0.35f, 1.45f) * (rng.next() < 0.12f ? 1.8f : 1.0f);
        auto fp = sampleFootprint(x, z, 0.68f * sc, 0.65f, 0.18f);
        if (!fp.valid) continue;
        int vi = (int)(rng.next() * 4) % 4;
        appendGeo(rocksStatic, rockVar[vi], rockNorm[vi], {x, fp.yMin - sc * 0.34f, z}, qRand(rng), sc,
                  1.0f / 12.0f, rng.next(), sampleVol({x, fp.yCenter + 1.0f, z}).y, 0.0f);
    }

    spongesOut.cells(outDir / "sponges.bin", 0.35f, 82, 0.17f);
    coralsCore.cells(outDir / "corals.bin", 0.35f, 82, 0.17f);
    coralsExtra.cells(outDir / "corals_extra.bin", 0.35f, 82, 0.17f);
    reefMicroCore.cells(outDir / "reef_micro_core.bin", 0.35f, 82, 0.17f);
    reefMicroExtra.cells(outDir / "reef_micro_extra.bin", 0.35f, 82, 0.17f);
    rocksStatic.cells(outDir / "rocks_static.bin", 0.35f, 82, 0.17f);
    rocksFloating.save(outDir / "rocks_floating.bin", 0.6f);

    // -----------------------------------------------------------------------
    // [5/6] 38 Ultra-Detailed Jellyfish + Fish Schools + Feathered God Rays + Bubbles + Near-Field Plankton & Tyndall Dust
    // -----------------------------------------------------------------------
    // Sparse 40 cm obstacle samples in garden space. Sample triangle interiors
    // as well as vertices so the hull and planks stay solid at boost speed.
    std::set<uint32_t> obstacles;
    auto bake = [&](const MeshOut& m, V3 offset = {}, V4 rotation = {0,0,0,1}) {
        auto vertex = [&](int i) {
            auto p = m.verts.data() + m.indices[i] * m.strideFloats();
            return offset + qRot(rotation, {p[0], p[1], p[2]});
        };
        for (size_t i = 0; i < m.indices.size(); i += 3) {
            V3 a = vertex(i), b = vertex(i+1), c = vertex(i+2);
            int n = std::max(1, int(std::ceil(std::max({len3(b-a),len3(c-b),len3(c-a)})/0.27f)));
            for (int j = 0; j <= n; ++j) for (int k = 0; j+k <= n; ++k) {
                V3 p = a + (b-a)*(float(j)/n) + (c-a)*(float(k)/n);
                auto cell = [](float v){return int(std::floor(v * 2.5f)) + 512;};
                if (len2(p.x,p.z) < 155) obstacles.insert(cell(p.x) | (cell(p.y)<<10) | (cell(p.z)<<20));
            }
        }
    };
    bake(shipMesh, {59.5f,-23,6}, qMul(qMul(qAxis({0,1,0}, -PI*0.5f), qAxis({0,0,1},-0.1f)), qAxis({1,0,0},0.32f)));
    bake(tailMesh, {-5,whaleGroundY,-4}, qMul(qMul(qAxis({0,1,0},1.2f), qAxis({0,0,1},0.16f)), qAxis({1,0,0},-0.3f)));
    for (auto m : {&rocksStatic, &rocksFloating, &ventsOut, &spongesOut, &coralsCore, &coralsExtra}) bake(*m);
    std::ofstream blocks(outDir / "obstacles.bin", std::ios::binary);
    for (uint32_t id : obstacles) blocks.write(reinterpret_cast<const char*>(&id), 4);
    std::cout << "  solid obstacle cells: " << obstacles.size() << "\n";

    std::cout << "[5/6] Creating 38 ultra-detailed jellyfish, fish schools, feathered god rays, thermal bubbles & near-field plankton...\n";

    // Bioluminescent Jellyfish split into 23 curated hero jellies (Always) + 15 background jellies (Med+High) = 38 total!
    struct JellySpec { V3 pos; float rad, hue, phase; };
    std::vector<JellySpec> heroJellies, bgJellies;
    auto pushVpJelly = [&](int vp, float fwd, float right, float upAboveVp, float rad, float hue, float phase) {
        V2 p = vpOffset(vp, fwd, right);
        heroJellies.push_back({{p.x, vpY[vp] + upAboveVp, p.y}, rad, hue, phase});
    };
    pushVpJelly(0, 5.2f, 2.3f, 1.4f, 0.62f, 0.52f, 0.10f);
    pushVpJelly(0, 9.5f, -4.6f, 3.6f, 0.82f, 0.78f, 0.42f);
    pushVpJelly(0, 14.0f, 5.5f, 5.8f, 0.95f, 0.46f, 0.71f);
    pushVpJelly(1, 7.5f, -2.8f, 2.2f, 0.68f, 0.54f, 0.25f);
    pushVpJelly(1, 13.0f, 4.2f, 5.5f, 0.88f, 0.82f, 0.63f);
    pushVpJelly(2, 6.0f, 2.5f, 3.8f, 0.72f, 0.45f, 0.18f);
    pushVpJelly(2, 11.5f, -3.5f, 8.2f, 0.95f, 0.58f, 0.84f);
    pushVpJelly(3, 4.8f, -1.9f, 1.5f, 0.58f, 0.84f, 0.33f);
    pushVpJelly(3, 9.2f, 3.4f, 3.8f, 0.85f, 0.50f, 0.67f);
    pushVpJelly(3, 15.0f, -2.5f, 6.2f, 1.00f, 0.74f, 0.91f);
    pushVpJelly(4, 6.5f, 2.6f, 2.8f, 0.68f, 0.76f, 0.12f);
    pushVpJelly(4, 12.0f, -4.0f, 6.5f, 0.92f, 0.52f, 0.54f);
    pushVpJelly(5, 4.6f, 1.8f, 1.6f, 0.65f, 0.86f, 0.05f);
    pushVpJelly(5, 7.8f, -3.1f, 3.4f, 0.85f, 0.56f, 0.38f);
    pushVpJelly(5, 11.5f, 2.8f, 5.5f, 0.96f, 0.92f, 0.72f);
    pushVpJelly(5, 16.5f, -2.2f, 7.8f, 1.15f, 0.64f, 0.21f);
    heroJellies.push_back({{-56.2f, -38.8f, -9.4f}, 0.68f, 0.22f, 0.14f});
    heroJellies.push_back({{-54.8f, -39.1f, -8.3f}, 0.56f, 0.88f, 0.52f});
    heroJellies.push_back({{-58.4f, -38.1f, -7.8f}, 0.78f, 0.74f, 0.81f});
    heroJellies.push_back({{53.5f, -33.2f, 24.0f}, 0.78f, 0.25f, 0.19f});
    heroJellies.push_back({{56.8f, -30.5f, 17.5f}, 0.90f, 0.76f, 0.55f});
    heroJellies.push_back({{-11.5f, -35.8f, -100.5f}, 0.74f, 0.28f, 0.31f});
    heroJellies.push_back({{-7.5f, -33.2f, -104.2f}, 0.92f, 0.82f, 0.74f});
    rng.seed(77);
    for (int i = 0; i < 64 && (int)bgJellies.size() < 15; ++i) {
        float ang = rng.next() * TAU, rad = rng.range(18.0f, 105.0f);
        float x = std::cos(ang) * rad, z = std::sin(ang) * rad;
        float gy = groundY(x, z);
        float y = std::min(-6.0f, gy + rng.range(6.0f, 22.0f));
        if (sampleSdfW(x, y, z) < -2.0f)
            bgJellies.push_back({{x, y, z}, rng.range(0.55f, 1.15f), rng.next(), rng.next()});
    }
    // Append exact landmarks to the version-1 metadata prefix.
    std::ofstream meta(outDir / "world_meta.bin", std::ios::binary | std::ios::app);
    meta.write(reinterpret_cast<const char*>(hydroCraterPos), sizeof(hydroCraterPos));
    auto saveMedusae = [&](const std::vector<JellySpec>& specs, const char* name) {
        std::ofstream file(outDir / name, std::ios::binary);
        std::map<std::pair<int,int>, std::vector<JellySpec>> groups;
        for (const auto& j : specs) {
            meta.write(reinterpret_cast<const char*>(&j.pos), 12);
            meta.write(reinterpret_cast<const char*>(&j.phase), 4);
            groups[{std::floor(j.pos.x / 32 + 0.5f), std::floor(j.pos.z / 32 + 0.5f)}].push_back(j);
        }
        for (const auto& [cell, list] : groups) {
            for (bool distant : {false,true}) {
                MeshOut mesh;
                mesh.flags = 1;
                for (auto j : list) addJellyfish(mesh, j.pos, j.rad, j.hue, j.phase, distant);
                mesh.write(file, 2, distant);
            }
        }
    };
    saveMedusae(heroJellies, "jellyfish.bin");
    saveMedusae(bgJellies, "jellyfish_bg.bin");
    meta.close();

    // Preserve identical population, orbit and per-fish seed in both meshes.
    // The shared vertex graph derives phase, lateral offset and depth from
    // these three hashes. Pick a seed in each fish's own interval offline:
    // keep the phase jitter small and alternate sides of the wider circuit.
    auto circuitSeed = [](int fish, int count) {
        auto hash = [](float s) { return fractf(std::sin(s*127.1f)*43758.5453f); };
        const float side = fish%2 ? .74f : .26f;
        const float depth = (fish/2)%2 ? .78f : .22f;
        constexpr int samples = 4096;
        float seed = 0.f, best = 1e9f;
        for (int j=0; j<samples; ++j) {
            float s = (fish*samples + j + .5f) / (count*samples);
            float phase = 5.f*(hash(s)-.5f);
            float u = hash(s+.37f)-side, v = hash(s+.71f)-depth;
            float cost = phase*phase + u*u + v*v;
            if (cost < best) { best=cost; seed=s; }
        }
        return seed;
    };
    std::ofstream schools(outDir / "fish_schools.bin", std::ios::binary);
    static const float R1_SCHOOLS[][8] = {
        {-2,-36,-10,15,160,0.34f,1,0.945f}, {8,-30,-70,22,130,0.36f,-1,-1},
        {48,-30,14,18,140,0.34f,1,-1}, {-58,-30,-8,11,150,0.32f,-1,0.3f},
        {8,-36,84,16,130,0.32f,1,-1}, {-90,-28,-70,25,90,0.34f,1,-1},
        {95,-30,70,25,90,0.34f,-1,-1}, {0,-22,20,30,130,0.38f,-1,-1},
        {-30,-30,-100,18,110,0.34f,1,-1}, {16,-36,30,12,110,0.34f,1,-1},
        {-48,-34,-58,12,100,0.34f,-1,-1}, {-45,-35,38,14,100,0.34f,1,-1},
        // A small shoal circles the open water beyond the canyon.
        {2,-13,19,17.5f,48,.58f,1,1.f}
    };
    // Build single fish template (co)
    RawGeo fishGeo;
    {
        const float ex[5] = {0.5f, 0.3f, 0.05f, -0.22f, -0.34f};
        const float ec[5] = {0.01f, 0.13f, 0.17f, 0.09f, 0.035f};
        const float er[5] = {0.01f, 0.05f, 0.065f, 0.03f, 0.012f};
        uint32_t rings[5][6];
        for (int f = 0; f < 5; ++f)
            for (int x = 0; x < 6; ++x) {
                float h = (float)x / 6.0f * TAU;
                rings[f][x] = fishGeo.v(ex[f], std::sin(h) * ec[f], std::cos(h) * er[f]);
            }
        for (int f = 0; f < 4; ++f)
            for (int m = 0; m < 6; ++m) {
                int x = (m + 1) % 6;
                fishGeo.quad(rings[f][m], rings[f + 1][m], rings[f + 1][x], rings[f][x]);
            }
        uint32_t l = fishGeo.v(-0.33f, 0, 0), s = fishGeo.v(-0.56f, 0.2f, 0), n = fishGeo.v(-0.47f, 0, 0), u = fishGeo.v(-0.56f, -0.2f, 0);
        fishGeo.tri(l, s, n); fishGeo.tri(l, n, u);
        // Sweep the dorsal ray and two pectoral fins back into the flow.
        // The eye and operculum are resolved in local UVs without extra faces.
        uint32_t crest = fishGeo.v(-.16f,.248f,0);
        fishGeo.tri(rings[2][1],crest,rings[3][1]);
        fishGeo.tri(rings[2][2],rings[3][2],crest);
        for (int i : {0,3}) {
            float side = i == 0 ? 1.f : -1.f;
            auto tip = fishGeo.v(-.135f,-.121f,.147f*side);
            auto shoulder = fishGeo.v(.15f,-.028f,.057f*side);
            fishGeo.tri(shoulder,tip,rings[2][i]);
        }
    }
    RawGeo dart;
    dart.v(0.5f,0,0);
    dart.v(0.05f,0.17f,0);
    dart.v(0.05f,0,0.07f);
    dart.v(0.05f,-0.17f,0);
    dart.v(0.05f,0,-0.07f);
    dart.v(-0.34f,0,0);
    for (int i = 0; i < 4; ++i) {
        dart.tri(0, i+1, (i+1)%4+1);
        dart.tri(5, (i+1)%4+1, i+1);
    }
    dart.v(-0.56f,0.20f,0);
    dart.v(-0.56f,-0.20f,0);
    dart.tri(5,6,7);
    rng.seed(14);
    for (const auto& sc : R1_SCHOOLS) {
        float phase = sc[7] < 0 ? rng.next() : sc[7];
        int count = (int)sc[4];
        float omega = sc[6] * 1.9f / sc[3];
        std::vector<float> seeds(count);
        const bool stagger = sc[7] == 1.f;
        for (int fish=0; fish<count; ++fish)
            seeds[fish] = stagger ? circuitSeed(fish,count) : rng.next();
        for (bool distant : {false,true}) {
            MeshOut fishOut;
            fishOut.flags = 3;
            const auto& shape = distant ? dart : fishGeo;
            auto fishNorms = shape.computeNormals();
            for (int fish=0;fish<count;++fish) {
                float fseed=seeds[fish];
                // Phase 1 reserves a staggered circuit for the canyon shoal.
                // A wide orbit limits pitch on the shared vertical wave.
                float start = stagger ? (fish+.5f)/count : phase;
                uint32_t base = fishOut.vertCount();
                for (size_t vi = 0; vi < shape.pos.size(); ++vi) {
                    V3 lp = shape.pos[vi];
                    // Rest positions stay at the school centre. UVs contain local fish shape and orbit.
                    fishOut.addVert({sc[0] + lp.x * 0.01f, sc[1] + lp.y * 0.01f, sc[2] + lp.z * 0.01f},
                                    fishNorms[vi], {0.0f, fseed, omega, sc[5] * 1.42f},
                                    {sc[3], start}, {lp.x, lp.y}, {lp.z, sc[0], sc[1], sc[2]});
                }
                for (uint32_t id : shape.idx) fishOut.indices.push_back(base + id);
            }
            fishOut.write(schools, sc[3] + 6.0f, distant);
        }
    }

    // Volumetric Crepuscular God Rays (positioned cleanly over all 6 Viewpoints & canyons!)
    MeshOut godRays; godRays.flags = 1;
    V3 sunDir = norm3({0.27f, 1.0f, -0.24f});
    auto addBeamAtFloor = [&](float fx, float fz, float topRad, float botRad, float inten, float sd) {
        // Project from floor point (fx, -44, fz) up along sunDir to water surface y = -0.3
        float t = (43.7f) / sunDir.y;
        V3 top{fx + sunDir.x * t, -0.3f, fz + sunDir.z * t};
        // Terminate each shaft at opaque rock or the deck. The shell itself
        // is still depth tested; taper before the obstruction.
        float path = 46.0f;
        for (float s = 1; s < path; s += 0.5f) {
            V3 p = top - sunDir * s;
            if (sampleSdfW(p.x, p.y, p.z) > 0 ||
                (p.y < -22 && len2((p.x-59.5f)/5.4f, (p.z-6)/16.5f) < 1)) {
                path = s;
                break;
            }
        }
        // Identify the single shaft over the south bend by its floor anchor.
        bool southBend = len2(fx - 4.1075f, fz - 33.5768f) < .01f;
        addGodRayCylinder(godRays, top, path, topRad, lerpf(topRad, botRad, path/46), inten, sd,
                          southBend ? &patrol : nullptr);
    };
    rng.seed(501);
    // Dedicated scenic god-ray curtains framing every single Viewpoint!
    // VP1 Whale Tail
    addBeamAtFloor(-4, -3, 2.4f, 6.2f, 0.85f, 0.11f);
    addBeamAtFloor(3, -8, 1.8f, 4.8f, 0.72f, 0.23f);
    addBeamAtFloor(-12, -12, 2.6f, 6.5f, 0.65f, 0.37f);
    addBeamAtFloor(12, -16, 2.2f, 5.4f, 0.60f, 0.49f);
    // VP2 Shipwreck
    addBeamAtFloor(56, 12, 2.8f, 7.2f, 0.92f, 0.15f);
    addBeamAtFloor(62, 2, 2.4f, 6.4f, 0.85f, 0.41f);
    addBeamAtFloor(48, 18, 2.0f, 5.2f, 0.70f, 0.62f);
    // VP3 Sunlit Kelp Cathedral (dramatic converging sunbeams looking up!)
    addBeamAtFloor(-10, -104, 2.6f, 7.0f, 0.95f, 0.19f);
    addBeamAtFloor(-2, -109, 2.2f, 6.0f, 0.90f, 0.33f);
    addBeamAtFloor(-18, -98, 2.0f, 5.5f, 0.80f, 0.55f);
    addBeamAtFloor(6, -106, 2.4f, 6.2f, 0.82f, 0.77f);
    // VP4 Coral & Sponge Canyon
    addBeamAtFloor(-58, 2, 2.5f, 6.6f, 0.88f, 0.27f);
    addBeamAtFloor(-63, 14, 2.2f, 5.8f, 0.75f, 0.48f);
    addBeamAtFloor(-52, -8, 1.9f, 4.8f, 0.68f, 0.71f);
    // VP5 Floating Stones Grove
    addBeamAtFloor(7, -84, 2.8f, 7.4f, 0.92f, 0.31f);
    addBeamAtFloor(14, -76, 2.2f, 5.6f, 0.78f, 0.58f);
    addBeamAtFloor(-2, -92, 2.5f, 6.4f, 0.80f, 0.84f);
    // VP6 Violet Twilight Grotto (dramatic lavender-silver shafts slicing into the grotto!)
    addBeamAtFloor(2, 86, 2.8f, 7.2f, 0.95f, 0.13f);
    addBeamAtFloor(10, 96, 2.2f, 6.0f, 0.85f, 0.44f);
    addBeamAtFloor(-6, 78, 2.0f, 5.4f, 0.78f, 0.69f);
    addBeamAtFloor(4, 106, 2.6f, 6.8f, 0.76f, 0.91f);
    // Additional scattered atmosphere beams across the 384m ocean + close-up showcase beam (60 curated shafts)
    addBeamAtFloor(-56.5f, -9.0f, 2.2f, 5.8f, 1.05f, 0.22f);
    addBeamAtFloor(-10.0f, -100.0f, 2.8f, 7.4f, 1.15f, 0.41f);
    addBeamAtFloor(54.0f, 18.0f, 2.6f, 6.8f, 1.10f, 0.63f);
    for (int i = 0; i < 36; ++i) {
        float ang = rng.next() * TAU, rad = rng.range(12.0f, 125.0f);
        addBeamAtFloor(std::cos(ang) * rad, std::sin(ang) * rad,
                       rng.range(1.9f, 3.5f), rng.range(5.0f, 8.6f), rng.range(0.65f, 1.0f), rng.next());
    }
    godRays.cells(outDir / "god_rays.bin", 2.0f, 62);

    // Rising Iridescent Bubbles (34 original vents + 7 Hydrothermal Vent dense thermal micro-bubble streams!)
    MeshOut bubbles; bubbles.flags = 3;
    static const float NR_VENTS[][3] = {
        {4,-44,-3},{4.5f,-44,-3.5f},{-1,-44,2},{2,-44,-1},{5.5f,-44,-7},{3,-44,-9},
        {6,-44,-90},{8,-44,-84},{4,-44,-93},{-9,-44,3},{5,-35,-86},{9,-37,-92},
        {40,-44,20},{-56,-44,12},{10,-44,80},{-2,-44,30},{0,-44,-30},{12,-44,2},
        {6,-44,-2},{46,-44,30},{-20,-44,-103},{-52,-44,-12},{4,-44,70},{9,-44,-74},
        {4,-44,-78},{14,-44,26},{26,-44,40},{-45,-44,-64},{-55,-44,-40},{-58,-44,22},
        {-40,-44,40},{-14,-44,45},{-1,-44,-9},{-7,-44,-6}
    };
    rng.seed(13);
    for (const auto& vent : NR_VENTS) {
        float gy = vent[1] == -44.0f ? groundY(vent[0], vent[2]) : vent[1];
        int p = 26 + (int)(rng.next() * 14);
        for (int d = 0; d < p; ++d) {
            float sz = rng.next() < 0.28f ? rng.range(0.11f, 0.28f) : rng.range(0.035f, 0.09f);
            float phase = rng.next();
            float speed = rng.range(1.1f, 2.3f) * (0.6f + sz * 2.8f);
            float maxH = std::max(4.0f, -gy - 0.3f);
            float wob = rng.range(0.06f, 0.17f);
            V3 vp{vent[0] + rng.range(-0.35f, 0.35f), gy, vent[2] + rng.range(-0.35f, 0.35f)};
            uint32_t b = bubbles.vertCount();
            for (int c = 0; c < 4; ++c) {
                float qx = (c & 1) ? 1.0f : -1.0f;
                float qy = (c >> 1) ? 1.0f : -1.0f;
                // Shader support is 0.9 + big * (0.05 sin + 0.02 sin).
                // Trim only zero-alpha texels. UV and position contract together.
                float support = .901f + .07f*ss(.04f,.22f,sz);
                bubbles.addVert(vp, {0,1,0}, {.3f,sz,phase,speed}, {qx*support,qy*support}, {maxH,wob}, {vp.x,vp.y,vp.z,0});
            }
            bubbles.quad(b, b + 1, b + 3, b + 2);
        }
    }
    // Dense iridescent golden-cyan micro-bubble streams erupting from all 7 Hydrothermal Vent craters (uv2.w = 1.0)
    for (int i = 0; i < 7; ++i) {
        V3 cr = hydroCraterPos[i];
        int p = 44;
        for (int d = 0; d < p; ++d) {
            float sz = rng.range(0.026f, 0.085f);
            float phase = rng.next();
            float speed = rng.range(2.2f, 4.1f);
            float maxH = rng.range(11.0f, 24.0f);
            float wob = rng.range(0.09f, 0.22f);
            V3 vp{cr.x + rng.range(-0.32f, 0.32f), cr.y - 0.25f, cr.z + rng.range(-0.32f, 0.32f)};
            uint32_t b = bubbles.vertCount();
            for (int c = 0; c < 4; ++c) {
                float qx = (c & 1) ? 1.0f : -1.0f;
                float qy = (c >> 1) ? 1.0f : -1.0f;
                float support = .901f + .07f*ss(.04f,.22f,sz);
                bubbles.addVert(vp, {0,1,0}, {.3f,sz,phase,speed}, {qx*support,qy*support}, {maxH,wob}, {vp.x,vp.y,vp.z,1});
            }
            bubbles.quad(b, b + 1, b + 3, b + 2);
        }
    }
    bubbles.save(outDir / "bubbles.bin", 45.0f);

    // Near-Field 0.5-4m Stereo Parallax Bioluminescent Plankton Motes (540 motes in tight 8.4m cube!)
    MeshOut nearPlankton; nearPlankton.flags = 1;
    rng.seed(307);
    for (int i = 0; i < 540; ++i) {
        float rx = rng.next(), ry = rng.next(), rz = rng.next(), rw = rng.next(), rh = rng.next();
        uint32_t b = nearPlankton.vertCount();
        for (int c = 0; c < 4; ++c) {
            float qx = (c & 1) ? 1.0f : -1.0f;
            float qy = (c >> 1) ? 1.0f : -1.0f;
            nearPlankton.addVert({rx, ry, rz}, {0, 1, 0}, {0.78f /*fxMode=near plankton*/, rx, ry, rz}, {qx, qy}, {rw, rh});
        }
        nearPlankton.quad(b, b + 1, b + 3, b + 2);
    }
    nearPlankton.save(outDir / "near_plankton.bin", 300.0f);

    // Tyndall Sunlit Micro-Dust Motes (480 motes in 16m cube illuminated when drifting through god-ray sunbeams!)
    MeshOut tyndallDust; tyndallDust.flags = 1;
    rng.seed(311);
    for (int i = 0; i < 480; ++i) {
        float rx = rng.next(), ry = rng.next(), rz = rng.next(), rw = rng.next(), rh = rng.next();
        uint32_t b = tyndallDust.vertCount();
        for (int c = 0; c < 4; ++c) {
            float qx = (c & 1) ? 1.0f : -1.0f;
            float qy = (c >> 1) ? 1.0f : -1.0f;
            tyndallDust.addVert({rx, ry, rz}, {0, 1, 0}, {0.86f /*fxMode=tyndall dust*/, rx, ry, rz}, {qx, qy}, {rw, rh});
        }
        tyndallDust.quad(b, b + 1, b + 3, b + 2);
    }
    tyndallDust.save(outDir / "tyndall_dust.bin", 300.0f);

    // Drifting Marine Snow (1,800 particles wrapping around camera in 36m cube!)
    MeshOut snow; snow.flags = 1;
    rng.seed(303);
    for (int i = 0; i < 1800; ++i) {
        float rx = rng.next(), ry = rng.next(), rz = rng.next(), rw = rng.next();
        uint32_t b = snow.vertCount();
        for (int c = 0; c < 4; ++c) {
            float qx = (c & 1) ? 1.0f : -1.0f;
            float qy = (c >> 1) ? 1.0f : -1.0f;
            snow.addVert({rx, ry, rz}, {0, 1, 0}, {0.95f /*fxMode=snow*/, rx, ry, rz}, {qx, qy}, {rw, 0.0f});
        }
        snow.quad(b, b + 1, b + 3, b + 2);
    }
    snow.save(outDir / "marine_snow.bin", 300.0f);

    // Ocean Surface Snell's Window mesh at y = 0.0 (24x24 grid spanning [-320, +320]^2)
    {
        MeshOut water; water.flags = 0;
        const int G = 24;
        for (int z = 0; z <= G; ++z)
            for (int x = 0; x <= G; ++x) {
                float wx = lerpf(-320.0f, 320.0f, (float)x / G);
                float wz = lerpf(-320.0f, 320.0f, (float)z / G);
                water.addVert({wx, 0.0f, wz}, {0, -1, 0}, {1, 1, 1, 1}, {(float)x / G, (float)z / G});
            }
        for (int z = 0; z < G; ++z)
            for (int x = 0; x < G; ++x) {
                uint32_t a = z * (G + 1) + x, b = a + (G + 1);
                water.quad(a, a + 1, b + 1, b);
            }
        water.save(outDir / "water_surface.bin", 2.0f);
    }

    // Underwater Sky / Horizon Backdrop Sphere (inward-facing, radius 235m, OPAQUE + depthWrite ON)
    {
        MeshOut sky; sky.flags = 0;
        const int stacks = 28, slices = 56;
        const float R = 235.0f;
        for (int j = 0; j <= stacks; ++j) {
            float v = (float)j / stacks;
            float phi = v * PI;
            for (int i = 0; i <= slices; ++i) {
                float u = (float)i / slices;
                float th = u * TAU;
                V3 dir{std::sin(phi) * std::cos(th), std::cos(phi), std::sin(phi) * std::sin(th)};
                sky.addVert(dir * R, -dir, {1, 1, 1, 1}, {u, v});
            }
        }
        for (int j = 0; j < stacks; ++j)
            for (int i = 0; i < slices; ++i) {
                uint32_t a = j * (slices + 1) + i, b = a + (slices + 1);
                // Inward winding
                sky.quad(a, a + 1, b + 1, b);
            }
        sky.save(outDir / "abyssal_sky.bin", 5.0f);
    }

    std::cout << "[6/6] Done! Summary:\n"
              << "  leviathan: " << leviathanMesh.vertCount() << " verts (" << leviathanMesh.indices.size() / 3 << " tris)\n"
              << "  leviathan_aura: " << leviathanAura.vertCount() << " verts (" << leviathanAura.indices.size() / 3 << " tris)\n"
              << "  vents: " << ventsOut.vertCount() << " verts (" << ventsOut.indices.size() / 3 << " tris)\n"
              << "  vent_plumes: " << ventPlumes.vertCount() << " verts (" << ventPlumes.indices.size() / 3 << " tris)\n"
              << "  kelp_core: " << kelpVerts << " verts (" << kelpTris << " tris)\n"
              << "  kelp_extra: " << kelpExtra.vertCount() << " verts (" << kelpExtra.indices.size() / 3 << " tris)\n"
              << "  seagrass_anemones: " << seagrassAnem.vertCount() << " verts (" << seagrassAnem.indices.size() / 3 << " tris)\n"
              << "  sponges: " << spongesOut.vertCount() << " verts (" << spongesOut.indices.size() / 3 << " tris)\n"
              << "  corals_core: " << coralsCore.vertCount() << " verts (" << coralsCore.indices.size() / 3 << " tris)\n"
              << "  corals_extra: " << coralsExtra.vertCount() << " verts (" << coralsExtra.indices.size() / 3 << " tris)\n"
              << "  reef_micro_core: " << reefMicroCore.vertCount() << " verts (" << reefMicroCore.indices.size() / 3 << " tris)\n"
              << "  reef_micro_extra: " << reefMicroExtra.vertCount() << " verts (" << reefMicroExtra.indices.size() / 3 << " tris)\n"
              << "  rocks_static: " << rocksStatic.vertCount() << " verts\n"
              << "  rocks_floating: " << rocksFloating.vertCount() << " verts\n"
              << "  medusae: " << heroJellies.size()+bgJellies.size() << " | fish schools: 13\n"
              << "  god_rays: " << godRays.vertCount() << " verts (" << godRays.indices.size() / 3 << " tris)\n"
              << "  bubbles: " << bubbles.vertCount() << " verts\n"
              << "  glints: " << glints.vertCount() << " verts\n"
              << "  near_plankton: " << nearPlankton.vertCount() << " verts\n"
              << "  tyndall_dust: " << tyndallDust.vertCount() << " verts\n"
              << "  marine_snow: " << snow.vertCount() << " verts\n";
    return 0;
}

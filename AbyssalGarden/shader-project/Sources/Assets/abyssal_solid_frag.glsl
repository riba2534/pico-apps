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
    float crest = exp(-pow((d - sPos.w) / band, 2.0)) * sMeta.x;
    return vec4(crest, dv / d);
}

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
    vec2 o = vec2(0.0045, 0.0028);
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
    if (torchDir.w > 0.001) {
        vec3 origin = (handR.w > 0.01) ? handR.xyz : handL.xyz;
        vec3 fromOrg = wp - origin;
        float d2 = dot(fromOrg, fromOrg);
        if (d2 < 625.0 && d2 > 0.02) {
            float d = sqrt(d2);
            vec3 dirToFrag = fromOrg / d;
            float cone = ss(0.72, 0.94, dot(dirToFrag, normalize(torchDir.xyz)));
            if (cone > 0.001) {
                vec3 Lt = -dirToFrag;
                float ndl = 0.18 + 0.82 * sat(dot(N, Lt));
                vec3 att = exp(-sg * d * 0.85) / (1.0 + 0.032 * d2) * cone * torchDir.w;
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

struct TriSample { float h; float c; vec3 n; };

TriSample triDetail(sampler2D tD, vec3 p, vec3 n, float s) {
    vec3 w = pow(abs(n), vec3(4.0));
    w /= max(w.x + w.y + w.z, 1e-4);
    vec4 x = texture(tD, p.zy * s);
    vec4 y = texture(tD, p.xz * s);
    vec4 z = texture(tD, p.xy * s);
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
    float ts = max(uv0.x, 0.5);
    TriSample A = triDetail(detailTex, op, on, 0.10 * ts);
    TriSample B = triDetail(detailTex, op, on, 0.43 * ts);
    TriSample C = triDetail(detailTex, op, on, 1.90 * ts);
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
    } else if (mat == 3) {
        vec4 Wd = texture(detailTex, vec2(op.x * 0.06, (op.y + op.z) * 0.70));
        alb = mix(vec3(0.13, 0.085, 0.05), vec3(0.36, 0.25, 0.14), Wd.b) * (0.6 + 0.5 * B.h);
        float pk = fract(atan(op.z, 2.0 - op.y) * 7.0);
        float seam = 1.0 - ss(0.0, 0.12, min(pk, 1.0 - pk));
        alb *= 0.38 + 0.62 * (1.0 - seam);
        alb = mix(alb, vec3(0.08, 0.24, 0.18), ss(0.48, 0.70, A.c) * 0.62);
        // Mysterious amber-aqua light spill from stern captain's cabin & hull breaches + glowing seam moss
        float cabinSpill = ss(-8.5, -15.5, op.x) * ss(0.5, 4.8, op.y) * (0.78 + 0.22 * sin(uTime * 2.1 + op.z));
        float holdSpill = ss(8.5, 1.0, length(op - vec3(1.0, -2.0, 0.0))) * ss(0.55, 0.85, A.c);
        emi = vec3(1.00, 0.62, 0.22) * cabinSpill * 0.34
            + vec3(0.14, 0.86, 0.96) * (holdSpill * 0.28 + seam * ss(0.55, 0.82, C.h) * 0.24);
        gloss = 0.24; bump = 0.75; flu = 0.25;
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
        gloss = 0.30; bump = 1.45; flu = 0.88;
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
    } else if (mat == 7) {
        // Shipwreck Mysterious Cabin Lantern Portals (vao > 0.70) & Draped Wet Rigging Cables (vao <= 0.70)
        if (vao > 0.70) {
            float isAmber = ss(0.88, 0.95, vao);
            float flicker = 0.82 + 0.18 * sin(uTime * 3.1 + posO.z * 2.5) * cos(uTime * 1.9 + posO.x);
            vec3 lCol = mix(vec3(0.16, 0.94, 1.00), vec3(1.00, 0.68, 0.24), isAmber);
            alb = lCol * 0.45;
            emi = lCol * (1.75 + 0.55 * B.h) * flicker;
            gloss = 0.65; bump = 0.25; flu = 0.50;
        } else {
            alb = mix(vec3(0.10, 0.08, 0.055), vec3(0.18, 0.22, 0.14), B.c) * (0.65 + 0.5 * C.h);
            gloss = 0.18; bump = 1.25; flu = 0.12;
        }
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

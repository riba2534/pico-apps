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

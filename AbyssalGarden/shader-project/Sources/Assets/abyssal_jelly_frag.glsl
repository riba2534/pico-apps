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

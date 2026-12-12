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

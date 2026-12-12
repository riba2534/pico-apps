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

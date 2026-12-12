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

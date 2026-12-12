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

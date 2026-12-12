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

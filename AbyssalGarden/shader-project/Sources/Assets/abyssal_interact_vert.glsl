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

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

vec3 fishHandReaction(vec3 fishPos, vec4 handPos) {
    if (handPos.w <= 0.01) return vec3(0.0);
    vec3 dv = fishPos - handPos.xyz;
    float d = length(dv);
    if (d < 0.05 || d > 5.0) return vec3(0.0);
    vec3 dir = dv / d;
    // Gentle curiosity pull at 2.2..4.8m; graceful parting around glowing fingertips inside < 2.2m
    float repel = ss(2.2, 0.45, d) * 0.78;
    float attract = ss(4.8, 3.0, d) * ss(1.7, 2.5, d) * 0.32;
    return dir * (repel - attract) * sat(handPos.w);
}

void creatureVert(
    vec3 posO, vec3 normW, vec3 normO, vec4 vcol, vec2 uv0, vec2 uv1, vec4 uv2,
    float uTime, vec4 rootRot, float mantaPhase, float mantaExcite,
    vec4 uHandPosL, vec4 uHandPosR,
    vec4 uSonar0Pos, vec4 uSonar0Meta, vec4 uSonar1Pos, vec4 uSonar1Meta,
    out vec3 outOffset, out vec3 outNorm
) {
    if (vcol.r > 0.75) {
        // 6 graceful gliding Manta Rays
        float u = vcol.a;
        float au = abs(u);
        float ex = clamp(mantaExcite, 0.0, 1.0);
        float flapSpeed = 1.25 + ex * 0.55;
        float fp = uTime * flapSpeed + mantaPhase * 5.0 - au * 1.2;
        float amp = (0.38 + ex * 0.14) * pow(au, 1.6);
        float dy = amp * sin(fp) - (0.10 + ex * 0.03) * sin(uTime * flapSpeed + mantaPhase * 5.0);
        float tail = ss(-0.5, -1.9, posO.z) * step(au, 0.001);
        float dx = tail * sin(uTime * (0.8 + ex * 0.6) + posO.z * 2.0) * (0.12 + ex * 0.06);
        outOffset = gardenToStageDir(vec3(dx, dy, 0.0), rootRot);
        outNorm = normW;
    } else if (vcol.r > 0.20) {
        // 28m Abyssal Leviathan (body vcol.r=0.55 & spirit aura vcol.r=0.35): stately mammalian vertical fluke propulsion!
        float zNorm = vcol.a; // 0 nose -> 1 fluke tips -> 1.28 trailing spirit ribbons
        float pecSpan = uv1.x; // 0 torso -> 1 pectoral wingtip
        float ex = clamp(mantaExcite, 0.0, 1.0);
        // mantaPhase carries the CPU-integrated surge, avoiding jumps on hits.
        float ph = uTime * 0.92 + mantaPhase;
        float tailAmp = 0.14 + 1.48 * pow(clamp(zNorm, 0.0, 1.32), 1.95);
        float bodyWave = sin(ph - zNorm * 4.4) * tailAmp * (1.0 + ex * 0.26);
        float headPitch = -0.18 * sin(ph) * (1.0 - ss(0.0, 0.36, zNorm));
        float pecWave = sin(ph - 0.85 - pecSpan * 2.15) * (0.85 * pecSpan * pecSpan);
        float auraBillow = (vcol.r < 0.45) ? (sin(uTime * 1.9 - zNorm * 9.5 + uv0.y * 6.0) * 0.28 * vcol.b) : 0.0;
        // Pure vertical Y displacement is mathematically invariant to Leviathan heading & worldRoot yaw!
        outOffset = vec3(0.0, bodyWave + headPitch + pecWave + auraBillow, 0.0);
        outNorm = normW;
    } else {
        float s = vcol.g;
        float omega = vcol.b;
        float sz = vcol.a;
        float R = uv0.x;
        float schoolPhase = uv0.y;
        vec3 center = uv2.yzw;
        vec3 lp = vec3(uv1.x, uv1.y, uv2.x);

        vec3 h = vec3(hs(s), hs(s + 0.37), hs(s + 0.71));
        float ta = uTime * omega + schoolPhase * 6.3 + (h.x - 0.5) * (26.0 / max(R, 1.0));
        float ph = schoolPhase * 17.0;
        vec3 P = center + vec3(R * cos(ta), 2.2 * sin(3.0 * ta + ph), R * 0.6 * sin(ta));
        float dirSign = (omega >= 0.0) ? 1.0 : -1.0;
        vec3 T = normalize(vec3(-R * sin(ta), 6.6 * cos(3.0 * ta + ph), R * 0.6 * cos(ta))) * dirSign;
        vec3 S = normalize(cross(vec3(0.0, 1.0, 0.0), T));
        vec3 Up = cross(T, S);
        vec3 off = S * ((h.y - 0.5) * 5.0 + sin(uTime * 0.6 + s * 40.0) * 0.5)
                 + Up * ((h.z - 0.5) * 3.2 + cos(uTime * 0.5 + s * 31.0) * 0.4);

        vec3 fishAnchor = P + off;
        // Interactive dual-hand phototaxis/parting + sonar wave ripple
        vec3 interactOff = fishHandReaction(fishAnchor, uHandPosL) + fishHandReaction(fishAnchor, uHandPosR);
        vec4 sw0 = sonarWavePush(fishAnchor, uSonar0Pos, uSonar0Meta);
        vec4 sw1 = sonarWavePush(fishAnchor, uSonar1Pos, uSonar1Meta);
        float waveBoost = sat(sw0.x + sw1.x);
        interactOff += (sw0.yzw * sw0.x + sw1.yzw * sw1.x) * (0.55 + 0.30 * h.x);

        vec3 l = lp * sz * (0.75 + 0.5 * h.z);
        // Nearby schools gather into a tighter orbit when the hold awakens.
        float reunion = sat(uSonar0Meta.w) * ss(70.0, 32.0, length(center.xz - vec2(53.0, 12.0)));
        fishAnchor = mix(fishAnchor, center + (P - center) * 0.55 + off, reunion);
        l.z += sin(uTime * 9.0 + waveBoost * 1.5 + s * 50.0 + l.x * 5.0) * (0.22 + waveBoost * 0.08) * (0.25 * sz - l.x);
        vec3 targetGarden = fishAnchor + interactOff + T * l.x + Up * l.y + S * l.z;
        vec3 dGarden = targetGarden - posO;
        outOffset = gardenToStageDir(dGarden, rootRot);
        vec3 nG = normalize(T * normO.x + Up * normO.y + S * normO.z);
        outNorm = gardenToStageDir(nG, rootRot);
    }
}

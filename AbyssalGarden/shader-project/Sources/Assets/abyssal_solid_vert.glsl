void solidVert(vec4 vcol, vec2 uv0, float uTime, out vec3 outOffset) {
    // Never use texture V as motion data. V can be flipped by a backend.
    // Only suspended rocks (material 1) carry amplitude in the excess U.
    float bobAmp = abs(vcol.r * 12.0 - 1.0) < 0.25 ? max(uv0.x-1.0,0.0) : 0.0;
    float seed = vcol.g;
    float dy = (bobAmp > 0.001) ? sin(uTime * 0.35 + seed * 40.0) * bobAmp : 0.0;
    outOffset = vec3(0.0, dy, 0.0);
}

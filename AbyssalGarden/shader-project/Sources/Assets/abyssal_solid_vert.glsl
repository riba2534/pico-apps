void solidVert(vec4 vcol, vec2 uv0, float uTime, out vec3 outOffset) {
    float bobAmp = uv0.y;
    float seed = vcol.g;
    float dy = (bobAmp > 0.001) ? sin(uTime * 0.35 + seed * 40.0) * bobAmp : 0.0;
    outOffset = vec3(0.0, dy, 0.0);
}

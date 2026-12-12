void drift(vec2 uv, vec4 walk, out vec3 delta) {
    float t=walk.w;
    delta=vec3(0.);
    if(uv.x>11.) {
        // All four corners share the same wrap instant, even at half precision.
        float seed=(floor(uv.x*.5)-6.)*(.4/19.);
        float h=mod(seed+t*.218,.4);
        delta=vec3(.022*sin(31.*seed+t*2.)*h,h,.010*sin(13.*seed+t));
    } else if(uv.x>7.8) {
        float y=uv.x-8.;
        delta.y=mod(y-t*2.82,2.35)-y;
    } else if(uv.x>1.5) {
        float y=uv.x-2.;
        float h=mod(y-t*5.28,5.46);
        delta=vec3((y-h)*.081,h-y,(y-h)*.019);
    }
}

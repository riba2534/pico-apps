// Only the transparent material uses pose for the board's horizontal right
// axis (xz) and half-height. panel.xyz is its stage centre, w its half-width.
// Test the actual eye ray, including any lean and the per-view eye offset.
float boardFade(vec3 ray, vec3 centre, vec4 pose, float halfWidth) {
    if(halfWidth<=0.) return 1.;
    vec2 front=vec2(pose.y,-pose.x);
    float d=dot(ray.xz,front);
    float plane=dot(centre.xz,front);
    if(plane<=0. || d<=0. || d>plane+.008) return 1.;
    vec3 q=ray*(plane/d)-centre;
    // Kill the entire panel footprint, including its transparent corners.
    // Feather the outside over 6 mm so a glow never ends at a bright edge.
    vec2 gap=abs(vec2(dot(q.xz,pose.xy),q.y))-vec2(halfWidth,pose.z);
    float edge=max(gap.x,gap.y);
    if(edge<=.003) discard;
    return smoothstep(.003,.009,edge);
}
void shadeMist(vec3 p, vec3 n, vec3 eye, vec4 c, vec2 uv, vec4 walk, vec4 pose, vec4 panel, out vec3 lit) {
    vec3 ray=p-eye;
    vec3 centre=panel.xyz-eye;
    float fade=boardFade(ray,centre,pose,panel.w);
    if(uv.x>1.5 && uv.x<11.) {
        lit=c.rgb*fade;
        return;
    }
    vec2 a=uv*2.-1.;
    if(uv.x>11.) {
        float j=floor(uv.x*.5);
        float h=mod((j-6.)*(.4/19.)+walk.w*.218,.4);
        fade*=smoothstep(0.,.018,h)*(1.-smoothstep(.34,.4,h));
        a=vec2((uv.x-j*2.)*2.-1.,(uv.y-.42)*1.40);
        fade*=smoothstep(0.,.11,min(uv.y,1.-uv.y));
    }
    float f=1.-dot(a,a);
    if(f<=0.) discard;
    float fall=uv.x>11.?1.-smoothstep(1.43,1.67,ray.y+walk.y):1.;
    if(fall<=0.) discard;
    lit=c.rgb*f*f/(1.+dot(a,a)*9.)*fall*fade;
}

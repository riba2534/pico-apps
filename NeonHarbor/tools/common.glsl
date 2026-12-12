// World-space vectors from the same rigid head pivot used by the walk model.
vec3 unspin(vec3 v, vec4 pose) {
    return vec3(v.x*pose.x+v.z*pose.y,v.y,v.z*pose.x-v.x*pose.y);
}
vec3 veil(vec3 col, vec3 ray) {
    float d=length(ray);
    float f=1.0-exp2(-.009*d-.00044*d*d);
    vec3 mist=mix(vec3(.034,.084,.132),vec3(.004,.011,.033),smoothstep(0.,.7,ray.y/max(d,.01)));
    return mix(col/(.88+col*.81),mist,f);
}

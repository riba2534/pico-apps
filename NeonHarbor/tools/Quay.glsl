// The tarmac carries ground coordinates, independent of the view ray. Keep
// the channel and open paving wet even where the roof blocks impacts.
bool sheltered(vec2 q) {
    if (abs(q.y+11.72)<=1.755 && abs(q.x)<=12.5) return true;
    if (abs(q.y+16.35)<=1.15 && abs(q.x-1.65)<=9.14) return true;
    if (abs(q.x)<=3.55 && abs(q.y-3.12)<=3.16) return true;
    if (abs(q.x+3.11)<=1.02) return min(abs(q.y+2.17),abs(q.y+6.12))<=1.655;
    if (abs(q.x-3.11)<=1.02) return abs(q.y+3.71)<=1.415 || abs(q.y+7.44)<=1.655;
    return false;
}

void shadeQuay(vec3 p, vec3 n, vec3 eye, vec4 c, vec2 uv, vec4 walk, vec4 pose, sampler2D grain, sampler2D shine, sampler2D occlusion, out vec3 lit) {
    vec3 ray=unspin(p-eye,pose);
    vec2 w=walk.xz+ray.xz;
    float time=walk.w;
    bool sea=uv.x<2.; // sea tag 1, paving spans 4..29.2
    vec3 g=texture(grain,w*.39).rgb-.5;
    vec3 h=texture(grain,w*.096+(sea?vec2(time*.013,0.):vec2(0.))).rgb-.5;
    vec3 light=texture(occlusion,(w+vec2(16.,23.))/32.).rgb;
    float wet=sea?1.:smoothstep(-.115,-.021,h.b+g.b*.32);
    vec2 a=fract(w*1.8)-.5;
    float r=length(a);
    float edge=r-.48*fract(time*1.52+dot(floor(w*1.8),vec2(.62,.41)));
    float ring=(1.-smoothstep(.0,.024,abs(edge)))*(1.-smoothstep(0.,.42,r))*wet;
    if (!sea) {
        if(sheltered(uv-vec2(16.,24.))) ring=0.;
        // Runnels parallel to the kerbs. Keep pooling and splash edges distinct.
        float gutter=1.-smoothstep(.016,.283,abs(abs(w.x)-1.503));
        gutter*=smoothstep(-13.,-9.,w.y)*(1.-smoothstep(-1.,.12,w.y));
        wet=max(wet,gutter);
        g.r+=gutter*.23*sin(16.*w.y+time*3.5+h.b*2.);
    }
    vec2 slope=(h.rg*.095+g.rg*(.45-.369*wet)+ring*a*.54);
    vec3 froth=vec3(0.);
    vec2 boat=vec2(mod(time*1.29+29.,68.)-34.,-24.);
    vec2 ferry=vec2(36.-mod(time*1.71+34.,72.),-28.);
    if(sea) {
        // The two long wakes start at each moving bow and open towards the stern.
        vec2 deep=texture(grain,w*vec2(.081,.46)-time*.026).rg-.5;
        vec2 d=w.y>-26.?w-boat:(w-ferry)*vec2(-1.,1.);
        float behind=4.1-d.x;
        float width=1.18*smoothstep(-.15,1.95,behind)+.176*max(behind-3.1,0.);
        float edgeDistance=abs(d.y)-width+deep.x*.39;
        float trail=smoothstep(-.38,.33,behind)*(1.-smoothstep(6.,16.,behind));
        float crest=1.-smoothstep(.028,.411,abs(edgeDistance));
        float ripple=sin(edgeDistance*14.-time*2.76)*trail*(1.-smoothstep(.15,2.63,abs(edgeDistance)));
        froth=vec3(.37,.748,.862)*max(0.,crest*trail*(.44+deep.y)+.135*ripple);
        slope+=deep*.43+vec2(.012,.094)*sin(w.y*5.1+time*1.44+.79*h.b)+ripple*vec2(.034,.147);
    }
    vec3 R=reflect(normalize(ray),normalize(vec3(slope.x,1.,slope.y)));
    // Project into two horizontal slices of the actual emitters. Blur dry patches.
    vec2 dir=R.xz/max(.055,R.y);
    vec2 s=(w+vec2(48.,58.))/96.;
    vec3 refl=textureLod(shine,clamp(s+dir*(3./96.),.002,.998)*vec2(1.,.5),3.5-2.8*wet).rgb;
    refl+=textureLod(shine,vec2(.0,.5)+clamp(s+dir*(8./96.),.002,.998)*vec2(1.,.5),3.8-2.9*wet).rgb;
    if(sea) {
        vec2 m=w+dir*2.17;
        vec2 d1=m-boat;
        vec2 d2=m-ferry;
        vec2 d=abs(d1.y)<abs(d2.y)?d1:d2;
        float width=smoothstep(.0,.61,1.7-abs(d.x-(abs(d1.y)<abs(d2.y)?.49:-.49)));
        width*=.74+.21*sin(11.7*d.x+.27*d.y);
        vec2 mast=abs(m-vec2(1.36,-36.18));
        refl+=vec3(.86,.31,.061)*(1.-smoothstep(.1,1.04,mast.x))*(1.-smoothstep(1.,6.,mast.y));
        refl+=vec3(.82,.49,.18)*width*(1.-smoothstep(.37,1.6,abs(d.y)));
    } else {
        vec2 m=w+dir*7.67-vec2(pose.w,-11.72);
        refl+=vec3(.73,.53,.22)*(1.-smoothstep(6.65,7.87,abs(m.x)))*(1.-smoothstep(.35,1.62,abs(m.y)));
    }
    float f=.25+.69*pow(1.-clamp(R.y,0.,1.),3.);
    vec3 tar=sea?vec3(.009,.045,.069):light*(.75+g.z*.7+h.z*.29);
    vec3 radiance=froth+tar*(.49-.34*wet)+ring*.069+f*(.053+wet)*(refl*3.9+vec3(.01,.035,.058));
    if(!sea) {
        vec2 local=abs(w-vec2(.95,pose.z));
        float body=length(max(local-vec2(.329,.419),vec2(0.)));
        vec2 wheel=local-vec2(.422,.347);
        radiance*=.091+.909*smoothstep(.012,.34,body);
        radiance*=.024+.976*smoothstep(.038,.187,length(wheel));
    }
    lit=veil(radiance,ray);
}

// Material codes are constant over each primitive. Vertex RGB holds diffuse irradiance.
void shadeSurface(vec3 p, vec3 n, vec3 eye, vec4 c, vec2 uv, vec4 walk, vec4 pose, sampler2D grain, out vec3 lit) {
    vec3 ray=unspin(p-eye,pose);
    vec3 w=walk.xyz+ray;
    vec3 N=normalize(unspin(n,pose));
    vec3 V=-normalize(ray);
    float id=uv.x;
    vec3 base=c.rgb;
    if (id>8.5) {
        if (id>9.5) base*=mix(.045,1.6,step(id-9.5,pose.z));
        if (pose.z>.5 && w.z>-4. && w.z<0. && w.x<0.) base*=vec3(1.66,1.42,1.28);
        if (pose.z>3.5 && w.y>17. && w.z<-32.) base*=1.67+.62*sin(walk.w*3.1);
        lit=veil(base,ray);
        return;
    }
    vec2 planar=abs(N.y)>.65?w.xz:(abs(N.x)>.65?w.zy:w.xy);
    vec3 g=texture(grain,planar*.52).rgb-.5;
    float rough=.67, strength=.055, bump=.22;
    float grainFactor=g.z*.32;
    if(id<.5) { // mineral aggregate
        base*=.87+g.r*.49;
    } else if(id<1.5) { // chipped enamel
        strength=.27; rough=.32; bump=.11;
        base=mix(base,vec3(.16,.068,.037),smoothstep(.28,.43,g.z)*.72);
    } else if(id<2.5) { // brushed alloy
        rough=.24; strength=.47; bump=.065;
        grainFactor=texture(grain,planar*vec2(.17,3.)).g*.52-.25;
    } else if(id<3.5) { // cloth
        rough=.85; strength=.04; bump=.29;
        grainFactor+=.09*sin(planar.x*410.)*sin(planar.y*470.)*(1.-smoothstep(.5,3.,length(ray)));
    } else if(id<4.5) { // glaze
        rough=.135; strength=.52; bump=.016; grainFactor*=.11;
    } else if(id<5.5) { // timber
        rough=.41; strength=.17; bump=.1;
        grainFactor=texture(grain,planar*vec2(3.,.34)).b*.7-.35;
    } else if(id<6.5) { // tinted glass
        rough=.085; strength=.75; bump=.028; grainFactor*=.15;
    } else if(id<7.5) { // broth
        rough=.16; strength=.32; bump=.13;
    } else { // ink
        lit=veil(base,ray);return;
    }
    vec3 R=reflect(-V,normalize(N+bump*g));
    float rim=pow(1.-abs(dot(N,V)),3.);
    vec3 L=vec3(-1.1,2.52,clamp(w.z,1.35,5.1))-w;
    float power=1./(.012+rough*rough*.19);
    float hot=pow(max(dot(R,normalize(L)),0.),power);
    float cool=pow(max(dot(R,vec3(.499,.808,-.312)),0.),power*.55);
    vec3 shine=vec3(1.,.48,.19)*hot*3.8/(1.+.13*dot(L,L))+vec3(.43,.87,1.)*cool;
    // Counter contact for the three place settings and narrow planks.
    float ao=1.;
    if(id>4.5 && id<5.5 && uv.y>1.5) {
        // Tray coordinates stay locked to the ceramic feet for both eyes.
        vec2 d=uv-vec2(5.,2.);
        ao*=.099+.901*smoothstep(.055,.139,length(d));
        ao*=.22+.78*smoothstep(.022,.083,length((d-vec2(-.22,.129))*vec2(.78,1.32)));
        ao*=.35+.65*smoothstep(.045,.102,length(d+vec2(.37,.04)));
    } else if(w.x<-.84 && w.x>-2.35 && w.z>1. && w.z<5.52 && w.y>1. && w.y<1.08) {
        float z=min(abs(w.z-3.16),min(abs(w.z-1.72),abs(w.z-4.67)));
        vec2 d=vec2(w.x+1.27,z);
        ao*=.16+.84*smoothstep(.04,.183,length(d));
        ao*=.35+.65*smoothstep(.02,.105,length(vec2(w.x+1.64,z)));
        ao*=.29+.71*smoothstep(.015,.119,length(vec2(w.x+2.04,mod(w.z-1.39,.42)-.21)));
        if(id>4.5 && id<5.5 && w.y<1.019) {
            ao*=.28+.72*smoothstep(.0,.074,max(abs(w.x+1.39)-.34,z-.228));
            ao*=.59+.41*smoothstep(.0,.006,abs(mod(w.x,.142)-.071));
        }
    }
    // Contact shadows are restricted to the counter and its four display tops.
    if(abs(w.x)>2.31 && abs(w.x)<3.43 && w.y>.948 && w.y<1.029) {
        bool west=w.x<0.;
        bool food=w.z>-4.957;
        float centre=west?(food?-2.17:-6.12):(food?-3.71:-7.44);
        float spacing=west?(food?.814:.774):(food?.795:.811);
        float offset=w.z-centre;
        float dz=offset-spacing*clamp(floor(offset/spacing+.5),-1.,1.);
        float u=abs(w.x);
        if (w.y<.967) {
            vec2 ext=west && !food?vec2(.184,.321):vec2(.372,.347);
            vec2 d=abs(vec2(u-(west?(food?2.87:2.734):(food?2.878:2.894)),dz));
            ao*=.16+.84*smoothstep(.0,.098,length(max(d-ext,vec2(0.))));
        } else if(!west && food && w.y<1.014) {
            float cup=dz-.207*clamp(floor(dz/.207+.5),-1.,1.);
            ao*=.22+.78*smoothstep(.027,.089,length(vec2(u-2.671,cup)));
            ao*=.27+.73*smoothstep(.071,.186,length(vec2(u-2.994,dz)));
        }
    }
    lit=veil((base*(1.+grainFactor)+strength*(shine+vec3(.055,.126,.188)*(.23+rim*1.65)))*ao,ray);
}

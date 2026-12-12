// Offline perspective-correct depth raster. Input is the same decoded vertex/index data as on PICO.
#include <algorithm>
#include <cmath>
#include <cstdint>
using std::min;
using std::max;
struct V { float x,y,z,u,v,r,g,b,alpha; };

static V clip(V a, V b){
    float f = (.015f-a.z)/(b.z-a.z);
    return {a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f,.015f,a.u+(b.u-a.u)*f,a.v+(b.v-a.v)*f,
            a.r+(b.r-a.r)*f,a.g+(b.g-a.g)*f,a.b+(b.b-a.b)*f,a.alpha+(b.alpha-a.alpha)*f};
}

extern "C" void paint(int w,int h,float f,unsigned char* rgba,float* depth,const unsigned char *tex,
                       V *v,const int* idx,int n){
    for (int t=0;t<n;t+=3){
        V tri[] = {v[idx[t]],v[idx[t+1]],v[idx[t+2]]}, p[5];
        int len=0;
        for(int i=0;i<3;i++){
            V a=tri[i],b=tri[(i+1)%3];
            if(a.z>=.015f) p[len++]=a;
            if((a.z>=.015f)!=(b.z>=.015f)) p[len++]=clip(a,b);
        }
        for(int i=0;i<len;i++){
            V& a=p[i];
            a.z=1.f/a.z;
            a.x=w*.5f+f*a.x*a.z;
            a.y=h*.5f-f*a.y*a.z;
        }
        for(int j=2;j<len;j++){
            V a=p[0],b=p[j-1],c=p[j];
            int x0=max(0,int(min({a.x,b.x,c.x}))),x1=min(w-1,int(max({a.x,b.x,c.x})));
            int y0=max(0,int(min({a.y,b.y,c.y}))),y1=min(h-1,int(max({a.y,b.y,c.y})));
            float area=(b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);
            if(std::abs(area)<.00001f) continue;
            for(int y=y0;y<=y1;y++) for(int x=x0;x<=x1;x++){
                float l=((b.x-x)*(c.y-y)-(b.y-y)*(c.x-x))/area;
                float m=((c.x-x)*(a.y-y)-(c.y-y)*(a.x-x))/area;
                float k=1-l-m;
                if(min({l,m,k})<-.00001f) continue;
                l*=a.z; m*=b.z; k*=c.z;
                int i=x+w*y;
                float z=l+m+k;
                if(depth[i]>=z) continue;
                l/=z; m/=z; k/=z;
                int tx=int(2048*(l*a.u+m*b.u+k*c.u));
                int ty=int(2048*(l*a.v+m*b.v+k*c.v));
                float value=tex[tx+2048*ty];
                unsigned char *dst=rgba+4*i;
                if (a.alpha<1 || b.alpha<1 || c.alpha<1) {
                    float opacity=l*a.alpha+m*b.alpha+k*c.alpha;
                    float s[]={a.r*l+b.r*m+c.r*k,a.g*l+b.g*m+c.g*k,a.b*l+b.b*m+c.b*k};
                    for(int ch=0;ch<3;ch++){
                        float mix=s[ch]*opacity+std::pow(dst[ch]/255.f,2.2f)*(1-opacity);
                        dst[ch]=255*std::pow(std::clamp(mix,0.f,1.f),1/2.2f);
                    }
                    continue;
                }
                depth[i]=z;
                dst[0]=value*std::pow(std::clamp(l*a.r+m*b.r+k*c.r,0.f,1.f),1/2.2f);
                dst[1]=value*std::pow(std::clamp(l*a.g+m*b.g+k*c.g,0.f,1.f),1/2.2f);
                dst[2]=value*std::pow(std::clamp(l*a.b+m*b.b+k*c.b,0.f,1.f),1/2.2f);
                dst[3]=255;
            }
        }
    }
}

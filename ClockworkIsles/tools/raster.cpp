// Offline inspection of the exported Spatial buffers. Single-threaded, z-tested perspective UVs.
#include <algorithm>
#include <cmath>
using namespace std;
extern "C" void raster(int w, int h, float* rgb, float* z, unsigned char* atlas,
                       const float* verts, int* indexes, int count, float alpha) {
    for(int i=0;i<count;i+=3) {
        auto a = verts+12*indexes[i], b = verts+12*indexes[i+1], c = verts+12*indexes[i+2];
        if(min({a[2],b[2],c[2]})<=0) continue;
        float u=b[0]-a[0], v=b[1]-a[1], s=c[0]-a[0], t=c[1]-a[1], area=u*t-s*v;
        if(abs(area)<1e-7f) continue;
        int x0=max(0,int(min({a[0],b[0],c[0]}))), x1=min(w-1,int(max({a[0],b[0],c[0]})));
        int y0=max(0,int(min({a[1],b[1],c[1]}))), y1=min(h-1,int(max({a[1],b[1],c[1]})));
        for(int y=y0;y<=y1;++y) for(int x=x0;x<=x1;++x) {
            float dx=x+.5f-a[0],dy=y+.5f-a[1];
            float q=(dx*t-dy*s)/area,r=(dy*u-dx*v)/area,p=1-q-r;
            if(min({p,q,r})<-.000001f) continue;
            p*=a[2];q*=b[2];r*=c[2];
            int k=y*w+x;
            float depth=p+q+r;
            if(z[k]>=depth) continue;
            z[k]=depth;
            auto f=[&](int j){return (p*a[j]+q*b[j]+r*c[j])/depth;};
            float tex=atlas[clamp(int(f(6)*2048),0,2047)+2048*clamp(int(f(7)*1024),0,1023)]/255.f;
            for(int j=0;j<3;++j) {
                float val=f(8+j)*tex*tex;
                float factor=alpha*f(11);
                rgb[k*3+j] = factor*val+(1-factor)*rgb[k*3+j];
            }
        }
    }
}

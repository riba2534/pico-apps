// CPU 预览器，读取和应用相同的三角索引。相机空间近裁剪，线性颜色插值。
#include <algorithm>
#include <array>
#include <cmath>
using namespace std;
using P = array<double,9>;
extern "C" void draw(array<float,9>* points, unsigned* ix, int count, int w, int h, float f,
                     float* depth, float* rgb, float* map, int mw, int mh) {
    // 长球道在近裁面处投影可达数万像素。用双精度避免沟沿窄面深度抖动。
    constexpr double nearPlane=.022;
    auto load=[&](int idx) {
        P p;
        copy_n(points[idx].begin(),9,p.begin());
        return p;
    };
    for(int i=0; i<count; i+=3){
        P poly[5]; int n=0;
        for(int k=0;k<3;k++){
            P a=load(ix[i+k]), b=load(ix[i+(k+1)%3]);
            if(a[2]>=nearPlane)poly[n++]=a;
            if((a[2]>=nearPlane)!=(b[2]>=nearPlane)){
                double t=(nearPlane-a[2])/(b[2]-a[2]);
                for(int j=0;j<9;j++) poly[n][j]=a[j]+t*(b[j]-a[j]);
                n++;
            }
        }
        for(int k=0;k<n;k++){
            auto& p=poly[k]; p[2]=1/p[2];
            p[0]=w*.5f+f*p[0]*p[2]; p[1]=h*.5f-f*p[1]*p[2];
            for(int j=3;j<9;j++)p[j]*=p[2];
        }
        for(int k=2;k<n;k++){
            auto a=poly[0],b=poly[k-1],c=poly[k];
            int x0=max(0,(int)ceil(min({a[0],b[0],c[0]}))), x1=min(w-1,(int)max({a[0],b[0],c[0]}));
            int y0=max(0,(int)ceil(min({a[1],b[1],c[1]}))), y1=min(h-1,(int)max({a[1],b[1],c[1]}));
            double s=(b[0]-a[0])*(c[1]-a[1])-(b[1]-a[1])*(c[0]-a[0]);
            if(fabs(s)<1e-7f)continue;
            for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
                double v=((x-a[0])*(c[1]-a[1])-(y-a[1])*(c[0]-a[0]))/s;
                double t=((y-a[1])*(b[0]-a[0])-(x-a[0])*(b[1]-a[1]))/s;
                double u=1-v-t;
                if(min({u,v,t})<-1e-9)continue;
                int j=y*w+x;
                auto mix=[&](int i){return u*a[i]+v*b[i]+t*c[i];};
                float z=mix(2);
                if(z<=depth[j])continue;
                depth[j]=z;
                int mx=clamp(int(mix(3)*mw/z),0,mw-1),my=clamp(int(mix(4)*mh/z),0,mh-1);
                float alpha=mix(8)/z;
                for(int l=0;l<3;l++){
                    float& dst=rgb[3*j+l];
                    dst+=alpha*(mix(l+5)/z*map[3*(my*mw+mx)+l]-dst);
                }
            }
        }
    }
}

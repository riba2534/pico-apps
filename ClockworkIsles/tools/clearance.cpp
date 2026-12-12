// Inter-part crossings only. Coincident mating surfaces and tangential contact are allowed.
// Units in mm, tri coordinates read from the same exported float buffer as the game.
#include <algorithm>
#include <array>
#include <cmath>
#include <vector>

struct Vec {
    double x,y,z;
    double at(int i) const { return i==0 ? x : i==1 ? y : z; }
    Vec operator-(Vec b) const { return {x-b.x,y-b.y,z-b.z}; }
    Vec cross(Vec b) const { return {y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x}; }
    double dot(Vec b) const { return x*b.x+y*b.y+z*b.z; }
};
struct Box {
    double lo[3]={1e6,1e6,1e6},hi[3]={-1e6,-1e6,-1e6};
    void add(Vec a) {
        for (int k=0;k<3;k++) {
            lo[k]=std::min(lo[k],a.at(k));
            hi[k]=std::max(hi[k],a.at(k));
        }
    }
    bool overlaps(const Box &b) const {
        for(int k=0;k<3;k++) if (hi[k]<b.lo[k] || lo[k]>b.hi[k]) return false;
        return true;
    }
};
struct Face {
    Vec p[3];
    Box box;
    bool intersects(Vec a, Vec b) const {
        Vec d=b-a,e=p[1]-p[0],f=p[2]-p[0],s=a-p[0],h=d.cross(f),q=s.cross(e);
        double det=e.dot(h);
        if(std::abs(det)<1e-10) return false;
        double u=s.dot(h)/det, v=d.dot(q)/det, t=f.dot(q)/det;
        if(u<=.00001 || v<=.00001 || u+v>=.99999 || t<=0 || t>=1) return false;
        Vec n=e.cross(f);
        double travel=std::abs(d.dot(n))*std::min(t,1-t);
        return travel*travel>n.dot(n)*.0001;
    }
};
extern "C" int crosses(const Vec *a,int count,const Vec *b,int size,double* point) {
    Box all;
    std::vector<Face> group(size);
    for(int i=0;i<size;i++) for(int j=0;j<3;j++) {
        Vec v=b[i*3+j];
        all.add(v);
        group[i].p[j]=v;
        group[i].box.add(v);
    }
    for(int i=0;i<count;i++) {
        Face one;
        for(int j=0;j<3;j++) {
            one.p[j]=a[i*3+j];
            one.box.add(one.p[j]);
        }
        if (!one.box.overlaps(all)) continue;
        for (const auto& two : group) {
            if (!one.box.overlaps(two.box)) continue;
            for(int j=0;j<3;j++) {
                if(one.intersects(two.p[j],two.p[(j+1)%3]) || two.intersects(one.p[j],one.p[(j+1)%3])) {
                    for(int k=0;k<3;k++) point[k]=two.p[j].at(k);
                    return 1;
                }
            }
        }
    }
    return 0;
}

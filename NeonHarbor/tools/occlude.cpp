// Serial, short-range visibility bake. Runs on authored geometry only, never on the headset.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>

struct Vec {
    float x, y, z;
    float axis(int i) const { return i==0 ? x : i==1 ? y : z; }
    Vec operator+(Vec v) const { return {x+v.x,y+v.y,z+v.z}; }
    Vec operator-(Vec v) const { return {x-v.x,y-v.y,z-v.z}; }
    Vec operator*(float k) const { return {x*k,y*k,z*k}; }
    float dot(Vec v) const { return x*v.x + y*v.y + z*v.z; }
    Vec cross(Vec v) const { return {y*v.z-z*v.y,z*v.x-x*v.z,x*v.y-y*v.x}; }
    Vec normalized() const { return *this * (1.f/std::sqrt(dot(*this))); }
};
struct Header { uint32_t id, vertices, indices; Vec lo, hi; };
struct Vertex { Vec p, n; float id, data; Vec rgb; float alpha; };
static_assert(sizeof(Header)==36 && sizeof(Vertex)==48);
struct Tri {
    Vec a, b, c;
    Vec center() const { return a+(b+c)*(1.f/3); }
};
struct Bounds {
    Vec lo={1e4f,1e4f,1e4f}, hi={-1e4f,-1e4f,-1e4f};
    int first, last, left=-1, right=-1;
    void grow(Vec p) {
        lo={std::min(lo.x,p.x),std::min(lo.y,p.y),std::min(lo.z,p.z)};
        hi={std::max(hi.x,p.x),std::max(hi.y,p.y),std::max(hi.z,p.z)};
    }
};
std::vector<Tri> faces;
std::vector<Bounds> tree;

int split(int first,int last) {
    Bounds box;
    box.first=first; box.last=last;
    for (int i=first;i<last;i++) {
        const auto &t=faces[i];
        box.grow(t.a); box.grow(t.a+t.b); box.grow(t.a+t.c);
    }
    const int id=tree.size();
    tree.push_back(box);
    if (last-first>8) {
        Vec d=box.hi-box.lo;
        int axis=d.x>d.y ? 0 : 1;
        if(d.z>d.axis(axis)) axis=2;
        const int mid=(first+last)/2;
        std::nth_element(faces.begin()+first,faces.begin()+mid,faces.begin()+last,[axis](const Tri &a,const Tri &b) {
            return a.center().axis(axis)<b.center().axis(axis);
        });
        tree[id].left=split(first,mid);
        tree[id].right=split(mid,last);
    }
    return id;
}

bool blocked(int id,Vec o,Vec d,Vec inv,float limit) {
    const auto &node=tree[id];
    float l=.001f,h=limit;
    for (int j=0;j<3;j++) {
        float a=(node.lo.axis(j)-o.axis(j))*inv.axis(j);
        float b=(node.hi.axis(j)-o.axis(j))*inv.axis(j);
        l=std::max(l,std::min(a,b)); h=std::min(h,std::max(a,b));
        if(l>h) return false;
    }
    if(node.left>=0) return blocked(node.left,o,d,inv,limit) || blocked(node.right,o,d,inv,limit);
    for(int i=node.first;i<node.last;i++) {
        const auto &t=faces[i];
        const Vec p=d.cross(t.c), a=o-t.a;
        float det=p.dot(t.b);
        if(std::abs(det)<1e-10f) continue;
        float u=a.dot(p)/det;
        if(u<0 || u>1) continue;
        const Vec b=a.cross(t.b);
        float v=d.dot(b)/det;
        if(v<0 || v+u>1) continue;
        const float depth=t.c.dot(b)/det;
        if(depth>.001f && depth<limit) return true;
    }
    return false;
}

float exposure(Vec p,Vec n) {
    const Vec x=n.cross(std::abs(n.y)<.88f ? Vec{0,1,0} : Vec{1,0,0}).normalized();
    const Vec y=x.cross(n);
    int hits=0;
    constexpr int rays=20;
    static const auto reciprocal=[](float d) {return 1.f/(std::abs(d)<1e-7f ? 1e-7f : d);};
    for(int k=0;k<rays;k++) {
        float r=std::sqrt((k+.5f)/rays);
        float a=2.3999632f*k;
        Vec d=x*(r*std::cos(a))+y*(r*std::sin(a))+n*std::sqrt(1-r*r);
        Vec inv={reciprocal(d.x),reciprocal(d.y),reciprocal(d.z)};
        hits+=blocked(0,p+n*.003f,d,inv,.16f+.233f*(k%4));
    }
    return .22f+.78f*std::pow(1.f-float(hits)/rays,1.48f);
}

int main(int argc,char **argv) {
    if(argc!=2) {
        std::cerr << "Usage: occlude PROXY_DIRECTORY (see city.py --proxies)\n";
        return 1;
    }
    std::ifstream list("city.txt");
    std::string name, material, motion;
    int detail;
    struct Mesh { std::string file; std::vector<Vertex> vertices; };
    std::vector<Mesh> meshes;
    while(list>>name>>material>>motion>>detail) {
        if(material!="Surface" || motion!="fixed" || name=="dome" || name=="horizon") continue;
        auto &mesh=meshes.emplace_back();
        mesh.file=name+".nh";
        std::ifstream input(mesh.file,std::ios::binary);
        Header h;
        if(!input.read((char*)&h,sizeof(h)) || h.id!=0x3230484e || h.vertices>200000 || h.indices>900000) return 1;
        mesh.vertices.resize(h.vertices);
        if(!input.read((char*)mesh.vertices.data(),sizeof(Vertex)*h.vertices)) return 1;
        // Only the two dining batches use separate shadow casters. Every rendered
        // vertex still receives its own normal-based bake.
        std::vector<Vertex> proxy;
        const bool coarse=name=="shop" || name=="galley";
        if(coarse) {
            input.close();
            input.open(std::string(argv[1])+"/"+mesh.file,std::ios::binary);
            if(!input.read((char*)&h,sizeof(h)) || h.id!=0x3230484e || h.vertices>200000 || h.indices>900000) return 1;
            proxy.resize(h.vertices);
            if(!input.read((char*)proxy.data(),sizeof(Vertex)*proxy.size())) return 1;
        }
        const auto &caster=coarse ? proxy : mesh.vertices;
        std::vector<uint32_t> indices(h.indices);
        input.read((char*)indices.data(),4*h.indices);
        if(!input || h.indices%3) return 1;
        for(size_t i=0;i<indices.size();i+=3) {
            Vec a=caster.at(indices[i]).p;
            const auto &v=caster.at(indices[i+1]);
            if(v.id>=8 || a.y>17) continue;
            faces.push_back({a,v.p-a,caster.at(indices[i+2]).p-a});
        }
    }
    if(faces.empty()) return 1;
    split(0,faces.size());
    size_t count=0;
    for(auto &mesh:meshes) {
        for(auto &v:mesh.vertices) {
            if(v.id>=8 || v.p.y>17) continue;
            v.rgb=v.rgb*exposure(v.p,v.n);
            count++;
        }
        std::fstream out(mesh.file,std::ios::binary|std::ios::in|std::ios::out);
        out.seekp(sizeof(Header));
        if(!out.write((char*)mesh.vertices.data(),sizeof(Vertex)*mesh.vertices.size())) return 1;
    }
    std::cout << "Baked " << count << " vertices against " << faces.size() << " static triangles.\n";
}

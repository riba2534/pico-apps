// 离线检查应用实际使用的网格。单线程深度缓冲，近裁剪和透视校正。
// 由 tools/preview.py 编译并调用。
#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>
using namespace std;
struct V {
    float x,y,z;
    V operator+(V b) const{return {x+b.x,y+b.y,z+b.z};}
    V operator-(V b) const{return {x-b.x,y-b.y,z-b.z};}
    V operator*(float t) const{return {x*t,y*t,z*t};}
    V operator*(V b) const{return {x*b.x,y*b.y,z*b.z};}
    float dot(V b) const{return x*b.x+y*b.y+z*b.z;}
    V cross(V b) const{return {y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x};}
    V normal() const{return *this*(1/sqrt(dot(*this)));}
    V turn(float yaw,float pitch,float roll) const{
        float a=cos(roll)*x-sin(roll)*y, b=sin(roll)*x+cos(roll)*y;
        float c=cos(pitch)*z+sin(pitch)*b;
        return {cos(yaw)*a+sin(yaw)*c,cos(pitch)*b-sin(pitch)*z,cos(yaw)*c-sin(yaw)*a};
    }
};
struct Vertex { V p,n;float u,v; V rgb;float alpha; };
struct Pose {
    V at={},q={};
    float w=1;
    V rotate(V v) const {
        V b=q.cross(v)*2;
        return v+b*w+q.cross(b);
    }
    void read(istream& file){file>>at.x>>at.y>>at.z>>q.x>>q.y>>q.z>>w;}
};
struct Header {char magic[4],texture[12];unsigned nv,ni;V low,hi;};
struct Texture {
    int w,h;
    vector<unsigned char> tex;
    void read(string name){
        ifstream in(name+".ppm",ios::binary);
        string mark;
        int mx;
        in>>mark>>w>>h>>mx;
        assert(mark=="P6"&&mx==255);
        in.get();
        tex.resize(w*h*3);
        in.read((char*)tex.data(),tex.size());
        assert(in);
    }
    V at(float u,float v){
        int i=clamp(int(v*h),0,h-1)*w+clamp(int(u*w),0,w-1);
        auto p=&tex[3*i];return {float(*p),float(p[1]),float(p[2])};
    }
};
const int W=3840,H=2160;
vector<V> color(W*H);
vector<float> depth(W*H);
V eye,rightAxis,up,look;
float lens;
Texture texture;
bool gauze=false;
bool translucent=false;
void raster(Vertex a,Vertex b,Vertex c){
    for(auto v:{&a,&b,&c}){
        auto& p=v->p;
        p={W*.5f+lens*p.x/p.z,H*.5f-lens*p.y/p.z,1.f/p.z};
    }
    V s=a.p,t=b.p,u=c.p;
    int left=max(0,int(min({s.x,t.x,u.x}))),top=max(0,int(min({s.y,t.y,u.y})));
    int right=min(W-1,int(max({s.x,t.x,u.x}))),bottom=min(H-1,int(max({s.y,t.y,u.y})));
    float d=(t.x-s.x)*(u.y-s.y)-(u.x-s.x)*(t.y-s.y);
    if(abs(d)<.001) return;
    for(int y=top;y<=bottom;y++) for(int x=left;x<=right;x++){
        float i=x+.5f-s.x,j=y+.5f-s.y;
        float m=(i*(u.y-s.y)-j*(u.x-s.x))/d,n=((t.x-s.x)*j-(t.y-s.y)*i)/d,l=1-m-n;
        if(l<0||m<0||n<0) continue;
        l*=s.z;m*=t.z;n*=u.z;
        float z=l+m+n;
        int k=y*W+x;
        if(z<=depth[k])continue;
        l/=z;m/=z;n/=z;
        V q=a.rgb*l+b.rgb*m+c.rgb*n;
        V sample=texture.at(a.u*l+b.u*m+c.u*n,a.v*l+b.v*m+c.v*n);
        float alpha=translucent?.28f:(gauze?sample.x/255:a.alpha);
        V rgb=(gauze?V{255,255,255}:sample)*V{powf(q.x,.45455f),powf(q.y,.45455f),powf(q.z,.45455f)};
        color[k]=color[k]*(1-alpha)+rgb*alpha;
        if(!translucent)depth[k]=z;
    }
}
void clip(Vertex a,Vertex b,Vertex c){
    Vertex poly[5],prev=c;
    int n=0;
    for(auto now:{a,b,c}){
        constexpr float near=.025;
        if((now.p.z<near)!=(prev.p.z<near)){
            float t=(near-prev.p.z)/(now.p.z-prev.p.z);
            Vertex v=prev;
            v.p=prev.p+(now.p-prev.p)*t;
            v.u+=(now.u-prev.u)*t;v.v+=(now.v-prev.v)*t;
            v.rgb=prev.rgb+(now.rgb-prev.rgb)*t;
            poly[n++]=v;
        }
        if(now.p.z>=near)poly[n++]=now;
        prev=now;
    }
    for(int i=2;i<n;i++)raster(poly[0],poly[i-1],poly[i]);
}
void model(string name,V pos={},float yaw=0,float pitch=0,float roll=0,float scale=1,Pose orientation={}){
    gauze=name=="gauze";
    ifstream in(name+".bay",ios::binary);
    Header h;
    in.read((char*)&h,sizeof h);
    assert(in&&string(h.magic,4)=="BAY1"&&h.nv<1000000);
    texture.read(h.texture);
    vector<Vertex> v(h.nv);
    vector<unsigned> idx(h.ni);
    in.read((char*)v.data(),v.size()*sizeof(Vertex));
    in.read((char*)idx.data(),idx.size()*4);
    assert(in);
    for(auto& a:v){
        V x=orientation.rotate(a.p.turn(yaw,pitch,roll))*scale+pos-eye;
        a.p={x.dot(rightAxis),x.dot(up),x.dot(look)};
    }
    for(unsigned i=0;i<h.ni;i+=3)clip(v.at(idx[i]),v.at(idx[i+1]),v.at(idx[i+2]));
}
void camera(string name,V at,V target,float fov,V bat,V angle,V ball,bool action=false,Pose *motion=nullptr,bool fade=false){
    fill(depth.begin(),depth.end(),0.f);fill(color.begin(),color.end(),V{});
    eye=at;look=(target-eye).normal();rightAxis=look.cross({0,1,0}).normal();up=rightAxis.cross(look);
    lens=W*.5f/tan(fov*.00872664626);
    for(auto part:{"floor","surface","table","hall","truss","air","tide"})model(part);
    model("ferry",{5,-1,-17});
    for(auto part:{"blade","grip"}){
        if(motion){
            for(int i=fade?1:0;i<2;i++)model(part,motion[i].at,0,0,0,1,motion[i]);
        }else{
            model(part,bat,angle.x,angle.y,angle.z);
            model(part,{-.18,1.02,-1.54},3.14159,.12,.8);
        }
    }
    model("ball",ball,0,0,0,1,motion?motion[2]:Pose{});
    if(action){
        for(int i=1;i<=5;i++)model("spark",ball+V{-.017f*i,.031f*i,.072f*i},0,0,0,1-i*.14f);
        model("target",{.32,.761,-.95});
        model("splash",{ball.x,.762,ball.z});
    }
    model("shadow",{ball.x,abs(ball.z)<1.37?.7606f:.001f,ball.z});
    float dx=max(.0f,abs(eye.x)-.89f),dy=eye.y-.84f;
    model(dx*dx+dy*dy+eye.z*eye.z<1.12?"weave":"gauze");
    if(fade){
        translucent=true;
        for(auto part:{"blade","grip"})model(part,motion[0].at,0,0,0,1,motion[0]);
        translucent=false;
    }
    ofstream out(name+".ppm",ios::binary);
    out<<"P6\n"<<W<<" "<<H<<"\n255\n";
    for(auto c:color)for(float v:{c.x,c.y,c.z})out.put(char(clamp(int(v),0,255)));
}
int main(){
    camera("serve",{0,1.51,1.93},{0,.99,.33},99,{.27,1.19,1.48},{-.44,-.17,.69},{-.095,1.24,1.52});
    camera("cloth",{1.21,1.079,.481},{.756,.838,.022},65,{.98,.921,.203},{.17,-.24,-.62},{.623,.781,.14});
    camera("return",{.64,1.064,-1.61},{.28,.894,-.63},75,{.14,1.08,1.38},{-.48,-.12,.69},{.314,.78,-.938},true);
    camera("roof",{-2.29,1.38,2.14},{.49,1.86,-.1},98,{.18,1.03,1.48},{-.35,0,.69},{-.092,1.18,1.43});
    camera("under",{1.21,.51,.46},{.71,.575,.07},74,{1,1.2,1.4},{},{.12,1.1,1.5});
    camera("foot",{.94,.18,1.48},{.55,.14,.97},67,{1,1.2,1.4},{},{.12,1.1,1.5});
    ifstream data("replay.txt");
    int frame;
    while(data>>frame){
        Pose motion[3];
        for(auto& m:motion)m.read(data);
        bool fade=false;
        data>>fade;
        assert(data);
        V at={0,1.51,1.93};
        V target=motion[2].at;
        camera("eye"+to_string(frame),at,{0,.99,.33},99,{},{},target,false,motion,fade);
        if(frame==94||frame==99||frame==102||frame==155)
            camera("detail"+to_string(frame),at,target,frame==155?56:22,{},{},target,false,motion,fade);
    }
}

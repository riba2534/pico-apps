#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5", "pillow==13.0.0", "scipy==1.18.1"]
# ///
"""按原调色板四倍采样，输出带标准 sRGB 标记的透明图层及合成预览。"""
import sys
from pathlib import Path
import numpy as np
from PIL import Image,PngImagePlugin
from scipy.ndimage import distance_transform_edt

root=Path(__file__).resolve().parents[1]/'app/src/main/res'
out=Path(sys.argv[1])
out.mkdir(exist_ok=True,parents=True)
names=['icon_bg','icon_fg2','icon_fg3']
art=[Image.new('RGBA',(1024,1024)) for _ in names]

# Display P3 与 sRGB 共用 D65 白点和传递函数。由原色坐标求线性 RGB 到 XYZ 的矩阵。
def rgb_to_xyz(primaries):
    x,y=np.array(primaries).T
    xyz=np.array([x,y,1-x-y])/y
    white=np.array([.3127,.3290,.3583])/.3290
    return xyz*np.linalg.solve(xyz,white)

p3=rgb_to_xyz([(.680,.320),(.265,.690),(.150,.060)])
srgb=rgb_to_xyz([(.640,.330),(.300,.600),(.150,.060)])
to_srgb=np.linalg.solve(srgb,p3)

def export(img,draft,resource):
    # 直通透明度。仅转换非预乘颜色，在目标色域边界裁切，最后量化。
    rgba=np.array(img)
    for row in range(0,len(rgba),32):
        rgb=rgba[row:row+32,:,:3]
        x=rgb/255.
        linear=np.where(x<=.04045,x/12.92,((x+.055)/1.055)**2.4)
        y=(linear@to_srgb.T).clip(0,1)
        rgb[:]=np.rint(255*np.where(y<=.0031308,12.92*y,1.055*y**(1/2.4)-.055))
    info=PngImagePlugin.PngInfo()
    info.add(b'sRGB',b'\x01')  # 相对比色
    Image.fromarray(rgba).save(out/draft,pnginfo=info)
    (root/resource).write_bytes((out/draft).read_bytes())

def grad(a,b,t):
    return np.array(a,'f')+t.clip(0,1)[...,None]*np.subtract(b,a,dtype='f')

def rectangle(u,v,w,h,r):
    x=np.maximum(0,abs(u)-w+r)
    y=np.maximum(0,abs(v)-h+r)
    return np.hypot(x,y)-r

# 图案按拍头、手柄和跃出的一颗球组成，背景大圆的中心为 (512,512)。
for row in range(0,1024,32):
    y,x=np.mgrid[row*4:(row+32)*4,0:4096].astype('f')/4+.125
    body=np.hypot(x-512,y-512)<=512
    def layer(i,rgb,mask):
        rgba=np.concatenate((rgb.clip(0,255),((body&mask)*255)[...,None]),axis=2)
        strip=Image.fromarray(rgba.astype('uint8')).resize((1024,32),Image.Resampling.BOX)
        art[i].paste(strip,(0,row))
    bg=grad((6,54,86),(0,135,153),y/512)
    bg+=grad((0,0,0),(64,94,49),(y-512)/512)
    layer(0,bg,body)
    u=.78*(x-444)-.6258*(y-446)
    v=.6258*(x-444)+.78*(y-446)
    h=rectangle(u,v-307,58,160,28)
    handle=grad((247,213,145),(255,171,81),v/460)
    handle[abs(u)<18]=[31,58,83]
    handle[(abs(u)<32)&(abs(u)>25)]=[183,81,49]
    handle+=np.exp(-abs(h+4)/5)[...,None]*29
    handle[h>-2]=[197,103,53]
    rim=np.hypot(u,v*.95)
    wood=np.hypot(u,(v-16)*.95)
    shape=(h<0)|(wood<230)|(rim<230)
    rgb=np.where((wood<230)[...,None],[250,187,99],handle)
    rgb[(wood<223)&(wood>218)]=[168,59,37]
    face=grad((245,53,71),(255,147,89),(y-208)/490)
    face+=np.exp(-abs(rim-224)/5)[...,None]*37
    face-=np.exp(-abs(rim-231)/2)[...,None]*45
    face+=np.exp(-((x-330)**2+(y-330)**2)/19347)[...,None]*28
    # 三道弯曲的潮纹，圆角端帽。
    for k in range(3):
        dx=x-466
        wave=y-507-27*k-13*np.sin((dx+29)*.025)
        band=np.hypot(np.maximum(abs(dx)-101+k*15,0),wave)<7
        face[band]=[255,246,199]
    rgb=np.where((rim<230)[...,None],face,rgb)
    layer(1,rgb,shape)
    a,b=(x-725)/93,(y-339)/93
    z=np.sqrt(np.maximum(0,1-a*a-b*b))
    ball=grad((132,187,230),(255,255,253),.27+.59*z-.4*b-.15*a)
    ball+=np.exp(-(z/.22)**2)[...,None]*31
    layer(2,ball,z>0)

preview=Image.new('RGBA',(1024,1024))
for i,(name,img) in enumerate(zip(names,art)):
    export(img,name+'.png',f'drawable/icon_3d_layer_{i}.png')
    # 与同仓 PICO 资源一致，外侧为零，从边界向内每像素约 8 级。
    alpha=np.asarray(img.getchannel('A'),dtype='f')
    mask=alpha>100
    signed=distance_transform_edt(mask)-distance_transform_edt(~mask)
    dist=np.clip((signed-1+np.minimum(1,alpha/200)*.5)*8,0,255).astype('uint8')
    Image.fromarray(np.repeat(dist[...,None],4,axis=2)).save(root/'drawable'/f'icon_3d_sdf_{i}.png')
    preview=Image.alpha_composite(preview,img)
export(preview,'icon_preview.png','mipmap-xxxhdpi/ic_spatial_launcher.png')

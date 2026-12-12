#!/usr/bin/env -S uv run python3
"""Analytical brass escapement and enamel rosette. Draw in Display P3, export sRGB."""
from pathlib import Path
import numpy as np
from PIL import Image
from PIL.PngImagePlugin import PngInfo

dest = Path(__file__).resolve().parents[1]/"design/assets/app-icon"
dest.mkdir(exist_ok=True, parents=True)
layers = [np.zeros((1024,1024,4),dtype=np.uint8) for _ in range(3)]


def save_srgb(name,image):
    # Linear Display P3 to linear sRGB via XYZ, both with a D65 white point.
    transform = np.array([[1.224940176, -.224940176, 0],
                          [-.042056955, 1.042056955, 0],
                          [-.019637555, -.078636046, 1.098273601]])
    rgba = np.array(image)
    for block in np.split(rgba,32):
        rgb = block[:,:,:3]/255.
        linear = np.where(rgb<=.04045,rgb/12.92,((rgb+.055)/1.055)**2.4)
        linear = np.clip(linear @ transform.T,0,1)
        rgb = np.where(linear<=.0031308,linear*12.92,1.055*linear**(1/2.4)-.055)
        block[:,:,:3] = np.rint(rgb*255)
    metadata = PngInfo()
    metadata.add(b"sRGB",b"\x01")  # relative colorimetric
    Image.fromarray(rgba).save(dest/(name+".png"),pnginfo=metadata)


def rounded_rect(x,y,w,h,b):
    u,v = abs(x)-w+b,abs(y)-h+b
    return np.hypot(np.maximum(0,u),np.maximum(0,v))+np.minimum(np.maximum(u,v),0)-b


def hue(x,a,b):
    return np.array(a,np.float32) + np.clip(x,0,1)[:,:,None]*(np.subtract(b,a,dtype=np.float32))


for offset in range(0,1024,16):
    y,x = np.indices((64,4096),dtype=np.float32)
    x,y = x*.25-511.875, y*.25-511.875+offset
    d = np.hypot(x,y)
    theta = np.arctan2(x,y)

    def paint(index,distance,color):
        rgba = np.zeros((*x.shape,4),np.float32)
        a = distance<=0
        rgba[:,:,:3] = np.clip(color,0,255)*a[:,:,None]
        rgba[:,:,3] = a
        p = rgba.reshape(16,4,1024,4,4).mean((1,3))
        p[:,:,:3] /= np.maximum(.001,p[:,:,3:])
        p[:,:,3] *= 255
        layers[index][offset:offset+16] = np.round(p).astype(np.uint8)

    # R01 neutral reference anchors. Hue of the two foreground materials belongs to the workshop.
    paint(0,d-512,hue((y+512)/1024,(27,29,33),(37,40,49)))
    a = (theta+np.pi/12)%(np.pi/6)-np.pi/12
    teeth = rounded_rect(d*np.sin(a),d*np.cos(a)-306,44,51,15)
    gear = np.maximum(np.minimum(teeth,d-298),212-d)
    reflection = .5+.33*np.cos(2*theta+.7)+.29*np.sin(4*theta-1.8)
    base = hue(.28+reflection*.64+y*.00055,(184,79,22),(255,217,99))
    gy,gx = np.gradient(gear)
    rim = np.clip(1+gear/13,0,1)
    base += ((gx+gy)*-310*rim+62*np.exp(-((gear+9)/4)**2)+32*np.cos(d/5)*np.exp(-((d-290)/9)**2))[:,:,None]
    paint(1,gear,base)
    a = (theta+np.pi/6)%(np.pi/3)-np.pi/6
    u,v = d*np.sin(a),d*np.cos(a)-127
    petal = (np.hypot(u/66,v/125)-1)*79
    acrylic = hue(.56+y/610-u/163,(0,100,126),(59,254,216))
    acrylic += (np.exp(-((petal+8)/6)**2)*67 - np.clip(1+petal/7,0,1)*35
                + np.exp(-((u+34)/22)**2-((v-41)/48)**2)*69)[:,:,None]
    hub = hue(.49+.4*np.cos(2*theta+.3),(186,74,14),(255,236,137))
    hub += (np.exp(-((d-66)/3)**2)*120)[:,:,None]
    pearl = hue(.46-y/89,(243,77,34),(255,200,93))
    pearl += (130*np.exp(-((x+14)**2+(y+19)**2)/142))[:,:,None]
    paint(2,np.minimum(petal,d-71),np.where((d<48)[:,:,None],pearl,np.where((d<71)[:,:,None],hub,acrylic)))

composite = Image.new("RGBA",(1024,1024))
for name,p in zip(("icon_bg","icon_fg2","icon_fg3"),layers):
    img = Image.fromarray(p)
    save_srgb(name,img)
    # Preserve the original composite before clipping out-of-gamut colours.
    composite = Image.alpha_composite(composite,img)
save_srgb("icon_preview",composite)

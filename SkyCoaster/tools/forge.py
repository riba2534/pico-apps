#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["pillow==13.0.0", "scipy==1.18.1"]
# ///
"""Original alpine badge, brushed surface atlas and mono stems. Run from any cwd."""
from pathlib import Path
import wave
import numpy as np
from scipy.ndimage import distance_transform_edt, gaussian_filter
from scipy.signal import butter, sosfilt
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1] / 'app/src/main'
assets = root / 'assets'
assets.mkdir(exist_ok=True)
rng = np.random.default_rng(305)
n = 1024
y, x = np.indices((n, n))/n
bg = np.zeros((n,n,4), dtype=np.uint8)
bg[:,:,:3] = np.stack([12+41*y,54+167*y,139+108*y], axis=2)
bg[:,:,3] = np.clip(512-np.hypot(x-.5,y-.5)*1024,0,1)*255
sky = Image.fromarray(bg)
d = ImageDraw.Draw(sky)
for i in range(166,0,-1):
    d.ellipse((608-i,380-i,608+i,380+i),fill=(255,230-i//2,135-i//2,255))
d.polygon([(85,637),(354,284),(575,593),(741,379),(925,650),(488,804)],'#bdf8ff')
d.polygon([(354,284),(291,504),(438,436),(567,602)],'#ffffff')
d.polygon([(741,379),(710,552),(792,498),(878,631)],'#ffffff')
fg = Image.new('RGBA',(n,n))
pen = ImageDraw.Draw(fg)
def rail(t,side=0):
    # Project the ties across the same normal section as the tubular rims.
    x=521+170*np.sin(4.7*t)
    y=835-480*t-99*np.sin(t*np.pi)
    dx=799*np.cos(4.7*t)
    dy=-480-99*np.pi*np.cos(t*np.pi)
    off=side*(128-83*t)/np.hypot(dx,dy)
    return round(x-dy*off),round(y+dx*off)
for i in range(10,-1,-1):
    t=(i/10)**.81
    pen.line([rail(t,-1),rail(t,1)],'#21335d',32-i)
    pen.line([rail(t,-1),rail(t,1)],'#78e4f5',17-i)
for side in (-1,1):
    path=[rail(t,side) for t in np.linspace(0,1,300)]
    for offset,color,width in [(12,'#122957',41),(0,'#ff542a',34),(-9,'#ffaf50',19),(-14,'#fff7ca',8)]:
        pen.line([(u,v+offset) for u,v in path],color,width,joint='curve')
folder=root/'res/drawable'
for index,layer in enumerate([sky,fg]):
    layer.save(folder/f'icon_3d_layer_{index}.png')
    mask=np.asarray(layer.getchannel('A'))>127
    distance=distance_transform_edt(mask)-distance_transform_edt(~mask)
    sdf=Image.fromarray((255*np.clip(distance/28,0,1)).astype('uint8'))
    Image.merge('RGBA',[sdf]*4).save(folder/f'icon_3d_sdf_{index}.png')
Image.alpha_composite(sky,fg).save(root/'res/mipmap-xxxhdpi/ic_spatial_launcher.png')

# Four vertical tile ranges keep the palette independent of the renderer's V convention.
n=256
y,x=np.indices((n,n))/n
grain=rng.normal(size=(n,n))
wood=np.sin(100*x+2*np.sin(13*y+4*x)+5*np.sin(6*x)+gaussian_filter(grain,2))
brushed=gaussian_filter(grain,(.32,7))
diamond=np.sin(80*np.pi*x)*np.sin(80*np.pi*y)
heights=[grain*.035,brushed*.27,wood*.12+grain*.04,diamond*.12+grain*.03]
fields=[246+grain*3,222+brushed*80,208+wood*25+grain*8,213+diamond*15+grain*8]
def strip(values):
    return np.concatenate(values,axis=1)
def gray(name,data):
    Image.fromarray(np.clip(data,0,255).astype('uint8')).convert('RGB').save(assets/(name+'.png'))
gray('surface',strip(fields))
gray('metal',strip([np.full_like(x,v) for v in (64,218,4,6)]))
gray('rough',strip([np.full_like(x,v) for v in (87,63,180,206)])+strip(heights)*92)
dy,dx=np.gradient(strip(heights))
normal=np.stack([-dx,-dy,np.ones_like(dx)],axis=2)
normal/=np.linalg.norm(normal,axis=2,keepdims=True)
Image.fromarray((normal*127+128).astype('uint8')).save(assets/'normal.png')

# Continuous ridged granite, pine, rippled water and veined basalt. The edge bands
# taper to a common value so adjacent trapezoids need no duplicated UV border.
n=512
y,x=np.indices((n,n))/n
def noise2(sx,sy):
    field=gaussian_filter(rng.normal(size=(n,n)),(sy,sx),mode='wrap')
    return field/field.std()
broad=noise2(21,28)
stone=noise2(3,13)
faults=np.abs(np.sin(14*x+7*y+broad*.91+stone*.15))
shale=227+10*broad+11*stone+6*noise2(1,3)-37*np.exp(-24*faults)
leaf=221+15*noise2(13,10)+8*noise2(1,6)+8*noise2(2,1)
glint=noise2(11,1.2)
wake=231+9*noise2(32,7)+7*glint+26*np.maximum(glint-1.76,0)
basalt=193+19*stone+12*broad+9*noise2(1,1)-52*np.exp(-14*faults)
rim=np.clip(22*np.minimum.reduce((x,1-x,y,1-y))-.6,0,1)
gray('landscape',strip([224+rim*(a-224) for a in [shale,leaf,wake,basalt]]))

rate=24000
def sound(name, seconds, source, loop=False):
    time=np.arange(int(rate*seconds))/rate
    signal=source(time)
    signal*=np.minimum(1,np.minimum(time,seconds-time)*250)
    if not loop:
        signal*=np.exp(-time*3/seconds)
    with wave.open(str(assets/(name+'.wav')),'wb') as out:
        out.setparams((1,2,rate,0,'NONE','NONE'))
        out.writeframes((signal*28000/max(abs(signal))).astype('<i2').tobytes())
def noise(t,lo,hi):
    return sosfilt(butter(3,[lo,hi],fs=rate,btype='band',output='sos'),rng.normal(size=len(t)))
def tone(t,f):
    return np.sin(t*2*np.pi*f)
sound('wind',4,lambda t: noise(t,130,1300)*(.85+.15*tone(t,1)),True)
sound('surge',4,lambda t: noise(t,650,4800)*(.7+.25*tone(t,.5)),True)
sound('wheel',3,lambda t: noise(t,42,330)+.09*tone(t,82)+.045*tone(t,161),True)
sound('lift',2,lambda t: (noise(t,490,2700)+.23*tone(t,780))*np.exp(-35*(t%.125)),True)
sound('brake',2,lambda t: noise(t,1280,5400)+.14*tone(t,470),True)
sound('joint',.14,lambda t: noise(t,100,1150)+.24*tone(t,133))
sound('latch',.42,lambda t: noise(t,90,1700)*np.exp(-24*(t%.18))+.09*tone(t,218))
sound('chime',1.1,lambda t: tone(t,880)+.62*tone(t,1320)+.4*tone(t,1760))
sound('welcome',2,lambda t: sum(np.where(t>i*.16,tone(t-i*.16,f),0) for i,f in enumerate([440,554,660,880])))

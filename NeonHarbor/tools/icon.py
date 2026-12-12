#!/usr/bin/env -S uv run python3
"""Original two-plane beacon emblem. Compute colour and signed distances together."""
from mesh import OUT, np, Image
y,x=np.mgrid[-512:512,-512:512].astype(np.float32)
def clamp(v):return np.clip(v,0.,1.)
def rect(ox,oy,w,h,r=0):
    u,v=abs(x-ox)-w+r,abs(y-oy)-h+r
    return np.hypot(np.maximum(u,0),np.maximum(v,0))+np.minimum(0,np.maximum(u,v))-r
def mix(a,b,t):return a+(np.array(b)-a)*clamp(t)[...,None]
def canvas(rgb,a):
    return Image.fromarray(np.clip(np.dstack((rgb,255*clamp(a))),0,255).astype('uint8'))
def layer(rgb,d,i):
    im=canvas(rgb,.5-d)
    r=OUT.parent/'res/drawable'
    r.mkdir(exist_ok=True)
    im.save(r/f'icon_3d_layer_{i}.png')
    mask=np.uint8(255*clamp(.5-d/5))
    Image.fromarray(np.dstack([mask]*4)).save(r/f'icon_3d_sdf_{i}.png')
    return im
def emblem():
    sun=np.hypot(x,y+62)-292
    disk=np.hypot(x,y)-472
    bg=mix([9,14,39],[21,114,141],(y+483)/637)
    bg=mix(bg,[38,210,221],1.-abs(disk+15)/7)
    bg=mix(bg,[255,99,52],1-sun)
    bg=mix(bg,[255,215,108],(1-sun).clip(0,1)*clamp(-y/282))
    for i in range(6):
        bg=mix(bg,[114,30,65],1-np.maximum(sun,abs(y-16-i*32)-i*1.69-2))
    bg=mix(bg,[5,19,49],y-148)
    bg=mix(bg,[41,173,198],clamp((y-162)/450))
    a=layer(bg,disk,0)
    beam=np.maximum(abs(y+156)-26-abs(x)*.22,np.hypot(x,y)-403)
    tower=np.maximum(abs(x)-(61+y*.22),abs(y-56)-151)
    roof=np.maximum(abs(x)-(93+(y+236)*1.24),abs(y+266)-46)
    rail=rect(0,-92,139,21,12)
    lamp=rect(0,-159,88,61,8)
    d=np.minimum.reduce([beam,tower,roof,rail,lamp,rect(0,-328,13,52,13)])
    fg=mix([20,25,53],[255,234,146],.5-beam)
    fg=mix(fg,[14,34,60],.5-np.minimum.reduce([lamp,rail,tower,roof]))
    fg=mix(fg,[240,249,223],.5-np.maximum(tower,abs(y-.34*x+5)-40))
    fg=mix(fg,[255,189,92],.5-rect(0,-158,62,49,11))
    fg=mix(fg,[255,255,234],.5-rect(0,-158,37,47,24))
    for i,w in enumerate((343,254,149)):
        wave=np.maximum(abs(x)-w,abs(y-167-i*67-16*np.sin(.018*x+i*.52))-18)
        d=np.minimum(d,wave)
        fg=mix(fg,[85,248,231] if i!=1 else [220,255,240],.5-wave)
    b=layer(fg,d,1)
    path=OUT.parent/'res/mipmap-xxxhdpi'
    path.mkdir(exist_ok=True)
    Image.alpha_composite(a,b).save(path/'ic_spatial_launcher.png')

if __name__=='__main__':emblem()

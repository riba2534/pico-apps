#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["numpy==2.5.5"]
# ///
"""滚动轮纹、木瓶共鸣、回球机与得分和音。"""
from pathlib import Path
import wave
import numpy as np

out = Path(__file__).resolve().parents[1]/'app/src/main/assets'
rng = np.random.default_rng(677)
rate = 32000
for name,seconds,partials,decay in [
        ('roll',1,[53,83,122,154],0),('wood',.5,[423,605,937,1763],14),
        ('floor',.38,[99,134,256],21),('gate',.54,[194,212,289,360],8),
        ('chime',1.12,[523.25,659.25,784,1046.5],5),('grip',.12,[334,501],29)]:
    t=np.arange(round(seconds*rate))/rate
    s=np.zeros_like(t)
    for i,f in enumerate(partials):
        u=np.maximum(t-(.066*i if name=='chime' else 0),0)
        s+=np.sin(2*np.pi*u*f)*np.exp(-u*decay)/(1+i*.47)
    if name!='chime':
        noise=rng.normal(0,1,len(t))
        if name=='roll':
            s=s*(.5+.25*np.cos(2*np.pi*10*t))
            noise=np.convolve(noise,np.ones(27)/4,'same')
        else:
            noise*=np.exp(-t*decay*3)
        s+=noise*.95
    s*=np.minimum(1,t*500)*np.minimum(1,(seconds-t)*90)
    with wave.open(str(out/(name+'.wav')),'wb') as f:
        f.setparams((1,2,rate,0,'NONE','NONE'))
        f.writeframes((s/abs(s).max()*28500).astype('<i2').tobytes())

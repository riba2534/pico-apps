#!/usr/bin/env -S uv run python3
"""纯合成单声道采样，播放时按头部方位分配左右声道。"""
import struct
import wave
import random
import math
from pathlib import Path

rng=random.Random(3017)
rate=44100
dest=Path(__file__).resolve().parents[1]/'app/src/main/assets'
for name,tone,ring,dust in [
        ('wood',[710,1453,2784,4100],.032,.27),
        ('bat',[446,921,1354,3322],.023,.35),
        ('mesh',[130,261,498,577],.049,1.35)]:
    buf=[]
    for i in range(int(rate*ring*6)):
        t=i/rate
        modes=sum(math.sin(math.tau*f*t + .55*math.sin(t*130))*math.exp(-t*(1+k*.32)/ring)/(1+k*.31)
                  for k,f in enumerate(tone))
        rough=rng.uniform(-1,1)*math.exp(-t/(ring*.41))*dust
        buf.append((modes+rough)*min(1,t*2300))
    scale=30500/max(map(abs,buf))
    with wave.open(str(dest/(name+'.wav')),'wb') as w:
        w.setparams((1,2,rate,0,'NONE','not compressed'))
        w.writeframes(b''.join(struct.pack('<h',round(v*scale)) for v in buf))

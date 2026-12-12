#!/usr/bin/env -S uv run python3
# /// script
# dependencies = ["pillow==13.0.0"]
# ///
"""软件光栅化应用资产，无需设备或联网。"""
from pathlib import Path
from tempfile import TemporaryDirectory
from subprocess import run
from sys import argv
from PIL import Image
root=Path(__file__).resolve().parents[1]
out=Path(argv[1])
out.mkdir(parents=True,exist_ok=True)
with TemporaryDirectory() as tmp:
    d=Path(tmp)
    for f in (root/'app/src/main/assets').glob('*.bay'):
        (d/f.name).symlink_to(f)
    for f in (root/'app/src/main/assets').glob('*.png'):
        tex=Image.open(f)
        if f.stem=='weft': tex=tex.getchannel('A')
        tex.convert('RGB').save(d/(f.stem+'.ppm'))
    replay=root/'app/build/reports/tide/replay.txt'
    if replay.exists(): (d/'replay.txt').symlink_to(replay)
    run(['c++','-std=c++17','-O2',root/'tools/view.cpp','-o',d/'view'],check=True)
    run([d/'view'],cwd=d,check=True)
    names=['serve','cloth','return','roof','under','foot']
    for prefix in ('eye','detail'):
        names.extend(f.stem for f in d.glob(prefix+'*.ppm'))
    for name in names:
        with Image.open(d/(name+'.ppm')) as im:
            im.resize((1920,1080),Image.Resampling.LANCZOS).save(out/(name+'.png'))

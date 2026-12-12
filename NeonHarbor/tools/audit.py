#!/usr/bin/env -S uv run python3
"""Offline archive integrity and portability check. Python 3.14+ for ZIP/Zstandard."""
from pathlib import Path
from hashlib import sha256
from io import BytesIO
from zipfile import ZipFile
import json, os, re, subprocess, sys

ROOT=Path(__file__).resolve().parent.parent
ASSETS=ROOT/'app/src/main/assets'
blocked=(b'/Users/',b'/private/var/',b'/tmp/harbor-',b'file:///home/',b'PB3110',b'BEGIN PRIVATE KEY')
def clean(name, data):
    if any(key in data for key in blocked):
        raise ValueError('nonportable metadata in '+name)

def archive(path):
    debug=path.name.endswith('debug.apk')
    with ZipFile(path) as package:
        names=package.namelist()
        assert len(set(names))==len(names)
        actual={n[7:] for n in names if n.startswith('assets/')}
        shipped={p.name for p in ASSETS.iterdir() if p.is_file()}
        profiles=set() if debug else {'dexopt/baseline.prof','dexopt/baseline.profm'}
        assert actual==shipped|profiles
        controls=set()
        # DEX stores short ASCII strings with a byte count and trailing NUL.
        # Compose SnapshotKt contains ", applied=" in both variants.
        markers=(b'Lcom/riba2534/neonharbor/Replay;', b'Lcom/riba2534/neonharbor/ReviewPlan;',
                 b'Lcom/riba2534/neonharbor/ReviewTilt;', b'Lcom/riba2534/neonharbor/CircuitKt;',
                 b'Lcom/riba2534/neonharbor/FrameProbe$Request;', b'board mark=', b'\x08applied=\x00', b'received=',
                 b' previousPanel=', b'window complete startNs=', b'window aborted startNs=',
                 b'com.riba2534.neonharbor.DEBUG_REPLAY', b'rawNs start=')
        for name in names:
            buf=package.read(name)
            clean(name,buf)
            if name.startswith('assets/') and name[7:] in shipped:
                source=ASSETS/name[7:]
                if debug and name=='assets/harbor.bundle':
                    source=ROOT/'app/src/debug/assets/harbor.bundle'
                assert buf==source.read_bytes()
            if name.endswith('.dex'):
                controls.update(m for m in markers if m in buf)
        assert controls==(set(markers) if debug else set()), controls
        aapt=Path(os.environ['ANDROID_HOME'])/'build-tools/35.0.0/aapt2'
        resources=subprocess.check_output([aapt,'dump','resources',path],text=True)
        for icon in ('icon_3d_layer_0','icon_3d_layer_1','icon_3d_sdf_0','icon_3d_sdf_1','ic_spatial_launcher'):
            item=re.search(r'resource \S+ (?:drawable|mipmap)/'+icon+r'\s+\(.*?\) \(file\) (\S+)',resources)
            assert item, icon
            image=package.read(item.group(1))
            assert image.startswith(b'\x89PNG') and image[16:24]==(1024).to_bytes(4,'big')*2
        for key in ('sdf','layer'):
            assert f'[@drawable/icon_3d_{key}_1, @drawable/icon_3d_{key}_0]' in resources
        with ZipFile(BytesIO(package.read('assets/harbor.bundle'))) as graph:
            names2=graph.namelist()
            assert len([n for n in names2 if n.endswith('.shader.data')])==3
            manifest=graph.read('AssetInfo.json')
            for shader in [b'Surface',b'Quay',b'Mist']:
                assert b'Scenes/Harbor/Root/'+shader in manifest
            basis=0
            for entry in names2:
                data=graph.read(entry)
                clean(entry,data)
                assert not any(m in data for m in (b'/private/',b'/tmp/'))
                basis+=data.count(b'basis')
            assert (basis>0)==debug
            # The runtime sets these parameters on the compiled material.
            # Check both the live uniforms and their graph connections.
            compiled=[n for n in names2 if n.endswith('.shader.data') and b'panel' in graph.read(n)]
            assert len(compiled)==1
            assert b'pose' in graph.read(compiled[0])
            links=[graph.read(n) for n in names2 if n.endswith('.shader_origin_mtlx.data')]
            info=[json.loads(graph.read(n))['uniformValues'] for n in names2
                  if n.endswith('.shader_origin_parm_info.data')]
            assert sum(b'interfacename="panel"' in m and b'interfacename="pose"' in m for m in links)==1
            mist,=[d for d in info if 'panel' in d]
            assert {'pose','Shade_pose','Shade_panel','Weather_walk'} <= mist.keys()
            assert mist['panel']['mxValue']['Value']==dict(x=0,y=0,z=0,w=0)
            assert ('Shade_basis' in mist)==debug
            print(path.name, 'Mist panel and pose linked, initially disabled')
        material=sha256(package.read('assets/harbor.bundle')).hexdigest()
        print(path.name, material, 'basis',basis,'review markers',len(controls))
        print(path.name,len(actual),'assets',len(names2),'bundle entries',
              len([n for n in names if n.endswith('LICENSE.txt')]),'licenses',
              path.stat().st_size,'bytes',sha256(path.read_bytes()).hexdigest())
if __name__=='__main__':
    for path in sys.argv[1:]:archive(Path(path))

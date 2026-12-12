#!/usr/bin/env -S uv run python3
"""Build the three offline ShaderGraph materials with Spatial Editor's spatialbundle."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os, re, subprocess, uuid, zipfile, sys

HERE = Path(__file__).resolve().parent
REVIEW = '--review' in sys.argv
TARGET = HERE.parent/('app/src/debug/assets' if REVIEW else 'app/src/main/assets')/'harbor.bundle'
NODES = {
    'p': ('ND_position_vector3','float3','string inputs:space = "world"'),
    'n': ('ND_normal_vector3','float3','string inputs:space = "world"'),
    'eye': ('ND__cameraposition_vector3','float3','string inputs:space = "world"'),
    'c': ('ND_geomcolor_color4','color4f',''),
    'uv': ('ND_texcoord_vector2','float2','int inputs:index = 0')
}
def mat(name, textures):
    path = f'/Root/{name}'
    guid = uuid.uuid5(uuid.NAMESPACE_DNS, 'neonharbor.'+name)
    s = f'''
    def Material "{name}" (
        customData = {{
            bool applyToneMapping = 0
            string materialType = "SHADER_GRAPH"
            float opacityThreshold = 0
            string shaderGraphGuid = "{guid}"
        }}
    )
    {{
        float4 inputs:walk = (0, 1.6, 0, 0)
        float4 inputs:pose = (1, 0, 0, 0)
        token outputs:mtlx:surface.connect = <{path}/Surface.outputs:out>
'''
    if name=='Mist':
        s+='''        float4 inputs:panel = (0, 0, 0, 0)
        token outputs:spatial:vertex.connect = </Root/Mist/Geom.outputs:out>
        def NodeGraph "Weather" ( customData = { bool isCustomFunction = 1 } ) {
            reorder properties = ["inputs:sourceFile","inputs:functionName","inputs:uv","inputs:walk","outputs:delta"]
            asset inputs:sourceFile = @../Assets/Motion.glsl@
            string inputs:functionName = "drift"
            float2 inputs:uv.connect = </Root/Mist/uv.outputs:out>
            float4 inputs:walk.connect = </Root/Mist.inputs:walk>
            float3 outputs:delta
        }
        def Shader "Geom" {
            uniform token info:id = "ND_geometrymodifier_vertexshader"
            float3 inputs:modelPositionOffset.connect = </Root/Mist/Weather.outputs:delta>
            token outputs:out
        }
'''
    if REVIEW:
        s+='        float4 inputs:basis = (0, 0, 0, 1)\n'
    for t in textures:
        s += f'        asset inputs:{t}\n'
    inputs = {}
    for key, (node, tp, extra) in NODES.items():
        s += f'''        def Shader "{key}" {{
            uniform token info:id = "{node}"
            {extra}
            {tp} outputs:out
        }}
'''
        inputs[key]=(tp,path+'/'+key+'.outputs:out')
    for key in ['walk','pose']+(['basis'] if REVIEW else [])+(['panel'] if name=='Mist' else [])+textures:
        inputs[key]=('asset' if key in textures else 'float4',path+'.inputs:'+key)
    order = ', '.join('"inputs:'+x+'"' for x in ['sourceFile','functionName',*inputs])
    s += f'''        def NodeGraph "Shade" ( customData = {{ bool isCustomFunction = 1 }} )
        {{
            reorder properties = [{order}, "outputs:lit"]
            asset inputs:sourceFile = @../Assets/{name}.glsl@
            string inputs:functionName = "shade{name}"
'''
    for key,(tp,link) in inputs.items():
        s += f'            {tp} inputs:{key}.connect = <{link}>\n'
    return s + f'''            color3f outputs:lit
        }}
        def Shader "Surface" {{
            uniform token info:id = "ND__unlit_surfaceshader"
            color3f inputs:color.connect = <{path}/Shade.outputs:lit>
            float inputs:opacity = 1
            float inputs:opacityThreshold = 0
            bool inputs:applyPostProcessToneMap = 0
            bool inputs:hasPremultipliedAlpha = 0
            token outputs:out
        }}
    }}
    def Sphere "Bind{name}" ( prepend apiSchemas = ["MaterialBindingAPI"] ) {{
        rel material:binding = <{path}>
        double radius = 0.01
    }}
'''

def shader(name, review):
    code=(HERE/'common.glsl').read_text()+(HERE/(name+'.glsl')).read_text()
    if review:
        # Only the debug overlay needs a tracked review origin. Undo that
        # parent transform on world-space rays and normals before yaw.
        code=code.replace('vec4 walk, vec4 pose,','vec4 walk, vec4 pose, vec4 basis,')
        code=code.replace('unspin(p-eye,pose)','unspin(untilt(p-eye,basis),pose)')
        code=code.replace('unspin(n,pose)','unspin(untilt(n,basis),pose)')
        if name=='Mist':
            code=code.replace('ray=p-eye;', 'ray=untilt(p-eye,basis);')
            code=code.replace('centre=panel.xyz-eye;', 'centre=untilt(panel.xyz-eye,basis);')
        code="""vec3 untilt(vec3 v, vec4 q) {
    return v+2.*cross(q.xyz,cross(q.xyz,v)+q.w*v);
}
"""+code
    return code


if __name__ == '__main__':
    with TemporaryDirectory(dir='/tmp',prefix='harbor-') as tmp:
        root = Path(tmp)
        a, b = root/'Sources/Assets',root/'Sources/Scenes'
        a.mkdir(parents=True)
        b.mkdir()
        (a/'Motion.glsl').write_bytes((HERE/'Motion.glsl').read_bytes())
        scene = '#usda 1.0\n(\n defaultPrim = "Root"\n metersPerUnit = 1\n upAxis = "Y"\n)\ndef Xform "Root" {\n'
        for name, tex in [('Surface',['grain']),('Quay',['grain','shine','occlusion']),('Mist',[])]:
            (a/(name+'.glsl')).write_text(shader(name, REVIEW))
            scene += mat(name, tex)
        (b/'Harbor.usda').write_text(scene+'}\n')
        subprocess.run([os.environ.get('SB','spatialbundle'),'pack','-s',str(b.parent),'--recursive',
                        '-p',tmp, '-o',tmp+'/harbor.bundle','--formats','usda','--compress-textures',
                        '--log-level','warn'],cwd=tmp,check=True)
        with zipfile.ZipFile(root/'harbor.bundle') as src, zipfile.ZipFile(root/'clean.bundle','w') as out:
            for name in src.namelist():
                data=src.read(name)
                if name.endswith('shader_origin_mtlx.data'):
                    data=re.sub(b'href="/[^"]*/resources/materialx/',b'href="materialx/',data)
                if name=='AssetInfo.json':
                    # Length-prefixed asset labels in this protobuf are not lookup paths.
                    data=data.replace(tmp.encode(),b'Harbor'.ljust(len(tmp),b'_'))
                if any(marker in data for marker in [b'/Users/', b'/tmp/', b'/private/', bytes(tmp,'utf8')]):
                    raise ValueError(name)
                entry=zipfile.ZipInfo(name)
                entry.compress_type=zipfile.ZIP_ZSTANDARD
                out.writestr(entry,data)
        TARGET.parent.mkdir(parents=True,exist_ok=True)
        TARGET.write_bytes((root/'clean.bundle').read_bytes())
        print(TARGET.stat().st_size,'bytes')

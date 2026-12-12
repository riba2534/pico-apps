#!/usr/bin/env -S uv run python3
"""Single-eye offline inspection. Reads the same binaries and GLSL as the Stage."""
from mesh import HERE,OUT,np,Image
from math import tan, radians, sin, cos
import moderngl as gl
import sys
from PIL import ImageDraw, ImageFont
from pathlib import Path

def norm(v): return v/np.linalg.norm(v)
def matrix(e,t,w,h,fov):
    f=norm(t-e)
    r=norm(np.cross(f,[0,1,0]))
    u=np.cross(r,f)
    basis=np.array([r,u,-f])
    view=np.eye(4)
    view[:3,:3]=basis
    view[:3,3]=-basis@e
    q=1/tan(radians(fov)/2)
    proj=np.array([[q*h/w,0,0,0],[0,q,0,0],[0,0,-1.00024,-.06],[0,0,-1,0]])
    return (proj@view).T.astype('f').tobytes()

def inspection(x,y,z,yaw,pitch):
    # Same physical eye and viewing direction as ReviewPlan, no camera shifts.
    return (x,y,z),(x-sin(yaw),y+tan(pitch),z-cos(yaw)),61

views={
 'board-radio':inspection(-1.85,1.61,-5.78,1.207,.09),
 'board-low':inspection(-1.85,1.26,-5.78,1.207,.21),
 'stage-night':inspection(.73,1.61,-.52,.23,-.075),
 'stage-bridge':inspection(-5.62,5.01,-16.7,-.92,-.17),
 'stage-radio':inspection(-1.85,1.61,-5.78,1.207,-.54),
 'stage-radio-seat':inspection(-1.85,1.26,-5.78,1.207,-.105),
 'stage-tea':inspection(1.89,1.61,-3.26,-1.018,-.34),
 'noodles':((-.21,1.58,3.86),(-1.54,1.37,2.04),71),
 'counter':((-.67,1.26,3.37),(-1.29,1.09,3.15),62),
 'entry':((0,1.59,2.23),(-.55,1.48,-3.8),78),
 'night':((.73,1.6,-.52),(-.57,2.06,-6.04),77),
 'rain':((1.62,1.42,-5.61),(-.61,1.74,.35),74),
 'awning':((-.94,1.45,-3.1),(-3.03,1.52,-1.47),69),
 'crossing':((.06,1.65,-8.79),(-2.,2.13,-16.56),79),
 'quay':((-.32,1.6,-18.13),(6.82,3.25,-27),79),
 'bridge':((-5.62,5.02,-16.7),(5.2,2.7,-25),76),
 'fish':((-1.69,1.47,-2.81),(-2.87,1.13,-2.025),64),
 'tea':((1.89,1.38,-3.26),(2.91,1.19,-3.89),68),
 'radio':((-1.85,1.34,-5.78),(-2.77,1.28,-6.13),64),
 'repair':((1.879,1.42,-8.05),(2.94,1.19,-7.44),68),
 'steam':((-.914,1.46,3.224),(-1.238,1.122,3.152),52),
 'walk':((.049,1.51,-4.82),(.58,2.,-15.88),76),
 'east':((8.47,4.66,-16.34),(1.12,4.35,-25.83),75),
 'west':((-1.01,5.01,-17.12),(1.34,5.588,-34.74),75),
 'low':((5.33,1.26,-18.61),(-3.88,4.44,-29.6),78),
 'inward':((.03,1.61,-10.36),(-.07,1.52,-1.27),76),
 'porter':((-.086,1.24,-8.144),(.88,.56,-6.65),58),
 'wheel':((-.236,.298,-7.272),(.59,.219,-6.874),53),
 'sign':((-1.58,1.61,-4.109),(-4.03,2.65,-4.11),77),
 'lean':((-3.16,1.61,-4.109),(-4.2,1.68,-4.109),82),
 'high':((-3.36,2.11,-4.05),(-4.17,2.65,-4.09),85),
 'west-rail':((-5.82,2.495,-10.),(-5.87,3.42,-14.73),86),
 'east-rail':((10.48,4.43,-13.87),(10.12,1.42,-9.17),85),
 'shelter':((.04,1.61,-15.12),(.23,.012,-16.39),72),
 'drip':((-1.34,1.61,-3.55),(-2.1,.01,-3.06),71),
 'kitchen':((-2.49,1.61,2.89),(-3.37,1.38,2.04),78),
 'outside':((.04,1.61,-13.46),(.14,.012,-14.54),73),
 'east-sign':((8.438,1.63,-4.26),(8.16,2.54,-4.26),87),
 'tap':((-2.68,1.38,2.459),(-3.22,1.29,2.459),78),
 'spout':((-2.56,1.46,2.77),(-3.22,1.28,2.31),72),
 'eave':((2.36,1.87,-.93),(2.36,2.44,-.39),79),
 'turn':((9.41,1.52,-1.68),(2.06,1.8,1.1),75),
}
def preview(dest,selected):
    ctx=gl.create_standalone_context(require=330)
    w,h=1536,944
    fb=ctx.simple_framebuffer((w,h),samples=4)
    result=ctx.simple_framebuffer((w,h))
    fb.use()
    ctx.enable(gl.DEPTH_TEST)
    programs={}
    vtx='''#version 330
in vec3 pos,normal;in vec2 tex; in vec4 col;
out vec3 p,n;out vec4 c; out vec2 uv;
uniform mat4 mvp;
uniform vec3 origin;
void main(){p=pos+origin;n=normal;c=col;uv=tex;gl_Position=mvp*vec4(p,1.);}
'''
    for name,images in [('Surface',['grain']),('Quay',['grain','shine','occlusion']),('Mist',[])]:
        common=(HERE/'common.glsl').read_text()
        frag=(HERE/(name+'.glsl')).read_text()
        args=', vec4(0.)' if name=='Mist' else ''.join(', '+tex for tex in images)
        shader='''#version 330
in vec3 p,n; in vec4 c;in vec2 uv;out vec4 rgba;
uniform vec4 walk;
uniform sampler2D grain,shine,occlusion;
''' +common+frag+'''
void main(){vec3 rgb;
    shade'''+name+'''(p,n,walk.xyz,c,uv,walk,vec4(1.,0.,0.,1.)'''+args+''',rgb);
    rgba=vec4(rgb,1.);
}'''
        if name=='Quay':
            shader=shader.replace('vec4(1.,0.,0.,1.)','vec4(1.,0.,-6.65,1.)')
        vertex=vtx
        if name=='Mist':
            vertex=vtx.replace('void main(){p=pos+origin;', 'uniform vec4 walk;\n'+
               (HERE/'Motion.glsl').read_text()+'\nvoid main(){vec3 d; drift(tex,walk,d); p=pos+origin+d;')
        program=ctx.program(vertex_shader=vertex,fragment_shader=shader)
        programs[name]=program
        for i,tex in enumerate(images):program[tex].value=i
    textures=[]
    for i,t in enumerate(['grain','shine','occlusion']):
        im=Image.open(OUT/(t+'.png'))
        texture=ctx.texture(im.size,3,im.tobytes())
        texture.build_mipmaps()
        texture.use(i)
        textures.append(texture)
    meshes=[]
    for line in (OUT/'city.txt').read_text().splitlines():
        name,shader,motion,lod=line.split()
        b=(OUT/(name+'.nh')).read_bytes()
        length=int.from_bytes(b[4:8],'little')
        prog=programs[shader]
        attrs=[('pos','3f'),('normal','3f'),('tex','2f'),('col','4f')]
        fmt=' '.join(fmt if a in prog else str(int(fmt[0])*4)+'x' for a,fmt in attrs)
        vao=ctx.vertex_array(prog,[(ctx.buffer(b[36:36+48*length]),fmt,*[a for a,_ in attrs if a in prog])],
                             ctx.buffer(b[36+48*length:]))
        meshes.append((shader,vao,motion))
    dest.mkdir(parents=True,exist_ok=True)
    for topic in selected or views:
        e,t,fov=views[topic]
        fb.use()
        fb.depth_mask=True
        fb.clear(.013,.024,.037)
        for prog in programs.values():
            prog['mvp'].write(matrix(np.array(e),np.array(t),w,h,fov))
            if 'walk' in prog:prog['walk'].value=(*e,.31527 if topic in ('shelter','drip','outside') else 5.26)
        for glow in (False,True):
            if glow:
                ctx.enable(gl.BLEND)
                ctx.blend_func=(gl.ONE,gl.ONE)
            else:ctx.disable(gl.BLEND)
            fb.depth_mask=not glow
            for shader,vao,motion in meshes:
                if (shader=='Mist')!=glow:continue
                offsets={'train':(1,0,0),'boat':(1.7854,-.063,-24),'ferry':(-6.995,.042,-28),
                         'dial':(-2.449,1.193,-5.994),'needle':(-2.489,1.327,-6.10),
                         'porter':(.95,0,-6.65),'steam':(0,.04,0),'rain':(0,-.34,0),'fixed':(0,0,0)}
                if motion=='front':
                    # The static review pose freezes axle roll at zero on both axles.
                    programs[shader]['origin'].value=(.95,.193,-6.997)
                    vao.render()
                    offsets[motion]=(.95,.193,-6.303)
                if motion.startswith('key'):offsets[motion]=(0,0,0)
                if motion not in offsets:continue
                programs[shader]['origin'].value=offsets[motion]
                vao.render()
        ctx.copy_framebuffer(result,fb)
        rgb=np.frombuffer(result.read(),np.uint8).reshape(h,w,3)[::-1]/255.
        out=Image.fromarray((np.power(rgb,1./2.2)*255).astype('uint8'))
        draw=ImageDraw.Draw(out)
        draw.rectangle((22,h-56,412,h-18),fill=(11,23,34))
        draw.text((38,h-49),'OFFLINE  /  NEON HARBOR    +    '+topic.upper(),fill=(255,222,164),font=ImageFont.load_default(18))
        out.save(dest/('offline-'+topic+'.jpg'),quality=94,subsampling=0)
        print(topic)
if __name__=='__main__':preview(Path(sys.argv[1]),sys.argv[2:])

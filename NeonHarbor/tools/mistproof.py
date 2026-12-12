#!/usr/bin/env -S uv run python3
"""Render Mist fragments in front of a board, including the real weather motion.

The framebuffer covers the exact board rectangle in each eye. Alpha records
fragment survival, so even black triangles that would hide a panel fail.
"""
from math import sin, cos
import moderngl as gl
import numpy as np
from mesh import OUT, HERE
from pack import shader

VERT = """#version 330
in vec3 position;
in vec2 tex;
in vec4 color;
out vec3 p;
out vec2 uv;
out vec4 c;
uniform vec4 walk;
uniform mat4 lens;
uniform mat3 mount;
""" + (HERE/'Motion.glsl').read_text() + """
void main() {
    vec3 d;
    drift(tex,walk,d);
    vec3 world=position+d;
    p=mount*(world-walk.xyz)+walk.xyz;
    gl_Position=lens*vec4(world,1.);
    uv=tex;
    c=color;
}
"""
FRAG = """#version 330
in vec3 p;
in vec2 uv;
in vec4 c;
out vec4 pixel;
uniform vec3 eye;
uniform vec4 walk,pose,panel,basis;
"""


def mesh(ctx, program, name):
    raw = (OUT/(name+'.nh')).read_bytes()
    nv, ni = np.frombuffer(raw, '<u4', 2, 4)
    vertices = np.frombuffer(raw, '<f4', int(nv)*12, 36).reshape(-1, 12)
    indices = np.frombuffer(raw, '<u4', int(ni), 36+vertices.nbytes)
    data = vertices[:, [0, 1, 2, 6, 7, 8, 9, 10, 11]].copy()
    return ctx.vertex_array(program, [(ctx.buffer(data), '3f 2f 4f', 'position', 'tex', 'color')],
                            ctx.buffer(indices))


def lens(eye, board, right, up, front, half):
    # An asymmetric perspective, clipped at the attachment's actual plane.
    delta = board-eye
    plane = front@delta
    near = .005
    rows = [(plane*axis-(axis@delta)*front)/extent for axis,extent in zip((right,up),half)]
    transform = np.array([*rows, front*(plane+near)/(plane-near), front])
    translation = -transform@eye
    translation[2] -= 2*plane*near/(plane-near)
    return np.column_stack([transform, translation]).T.astype('f4').copy()


def sweep(ctx, debug):
    src = shader('Mist', debug)
    extra = 'basis,' if debug else ''
    fragment = FRAG + src + """
void main() {
    vec3 rgb;
    shadeMist(p,vec3(0.),eye,c,uv,walk,pose,"""+extra+"""panel,rgb);
    pixel=vec4(rgb,1.);
}
"""
    prog = ctx.program(vertex_shader=VERT, fragment_shader=fragment)
    halos, rain = [mesh(ctx,prog,n) for n in ('bloom','weather')]
    up = np.array([0.,1.,0.])
    # Same first/return, fixed open, seated and skywalk views as the replay.
    for name,x,y,z,yaw,pitch,depth,slope,dock in [
        ('first',-1.85,1.61,-5.78,1.207,.09,.98,.19,True),
        ('open',-1.85,1.61,-5.78,1.207,.09,.55,.085,False),
        ('return',-1.85,1.61,-5.78,1.207,.09,.98,.19,True),
        ('low',-1.85,1.26,-5.78,1.207,.21,.46,.19,True),
        ('low-map',-1.85,1.26,-5.78,1.207,.21,.46,.26,False),
        ('low-return',-1.85,1.26,-5.78,1.207,.21,.46,.19,True),
        ('chart',-1.6444,1.26,-5.70172,1.207,.35,.66,.26,False),
        ('bridge',-5.62,4.66,-16.7,-.92,.09,.98,.19,True)]:
        origin = np.array([x,y,z])
        right = np.array([cos(yaw),0.,-sin(yaw)])
        front = np.cross(up,right)
        board = origin+depth*(front+up*slope)
        height = 168 if dock else 760
        half = depth*(.24 if dock else .32)*np.array([1.,height/960])
        target = ctx.simple_framebuffer((240,height//4), components=4)
        target.use()
        tilt = .333-pitch if debug else 0.
        a,b,c = right*sin(tilt/2)
        if debug:
            prog['basis'].value = (-a,-b,-c,cos(tilt/2))
        mount = (cos(tilt)*np.eye(3) + (1-cos(tilt))*np.outer(right,right)
                 + sin(tilt)*(np.outer(up,front)-np.outer(front,up)))
        prog['mount'].write(mount.T.astype('f4').copy())
        prog['pose'].value = (right[0],right[2],half[1],0.)
        centre = origin+mount@(board-origin)
        hits = [0,0]
        for delta in [-.04,-.032,0.,.032,.04,None]:
            eye = origin + right*(.032 if delta is None else delta)
            if delta is None:
                eye += (.249*cos(pitch)+.081*sin(pitch))*front+(.249*sin(pitch)-.081*cos(pitch))*up
            prog['eye'].value = tuple(origin+mount@(eye-origin))
            prog['lens'].write(lens(eye,board,right,up,front,half))
            for k,group in enumerate((halos,rain)):
                for enabled in (False,True):
                    prog['panel'].value = (*centre,half[0] if enabled else 0.)
                    target.clear()
                    # Include a full cycle of falling rain, drips and steam.
                    for tick in range(1 if k==0 else 56):
                        prog['walk'].value = (*origin,tick*.035)
                        group.render()
                    count = np.count_nonzero(np.frombuffer(target.read(components=4),'u1')[3::4])
                    if enabled:
                        assert count==0,(debug,name,delta,k,count)
                    else:
                        hits[k] += count
        if name in ('first','open','return'):
            assert hits[0]>0,(name,hits)
        if name=='chart':
            assert hits[1]>0,hits
        print('review' if debug else 'player', name, 'control halo / animated hits',*hits,'guarded 0')
        target.release()


SCREEN = """#version 330
void main() {
    vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
    gl_Position=vec4(p*2.-1.,0.,1.);
}"""


def steam(ctx):
    # Run both real shader functions for each slot across the wrap and edges.
    src=FRAG+(HERE/'Motion.glsl').read_text()+shader('Mist',False)
    program=ctx.program(vertex_shader=SCREEN,fragment_shader=src+"""
void main() {
    float slot=floor(gl_FragCoord.x);
    int row=int(gl_FragCoord.y);
    float h=row==3?.0001:(row==4?.3999:.10);
    vec4 clock=vec4(0.,1.26,0.,(.4+h-slot*(.4/19.))/.218);
    vec2 corner=vec2(12.+2.*slot,0.);
    vec3 lo,hi,rgb;
    drift(corner,clock,lo);
    drift(corner+vec2(1.),clock,hi);
    vec2 tex=corner+vec2(.5,row==0?0.:(row==1?1.:.42));
    shadeMist(vec3(0.,0.,-.6),vec3(0.),vec3(0.),vec4(1.),tex,clock,
              vec4(1.,0.,0.,0.),vec4(0.),rgb);
    pixel=vec4(rgb.r,lo.y,hi.y,length(lo-hi));
}
""")
    target=ctx.simple_framebuffer((19,5),components=4,dtype='f4')
    target.use()
    target.clear()
    ctx.vertex_array(program,[]).render(vertices=3)
    data=np.frombuffer(target.read(components=4,dtype='f4'),'f4').reshape(5,19,4)
    assert np.allclose(data[2], [1.,.1,.1,0.],atol=1e-5), 'steam centre and lift'
    assert data[[0,1,3,4],:,0].max()<.0002, 'steam edges and wrap'
    print('19 steam slots: lit centre, shared lift and faded edges and wrap passed')


def edges(ctx):
    # Use a bright probe through all four edges, the guard band, and a farther plane.
    # Color and alpha distinguish retained, feathered and discarded fragments.
    program = ctx.program(vertex_shader=SCREEN, fragment_shader=FRAG+shader('Mist',False)+"""
void main() {
    int i=int(gl_FragCoord.x);
    float side=float(i-4)*.001;
    vec2 q=vec2(.24+side,0.);
    float depth=.6;
    int row=int(gl_FragCoord.y);
    if(row==1) q.x=-q.x;
    if(row==2) q=vec2(0.,.042+side);
    if(row==3) q=vec2(0.,-.042-side);
    if(row==4) depth=1.2;
    vec2 tex=row==5?vec2(0.):vec2(.5);
    vec3 rgb;
    shadeMist(vec3(q,-1.)*depth,vec3(0.),vec3(0.),vec4(1.),tex,vec4(0.),
              vec4(1.,0.,.042,0.),vec4(0.,0.,-1.,.24),rgb);
    pixel=vec4(rgb,1.);
}
""")
    target = ctx.simple_framebuffer((20,6),components=4,dtype='f4')
    target.use()
    target.clear()
    ctx.vertex_array(program,[]).render(vertices=3)
    data = np.frombuffer(target.read(components=4,dtype='f4'),'f4').reshape(6,20,4)
    assert not data[:4,:7].any()
    assert np.all(np.diff(data[:4,:,0],axis=1)>=-1e-5)
    assert np.allclose(data[:4,10,0],.5,atol=.001)
    assert np.allclose(data[:4,14:],1.) and np.allclose(data[4],1.)
    assert not data[5].any()
    print('four edges, feather, behind board and zero-light corners passed')


if __name__ == '__main__':
    ctx = gl.create_standalone_context(require=330)
    edges(ctx)
    steam(ctx)
    for review in (False,True):
        sweep(ctx,review)

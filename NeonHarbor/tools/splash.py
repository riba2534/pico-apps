#!/usr/bin/env -S uv run python3
"""Read untonemapped rain-ring terms from the desktop version of the Quay shader."""
from mesh import OUT, HERE, np, Image
import moderngl as gl

def sample(source):
    mesh=(OUT/'tarmac.nh').read_bytes()
    v=np.frombuffer(mesh,'<f4',count=int.from_bytes(mesh[4:8],'little')*12,offset=36).reshape(-1,12)
    assert np.allclose(v[:-4,6:8],v[:-4,[0,2]]+[16,24]) and (v[-4:,6]==1).all()
    # The same phase-independent mask must protect all seven under-cover spots.
    points=[(.23,-16.39),(-2.10,-3.06),(-3.067,1.931),(.23,-11.38),
            (2.493,-3.619),(-2.507,-5.839),(2.493,-8.069),(.866,-14.21),(-.88,-5.74)]
    n=len(points)
    positions=','.join('vec2(%f,%f)'%p for p in points)
    ctx=gl.create_standalone_context(require=330)
    output=ctx.simple_framebuffer((n,128),components=4,dtype='f4')
    output.use()
    # Observe the actual local variable immediately before it perturbs the normal.
    body=source.split('    vec2 slope=',1)[0]+'    lit=vec3(ring,wet,0.);\n}\n'
    assert 'float ring=' in body
    shader="""#version 330
uniform sampler2D surface;
out vec4 rgba;
"""+(HERE/'common.glsl').read_text()+body+"""
void main() {
    vec2 points[]=vec2[]("""+positions+""");
    vec2 w=points[int(gl_FragCoord.x)];
    float t=floor(gl_FragCoord.y)/(128.*1.52)+.31527;
    vec3 lit;
    shadeQuay(vec3(w.x,0.,w.y), vec3(0.,1.,0.), vec3(0.), vec4(1.), w+vec2(16.,24.),
              vec4(0.,0.,0.,t), vec4(1.,0.,0.,0.), surface,surface,surface,lit);
    rgba=vec4(lit,1.);
}
"""
    fragment=ctx.program(vertex_shader="""#version 330
void main() {
    gl_Position=vec4(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.,0.,1.);
}
""",fragment_shader=shader)
    im=Image.open(OUT/'grain.png')
    tex=ctx.texture(im.size,3,im.tobytes())
    tex.use(0)
    ctx.vertex_array(fragment,[]).render(vertices=3)
    return np.frombuffer(output.read(components=4,dtype='f4'),np.float32).reshape(128,n,4).copy()

def main():
    source=(HERE/'Quay.glsl').read_text()
    line='if(sheltered(uv-vec2(16.,24.))) ring=0.;'
    assert source.count(line)==1
    masked=sample(source)
    exposed=sample(source.replace(line,''))
    assert np.array_equal(masked[:,:,1],exposed[:,:,1])
    assert masked[:,:7,0].max()==0 and exposed[:,:7,0].max(axis=0).min()>.1
    assert np.allclose(masked[:,7:,0],exposed[:,7:,0],atol=1e-6,rtol=0)
    assert masked[:,7:,0].max(axis=0).min()>.1
    print('Quay 128 phases. Unmasked peaks, bridge / fish / shop / railway / tea / radio / repair:',exposed[:,:7,0].max(axis=0))
    print('Direct RGB addition under bridge at .31527 s, before / after:',exposed[0,0,0]*.069,masked[0,0,0]*.069)
    print('Seven covered peaks:',masked[:,:7,0].max(axis=0),'open:',masked[:,7:,0].max(axis=0))
    print('Wetness identical. Direct shader term only, desktop OpenGL.')

if __name__=='__main__':main()

# Copies the desktop shaders to OpenGL ES 3.0. The one real change: positions are measured against the
# SHORT side of the screen instead of its height, so portrait phones look right.
import os
H="#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n#define UR min(uRes.x,uRes.y)\n"
src=os.path.join(os.path.dirname(os.path.abspath(__file__)),'..'); src=src if os.path.exists(src+'/common.glsl') else src+'/source'
com=open(src+'/common.glsl').read()
ed={'fractal':[("- .5*uRes)/uRes.y","- .5*uRes)/UR")],
'sim_tunnel':[("q/vec2(uRes.x/uRes.y,1.)+.5","q*UR/uRes+.5"),("  float asp = uRes.x/uRes.y;\n",""),("(uv-.5)*vec2(asp,1.)","(uv-.5)*uRes/UR")],
'present_tunnel':[],
'sim_field':[("1080./uRes.y/2.","1080./UR/2."),("1080./uRes.y)/7.","1080./UR)/7."),("float asp=uRes.x/uRes.y; float up=max(uRes.y/1080.,.5);","float up=max(UR/1080.,.5);"),("(uv-.5)*vec2(asp,1.)","(uv-.5)*uRes/UR"),("uv-V/vec2(asp,1.)","uv-V*UR/uRes")],
'present_field':[("vec2(uRes.y/1080.)/uRes","vec2(UR/1080.)/uRes")],
'flame.vert':[("vec2(uRes.y/uRes.x, 1.)","UR/uRes")],'flame_dot':[],
'dream_warp':[("vec2(uRes.x/uRes.y, 1.)","uRes/UR"),("p.x*.5+.5 :","uv.x :"),("length(p) : uBlendKind < 2.5","length(uv-.5)*1.4 : uBlendKind < 2.5"),("d*uRes.y*.55","d*UR*.55")],
'present_dream':[("vec2(uRes.x/uRes.y, 1.)","uRes/UR")]}
os.makedirs('assets',exist_ok=True)
for n,e in ed.items():
    s=open(f'{src}/{n}.glsl').read()
    for a,b in e: assert a in s,(n,a); s=s.replace(a,b)
    assert 'uRes.y' not in s,n
    open(f'assets/{n}.glsl','w').write(H+com+s)

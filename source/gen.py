import json
common=open('common.glsl').read()
out=['// generated from *.glsl\n']
out.append('static const char* SRC_VS = '+json.dumps("#version 330\nvoid main(){ vec2 v = vec2((gl_VertexID<<1)&2, gl_VertexID&2); gl_Position = vec4(v*2.-1., 0., 1.); }\n")+';\n')
for n in ['fractal','sim_tunnel','present_tunnel','sim_field','present_field']:
    out.append(f'static const char* SRC_{n.upper()} = '+json.dumps("#version 330\n"+common+open(n+'.glsl').read())+';\n')
for n,f in [('FLAME_VERT','flame.vert'),('FLAME_DOT','flame_dot'),('DREAM_WARP','dream_warp'),('PRESENT_DREAM','present_dream')]:
    out.append(f'static const char* SRC_{n} = '+json.dumps("#version 330\n"+common+open(f+'.glsl').read())+';\n')
open('shaders.h','w').write(''.join(out))

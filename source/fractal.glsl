// Infinite fly-through of a 3D fractal tunnel. Output: rgb colour, a = coverage.
uniform vec2 uRes;
uniform float uTime, uCamZ, uBass, uMid, uTreb, uBeat, uSeed, uKind, uTrip;
out vec4 o;

vec3 trap;

float deIFS(vec3 p){
  float s = 1.;
  float sc = 1.85 + .2*sin(uTime*.13+uSeed) + .18*uBass;
  vec3 off = vec3(1., .85+.25*sin(uTime*.07), .55+.35*cos(uTime*.11+uSeed));
  float a1 = .3+.25*sin(uSeed+uTime*.05), a2 = .2+.15*uMid;
  for(int i=0;i<8;i++){
    p = abs(p);
    if(p.x<p.y) p.xy = p.yx;
    if(p.x<p.z) p.xz = p.zx;
    if(p.y<p.z) p.yz = p.zy;
    p.xy = rot(a1)*p.xy;
    p.yz = rot(a2)*p.yz;
    p = p*sc - off*(sc-1.);
    s *= sc;
    trap = min(trap, abs(p));
  }
  return (length(p) - 1.2)/s;
}

float deBox(vec3 p){
  vec4 z = vec4(p,1.), c = z;
  float S = -1.75 - .35*sin(uTime*.09+uSeed) - .15*uBass;
  for(int i=0;i<9;i++){
    z.xyz = clamp(z.xyz,-1.,1.)*2. - z.xyz;
    float r2 = dot(z.xyz,z.xyz);
    z *= clamp(1./r2, 1., 4.);
    z = z*S + c;
    trap = min(trap, abs(z.xyz)*.3);
  }
  return length(z.xyz)/abs(z.w) - .002;
}

float de(vec3 p){
  trap = vec3(1e9);
  vec3 q = p;
  q.xy = rot(q.z*.07*sin(uSeed*1.7) + uTime*.04)*q.xy;
  float d;
  if(uKind < .5){
    q.z = mod(q.z, 5.) - 2.5;
    d = deIFS(q*.55)/.55;
  } else {
    q = mod(q + 3., 6.) - 3.;
    d = deBox(q);
  }
  // carve the flight tunnel so the camera never hits a wall
  float tunnel = (.75 + .18*uBeat + .1*sin(p.z*.7+uTime)) - length(p.xy);
  return max(d, tunnel);
}

void main(){
  vec2 uv = (gl_FragCoord.xy - .5*uRes)/uRes.y;
  float fov = 1.0 + .35*uBass*uTrip + .12*sin(uTime*.4);
  uv *= 1. + .25*dot(uv,uv)*uTrip;                  // fisheye bulge
  vec3 ro = vec3(.22*sin(uTime*.31), .22*cos(uTime*.23), uCamZ);
  vec3 rd = normalize(vec3(uv*fov, 1.));
  rd.xy = rot(uTime*.07 + .3*sin(uTime*.11))*rd.xy;
  rd.xz = rot(.15*sin(uTime*.17))*rd.xz;

  float t = .05, glow = 0., d = 1.;
  int i;
  for(i=0;i<90;i++){
    d = de(ro+rd*t);
    glow += .012/(1.+d*d*900.);
    if(d < .0012*t || t > 18.) break;
    t += d*.85;
  }
  vec3 col = vec3(0.);
  float hit = 0.;
  if(t < 18.){
    vec3 p = ro+rd*t;
    float e = .0015*t;
    vec3 n = normalize(vec3(de(p+vec3(e,0,0))-de(p-vec3(e,0,0)),
                            de(p+vec3(0,e,0))-de(p-vec3(0,e,0)),
                            de(p+vec3(0,0,e))-de(p-vec3(0,0,e))));
    de(p);
    vec3 tr = trap;
    vec3 base = pow(pal(dot(log(tr+.001), vec3(.06,.04,.03)) + uTime*.06 + uSeed + p.z*.05), vec3(2.2))*1.6;
    float dif = max(dot(n, normalize(vec3(.4,.7,-.6))), 0.);
    float rim = pow(1.-max(dot(n,-rd),0.), 3.);
    float ao = 1. - float(i)/90.;
    float lines = smoothstep(.02,.0,abs(fract(tr.x*8.+uTime*.5)-.5)-.45) * uTreb;
    float vein = smoothstep(.35,.65, .5+.5*sin(dot(log(tr+.001), vec3(1.7,1.1,.6))*3. + uTime*.7));
    col = base*(.06+1.*dif)*ao*ao*(.25+.75*vein) + rim*pow(pal(uTime*.2+t*.1+.5),vec3(2.))*1.2 + lines*vec3(1.);
    col *= exp(-t*.2);
    hit = exp(-t*.08);
  }
  col += glow*pal(uTime*.13 + uSeed)*(.5 + 1.8*uBass + 1.5*uBeat);
  o = vec4(col, max(hit, clamp(glow*.5,0.,1.)));
}

// TUNNEL mode feedback pass: warps the previous frame and grows patterns + the 3D fractal out of it.
uniform sampler2D uPrev, uSpec, uFrac;
uniform vec2 uRes;
uniform float uTime, uBass, uMid, uTreb, uLevel, uBeat, uSignal, uSeed, uDir, uTrip, uDt;
uniform float uFracAmt, uMirrorN, uMirrorW, uSpiral, uDrop;
uniform float uW[8];
out vec4 o;

float spec(float x){ return texture(uSpec, vec2(clamp(x,0.,1.), .5)).r; }
vec2 toUV(vec2 q){ return q/vec2(uRes.x/uRes.y,1.)+.5; }
vec3 prev(vec2 uv){ return textureLod(uPrev, uv, 0.).rgb; }
float mask(float i, vec2 p){
  return smoothstep(.48,.66, fbm(p*1.25 + vec2(i*17.31+uSeed*3.7, uTime*.035 - i*3.1)));
}
vec2 fold(vec2 q, float n){
  float a = atan(q.y,q.x), r = length(q), seg = 2.*PI/n;
  a = mod(a, seg); a = abs(a - seg*.5);
  return r*vec2(cos(a), sin(a));
}

void main(){
  vec2 uv = gl_FragCoord.xy/uRes;
  float asp = uRes.x/uRes.y;
  vec2 p = (uv-.5)*vec2(asp,1.);
  float t = uTime, T = uTrip;
  float B = uBass*uBass, M = uMid, H = uTreb;
  float k60 = uDt*60.;

  // ---------------- warp previous frame
  vec2 q = p;
  float r = length(q);
  q = rot(uDir*(.002 + .02*M*M*T + .02*uBeat*T)*k60)*q;
  q *= 1. - (.004 + .03*B*T + .03*uBeat*T + .06*uDrop)*k60;
  q = rot(uSpiral*.04*log(r+.02)*k60)*q;
  vec2 fl = vec2(fbm(q*2.3+vec2(t*.07,uSeed)), fbm(q*2.3+vec2(uSeed,-t*.06)+7.)) - .5;
  q += fl*(.005 + .025*H*T)*k60;
  q = rot(.03*sin(r*7.-t*1.3)*M*T)*q;

  if(uMirrorW > .01) q = mix(q, fold(q, uMirrorN), uMirrorW);

  float ca = .003 + .014*H*T + .015*uBeat;
  vec2 u0 = toUV(q);
  vec3 c;
  c.r = prev(toUV(q*(1.+ca))).r;
  c.g = prev(u0).g;
  c.b = prev(toUV(q*(1.-ca))).b;

  vec2 px = 1./uRes;
  vec3 nb = prev(u0+vec2(px.x,0)) + prev(u0-vec2(px.x,0)) + prev(u0+vec2(0,px.y)) + prev(u0-vec2(0,px.y));
  c += (c - nb*.25) * (.12 + .3*H) * T;
  c = hue(c, (.012 + .04*H*T + .12*uBeat)*k60);
  c *= pow(.915 + .05*uLevel, k60);
  // auto-exposure: the top mip of the previous frame is its average colour
  float avg = dot(textureLod(uPrev, vec2(.5), 12.).rgb, vec3(.333));
  c *= mix(1., clamp(.32/max(avg,.01), .6, 1.15), min(1., .12*k60));
  // drain the white/grey component so colour stays saturated instead of blowing out
  c -= min(c.r, min(c.g, c.b)) * .07 * k60;
  float hole = smoothstep(.55,.72, fbm(p*1.1 + vec2(-t*.05, uSeed*2.1+t*.03)) + .25*(1.-B) - .15);
  c *= mix(1., pow(.8, k60), hole);
  c = clamp(c, 0., 1.);

  // ---------------- pattern library
  vec3 inj = vec3(0);
  if(uW[0] > .01){
    vec2 kp = fold(rot(t*.12*uDir)*p, 6. + 2.*floor(mod(uSeed*7.,4.)));
    float v = sin(kp.x*(28.+20.*M)+t*2.)*sin(kp.y*(28.+20.*M)-t*1.3);
    inj += pal(v*.5 + length(p)*2. - t*.25) * smoothstep(0.,.35,abs(v)) * uW[0]*mask(0.,p);
  }
  if(uW[1] > .01){
    vec2 g = rot(.3+uSeed)*p*(9.+3.*sin(t*.1));
    vec2 id = floor(g); vec2 f = fract(g)-.5;
    float s = spec(fract(h21(id)*.6));
    float d = length(f);
    float ring = smoothstep(.05,0.,abs(d-.18-.18*s)) + smoothstep(.12+.2*s,0.,d);
    inj += mix(vec3(1.), pal(h21(id)+t*.1), .65) * ring * uW[1]*mask(1.,p);
  }
  if(uW[2] > .01){
    vec2 g = p*(7.+4.*B) + vec2(0.,t*.2);
    vec2 i = floor(g), f = fract(g);
    float d1 = 9., d2 = 9.;
    for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){
      vec2 o2 = vec2(x,y);
      vec2 pt = .5+.45*sin(t*.6 + 6.28*vec2(h21(i+o2), h21(i+o2+13.7)));
      float d = length(o2+pt-f);
      if(d<d1){ d2=d1; d1=d; } else if(d<d2) d2=d;
    }
    inj += pal(t*.05+p.x) * (1.-smoothstep(.0,.08+.1*H, d2-d1)) * (.6+.6*uBeat) * uW[2]*mask(2.,p);
  }
  if(uW[3] > .01){
    vec2 k = p - vec2(.35*sin(uSeed*5.), .25*cos(uSeed*3.));
    float a = atan(k.y,k.x), rr = length(k)+.001;
    float v = sin(log(rr)*12. - t*(3.+6.*B*T) + a*3.*uDir);
    float w = sin(log(rr)*40. - t*5.);
    inj += mix(vec3(1.), pal(log(rr)*.5 + t*.1), .75) * smoothstep(.5,.95,v) * (.6+.4*w) * uW[3]*mask(3.,p) * smoothstep(1.2,.0,rr);
  }
  if(uW[4] > .01){
    vec2 a1 = vec2(sin(t*.31),cos(t*.27))*.5, a2 = vec2(cos(t*.23+uSeed),sin(t*.19))*.5;
    float f = 70. + 60.*M;
    float v = sin(length(p-a1)*f) + sin(length(p-a2)*f);
    inj += pal(v*.25 + t*.15) * smoothstep(.6,1.6,abs(v)) * .6 * uW[4]*mask(4.,p);
  }
  if(uW[5] > .01){
    vec2 k = rot(t*.2*uDir)*p;
    float a = atan(k.y,k.x)/(2.*PI)+.5;
    float R = .18 + .32*spec(abs(a*2.-1.)*.85) + .08*uBeat;
    float d = abs(length(k)-R);
    inj += (vec3(.8)*smoothstep(.012,0.,d) + pal(a+t*.2)*smoothstep(.05,0.,d)*.6) * uW[5]*(.5+.5*mask(5.,p));
  }
  if(uW[6] > .01){
    vec2 k = p*2.;
    k += 1.2*vec2(fbm(k+t*.1), fbm(k+5.3-t*.12));
    float bands = sin(fbm(k*1.7 + uSeed)*40. - t*3.*(1.+B));
    vec3 col = mix(vec3(.1,1.,.15), vec3(1.,.1,.9), step(0.,bands));
    inj += col * smoothstep(.0,.25,abs(bands)) * uW[6]*mask(6.,p);
  }
  if(uW[7] > .01){
    vec2 k = rot(PI*.25 + t*.05*uDir)*p*(2.5+B);
    float v = abs(k.x*k.y*6. - .4*sin(t*1.7));
    float v2 = abs(abs(k.x)-abs(k.y) - .3*sin(t+length(k)*4.));
    inj += vec3(.9,.85,1.) * (smoothstep(.06,0.,v) + smoothstep(.04,0.,v2)*.7) * (.7+.6*uBeat) * uW[7]*mask(7.,p);
  }

  float amt = (.12 + .4*uLevel + .45*uBeat) * uSignal * min(1., k60);
  c = 1. - (1.-c)*(1.-clamp(inj*amt,0.,1.));

  // ---------------- 3D fractal fly-through
  vec4 fr = texture(uFrac, uv);
  float fa = uFracAmt * uSignal * (.5 + .5*smoothstep(.3,.6, fbm(p*.9+vec2(t*.04,uSeed))));
  c = mix(c, max(c*.8, fr.rgb*1.15), clamp(fa*fr.a*.4*k60, 0., 1.));

  // ---------------- static: silence is noise, music resolves it into signal
  vec2 fc = gl_FragCoord.xy;
  float st = h21(fc + fract(t*7.13)*917.);
  vec3 stc = vec3(st)*.8 + (vec3(h21(fc*1.31+t), h21(fc*.71-t), h21(fc*.53+t*1.7))-.5)*.12;
  float local = uSignal * smoothstep(.0,.35, fbm(p*1.7+vec2(t*.09,-uSeed)) + .35*uLevel + .2*uSignal - .15);
  c = mix(stc*.85, c, mix(0., pow(.975, k60), local));

  o = vec4(clamp(c,0.,1.), 1.);
}

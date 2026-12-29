// DREAM mode, step 2: feedback through a warp. uPass 0 carries the flame's light, uPass 1 the smoke it leaves.
uniform sampler2D uPrev, uFlame, uWave;
uniform vec2 uRes;
uniform float uTime, uBass, uMid, uTreb, uLevel, uBeat, uSignal, uDrop, uTrip, uPass, uBlend, uBlendKind, uKeep, uSeed;
uniform vec4 uWa[3], uWb[3];   // two warps being cross-faded: (zoom, zoom curve, turn, wobble) (centre, push) (wobble size, wobble speed, swirl, ripple)
out vec4 o;
vec2 warp(vec2 p, vec4 a, vec4 b, vec4 c){
  vec2 q = p - b.xy; float r = length(q), T = uTime*c.y;
  float z = pow(a.x, pow(a.y, r*2. - 1.));
  q /= z;
  q = rot(a.z + c.z*exp(-r*r*6.))*q;
  q *= 1. + c.w*sin(r*22. - uTime*3.);
  q += a.w*.0045*vec2(sin(T*.333 + c.x*(p.x*11.7 - p.y*4.1)) + cos(T*.753 - c.x*(p.x*7.3 - p.y*8.9)),
                      cos(T*.375 - c.x*(p.x*9.6 + p.y*6.2)) + sin(T*.825 + c.x*(p.x*5.4 + p.y*10.8)));
  return q + b.xy + b.zw;
}
vec3 light(vec4 h){ float m = max(h.r, max(h.g, h.b)); return h.rgb/max(m, 1e-5)*pow(clamp(log(1.+m*3.)*.31, 0., 1.), 1.1); }   // brightness rolls off, colour never washes out
void main(){
  vec2 uv = gl_FragCoord.xy/uRes, as = vec2(uRes.x/uRes.y, 1.), p = (uv-.5)*as;
  // two warps at once, one eating the other in a shape: sweep, rings, noise or pinwheel
  float m = uBlendKind < .5 ? p.x*.5+.5 : uBlendKind < 1.5 ? length(p) : uBlendKind < 2.5 ? fbm(p*3.+uSeed) : fract(atan(p.y,p.x)*3./6.2832 + length(p));
  float w = smoothstep(m-.15, m+.15, uBlend*1.3 - .15);
  vec2 q = mix(warp(p, uWa[0], uWa[1], uWa[2]), warp(p, uWb[0], uWb[1], uWb[2]), w);
  if(uPass < .5){                                    // the flame keeps glowing where it was, and barely drifts
    q = mix(p, q, .35); o = textureLod(uPrev, q/as+.5, 0.)*uKeep; o = max(o - 1e-4, 0.); return;
  }
  vec2 px = 1./uRes, s = q/as + .5 + (vec2(h21(vec2(fract(uTime*7.13)*91., 3.)), h21(vec2(5., fract(uTime*5.71)*83.))) - .5)*px;   // nudged by part of a pixel, or the grid shows as lines
  float ca = .0004 + .003*uBeat;
  vec3 c = vec3(textureLod(uPrev, (s-.5)*(1.+ca)+.5, 0.).r, textureLod(uPrev, s, 0.).g, textureLod(uPrev, (s-.5)*(1.-ca)+.5, 0.).b);
  vec3 nb = textureLod(uPrev, s+vec2(px.x,0), 0.).rgb + textureLod(uPrev, s-vec2(px.x,0), 0.).rgb + textureLod(uPrev, s+vec2(0,px.y), 0.).rgb + textureLod(uPrev, s-vec2(0,px.y), 0.).rgb;
  c += (c - nb*.25)*(.17 + .16*uTreb);               // keeps the smoke stringy instead of blurring away
  c = hue(c, .006 + .02*uMid + .10*uBeat);
  float avg = dot(textureLod(uPrev, vec2(.5), 12.).rgb, vec3(.333));
  c *= .974*mix(1., clamp(.24/max(avg,.01), .7, 1.03), .15);
  c -= min(c.r, min(c.g, c.b))*.03 + .0015;
  vec3 f = light(textureLod(uFlame, uv, 1.));
  vec3 lim = c/max(1., max(c.r,max(c.g,c.b))/.9); c = lim;
  c = max(c, f*(.62 + .35*uBeat));
  // the music itself, drawn as a glowing thread
  float a = atan(p.y, p.x), y = texture(uWave, vec2(abs(a)/3.1416*.9 + .05, .5)).r - .5;
  float d = abs(length(p) - (.20 + .10*sin(uTime*.23) + .28*y)); c += pal(a/6.2832 + uTime*.05)*exp(-d*uRes.y*.55)*(.35 + uBeat*.8)*uLevel*uSignal;
  o = vec4(clamp(c, 0., 1.), 1.);
}

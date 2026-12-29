// DREAM mode, step 1: a living fractal flame. Every vertex plays its own short chaos game and lands
// as one grain of light. The recipe (affine maps + bends) is morphed on the CPU, see dream.h.
uniform vec2 uRes;
uniform float uFrame, uFlSym, uGain;
uniform vec4 uXA[5];     // map: x axis, y axis
uniform vec4 uXB[5];     // offset, colour, cumulative chance
uniform float uXV[70];   // 14 bend amounts per map
uniform vec4 uFlCam;     // centre, scale, turn
uniform vec3 uPalette[8];
out vec3 vCol;
uint st;
uint pcg(uint v){ uint s = v*747796405u + 2891336453u; uint w = ((s >> ((s >> 28u) + 4u)) ^ s)*277803737u; return (w >> 22u) ^ w; }
float rnd(){ st = pcg(st); return float(st >> 8u)*(1./16777216.); }
void main(){
  st = pcg(uint(gl_VertexID) + pcg(uint(uFrame)));
  vec2 p = vec2(rnd(), rnd())*2. - 1.; float c = rnd();
  for(int i=0;i<18;i++){
    float k = rnd(); int j = 0; for(int n=0;n<4;n++) if(k > uXB[n].w) j = n+1; else break;
    vec2 q = uXA[j].xy*p.x + uXA[j].zw*p.y + uXB[j].xy;
    float r2 = dot(q,q) + 1e-6, r = sqrt(r2), a = atan(q.x, q.y); vec2 o = vec2(0.); int b = j*14; float v;
    v = uXV[b];    if(v != 0.) o += v*q;
    v = uXV[b+1];  if(v != 0.) o += v*sin(q);
    v = uXV[b+2];  if(v != 0.) o += v*q/r2;
    v = uXV[b+3];  if(v != 0.){ float s = sin(r2), z = cos(r2); o += v*vec2(q.x*s - q.y*z, q.x*z + q.y*s); }
    v = uXV[b+4];  if(v != 0.) o += v*vec2((q.x-q.y)*(q.x+q.y), 2.*q.x*q.y)/r;
    v = uXV[b+5];  if(v != 0.) o += v*vec2(a/PI, r - 1.);
    v = uXV[b+6];  if(v != 0.) o += v*r*vec2(sin(a+r), cos(a-r));
    v = uXV[b+7];  if(v != 0.) o += v*r*vec2(sin(a*r), -cos(a*r));
    v = uXV[b+8];  if(v != 0.) o += v*a/PI*vec2(sin(PI*r), cos(PI*r));
    v = uXV[b+9];  if(v != 0.) o += v/r*vec2(cos(a)+sin(r), sin(a)-cos(r));
    v = uXV[b+10]; if(v != 0.){ float t = a*.5 + (rnd() < .5 ? 0. : PI); o += v*sqrt(r)*vec2(cos(t), sin(t)); }
    v = uXV[b+11]; if(v != 0.) o += v*vec2(sin(a)*cos(r), cos(a)*sin(r));
    v = uXV[b+12]; if(v != 0.) o += v*4./(r2+4.)*q;
    v = uXV[b+13]; if(v != 0.){ float t = (atan(q.y,q.x) + 2.*PI*floor(rnd()*3.))/3.; o += v*pow(r, .3333)*vec2(cos(t), sin(t)); }
    p = o; c = (c + uXB[j].z)*.5;
    if(!(dot(p,p) < 1e6)) p = vec2(rnd(), rnd())*2. - 1.;
  }
  if(uFlSym > 1.5) p = rot(2.*PI/uFlSym*floor(rnd()*uFlSym))*p;
  p = rot(uFlCam.w)*(p - uFlCam.xy)*uFlCam.z;
  gl_Position = vec4(p*2.*vec2(uRes.y/uRes.x, 1.), 0., 1.); gl_PointSize = 1.;
  float f = fract(c)*7.; int i = int(f); vCol = mix(uPalette[i], uPalette[min(i+1,7)], f - float(i))*uGain;
}

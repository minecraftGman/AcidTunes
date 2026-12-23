// TRIP mode, transport pass. The canvas is noise that never stops moving. Regions are force
// fields: each one says where the grains at a pixel come FROM, how much light lives there and
// what tint it has. Structure is what the noise piles up into. rgb = light, a = grain.
uniform sampler2D uPrev, uSpec;
uniform vec2 uRes;
uniform float uTime, uFrame, uBass, uMid, uTreb, uLevel, uBeat, uSignal, uVortex, uVAng, uEnd, uSeed, uTrip;
uniform vec4 uRA[20];   // x, y, radius, type
uniform vec4 uRB[20];   // seed, strength, rotation, age
uniform vec4 uWv[8];    // x, y, age, seed   (shockwaves)
uniform int uNR;
uniform vec4 uCam;    // map rotation, map zoom, mirror count, mirror amount
uniform vec4 uFlow;   // zoom, spin, drift x, drift y (whole-screen motion)
uniform vec4 uWarp;   // wave size, wave speed, border warp, unused
uniform vec2 uVC;     // whirlpool centre
out vec4 o;

uint pcg(uint v){ uint s = v*747796405u + 2891336453u; uint w = ((s >> ((s >> 28u) + 4u)) ^ s)*277803737u; return (w >> 22u) ^ w; }
float rnd(ivec2 p, int k){ return float(pcg(uint(p.x) + pcg(uint(p.y) + pcg(uint(k)))))*(1./4294967296.); }
vec2 rnd2(vec2 c, float s){ ivec2 i = ivec2(floor(c)); int k = int(s*997.); return vec2(rnd(i,k), rnd(i,k+7919)); }
float r1(vec2 c, float s){ return rnd(ivec2(floor(c)), int(s*997.)+31); }
vec3 rb(float h){ return clamp(abs(fract(h+vec3(0.,2./3.,1./3.))*6.-3.)-1., 0., 1.); }
float spec(float x){ return texture(uSpec, vec2(clamp(x,0.,1.),.5)).r; }
vec2 curl(vec2 p){ float e=.06; return vec2(vn(p+vec2(0,e))-vn(p-vec2(0,e)), vn(p-vec2(e,0))-vn(p+vec2(e,0)))/(2.*e); }

#define PX (1./1080.)
float T, B, H;
vec2 V; vec3 E; float ic, im;        // displacement, light, colour refresh, grain refresh

// pull grains onto the zero line of f; returns closeness 0..1
float sand(float f, vec2 g, float w, float spd){
  float l = length(g)+1e-4, d = f/l;
  V = -g/l*sign(d)*min(abs(d)*.35, spd*PX);
  return exp(-abs(d)/w);
}
float chladni(vec2 q, float n, float m){ return cos(n*q.x)*cos(m*q.y) - cos(m*q.x)*cos(n*q.y); }

void op(int ty, vec2 q, float s, float R, float age){
  float r = length(q), a = atan(q.y,q.x), k = q.x*0.;
  V = vec2(0); E = vec3(.5); ic = .2; im = .3;
  if(ty == 0){                       // cones: grains stream from cell centres to white vertices
    vec2 g = q*(4.2+2.*s); vec2 i = floor(g), f = fract(g); float d1=9., d2=9., d3=9.; vec2 c1=vec2(0), id=vec2(0);
    for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ vec2 o2=vec2(x,y); vec2 h=.5+.4*sin(T*.25+6.28*rnd2(i+o2,s)); vec2 dv=o2+h-f; float d=length(dv);
      if(d<d1){d3=d2;d2=d1;d1=d;c1=dv;id=i+o2;} else if(d<d2){d3=d2;d2=d;} else if(d<d3) d3=d; }
    V = -normalize(c1+1e-4)*8.*PX;
    float vert = exp(-(d3-d1)*9.), edge = exp(-(d2-d1)*22.);
    E = mix(vec3(.45), rb(r1(id,s)+T*.01), .62)*(.5+.5*d1) + vert*1.5 + edge*.3; ic=.10; im=.34;
  } else if(ty == 1){                // hex mesh: triangular lattice condenses out of the grains
    q += .012*vec2(sin(q.y*17.+T), cos(q.x*15.-T*.8));
    float fr = 21.+8.*s; vec2 g = q*fr; float best=9.; vec2 bn=vec2(1,0); float ln=0.;
    for(int i=0;i<3;i++){ float an=float(i)*1.0472; vec2 n=vec2(-sin(an),cos(an)); float d=dot(g,n)/.8660; d=d-floor(d+.5); if(abs(d)<abs(best)){best=d;bn=n;} ln += exp(-abs(d)*15.); }
    V = -bn*sign(best)*min(abs(best)*.35/fr, 5.*PX);
    float node = smoothstep(1.7,2.7,ln);
    vec3 tint = mix(vec3(1.), rb(q.x*1.6+q.y*2.3+s+T*.02), .55);
    E = tint*(min(ln,1.)*1.15) + node*2.2 + tint*.03; ic=.3; im=.3;
  } else if(ty == 2){                // vibrating plate: sand drains to the X / clover lines
    vec2 u = q/R*(3.5+.25*sin(T*.4)); float n=3.+floor(mod(s*31.,3.)), m=1.+floor(mod(s*17.,2.));
    n += .12*sin(T*.7+s*9.); float e=.02;
    float f = chladni(u,n*.62,m*.62);
    vec2 gr = vec2(chladni(u+vec2(e,0),n*.62,m*.62)-chladni(u-vec2(e,0),n*.62,m*.62), chladni(u+vec2(0,e),n*.62,m*.62)-chladni(u-vec2(0,e),n*.62,m*.62))/(2.*e)*(3.5/R);
    float c = sand(f, gr, .0050, 7.);
    float far = sand(f, gr, .03, 7.);
    E = vec3(1.,.97,.93)*c*2.1 + rb(vn(q*9.+s*7.)*1.6+T*.03)*(far*.22 + .07*smoothstep(.45,.75,vn(q*22.+T*.3))*2.); ic=.24; im=.34;
  } else if(ty == 3){                // spinning orb: grains smeared into concentric glowing arcs
    float x = r/R; float w = .26*(1.-.55*x)*(1.+.6*B);
    vec2 src = rot(-w)*q*1.012; V = q-src;
    float arcs = vn(vec2(x*34.+s*50., a*.6+T*1.4))*vn(vec2(x*13.+s*9., T*.3));
    float core = exp(-x*x*(15.-5.*B));
    E = vec3(1.,.98,.95)*core*1.2 + mix(vec3(1.),rb(x*1.9+s+a*.16+T*.05),.62)*smoothstep(.2,.55,arcs)*1.5 + .10;
    E += mix(vec3(1.),rb(a*.16+s),.45)*exp(-abs(x-.82-.03*sin(a+T))*48.)*1.2; ic=.16; im=.12;
  } else if(ty == 4 || ty == 5){     // tiles / pearls: every cell feeds back into itself
    q += .02*vec2(sin(q.y*9.+T*.5+s*6.), cos(q.x*8.-T*.4));
    float fr = (ty==4 ? 10. : 11.)+3.*s; vec2 g=q*fr, i=floor(g), f=fract(g)-.5; vec2 h=rnd2(i,s);
    float sp = spec(.05+.75*h.x);
    if(ty==4){
      f = rot((h.x-.5)*.5)*f; vec2 af=pow(abs(f),vec2(5.)); float b=pow(af.x+af.y,.2)/(.36+.06*h.y);
      vec2 src = rot(.05*(h.y-.5))*f*(1.045+.03*B); V = rot(-(h.x-.5)*.5)*(f-src)/fr;
      float in_ = smoothstep(1.02,.96,b), rim = exp(-abs(b-.93)*26.);
      float pulse = smoothstep(-.1,.7,sin(T*3.2+h.x*20.));
      E = in_*(rim*(2.3*pulse+.5)*mix(vec3(1.),rb(h.x*2.+T*.1+a*.16),.4) + mix(vec3(.6),rb(h.y+T*.04),.6)*.5 + vec3(1.,.97,.9)*exp(-b*b*9.)*1.1);
      ic = b>.98 ? .4 : mix(.05,.55,rim); im = .13;
    } else {
      float d=length(f)/(.34+.12*sp); vec2 src=rot(-.42)*f*1.01; V=(f-src)/fr;
      float in_=smoothstep(1.1,.85,d);
      E = in_*(1.15-.55*d)*mix(vec3(1.),rb(d*1.1+h.x+T*.05),.16+.3*smoothstep(.7,1.,d))*(.25+1.2*vn(vec2(d*9.+h.x*9.-T,h.y*30.))); ic=.22; im=.11;
    }
  } else if(ty == 6){                // labyrinth: smooth contour rings around drifting seeds
    vec2 g=q*(12.+5.*s)+.25*vec2(vn(q*20.+T*.2),vn(q*20.+7.)), i=floor(g), f=fract(g); float sm=0.; vec2 dr=vec2(0);
    for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ vec2 o2=vec2(x,y); vec2 h=.5+.42*sin(T*.35+6.28*rnd2(i+o2,s)); vec2 dv=o2+h-f; float e=exp(-9.*length(dv)); sm+=e; dr+=dv*e; }
    float d=-log(sm)/9.; float ring=.5+.5*cos(d*21.-1.2+B*2.);
    E = vec3(1.,.96,.93)*smoothstep(.38,.72,ring)*1.15*mix(vec3(1.),rb(d*2.+s),.14); V=normalize(dr+1e-4)*1.2*PX; ic=.32; im=.26;
  } else if(ty == 7){                // mirror-triangle pinwheels
    vec2 g = rot(T*.05)*q*(6.2+2.5*s); float id=0., near=9.;
    for(int i=0;i<6;i++){ float an=float(i)*.5235988; vec2 n=vec2(cos(an),sin(an)); float d=dot(g,n)*((i&1)==0 ? 2. : 1.1547005); id+=floor(d); near=min(near,abs(fract(d+.5)-.5)); }
    float ph = id/3. + floor(T*.25)/3.;
    E = rb(floor(ph*3.+.01)/3.)*(.85+.3*B) + exp(-near*26.)*.22 + exp(-length(fract(g)-.5)*0.)*.03; V = curl(q*8.+T*.2)*1.2*PX; ic=.34; im=.2;
  } else if(ty == 8){                // moire fans: two pencils of rays beating, split into RGB
    vec2 p1=vec2(-.16-.05*sin(T*.3),-.10)*R/.25, p2=vec2(.15,.12+.04*cos(T*.27))*R/.25;
    float A=atan(q.y-p1.y,q.x-p1.x), C=atan(q.y-p2.y,q.x-p2.x); float n=floor(34.+16.*s);
    vec3 sh=vec3(0.,2.09,4.19);
    vec3 c = .5+.5*cos(A*n+sh+T*1.5); vec3 d = .5+.5*cos((A-C)*n*.8+sh*.6-T);
    E = pow(c,vec3(1.5))*(.25+1.0*d)+.02; E = mix(E, E*E*1.5, .5); V=normalize(q-p1)*2.5*PX; ic=.42; im=.22;
  } else if(ty == 9){                // spiral waves, acid green / magenta
    float ph=0.; vec2 w=q/R; w+=.25*vec2(vn(w*3.+T*.1),vn(w*3.+7.-T*.1));
    for(int i=0;i<7;i++){ vec2 c=(rnd2(vec2(i,3.),s)-.5)*2.1; c+=.08*vec2(sin(T*.3+float(i)),cos(T*.26+float(i)*2.)); vec2 d=w-c; ph+=((i&1)==0?1.:-1.)*(atan(d.y,d.x)); ph += 1.6*log(length(d)+.06)*((i&2)==0?1.:-1.); }
    float b=sin(ph+9.*vn(w*4.)+5.*vn(w*9.)-T*(1.3+B)); 
    E = mix(vec3(.12,.95,.05),vec3(.78,.05,.82),smoothstep(-.12,.12,b))*(.25+.85*smoothstep(.05,.45,abs(b))) ; E=mix(E,vec3(.2,.02,.35),exp(-abs(b)*9.)*.8); V=curl(q*7.+s)*1.*PX; ic=.32; im=.18;
  } else if(ty == 10){               // sorted scanlines
    float row=floor(gl_FragCoord.y*1080./uRes.y/2.); float n=vn(vec2(row*.31,s*40.+T*.35)), h=rnd(ivec2(row,3),int(T*3.));
    V=vec2((n-.35)*46.+(h-.5)*22.,0.)*PX; V = rot(0.)*V;
    float band=smoothstep(.47,.66,vn(vec2(row*.12+s*90.,T*.35)))*(.12+1.5*pow(vn(vec2(q.x*9.+s*9.+T*n*3.,row*.8)),1.6))+.10*step(.8,h);
    E = band*mix(vec3(1.),rb(row*.017+s),.32)*1.3+.02; ic=.17; im=.36;
  } else if(ty == 11){               // luminous smoke: fast curl flow, keeps whatever colour it swallows
    vec2 w=q*4.5+s*20.; vec2 c=curl(w+T*.12)+.5*curl(w*2.7-T*.2); V=c*(5.5+5.*B)*PX;
    float n=fbm(w*.9+c*.35+T*.06); float hu=fbm(w*.45+9.)*2.2+T*.03+s;
    E = mix(vec3(1.,.98,.94),rb(hu),.45)*(.28+1.1*smoothstep(.3,.72,n))+.12*smoothstep(.55,.8,n); ic=.06; im=.26;
  } else if(ty == 12){               // cheese: soft black discs in pale tissue
    vec2 w=q/R; float d=9.;
    for(int i=0;i<4;i++){ vec2 c=(rnd2(vec2(i,9.),s)-.5)*2.2; c+=.05*sin(T*.4+float(i)*vec2(1.,2.)); d=min(d,length(w-c)-(.42+.25*rnd(ivec2(i,4),int(s*991.)))); }
    vec2 g=w*6., i=floor(g), f=fract(g); float ds=9.; for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ vec2 o2=vec2(x,y),h=rnd2(i+o2,s); ds=min(ds,length(o2+.2+.6*h-f)-(.12+.24*h.x)); }
    float big=smoothstep(-.03,.05,d), sm=smoothstep(-.02,.07,ds); float rim=exp(-abs(d-.01)*22.);
    E = vec3(.80,.79,.77)*big*mix(1.,sm,smoothstep(.08,.16,d)) + rim*vec3(.9,.45,.2)*.28 + (1.-big)*mix(vec3(.4),rb(s*3.+w.y*.3),.35)*.95*smoothstep(-.06,-.25,d); V=curl(q*12.)*1.6*PX; ic=.2; im=.16;
  } else if(ty == 13){               // tumbling striped shards on black
    vec2 g=q*(13.+4.*s), i=floor(g), f=fract(g)-.5; vec2 h=rnd2(i,s); f=rot(h.x*6.28+T*(h.y-.5)*1.4)*(f-(h-.5)*.25);
    float in_=step(abs(f.x),.42)*step(abs(f.y),.30)*step(.18,h.y); float st=.45+.55*sin(f.y*38.+h.x*9.);
    E = in_*mix(vec3(1.),rb(h.x*3.),.45)*(.25+.8*st); V=vec2(cos(h.x*6.28),sin(h.x*6.28))*2.*PX; ic=.38; im=.24;
  } else if(ty == 14){               // RGB mosaic
    ivec2 c=ivec2(floor((gl_FragCoord.xy*1080./uRes.y)/7.)); int fr=int(T*7.+rnd(c,5)*7.); float h=rnd(c,fr);
    E = rb(floor(h*6.)/6.+.0)*step(.16,rnd(c,fr+99))*(.75+.4*B)+.02; ic=.7; im=.12;
  } else if(ty == 15){               // aurora ridges: caustic crest between violet and cyan slopes
    vec2 w=q+.03*vec2(sin(q.y*14.+s*9.+T*.5),0.)+.02*vec2(0.,sin(q.x*21.-T*.3)); float fr=6.+3.*s; float x=w.x*fr+.5*vn(w*7.+s*5.); float d=fract(x)-.5;
    V=vec2(-sign(d)*min(abs(d)/fr*.2,5.*PX),2.*PX);
    E = mix(vec3(.62,.12,.75),vec3(.08,.6,.68),smoothstep(-.25,.25,d))*(1.05*exp(-abs(d)*2.4)) + vec3(1.,.93,.5)*exp(-abs(d)*34.)*1.4; ic=.13; im=.27;
  } else if(ty == 16){               // frost fractal ringed by thin rainbow contours
    vec2 z=q/R*1.25, c=vec2(-.745+.03*sin(T*.12+s*6.),.186+.03*cos(T*.1)); z*=1.35; float it=0.; float dz=1.; for(int i=0;i<26;i++){ dz=2.*length(z)*dz; z=vec2(z.x*z.x-z.y*z.y,2.*z.x*z.y)+c; if(dot(z,z)>64.) break; it+=1.; }
    float L=length(z), de=.5*L*log(max(L,1.001))/dz; float inn=step(25.5,it);
    float ln=pow(.5+.5*cos(log(de+1e-4)*7.+T*1.2),5.);
    vec3 c3=vec3(pow(.5+.5*cos(log(de+1e-4)*7.+T*1.2-.5),5.),ln,pow(.5+.5*cos(log(de+1e-4)*7.+T*1.2+.5),5.));
    E = c3*.75*smoothstep(1.6,.0,de) + vec3(.42,.52,.56)*smoothstep(.02,.002,de)*(.2+.9*vn(q*60.)) + inn*vec3(.24,.30,.34)*(.1+1.5*pow(vn(q*70.+T*.3),2.)); ic=.3; im=.24;
  } else if(ty == 17){               // greek key
    vec2 g=rot(.785)*q*(8.+3.*s), i=floor(g), f=fract(g)-.5; if(mod(i.x+i.y,2.)<.5) f.x=-f.x; float c=max(abs(f.x),abs(f.y))+ (f.x>f.y?.0:.125)*(f.x+f.y>0.?1.:-1.)*.5; float v=sin(c*25.1+T*.6);
    float ed=exp(-abs(v)*5.); E = mix(vec3(.02,.03,.05),vec3(.42,.47,.52),smoothstep(-.1,.1,v)) + ed*mix(vec3(1.,.42,.05),vec3(.05,.3,.95),step(0.,v))*.7; ic=.34; im=.1;
  } else if(ty == 18){               // tendrils: thick glowing threads through black
    vec2 u=q*5.6+s*30.+vec2(T*.05,0.); float e=.04; float f=vn(u)-.5+.25*(vn(u*2.1)-.5); vec2 gr=vec2(vn(u+vec2(e,0))-vn(u-vec2(e,0)),vn(u+vec2(0,e))-vn(u-vec2(0,e)))/(2.*e)*5.6;
    float c=sand(f,gr,.007,6.); float far=sand(f,gr,.04,6.);
    E=mix(vec3(1.),rb(vn(u*.7)*2.+T*.03),.28)*c*1.4+rb(vn(u)*2.+.3)*far*.34+rb(vn(u*.5)*2.)*.10; ic=.18; im=.15;
  } else {                           // 19 lungs: white dust packed in kissing spheres
    vec2 w=q/R*1.15; float d=9., sp=9.; for(int i=0;i<3;i++){ float an=float(i)*2.094+1.57+3.14; vec2 c=vec2(cos(an),sin(an))*.56; d=min(d,abs(length(w-c)-.47)); sp=min(sp,length(w-c)); }
    float spine=exp(-min(min(abs(w.x)+max(0.,w.y-.0)*.0,1.),length(w))*7.)*smoothstep(-.1,.75,w.y+.75);
    V=(normalize(q+1e-4)*2.-vec2(0.,1.))*2.*PX; float in_=smoothstep(.5,.42,sp);
    E=vec3(.97,.90,1.)*(in_*.30+exp(-d*26.)*.65+spine*.75+exp(-length(w)*6.)*.9)+.015; ic=.17; im=.42;
  }
}

mat2 foldM(vec2 q, float n){ float a=atan(q.y,q.x); if(a<0.) a+=2.*PI; float sg=2.*PI/n, k=floor(a/sg), m=a-k*sg; float t=(m>sg*.5?k+1.:k)*sg; float c=cos(t), z=sin(t); return m>sg*.5 ? mat2(c,z,z,-c) : mat2(c,-z,z,c); }
void main(){
  T=uTime; B=uBass*uBass; H=uTreb;
  vec2 FC=gl_FragCoord.xy, uv=FC/uRes; float asp=uRes.x/uRes.y; float up=max(uRes.y/1080.,.5);
  vec2 p=(uv-.5)*vec2(asp,1.);
  int F=int(uFrame);
  float n0=mix(rnd(ivec2(FC/2.),F),rnd(ivec2(FC),F+77),.3); n0=clamp((n0-.5)*1.5+.5,0.,1.);
  // whirlpool: wind the whole map of regions around the centre
  vec2 pc=p-uVC; float rr=length(pc); float wa=uVAng*exp(-rr*rr*7.); mat2 W=rot(-wa); vec2 sp=uVC+W*pc;
  // the whole map turns and zooms; some scenes mirror it, dissolving in grain by grain
  mat2 J=mat2(1.); if(rnd(ivec2(FC/3.),F/3+5)<uCam.w){ J=foldM(sp,uCam.z); sp=J*sp; }
  mat2 CR=rot(uCam.x); sp=CR*sp*uCam.y; sp+=uWarp.x*vec2(sin(sp.y*5.+T*uWarp.y),cos(sp.x*5.-T*uWarp.y*.8)); J=CR*J;
  // ragged region map: warped power diagram, and each grain picks its side at random near borders
  vec2 wp=sp+uWarp.z*(vec2(fbm(sp*3.1+uSeed+T*.03),fbm(sp*3.1+uSeed+17.-T*.03))-.47)+.035*(vec2(vn(sp*15.+T*.2),vn(sp*15.+31.))-.5);
  float dith=(rnd(ivec2(FC/(3.*up)),F/2)-.5)*.16+(vn(sp*42.+T*.6)-.5)*.34;
  float bw=0.; int bi=-1;
  for(int i=0;i<uNR;i++){ float R=uRA[i].z*uRB[i].y; if(R<.004) continue; float w=1.-length(wp-uRA[i].xy)/R; w+= dith*(i%2==0?1.:-1.)*.9; if(w>bw){bw=w;bi=i;} }
  bool isStatic=false; float tear=.35, wk=0., crisp=0.;
  if(bi>=0){ vec4 a=uRA[bi], b=uRB[bi]; mat2 Q=rot(b.z); vec2 q=Q*(sp-a.xy); int ty=int(a.w+.5); crisp=(ty==1||ty==2||ty==4||ty==5||ty==6||ty==18||ty==3)?1.:0.; op(ty,q,b.x,a.z,b.w); tear = ty==11 ? 1.5 : (ty==0||ty==15||ty==19||ty==3) ? .8 : (ty==14||ty==7||ty==8||ty==17) ? .12 : .35; V=(((V*Q)*J)*W)/uCam.y; E*=.88+.42*B+.35*uBeat; float bd=smoothstep(.22,.0,bw); tear=mix(tear,1.35,bd*.85); ic*=1.-.6*bd; }
  else {                              // ground: static that combs itself into coloured fur
    vec2 c=curl(sp*7.+T*.12)+.6*curl(sp*19.-T*.2); float g=smoothstep(.5,.82,uSignal);
    V=c*4.5*PX*g; float hu=fbm(sp*2.3+uSeed*3.)*2.6+T*.02; float n=fbm(sp*5.+3.+T*.05);
    E=mix(vec3(.5),mix(vec3(.8),rb(hu),.6)*(.15+1.3*smoothstep(.2,.65,n)),g*.95); ic=mix(.5,.06,g); im=mix(1.,.3,smoothstep(.12,.6,uSignal)); isStatic=true; tear=1.5*g; V=(V*J)*W;
  }
  V*=.7+.6*uTrip*(.4+.6*uLevel)+.8*uBeat*uTrip;
  V+=(curl(sp*9.+uSeed-T*.3)*(.8+1.6*H)+curl(sp*31.+uSeed+T*.5)*(1.1+1.2*H))*PX*uTrip*smoothstep(.2,.6,uSignal);
  // whirlpool drags the grains too
  float om=uVortex*.055*exp(-rr*rr*5.); V+=pc-rot(-om)*pc*(1.+.006*abs(uVortex));
  V+=(p*uFlow.x+vec2(-p.y,p.x)*uFlow.y+uFlow.zw)*uTrip*smoothstep(.3,.7,uSignal)*(.35+.9*B+1.1*uBeat);
  // shockwaves shove the noise outward and tint it by direction
  for(int i=0;i<8;i++){ vec4 w=uWv[i]; if(w.z<0.) continue; vec2 d=p-w.xy; float l=length(d)+1e-4, R=.02+w.z*(.20+.12*fract(w.w*7.)); float x=(l-R)/(.022+.03*min(w.z,1.5)); if(abs(x)>3.) continue;
    float k=exp(-x*x)*exp(-w.z*.55); float hu=atan(d.y,d.x)/6.2832+w.w+(x>0.?.5:0.);
    V+=d/l*k*7.*PX*uTrip; vec3 tint=mix(vec3(.5),rb(hu),.8)*.95; wk=max(wk,k); E=mix(E,tint,min(1.,k*.9)); ic=max(ic,k*.34); tear=max(tear,k*.9); }

  // self-displacement: the picture's own colours shove it around -> torn, feathered, crumpled
  vec4 b2=textureLod(uPrev,uv,2.), b4=textureLod(uPrev,uv,3.6);
  vec2 sd=vec2(b2.r-b2.g+.5*(b4.b-b4.g), b2.b-b2.r+.5*(b4.g-b4.r)) + .7*vec2(b2.a-b4.a,b2.g-b4.g)*2.;
  V+=sd*tear*(12.+8.*B+7.*uBeat)*PX*uTrip*smoothstep(.3,.7,uSignal);
  vec2 src=uv-V/vec2(asp,1.); vec2 px=1./uRes; vec2 d1=px*1.15*up, d2=px*3.4*up;
  vec4 c0=textureLod(uPrev,src,0.);
  vec4 s1=textureLod(uPrev,src+vec2(d1.x,0),0.)+textureLod(uPrev,src-vec2(d1.x,0),0.)+textureLod(uPrev,src+vec2(0,d1.y),0.)+textureLod(uPrev,src-vec2(0,d1.y),0.);
  float s2=textureLod(uPrev,src+d2*.75,0.).a+textureLod(uPrev,src-d2*.75,0.).a+textureLod(uPrev,src+vec2(d2.x,-d2.y)*.75,0.).a+textureLod(uPrev,src+vec2(-d2.x,d2.y)*.75,0.).a;
  vec3 C=c0.rgb+(c0.rgb-s1.rgb*.25)*.30 + (c0.rgb-textureLod(uPrev,src,3.4).rgb)*(tear>.7?.34:.07);
  // grain: band-pass growth makes the noise knit itself into short worms; fresh noise re-rolls them
  float g=(c0.a+s1.a)*.2; float M=c0.a+(g-s2*.25)*.34+(.5-c0.a)*.04;
  // light goes in as coloured grit, not as paint: the flow then drags it out into strands
  {
    ivec2 k1=ivec2(FC/max(2.2*up,1.)), k2=ivec2(src*uRes/(5.*up));
    vec3 gr=vec3(rnd(k1,F+11),rnd(k1,F+12),rnd(k1,F+13)); float gl=rnd(k1,F+14), gc=rnd(k2,F/3);
    vec3 grit=mix(vec3(gl),gr,.38)*.75+gc*.25; grit=pow(grit*1.12,vec3(2.2))*2.6;
    if(tear>.7){ vec2 u=sp*38.+V*300.; vec2 u2=sp*13.+T*.15; vec3 mid=vec3(vn(u+T),vn(u+19.-T),vn(u+43.+T*.7)); mid=mix(vec3(vn(u2)),mid,.6);
      E*=mix(vec3(1.),smoothstep(.22,.78,mid)*1.9,.85); }
    float am=(ic>.5?.35:mix(.92,.5,crisp))*max(smoothstep(.25,.6,uSignal)*(isStatic?1.:1.),wk); E*=mix(vec3(1.),grit,am);
  }
  C=mix(C,E,clamp(ic,0.,1.));
  
  M=mix(M,n0,clamp(im*(1.15+.5*H),0.,1.));
  // ending: static eats the picture from the centre outward behind a rainbow front
  if(uEnd>0.){ float R=uEnd*1.35, e=length(p)-R+.10*(fbm(p*5.+T*.2)-.5); float in_=smoothstep(.02,-.05,e); C=mix(C,vec3(.5)+(vec3(rnd(ivec2(FC/2.),F+1),rnd(ivec2(FC/2.),F+2),rnd(ivec2(FC/2.),F+3))-.5)*.5*(1.-uEnd),in_*.5); M=mix(M,n0,in_*(.3+.7*uEnd)); float fr=exp(-e*e*260.)*(1.-uEnd*.7); C=mix(C,rb(atan(p.y,p.x)/6.2832+T*.05)*1.7*n0*n0+.1,fr*.3); }
  float live=smoothstep(.02,.12,uSignal); C=mix(vec3(.5),C,live); M=mix(n0,M,live);
  o=vec4(clamp(C,0.,1.2),clamp(M,0.,1.));
}

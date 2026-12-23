// TRIP mode, developing pass: light x grain, colour speckle, halo, hard contrast.
uniform sampler2D uSig;
uniform vec2 uRes;
uniform float uTime, uFrame, uSignal, uBeat, uBass, uTreb, uTrip, uVortex, uFlash, uHue;
out vec4 o;
void main(){
  vec2 uv=gl_FragCoord.xy/uRes, px=vec2(uRes.y/1080.)/uRes; vec2 p=uv-.5;
  float g=smoothstep(.12,.5,uSignal); vec2 ca=p*(.0012+.004*uBeat)*uTrip*g + px*vec2(1.5,.6)*g;
  vec4 a=textureLod(uSig,uv+ca,0.), b=textureLod(uSig,uv,0.), c=textureLod(uSig,uv-ca,0.);
  vec3 C=vec3(a.r,b.g,c.b), M=vec3(a.a,b.a,c.a);
  M=mix(vec3(b.a),M,.75*g);
  vec3 m=clamp((M-.5)*mix(1.25,1.7,g)+.5,0.,1.);
  vec3 x=C*mix(vec3(.12)+1.5*m, vec3(.22)+1.25*m, clamp(dot(C,vec3(.33)),0.,1.));
  vec3 bl=textureLod(uSig,uv,3.).rgb*.45+textureLod(uSig,uv,4.6).rgb*.35+textureLod(uSig,uv,6.).rgb*.2;
  x+=max(bl-.55,0.)*(.6+.5*uBeat)*g;
  x=max(hue(x,uHue*g),0.);
  float l=dot(x,vec3(.3,.59,.11)); x=mix(vec3(l),x,1.-.10*g); x+=(vec3(l)-x)*smoothstep(.45,1.1,l)*.35*g; x*=1.+.12*g;
  vec3 s=clamp(x,0.,1.); s=mix(s,s*s*(3.-2.*s),.75*g);
  o=vec4(s,1.);
}

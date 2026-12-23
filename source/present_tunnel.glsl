// TUNNEL mode final pass: breathing / melting, radial chroma, mip bloom, tone, strobe.
uniform sampler2D uSim;
uniform vec2 uRes;
uniform float uTime, uBeat, uBass, uTrip, uFlash, uInvert, uBreath;
out vec4 o;
void main(){
  vec2 uv = gl_FragCoord.xy/uRes;
  vec2 p = uv-.5;
  vec2 disp = vec2(fbm(p*3.+uTime*.2), fbm(p*3.-uTime*.17+4.)) - .5;
  uv += disp*(.006 + .025*uBass*uBass)*uTrip;
  uv = .5 + (uv-.5)*(1. - uBreath*.018*uTrip*(1.-2.*dot(p,p)));

  float ca = (.004 + .014*uBeat + .01*uBass)*uTrip;
  vec3 c;
  c.r = textureLod(uSim, .5+(uv-.5)*(1.+ca), 0.).r;
  c.g = textureLod(uSim, uv, 0.).g;
  c.b = textureLod(uSim, .5+(uv-.5)*(1.-ca), 0.).b;

  vec3 bl = textureLod(uSim,uv,2.).rgb*.45 + textureLod(uSim,uv,4.).rgb*.4 + textureLod(uSim,uv,6.).rgb*.35;
  vec3 glow = max(bl-.3, 0.);
  glow -= min(glow.r, min(glow.g, glow.b))*.85;          // coloured glow, not white haze
  c += glow*(1.3 + 1.6*uBeat);
  c -= min(c.r, min(c.g, c.b))*.25*smoothstep(.55,.95, min(c.r, min(c.g, c.b)));  // pull near-white back to colour
  c = c/(1. + .8*max(c-.75, 0.));                       // limiter: no clipping to white
  vec3 cc = clamp(c,0.,1.);
  c = cc*cc*(3.-2.*cc)*.6 + c*.45;
  c = mix(vec3(dot(c, vec3(.299,.587,.114))), c, 1.3);
  c = mix(c, 1.-c, uInvert);
  c = mix(c, vec3(1.), uFlash*.8);
  c *= mix(.5, 1., smoothstep(1.3,.35,length(p*vec2(1.2,1.))));
  c += (h21(gl_FragCoord.xy + fract(uTime)*311.)-.5)*.035;
  o = vec4(clamp(c,0.,1.), 1.);
}

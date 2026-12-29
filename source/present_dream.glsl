// DREAM mode, step 3: develop the flame's light, lay it over the smoke, mirror, glow.
uniform sampler2D uSim, uFlame;
uniform vec2 uRes;
uniform float uTime, uBeat, uBass, uTreb, uTrip, uSignal, uFlash, uInvert, uBreath, uFoldN, uFoldA, uEcho;
out vec4 o;
vec3 light(vec4 h){ float m = max(h.r, max(h.g, h.b)); return h.rgb/max(m, 1e-5)*pow(clamp(log(1.+m*3.)*.31, 0., 1.), 1.1); }   // brightness rolls off, colour never washes out
vec2 fold(vec2 q, float n){ float a = atan(q.y,q.x), r = length(q), s = 2.*PI/n; a = mod(a, s); a = abs(a - s*.5); return r*vec2(cos(a), sin(a)); }
void main(){
  vec2 uv = gl_FragCoord.xy/uRes, as = vec2(uRes.x/uRes.y, 1.), p = (uv-.5)*as;
  p *= 1. - uBreath*.02*uTrip - .03*uBeat;
  vec2 m = p; if(uFoldA > .01){ vec2 f = fold(rot(uTime*.03)*p, uFoldN); m = h21(floor(gl_FragCoord.xy/2.)) < uFoldA ? f : p; }
  vec2 u = m/as + .5;
  float ca = .002 + .006*uBeat;
  vec3 f = vec3(light(textureLod(uFlame, (u-.5)*(1.+ca)+.5, 0.)).r, light(textureLod(uFlame, u, 0.)).g, light(textureLod(uFlame, (u-.5)*(1.-ca)+.5, 0.)).b);
  vec3 s = textureLod(uSim, u, 0.).rgb;
  vec2 e = (u-.5)*vec2(-.62,.62)+.5; s = mix(s, max(s, textureLod(uSim, e, 0.).rgb), uEcho);
  // light the smoke from the side so it looks like something you could touch
  vec2 px = 1.5/uRes; float bump = dot(textureLod(uSim, u-px, 1.).rgb - textureLod(uSim, u+px, 1.).rgb, vec3(.6));
  s *= 1. + clamp(bump*3., -.6, .9);
  float l = clamp(dot(f, vec3(.45)), 0., 1.);
  vec3 c = s*1.05*(1.-l*.8) + f;
  vec3 g = light(textureLod(uFlame, u, 3.))*.26 + light(textureLod(uFlame, u, 5.))*.22 + textureLod(uSim, u, 5.).rgb*.10;
  g -= min(g.r, min(g.g, g.b))*.8;                     // coloured glow, not white haze
  c += g*(.45 + .7*uBeat);
  float mx = max(c.r, max(c.g, c.b)); c *= mx > .8 ? (.8 + .2*(1.-exp(-(mx-.8)*2.5)))/mx : 1.;   // brightest channel tops out, hue stays
  c = mix(vec3(dot(c, vec3(.3,.59,.11))), c, 1.2);
  c = mix(c, 1.-c, uInvert*.8); c = mix(c, vec3(1.), uFlash*.5);
  c *= mix(.6, 1., smoothstep(1.25, .35, length((uv-.5)*vec2(1.2,1.))));
  float n = h21(gl_FragCoord.xy + fract(uTime)*311.);
  c = mix(vec3(n)*.65, c, smoothstep(.02, .45, uSignal)) + (n-.5)*.02;    // like the other modes: silence is static
  o = vec4(clamp(c, 0., 1.), 1.);
}

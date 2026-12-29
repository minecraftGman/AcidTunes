in vec3 vCol; out vec4 o;
void main(){ o = vec4(vCol, dot(vCol, vec3(.333))); }

precision highp float;
#ifdef EXTERNAL
uniform highp samplerExternalOES uSrc;
#else
uniform highp sampler2D uSrc;
#endif
in vec2 vUv;
out vec4 color;
void main() { color = vec4(texture(uSrc, vUv).rgb, 1.0); }

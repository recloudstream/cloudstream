#version 310 es
// Motion compensation: buat frame pada waktu uT di antara uPrev dan uCur
precision highp float;
precision highp sampler2D;
layout(binding = 0) uniform sampler2D uPrev;
layout(binding = 1) uniform sampler2D uCur;
layout(binding = 2) uniform sampler2D uVec;
layout(binding = 3) uniform sampler2D uScene;
uniform float uT;
uniform int uMode;        // 0 = asli, 1 = interpolasi, 2 = bandingkan (kiri asli)
uniform vec2 uLumaSize;
in vec2 vUv;
out vec4 color;

float diff(vec3 a, vec3 b) { return dot(abs(a - b), vec3(0.299, 0.587, 0.114)); }

void main() {
    vec3 a0 = texture(uPrev, vUv).rgb;
    vec3 b0 = texture(uCur, vUv).rgb;
    if (uMode == 2 && abs(vUv.x - 0.5) < 0.0015) { color = vec4(1.0); return; }
    if (uMode == 0 || (uMode == 2 && vUv.x < 0.5)) {
        color = vec4(uT >= 0.999 ? b0 : a0, 1.0);
        return;
    }
    if (texelFetch(uScene, ivec2(0), 0).x > 0.5) {    // ganti adegan: jangan dicampur
        color = vec4(uT < 0.5 ? a0 : b0, 1.0);
        return;
    }
    vec2 grid = vec2(textureSize(uVec, 0));
    vec2 v = texture(uVec, vUv * uLumaSize / (8.0 * grid)).xy / uLumaSize;
    vec3 a = texture(uPrev, vUv - uT * v).rgb;
    vec3 b = texture(uCur, vUv + (1.0 - uT) * v).rgb;
    float dm = diff(a, b);
    // kalau dua sisi tidak cocok (objek tertutup/terbuka), pakai satu sisi saja
    vec3 res = mix(mix(a, b, uT), uT < 0.5 ? a : b, smoothstep(0.08, 0.25, dm));
    // lindungi elemen diam (subtitle tempel, logo) di atas latar bergerak
    float still = (1.0 - smoothstep(0.01, 0.04, diff(a0, b0))) * smoothstep(0.02, 0.10, dm);
    color = vec4(mix(res, mix(a0, b0, uT), still), 1.0);
}

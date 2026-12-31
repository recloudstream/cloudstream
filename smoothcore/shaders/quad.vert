#version 310 es
// uUvX / uUvY = matriks transformasi 2D dari SurfaceTexture
uniform vec3 uUvX;
uniform vec3 uUvY;
out vec2 vUv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vec3 h = vec3(p, 1.0);
    vUv = vec2(dot(uUvX, h), dot(uUvY, h));
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}

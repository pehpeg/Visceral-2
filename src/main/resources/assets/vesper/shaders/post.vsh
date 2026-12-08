#version 120
// A fullscreen triangle pair: the vertices are already in clip space.
varying vec2 uv;
void main() {
    gl_Position = vec4(gl_Vertex.xy, 0.0, 1.0);
    uv = gl_Vertex.xy * 0.5 + 0.5;
}

#version 120
// One step down the bloom chain: a 13-tap filter that halves the size without flicker or blocky steps.
uniform sampler2D tex;
uniform vec2 texel;   // one pixel of the source
varying vec2 uv;

vec3 t(float x, float y) { return texture2D(tex, uv + texel * vec2(x, y)).rgb; }

void main() {
    vec3 c = t(0.0, 0.0) * 0.125;
    c += (t(-2.0, 2.0) + t(2.0, 2.0) + t(-2.0, -2.0) + t(2.0, -2.0)) * 0.03125;
    c += (t(0.0, 2.0) + t(-2.0, 0.0) + t(2.0, 0.0) + t(0.0, -2.0)) * 0.0625;
    c += (t(-1.0, 1.0) + t(1.0, 1.0) + t(-1.0, -1.0) + t(1.0, -1.0)) * 0.125;
    gl_FragColor = vec4(c, 1.0);
}

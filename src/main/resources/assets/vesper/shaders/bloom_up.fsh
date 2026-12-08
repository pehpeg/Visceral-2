#version 120
// One step up the bloom chain: this level plus the wider glow from the level below, spread with a tent filter.
uniform sampler2D cur;
uniform sampler2D low;
uniform vec2 lowTexel;
varying vec2 uv;

vec3 t(float x, float y) { return texture2D(low, uv + lowTexel * vec2(x, y)).rgb; }

void main() {
    vec3 s = t(0.0, 0.0) * 4.0;
    s += (t(-1.0, 0.0) + t(1.0, 0.0) + t(0.0, -1.0) + t(0.0, 1.0)) * 2.0;
    s += t(-1.0, -1.0) + t(1.0, -1.0) + t(-1.0, 1.0) + t(1.0, 1.0);
    gl_FragColor = vec4(texture2D(cur, uv).rgb + s / 16.0, 1.0);
}

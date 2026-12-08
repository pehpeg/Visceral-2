#version 120
// One direction of a 9-tap gaussian, using the texture filter to read two pixels per tap.
uniform sampler2D tex;
uniform vec2 dir;
varying vec2 uv;

void main() {
    vec3 c = texture2D(tex, uv).rgb * 0.2270270270;
    c += texture2D(tex, uv + dir * 1.3846153846).rgb * 0.3162162162;
    c += texture2D(tex, uv - dir * 1.3846153846).rgb * 0.3162162162;
    c += texture2D(tex, uv + dir * 3.2307692308).rgb * 0.0702702703;
    c += texture2D(tex, uv - dir * 3.2307692308).rgb * 0.0702702703;
    gl_FragColor = vec4(c, 1.0);
}

#version 120
// Light shafts: blur the open sky outward from the sun (or moon) on the screen.
uniform sampler2D sceneTex;
uniform sampler2D depthTex;
uniform vec2 sun;
uniform int steps;
varying vec2 uv;

float light(vec2 p) {
    float sky = texture2D(depthTex, p).r >= 0.99999 ? 1.0 : 0.0;
    vec3 c = texture2D(sceneTex, p).rgb;
    return sky * (0.25 + 0.75 * dot(c, vec3(0.3, 0.45, 0.25)));
}

void main() {
    vec2 delta = (uv - sun) * (0.85 / float(steps));
    vec2 p = uv;
    // start each pixel a little differently so the steps don't show as bands
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    p -= delta * jitter;
    float decay = 1.0, sum = 0.0, wsum = 0.0;
    for (int i = 0; i < 64; i++) {
        if (i >= steps) break;
        p -= delta;
        sum += light(clamp(p, 0.0, 1.0)) * decay;
        wsum += decay;
        decay *= 0.965;
    }
    float s = sum / max(wsum, 0.0001);
    // stronger close to the light
    float near = 1.0 - smoothstep(0.0, 0.9, length((uv - sun) * vec2(1.6, 1.0)));
    gl_FragColor = vec4(vec3(s * (0.35 + 0.65 * near)), 1.0);
}

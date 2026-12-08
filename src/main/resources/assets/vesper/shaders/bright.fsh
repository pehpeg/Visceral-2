#version 120
// The bright parts of the image, at a quarter of the size.
uniform sampler2D sceneTex;
uniform sampler2D depthTex;
uniform vec2 texel;
uniform float threshold;
varying vec2 uv;

void main() {
    vec3 c = texture2D(sceneTex, uv + texel * vec2(-1.0, -1.0)).rgb
           + texture2D(sceneTex, uv + texel * vec2( 1.0, -1.0)).rgb
           + texture2D(sceneTex, uv + texel * vec2(-1.0,  1.0)).rgb
           + texture2D(sceneTex, uv + texel * vec2( 1.0,  1.0)).rgb;
    c *= 0.25;
    float l = max(c.r, max(c.g, c.b));
    float w = smoothstep(threshold - 0.08, threshold + 0.3, l);
    // colored light (fire, lava, glowstone) glows; plain white (snow, clouds, quartz) much less
    float sat = (l - min(c.r, min(c.g, c.b))) / max(l, 0.0001);
    w *= mix(0.15, 1.0, smoothstep(0.15, 0.6, sat));
    // the plain sky is bright but shouldn't glow everywhere
    float sky = texture2D(depthTex, uv).r >= 0.99999 ? 0.1 : 1.0;
    gl_FragColor = vec4(c * w * sky, 1.0);
}

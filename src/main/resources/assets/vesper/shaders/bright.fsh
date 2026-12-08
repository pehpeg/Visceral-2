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
    float knee = 0.2;
    float soft = clamp(l - threshold + knee, 0.0, 2.0 * knee);
    soft = soft * soft / (4.0 * knee + 0.0001);
    float w = max(soft, l - threshold) / max(l, 0.0001);
    // the plain sky is bright but shouldn't glow everywhere
    float sky = texture2D(depthTex, uv).r >= 0.99999 ? 0.3 : 1.0;
    gl_FragColor = vec4(c * w * sky, 1.0);
}

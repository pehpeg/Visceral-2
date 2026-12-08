#version 120
// Ambient occlusion (alpha): how much nearby geometry hides each pixel from the open sky.
// Indirect light (rgb): the color of that nearby geometry, bounced back onto this pixel.
uniform sampler2D depthTex;
uniform sampler2D sceneTex;   // for the light bouncing off what's nearby
uniform mat4 invProj;
uniform vec2 projScale;   // projection[0][0], projection[1][1]
uniform float radius;     // blocks
uniform int samples;
uniform vec2 texel;       // one pixel of the depth image
varying vec2 uv;

// always on the centre of a depth pixel, so the position matches the depth it was read with
vec2 snap(vec2 p) { return (floor(p / texel) + 0.5) * texel; }

vec3 viewPos(vec2 p) {
    p = snap(p);
    float d = texture2D(depthTex, p).r;
    vec4 v = invProj * vec4(p * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    return v.xyz / v.w;
}

void main() {
    vec2 c0 = snap(uv);
    float d = texture2D(depthTex, c0).r;
    if (d >= 0.99999) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }
    vec3 P = viewPos(c0);
    // the surface direction from the closer neighbour on each side (no seams at block edges)
    vec3 pr = viewPos(c0 + vec2(texel.x, 0.0)), pl = viewPos(c0 - vec2(texel.x, 0.0));
    vec3 pu = viewPos(c0 + vec2(0.0, texel.y)), pd = viewPos(c0 - vec2(0.0, texel.y));
    vec3 dx = abs(pr.z - P.z) < abs(P.z - pl.z) ? pr - P : P - pl;
    vec3 dy = abs(pu.z - P.z) < abs(P.z - pd.z) ? pu - P : P - pd;
    vec3 N = normalize(cross(dx, dy));
    if (dot(N, P) > 0.0) N = -N;
    float dist = -P.z;
    // a different rotation for every pixel; the composite pass blurs it out
    float noise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    vec2 r = 0.5 * projScale * radius / dist;          // radius on the screen, per axis
    float m = max(r.x, r.y);
    if (m > 0.12) r *= 0.12 / m;                        // very close: don't sample half the screen
    float r2 = radius * radius;
    float occ = 0.0;
    vec3 bounce = vec3(0.0);
    float n = float(samples);
    for (int i = 0; i < 16; i++) {
        if (i >= samples) break;
        float fi = float(i);
        float a = (fi + noise) * 2.3999632;            // golden angle spiral
        float s = sqrt((fi + 0.5) / n);
        vec2 o = vec2(cos(a), sin(a)) * r * s;
        vec2 q = c0 + o;
        vec3 v = viewPos(q) - P;
        float vv = dot(v, v);
        // only geometry that really rises above the surface counts: the same flat wall never shades itself
        float c = max(dot(v, N) * inversesqrt(vv + 0.0001) - 0.18, 0.0) / 0.82;
        if (vv < 0.0004 + dist * dist * 0.000004) c = 0.0;
        float w = c * max(1.0 - vv / r2, 0.0);
        occ += w;
        bounce += texture2D(sceneTex, snap(q)).rgb * w;
    }
    float ao = clamp(1.0 - 2.4 * occ / n, 0.0, 1.0);
    ao = mix(ao, 1.0, smoothstep(48.0, 80.0, dist));   // far away it's lost in the haze anyway
    gl_FragColor = vec4(min(bounce * 2.0 / n, vec3(1.0)), ao);
}

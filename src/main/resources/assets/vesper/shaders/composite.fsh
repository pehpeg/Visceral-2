#version 120
// Everything together: ambient occlusion, haze, bloom, light shafts, then the color grade and vignette.
uniform sampler2D sceneTex;
uniform sampler2D depthTex;
uniform sampler2D aoTex;
uniform sampler2D bloomTex;
uniform sampler2D shaftTex;
uniform mat4 invProj;
uniform mat4 invView;
uniform mat4 invCloudProj;
uniform float cloudY;
uniform vec2 texel;
uniform vec2 aoTexel;
uniform float useAo;          // strength, 0 = off
uniform float bloomStrength;
uniform float shaftStrength;
uniform float haze;           // density, 0 = off
uniform float camY;
uniform float seaLevel;
uniform vec3 fogColor;
uniform vec3 lightColor;
uniform vec3 lightDir;        // world space, towards the sun or moon
uniform float lightAmount;
uniform vec4 grade;           // exposure, contrast, saturation, warmth
uniform vec3 shadowTint;
uniform vec3 highlightTint;
uniform float mist;           // 0: haze takes the sky's color, 1: a cold grey mist
uniform float greenMute;      // how much bright greens turn to olive and grey
uniform float skyDark;        // how much darker the sky and clouds get
uniform float vignette;
uniform float grain;
uniform float frame;
uniform int debugView;
uniform vec4 lightPos[16];    // dynamic lights: position from the camera entity's feet, reach
uniform vec4 lightCol[16];    // color, strength
uniform int lightCount;
uniform float indirect;       // bounce light strength
uniform float rim;            // rim light strength        // 0 off, 1 ambient occlusion, 2 depth contours, 3 raw ambient occlusion
varying vec2 uv;

vec3 viewPos(vec2 p, float d) {
    vec4 v = invProj * vec4(p * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    return v.xyz / v.w;
}

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

// in the cloud layer, read with the clouds' own depth range
bool cloudAt(vec2 p) {
    float d = texture2D(depthTex, p).r;
    if (d >= 0.99999) return false;
    vec4 cv = invCloudProj * vec4(p * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    float y = camY + (mat3(invView) * (cv.xyz / cv.w)).y;
    return y > cloudY - 4.0 && y < cloudY + 9.0;
}

void main() {
    vec3 col = texture2D(sceneTex, uv).rgb;
    // fire, lava, glowstone: bright and strongly orange in the original image
    float omax = max(col.r, max(col.g, col.b));
    float osat = (omax - min(col.r, min(col.g, col.b))) / max(omax, 0.001);
    float fire = smoothstep(0.55, 0.85, omax) * smoothstep(0.4, 0.7, osat) * clamp((col.r - col.b) * 3.0, 0.0, 1.0);
    float d = texture2D(depthTex, uv).r;
    bool sky = d >= 0.99999;
    vec3 P = viewPos(uv, d);
    float dist = length(P);
    // a cloud: read with the clouds' own depth range, it sits in the cloud layer
    vec4 cv = invCloudProj * vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);
    float worldY = camY + (mat3(invView) * (cv.xyz / cv.w)).y;
    bool cloud = false;
    if (!sky) {
        float sat = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));
        cloud = worldY > cloudY - 4.0 && worldY < cloudY + 9.0 && sat < 0.5;
        // the thin lit edges of clouds: a cloud right next to a bright, pale pixel takes it in
        if (!cloud && sat < 0.5 && luma(col) > 0.3) {
            for (int i = 1; i <= 2 && !cloud; i++) {
                vec2 o = texel * 2.0 * float(i);
                cloud = cloudAt(uv + vec2(o.x, 0.0)) || cloudAt(uv - vec2(o.x, 0.0)) || cloudAt(uv + vec2(0.0, o.y)) || cloudAt(uv - vec2(0.0, o.y))
                     || cloudAt(uv + o) || cloudAt(uv - o) || cloudAt(uv + vec2(o.x, -o.y)) || cloudAt(uv + vec2(-o.x, o.y));
            }
        }
    }
    if (debugView == 4) { gl_FragColor = vec4(cloud ? 1.0 : 0.0, fract(worldY / 16.0), sky ? 1.0 : 0.0, 1.0); return; }

    if (debugView == 2) { gl_FragColor = vec4(vec3(sky ? 0.0 : fract(dist)), 1.0); return; }
    if (debugView == 3) { gl_FragColor = vec4(texture2D(aoTex, uv).aaa, 1.0); return; }
    if (debugView == 5) { gl_FragColor = vec4(texture2D(aoTex, uv).rgb * 2.0, 1.0); return; }
    if ((useAo > 0.0 || indirect > 0.0) && !sky && !cloud) {
        // a small blur that doesn't cross edges: neighbours at a different depth count less
        float z = -P.z;
        float sum = 0.0, wsum = 0.0;
        vec3 bsum = vec3(0.0);
        for (int i = 0; i < 5; i++) {
            vec2 o = i == 0 ? vec2(0.0) : i == 1 ? vec2(1.0, 0.5) : i == 2 ? vec2(-1.0, -0.5) : i == 3 ? vec2(-0.5, 1.0) : vec2(0.5, -1.0);
            vec2 q = uv + o * aoTexel * 1.5;
            float zq = -viewPos(q, texture2D(depthTex, q).r).z;
            float w = 1.0 / (0.05 + abs(zq - z) * 4.0 / max(z, 1.0));
            vec4 a = texture2D(aoTex, q);
            sum += a.a * w;
            bsum += a.rgb * w;
            wsum += w;
        }
        float ao = sum / wsum;
        ao = 1.0 - (1.0 - ao) * useAo;
        if (debugView == 1) { gl_FragColor = vec4(vec3(ao), 1.0); return; }
        // light sources and bright lit faces keep their light
        col *= mix(clamp(ao, 0.0, 1.0), 1.0, smoothstep(0.75, 1.0, luma(col)) * 0.6);
        // light bounced from what's around, tinted by this surface's own color
        vec3 bounce = bsum / wsum;
        col += bounce * indirect * 0.55 * (0.25 + col) * (1.0 - luma(col) * 0.6);
    }

    // the surface direction, from the closer neighbour on each side (for the dynamic lights)
    if (lightCount > 0 && !sky && !cloud) {
        vec3 pr = viewPos(uv + vec2(texel.x, 0.0), texture2D(depthTex, uv + vec2(texel.x, 0.0)).r);
        vec3 pl = viewPos(uv - vec2(texel.x, 0.0), texture2D(depthTex, uv - vec2(texel.x, 0.0)).r);
        vec3 pu = viewPos(uv + vec2(0.0, texel.y), texture2D(depthTex, uv + vec2(0.0, texel.y)).r);
        vec3 pd = viewPos(uv - vec2(0.0, texel.y), texture2D(depthTex, uv - vec2(0.0, texel.y)).r);
        vec3 dx = abs(pr.z - P.z) < abs(P.z - pl.z) ? pr - P : P - pl;
        vec3 dy = abs(pu.z - P.z) < abs(P.z - pd.z) ? pu - P : P - pd;
        vec3 N = normalize(cross(dx, dy));
        if (dot(N, P) > 0.0) N = -N;
        vec3 Nw = mat3(invView) * N;
        vec3 R = (invView * vec4(P, 1.0)).xyz;      // from the camera entity's feet, like the lights
        vec3 dl = vec3(0.0);
        for (int i = 0; i < 16; i++) {
            if (i >= lightCount) break;
            vec3 L = lightPos[i].xyz - R;
            float dd = length(L);
            float reach = lightPos[i].w;
            if (dd >= reach) continue;
            float f = 1.0 - dd / reach;
            f *= f;
            float ndl = clamp(dot(Nw, L / max(dd, 0.001)) * 0.8 + 0.2, 0.0, 1.0);
            dl += lightCol[i].rgb * (lightCol[i].a * f * ndl);
        }
        if (debugView == 6) { gl_FragColor = vec4(dl, 1.0); return; }
        // brighten by one factor per area (from the surroundings' average brightness, not each pixel's own), so the
        // texture keeps its detail and color the way a block next to a torch does. Already lit places barely change.
        vec2 o = texel * 7.0;
        vec3 o0 = texture2D(sceneTex, uv).rgb;
        float around = (luma(o0) + luma(texture2D(sceneTex, uv + o).rgb) + luma(texture2D(sceneTex, uv - o).rgb)
                + luma(texture2D(sceneTex, uv + vec2(o.x, -o.y)).rgb) + luma(texture2D(sceneTex, uv + vec2(-o.x, o.y)).rgb)) * 0.2;
        // the area is brought up toward a brightness set by the light, never past it: no washed-out walls
        float L = min(max(dl.r, max(dl.g, dl.b)), 1.0);
        float target = around + L * 0.5 * (1.0 - around);
        float scale = clamp(target / max(around, 0.015), 1.0, 14.0);
        vec3 tint = L > 0.001 ? mix(vec3(1.0), dl / max(dl.r, max(dl.g, dl.b)), 0.55) : vec3(1.0);
        col *= scale * mix(vec3(1.0), tint, clamp((scale - 1.0) * 0.5, 0.0, 1.0));
    }

    // rim light: a soft outline where a block or creature stands in front of something far behind it
    if (rim > 0.0 && !sky && !cloud) {
        float z = -P.z;
        float edge = 0.0;
        for (int i = 0; i < 4; i++) {
            vec2 o = (i == 0 ? vec2(1.0, 0.0) : i == 1 ? vec2(-1.0, 0.0) : i == 2 ? vec2(0.0, 1.0) : vec2(0.0, -1.0)) * texel * 2.0;
            float dq = texture2D(depthTex, uv + o).r;
            float zq = dq >= 0.99999 ? 1e4 : -viewPos(uv + o, dq).z;
            edge = max(edge, clamp((zq - z) / (z * 0.2 + 0.6) - 0.2, 0.0, 1.0));
        }
        edge *= 1.0 - smoothstep(40.0, 90.0, z);
        vec3 rimC = fogColor * 0.6 + lightColor * lightAmount * 0.5;
        col += rimC * edge * rim * 0.35 * (0.4 + 0.6 * (1.0 - luma(col)));
    }

    if (haze > 0.0 && !sky && !cloud) {
        vec3 W = mat3(invView) * P;                  // from the eye, in world directions
        float y = camY + W.y;
        float low = exp(-max(y - seaLevel, 0.0) * (0.035 - mist * 0.012));   // thicker in valleys and over water
        float amount = 1.0 - exp(-dist * haze * 0.0035 * (0.35 + low * (1.0 + mist)));
        float mu = max(dot(normalize(W), lightDir), 0.0);
        vec3 fogC = mix(fogColor, vec3(0.36, 0.40, 0.45) * (0.3 + luma(fogColor)) * (1.0 - skyDark * 0.5), mist * 0.85);
        vec3 hazeCol = fogC + lightColor * pow(mu, 6.0) * 0.35 * lightAmount;
        col = mix(col, hazeCol, clamp(amount, 0.0, 0.65 - mist * 0.1));
    }

    // a heavy, overcast sky (and the far clouds with it) for the moodier looks
    float skyW = sky ? 1.0 : smoothstep(90.0, 170.0, dist);
    if (cloud) skyW = 1.0;
    if (mist > 0.0 && skyW > 0.0) {
        vec3 slate = vec3(luma(col)) * vec3(0.78, 0.84, 0.92);
        col = mix(col, mix(col, slate, mist * 0.8) * (1.0 - skyDark), skyW);
    }

    if (bloomStrength > 0.0) {
        vec3 b = texture2D(bloomTex, uv).rgb;
        b *= mix(vec3(1.0), vec3(1.25, 0.95, 0.7), mist);          // firelight glows warmer in the gloom
        col += b * bloomStrength * (1.0 + mist * 0.6) * (1.0 - col * 0.5) * (1.0 - skyW * 0.8);
    }

    if (shaftStrength > 0.0) {
        col += texture2D(shaftTex, uv).r * lightColor * shaftStrength * (1.0 - luma(col) * 0.75) * (1.0 - skyW * mist * 0.8);
    }

    // color grade
    col *= grade.x;
    float l = luma(col);
    // fire, lava and glowstone keep their color while everything else goes grey
    fire *= 1.0 - skyW;
    col = mix(vec3(l), col, mix(grade.z, 1.15, fire));
    // vivid greens (grass, leaves) are what make it look like plain Minecraft: turn them olive and grey
    if (greenMute > 0.0) {
        float green = clamp((col.g - max(col.r, col.b)) * 5.0, 0.0, 1.0);
        vec3 olive = vec3(l) * vec3(1.02, 1.0, 0.8);
        col = mix(col, olive, green * greenMute);
    }
    col = (col - 0.32) * grade.y + 0.32;
    col = max(col, col * 0.35 + 0.006 * grade.y);   // never crush the darks to pure black
    col *= vec3(1.0 + grade.w, 1.0 + grade.w * 0.2, 1.0 - grade.w);
    // cold shadows, warm light
    float lt = luma(clamp(col, 0.0, 1.0));
    vec3 hi = mix(highlightTint, vec3(1.0), skyW * 0.75);   // warm light on the land, not a cream sky
    col *= mix(shadowTint, hi, smoothstep(0.08, 0.75, lt));
    if (vignette > 0.0) {
        vec2 c = uv - 0.5;
        float v = 1.0 - smoothstep(0.35, 0.85, length(c * vec2(1.0, 0.8)) * 1.2);
        col *= mix(1.0, v, vignette);
    }
    if (grain > 0.0) {
        float n = fract(sin(dot(gl_FragCoord.xy + frame * vec2(17.0, 31.0), vec2(12.9898, 78.233))) * 43758.5453);
        col += (n - 0.5) * grain * (1.0 - luma(clamp(col, 0.0, 1.0)) * 0.6);
    }
    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}

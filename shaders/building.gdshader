shader_type spatial;

uniform float night : hint_range(0.0, 1.0) = 0.0;
uniform vec3 sky_tint : source_color = vec3(0.5, 0.7, 0.95);

varying vec3 wpos;
varying vec3 wnormal;
varying vec4 vcol;

float hash21(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void vertex() {
    wpos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
    wnormal = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
    vcol = COLOR;
}

void fragment() {
    float side = step(0.5, 1.0 - abs(wnormal.y));
    float top = step(0.5, wnormal.y);
    float along = wpos.x * abs(wnormal.z) + wpos.z * abs(wnormal.x);
    vec2 cell = vec2(floor(along / 2.6), floor(wpos.y / 3.4));
    vec2 f = vec2(fract(along / 2.6), fract(wpos.y / 3.4));
    float win = step(0.14, f.x) * step(f.x, 0.86) * step(0.2, f.y) * step(f.y, 0.82) * side;
    float lit = step(0.55, hash21(cell));
    float grain = hash21(floor(vec2(along, wpos.y) * 6.0));
    float grime = mix(0.72, 1.0, smoothstep(0.0, 9.0, wpos.y));
    vec3 wall = vcol.rgb * (0.9 + 0.1 * grain) * grime;
    wall = mix(wall, wall * 0.55, top);
    float fres = pow(1.0 - clamp(dot(NORMAL, VIEW), 0.0, 1.0), 2.0);
    float tone = 0.8 + 0.4 * hash21(cell + vec2(7.0, 3.0));
    vec3 glass = mix(vec3(0.05, 0.09, 0.14) * tone, sky_tint * 0.6, fres);
    ALBEDO = mix(wall, glass, win);
    METALLIC = win * 0.7;
    ROUGHNESS = mix(0.85, 0.12, win);
    SPECULAR = 0.5;
    EMISSION = vec3(1.0, 0.82, 0.5) * win * lit * night * 1.8;
}

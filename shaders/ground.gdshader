shader_type spatial;

varying vec3 wpos;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash(i);
    float b = hash(i + vec2(1.0, 0.0));
    float c = hash(i + vec2(0.0, 1.0));
    float d = hash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void vertex() {
    wpos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
}

void fragment() {
    float n = vnoise(wpos.xz * 0.05) * 0.6 + vnoise(wpos.xz * 0.5) * 0.3 + vnoise(wpos.xz * 6.0) * 0.1;
    float ripple = sin(wpos.x * 0.9 + vnoise(wpos.xz * 0.08) * 8.0) * 0.5 + 0.5;
    vec3 sand = mix(vec3(0.74, 0.6, 0.4), vec3(0.9, 0.77, 0.56), n);
    ALBEDO = sand * (0.93 + 0.07 * ripple);
    ROUGHNESS = 0.95;
    SPECULAR = 0.2;
}

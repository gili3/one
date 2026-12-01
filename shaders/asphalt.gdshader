shader_type spatial;

uniform vec3 tint : source_color = vec3(0.17, 0.17, 0.19);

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
    float n = vnoise(wpos.xz * 0.6) * 0.5 + vnoise(wpos.xz * 4.0) * 0.35 + hash(floor(wpos.xz * 40.0)) * 0.15;
    ALBEDO = tint * (0.78 + 0.45 * n);
    ROUGHNESS = 0.6 + 0.35 * n;
    SPECULAR = 0.35;
}

extends Node
## حزمة الرسوميات: سماء (شمس + قمر + نجوم + غيوم)، ظلال، Tonemap وتوهج، ومستويات جودة.

const SKY_SHADER := """
shader_type sky;

uniform vec3 top_color : source_color = vec3(0.18, 0.42, 0.85);
uniform vec3 horizon_color : source_color = vec3(0.72, 0.84, 0.95);
uniform vec3 ground_color : source_color = vec3(0.6, 0.53, 0.4);
uniform vec3 sun_color : source_color = vec3(1.0, 0.92, 0.75);
uniform vec3 sun_dir = vec3(0.0, 0.8, 0.6);
uniform float night : hint_range(0.0, 1.0) = 0.0;
uniform float dusk : hint_range(0.0, 1.0) = 0.0;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float hash3(vec3 p) {
    return fract(sin(dot(p, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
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

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * vnoise(p);
        p *= 2.0;
        a *= 0.5;
    }
    return v;
}

void sky() {
    vec3 dir = normalize(EYEDIR);
    float h = dir.y;
    vec3 col;
    if (h > 0.0) {
        col = mix(horizon_color, top_color, pow(h, 0.45));
    } else {
        col = mix(horizon_color, ground_color, pow(min(-h * 3.0, 1.0), 0.6));
    }

    vec3 sd = normalize(sun_dir);
    float s = max(dot(dir, sd), 0.0);
    float above = smoothstep(-0.04, 0.06, h);
    col += sun_color * (pow(s, 900.0) * 4.0 + pow(s, 12.0) * 0.3) * above * (1.0 - night);

    float m = max(dot(dir, -sd), 0.0);
    col += vec3(0.8, 0.85, 1.0) * pow(m, 1500.0) * 3.0 * night * smoothstep(0.0, 0.1, h);

    vec3 p = floor(dir * 180.0);
    float star = step(0.9985, hash3(p));
    col += vec3(star) * night * smoothstep(0.02, 0.25, h);

    if (h > 0.0) {
        vec2 cuv = dir.xz / (h + 0.15) * 0.8 + vec2(TIME * 0.01, 0.0);
        float c = smoothstep(0.5, 0.78, fbm(cuv));
        vec3 cloud_col = mix(vec3(1.0, 1.0, 1.0), vec3(0.12, 0.14, 0.2), night);
        cloud_col = mix(cloud_col, sun_color, dusk * 0.5);
        col = mix(col, cloud_col, c * smoothstep(0.0, 0.15, h) * 0.85);
    }

    COLOR = col;
}
"""

var env = null
var sun = null
var viewport = null
var sky_material: ShaderMaterial = null


func _ready() -> void:
    _setup_sky()
    _setup_post()


func _setup_sky() -> void:
    var shader := Shader.new()
    shader.code = SKY_SHADER
    sky_material = ShaderMaterial.new()
    sky_material.shader = shader
    var sky := Sky.new()
    sky.sky_material = sky_material
    # الإضاءة المحيطة من لون ثابت (AMBIENT_SOURCE_COLOR) فلا حاجة لخريطة إشعاع عالية الدقة؛
    # الشيدر يستخدم TIME وقيماً متغيرة كل إطار فتُعاد كتابتها باستمرار. أصغر حجم يوفّر عمل GPU.
    sky.radiance_size = Sky.RADIANCE_SIZE_32
    if env != null:
        env.background_mode = Environment.BG_SKY
        env.sky = sky
        env.fog_sky_affect = 0.0


func _setup_post() -> void:
    if env == null:
        return
    env.tonemap_mode = Environment.TONE_MAPPER_ACES
    env.tonemap_exposure = 1.0
    env.tonemap_white = 6.0
    env.glow_enabled = true
    env.glow_intensity = 0.8
    env.glow_bloom = 0.05
    env.glow_hdr_threshold = 1.0
    env.adjustment_enabled = true
    env.adjustment_contrast = 1.08
    env.adjustment_saturation = 1.1


## tier: 0 منخفضة، 1 متوسطة، 2 عالية، 3 فائقة
func apply_tier(tier: int) -> void:
    var t: int = clampi(tier, 0, 3)
    var shadows: Array = [false, true, true, true]
    var shadow_dist: Array = [60.0, 70.0, 120.0, 200.0]
    var atlas: Array = [1024, 2048, 4096, 4096]
    var msaa: Array = [Viewport.MSAA_DISABLED, Viewport.MSAA_DISABLED, Viewport.MSAA_2X, Viewport.MSAA_4X]
    var render_scale: Array = [0.7, 0.85, 1.0, 1.0]
    var glow: Array = [false, true, true, true]

    if sun != null:
        sun.shadow_enabled = shadows[t]
        sun.directional_shadow_max_distance = shadow_dist[t]
        if t < 3:
            sun.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_2_SPLITS
        else:
            sun.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_4_SPLITS
    RenderingServer.directional_shadow_atlas_set_size(atlas[t], true)
    if viewport != null:
        viewport.msaa_3d = msaa[t]
        viewport.scaling_3d_scale = render_scale[t]
    if env != null:
        env.glow_enabled = glow[t]

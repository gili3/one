extends Node3D
## أعمدة إنارة (تتوهج ليلاً) + نخيل في الأحياء الراقية. كلها MultiMesh.

var lamp_material: StandardMaterial3D = null


func build(city) -> void:
    var pitch: float = city.pitch
    var road: float = city.road_width
    var half: float = city.half_extent
    var n: int = city.grid_n

    var pole_xf: Array = []
    var head_xf: Array = []
    var trunk_xf: Array = []
    var crown_xf: Array = []
    var lamp_offsets: Array = [10.0, 35.0, 60.0]
    var palm_offsets: Array = [22.0, 48.0]
    var rng := RandomNumberGenerator.new()
    rng.seed = 777

    for k in range(n + 1):
        var line: float = float(k) * pitch - half
        for seg in range(n):
            var seg_start: float = float(seg) * pitch - half + road * 0.5
            for side in range(2):
                var s: float = -1.0 if side == 0 else 1.0
                var lamp_edge: float = road * 0.5 + 1.0
                var palm_edge: float = road * 0.5 + 3.5
                for off in lamp_offsets:
                    var along: float = seg_start + float(off)
                    _add_lamp(pole_xf, head_xf, Vector3(along, 0.0, line + s * lamp_edge))
                    _add_lamp(pole_xf, head_xf, Vector3(line + s * lamp_edge, 0.0, along))
                for off in palm_offsets:
                    var along2: float = seg_start + float(off)
                    var p1 := Vector3(along2, 0.0, line + s * palm_edge)
                    var p2 := Vector3(line + s * palm_edge, 0.0, along2)
                    if _palm_ok(city, p1):
                        _add_palm(trunk_xf, crown_xf, p1, rng)
                    if _palm_ok(city, p2):
                        _add_palm(trunk_xf, crown_xf, p2, rng)

    var unit := BoxMesh.new()
    unit.size = Vector3.ONE

    var pole_mat := StandardMaterial3D.new()
    pole_mat.albedo_color = Color(0.2, 0.2, 0.22)
    _make_multimesh(unit, pole_xf, pole_mat)

    lamp_material = StandardMaterial3D.new()
    lamp_material.albedo_color = Color(0.9, 0.85, 0.7)
    lamp_material.emission_enabled = true
    lamp_material.emission = Color(1.0, 0.85, 0.5)
    lamp_material.emission_energy_multiplier = 0.0
    _make_multimesh(unit, head_xf, lamp_material)

    var trunk_mat := StandardMaterial3D.new()
    trunk_mat.albedo_color = Color(0.45, 0.32, 0.2)
    _make_multimesh(unit, trunk_xf, trunk_mat)

    var crown_mat := StandardMaterial3D.new()
    crown_mat.albedo_color = Color(0.16, 0.48, 0.2)
    _make_multimesh(unit, crown_xf, crown_mat)


func _palm_ok(city, p: Vector3) -> bool:
    var d: int = city.district_index_at(p.x, p.z)
    return d == 0 or d == 1 or d == 2


func _add_lamp(pole_xf: Array, head_xf: Array, base: Vector3) -> void:
    pole_xf.append(Transform3D(Basis.from_scale(Vector3(0.22, 7.0, 0.22)), base + Vector3(0.0, 3.5, 0.0)))
    head_xf.append(Transform3D(Basis.from_scale(Vector3(0.9, 0.25, 0.9)), base + Vector3(0.0, 7.1, 0.0)))


func _add_palm(trunk_xf: Array, crown_xf: Array, base: Vector3, rng: RandomNumberGenerator) -> void:
    var h: float = rng.randf_range(5.0, 7.5)
    trunk_xf.append(Transform3D(Basis.from_scale(Vector3(0.5, h, 0.5)), base + Vector3(0.0, h * 0.5, 0.0)))
    var c: Vector3 = base + Vector3(0.0, h, 0.0)
    var phase: float = rng.randf_range(0.0, TAU)
    for i in range(7):
        var yaw: float = phase + float(i) * TAU / 7.0
        var rot: Basis = Basis(Vector3.UP, yaw) * Basis(Vector3.RIGHT, -0.4)
        var center: Vector3 = c + rot * Vector3(0.0, 0.0, -1.7)
        crown_xf.append(Transform3D(rot * Basis.from_scale(Vector3(0.8, 0.06, 3.4)), center))


func _make_multimesh(mesh: Mesh, xforms: Array, material: Material) -> void:
    if xforms.size() == 0:
        return
    var mm := MultiMesh.new()
    mm.transform_format = MultiMesh.TRANSFORM_3D
    mm.mesh = mesh
    mm.instance_count = xforms.size()
    for i in xforms.size():
        mm.set_instance_transform(i, xforms[i])
    var inst := MultiMeshInstance3D.new()
    inst.multimesh = mm
    inst.material_override = material
    add_child(inst)

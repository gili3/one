extends Node3D
## شخصية بشرية مبنية بالكود: ثوب أبيض وغترة وعقال، أطراف تتحرك في المشي والجري والقفز.

const SKIN := Color(0.72, 0.52, 0.38)
const WHITE := Color(0.95, 0.95, 0.93)
const DARK := Color(0.08, 0.08, 0.09)
const SHOE := Color(0.2, 0.14, 0.1)

var _rig: Node3D
var _arm_l: Node3D
var _arm_r: Node3D
var _leg_l: Node3D
var _leg_r: Node3D
var _phase: float = 0.0
var _amp: float = 0.0
var _air: float = 0.0


func _ready() -> void:
    _rig = Node3D.new()
    add_child(_rig)

    # الثوب
    var robe := CylinderMesh.new()
    robe.top_radius = 0.2
    robe.bottom_radius = 0.3
    robe.height = 1.15
    robe.radial_segments = 16
    _add_mesh(_rig, robe, Vector3(0.0, 0.875, 0.0), WHITE, 0.9)

    # الكتفان والرقبة
    var shoulders := BoxMesh.new()
    shoulders.size = Vector3(0.62, 0.16, 0.3)
    _add_mesh(_rig, shoulders, Vector3(0.0, 1.38, 0.0), WHITE, 0.9)
    var neck := CylinderMesh.new()
    neck.top_radius = 0.06
    neck.bottom_radius = 0.06
    neck.height = 0.12
    _add_mesh(_rig, neck, Vector3(0.0, 1.5, 0.0), SKIN, 0.7)

    # الرأس والوجه
    var head := SphereMesh.new()
    head.radius = 0.12
    head.height = 0.26
    _add_mesh(_rig, head, Vector3(0.0, 1.6, 0.0), SKIN, 0.7)
    var beard := BoxMesh.new()
    beard.size = Vector3(0.12, 0.07, 0.04)
    _add_mesh(_rig, beard, Vector3(0.0, 1.5, -0.1), DARK, 0.9)
    var eye := SphereMesh.new()
    eye.radius = 0.012
    eye.height = 0.024
    _add_mesh(_rig, eye, Vector3(-0.04, 1.61, -0.112), DARK, 0.3)
    _add_mesh(_rig, eye, Vector3(0.04, 1.61, -0.112), DARK, 0.3)

    # الغترة والعقال
    var ghutra := SphereMesh.new()
    ghutra.radius = 0.15
    ghutra.height = 0.27
    _add_mesh(_rig, ghutra, Vector3(0.0, 1.66, 0.03), WHITE, 0.95)
    var drape_back := BoxMesh.new()
    drape_back.size = Vector3(0.3, 0.34, 0.05)
    _add_mesh(_rig, drape_back, Vector3(0.0, 1.52, 0.14), WHITE, 0.95)
    var drape_side := BoxMesh.new()
    drape_side.size = Vector3(0.05, 0.3, 0.2)
    _add_mesh(_rig, drape_side, Vector3(-0.14, 1.55, 0.04), WHITE, 0.95)
    _add_mesh(_rig, drape_side, Vector3(0.14, 1.55, 0.04), WHITE, 0.95)
    var agal := TorusMesh.new()
    agal.inner_radius = 0.13
    agal.outer_radius = 0.15
    _add_mesh(_rig, agal, Vector3(0.0, 1.72, 0.03), DARK, 0.6)

    # الذراعان
    _arm_l = _make_arm(-0.31)
    _arm_r = _make_arm(0.31)

    # الساقان والحذاءان
    _leg_l = _make_leg(-0.1)
    _leg_r = _make_leg(0.1)


func _make_arm(x: float) -> Node3D:
    var pivot := Node3D.new()
    pivot.position = Vector3(x, 1.38, 0.0)
    _rig.add_child(pivot)
    var sleeve := CapsuleMesh.new()
    sleeve.radius = 0.06
    sleeve.height = 0.62
    _add_mesh(pivot, sleeve, Vector3(0.0, -0.3, 0.0), WHITE, 0.9)
    var hand := SphereMesh.new()
    hand.radius = 0.05
    hand.height = 0.1
    _add_mesh(pivot, hand, Vector3(0.0, -0.66, 0.0), SKIN, 0.7)
    return pivot


func _make_leg(x: float) -> Node3D:
    var pivot := Node3D.new()
    pivot.position = Vector3(x, 0.8, 0.0)
    _rig.add_child(pivot)
    var leg := CapsuleMesh.new()
    leg.radius = 0.055
    leg.height = 0.8
    _add_mesh(pivot, leg, Vector3(0.0, -0.4, 0.0), SKIN, 0.7)
    var shoe := BoxMesh.new()
    shoe.size = Vector3(0.13, 0.08, 0.28)
    _add_mesh(pivot, shoe, Vector3(0.0, -0.76, -0.05), SHOE, 0.6)
    return pivot


func _add_mesh(parent: Node3D, mesh: Mesh, pos: Vector3, color: Color, rough: float) -> MeshInstance3D:
    var mi := MeshInstance3D.new()
    mi.mesh = mesh
    var mat := StandardMaterial3D.new()
    mat.albedo_color = color
    mat.roughness = rough
    mi.material_override = mat
    mi.position = pos
    parent.add_child(mi)
    return mi


func animate(speed: float, on_floor: bool, delta: float) -> void:
    var moving: bool = speed > 0.3 and on_floor
    var target_amp: float = 0.0
    if moving:
        target_amp = 0.35 + 0.65 * clampf(speed / 8.0, 0.0, 1.0)
        _phase += delta * (4.0 + speed * 0.9)
    _amp = lerpf(_amp, target_amp, minf(1.0, 10.0 * delta))
    var air_target: float = 0.0 if on_floor else 1.0
    _air = lerpf(_air, air_target, minf(1.0, 12.0 * delta))

    var s: float = sin(_phase) * _amp
    _leg_l.rotation.x = lerpf(s * 0.8, 0.6, _air)
    _leg_r.rotation.x = lerpf(-s * 0.8, -0.3, _air)
    _arm_l.rotation.x = lerpf(-s * 0.7, -0.9, _air)
    _arm_r.rotation.x = lerpf(s * 0.7, -0.9, _air)
    _rig.position.y = absf(sin(_phase)) * 0.04 * _amp
    _rig.rotation.x = -0.12 * _amp

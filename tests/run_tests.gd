extends SceneTree
## اختبارات المرحلة 0 (تعمل بدون واجهة):
##   godot --headless --path . -s res://tests/run_tests.gd
## ترجع رمز خروج 1 عند أي فشل، فيفشل CI.

const SaveService = preload("res://scripts/save/save_service.gd")
const InputSetup = preload("res://scripts/core/input_setup.gd")
const Vitals = preload("res://scripts/player/vitals.gd")
const Phys = preload("res://scripts/vehicles/vehicle_physics.gd")
const PedGraph = preload("res://scripts/world/pedestrian_graph.gd")
const SAVE_FILES := ["city_one_save.json", "city_one_save.json.bak", "city_one_save.json.tmp"]

var _fails: int = 0


func _check(cond: bool, label: String) -> void:
    if cond:
        print("PASS  ", label)
    else:
        printerr("FAIL  ", label)
        _fails += 1


func _clean_saves() -> void:
    var dir := DirAccess.open("user://")
    if dir == null:
        return
    for f in SAVE_FILES:
        if dir.file_exists(f):
            dir.remove(f)


func _write_raw(name: String, text: String) -> void:
    var f := FileAccess.open("user://" + name, FileAccess.WRITE)
    f.store_string(text)
    f.close()


func _initialize() -> void:
    # ننتظر إطاراً واحداً: قبله لا تكون الشجرة جاهزة، فلا تُستدعى _ready للعقد المضافة إلى root
    await process_frame
    test_all_scripts_parse()
    test_save_roundtrip()
    test_save_backup_recovery()
    test_save_tamper_rejected()
    test_save_migration()
    test_city_layout()
    test_city_chunks()
    test_pedestrian_graph()
    test_pedestrians()
    test_vehicle_data()
    test_vehicle_physics()
    test_car_damage()
    test_localization()
    test_vitals()
    test_input_actions()
    test_game_state_if_available()
    _clean_saves()
    if _fails > 0:
        printerr("== فشل %d اختبار ==" % _fails)
    else:
        print("== كل الاختبارات نجحت ==")
    quit(1 if _fails > 0 else 0)


# كل سكربت يجب أن يُحمَّل ويُنشأ منه كائن. (boot.gd يتجاهل الوحدات الفاشلة بصمت، وهذا يكشفها)
func test_all_scripts_parse() -> void:
    var paths: Array = []
    _collect("res://scripts", paths)
    _check(paths.size() > 0, "وُجدت سكربتات للفحص")
    for p in paths:
        var res = load(p)
        var ok: bool = res != null and res is Script and res.can_instantiate()
        _check(ok, "تحميل " + String(p))


func _collect(dir_path: String, out: Array) -> void:
    var dir := DirAccess.open(dir_path)
    if dir == null:
        return
    for sub in dir.get_directories():
        _collect(dir_path + "/" + sub, out)
    for f in dir.get_files():
        if f.ends_with(".gd"):
            out.append(dir_path + "/" + f)


func test_save_roundtrip() -> void:
    _clean_saves()
    var d: Dictionary = SaveService.default_data()
    d["money"] = 1234
    _check(SaveService.save_game(d), "حفظ يعمل")
    var loaded: Dictionary = SaveService.load_game()
    _check(int(loaded.get("money", -1)) == 1234, "القراءة تعيد نفس القيمة")


func test_save_backup_recovery() -> void:
    _clean_saves()
    var d: Dictionary = SaveService.default_data()
    d["money"] = 100
    SaveService.save_game(d)
    d["money"] = 200
    SaveService.save_game(d)
    _write_raw("city_one_save.json", "تالف {{{")
    var loaded: Dictionary = SaveService.load_game()
    _check(int(loaded.get("money", -1)) == 100, "الملف التالف يُستعاد من النسخة الاحتياطية")


func test_save_tamper_rejected() -> void:
    _clean_saves()
    var d: Dictionary = SaveService.default_data()
    d["money"] = 777
    SaveService.save_game(d)
    var path := "user://city_one_save.json"
    var text: String = FileAccess.get_file_as_string(path)
    _write_raw("city_one_save.json", text.replace("777", "888"))
    var loaded: Dictionary = SaveService.load_game()
    _check(int(loaded.get("money", -1)) == 500, "ملف معدَّل يدوياً يُرفض (يرجع للافتراضي)")


func test_city_layout() -> void:
    var city_s = load("res://scripts/world/city_generator.gd")
    var city = city_s.new()
    root.add_child(city)
    _check(city.blocks.size() == city.grid_n * city.grid_n, "عدد البلوكات = الشبكة × الشبكة")
    _check(city.district_name_at(Vector3(0.0, 0.0, 0.0)) == "وسط المدينة", "مركز المدينة = وسط المدينة")
    _check(city.district_index_at(city.half_extent + 500.0, 500.0) == -1, "خارج المدينة بلا حي")
    var second = city_s.new()
    root.add_child(second)
    var same: bool = city.blocks.size() == second.blocks.size()
    if same:
        for i in city.blocks.size():
            if city.blocks[i]["district"] != second.blocks[i]["district"]:
                same = false
                break
    _check(same, "توليد المدينة حتمي (نفس البذرة = نفس الأحياء)")
    city.queue_free()
    second.queue_free()


func test_save_migration() -> void:
    # ملف v1 قديم: بلا موضع ولا وقت، والمال عدد عشري كما يرجع من JSON
    var old := {"version": 1, "money": 321.0, "play_time": 5.0, "quality": 1}
    var m: Dictionary = SaveService.migrate(old)
    _check(int(m["version"]) == SaveService.CURRENT_VERSION, "الترقية ترفع الإصدار")
    _check(typeof(m["money"]) == TYPE_INT and m["money"] == 321, "المال يتحول إلى int")
    _check(m.has("player_pos") and m.has("hour"), "حقول v2 مضافة")
    _check(m.get("quality", -1) == 1, "الجودة القديمة تبقى ليأخذها GameState")
    var again: Dictionary = SaveService.migrate(m.duplicate())
    _check(again == m, "الترقية مرتين لا تغيّر شيئاً (idempotent)")


func test_vehicle_data() -> void:
    var db_s = load("res://scripts/core/data_db.gd")
    var db = db_s.new()
    var spawns: Array = db.load_array("res://data/vehicles.json", "spawns")
    _check(spawns.size() == 9, "vehicles.json فيه 9 سيارات (واحدة بجانب نقطة البداية)")
    var ok := true
    for sp in spawns:
        if not (sp.has("x") and sp.has("z") and sp.has("heading") and sp.has("color")):
            ok = false
        elif not str(sp["color"]).is_valid_html_color():
            ok = false
    _check(ok, "كل سيارة لها x/z/heading ولون صالح")
    var types: Dictionary = db.load_json("res://data/vehicles.json").get("types", {})
    _check(types.size() >= 3, "vehicles.json فيه أنواع سيارات")
    var types_ok := true
    for sp in spawns:
        if not types.has(str(sp.get("type", ""))):
            types_ok = false
    _check(types_ok, "نوع كل سيارة موجود في types")
    var specs_ok := true
    for tn in types:
        var sp2: Dictionary = Phys.make_spec(types[tn])
        if float(sp2["max_speed"]) <= 0.0 or float(sp2["health"]) <= 0.0 or float(sp2["handbrake_grip"]) >= float(sp2["grip"]):
            specs_ok = false
    _check(specs_ok, "مواصفات كل نوع منطقية (فرامل اليد أقل تماسكاً من العادي)")
    _check(db.load_json("res://data/لا_يوجد.json").is_empty(), "ملف مفقود يرجع قاموساً فارغاً")
    db.free()


func test_localization() -> void:
    var loc_s = load("res://scripts/core/localization.gd")
    var loc = loc_s.new()
    loc.load_language("ar")
    _check(loc.t("play") != "play" and loc.t("play") != "", "ترجمة موجودة")
    _check(loc.t("مفتاح_غير_موجود") == "مفتاح_غير_موجود", "المفتاح المفقود يرجع نفسه")
    _check(loc.tf("hud_fps", [60]).find("60") != -1, "tf تدمج القيم")
    # كل مفتاح مستخدم في الكود موجود في ملف الترجمة
    var paths: Array = []
    _collect("res://scripts", paths)
    var rx := RegEx.new()
    rx.compile("Loc\\.tf?\\(\"([a-z_0-9]+)\"")
    var missing: Array = []
    for p in paths:
        for m in rx.search_all(FileAccess.get_file_as_string(p)):
            var key: String = m.get_string(1)
            if loc.t(key) == key:
                missing.append(key)
    _check(missing.is_empty(), "كل مفاتيح Loc المستخدمة موجودة " + str(missing))
    for i in range(4):
        _check(loc.t("quality_%d" % i) != "quality_%d" % i, "مفتاح quality_%d" % i)
    loc.free()


func test_game_state_if_available() -> void:
    var gs = root.get_node_or_null("GameState")
    if gs == null:
        print("SKIP  GameState غير محمّل في هذا الوضع")
        return
    var before: int = gs.get_money()
    gs.add_money(100)
    _check(gs.get_money() == before + 100, "add_money")
    _check(not gs.spend_money(before + 100000), "لا خصم عند عدم كفاية الرصيد")
    _check(gs.spend_money(100) and gs.get_money() == before, "spend_money")


func test_vitals() -> void:
    var v = Vitals.new()
    v.take_damage(30.0)
    _check(is_equal_approx(v.health, 70.0), "ضرر عادي ينقص الصحة")
    v.take_damage(-5.0)
    _check(is_equal_approx(v.health, 70.0), "ضرر سالب يُتجاهل")
    v.add_armor(50.0)
    v.take_damage(30.0)
    _check(is_equal_approx(v.armor, 20.0) and is_equal_approx(v.health, 70.0), "الدرع يمتص الضرر أولاً")
    v.take_damage(50.0)
    _check(is_equal_approx(v.armor, 0.0) and is_equal_approx(v.health, 40.0), "الزائد عن الدرع ينتقل للصحة")
    v.heal(1000.0)
    _check(is_equal_approx(v.health, Vitals.MAX_HEALTH), "العلاج لا يتجاوز الحد الأقصى")
    v.take_damage(1000.0)
    _check(v.dead and is_equal_approx(v.health, 0.0), "الموت عند نفاد الصحة")
    v.heal(50.0)
    _check(is_equal_approx(v.health, 0.0), "الميت لا يُعالَج")
    v.reset()
    _check(not v.dead and is_equal_approx(v.health, 100.0) and is_equal_approx(v.armor, 0.0), "reset يعيد كل شيء")


func test_input_actions() -> void:
    InputSetup.ensure_actions()
    InputSetup.ensure_actions()  # آمن عند التكرار
    for a in ["move_left", "move_right", "move_up", "move_down", "look_left", "look_right", "look_up", "look_down", "jump", "sprint", "interact", "handbrake"]:
        _check(InputMap.has_action(a), "فعل الإدخال " + a)
    _check(InputMap.action_get_events("jump").size() == 2, "jump: مفتاح + زر يد (بلا تكرار)")


func test_vehicle_physics() -> void:
    var spec: Dictionary = Phys.make_spec({})
    var dt := 1.0 / 60.0
    # make_spec: يتجاهل غير الرقمي ويقيّد القيم
    var weird: Dictionary = Phys.make_spec({"max_speed": "abc", "grip": -5, "غريب": 1})
    _check(is_equal_approx(float(weird["max_speed"]), 30.0), "make_spec يتجاهل القيمة غير الرقمية")
    _check(float(weird["grip"]) >= 0.1 and not weird.has("غريب"), "make_spec يقيّد القيم ويتجاهل المفاتيح المجهولة")

    # تسارع حتى السرعة القصوى ولا يتجاوزها
    var v := 0.0
    for i in range(60 * 6):
        v = Phys.longitudinal(v, 1.0, false, true, spec, dt)
    _check(is_equal_approx(v, float(spec["max_speed"])), "التسارع الكامل يصل للسرعة القصوى بالضبط")
    # بلا سائق: فرملة تلقائية حتى التوقف
    for i in range(60 * 4):
        v = Phys.longitudinal(v, 1.0, false, false, spec, dt)
    _check(is_equal_approx(v, 0.0), "سيارة بلا سائق تتوقف")
    # رجوع محدود
    v = 0.0
    for i in range(60 * 6):
        v = Phys.longitudinal(v, -1.0, false, true, spec, dt)
    _check(is_equal_approx(v, -float(spec["reverse_max"])), "الرجوع يتوقف عند reverse_max")
    # فرامل اليد تبطئ أسرع
    var a := 20.0
    var b := 20.0
    for i in range(30):
        a = Phys.longitudinal(a, 0.0, false, true, spec, dt)
        b = Phys.longitudinal(b, 0.0, true, true, spec, dt)
    _check(b < a, "فرامل اليد تبطئ أكثر من رفع القدم")

    # التوجيه
    _check(Phys.yaw_rate(0.0, 1.0, false, spec) == 0.0, "لا دوران والسيارة واقفة")
    _check(Phys.yaw_rate(10.0, 1.0, false, spec) > 0.0, "توجيه يمين وأمام = دوران موجب")
    _check(Phys.yaw_rate(-10.0, 1.0, false, spec) < 0.0, "الرجوع يعكس اتجاه الدوران")
    _check(Phys.yaw_rate(10.0, 1.0, true, spec) > Phys.yaw_rate(10.0, 1.0, false, spec), "فرامل اليد تزيد الدوران")
    _check(absf(Phys.yaw_rate(30.0, 1.0, false, spec)) < absf(Phys.yaw_rate(8.0, 1.0, false, spec)), "التوجيه أخف عند السرعة العالية")

    # انزلاق: السيارة تتجه 20° بعيداً عن اتجاه حركتها
    var heading := Vector3(0.0, 0.0, -1.0).rotated(Vector3.UP, deg_to_rad(20.0))
    var right := Vector3(1.0, 0.0, 0.0).rotated(Vector3.UP, deg_to_rad(20.0))
    var vel0 := Vector3(0.0, 0.0, -20.0)
    var grip_v := vel0
    var slide_v := vel0
    for i in range(6):
        grip_v = Phys.step_velocity(grip_v, heading, right, 0.0, false, true, spec, dt)
        slide_v = Phys.step_velocity(slide_v, heading, right, 0.0, true, true, spec, dt)
    var lat_grip: float = absf(grip_v.dot(right))
    var lat_slide: float = absf(slide_v.dot(right))
    _check(lat_slide > lat_grip, "مع فرامل اليد تبقى سرعة جانبية أكبر (انزلاق)")
    for i in range(120):
        grip_v = Phys.step_velocity(grip_v, heading, right, 0.0, false, true, spec, dt)
    _check(absf(grip_v.dot(right)) < 0.01, "بدون فرامل يد تتلاشى السرعة الجانبية")
    _check(is_equal_approx(grip_v.y, 0.0), "الفيزياء أفقية فقط (y = 0)")

    # الضرر
    _check(Phys.crash_damage(3.0) == 0.0, "اصطدام خفيف بلا ضرر")
    _check(Phys.crash_damage(14.0) > Phys.crash_damage(8.0), "الضرر يزيد مع شدة الاصطدام")


func test_car_damage() -> void:
    var car_s = load("res://scripts/vehicles/car.gd")
    var car = car_s.new()
    car.spec = Phys.make_spec({"health": 50.0})
    root.add_child(car)
    _check(is_equal_approx(car.health, 50.0), "صحة السيارة من spec")
    var wrecked_count := [0]
    car.wrecked.connect(func(): wrecked_count[0] += 1)
    _check(not car.take_damage(-10.0) and is_equal_approx(car.health, 50.0), "ضرر سالب يُتجاهل")
    _check(not car.take_damage(20.0) and is_equal_approx(car.health, 30.0), "ضرر عادي ينقص الصحة")
    _check(car.take_damage(100.0) and car.is_wrecked and is_equal_approx(car.health, 0.0), "التحطّم عند نفاد الصحة")
    car.take_damage(10.0)
    _check(wrecked_count[0] == 1, "إشارة wrecked مرة واحدة فقط")
    car.repair()
    _check(not car.is_wrecked and is_equal_approx(car.health, 50.0), "repair تعيد السيارة سليمة")
    car.global_position = Vector3.ZERO
    _check(is_equal_approx(car.distance_from(Vector3(0.0, 0.0, 0.0)), 0.0), "داخل صندوق السيارة: المسافة 0")
    _check(is_equal_approx(car.distance_from(Vector3(3.0, 0.0, 0.0)), 3.0 - car.HALF_W), "المسافة من الجانب تُقاس من الحافة")
    _check(is_equal_approx(car.distance_from(Vector3(0.0, 0.0, 4.0)), 4.0 - car.HALF_L), "المسافة من الخلف تُقاس من الحافة")
    car.queue_free()


func test_city_chunks() -> void:
    var city_s = load("res://scripts/world/city_generator.gd")
    var a = city_s.new()
    var b = city_s.new()
    root.add_child(a)
    root.add_child(b)
    # كل بلوك حتمي ومستقل: نفس القطع في نسختين، وبلوكات مختلفة تختلف
    var same := true
    for i in range(a.grid_n):
        for j in range(a.grid_n):
            var pa: Array = a.block_pieces(i, j)
            var pb: Array = b.block_pieces(i, j)
            if pa.size() != pb.size():
                same = false
                continue
            for k in pa.size():
                if pa[k]["pos"] != pb[k]["pos"] or pa[k]["size"] != pb[k]["size"]:
                    same = false
    _check(same, "قطع كل بلوك حتمية (نفس البذرة = نفس المباني)")
    _check(a.block_pieces(5, 5).size() > 0 and a.block_pieces(5, 5) != a.block_pieces(5, 6), "بلوكات مختلفة = مباني مختلفة")
    _check(a.block_pieces(99, 99).is_empty(), "بلوك خارج الشبكة يرجع قائمة فارغة")

    # البث: لا مصادمات أول الأمر، ثم تُنشأ القريبة فقط
    _check(a.live_chunk_count() == 0, "لا مصادمات بلوكات قبل أول بث")
    a.update_streaming(Vector3.ZERO, 3)
    _check(a.live_chunk_count() == 3, "حد الإنشاء في الاستدعاء الواحد محترم")
    a.update_streaming(Vector3.ZERO, -1)
    var near: int = a.live_chunk_count()
    _check(near > 3 and near < a.grid_n * a.grid_n, "عند المركز تُنشأ البلوكات القريبة فقط (%d)" % near)
    a.update_streaming(Vector3(9000.0, 0.0, 9000.0))
    _check(a.live_chunk_count() == 0, "الابتعاد يحرر كل المصادمات")
    # تكرار البث من نفس النقطة لا يغيّر شيئاً (لا إنشاء ولا حذف زائد)
    a.update_streaming(Vector3.ZERO, -1)
    var before: int = a.live_chunk_count()
    a.update_streaming(Vector3.ZERO, -1)
    _check(a.live_chunk_count() == before, "بث متكرر من نفس النقطة مستقر")
    # هستيريسيس: بلوك نشط يبقى ما دام ضمن مجال التحرير (أبعد من مجال الإنشاء)
    var edge := Vector3(0.0, 0.0, a.COLLIDE_RELEASE - 40.0)
    a.update_streaming(edge, 0)
    _check(a.live_chunk_count() > 0, "البلوكات النشطة لا تُحرَّر عند ابتعاد صغير (هستيريسيس)")

    # is_solid_at: مركز مبنى صلب = محجوب، وقلب الشارع = حر
    var solid_pc: Dictionary = {}
    for pc in a.block_pieces(5, 5):
        if pc["solid"]:
            solid_pc = pc
            break
    _check(not solid_pc.is_empty(), "بلوك المركز فيه مبنى صلب")
    if not solid_pc.is_empty():
        var c: Vector3 = solid_pc["pos"]
        _check(a.is_solid_at(Vector3(c.x, 1.0, c.z)), "مركز مبنى صلب = محجوب")
    _check(not a.is_solid_at(Vector3(-a.half_extent, 0.1, -a.half_extent)), "تقاطع شوارع = حر")
    _check(not a.is_solid_at(Vector3(a.half_extent + 500.0, 0.1, 0.0)), "خارج المدينة = حر")
    a.queue_free()
    b.queue_free()


func test_pedestrian_graph() -> void:
    var gn := 10
    var pitch := 86.0
    var block := 70.0
    var sym := true
    var in_bounds := true
    var half := float(gn) * pitch * 0.5
    var corner_counts: Dictionary = {}
    for i in range(gn):
        for j in range(gn):
            for cx in range(2):
                for cz in range(2):
                    var n := Vector4i(i, j, cx, cz)
                    var ns: Array = PedGraph.neighbors(n, gn)
                    corner_counts[ns.size()] = true
                    var p: Vector3 = PedGraph.node_pos(n, gn, pitch, block)
                    if absf(p.x) > half or absf(p.z) > half:
                        in_bounds = false
                    for m in ns:
                        if not PedGraph.neighbors(m, gn).has(n):
                            sym = false
    _check(sym, "شبكة المشاة متناظرة (إن كان ب جاراً لـ أ فأ جار لـ ب)")
    _check(in_bounds, "كل عقد المشاة داخل حدود المدينة")
    _check(PedGraph.neighbors(Vector4i(5, 5, 0, 0), gn).size() == 4, "ركن داخلي له 4 جيران")
    _check(PedGraph.neighbors(Vector4i(0, 0, 0, 0), gn).size() == 2, "ركن الزاوية الخارجية له جاران فقط")
    # لا يرجع للسابق إن وُجد غيره
    var cur := Vector4i(5, 5, 0, 0)
    var prev := Vector4i(5, 5, 1, 0)
    var never_back := true
    for k in range(20):
        if PedGraph.pick_next(cur, prev, gn, float(k) / 20.0) == prev:
            never_back = false
    _check(never_back, "المشاة لا يرجعون للركن السابق عند وجود بدائل")
    _check(PedGraph.pick_next(Vector4i(0, 0, 0, 0), Vector4i(0, 0, 1, 0), gn, 0.99) != Vector4i(-1, -1, -1, -1), "pick_next يرجع عقدة صالحة دائماً")


func test_pedestrians() -> void:
    var city_s = load("res://scripts/world/city_generator.gd")
    var peds_s = load("res://scripts/world/pedestrians.gd")
    var city = city_s.new()
    root.add_child(city)
    var focus := Node3D.new()
    root.add_child(focus)
    var peds = peds_s.new()
    peds.city = city
    peds.focus = focus
    root.add_child(peds)
    peds.update_population(true)
    _check(peds.active_count() == peds_s.MAX, "كل المشاة يظهرون حول اللاعب (%d)" % peds.active_count())
    var near_ok := true
    for i in range(peds_s.MAX):
        var p: Vector3 = peds.walker(i)["pos"]
        var d: float = Vector2(p.x, p.z).length()
        if d < peds_s.SPAWN_MIN - 0.1 or d > peds_s.SPAWN_MAX + 0.1:
            near_ok = false
    _check(near_ok, "المشاة يظهرون في الحلقة بين الحد الأدنى والأقصى")
    # 60 ثانية محاكاة: يبقون داخل المدينة ويتحركون
    var start: Vector3 = peds.walker(0)["pos"]
    var inside := true
    for k in range(60 * 60):
        peds.advance(1.0 / 60.0)
        if k % 120 == 0:
            for i in range(peds_s.MAX):
                var q: Vector3 = peds.walker(i)["pos"]
                if absf(q.x) > city.half_extent or absf(q.z) > city.half_extent or not q.is_finite():
                    inside = false
    _check(inside, "المشاة يبقون على الأرصفة داخل المدينة بعد دقيقة")
    var moved: Vector3 = peds.walker(0)["pos"]
    _check(start.distance_to(moved) > 10.0, "المشاة يتحركون فعلاً")
    # الدهس: سيارة بسرعة فوق الحد على موضع مشاة واحد
    var target: Vector3 = peds.walker(3)["pos"]
    var car_xf := Transform3D(Basis.IDENTITY, target)
    _check(peds.try_hit(car_xf, 1.0) == 0, "سيارة بطيئة لا تدهس")
    var hits: int = peds.try_hit(car_xf, 10.0)
    _check(hits >= 1 and peds.walker(3)["down"] >= 0.0, "سيارة سريعة تُسقط المشاة داخل صندوقها")
    _check(peds.try_hit(car_xf, 10.0) == 0, "من سقط لا يُدهس مرة ثانية")
    # الساقط يُعاد توزيعه بعد DOWN_TIME
    peds.walker(3)["down"] = peds_s.DOWN_TIME + 1.0
    peds.update_population()
    _check(peds.walker(3)["down"] < 0.0, "الساقط يُستبدل بعد انتهاء المهلة")
    peds.queue_free()
    focus.queue_free()
    city.queue_free()

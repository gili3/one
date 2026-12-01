extends Node
## ناقل الأحداث العام (Autoload باسم EventBus). الوحدات تتخاطب بالإشارات بدل الاستدعاء المباشر،
## فلا تعتمد كل وحدة على الأخرى. أضف هنا إشارة جديدة عند الحاجة فقط.

signal money_changed(amount: int)
signal quality_changed(tier: int)
signal fps_cap_changed(fps: int)
signal vehicle_entered(car: Node)
signal vehicle_exited(car: Node)
signal health_changed(health: float, armor: float)
signal player_died
signal player_respawned
signal touch_scale_changed(scale: float)
signal pedestrian_hit(speed: float)

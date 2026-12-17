# MemePocket ships with release minification off for now; the accessibility,
# assistant and tile services are bound by the system by class name, so if
# minification is ever enabled these entry points must be kept.
-keep class app.memepocket.services.** { *; }
-keep class app.memepocket.capture.** { *; }

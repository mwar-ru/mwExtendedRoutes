# Сохраняем все JNI-мосты и @JvmStatic коллбэки, вызываемые из Go (libmwcore.so) и C (libciadpi.so)
-keep class ru.mwar.extendedroutes.jni.** { *; }

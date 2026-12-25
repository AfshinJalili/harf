# Keep JNI bridge class and native entry points for release builds.
-keep class com.afshinjalili.harf.engine.local.TinyAsrBridge {
    native <methods>;
}

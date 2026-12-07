# Keep JNI bridge methods called from libvellum_core.so
-keep class com.example.twkb.NativeBridge {
    native <methods>;
    *;
}

# Keep BuildConfig version fields if accessed
-keep class com.example.twkb.BuildConfig { *; }

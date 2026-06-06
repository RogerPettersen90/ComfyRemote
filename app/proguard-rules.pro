# OkHttp / Okio pull in optional platform classes; silence the warnings.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**

# Keep our model classes (used via reflection-free JSON, but safe to retain names).
-keep class com.comfyremote.data.model.** { *; }

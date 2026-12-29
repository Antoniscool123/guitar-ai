# AI Guitar Coach — ProGuard rules.
# No minify in CI debug builds, but keep these for release correctness.

# Keep JNI bridge class and its native methods so the .so symbols resolve.
-keep class com.aiguitarcoach.ai.NativeLlamaBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep serialisation of our JSON coaching payloads (hand-rolled, but defensive).
-keepclassmembers class com.aiguitarcoach.data.ModelsKt { *; }
-keep class com.aiguitarcoach.domain.** { *; }
-keep class com.aiguitarcoach.ai.PromptBuilder { *; }

# Coroutines.
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Compose / Material3 keep.
-dontwarn androidx.compose.**
-keep class androidx.compose.** { *; }

# DataStore.
-keep class androidx.datastore.** { *; }

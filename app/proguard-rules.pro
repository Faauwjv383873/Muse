# Keep kotlinx.serialization runtime and generated serializers
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt

-keep,includedescriptorclasses class com.example.network.**$$serializer { *; }
-keepclassmembers class com.example.network.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.network.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Navigation Compose @Serializable route keys
-keep,includedescriptorclasses class com.example.RouteEmail { *; }
-keep,includedescriptorclasses class com.example.RouteOtp** { *; }
-keep,includedescriptorclasses class com.example.RouteAccountSelection { *; }
-keep,includedescriptorclasses class com.example.RouteRegisterCompletion { *; }
-keep,includedescriptorclasses class com.example.RouteDashboard { *; }

# Suppress optional JVM/platform warnings from OkHttp & Kotlin stdlib in R8
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.StringConcatFactory
